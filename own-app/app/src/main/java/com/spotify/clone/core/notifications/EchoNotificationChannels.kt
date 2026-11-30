package com.spotify.clone.core.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

/**
 * All notification channels for the ECHO app.
 * Channels are created once in Application.onCreate() via [registerAll].
 *
 * Notification IDs start at 2001 so they never collide with Media3's
 * DefaultMediaNotificationProvider (ID 1001) or AudioPlaybackCaptureService (ID 8843).
 */
object EchoNotificationChannels {

    // ── Channel IDs ────────────────────────────────────────────────────
    const val CHANNEL_PLAYBACK     = "echo_playback"
    const val CHANNEL_JAM          = "echo_jam"
    const val CHANNEL_RECOGNITION  = "echo_recognition"
    const val CHANNEL_DOWNLOAD     = "echo_download"
    const val CHANNEL_DISCOVER     = "echo_discover"
    const val CHANNEL_SOCIAL       = "echo_social"

    // ── Notification IDs (non-colliding with Media3 1001 & Capture 8843) ──
    const val NOTIF_NOW_PLAYING    = 2001
    const val NOTIF_JAM_INVITE     = 2002
    const val NOTIF_JAM_EVENT      = 2003
    const val NOTIF_RECOGNITION    = 2004
    const val NOTIF_DOWNLOAD       = 2005
    const val NOTIF_DISCOVER       = 2006
    const val NOTIF_SOCIAL         = 2007
    const val NOTIF_SLEEP_TIMER    = 2008
    const val NOTIF_CAST           = 2009
    const val NOTIF_APP_UPDATE     = 2010
    const val NOTIF_JAM_CHAT       = 2011
    const val NOTIF_RADIO          = 2012
    const val NOTIF_PLAYLIST_DL    = 2013

    fun registerAll(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val channels = listOf(
            NotificationChannel(
                CHANNEL_PLAYBACK,
                "Now Playing & Playback",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Playback controls, Cast sessions, Smart Radio, and Sleep Timer alerts"
                setShowBadge(false)
            },
            NotificationChannel(
                CHANNEL_JAM,
                "Jam Sessions",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Room invites, listener joins, join requests, and live Jam chat"
            },
            NotificationChannel(
                CHANNEL_RECOGNITION,
                "Song Identification",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Results when Echo identifies a song playing nearby or offline"
            },
            NotificationChannel(
                CHANNEL_DOWNLOAD,
                "Downloads",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Track and playlist offline download status"
                setShowBadge(false)
            },
            NotificationChannel(
                CHANNEL_DISCOVER,
                "Discover & AI DJ",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Daily Mix refreshes, Discover Weekly, Release Radar, and AI DJ picks"
            },
            NotificationChannel(
                CHANNEL_SOCIAL,
                "Social, Scrobbling & Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Discord Rich Presence, scrobble syncs, and app updates"
            },
        )

        nm.createNotificationChannels(channels)
    }
}
