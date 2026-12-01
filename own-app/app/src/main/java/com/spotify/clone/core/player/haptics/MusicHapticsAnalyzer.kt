package com.spotify.clone.core.player.haptics

import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class HapticMode(val displayName: String) {
    WHOLE_SONG("Whole Song"),
    BASS_AND_BEATS("Bass & Beats"),
    VOCALS_ONLY("Vocals Only")
}

enum class HapticIntensity(val displayName: String, val scale: Float) {
    LIGHT("Light", 0.45f),
    MEDIUM("Medium", 0.75f),
    STRONG("Strong", 1.0f)
}

data class HapticFrame(
    val amplitude: Int,
    val dominantHz: Float,
    val isTransientBeat: Boolean
)

/**
 * Frequency-band DSP analyzer for Music Haptics.
 * Extracts energy in the Bass/Kick band (40-130 Hz), Vocal presence band (300-3200 Hz),
 * or full-spectrum envelope for tactile playback feedback.
 */
class MusicHapticsAnalyzer {

    companion object {
        const val BASS_LOW_HZ = 40f
        const val BASS_HIGH_HZ = 130f
        const val VOCAL_LOW_HZ = 300f
        const val VOCAL_HIGH_HZ = 3200f
    }

    @Volatile
    private var previousEnergy = 0f

    /**
     * Analyzes an Android Visualizer FFT byte array and produces a [HapticFrame]
     * with amplitude in [0, 255].
     */
    @Synchronized
    fun analyzeFft(
        fftBytes: ByteArray,
        samplingRateHz: Int,
        mode: HapticMode,
        intensity: HapticIntensity
    ): HapticFrame {
        if (fftBytes.size < 4 || samplingRateHz <= 0) {
            return HapticFrame(amplitude = 0, dominantHz = 0f, isTransientBeat = false)
        }

        val binCount = fftBytes.size / 2
        val nyquistHz = samplingRateHz / 2f
        val hzPerBin = nyquistHz / binCount.coerceAtLeast(1)

        var bandEnergySum = 0f
        var bandBins = 0
        var peakMag = 0f
        var peakHz = 0f

        for (bin in 1 until binCount) {
            val reIdx = bin * 2
            val imIdx = reIdx + 1
            if (imIdx >= fftBytes.size) break

            val freqHz = bin * hzPerBin
            val inBand = when (mode) {
                HapticMode.BASS_AND_BEATS -> freqHz in BASS_LOW_HZ..BASS_HIGH_HZ
                HapticMode.VOCALS_ONLY -> freqHz in VOCAL_LOW_HZ..VOCAL_HIGH_HZ
                HapticMode.WHOLE_SONG -> freqHz in BASS_LOW_HZ..6000f
            }
            if (!inBand) continue

            val real = fftBytes[reIdx].toFloat()
            val imag = fftBytes[imIdx].toFloat()
            val mag = hypot(real, imag) / 128f

            bandEnergySum += mag * mag
            bandBins++

            if (mag > peakMag) {
                peakMag = mag
                peakHz = freqHz
            }
        }

        val rms = if (bandBins > 0) sqrt(bandEnergySum / bandBins) else 0f
        val isTransient = rms > (previousEnergy * 1.35f + 0.06f)
        previousEnergy = (previousEnergy * 0.72f) + (rms * 0.28f)

        val boost = if (isTransient && mode == HapticMode.BASS_AND_BEATS) 1.25f else 1.0f
        val normalized = (rms * 2.2f * boost * intensity.scale).coerceIn(0f, 1f)
        val amplitude = if (normalized < 0.08f) 0 else (normalized * 255f).roundToInt().coerceIn(1, 255)

        return HapticFrame(
            amplitude = amplitude,
            dominantHz = peakHz,
            isTransientBeat = isTransient
        )
    }

    @Synchronized
    fun reset() {
        previousEnergy = 0f
    }
}
