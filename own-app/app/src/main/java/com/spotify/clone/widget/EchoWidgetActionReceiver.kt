package com.spotify.clone.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.spotify.clone.core.player.MusicController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Dedicated receiver for widget interactive controls.
 * Ensures a single authoritative recipient for playback actions, avoiding
 * duplicate toggle triggers when multiple widget providers are installed.
 */
class EchoWidgetActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.d(TAG, "Received widget action: $action")

        val pendingResult = goAsync()
        val musicController = MusicController.getInstance(context)
        when (action) {
            EchoWidgetManager.ACTION_PLAY_PAUSE -> musicController.togglePlayPause()
            EchoWidgetManager.ACTION_NEXT -> musicController.skipNext()
            EchoWidgetManager.ACTION_PREV -> musicController.skipPrevious()
        }
        receiverScope.launch {
            try {
                musicController.awaitConnected(3_000L)
                delay(250L)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "EchoWidgetActionReceiver"
        private val receiverScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    }
}
