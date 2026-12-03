package com.spotify.clone.core.player.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

enum class ClarityPreset(
    val displayName: String,
    val description: String,
    val subBassHpHz: Float,
    val bassFoundationDb: Float,
    val lowMidDb: Float,
    val boxinessCutDb: Float,
    val presenceBoostDb: Float,
    val airShelfDb: Float,
    val crossfeedAmount: Float
) {
    REFERENCE(
        displayName = "Reference",
        description = "Balanced studio mastering curve with subtle air & transient clarity",
        subBassHpHz = 28f,
        bassFoundationDb = 1.0f,
        lowMidDb = -0.8f,
        boxinessCutDb = -1.2f,
        presenceBoostDb = 1.4f,
        airShelfDb = 1.8f,
        crossfeedAmount = 0.12f
    ),
    SPEAKER(
        displayName = "Speaker",
        description = "Tightens low-end excursion and projects vocals for room playback",
        subBassHpHz = 36f,
        bassFoundationDb = 2.0f,
        lowMidDb = -1.2f,
        boxinessCutDb = -2.0f,
        presenceBoostDb = 2.2f,
        airShelfDb = 2.4f,
        crossfeedAmount = 0.0f
    ),
    HEADPHONE(
        displayName = "Headphone",
        description = "Natural Meier-style crossfeed with warm foundation & crisp imaging",
        subBassHpHz = 24f,
        bassFoundationDb = 1.6f,
        lowMidDb = -0.6f,
        boxinessCutDb = -1.4f,
        presenceBoostDb = 1.6f,
        airShelfDb = 2.0f,
        crossfeedAmount = 0.28f
    ),
    DAC(
        displayName = "DAC",
        description = "Minimal-phase transparency for external USB DACs & high-res chains",
        subBassHpHz = 22f,
        bassFoundationDb = 0.4f,
        lowMidDb = -0.4f,
        boxinessCutDb = -0.6f,
        presenceBoostDb = 0.8f,
        airShelfDb = 1.2f,
        crossfeedAmount = 0.08f
    )
}

/**
 * Studio Master Clarity Media3 AudioProcessor:
 * Sub-bass HP -> Bass Foundation -> Low-Mid -> Boxiness -> Presence -> Air Shelf
 * -> Crossfeed -> DC Blocker -> Peak Limiter, with 4 presets and Wet/Dry mix.
 */
@UnstableApi
class ClarityProcessor : BaseAudioProcessor() {

    private val _enabled = MutableStateFlow(DspPreferences.clarityEnabled.value)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _preset = MutableStateFlow(
        runCatching { ClarityPreset.valueOf(DspPreferences.clarityPreset.value) }
            .getOrDefault(ClarityPreset.REFERENCE)
    )
    val preset: StateFlow<ClarityPreset> = _preset.asStateFlow()

    private val _wetDry = MutableStateFlow(DspPreferences.clarityWetDry.value)
    val wetDry: StateFlow<Float> = _wetDry.asStateFlow()

    private data class ChainSnapshot(
        val filterChain: Array<BiquadCoefficients>,
        val crossfeedMix: Double,
        val crossfeedLpAlpha: Double,
        val limiterAttackCoeff: Double,
        val limiterReleaseCoeff: Double,
        val vocalBassLpAlpha: Double
    )

    @Volatile
    private var chainSnapshot: ChainSnapshot = ChainSnapshot(
        filterChain = emptyArray(),
        crossfeedMix = 0.12,
        crossfeedLpAlpha = 0.15,
        limiterAttackCoeff = 0.0,
        limiterReleaseCoeff = 0.0,
        vocalBassLpAlpha = 0.02
    )

    private var sampleRate: Int = 48_000
    private var channelCount: Int = 2

    // 6 biquad stages per channel
    private var z1: Array<DoubleArray> = Array(6) { DoubleArray(2) }
    private var z2: Array<DoubleArray> = Array(6) { DoubleArray(2) }

    // Crossfeed low-pass state (1-pole) per channel
    private var crossfeedLpState: DoubleArray = DoubleArray(2)

    // DC Blocker state per channel
    private var dcPrevIn: DoubleArray = DoubleArray(2)
    private var dcPrevOut: DoubleArray = DoubleArray(2)

    // Peak limiter envelope
    private var limiterGain: Double = 1.0

    // Karaoke mid-side vocal cancellation (~160 Hz bass retention LP state)
    private var vocalBassLpMid: Double = 0.0

    // Preallocated scratch buffers to avoid allocations on the audio thread
    private var dryScratch: DoubleArray = DoubleArray(2)
    private var wetScratch: DoubleArray = DoubleArray(2)

    init {
        rebuildChain()
    }

    fun setEnabled(enabled: Boolean) {
        _enabled.value = enabled
        DspPreferences.setClarityEnabled(enabled)
        SignalPathInspector.refreshStages(
            clarityActive = enabled,
            clarityDetail = "${_preset.value.displayName} (${(_wetDry.value * 100).toInt()}%)"
        )
    }

    fun setPreset(preset: ClarityPreset) {
        _preset.value = preset
        DspPreferences.setClarityPreset(preset.name)
        rebuildChain()
        SignalPathInspector.refreshStages(
            clarityActive = _enabled.value,
            clarityDetail = "${preset.displayName} (${(_wetDry.value * 100).toInt()}%)"
        )
    }

    fun setWetDry(mix: Float) {
        val clamped = mix.coerceIn(0f, 1f)
        _wetDry.value = clamped
        DspPreferences.setClarityWetDry(clamped)
        SignalPathInspector.refreshStages(
            clarityActive = _enabled.value,
            clarityDetail = "${_preset.value.displayName} (${(clamped * 100).toInt()}%)"
        )
    }

    fun reloadFromPreferences() {
        val enabled = DspPreferences.clarityEnabled.value
        val preset = runCatching { ClarityPreset.valueOf(DspPreferences.clarityPreset.value) }
            .getOrDefault(ClarityPreset.REFERENCE)
        val wetDry = DspPreferences.clarityWetDry.value.coerceIn(0f, 1f)
        _enabled.value = enabled
        _preset.value = preset
        _wetDry.value = wetDry
        rebuildChain()
        SignalPathInspector.refreshStages(
            clarityActive = enabled,
            clarityDetail = "${preset.displayName} (${(wetDry * 100).toInt()}%)"
        )
    }

    private fun rebuildChain() {
        val sr = sampleRate.coerceAtLeast(8000)
        val p = _preset.value
        val chain = arrayOf(
            // 1. Sub-bass High-Pass
            BiquadCoefficients.fromBand(
                ParametricBand("c_hp", FilterType.HIGH_PASS, p.subBassHpHz, 0f, 0.707f), sr
            ),
            // 2. Bass Foundation
            BiquadCoefficients.fromBand(
                ParametricBand("c_bass", FilterType.LOW_SHELF, 85f, p.bassFoundationDb, 0.707f), sr
            ),
            // 3. Low-Mid cleanup
            BiquadCoefficients.fromBand(
                ParametricBand("c_lm", FilterType.PEAKING, 220f, p.lowMidDb, 1.1f), sr
            ),
            // 4. Boxiness cut
            BiquadCoefficients.fromBand(
                ParametricBand("c_box", FilterType.PEAKING, 400f, p.boxinessCutDb, 1.8f), sr
            ),
            // 5. Presence boost
            BiquadCoefficients.fromBand(
                ParametricBand("c_pres", FilterType.PEAKING, 3200f, p.presenceBoostDb, 1.2f), sr
            ),
            // 6. Air Shelf
            BiquadCoefficients.fromBand(
                ParametricBand("c_air", FilterType.HIGH_SHELF, 12_000f, p.airShelfDb, 0.707f), sr
            )
        )
        // ~700 Hz 1-pole LP for natural ITD/ILD crossfeed
        val dt = 1.0 / sr
        val rc = 1.0 / (2.0 * PI * 700.0)
        val bassRc = 1.0 / (2.0 * PI * 165.0)
        chainSnapshot = ChainSnapshot(
            filterChain = chain,
            crossfeedMix = p.crossfeedAmount.toDouble(),
            crossfeedLpAlpha = dt / (rc + dt),
            limiterAttackCoeff = exp(-1.0 / (0.0005 * sr)),
            limiterReleaseCoeff = exp(-1.0 / (0.060 * sr)),
            vocalBassLpAlpha = dt / (bassRc + dt)
        )
    }

    @Synchronized
    private fun resetStates() {
        val ch = channelCount.coerceAtLeast(1)
        z1 = Array(6) { DoubleArray(ch) }
        z2 = Array(6) { DoubleArray(ch) }
        crossfeedLpState = DoubleArray(ch)
        dcPrevIn = DoubleArray(ch)
        dcPrevOut = DoubleArray(ch)
        limiterGain = 1.0
        vocalBassLpMid = 0.0
        if (dryScratch.size != ch) dryScratch = DoubleArray(ch)
        if (wetScratch.size != ch) wetScratch = DoubleArray(ch)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_16BIT
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        resetStates()
        rebuildChain()
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val out = replaceOutputBuffer(remaining)
        val clarityOn = _enabled.value && _wetDry.value > 0.001f
        val vocalVolume = DspPreferences.karaokeVocalVolume.value.toDouble().coerceIn(0.0, 1.0)
        val karaokeActive = vocalVolume < 0.99
        if (!clarityOn && !karaokeActive) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val wet = if (clarityOn) _wetDry.value.toDouble() else 0.0
        val dry = 1.0 - wet
        val snap = chainSnapshot
        val chain = snap.filterChain
        val cMix = snap.crossfeedMix
        val cLpAlpha = snap.crossfeedLpAlpha
        val lAttack = snap.limiterAttackCoeff
        val lRelease = snap.limiterReleaseCoeff
        val vBassAlpha = snap.vocalBassLpAlpha
        val chCount = channelCount.coerceAtLeast(1)
        val isStereo = chCount == 2
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerFrame = (if (isFloat) 4 else 2) * chCount
        val frameCount = remaining / bytesPerFrame
        val dcR = 0.995
        val ceiling = 0.966 // -0.3 dBFS peak ceiling
        val drySamples = if (dryScratch.size >= chCount) dryScratch else DoubleArray(chCount).also { dryScratch = it }
        val wetSamples = if (wetScratch.size >= chCount) wetScratch else DoubleArray(chCount).also { wetScratch = it }

        for (frame in 0 until frameCount) {
            for (ch in 0 until chCount) {
                val sample = if (isFloat) {
                    inputBuffer.float.toDouble()
                } else {
                    inputBuffer.short / 32768.0
                }
                drySamples[ch] = sample

                if (clarityOn) {
                    var x = sample
                    for (stage in chain.indices) {
                        val c = chain[stage]
                        val y = c.b0 * x + z1[stage][ch]
                        z1[stage][ch] = c.b1 * x - c.a1 * y + z2[stage][ch]
                        z2[stage][ch] = c.b2 * x - c.a2 * y
                        x = y
                    }
                    wetSamples[ch] = x
                } else {
                    wetSamples[ch] = sample
                }
            }

            // 7. Crossfeed (stereo)
            if (clarityOn && isStereo && cMix > 0.0) {
                val l = wetSamples[0]
                val r = wetSamples[1]
                crossfeedLpState[0] += cLpAlpha * (r - crossfeedLpState[0])
                crossfeedLpState[1] += cLpAlpha * (l - crossfeedLpState[1])
                wetSamples[0] = l * (1.0 - cMix * 0.5) + crossfeedLpState[0] * cMix
                wetSamples[1] = r * (1.0 - cMix * 0.5) + crossfeedLpState[1] * cMix
            }

            // 8. DC Blocker + Wet/Dry blend
            var framePeak = 0.0
            for (ch in 0 until chCount) {
                val blended = if (clarityOn) {
                    val x = wetSamples[ch]
                    val dcOut = x - dcPrevIn[ch] + dcR * dcPrevOut[ch]
                    dcPrevIn[ch] = x
                    dcPrevOut[ch] = dcOut
                    dry * drySamples[ch] + wet * dcOut
                } else {
                    drySamples[ch]
                }
                wetSamples[ch] = blended
                framePeak = max(framePeak, abs(blended))
            }

            // 8b. Spotify KaraokeService Vocal Volume Attenuation (Mid-Side center-vocal duck with bass retention)
            if (karaokeActive && isStereo) {
                val l = wetSamples[0]
                val r = wetSamples[1]
                val mid = (l + r) * 0.5
                val side = (l - r) * 0.5
                vocalBassLpMid += vBassAlpha * (mid - vocalBassLpMid)
                val midHigh = mid - vocalBassLpMid
                val attenuatedMid = vocalBassLpMid + midHigh * vocalVolume
                val outL = attenuatedMid + side
                val outR = attenuatedMid - side
                wetSamples[0] = outL
                wetSamples[1] = outR
                framePeak = max(abs(outL), abs(outR))
            }

            // 9. Peak Limiter
            val desiredGain = if (framePeak > ceiling) ceiling / framePeak else 1.0
            limiterGain = if (desiredGain < limiterGain) {
                lAttack * limiterGain + (1.0 - lAttack) * desiredGain
            } else {
                lRelease * limiterGain + (1.0 - lRelease) * desiredGain
            }

            for (ch in 0 until chCount) {
                val limited = (wetSamples[ch] * limiterGain).coerceIn(-1.0, 1.0)
                if (isFloat) {
                    out.putFloat(limited.toFloat())
                } else {
                    val pcm16 = (limited * 32767.0).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    out.putShort(pcm16.toShort())
                }
            }
        }

        out.flip()
    }

    override fun onFlush() {
        resetStates()
    }

    override fun onReset() {
        resetStates()
    }
}
