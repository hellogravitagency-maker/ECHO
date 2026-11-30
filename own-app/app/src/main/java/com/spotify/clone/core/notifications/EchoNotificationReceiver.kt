package com.spotify.clone.core.notifications

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController

/**
 * Handles notification action buttons: play/pause, skip, prev, dismiss Jam, and play track.
 * Registered in AndroidManifest with explicit exported=false (internal actions only).
 */
class EchoNotificationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.d(TAG, "Notification action received: $action")

        when (action) {
            EchoNotificationManager.ACTION_PLAY_PAUSE -> {
                MusicController.getInstance(context).togglePlayPause()
            }
            EchoNotificationManager.ACTION_SKIP_NEXT -> {
                MusicController.getInstance(context).skipNext()
            }
            EchoNotificationManager.ACTION_SKIP_PREV -> {
                MusicController.getInstance(context).skipPrevious()
            }
            EchoNotificationManager.ACTION_DISMISS_JAM -> {
                context.getSystemService(NotificationManager::class.java)
                    ?.cancel(EchoNotificationChannels.NOTIF_JAM_INVITE)
            }
            EchoNotificationManager.ACTION_PLAY_TRACK -> {
                val trackId = intent.getStringExtra(EchoNotificationManager.EXTRA_TRACK_ID).orEmpty()
                val title = intent.getStringExtra(EchoNotificationManager.EXTRA_TRACK_TITLE).orEmpty()
                val artist = intent.getStringExtra(EchoNotificationManager.EXTRA_TRACK_ARTIST).orEmpty()
                if (trackId.isNotBlank() && title.isNotBlank()) {
                    val track = Track(
                        id = trackId,
                        title = title,
                        artistName = artist.ifBlank { "Unknown" },
                        albumName = intent.getStringExtra(EchoNotificationManager.EXTRA_TRACK_ALBUM).orEmpty(),
                        coverArtUrl = intent.getStringExtra(EchoNotificationManager.EXTRA_TRACK_COVER).orEmpty(),
                        durationMs = intent.getLongExtra(EchoNotificationManager.EXTRA_TRACK_DUR_MS, 0L),
                        mediaUri = intent.getStringExtra(EchoNotificationManager.EXTRA_TRACK_URI).orEmpty(),
                    )
                    MusicController.getInstance(context).playTrack(track)
                }
            }
        }
    }

    companion object {
        private const val TAG = "EchoNotifReceiver"
    }
}
