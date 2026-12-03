package com.spotify.clone.core.notifications

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.transform.RoundedCornersTransformation
import com.spotify.clone.MainActivity
import com.spotify.clone.R
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.settings.SettingsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Central notification manager for ECHO.
 *
 * Covers every feature in the app:
 * - Music Playback (Cast / standalone Now Playing, Smart Radio, Sleep Timer)
 * - Listen Together / Jam (Room created, invites, guest joins, pending requests, chat & reactions)
 * - Song Identification (Track matched with Play action, saved offline, no match)
 * - Downloads (Track complete, playlist complete, failed)
 * - Discover & AI DJ (Daily Mixes, Discover Weekly, Release Radar, AI DJ sets)
 * - Social, Scrobbling & Updates (Discord Rich Presence, scrobble syncs, app updates)
 *
 * Every post checks [NotificationManagerCompat.areNotificationsEnabled] and [SettingsManager]
 * user preferences, failing silently if permission is not granted.
 */
object EchoNotificationManager {

    // ── Action strings ────────────────────────────────────────────────
    const val ACTION_PLAY_PAUSE   = "com.echo.musicplayer.notif.ACTION_PLAY_PAUSE"
    const val ACTION_SKIP_NEXT    = "com.echo.musicplayer.notif.ACTION_SKIP_NEXT"
    const val ACTION_SKIP_PREV    = "com.echo.musicplayer.notif.ACTION_SKIP_PREV"
    const val ACTION_DISMISS_JAM  = "com.echo.musicplayer.notif.ACTION_DISMISS_JAM"
    const val ACTION_JOIN_JAM     = "com.echo.musicplayer.notif.ACTION_JOIN_JAM"
    const val ACTION_PLAY_TRACK   = "com.echo.musicplayer.notif.ACTION_PLAY_TRACK"

    // ── Intent extras ─────────────────────────────────────────────────
    const val EXTRA_DEEP_LINK     = "echo_deep_link"
    const val EXTRA_TRACK_ID      = "extra_track_id"
    const val EXTRA_TRACK_TITLE   = "extra_track_title"
    const val EXTRA_TRACK_ARTIST  = "extra_track_artist"
    const val EXTRA_TRACK_ALBUM   = "extra_track_album"
    const val EXTRA_TRACK_COVER   = "extra_track_cover"
    const val EXTRA_TRACK_URI     = "extra_track_uri"
    const val EXTRA_TRACK_DUR_MS  = "extra_track_dur_ms"

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    @Volatile
    private var recognitionArtJob: Job? = null

    // ── Playback ──────────────────────────────────────────────────────

    /**
     * Shows or updates a standalone/Cast Now Playing notification on [EchoNotificationChannels.NOTIF_NOW_PLAYING].
     * Note: Local ExoPlayer playback already displays the rich Media3 notification via PlaybackService.
     */
    fun showNowPlaying(
        context: Context,
        track: Track?,
        isPlaying: Boolean,
        albumArtBmp: Bitmap? = null
    ) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifPlaybackEnabled.value)) return

        val title  = track?.title      ?: "echo"
        val artist = track?.artistName ?: "Feel the sound"

        val prevAction = NotificationCompat.Action(
            R.drawable.ic_notif_skip_prev, "Previous",
            broadcastIntent(appContext, ACTION_SKIP_PREV, 602)
        )
        val playPauseAction = NotificationCompat.Action(
            if (isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play,
            if (isPlaying) "Pause" else "Play",
            broadcastIntent(appContext, ACTION_PLAY_PAUSE, 601)
        )
        val nextAction = NotificationCompat.Action(
            R.drawable.ic_notif_skip_next, "Next",
            broadcastIntent(appContext, ACTION_SKIP_NEXT, 603)
        )

        val builder = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_PLAYBACK)
            .setSmallIcon(R.drawable.ic_notif_music)
            .setContentTitle(title)
            .setContentText(artist)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setContentIntent(openAppIntent(appContext, "now_playing", 600))
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)

        if (albumArtBmp != null) {
            builder.setLargeIcon(albumArtBmp)
        }

        notify(appContext, EchoNotificationChannels.NOTIF_NOW_PLAYING, builder.build())
    }

    fun dismissNowPlaying(context: Context) {
        cancel(context.applicationContext, EchoNotificationChannels.NOTIF_NOW_PLAYING)
    }

    fun showSleepTimerEnded(context: Context) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifPlaybackEnabled.value)) return

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_PLAYBACK)
            .setSmallIcon(R.drawable.ic_notif_music)
            .setContentTitle("Sleep Timer Ended")
            .setContentText("Playback paused. Sweet dreams.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "now_playing", 610))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_SLEEP_TIMER, n)
    }

    fun showSmartRadioStarted(context: Context, seedTrack: Track, addedCount: Int) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifPlaybackEnabled.value)) return

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_PLAYBACK)
            .setSmallIcon(R.drawable.ic_notif_music)
            .setContentTitle("Smart Radio Active")
            .setContentText("Added $addedCount tracks inspired by ${seedTrack.title}")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "now_playing", 611))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_RADIO, n)
    }

    fun showCastConnected(context: Context, deviceName: String) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifPlaybackEnabled.value)) return

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_PLAYBACK)
            .setSmallIcon(R.drawable.ic_notif_music)
            .setContentTitle("Casting to $deviceName")
            .setContentText("Tap to control playback in echo")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "now_playing", 612))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_CAST, n)
    }

    // ── Jam (Listen Together) ─────────────────────────────────────────

    fun showJamRoomCreated(context: Context, hostName: String, roomCode: String) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifJamEnabled.value)) return

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_JAM)
            .setSmallIcon(R.drawable.ic_notif_jam)
            .setContentTitle("Jam Session Live · $roomCode")
            .setContentText("$hostName is hosting. Share code $roomCode for friends to join.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "jam", 704))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_JAM_EVENT, n)
    }

    fun showJamInvite(context: Context, hostName: String, roomCode: String) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifJamEnabled.value)) return

        val joinAction = NotificationCompat.Action(
            R.drawable.ic_notif_jam, "Join Jam",
            openAppIntent(appContext, "jam?code=$roomCode", 701)
        )
        val dismissAction = NotificationCompat.Action(
            R.drawable.ic_notif_music, "Dismiss",
            broadcastIntent(appContext, ACTION_DISMISS_JAM, 702)
        )

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_JAM)
            .setSmallIcon(R.drawable.ic_notif_jam)
            .setContentTitle("$hostName invited you to a Jam")
            .setContentText("Room code: $roomCode — Tap to join")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "jam?code=$roomCode", 700))
            .addAction(joinAction)
            .addAction(dismissAction)
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_JAM_INVITE, n)
    }

    fun showJamEvent(context: Context, message: String) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifJamEnabled.value)) return

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_JAM)
            .setSmallIcon(R.drawable.ic_notif_jam)
            .setContentTitle("Jam Session")
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "jam", 703))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_JAM_EVENT, n)
    }

    fun showJamChatMessage(
        context: Context,
        senderName: String,
        message: String,
        isReaction: Boolean = false
    ) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifJamEnabled.value)) return

        val title = if (isReaction) "$senderName reacted $message" else "$senderName in Jam"
        val body = if (isReaction) "Tap to return to the Jam room" else message

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_JAM)
            .setSmallIcon(R.drawable.ic_notif_jam)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "jam", 705))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_JAM_CHAT, n)
    }

    // ── Song Identification ───────────────────────────────────────────

    fun showRecognitionMatched(context: Context, track: Track, albumArtBmp: Bitmap? = null) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifRecognitionEnabled.value)) return

        val playIntent = Intent(appContext, EchoNotificationReceiver::class.java).apply {
            action = ACTION_PLAY_TRACK
            putExtra(EXTRA_TRACK_ID, track.id)
            putExtra(EXTRA_TRACK_TITLE, track.title)
            putExtra(EXTRA_TRACK_ARTIST, track.artistName)
            putExtra(EXTRA_TRACK_ALBUM, track.albumName)
            putExtra(EXTRA_TRACK_COVER, track.coverArtUrl)
            putExtra(EXTRA_TRACK_URI, track.mediaUri)
            putExtra(EXTRA_TRACK_DUR_MS, track.durationMs)
        }
        val playPendingIntent = PendingIntent.getBroadcast(
            appContext,
            802,
            playIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_RECOGNITION)
            .setSmallIcon(R.drawable.ic_notif_identify)
            .setContentTitle("Song Identified")
            .setContentText("${track.title} · ${track.artistName}")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "recognition", 801))
            .addAction(R.drawable.ic_notif_play, "Play in echo", playPendingIntent)

        recognitionArtJob?.cancel()
        if (albumArtBmp != null) {
            builder.setLargeIcon(albumArtBmp)
            notify(appContext, EchoNotificationChannels.NOTIF_RECOGNITION, builder.build())
        } else {
            notify(appContext, EchoNotificationChannels.NOTIF_RECOGNITION, builder.build())
            // Enrich asynchronously with rounded album artwork if cover URL is present
            if (track.coverArtUrl.isNotBlank()) {
                recognitionArtJob = scope.launch {
                    val art = loadArtworkBitmap(appContext, track.coverArtUrl) ?: return@launch
                    if (!isActive) return@launch
                    builder.setLargeIcon(art).setOnlyAlertOnce(true)
                    notify(appContext, EchoNotificationChannels.NOTIF_RECOGNITION, builder.build())
                }
            }
        }
    }

    fun showRecognitionSavedOffline(context: Context) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifRecognitionEnabled.value)) return

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_RECOGNITION)
            .setSmallIcon(R.drawable.ic_notif_identify)
            .setContentTitle("Audio Clip Saved Offline")
            .setContentText("echo will match this song once you're back online.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "recognition", 803))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_RECOGNITION, n)
    }

    fun showRecognitionNoMatch(context: Context) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifRecognitionEnabled.value)) return

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_RECOGNITION)
            .setSmallIcon(R.drawable.ic_notif_identify)
            .setContentTitle("No song found")
            .setContentText("Echo couldn't identify what's playing. Try again in a quieter spot.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "recognition", 804))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_RECOGNITION, n)
    }

    // ── Downloads ─────────────────────────────────────────────────────

    fun showDownloadComplete(context: Context, track: Track) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifDownloadsEnabled.value)) return

        val notifId = 10_000 + (track.id.hashCode() and 0x0FFF)
        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_notif_download)
            .setContentTitle("Download complete")
            .setContentText("${track.title} · ${track.artistName} is ready offline")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "library?tab=downloads", 901))
            .build()

        notify(appContext, notifId, n)
    }

    fun showPlaylistDownloadComplete(context: Context, playlistTitle: String, trackCount: Int) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifDownloadsEnabled.value)) return

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_notif_download)
            .setContentTitle("Playlist downloaded")
            .setContentText("\"$playlistTitle\" — $trackCount tracks ready offline")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "library?tab=downloads", 902))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_PLAYLIST_DL, n)
    }

    fun showDownloadFailed(context: Context, track: Track) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifDownloadsEnabled.value)) return

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_notif_download)
            .setContentTitle("Download failed")
            .setContentText("Couldn't save ${track.title} for offline listening.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "library?tab=downloads", 903))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_DOWNLOAD, n)
    }

    // ── Discover / AI DJ / Recommendations ────────────────────────────

    fun showDiscoverRecommendation(
        context: Context,
        title: String,
        body: String,
        deepLink: String = "discover"
    ) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifDiscoverEnabled.value)) return

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_DISCOVER)
            .setSmallIcon(R.drawable.ic_notif_discover)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, deepLink, 1001))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_DISCOVER, n)
    }

    // ── Social, Scrobbling & Updates ──────────────────────────────────

    fun showSocialEvent(
        context: Context,
        title: String,
        body: String,
        deepLink: String = "social"
    ) {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifSocialEnabled.value)) return

        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_SOCIAL)
            .setSmallIcon(R.drawable.ic_notif_music)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, deepLink, 1101))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_SOCIAL, n)
    }

    fun showUpdateAvailable(context: Context, versionName: String, releaseNotes: String = "") {
        val appContext = context.applicationContext
        if (!canPostCategory(appContext, SettingsManager.notifSocialEnabled.value)) return

        val body = releaseNotes.trim().ifBlank { "Tap to install the latest version of echo." }
        val n = NotificationCompat.Builder(appContext, EchoNotificationChannels.CHANNEL_SOCIAL)
            .setSmallIcon(R.drawable.ic_notif_discover)
            .setContentTitle("echo $versionName Available")
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, "settings", 1102))
            .build()

        notify(appContext, EchoNotificationChannels.NOTIF_APP_UPDATE, n)
    }

    // ── Helpers ───────────────────────────────────────────────────────

    internal fun canPostCategory(context: Context, categoryEnabled: Boolean): Boolean {
        if (!SettingsManager.notificationsEnabled.value || !categoryEnabled) return false
        return canPost(context)
    }

    private fun canPost(context: Context): Boolean {
        return try {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        } catch (_: Exception) {
            false
        }
    }

    private fun notify(context: Context, id: Int, notification: Notification) {
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted; fail silently
        }
    }

    private fun cancel(context: Context, id: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(id) }
    }

    private suspend fun loadArtworkBitmap(context: Context, url: String): Bitmap? {
        return runCatching {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(256, 256)
                .allowHardware(false)
                .transformations(RoundedCornersTransformation(24f))
                .build()
            val result = context.imageLoader.execute(request)
            (result as? SuccessResult)?.drawable?.toBitmap()
        }.getOrNull()
    }

    private fun openAppIntent(context: Context, deepLinkPath: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_DEEP_LINK, deepLinkPath)
        }
        return PendingIntent.getActivity(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun broadcastIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, EchoNotificationReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
