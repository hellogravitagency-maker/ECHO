package com.spotify.clone.core.player.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

enum class LoudnessMode(val displayName: String) {
    OFF("Off"),
    TRACK("Track (-14 LUFS)"),
    ALBUM("Album")
}

/**
 * LUFS loudness normalizer Media3 AudioProcessor (Track -14 LUFS, Album, Off)
 * with K-weighted loudness estimation, smooth AGC gain slewing, and preamp.
 */
@UnstableApi
class LoudnessNormalizer : BaseAudioProcessor() {

    companion object {
        const val DEFAULT_TARGET_LUFS = -14.0f
        private const val MAX_BOOST_DB = 9.0
        private const val MAX_CUT_DB = -15.0
    }

    private val _mode = MutableStateFlow(
        runCatching { LoudnessMode.valueOf(DspPreferences.loudnessMode.value) }
            .getOrDefault(LoudnessMode.TRACK)
    )
    val mode: StateFlow<LoudnessMode> = _mode.asStateFlow()

    private val _preampDb = MutableStateFlow(DspPreferences.loudnessPreampDb.value)
    val preampDb: StateFlow<Float> = _preampDb.asStateFlow()

    private val _targetLufs = MutableStateFlow(DspPreferences.loudnessTargetLufs.value)
    val targetLufs: StateFlow<Float> = _targetLufs.asStateFlow()

    private val _measuredLufs = MutableStateFlow(-14.0f)
    val measuredLufs: StateFlow<Float> = _measuredLufs.asStateFlow()

    private val _appliedGainDb = MutableStateFlow(0.0f)
    val appliedGainDb: StateFlow<Float> = _appliedGainDb.asStateFlow()

    @Volatile
    private var albumOffsetDb: Float = 0f

    @Volatile
    private var normalizationEnabled: Boolean = true

    private var sampleRate: Int = 48_000
    private var channelCount: Int = 2

    // K-weighting stage 1 (High Shelf +4dB @ 1681Hz) and stage 2 (High Pass @ 38Hz)
    private var kShelfCoeff: BiquadCoefficients = BiquadCoefficients.IDENTITY
    private var kHpCoeff: BiquadCoefficients = BiquadCoefficients.IDENTITY
    private var kShelfZ1 = DoubleArray(2)
    private var kShelfZ2 = DoubleArray(2)
    private var kHpZ1 = DoubleArray(2)
    private var kHpZ2 = DoubleArray(2)

    private var meanSquareEnergy: Double = 0.0398 // ~ -14 LUFS initial prior
    private var energyAlpha: Double = 0.0001
    private var smoothedGainLinear: Double = 1.0
    private var gainAlpha: Double = 0.0005
    private var meterSampleCounter: Int = 0
    private var frameScratch: DoubleArray = DoubleArray(2)

    fun setNormalizationEnabled(enabled: Boolean) {
        normalizationEnabled = enabled
        val effectiveMode = if (enabled) _mode.value else LoudnessMode.OFF
        SignalPathInspector.refreshStages(
            loudnessMode = effectiveMode.name,
            loudnessDetail = if (effectiveMode == LoudnessMode.OFF) "Bypassed" else "${_targetLufs.value} LUFS (${effectiveMode.name})"
        )
    }

    fun setMode(mode: LoudnessMode) {
        _mode.value = mode
        DspPreferences.setLoudnessMode(mode.name)
        val effectiveMode = if (normalizationEnabled) mode else LoudnessMode.OFF
        SignalPathInspector.refreshStages(
            loudnessMode = effectiveMode.name,
            loudnessDetail = if (effectiveMode == LoudnessMode.OFF) "Bypassed" else "${_targetLufs.value} LUFS (${effectiveMode.name})"
        )
    }

    fun setPreampDb(preampDb: Float) {
        val clamped = preampDb.coerceIn(-12f, 12f)
        _preampDb.value = clamped
        DspPreferences.setLoudnessPreampDb(clamped)
    }

    fun setTargetLufs(lufs: Float) {
        val clamped = lufs.coerceIn(-24f, -6f)
        _targetLufs.value = clamped
        DspPreferences.setLoudnessTargetLufs(clamped)
    }

    fun setAlbumGainOffsetDb(offsetDb: Float) {
        albumOffsetDb = offsetDb.coerceIn(-12f, 12f)
    }

    fun reloadFromPreferences() {
        val mode = runCatching { LoudnessMode.valueOf(DspPreferences.loudnessMode.value) }
            .getOrDefault(LoudnessMode.TRACK)
        _mode.value = mode
        _preampDb.value = DspPreferences.loudnessPreampDb.value
        _targetLufs.value = DspPreferences.loudnessTargetLufs.value
        val effectiveMode = if (normalizationEnabled) mode else LoudnessMode.OFF
        SignalPathInspector.refreshStages(
            loudnessMode = effectiveMode.name,
            loudnessDetail = if (effectiveMode == LoudnessMode.OFF) "Bypassed" else "${_targetLufs.value} LUFS (${effectiveMode.name})"
        )
    }

    private fun configureFilters(sr: Int, chCount: Int) {
        sampleRate = sr.coerceAtLeast(8000)
        channelCount = chCount.coerceAtLeast(1)
        kShelfCoeff = BiquadCoefficients.fromBand(
            ParametricBand("k_shelf", FilterType.HIGH_SHELF, 1681f, 4.0f, 0.707f),
            sampleRate
        )
        kHpCoeff = BiquadCoefficients.fromBand(
            ParametricBand("k_hp", FilterType.HIGH_PASS, 38f, 0f, 0.5f),
            sampleRate
        )
        kShelfZ1 = DoubleArray(channelCount)
        kShelfZ2 = DoubleArray(channelCount)
        kHpZ1 = DoubleArray(channelCount)
        kHpZ2 = DoubleArray(channelCount)
        if (frameScratch.size != channelCount) {
            frameScratch = DoubleArray(channelCount)
        }

        // ~400ms loudness integration window and ~250ms gain smoothing
        energyAlpha = 1.0 - exp(-1.0 / (0.400 * sampleRate))
        gainAlpha = 1.0 - exp(-1.0 / (0.250 * sampleRate))
        meanSquareEnergy = 10.0.pow((_targetLufs.value + 0.691) / 10.0)
        smoothedGainLinear = 1.0
        meterSampleCounter = 0
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_16BIT
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        configureFilters(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val out = replaceOutputBuffer(remaining)
        val currentMode = if (normalizationEnabled) _mode.value else LoudnessMode.OFF
        val preampLinear = 10.0.pow(_preampDb.value / 20.0)

        if (currentMode == LoudnessMode.OFF && abs(_preampDb.value) < 0.05f) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val chCount = channelCount
        val bytesPerFrame = (if (isFloat) 4 else 2) * chCount
        val frameCount = remaining / bytesPerFrame
        val targetLufs = _targetLufs.value.toDouble()
        val frameSamples = if (frameScratch.size >= chCount) frameScratch else DoubleArray(chCount).also { frameScratch = it }

        for (frame in 0 until frameCount) {
            var frameKWeightedSq = 0.0

            for (ch in 0 until chCount) {
                val x = if (isFloat) {
                    inputBuffer.float.toDouble()
                } else {
                    inputBuffer.short / 32768.0
                }
                frameSamples[ch] = x

                // K-weighting filter for ITU-R BS.1770 loudness estimation
                val s1 = kShelfCoeff.b0 * x + kShelfZ1[ch]
                kShelfZ1[ch] = kShelfCoeff.b1 * x - kShelfCoeff.a1 * s1 + kShelfZ2[ch]
                kShelfZ2[ch] = kShelfCoeff.b2 * x - kShelfCoeff.a2 * s1

                val s2 = kHpCoeff.b0 * s1 + kHpZ1[ch]
                kHpZ1[ch] = kHpCoeff.b1 * s1 - kHpCoeff.a1 * s2 + kHpZ2[ch]
                kHpZ2[ch] = kHpCoeff.b2 * s1 - kHpCoeff.a2 * s2

                frameKWeightedSq += s2 * s2
            }

            val desiredTotalGain = if (currentMode == LoudnessMode.OFF) {
                preampLinear
            } else {
                meanSquareEnergy = (1.0 - energyAlpha) * meanSquareEnergy + energyAlpha * frameKWeightedSq
                val lufs = (-0.691 + 10.0 * (ln(meanSquareEnergy.coerceAtLeast(1e-9)) / ln(10.0)))
                    .coerceIn(-60.0, 0.0)

                val correctionDb = when (currentMode) {
                    LoudnessMode.TRACK -> (targetLufs - lufs).coerceIn(MAX_CUT_DB, MAX_BOOST_DB)
                    LoudnessMode.ALBUM -> (targetLufs - lufs + albumOffsetDb).coerceIn(MAX_CUT_DB, MAX_BOOST_DB)
                    LoudnessMode.OFF -> 0.0
                }
                val targetLinear = 10.0.pow(correctionDb / 20.0) * preampLinear
                smoothedGainLinear += gainAlpha * (targetLinear - smoothedGainLinear)

                meterSampleCounter++
                if (meterSampleCounter >= sampleRate / 10) {
                    meterSampleCounter = 0
                    val lufsF = lufs.toFloat()
                    val gainDbF = (20.0 * (ln(smoothedGainLinear.coerceAtLeast(1e-6)) / ln(10.0))).toFloat()
                    _measuredLufs.value = lufsF
                    _appliedGainDb.value = gainDbF
                    SignalPathInspector.updateLoudnessTelemetry(lufsF, gainDbF)
                }
                smoothedGainLinear
            }

            for (ch in 0 until chCount) {
                val y = (frameSamples[ch] * desiredTotalGain).coerceIn(-0.98, 0.98)
                if (isFloat) {
                    out.putFloat(y.toFloat())
                } else {
                    val pcm16 = (y * 32767.0).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    out.putShort(pcm16.toShort())
                }
            }
        }

        out.flip()
    }

    override fun onFlush() {
        configureFilters(sampleRate, channelCount)
    }

    override fun onReset() {
        kShelfZ1 = DoubleArray(channelCount)
        kShelfZ2 = DoubleArray(channelCount)
        kHpZ1 = DoubleArray(channelCount)
        kHpZ2 = DoubleArray(channelCount)
        meanSquareEnergy = 10.0.pow((_targetLufs.value + 0.691) / 10.0)
        smoothedGainLinear = 1.0
        meterSampleCounter = 0
    }
}
