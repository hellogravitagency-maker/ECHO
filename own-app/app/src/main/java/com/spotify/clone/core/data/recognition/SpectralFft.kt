package com.spotify.clone.core.data.recognition

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln1p
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * In-place radix-2 Cooley-Tukey FFT with precomputed twiddle and bit-reversal tables.
 * Mirrors the spectral analysis stage used by acoustic fingerprinting and live UI visualizers.
 */
internal class SpectralFft(private val size: Int) {

    init {
        require(size >= 2 && (size and (size - 1)) == 0) { "FFT size must be a power of two" }
    }

    private val cosTable = DoubleArray(size / 2) { cos(-2.0 * PI * it / size) }
    private val sinTable = DoubleArray(size / 2) { sin(-2.0 * PI * it / size) }
    private val reversed = IntArray(size).also { table ->
        val bits = Integer.numberOfTrailingZeros(size)
        for (i in 0 until size) {
            table[i] = Integer.reverse(i) ushr (32 - bits)
        }
    }

    private val re = DoubleArray(size)
    private val im = DoubleArray(size)

    /**
     * Computes `|X[k]|^2` for `k in 0..(size / 2)` into [power] from real-valued [frame].
     */
    fun powerSpectrum(frame: DoubleArray, power: DoubleArray) {
        for (i in 0 until size) {
            re[reversed[i]] = frame[i]
            im[reversed[i]] = 0.0
        }
        var span = 1
        while (span < size) {
            val stride = size / (span * 2)
            var start = 0
            while (start < size) {
                for (k in 0 until span) {
                    val wr = cosTable[k * stride]
                    val wi = sinTable[k * stride]
                    val a = start + k
                    val b = a + span
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                }
                start += span * 2
            }
            span *= 2
        }
        for (k in 0..size / 2) {
            power[k] = re[k] * re[k] + im[k] * im[k]
        }
    }

    companion object {
        private val VISUALIZER_EDGES_HZ = doubleArrayOf(80.0, 320.0, 1200.0, 3600.0, 8000.0)

        /**
         * Computes 4 normalized (`0f..1f`) frequency-band magnitudes from raw PCM-16 samples
         * for responsive UI animation (inspired by Shazam's `setupSpectralOutput(4, ...)`).
         */
        fun computeVisualizerBands(
            samples: ShortArray,
            count: Int,
            sampleRate: Int,
            fft: SpectralFft = SpectralFft(512)
        ): List<Float> {
            val fftSize = fft.size
            if (count <= 0) return listOf(0f, 0f, 0f, 0f)
            val window = DoubleArray(fftSize)
            val usable = minOf(count, fftSize)
            val offset = count - usable
            for (i in 0 until usable) {
                val hann = 0.5 * (1.0 - cos(2.0 * PI * i / (usable - 1).coerceAtLeast(1)))
                window[i] = (samples[offset + i] / 32767.0) * hann
            }
            val power = DoubleArray(fftSize / 2 + 1)
            fft.powerSpectrum(window, power)

            val binHz = sampleRate.toDouble() / fftSize
            return List(4) { band ->
                val lowBin = (VISUALIZER_EDGES_HZ[band] / binHz).toInt().coerceIn(1, power.lastIndex)
                val highBin = (VISUALIZER_EDGES_HZ[band + 1] / binHz).toInt().coerceIn(lowBin, power.lastIndex)
                var sum = 0.0
                for (b in lowBin..highBin) {
                    sum += power[b]
                }
                val avgMag = sqrt(sum / (highBin - lowBin + 1).coerceAtLeast(1))
                (ln1p(avgMag * 6.0) / 3.2).toFloat().coerceIn(0.05f, 1f)
            }
        }
    }
}
