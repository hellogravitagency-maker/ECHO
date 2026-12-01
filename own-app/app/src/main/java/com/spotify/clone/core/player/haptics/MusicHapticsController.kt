package com.spotify.clone.core.player.haptics

import android.content.Context
import android.media.audiofx.Visualizer
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Controls tactile Music Haptics synchronized to live audio FFT energy bands.
 * Safely degrades on devices without amplitude control or when audio/vibration permissions
 * are unavailable.
 */
class MusicHapticsController(context: Context) {

    companion object {
        private const val TAG = "EchoMusicHaptics"
        private const val HAPTIC_PULSE_MS = 32L
        private const val MIN_PULSE_INTERVAL_MS = 45L
    }

    private val appContext = context.applicationContext
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val analyzer = MusicHapticsAnalyzer()
    private var visualizer: Visualizer? = null
    private var lastAudioSessionId: Int = 0
    private var lastPulseTimeMs = 0L

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _mode = MutableStateFlow(HapticMode.BASS_AND_BEATS)
    val mode: StateFlow<HapticMode> = _mode.asStateFlow()

    private val _intensity = MutableStateFlow(HapticIntensity.MEDIUM)
    val intensity: StateFlow<HapticIntensity> = _intensity.asStateFlow()

    val isSupported: Boolean
        get() = vibrator?.hasVibrator() == true

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        _enabled.value = enabled
        if (!enabled) {
            analyzer.reset()
            detachVisualizerOnly()
            return
        }
        if (visualizer == null && lastAudioSessionId > 0) {
            attachAudioSession(lastAudioSessionId)
        } else {
            try {
                visualizer?.enabled = true
            } catch (_: Exception) {
            }
        }
    }

    fun setMode(mode: HapticMode) {
        _mode.value = mode
        analyzer.reset()
    }

    fun setIntensity(intensity: HapticIntensity) {
        _intensity.value = intensity
    }

    @Synchronized
    fun attachAudioSession(audioSessionId: Int) {
        detachVisualizerOnly()
        lastAudioSessionId = audioSessionId
        if (audioSessionId <= 0 || !isSupported || !_enabled.value) return
        try {
            val captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
            val rate = Visualizer.getMaxCaptureRate().coerceAtMost(20_000)
            visualizer = Visualizer(audioSessionId).apply {
                this.captureSize = captureSize
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            visualizer: Visualizer?,
                            waveform: ByteArray?,
                            samplingRate: Int
                        ) = Unit

                        override fun onFftDataCapture(
                            visualizer: Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (!_enabled.value || fft == null) return
                            val frame = analyzer.analyzeFft(
                                fftBytes = fft,
                                samplingRateHz = samplingRate / 1000,
                                mode = _mode.value,
                                intensity = _intensity.value
                            )
                            triggerFrame(frame)
                        }
                    },
                    rate,
                    false,
                    true
                )
                enabled = _enabled.value
            }
        } catch (e: Exception) {
            Log.d(TAG, "Visualizer attach skipped: ${e.message}")
            detachVisualizerOnly()
        }
    }

    fun triggerFrame(frame: HapticFrame) {
        if (!_enabled.value || frame.amplitude <= 0) return
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return

        val now = System.currentTimeMillis()
        if (now - lastPulseTimeMs < MIN_PULSE_INTERVAL_MS) return
        lastPulseTimeMs = now

        try {
            val amp = if (vib.hasAmplitudeControl()) {
                frame.amplitude.coerceIn(1, 255)
            } else {
                VibrationEffect.DEFAULT_AMPLITUDE
            }
            val effect = VibrationEffect.createOneShot(HAPTIC_PULSE_MS, amp)
            vib.vibrate(effect)
        } catch (_: SecurityException) {
            // VIBRATE permission not granted
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun detach() {
        lastAudioSessionId = 0
        detachVisualizerOnly()
    }

    private fun detachVisualizerOnly() {
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (_: Exception) {
        } finally {
            visualizer = null
            analyzer.reset()
        }
    }

    fun release() {
        detach()
    }
}
