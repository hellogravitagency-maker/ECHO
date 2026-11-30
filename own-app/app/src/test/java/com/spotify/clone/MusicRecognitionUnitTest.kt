package com.spotify.clone

import com.spotify.clone.core.data.recognition.AudioRingBuffer
import com.spotify.clone.core.data.recognition.AudioSignature
import com.spotify.clone.core.data.recognition.PcmResampler
import com.spotify.clone.core.data.recognition.PendingTag
import com.spotify.clone.core.data.recognition.PendingTagStore
import com.spotify.clone.core.data.recognition.RecognitionAudioSource
import com.spotify.clone.core.data.recognition.RecognitionHistoryStore
import com.spotify.clone.core.data.recognition.RecognizedHistoryItem
import com.spotify.clone.core.data.recognition.ShazamRecognitionClient
import com.spotify.clone.core.data.recognition.SpectralFft
import com.spotify.clone.core.data.recognition.TagMatchOutcome
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.sin

class MusicRecognitionUnitTest {

    private fun synthMultiTone(sampleRate: Int, seconds: Double, freqsHz: DoubleArray): ShortArray {
        val n = (sampleRate * seconds).toInt()
        return ShortArray(n) { i ->
            val t = i.toDouble() / sampleRate
            var sum = 0.0
            for (f in freqsHz) {
                sum += sin(2.0 * PI * f * t)
            }
            ((sum / freqsHz.size) * 18_000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    @Test
    fun `AudioSignature encodes valid Shazam binary container with CRC32 and peaks`() {
        val pcm = synthMultiTone(
            sampleRate = AudioSignature.SAMPLE_RATE,
            seconds = 3.5,
            freqsHz = doubleArrayOf(440.0, 980.0, 2200.0, 4100.0)
        )
        val uri = AudioSignature.toDataUri(pcm)
        assertTrue(uri.startsWith(AudioSignature.DATA_URI_PREFIX))

        val bytes = AudioSignature.encode(pcm)
        assertTrue("Signature payload should include header + body", bytes.size > 56)

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xCAFE2580.toInt(), buf.getInt(0))
        val storedCrc = buf.getInt(4)
        val bodySizePlus8 = buf.getInt(8)
        assertEquals(bytes.size - 48, bodySizePlus8)
        assertEquals(0x94119C00.toInt(), buf.getInt(12))
        assertEquals(3 shl 27, buf.getInt(28))
        assertEquals(0x40000000, buf.getInt(48))

        val actualCrc = CRC32().apply { update(bytes, 8, bytes.size - 8) }.value.toInt()
        assertEquals(storedCrc, actualCrc)
    }

    @Test
    fun `AudioSignature respects rolling window cap`() {
        val longPcm = synthMultiTone(AudioSignature.SAMPLE_RATE, 15.0, doubleArrayOf(660.0, 1800.0))
        val rollingBytes = AudioSignature.encode(longPcm, maxRollingSeconds = 6.0f)
        val trimmedPcm = longPcm.copyOfRange(longPcm.size - AudioSignature.SAMPLE_RATE * 6, longPcm.size)
        val exactBytes = AudioSignature.encode(trimmedPcm, maxRollingSeconds = 12.0f)
        assertEquals(exactBytes.size, rollingBytes.size)
        assertTrue(exactBytes.contentEquals(rollingBytes))
    }

    @Test
    fun `PcmResampler downsamples 44_1 kHz to 16 kHz and converts float PCM`() {
        val in44k = synthMultiTone(44_100, 1.0, doubleArrayOf(1000.0))
        val out16k = PcmResampler.resample(in44k, 44_100, 16_000)
        assertEquals(16_000.0, out16k.size.toDouble(), 2.0)

        val fft = SpectralFft(2048)
        val frame = DoubleArray(2048) { out16k[it].toDouble() }
        val power = DoubleArray(1025)
        fft.powerSpectrum(frame, power)
        val peakBin = power.indices.maxByOrNull { power[it] } ?: 0
        val peakHz = peakBin * (16_000.0 / 2048.0)
        assertEquals(1000.0, peakHz, 20.0)

        val converted = PcmResampler.floatToPcm16(floatArrayOf(-1.5f, -0.5f, 0f, 0.5f, 1.5f))
        assertEquals((-32767).toShort(), converted[0])
        assertEquals(0.toShort(), converted[2])
        assertEquals(32767.toShort(), converted[4])
    }

    @Test
    fun `AudioRingBuffer wraps chronologically and detects silence vs tone`() {
        val ring = AudioRingBuffer(sampleRate = 100, maxSeconds = 1.0f)
        val seq = ShortArray(150) { (it + 1).toShort() }
        ring.append(seq)
        assertEquals(100, ring.availableSamples())
        val snap = ring.snapshotAll()
        assertEquals(100, snap.size)
        assertEquals(51.toShort(), snap.first())
        assertEquals(150.toShort(), snap.last())

        val silent = ShortArray(1000) { 20 }
        assertTrue(AudioRingBuffer.analyzeSignal(silent).isSilent)
        val quietSpeaker = synthMultiTone(16_000, 0.2, doubleArrayOf(440.0)).map { (it / 100).toShort() }.toShortArray()
        assertFalse("Quiet room speaker should not be discarded as silence", AudioRingBuffer.analyzeSignal(quietSpeaker).isSilent)
        val tail = ShortArray(80) { (it + 1).toShort() }
        ring.clear()
        ring.append(tail)
        assertEquals(30, ring.snapshotTail(0.30f).size)
        assertEquals(80.toShort(), ring.snapshotTail(0.30f).last())
    }

    @Test
    fun `SpectralFft visualizer separates low and high frequency energy`() {
        val lowTone = synthMultiTone(44_100, 0.05, doubleArrayOf(180.0))
        val highTone = synthMultiTone(44_100, 0.05, doubleArrayOf(5000.0))
        val lowBands = SpectralFft.computeVisualizerBands(lowTone, lowTone.size, 44_100)
        val highBands = SpectralFft.computeVisualizerBands(highTone, highTone.size, 44_100)
        assertEquals(4, lowBands.size)
        assertTrue(lowBands[0] > lowBands[3])
        assertTrue(highBands[3] > highBands[0])
    }

    @Test
    fun `ShazamRecognitionClient parses track match, retry directive, and filters UNKNOWN confidence`() {
        val trackJson = """
            {
              "matches": [{"id": "123"}],
              "track": {
                "key": "559284",
                "title": "Blinding Lights",
                "subtitle": "The Weeknd",
                "url": "https://www.shazam.com/track/559284",
                "images": {"coverarthq": "https://is1-ssl.mzstatic.com/image/thumb/cover.jpg"},
                "genres": {"primary": "Pop"},
                "sections": [
                  {
                    "type": "SONG",
                    "metadata": [
                      {"title": "Album", "text": "After Hours"},
                      {"title": "Released", "text": "2020"}
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        val match = ShazamRecognitionClient.parseTagResponse(trackJson, "TAG-1") as TagMatchOutcome.Match
        assertEquals("Blinding Lights", match.song.title)
        assertEquals("The Weeknd", match.song.artist)
        assertEquals("After Hours", match.song.album)
        assertEquals("2020", match.song.releaseYear)
        assertEquals("Pop", match.song.genre)
        assertEquals("559284", match.song.trackKey)

        val retryJson = """
            {
              "results": {
                "matches": [],
                "retry": { "retryInMilliseconds": 1800 }
              }
            }
        """.trimIndent()
        val retry = ShazamRecognitionClient.parseTagResponse(retryJson) as TagMatchOutcome.Retry
        assertEquals(1800L, retry.retryInMs)

        val v17UnknownOnlyJson = """
            {
              "results": {
                "matches": [{"id": "s1"}]
              },
              "resources": {
                "shazamSongs": {
                  "s1": {
                    "meta": {"confidenceLevel": "UNKNOWN"},
                    "attributes": {"title": "Wrong Guess", "artist": "Nobody"}
                  }
                }
              }
            }
        """.trimIndent()
        assertEquals(TagMatchOutcome.NoMatch, ShazamRecognitionClient.parseTagResponse(v17UnknownOnlyJson))

        val v17HighMatchJson = """
            {
              "meta": {"tagId": "TAG-99"},
              "results": {
                "matches": [{"id": "s1"}, {"id": "s2"}]
              },
              "resources": {
                "shazamSongs": {
                  "s1": {
                    "meta": {"confidenceLevel": "UNKNOWN"},
                    "attributes": {"title": "Ignored", "artist": "A"}
                  },
                  "s2": {
                    "meta": {"confidenceLevel": "HIGH"},
                    "attributes": {
                      "title": "Levitating",
                      "artist": "Dua Lipa",
                      "album": "Future Nostalgia",
                      "artwork": {"url": "https://is1-ssl.mzstatic.com/art/{w}x{h}.jpg"},
                      "webUrl": "https://www.shazam.com/track/99"
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val v17Match = ShazamRecognitionClient.parseTagResponse(v17HighMatchJson) as TagMatchOutcome.Match
        assertEquals("Levitating", v17Match.song.title)
        assertEquals("Dua Lipa", v17Match.song.artist)
        assertEquals("Future Nostalgia", v17Match.song.album)
        assertEquals("https://is1-ssl.mzstatic.com/art/600x600.jpg", v17Match.song.coverUrl)
        assertEquals("TAG-99", v17Match.song.tagId)
    }

    @Test
    fun `ShazamRecognitionClient retries 429 and caches matches by signature`() = runTest {
        var calls = 0
        var lastBody = ""
        val client = ShazamRecognitionClient { _, body ->
            calls++
            lastBody = body
            if (calls == 1) {
                429 to "{}"
            } else {
                200 to """{"track":{"title":"Starboy","subtitle":"The Weeknd"}}"""
            }
        }
        val uri = "data:audio/vnd.shazam.sig;base64,AAAA"
        val first = client.recognizeStep(uri, 4500L, RecognitionAudioSource.INTERNAL, "TAG-A")
        assertTrue(first is TagMatchOutcome.Match)
        assertEquals("Starboy", (first as TagMatchOutcome.Match).song.title)
        assertEquals(2, calls)
        assertEquals("INTERNAL", JSONObject(lastBody).getJSONObject("signature").getString("audiosource"))

        val cached = client.recognizeStep(uri, 4500L, RecognitionAudioSource.INTERNAL, "TAG-A")
        assertTrue(cached is TagMatchOutcome.Match)
        assertEquals(2, calls)
    }

    @Test
    fun `PendingTagStore roundtrips valid signature entries and filters malformed items`() {
        val items = listOf(
            PendingTag(
                tagId = "T1",
                signatureUri = "${AudioSignature.DATA_URI_PREFIX}AQID",
                sampleMs = 5000L,
                audioSource = RecognitionAudioSource.MICROPHONE,
                createdAtMs = 1_700_000_000_000L
            ),
            PendingTag(
                tagId = "BAD",
                signatureUri = "not-a-sig-uri",
                sampleMs = 5000L,
                audioSource = RecognitionAudioSource.MICROPHONE,
                createdAtMs = 1_700_000_000_000L
            )
        )
        val raw = PendingTagStore.serialize(items)
        val parsed = PendingTagStore.deserialize(raw)
        assertEquals(1, parsed.size)
        assertEquals("T1", parsed[0].tagId)
        assertEquals(5000L, parsed[0].sampleMs)
    }

    @Test
    fun `StreamingResampler, HighPassDcFilter, and quiet gain preserve audio fidelity`() {
        val in48k = synthMultiTone(48_000, 1.0, doubleArrayOf(880.0))
        val streamer = PcmResampler.StreamingResampler(48_000, 16_000)
        val chunks = ArrayList<Short>()
        var idx = 0
        while (idx < in48k.size) {
            val end = minOf(in48k.size, idx + 2048)
            val slice = in48k.copyOfRange(idx, end)
            streamer.process(slice).forEach { chunks.add(it) }
            idx = end
        }
        val out16k = chunks.toShortArray()
        assertTrue(out16k.size in 15_900..16_010)

        val fft = SpectralFft(2048)
        val frame = DoubleArray(2048) { out16k[it + 512].toDouble() }
        val power = DoubleArray(1025)
        fft.powerSpectrum(frame, power)
        val peakHz = (power.indices.maxByOrNull { power[it] } ?: 0) * (16_000.0 / 2048.0)
        assertEquals(880.0, peakHz, 16.0)

        // DC + 880 Hz signal -> DC component is stripped cleanly while 880 Hz passes
        val dcPlusTone = ShortArray(4096) { i ->
            (6000 + out16k[i]).coerceIn(-32767, 32767).toShort()
        }
        PcmResampler.HighPassDcFilter(0.96).processInPlace(dcPlusTone)
        val meanAfter = dcPlusTone.drop(1024).map { it.toDouble() }.average()
        assertTrue("DC offset should be removed (<100), was $meanAfter", kotlin.math.abs(meanAfter) < 100.0)

        // Soft gain scales quiet recordings toward usable dynamic range without clipping
        val quiet = ShortArray(2048) { i -> (out16k[i] / 25).toShort() }
        val boosted = PcmResampler.applySoftGainIfQuiet(quiet)
        val maxBoosted = boosted.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("Boosted peak should rise into healthy range: $maxBoosted", maxBoosted > 5_000)
    }

    @Test
    fun `IncrementalSession matches batch AudioSignature and trims leading silence`() {
        val tone = synthMultiTone(AudioSignature.SAMPLE_RATE, 3.5, doubleArrayOf(500.0, 1200.0, 2600.0))
        val batchBytes = AudioSignature.encode(tone, maxRollingSeconds = 12.0f)

        val session = AudioSignature.IncrementalSession(maxRollingSeconds = 12.0f)
        var pos = 0
        while (pos < tone.size) {
            val len = minOf(973, tone.size - pos)
            val chunk = tone.copyOfRange(pos, pos + len)
            session.flow(chunk)
            pos += len
        }
        val incBytes = session.snapshotBytes()
        assertTrue("Incremental signature must match batch encoding", batchBytes.contentEquals(incBytes))

        val withSilence = ShortArray(AudioSignature.SAMPLE_RATE + tone.size) { i ->
            if (i < AudioSignature.SAMPLE_RATE) 0 else tone[i - AudioSignature.SAMPLE_RATE]
        }
        val trimmed = AudioSignature.trimLeadingSilence(withSilence)
        assertEquals(tone.size, trimmed.size)
    }

    @Test
    fun `RecognitionHistoryStore roundtrips recognized track entries`() {
        val items = listOf(
            RecognizedHistoryItem(
                id = "shazam_1",
                title = "Blinding Lights",
                artist = "The Weeknd",
                album = "After Hours",
                coverUrl = "https://example.com/art.jpg",
                shazamUrl = "https://www.shazam.com/track/1",
                releaseYear = "2020",
                genre = "Pop",
                sourceLabel = "Shazam Fingerprint · Mic",
                confidence = 0.97f,
                identifiedAtMs = 1_700_000_000_000L
            )
        )
        val parsed = RecognitionHistoryStore.deserialize(RecognitionHistoryStore.serialize(items))
        assertEquals(1, parsed.size)
        assertEquals("Blinding Lights", parsed[0].title)
        assertEquals("After Hours", parsed[0].album)
        assertEquals("2020", parsed[0].releaseYear)
    }
}
