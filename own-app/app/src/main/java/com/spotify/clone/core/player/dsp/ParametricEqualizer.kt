package com.spotify.clone.core.player.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class FilterType(val displayName: String) {
    PEAKING("Peaking"),
    LOW_SHELF("Low Shelf"),
    HIGH_SHELF("High Shelf"),
    LOW_PASS("Low Pass"),
    HIGH_PASS("High Pass")
}

data class ParametricBand(
    val id: String = UUID.randomUUID().toString(),
    val type: FilterType = FilterType.PEAKING,
    val frequencyHz: Float = 1000f,
    val gainDb: Float = 0f,
    val q: Float = 1.41f,
    val enabled: Boolean = true
) {
    fun normalized(): ParametricBand = copy(
        frequencyHz = frequencyHz.coerceIn(20f, 20_000f),
        gainDb = gainDb.coerceIn(-12f, 12f),
        q = q.coerceIn(0.1f, 10f)
    )
}

internal data class BiquadCoefficients(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double
) {
    companion object {
        val IDENTITY = BiquadCoefficients(1.0, 0.0, 0.0, 0.0, 0.0)

        fun fromBand(band: ParametricBand, sampleRate: Int): BiquadCoefficients {
            if (!band.enabled || sampleRate <= 0) return IDENTITY
            val safeBand = band.normalized()
            if (safeBand.type != FilterType.LOW_PASS &&
                safeBand.type != FilterType.HIGH_PASS &&
                kotlin.math.abs(safeBand.gainDb) < 0.01f
            ) {
                return IDENTITY
            }

            val fs = sampleRate.toDouble()
            val f0 = safeBand.frequencyHz.toDouble().coerceIn(20.0, fs * 0.49)
            val q = safeBand.q.toDouble().coerceIn(0.1, 10.0)
            val a = 10.0.pow(safeBand.gainDb / 40.0)
            val w0 = 2.0 * PI * f0 / fs
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / (2.0 * q)

            var b0 = 1.0
            var b1 = 0.0
            var b2 = 0.0
            var a0 = 1.0
            var a1 = 0.0
            var a2 = 0.0

            when (safeBand.type) {
                FilterType.PEAKING -> {
                    b0 = 1.0 + alpha * a
                    b1 = -2.0 * cosW0
                    b2 = 1.0 - alpha * a
                    a0 = 1.0 + alpha / a
                    a1 = -2.0 * cosW0
                    a2 = 1.0 - alpha / a
                }
                FilterType.LOW_SHELF -> {
                    val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                    b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
                    b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
                    b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
                    a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
                    a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
                    a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
                }
                FilterType.HIGH_SHELF -> {
                    val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                    b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
                    b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
                    b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
                    a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
                    a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
                    a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
                }
                FilterType.LOW_PASS -> {
                    b0 = (1.0 - cosW0) / 2.0
                    b1 = 1.0 - cosW0
                    b2 = (1.0 - cosW0) / 2.0
                    a0 = 1.0 + alpha
                    a1 = -2.0 * cosW0
                    a2 = 1.0 - alpha
                }
                FilterType.HIGH_PASS -> {
                    b0 = (1.0 + cosW0) / 2.0
                    b1 = -(1.0 + cosW0)
                    b2 = (1.0 + cosW0) / 2.0
                    a0 = 1.0 + alpha
                    a1 = -2.0 * cosW0
                    a2 = 1.0 - alpha
                }
            }

            if (kotlin.math.abs(a0) < 1e-12) return IDENTITY
            return BiquadCoefficients(
                b0 = b0 / a0,
                b1 = b1 / a0,
                b2 = b2 / a0,
                a1 = a1 / a0,
                a2 = a2 / a0
            )
        }
    }

    fun magnitudeDbAt(frequencyHz: Double, sampleRate: Int): Double {
        if (sampleRate <= 0) return 0.0
        val w = 2.0 * PI * frequencyHz / sampleRate.toDouble()
        val cosW = cos(w)
        val cos2W = cos(2.0 * w)
        val sinW = sin(w)
        val sin2W = sin(2.0 * w)

        val numRe = b0 + b1 * cosW + b2 * cos2W
        val numIm = -(b1 * sinW + b2 * sin2W)
        val denRe = 1.0 + a1 * cosW + a2 * cos2W
        val denIm = -(a1 * sinW + a2 * sin2W)

        val numMagSq = numRe * numRe + numIm * numIm
        val denMagSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-18)
        val mag = sqrt(numMagSq / denMagSq).coerceAtLeast(1e-9)
        return 20.0 * (ln(mag) / ln(10.0))
    }
}

/**
 * Up to 20-band biquad IIR parametric equalizer with preamp,
 * processing float or 16-bit PCM via Media3 AudioProcessor.
 */
@UnstableApi
class ParametricEqualizer : BaseAudioProcessor() {

    companion object {
        const val MAX_BANDS = 20

        fun defaultBands(): List<ParametricBand> = listOf(
            ParametricBand(id = "peq_1", type = FilterType.LOW_SHELF, frequencyHz = 80f, gainDb = 0f, q = 0.71f),
            ParametricBand(id = "peq_2", type = FilterType.PEAKING, frequencyHz = 250f, gainDb = 0f, q = 1.2f),
            ParametricBand(id = "peq_3", type = FilterType.PEAKING, frequencyHz = 1000f, gainDb = 0f, q = 1.41f),
            ParametricBand(id = "peq_4", type = FilterType.PEAKING, frequencyHz = 4000f, gainDb = 0f, q = 1.41f),
            ParametricBand(id = "peq_5", type = FilterType.HIGH_SHELF, frequencyHz = 10000f, gainDb = 0f, q = 0.71f)
        )

        fun bandsToJson(bands: List<ParametricBand>): String {
            val sb = StringBuilder("[")
            bands.take(MAX_BANDS).forEachIndexed { index, band ->
                if (index > 0) sb.append(',')
                val escapedId = band.id.replace("\\", "\\\\").replace("\"", "\\\"")
                sb.append("{\"id\":\"").append(escapedId).append('"')
                sb.append(",\"type\":\"").append(band.type.name).append('"')
                sb.append(",\"frequencyHz\":").append(band.frequencyHz)
                sb.append(",\"gainDb\":").append(band.gainDb)
                sb.append(",\"q\":").append(band.q)
                sb.append(",\"enabled\":").append(band.enabled).append('}')
            }
            sb.append(']')
            return sb.toString()
        }

        fun bandsFromJson(json: String?): List<ParametricBand> {
            if (json.isNullOrBlank()) return defaultBands()
            return try {
                val array = JSONArray(json)
                buildList {
                    for (i in 0 until minOf(array.length(), MAX_BANDS)) {
                        val obj = array.getJSONObject(i)
                        val typeName = obj.optString("type", FilterType.PEAKING.name)
                        val type = runCatching { FilterType.valueOf(typeName) }
                            .getOrDefault(FilterType.PEAKING)
                        add(
                            ParametricBand(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                type = type,
                                frequencyHz = obj.optDouble("frequencyHz", 1000.0).toFloat(),
                                gainDb = obj.optDouble("gainDb", 0.0).toFloat(),
                                q = obj.optDouble("q", 1.41).toFloat(),
                                enabled = obj.optBoolean("enabled", true)
                            ).normalized()
                        )
                    }
                }
            } catch (_: Exception) {
                defaultBands()
            }
        }
    }

    private val _enabled = MutableStateFlow(DspPreferences.parametricEqEnabled.value)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _preampDb = MutableStateFlow(DspPreferences.parametricPreampDb.value)
    val preampDb: StateFlow<Float> = _preampDb.asStateFlow()

    private val _bands = MutableStateFlow(
        bandsFromJson(DspPreferences.getParametricBandsJson())
    )
    val bands: StateFlow<List<ParametricBand>> = _bands.asStateFlow()

    private class FilterSnapshot(
        val coeffs: Array<BiquadCoefficients>,
        val preampLinear: Double,
        val channelCount: Int,
        val z1: Array<DoubleArray>,
        val z2: Array<DoubleArray>
    )

    @Volatile
    private var snapshot = FilterSnapshot(emptyArray(), 1.0, 2, emptyArray(), emptyArray())

    @Volatile
    private var configuredSampleRate: Int = 48_000

    @Volatile
    private var channelCount: Int = 2

    init {
        recomputeCoefficients()
    }

    fun setEnabled(enabled: Boolean) {
        _enabled.value = enabled
        DspPreferences.setParametricEqEnabled(enabled)
        SignalPathInspector.refreshStages(
            parametricActive = enabled,
            parametricDetail = "${_bands.value.count { it.enabled }} bands"
        )
    }

    @Synchronized
    fun setPreampDb(preampDb: Float) {
        val clamped = preampDb.coerceIn(-12f, 12f)
        _preampDb.value = clamped
        DspPreferences.setParametricPreampDb(clamped)
        val cur = snapshot
        snapshot = FilterSnapshot(
            coeffs = cur.coeffs,
            preampLinear = 10.0.pow(clamped / 20.0),
            channelCount = cur.channelCount,
            z1 = cur.z1,
            z2 = cur.z2
        )
        SignalPathInspector.updateHeadroom(-clamped)
    }

    fun setBands(bands: List<ParametricBand>) {
        val clamped = bands.take(MAX_BANDS).map { it.normalized() }
        _bands.value = clamped
        DspPreferences.setParametricBandsJson(bandsToJson(clamped))
        recomputeCoefficients()
        SignalPathInspector.refreshStages(
            parametricActive = _enabled.value,
            parametricDetail = "${clamped.count { it.enabled }} bands"
        )
    }

    fun addBand(band: ParametricBand = ParametricBand()): Boolean {
        val current = _bands.value
        if (current.size >= MAX_BANDS) return false
        setBands(current + band.normalized())
        return true
    }

    fun updateBand(updated: ParametricBand) {
        val normalized = updated.normalized()
        setBands(_bands.value.map { if (it.id == normalized.id) normalized else it })
    }

    fun removeBand(id: String) {
        setBands(_bands.value.filterNot { it.id == id })
    }

    fun resetBands() {
        setPreampDb(0f)
        setBands(defaultBands())
    }

    fun reloadFromPreferences() {
        _enabled.value = DspPreferences.parametricEqEnabled.value
        _preampDb.value = DspPreferences.parametricPreampDb.value
        _bands.value = bandsFromJson(DspPreferences.getParametricBandsJson())
        recomputeCoefficients()
        SignalPathInspector.refreshStages(
            parametricActive = _enabled.value,
            parametricDetail = "${_bands.value.count { it.enabled }} bands"
        )
    }

    fun computeFrequencyResponse(
        frequenciesHz: FloatArray,
        sampleRate: Int = configuredSampleRate
    ): FloatArray {
        val coeffs = _bands.value.map { BiquadCoefficients.fromBand(it, sampleRate) }
        val preamp = _preampDb.value.toDouble()
        return FloatArray(frequenciesHz.size) { i ->
            val f = frequenciesHz[i].toDouble()
            var totalDb = preamp
            for (c in coeffs) {
                totalDb += c.magnitudeDbAt(f, sampleRate)
            }
            totalDb.toFloat()
        }
    }

    @Synchronized
    private fun recomputeCoefficients(resetDelayLines: Boolean = false) {
        val sr = configuredSampleRate.coerceAtLeast(8000)
        val newPreamp = 10.0.pow(_preampDb.value / 20.0)
        val newCoeffs = _bands.value
            .take(MAX_BANDS)
            .map { BiquadCoefficients.fromBand(it, sr) }
            .toTypedArray()
        val channels = channelCount.coerceAtLeast(1)
        val cur = snapshot
        val canReuseDelay = !resetDelayLines &&
            cur.coeffs.size == newCoeffs.size &&
            cur.channelCount == channels &&
            cur.z1.size == newCoeffs.size &&
            cur.z2.size == newCoeffs.size
        val newZ1 = if (canReuseDelay) cur.z1 else Array(newCoeffs.size) { DoubleArray(channels) }
        val newZ2 = if (canReuseDelay) cur.z2 else Array(newCoeffs.size) { DoubleArray(channels) }
        snapshot = FilterSnapshot(newCoeffs, newPreamp, channels, newZ1, newZ2)
    }

    @Synchronized
    private fun resetDelayLines() {
        val cur = snapshot
        val channels = channelCount.coerceAtLeast(1)
        snapshot = FilterSnapshot(
            coeffs = cur.coeffs,
            preampLinear = cur.preampLinear,
            channelCount = channels,
            z1 = Array(cur.coeffs.size) { DoubleArray(channels) },
            z2 = Array(cur.coeffs.size) { DoubleArray(channels) }
        )
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_16BIT
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        configuredSampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        recomputeCoefficients(resetDelayLines = true)
        SignalPathInspector.updateDspFormat(
            sampleRateHz = inputAudioFormat.sampleRate,
            formatLabel = if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) "32-bit Float PCM" else "16-bit PCM -> Float"
        )
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val out = replaceOutputBuffer(remaining)
        val snap = snapshot
        if (!_enabled.value || snap.coeffs.isEmpty()) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val coeffs = snap.coeffs
        val preamp = snap.preampLinear
        val chCount = snap.channelCount.coerceAtLeast(1)
        val state1 = snap.z1
        val state2 = snap.z2

        if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
            val totalSamples = remaining / 4
            var ch = 0
            for (s in 0 until totalSamples) {
                var x = inputBuffer.float.toDouble() * preamp
                for (b in coeffs.indices) {
                    val c = coeffs[b]
                    val y = c.b0 * x + state1[b][ch]
                    state1[b][ch] = c.b1 * x - c.a1 * y + state2[b][ch]
                    state2[b][ch] = c.b2 * x - c.a2 * y
                    x = y
                }
                out.putFloat(x.toFloat().coerceIn(-1f, 1f))
                ch = (ch + 1) % chCount
            }
        } else {
            // C.ENCODING_PCM_16BIT
            val totalSamples = remaining / 2
            var ch = 0
            for (s in 0 until totalSamples) {
                var x = (inputBuffer.short / 32768.0) * preamp
                for (b in coeffs.indices) {
                    val c = coeffs[b]
                    val y = c.b0 * x + state1[b][ch]
                    state1[b][ch] = c.b1 * x - c.a1 * y + state2[b][ch]
                    state2[b][ch] = c.b2 * x - c.a2 * y
                    x = y
                }
                val scaled = (x * 32767.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out.putShort(scaled.toShort())
                ch = (ch + 1) % chCount
            }
        }

        out.flip()
    }

    override fun onFlush() {
        resetDelayLines()
    }

    override fun onReset() {
        resetDelayLines()
    }
}
