package com.spotify.clone

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.spotify.clone.core.player.dsp.AdvancedEqualizer
import com.spotify.clone.core.player.dsp.ClarityPreset
import com.spotify.clone.core.player.dsp.ClarityProcessor
import com.spotify.clone.core.player.dsp.FilterType
import com.spotify.clone.core.player.dsp.LoudnessMode
import com.spotify.clone.core.player.dsp.LoudnessNormalizer
import com.spotify.clone.core.player.dsp.ParametricBand
import com.spotify.clone.core.player.dsp.ParametricEqualizer
import com.spotify.clone.core.player.dsp.SignalPathInspector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@UnstableApi
class DspEngineUnitTest {

    private fun createFloatSineBuffer(
        frequencyHz: Double,
        sampleRate: Int,
        frameCount: Int,
        amplitude: Float = 0.25f
    ): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(frameCount * 2 * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frameCount) {
            val sample = (amplitude * sin(2.0 * PI * frequencyHz * i / sampleRate)).toFloat()
            buf.putFloat(sample)
            buf.putFloat(sample)
        }
        buf.flip()
        return buf
    }

    private fun computeRms(floatBuffer: ByteBuffer): Double {
        val dup = floatBuffer.duplicate().order(ByteOrder.nativeOrder())
        var sumSq = 0.0
        var count = 0
        while (dup.remaining() >= 4) {
            val s = dup.float.toDouble()
            sumSq += s * s
            count++
        }
        return if (count == 0) 0.0 else sqrt(sumSq / count)
    }

    @Test
    fun testParametricEqualizerBoostsTargetFrequency() {
        val eq = ParametricEqualizer()
        eq.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        eq.flush()

        eq.setEnabled(true)
        eq.setPreampDb(0f)
        eq.setBands(
            listOf(
                ParametricBand(
                    id = "boost_1k",
                    type = FilterType.PEAKING,
                    frequencyHz = 1000f,
                    gainDb = 6.0f,
                    q = 1.41f,
                    enabled = true
                )
            )
        )

        val input = createFloatSineBuffer(1000.0, 48_000, 4096, amplitude = 0.2f)
        val inputRms = computeRms(input)

        eq.queueInput(input)
        val output = eq.output
        val outputRms = computeRms(output)

        assertTrue("Expected 1kHz RMS to increase after +6dB peaking boost", outputRms > inputRms * 1.4)

        val response = eq.computeFrequencyResponse(floatArrayOf(1000f), 48_000)
        assertEquals(6.0f, response[0], 0.35f)
    }

    @Test
    fun testParametricEqualizerMaxBandsAndJsonSerialization() {
        val eq = ParametricEqualizer()
        val bands = (1..25).map { idx ->
            ParametricBand(
                id = "b_$idx",
                type = FilterType.PEAKING,
                frequencyHz = (50 * idx).toFloat(),
                gainDb = 2.0f,
                q = 1.5f
            )
        }
        eq.setBands(bands)
        assertEquals(ParametricEqualizer.MAX_BANDS, eq.bands.value.size)
        assertFalse(eq.addBand(ParametricBand(id = "overflow")))

        val json = ParametricEqualizer.bandsToJson(bands)
        assertTrue(json.startsWith("["))
        assertTrue(json.contains("\"id\":\"b_1\""))
        assertFalse(json.contains("\"id\":\"b_21\""))

        eq.resetBands()
        assertEquals(5, eq.bands.value.size)
    }

    @Test
    fun testClarityProcessorPresetsAndLimiter() {
        val clarity = ClarityProcessor()
        clarity.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        clarity.flush()

        clarity.setEnabled(true)
        clarity.setPreset(ClarityPreset.HEADPHONE)
        clarity.setWetDry(0.8f)

        val loudInput = createFloatSineBuffer(3200.0, 48_000, 2048, amplitude = 0.95f)
        clarity.queueInput(loudInput)
        val output = clarity.output
        assertTrue(output.remaining() > 0)

        val dup = output.duplicate().order(ByteOrder.nativeOrder())
        while (dup.remaining() >= 4) {
            val sample = dup.float
            assertTrue("Sample exceeded limiter ceiling: $sample", abs(sample) <= 1.0f)
        }
    }

    @Test
    fun testLoudnessNormalizerTrackAndOffModes() {
        val normalizer = LoudnessNormalizer()
        normalizer.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        normalizer.flush()

        normalizer.setMode(LoudnessMode.TRACK)
        normalizer.setPreampDb(0f)

        val quietInput = createFloatSineBuffer(1000.0, 48_000, 8192, amplitude = 0.05f)
        val quietRms = computeRms(quietInput)
        normalizer.queueInput(quietInput)
        val normalizedRms = computeRms(normalizer.output)

        assertTrue("Expected quiet signal to be boosted toward -14 LUFS", normalizedRms > quietRms)

        normalizer.setMode(LoudnessMode.OFF)
        normalizer.flush()
        val bypassInput = createFloatSineBuffer(1000.0, 48_000, 1024, amplitude = 0.2f)
        val bypassInRms = computeRms(bypassInput)
        normalizer.queueInput(bypassInput)
        val bypassOutRms = computeRms(normalizer.output)
        assertEquals(bypassInRms, bypassOutRms, 0.001)
    }

    @Test
    fun testAdvancedEqualizerBuiltInPresetsAndSignalPath() {
        assertEquals(15, AdvancedEqualizer.ISO_FREQUENCIES_HZ.size)
        assertEquals(15, AdvancedEqualizer.ISO_LABELS.size)
        assertEquals(12, AdvancedEqualizer.BUILT_IN_PRESETS.size)

        AdvancedEqualizer.BUILT_IN_PRESETS.forEach { preset ->
            assertEquals("Preset ${preset.name} must have 15 bands", 15, preset.bands.size)
            preset.bands.forEach { gain ->
                assertTrue(gain in -12f..12f)
            }
        }

        SignalPathInspector.updateSource("FLAC", 96_000, 24, 1411)
        SignalPathInspector.refreshStages(
            graphicEqActive = false,
            parametricActive = false,
            autoEqActive = false,
            clarityActive = false,
            loudnessMode = "OFF"
        )
        val path = SignalPathInspector.signalPath.value
        assertEquals("FLAC", path.sourceCodec)
        assertEquals(96_000, path.sourceSampleRateHz)
        assertFalse(path.stages.isEmpty())
    }

    @Test
    fun testLoudnessNormalizerUnityBypassWhenDisabled() {
        val normalizer = LoudnessNormalizer()
        normalizer.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        normalizer.flush()
        normalizer.setMode(LoudnessMode.TRACK)
        normalizer.setPreampDb(0f)
        normalizer.setNormalizationEnabled(false)

        val input = createFloatSineBuffer(1000.0, 48_000, 2048, amplitude = 0.1f)
        val inRms = computeRms(input)
        normalizer.queueInput(input)
        val outRms = computeRms(normalizer.output)

        assertEquals(inRms, outRms, 0.0005)
    }
}
