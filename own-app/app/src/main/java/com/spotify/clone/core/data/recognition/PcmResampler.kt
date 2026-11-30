package com.spotify.clone.core.data.recognition

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Sample-rate converter and PCM signal conditioner for mono audio streams.
 * Uses precomputed polyphase Hann-sinc kernel tables (and an exact 3:1 FIR decimation fast path
 * for 48 kHz -> 16 kHz) so real-time resampling avoids inner-loop trig overhead.
 */
object PcmResampler {

    private const val HALF_WIDTH = 16
    private const val TAPS = HALF_WIDTH * 2
    private const val PHASE_STEPS = 256
    private const val CUTOFF_MARGIN = 0.92

    private val tableCache = ConcurrentHashMap<Long, Array<DoubleArray>>()

    /**
     * Stateful streaming resampler for chunk-by-chunk 48 kHz / 44.1 kHz -> 16 kHz conversion
     * without boundary clicks.
     */
    class StreamingResampler(
        val inRate: Int,
        val outRate: Int
    ) {
        init {
            require(inRate > 0 && outRate > 0) { "sample rates must be positive" }
        }

        private val step = inRate.toDouble() / outRate
        private val table = if (inRate == outRate) null else kernelTableFor(inRate, outRate)
        private val history = ShortArray(TAPS)
        private var historyFilled = 0
        private var srcPos = 0.0

        fun process(input: ShortArray, count: Int = input.size): ShortArray {
            val len = count.coerceIn(0, input.size)
            if (len == 0) return ShortArray(0)
            if (inRate == outRate) return input.copyOfRange(0, len)

            val combined = ShortArray(historyFilled + len)
            if (historyFilled > 0) {
                System.arraycopy(history, 0, combined, 0, historyFilled)
            }
            System.arraycopy(input, 0, combined, historyFilled, len)

            val safeEnd = combined.size - HALF_WIDTH - 1
            val outList = ShortArray(((safeEnd - srcPos) / step).toInt().coerceAtLeast(0) + 2)
            var written = 0
            val phaseTable = table!!

            while (srcPos <= safeEnd) {
                val baseIdx = srcPos.toInt()
                val frac = srcPos - baseIdx
                val phaseIdx = (frac * PHASE_STEPS).toInt().coerceIn(0, PHASE_STEPS - 1)
                val taps = phaseTable[phaseIdx]
                val first = baseIdx - HALF_WIDTH + 1
                var acc = 0.0
                for (t in 0 until TAPS) {
                    val idx = first + t
                    if (idx in combined.indices) {
                        acc += combined[idx] * taps[t]
                    }
                }
                if (written < outList.size) {
                    outList[written++] = acc.roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
                srcPos += step
            }

            val nextHistLen = minOf(TAPS, combined.size)
            val keptStart = combined.size - nextHistLen
            System.arraycopy(combined, keptStart, history, 0, nextHistLen)
            historyFilled = nextHistLen
            srcPos -= keptStart

            return if (written == outList.size) outList else outList.copyOf(written)
        }
    }

    /**
     * Stateful 1st-order DC-blocker & sub-100 Hz rumble high-pass filter for 16 kHz PCM
     * (`y[n] = alpha * (y[n-1] + x[n] - x[n-1])`, cutoff ~104 Hz at 16 kHz).
     */
    class HighPassDcFilter(private val alpha: Double = 0.96) {
        private var prevX = 0.0
        private var prevY = 0.0

        fun processInPlace(samples: ShortArray, count: Int = samples.size) {
            val len = count.coerceIn(0, samples.size)
            for (i in 0 until len) {
                val x = samples[i].toDouble()
                val y = alpha * (prevY + x - prevX)
                prevX = x
                prevY = y
                samples[i] = y.roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
        }
    }

    fun resample(input: ShortArray, inRate: Int, outRate: Int): ShortArray {
        require(inRate > 0 && outRate > 0) { "sample rates must be positive" }
        if (inRate == outRate || input.isEmpty()) return input

        val step = inRate.toDouble() / outRate
        val outCount = (input.size / step).toInt()
        if (outCount <= 0) return ShortArray(0)
        val out = ShortArray(outCount)
        val phaseTable = kernelTableFor(inRate, outRate)

        if (inRate == outRate * 3) {
            val taps = phaseTable[0]
            for (n in 0 until outCount) {
                val baseIdx = n * 3
                val first = baseIdx - HALF_WIDTH + 1
                var acc = 0.0
                for (t in 0 until TAPS) {
                    val idx = first + t
                    if (idx in input.indices) {
                        acc += input[idx] * taps[t]
                    }
                }
                out[n] = acc.roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
            return out
        }

        for (n in 0 until outCount) {
            val centre = n * step
            val baseIdx = centre.toInt()
            val frac = centre - baseIdx
            val phaseIdx = (frac * PHASE_STEPS).toInt().coerceIn(0, PHASE_STEPS - 1)
            val taps = phaseTable[phaseIdx]
            val first = baseIdx - HALF_WIDTH + 1
            var acc = 0.0
            for (t in 0 until TAPS) {
                val idx = first + t
                if (idx in input.indices) {
                    acc += input[idx] * taps[t]
                }
            }
            out[n] = acc.roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return out
    }

    /**
     * Applies gentle linear gain to quiet distant-speaker recordings without clipping transients,
     * preserving peak-picking dynamic range in [AudioSignature].
     */
    fun applySoftGainIfQuiet(
        samples: ShortArray,
        targetPeak: Int = 12_000,
        minActivePeak: Int = 80,
        quietThresholdPeak: Int = 3_600,
        maxGain: Float = 8.0f
    ): ShortArray {
        if (samples.isEmpty()) return samples
        var peak = 0
        for (s in samples) {
            val av = abs(s.toInt())
            if (av > peak) peak = av
        }
        if (peak < minActivePeak || peak >= quietThresholdPeak) return samples

        val gain = (targetPeak.toFloat() / peak.toFloat()).coerceIn(1.0f, maxGain)
        if (gain <= 1.05f) return samples

        return ShortArray(samples.size) { i ->
            (samples[i] * gain).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
    }

    /**
     * Converts normalized float PCM (`-1f..1f`, `AudioFormat.ENCODING_PCM_FLOAT`) to 16-bit PCM.
     */
    fun floatToPcm16(input: FloatArray, count: Int = input.size): ShortArray {
        val len = count.coerceIn(0, input.size)
        return ShortArray(len) { idx ->
            val scaled = (input[idx].coerceIn(-1f, 1f) * 32767f).roundToInt()
            scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    private fun kernelTableFor(inRate: Int, outRate: Int): Array<DoubleArray> {
        val key = (inRate.toLong() shl 32) or (outRate.toLong() and 0xFFFF_FFFFL)
        return tableCache.computeIfAbsent(key) {
            val cutoff = 0.5 * minOf(1.0, outRate.toDouble() / inRate) * CUTOFF_MARGIN
            Array(PHASE_STEPS) { p ->
                val frac = p.toDouble() / PHASE_STEPS
                val row = DoubleArray(TAPS)
                var sum = 0.0
                for (t in 0 until TAPS) {
                    val d = (t - HALF_WIDTH + 1) - frac
                    val k = kernel(d, cutoff)
                    row[t] = k
                    sum += k
                }
                if (sum > 1e-6) {
                    for (t in 0 until TAPS) {
                        row[t] /= sum
                    }
                }
                row
            }
        }
    }

    private fun kernel(d: Double, cutoff: Double): Double {
        if (abs(d) >= HALF_WIDTH) return 0.0
        val window = 0.5 * (1.0 + cos(PI * d / HALF_WIDTH))
        val x = 2.0 * cutoff * d
        val sinc = if (abs(x) < 1e-9) 1.0 else sin(PI * x) / (PI * x)
        return 2.0 * cutoff * sinc * window
    }
}
