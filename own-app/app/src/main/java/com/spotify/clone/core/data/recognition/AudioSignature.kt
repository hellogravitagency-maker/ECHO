package com.spotify.clone.core.data.recognition

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max

/**
 * Generates Shazam-compatible spectral-peak acoustic fingerprints (`data:audio/vnd.shazam.sig;base64,...`).
 *
 * Expects mono 16-bit PCM at [SAMPLE_RATE] (16 kHz). Every [HOP] samples a Hann-windowed [FRAME]-point
 * FFT spectrum is computed; local time-frequency maxima are refined via parabolic log-magnitude
 * interpolation to 1/64-bin resolution, grouped across 4 frequency bands (250–5500 Hz), and serialized
 * into Shazam's little-endian container with CRC-32 checksum.
 */
object AudioSignature {

    const val SAMPLE_RATE = 16_000
    const val DATA_URI_PREFIX = "data:audio/vnd.shazam.sig;base64,"

    private const val FRAME = 2048
    private const val HOP = 128
    private const val BINS = FRAME / 2 + 1
    private const val HISTORY = 256

    private const val PEAK_LAG = 46
    private const val ENVELOPE_LAG = 49
    private const val MIN_POWER = 1.0 / 64.0
    private const val POWER_SCALE = 1.0 / (1 shl 17)

    private val SMOOTHING_FRAMES = intArrayOf(-1, -3, -6)
    private val SAME_FRAME_NEIGHBOURS = intArrayOf(-10, -7, -4, -3, 1, 2, 5, 8)
    private val OTHER_FRAME_OFFSETS = intArrayOf(-53, -45, 165, 172, 179, 186, 193, 200, 214, 221, 228, 235, 242, 249)

    private const val LOWEST_HZ = 250.0
    private val BAND_EDGES_HZ = doubleArrayOf(520.0, 1450.0, 3500.0, 5500.0)

    private const val HEADER_BYTES = 48
    private const val RATE_ID = 3 // 16 kHz entry in SigX SampleRate table
    private const val MAGIC_FILE = 0xCAFE2580.toInt()
    private const val MAGIC_SECTION = 0x94119C00.toInt()
    private const val MAGIC_BODY = 0x40000000
    private const val BAND_TAG = 0x60030040

    private val hann = DoubleArray(FRAME) { 0.5 * (1.0 - cos(2.0 * PI * (it + 1) / (FRAME + 1))) }

    private class Peak(val frame: Int, val magnitude: Int, val bin: Int)

    /**
     * Stateful incremental acoustic fingerprinter mirroring `com.shazam.sigx.SigX`
     * (`SigType.ROLLING_WINDOW` + `flow(...)` + `getSignature()`).
     *
     * Avoids recomputing FFTs from `t = 0` on each progressive recognition attempt, allowing
     * sub-millisecond snapshot generation as audio streams in.
     */
    class IncrementalSession(private val maxRollingSeconds: Float = 12.0f) {
        private val fft = SpectralFft(FRAME)
        private val spectra = Array(HISTORY) { DoubleArray(BINS) }
        private val envelopes = Array(HISTORY) { DoubleArray(BINS) }
        private val frameBuf = DoubleArray(FRAME)
        private val powerBuf = DoubleArray(BINS)
        private val envelopeBuf = DoubleArray(BINS)

        private val pcmTail = ShortArray(FRAME * 4)
        private var pcmTailSize = 0
        private var nextEnd = HOP
        private var totalSamplesFed = 0L
        private var writtenFrames = 0

        private val bands = Array(BAND_EDGES_HZ.size) { ArrayDeque<Peak>() }
        private val maxRollingFrames = ((maxRollingSeconds * SAMPLE_RATE) / HOP).toInt().coerceAtLeast(1)

        @Synchronized
        fun flow(pcm16k: ShortArray, count: Int = pcm16k.size) {
            val len = count.coerceIn(0, pcm16k.size)
            if (len == 0) return

            var offset = 0
            while (offset < len) {
                val space = pcmTail.size - pcmTailSize
                val chunk = minOf(space, len - offset)
                System.arraycopy(pcm16k, offset, pcmTail, pcmTailSize, chunk)
                pcmTailSize += chunk
                totalSamplesFed += chunk
                offset += chunk

                processAvailableHops()
            }
        }

        private fun processAvailableHops() {
            while (nextEnd <= pcmTailSize) {
                val beginSample = nextEnd - FRAME
                for (i in 0 until FRAME) {
                    val idx = beginSample + i
                    frameBuf[i] = if (idx >= 0) pcmTail[idx] * hann[i] else 0.0
                }
                fft.powerSpectrum(frameBuf, powerBuf)
                val spectrum = spectra[writtenFrames % HISTORY]
                for (k in 0 until BINS) {
                    spectrum[k] = max(powerBuf[k] * POWER_SCALE, 1e-10)
                }

                spectrum.copyInto(envelopeBuf)
                for (k in 0 until BINS - 2) {
                    envelopeBuf[k] = max(envelopeBuf[k], max(envelopeBuf[k + 1], envelopeBuf[k + 2]))
                }
                for (k in 0 until BINS) {
                    var running = envelopeBuf[k]
                    for (back in SMOOTHING_FRAMES) {
                        val past = envelopes[Math.floorMod(writtenFrames + back, HISTORY)]
                        if (past[k] > running) running = past[k]
                        past[k] = running
                    }
                }
                envelopeBuf.copyInto(envelopes[writtenFrames % HISTORY])
                writtenFrames++

                if (writtenFrames > PEAK_LAG) {
                    pickPeaksIntoDeques(writtenFrames, spectra, envelopes, bands)
                    val oldestAllowedFrame = writtenFrames - PEAK_LAG - maxRollingFrames
                    for (b in bands) {
                        while (b.isNotEmpty() && b.first().frame < oldestAllowedFrame) {
                            b.removeFirst()
                        }
                    }
                }

                nextEnd += HOP
            }

            val discard = (nextEnd - FRAME).coerceAtLeast(0)
            if (discard > 0) {
                val remaining = (pcmTailSize - discard).coerceAtLeast(0)
                if (remaining > 0) {
                    System.arraycopy(pcmTail, discard, pcmTail, 0, remaining)
                }
                pcmTailSize = remaining
                nextEnd -= discard
            }
        }

        @Synchronized
        fun accumulatedMs(): Long = (totalSamplesFed * 1000L) / SAMPLE_RATE

        @Synchronized
        fun snapshotDataUri(windowSeconds: Float? = null): String =
            DATA_URI_PREFIX + Base64.getEncoder().encodeToString(snapshotBytes(windowSeconds))

        @Synchronized
        fun snapshotBytes(windowSeconds: Float? = null): ByteArray {
            val latestFrame = (writtenFrames - PEAK_LAG).coerceAtLeast(0)
            val spanFrames = if (windowSeconds != null) {
                ((windowSeconds.coerceAtLeast(0.5f) * SAMPLE_RATE) / HOP).toInt()
            } else {
                maxRollingFrames
            }
            val startFrame = (latestFrame - spanFrames).coerceAtLeast(0)

            val sliced = Array(BAND_EDGES_HZ.size) { bIdx ->
                val list = ArrayList<Peak>()
                for (p in bands[bIdx]) {
                    if (p.frame >= startFrame) {
                        list.add(Peak(p.frame - startFrame, p.magnitude, p.bin))
                    }
                }
                list
            }
            val totalAligned = (totalSamplesFed.toInt() / HOP) * HOP
            val sampleCount = minOf(totalAligned, spanFrames * HOP).coerceAtLeast(FRAME)
            return serialise(sliced, sampleCount)
        }
    }

    /**
     * Produces a `data:audio/vnd.shazam.sig;base64,...` URI from 16 kHz mono PCM-16 samples.
     * Supports rolling window trimming via [maxRollingSeconds] (mirroring `SigType.ROLLING_WINDOW`).
     */
    fun toDataUri(pcm16k: ShortArray, maxRollingSeconds: Float = 12.0f): String =
        DATA_URI_PREFIX + Base64.getEncoder().encodeToString(encode(pcm16k, maxRollingSeconds))

    internal fun encode(pcm16k: ShortArray, maxRollingSeconds: Float = 12.0f): ByteArray {
        val maxSamples = (SAMPLE_RATE * maxRollingSeconds).toInt().coerceAtLeast(FRAME)
        val window = if (pcm16k.size > maxSamples) {
            pcm16k.copyOfRange(pcm16k.size - maxSamples, pcm16k.size)
        } else {
            pcm16k
        }
        require(window.size >= FRAME) { "Need at least $FRAME samples at $SAMPLE_RATE Hz" }
        val bands = Array(BAND_EDGES_HZ.size) { ArrayList<Peak>() }
        extractPeaks(window, bands)
        return serialise(bands, (window.size / HOP) * HOP)
    }

    /**
     * Trims leading dead silence so button-tap / walk-up delay doesn't dilute short early windows.
     */
    fun trimLeadingSilence(
        pcm16k: ShortArray,
        minRemainingSamples: Int = FRAME * 2,
        minActivePeak: Int = 120,
        maxTrimSamples: Int = SAMPLE_RATE * 3
    ): ShortArray {
        if (pcm16k.size <= minRemainingSamples) return pcm16k
        val step = SAMPLE_RATE / 10 // 100 ms blocks
        val limit = minOf(maxTrimSamples, pcm16k.size - minRemainingSamples)
        var firstActiveIdx = 0
        var i = 0
        while (i + step <= limit) {
            var blockPeak = 0
            for (j in i until i + step) {
                val av = abs(pcm16k[j].toInt())
                if (av > blockPeak) blockPeak = av
            }
            if (blockPeak >= minActivePeak) {
                firstActiveIdx = i
                break
            }
            firstActiveIdx = i + step
            i += step
        }
        return if (firstActiveIdx > 0) pcm16k.copyOfRange(firstActiveIdx, pcm16k.size) else pcm16k
    }

    private fun extractPeaks(pcm: ShortArray, bands: Array<ArrayList<Peak>>) {
        val fft = SpectralFft(FRAME)
        val spectra = Array(HISTORY) { DoubleArray(BINS) }
        val envelopes = Array(HISTORY) { DoubleArray(BINS) }
        val frame = DoubleArray(FRAME)
        val power = DoubleArray(BINS)
        val envelope = DoubleArray(BINS)

        var written = 0
        var end = HOP
        while (end <= pcm.size) {
            val begin = end - FRAME
            for (i in 0 until FRAME) {
                val src = begin + i
                frame[i] = if (src >= 0) pcm[src] * hann[i] else 0.0
            }
            fft.powerSpectrum(frame, power)
            val spectrum = spectra[written % HISTORY]
            for (k in 0 until BINS) {
                spectrum[k] = max(power[k] * POWER_SCALE, 1e-10)
            }

            spectrum.copyInto(envelope)
            for (k in 0 until BINS - 2) {
                envelope[k] = max(envelope[k], max(envelope[k + 1], envelope[k + 2]))
            }
            for (k in 0 until BINS) {
                var running = envelope[k]
                for (back in SMOOTHING_FRAMES) {
                    val past = envelopes[Math.floorMod(written + back, HISTORY)]
                    if (past[k] > running) running = past[k]
                    past[k] = running
                }
            }
            envelope.copyInto(envelopes[written % HISTORY])
            written++

            if (written > PEAK_LAG) {
                pickPeaksIntoLists(written, spectra, envelopes, bands)
            }
            end += HOP
        }
    }

    private fun pickPeaksIntoLists(
        written: Int,
        spectra: Array<DoubleArray>,
        envelopes: Array<DoubleArray>,
        bands: Array<ArrayList<Peak>>
    ) {
        pickPeaksCore(written, spectra, envelopes) { band, peak ->
            bands[band].add(peak)
        }
    }

    private fun pickPeaksIntoDeques(
        written: Int,
        spectra: Array<DoubleArray>,
        envelopes: Array<DoubleArray>,
        bands: Array<ArrayDeque<Peak>>
    ) {
        pickPeaksCore(written, spectra, envelopes) { band, peak ->
            bands[band].addLast(peak)
        }
    }

    private inline fun pickPeaksCore(
        written: Int,
        spectra: Array<DoubleArray>,
        envelopes: Array<DoubleArray>,
        emit: (band: Int, peak: Peak) -> Unit
    ) {
        val spectrum = spectra[Math.floorMod(written - PEAK_LAG, HISTORY)]
        val envelope = envelopes[Math.floorMod(written - ENVELOPE_LAG, HISTORY)]
        val frameNumber = written - PEAK_LAG

        for (bin in 10 until BINS - 8) {
            val power = spectrum[bin]
            if (power < MIN_POWER || power < envelope[bin]) continue

            var ceiling = 0.0
            for (n in SAME_FRAME_NEIGHBOURS) {
                if (envelope[bin + n] > ceiling) ceiling = envelope[bin + n]
            }
            if (power <= ceiling) continue
            for (n in OTHER_FRAME_OFFSETS) {
                val v = envelopes[Math.floorMod(written + n, HISTORY)][bin - 1]
                if (v > ceiling) ceiling = v
            }
            if (power <= ceiling) continue

            val below = logLevel(spectrum[bin - 1])
            val above = logLevel(spectrum[bin + 1])
            val level = logLevel(power)
            val curvature = level * 2.0 - below - above
            if (curvature <= 0.0) continue

            val refinedBin = bin * 64.0 + (above - below) * 32.0 / curvature
            val hz = refinedBin * (SAMPLE_RATE / 2.0 / (FRAME / 2) / 64.0)

            if (hz < LOWEST_HZ || hz > BAND_EDGES_HZ.last()) continue
            val band = BAND_EDGES_HZ.indexOfFirst { hz < it }.let { if (it < 0) BAND_EDGES_HZ.lastIndex else it }
            emit(
                band,
                Peak(
                    frame = frameNumber,
                    magnitude = level.toInt().coerceIn(0, 0xFFFF),
                    bin = refinedBin.toInt().coerceIn(0, 0xFFFF)
                )
            )
        }
    }

    private fun logLevel(power: Double) = ln(max(MIN_POWER, power)) * 1477.3 + 6144.0

    private fun serialise(bands: Array<out List<Peak>>, sampleCount: Int): ByteArray {
        val contents = ByteArrayOutputStream()
        bands.forEachIndexed { index, peaks ->
            if (peaks.isEmpty()) return@forEachIndexed
            val encoded = encodePeaks(peaks)
            contents.putInt(BAND_TAG + index)
            contents.putInt(encoded.size)
            contents.write(encoded)
            repeat(Math.floorMod(-encoded.size, 4)) { contents.write(0) }
        }
        val body = contents.toByteArray()

        val out = ByteArrayOutputStream(HEADER_BYTES + 8 + body.size)
        out.putInt(MAGIC_FILE)
        out.putInt(0) // CRC-32 placeholder
        out.putInt(body.size + 8)
        out.putInt(MAGIC_SECTION)
        repeat(3) { out.putInt(0) }
        out.putInt(RATE_ID shl 27)
        repeat(2) { out.putInt(0) }
        out.putInt((sampleCount + SAMPLE_RATE * 0.24).toInt())
        out.putInt((15 shl 19) + 0x40000)
        out.putInt(MAGIC_BODY)
        out.putInt(body.size + 8)
        out.write(body)

        val bytes = out.toByteArray()
        val crc = CRC32().apply { update(bytes, 8, bytes.size - 8) }.value.toInt()
        for (i in 0 until 4) {
            bytes[4 + i] = (crc ushr (8 * i)).toByte()
        }
        return bytes
    }

    private fun encodePeaks(peaks: List<Peak>): ByteArray {
        val out = ByteArrayOutputStream()
        var previous = 0
        for (p in peaks) {
            if (p.frame - previous >= 255) {
                out.write(0xFF)
                out.putInt(p.frame)
                previous = p.frame
            }
            out.write(p.frame - previous)
            out.putShort(p.magnitude)
            out.putShort(p.bin)
            previous = p.frame
        }
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.putInt(v: Int) {
        for (i in 0 until 4) write(v ushr (8 * i))
    }

    private fun ByteArrayOutputStream.putShort(v: Int) {
        write(v)
        write(v ushr 8)
    }
}
