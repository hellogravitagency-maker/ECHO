package com.spotify.clone.core.data.recognition

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.spotify.clone.R
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Foreground `mediaProjection` service required on Android 10+ to capture internal device audio
 * via `AudioPlaybackCaptureConfiguration` (mirroring Shazam's `PlaybackCaptureService`).
 */
class AudioPlaybackCaptureService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannel()
        val notification = createNotification()

        val foregroundServiceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else {
            0
        }

        try {
            foregroundStartFailed.value = false
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundServiceType)
            isForegroundReady.value = true
        } catch (_: Exception) {
            isForegroundReady.value = false
            foregroundStartFailed.value = true
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isForegroundReady.value = false
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Music Identification",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active while identifying device audio"
                setShowBadge(false)
            }
            manager?.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_identify)
            .setContentTitle(getString(R.string.recognition_title))
            .setContentText(getString(R.string.recognition_identifying))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "echo_recognition_playback_capture"
        private const val NOTIFICATION_ID = 8843

        val isForegroundReady = MutableStateFlow(false)
        val foregroundStartFailed = MutableStateFlow(false)

        fun stop(context: Context) {
            isForegroundReady.value = false
            foregroundStartFailed.value = false
            runCatching {
                context.stopService(Intent(context, AudioPlaybackCaptureService::class.java))
            }
        }
    }
}
