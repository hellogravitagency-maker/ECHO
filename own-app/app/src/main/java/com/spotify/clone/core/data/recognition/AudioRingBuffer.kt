package com.spotify.clone.core.data.recognition

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Thread-safe bounded rolling PCM buffer mirroring Shazam's ring-buffer transport (`q69` / `s69`).
 * Enables continuous audio recording while progressive recognition queries snapshot expanding windows.
 */
class AudioRingBuffer(
    val sampleRate: Int,
    maxSeconds: Float = 18.0f
) {
    private val capacity = (sampleRate * maxSeconds).toInt().coerceAtLeast(sampleRate)
    private val buffer = ShortArray(capacity)
    private var writePos = 0
    private var totalWritten = 0L

    @Synchronized
    fun append(samples: ShortArray, count: Int = samples.size) {
        val n = count.coerceIn(0, samples.size)
        for (i in 0 until n) {
            buffer[writePos] = samples[i]
            writePos = (writePos + 1) % capacity
        }
        totalWritten += n
    }

    @Synchronized
    fun availableSamples(): Int = minOf(totalWritten, capacity.toLong()).toInt()

    @Synchronized
    fun availableDurationMs(): Long = (availableSamples() * 1000L) / sampleRate

    @Synchronized
    fun totalCapturedMs(): Long = (totalWritten * 1000L) / sampleRate

    /**
     * Snapshots all currently buffered audio (up to [capacity] samples), in chronological order.
     */
    @Synchronized
    fun snapshotAll(): ShortArray = snapshotTailSamples(availableSamples())

    /**
     * Snapshots the most recent [seconds] of buffered audio in chronological order.
     */
    @Synchronized
    fun snapshotTail(seconds: Float): ShortArray {
        val desired = (sampleRate * seconds).toInt().coerceAtLeast(0)
        return snapshotTailSamples(minOf(desired, availableSamples()))
    }

    private fun snapshotTailSamples(count: Int): ShortArray {
        if (count <= 0) return ShortArray(0)
        val out = ShortArray(count)
        val start = Math.floorMod(writePos - count, capacity)
        val firstPart = minOf(count, capacity - start)
        System.arraycopy(buffer, start, out, 0, firstPart)
        if (firstPart < count) {
            System.arraycopy(buffer, 0, out, firstPart, count - firstPart)
        }
        return out
    }

    @Synchronized
    fun clear() {
        writePos = 0
        totalWritten = 0L
        buffer.fill(0)
    }

    companion object {
        data class SignalStats(
            val rmsNormalized: Double,
            val peakAbs: Int,
            val activeSampleRatio: Double,
            val isSilent: Boolean
        )

        /**
         * Measures digital audio activity. Intentionally uses a low digital-silence floor
         * (`peak < 65`) so quiet across-the-room speakers are boosted and fingerprinted
         * rather than mistakenly discarded before querying Shazam.
         */
        fun analyzeSignal(samples: ShortArray, activeThreshold: Int = 90): SignalStats {
            if (samples.isEmpty()) {
                return SignalStats(0.0, 0, 0.0, isSilent = true)
            }
            var sumSq = 0.0
            var peak = 0
            var active = 0
            for (s in samples) {
                val v = s.toInt()
                val av = abs(v)
                if (av > peak) peak = av
                if (av >= activeThreshold) active++
                sumSq += v.toDouble() * v.toDouble()
            }
            val rms = sqrt(sumSq / samples.size) / Short.MAX_VALUE.toDouble()
            val ratio = active.toDouble() / samples.size.toDouble()
            val silent = peak < 65 || (rms < 0.00045 && ratio < 0.005)
            return SignalStats(
                rmsNormalized = rms,
                peakAbs = peak,
                activeSampleRatio = ratio,
                isSilent = silent
            )
        }
    }
}
