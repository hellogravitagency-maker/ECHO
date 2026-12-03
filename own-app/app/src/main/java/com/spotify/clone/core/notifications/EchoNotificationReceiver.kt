package com.spotify.clone.core.notifications

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.spotify.clone.MainActivity
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Handles notification action buttons: play/pause, skip, prev, dismiss/join Jam, and play track.
 * Registered in AndroidManifest with explicit exported=false (internal actions only).
 */
class EchoNotificationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.d(TAG, "Notification action received: $action")

        when (action) {
            EchoNotificationManager.ACTION_PLAY_PAUSE -> {
                val pending = goAsync()
                val mc = MusicController.getInstance(context)
                mc.togglePlayPause()
                finishAfterConnect(mc, pending)
            }
            EchoNotificationManager.ACTION_SKIP_NEXT -> {
                val pending = goAsync()
                val mc = MusicController.getInstance(context)
                mc.skipNext()
                finishAfterConnect(mc, pending)
            }
            EchoNotificationManager.ACTION_SKIP_PREV -> {
                val pending = goAsync()
                val mc = MusicController.getInstance(context)
                mc.skipPrevious()
                finishAfterConnect(mc, pending)
            }
            EchoNotificationManager.ACTION_DISMISS_JAM -> {
                context.getSystemService(NotificationManager::class.java)
                    ?.cancel(EchoNotificationChannels.NOTIF_JAM_INVITE)
            }
            EchoNotificationManager.ACTION_JOIN_JAM -> {
                context.getSystemService(NotificationManager::class.java)
                    ?.cancel(EchoNotificationChannels.NOTIF_JAM_INVITE)
                val code = intent.getStringExtra("code").orEmpty()
                val deepLink = if (code.isNotBlank()) "jam?code=$code" else "jam"
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(EchoNotificationManager.EXTRA_DEEP_LINK, deepLink)
                }
                runCatching { context.startActivity(openIntent) }
            }
            EchoNotificationManager.ACTION_PLAY_TRACK -> {
                val trackId = intent.getStringExtra(EchoNotificationManager.EXTRA_TRACK_ID).orEmpty()
                val title = intent.getStringExtra(EchoNotificationManager.EXTRA_TRACK_TITLE).orEmpty()
                val artist = intent.getStringExtra(EchoNotificationManager.EXTRA_TRACK_ARTIST).orEmpty()
                if (trackId.isNotBlank() && title.isNotBlank()) {
                    val pending = goAsync()
                    val track = Track(
                        id = trackId,
                        title = title,
                        artistName = artist.ifBlank { "Unknown" },
                        albumName = intent.getStringExtra(EchoNotificationManager.EXTRA_TRACK_ALBUM).orEmpty(),
                        coverArtUrl = intent.getStringExtra(EchoNotificationManager.EXTRA_TRACK_COVER).orEmpty(),
                        durationMs = intent.getLongExtra(EchoNotificationManager.EXTRA_TRACK_DUR_MS, 0L),
                        mediaUri = intent.getStringExtra(EchoNotificationManager.EXTRA_TRACK_URI).orEmpty(),
                    )
                    val mc = MusicController.getInstance(context)
                    mc.playTrack(track)
                    finishAfterConnect(mc, pending, trackId)
                }
            }
        }
    }

    private fun finishAfterConnect(
        mc: MusicController,
        pending: PendingResult,
        expectedTrackId: String? = null
    ) {
        receiverScope.launch {
            try {
                mc.awaitConnected(3_000L)
                if (!expectedTrackId.isNullOrBlank()) {
                    withTimeoutOrNull(7_000L) {
                        mc.playbackState.first { st ->
                            st.currentTrack?.id == expectedTrackId && !st.isLoading &&
                                (st.isPlaying || !st.errorMessage.isNullOrBlank())
                        }
                    }
                }
                delay(250L)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "EchoNotifReceiver"
        private val receiverScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    }
}
