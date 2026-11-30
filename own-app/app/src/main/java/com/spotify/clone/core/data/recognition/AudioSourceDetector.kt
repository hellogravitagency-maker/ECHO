package com.spotify.clone.core.data.recognition

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build

/**
 * Detects output audio routing and selects unprocessed / music-friendly microphone sources.
 * Mirrors `Shazam.apk` (`defpackage.ad0`), which defaults to `VOICE_RECOGNITION` (source 6)
 * instead of `MIC` (1) to bypass OEM voice noise-suppression and AGC distortion.
 */
object AudioSourceDetector {

    fun isHeadphoneOutputConnected(context: Context): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return isHeadphoneOutputConnected(audioManager)
    }

    fun isHeadphoneOutputConnected(audioManager: AudioManager): Boolean {
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return isHeadphoneOutputConnected(devices)
    }

    fun isHeadphoneOutputConnected(devices: Array<AudioDeviceInfo>): Boolean {
        return devices.any { device ->
            when (device.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_HEARING_AID -> true
                else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    device.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
        }
    }

    fun isExternalMusicPlaying(context: Context): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return runCatching { audioManager.isMusicActive }.getOrDefault(false)
    }

    /**
     * Ordered list of Android capture sources avoiding OEM voice noise-suppression:
     * `UNPROCESSED` (when hardware supports flat response) -> `VOICE_RECOGNITION` (Shazam `ad0` default)
     * -> `CAMCORDER` -> `MIC`.
     */
    fun preferredMicSources(context: Context): List<Int> {
        val sources = ArrayList<Int>(4)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val supportsUnprocessed = runCatching {
                audioManager?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
            }.getOrDefault(false)
            if (supportsUnprocessed) {
                sources.add(MediaRecorder.AudioSource.UNPROCESSED)
            }
        }
        sources.add(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        sources.add(MediaRecorder.AudioSource.CAMCORDER)
        sources.add(MediaRecorder.AudioSource.MIC)
        return sources.distinct()
    }
}
