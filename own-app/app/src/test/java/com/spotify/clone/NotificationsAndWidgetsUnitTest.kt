package com.spotify.clone

import com.spotify.clone.core.notifications.EchoNotificationChannels
import com.spotify.clone.core.notifications.EchoNotificationManager
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.widget.EchoWidgetManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationsAndWidgetsUnitTest {

    @Test
    fun notificationChannelIdsAreDistinctAndNonBlank() {
        val channels = listOf(
            EchoNotificationChannels.CHANNEL_PLAYBACK,
            EchoNotificationChannels.CHANNEL_JAM,
            EchoNotificationChannels.CHANNEL_RECOGNITION,
            EchoNotificationChannels.CHANNEL_DOWNLOAD,
            EchoNotificationChannels.CHANNEL_DISCOVER,
            EchoNotificationChannels.CHANNEL_SOCIAL,
        )
        assertTrue(channels.all { it.isNotBlank() })
        assertEquals(channels.size, channels.distinct().size)
    }

    @Test
    fun notificationIdsAreDistinctAndDoNotCollideWithMedia3OrCapture() {
        val ids = listOf(
            EchoNotificationChannels.NOTIF_NOW_PLAYING,
            EchoNotificationChannels.NOTIF_JAM_INVITE,
            EchoNotificationChannels.NOTIF_JAM_EVENT,
            EchoNotificationChannels.NOTIF_RECOGNITION,
            EchoNotificationChannels.NOTIF_DOWNLOAD,
            EchoNotificationChannels.NOTIF_DISCOVER,
            EchoNotificationChannels.NOTIF_SOCIAL,
            EchoNotificationChannels.NOTIF_SLEEP_TIMER,
            EchoNotificationChannels.NOTIF_CAST,
            EchoNotificationChannels.NOTIF_APP_UPDATE,
            EchoNotificationChannels.NOTIF_JAM_CHAT,
            EchoNotificationChannels.NOTIF_RADIO,
            EchoNotificationChannels.NOTIF_PLAYLIST_DL,
        )
        assertEquals(ids.size, ids.distinct().size)
        // Media3 DefaultMediaNotificationProvider uses 1001; AudioPlaybackCaptureService uses 8843
        assertFalse(ids.contains(1001))
        assertFalse(ids.contains(8843))
    }

    @Test
    fun notificationActionStringsAreDistinctAndUseEchoPackage() {
        val actions = listOf(
            EchoNotificationManager.ACTION_PLAY_PAUSE,
            EchoNotificationManager.ACTION_SKIP_NEXT,
            EchoNotificationManager.ACTION_SKIP_PREV,
            EchoNotificationManager.ACTION_DISMISS_JAM,
            EchoNotificationManager.ACTION_JOIN_JAM,
            EchoNotificationManager.ACTION_PLAY_TRACK,
        )
        assertEquals(actions.size, actions.distinct().size)
        assertTrue(actions.all { it.startsWith("com.echo.musicplayer.") })
    }

    @Test
    fun settingsNotificationTogglesUpdateAndResetDefaults() {
        SettingsManager.resetDefaults()
        assertTrue(SettingsManager.notificationsEnabled.value)
        assertTrue(SettingsManager.notifPlaybackEnabled.value)
        assertTrue(SettingsManager.notifJamEnabled.value)
        assertTrue(SettingsManager.notifRecognitionEnabled.value)
        assertTrue(SettingsManager.notifDownloadsEnabled.value)
        assertTrue(SettingsManager.notifDiscoverEnabled.value)
        assertTrue(SettingsManager.notifSocialEnabled.value)

        SettingsManager.setNotificationsEnabled(false)
        SettingsManager.setNotifJamEnabled(false)
        SettingsManager.setNotifRecognitionEnabled(false)
        SettingsManager.setNotifDownloadsEnabled(false)
        SettingsManager.setNotifDiscoverEnabled(false)
        SettingsManager.setNotifSocialEnabled(false)
        SettingsManager.setNotifPlaybackEnabled(false)

        assertFalse(SettingsManager.notificationsEnabled.value)
        assertFalse(SettingsManager.notifJamEnabled.value)
        assertFalse(SettingsManager.notifRecognitionEnabled.value)
        assertFalse(SettingsManager.notifDownloadsEnabled.value)
        assertFalse(SettingsManager.notifDiscoverEnabled.value)
        assertFalse(SettingsManager.notifSocialEnabled.value)
        assertFalse(SettingsManager.notifPlaybackEnabled.value)

        SettingsManager.resetDefaults()
        assertTrue(SettingsManager.notificationsEnabled.value)
        assertTrue(SettingsManager.notifPlaybackEnabled.value)
        assertTrue(SettingsManager.notifJamEnabled.value)
        assertTrue(SettingsManager.notifRecognitionEnabled.value)
        assertTrue(SettingsManager.notifDownloadsEnabled.value)
        assertTrue(SettingsManager.notifDiscoverEnabled.value)
        assertTrue(SettingsManager.notifSocialEnabled.value)
    }

    @Test
    fun allSixEchoWidgetKindsAreDefined() {
        val kinds = EchoWidgetManager.WidgetKind.entries
        assertEquals(6, kinds.size)
        assertTrue(kinds.contains(EchoWidgetManager.WidgetKind.COMPACT))
        assertTrue(kinds.contains(EchoWidgetManager.WidgetKind.EXPANDED))
        assertTrue(kinds.contains(EchoWidgetManager.WidgetKind.STRIP))
        assertTrue(kinds.contains(EchoWidgetManager.WidgetKind.GLASS))
        assertTrue(kinds.contains(EchoWidgetManager.WidgetKind.CIRCULAR))
        assertTrue(kinds.contains(EchoWidgetManager.WidgetKind.LIBRARY))
    }
}
