package com.spotify.clone.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.spotify.clone.MainActivity

internal object EchoNewWidgetHelper {
    private const val PREFS_NAME = "echo_widget_state"

    data class PersistedWidgetState(
        val title: String,
        val artist: String,
        val isPlaying: Boolean
    )

    fun readState(context: Context): PersistedWidgetState {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return PersistedWidgetState(
            title = prefs.getString("track_title", "echo") ?: "echo",
            artist = prefs.getString("artist_name", "Feel the sound") ?: "Feel the sound",
            isPlaying = prefs.getBoolean("is_playing", false)
        )
    }

    fun openAppIntent(context: Context, requestCode: Int, navTab: String? = null): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (navTab != null) {
                putExtra("nav_tab", navTab)
            }
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun actionIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, EchoWidgetActionReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
