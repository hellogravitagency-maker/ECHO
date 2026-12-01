package com.spotify.clone.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * The 6 Settings categories. [subtitle] is no longer shown on the root list; it is the footer of the
 * first section on the category's own page.
 */
internal enum class SettingsCategory(
    val title: String,
    val summary: String,
    val subtitle: String,
) {
    PROFILE_THEME(
        title = "Appearance & Layout",
        summary = "Theme, accent, typography & Home feed",
        subtitle = "Name, badge, accent, dark mode, text, tab bar & Home feed",
    ),
    LYRICS_DISPLAY(
        title = "Lyrics & Now Playing",
        summary = "Word sync, translation, seekbar & video",
        subtitle = "Pronunciation, word sync, translation, text size & artwork video",
    ),
    PLAYBACK_SOUND(
        title = "Playback & Sound",
        summary = "Quality, equalizer, crossfade & haptics",
        subtitle = "Streaming quality, presets, crossfade, autoplay, speed & haptics",
    ),
    DOWNLOADS_STORAGE(
        title = "Downloads & Storage",
        summary = "Offline quality, folder & cache",
        subtitle = "Offline quality, folders, lyrics files & cache",
    ),
    CONNECT_SOCIAL(
        title = "Connect & Alerts",
        summary = "Jam, song ID, Discord, scrobbling & alerts",
        subtitle = "Listen Together, song recognition, scrobbling & notifications",
    ),
    ABOUT_BACKUP(
        title = "Backup, Updates & About",
        summary = "Backups, reset, updates & legal",
        subtitle = "Backups, reset taste, app updates & legal",
    ),
}

internal fun SettingsCategory.icon(): ImageVector = when (this) {
    SettingsCategory.PROFILE_THEME -> Icons.Outlined.Palette
    SettingsCategory.PLAYBACK_SOUND -> Icons.Outlined.GraphicEq
    SettingsCategory.LYRICS_DISPLAY -> Icons.Outlined.Subtitles
    SettingsCategory.DOWNLOADS_STORAGE -> Icons.Outlined.CloudDownload
    SettingsCategory.CONNECT_SOCIAL -> Icons.Outlined.Group
    SettingsCategory.ABOUT_BACKUP -> Icons.Outlined.Info
}

/** A searchable setting. Opening a result jumps to its [category] page. */
internal data class SettingsSearchItem(
    val title: String,
    val keywords: String,
    val category: SettingsCategory,
)

internal val SettingsSearchIndex = listOf(
    SettingsSearchItem("Edit Profile & Taste", "account name avatar badge onboarding languages artists", SettingsCategory.PROFILE_THEME),
    SettingsSearchItem("Accent Color", "palette swatch theme custom wallpaper dynamic", SettingsCategory.PROFILE_THEME),
    SettingsSearchItem("Dark Mode", "night theme light appearance", SettingsCategory.PROFILE_THEME),
    SettingsSearchItem("Reduce Transparency", "blur glass translucent solid chrome", SettingsCategory.PROFILE_THEME),
    SettingsSearchItem("Haptic Feedback", "vibration touch tick", SettingsCategory.PROFILE_THEME),
    SettingsSearchItem("Text, Font & Reduce Motion", "typography bold readability animation", SettingsCategory.PROFILE_THEME),
    SettingsSearchItem("Navigation Bar", "bottom tabs dock floating hide minimize scroll", SettingsCategory.PROFILE_THEME),
    SettingsSearchItem("Customize Home Feed", "home sections cards reorder layout", SettingsCategory.PROFILE_THEME),
    SettingsSearchItem("App Icon & Language", "launcher localization translation", SettingsCategory.PROFILE_THEME),
    SettingsSearchItem("Streaming Quality & Equalizer", "audio bass treble eq preset bitrate 320k", SettingsCategory.PLAYBACK_SOUND),
    SettingsSearchItem("Studio DSP & AutoMix", "dsp 15-band parametric headphone clarity automix signal path lufs", SettingsCategory.PLAYBACK_SOUND),
    SettingsSearchItem("Playback Speed", "tempo slow fast podcast", SettingsCategory.PLAYBACK_SOUND),
    SettingsSearchItem("Crossfade", "gapless smooth transition", SettingsCategory.PLAYBACK_SOUND),
    SettingsSearchItem("Consistent Volume & Autoplay", "normalization loudness radio auto-continue", SettingsCategory.PLAYBACK_SOUND),
    SettingsSearchItem("Music Haptics", "tactile vibration beat rhythm", SettingsCategory.PLAYBACK_SOUND),
    SettingsSearchItem("Lyrics, Word Sync & Text Size", "subtitles karaoke romanized pronunciation font", SettingsCategory.LYRICS_DISPLAY),
    SettingsSearchItem("Online Lyrics Translation", "translate privacy consent network", SettingsCategory.LYRICS_DISPLAY),
    SettingsSearchItem("Seekbar Style & Looping Video", "canvas video progress bar artwork", SettingsCategory.LYRICS_DISPLAY),
    SettingsSearchItem("Download Quality & Folder", "storage offline saf lrc sd card", SettingsCategory.DOWNLOADS_STORAGE),
    SettingsSearchItem("Clear Audio Cache", "clean disk space temp", SettingsCategory.DOWNLOADS_STORAGE),
    SettingsSearchItem("Listen Together (Jam)", "social party room sync", SettingsCategory.CONNECT_SOCIAL),
    SettingsSearchItem("Identify Music", "shazam mic listen recognition", SettingsCategory.CONNECT_SOCIAL),
    SettingsSearchItem("Notifications & Alerts", "push alerts jam recognition downloads discover scrobble", SettingsCategory.CONNECT_SOCIAL),
    SettingsSearchItem("Scrobbling & Discord Presence", "lastfm librefm listenbrainz discord activity", SettingsCategory.CONNECT_SOCIAL),
    SettingsSearchItem("Backup, Restore & Reset", "import export reset profile taste", SettingsCategory.ABOUT_BACKUP),
    SettingsSearchItem("Share Listening Telemetry", "analytics privacy usage play time stats opt out", SettingsCategory.ABOUT_BACKUP),
    SettingsSearchItem("App Updates & Legal", "version privacy terms license copyright", SettingsCategory.ABOUT_BACKUP),
)

internal fun matchesSettingsQuery(item: SettingsSearchItem, query: String): Boolean {
    val tokens = query.trim().lowercase().split(' ').filter { it.isNotBlank() }
    if (tokens.isEmpty()) return false
    val haystack = "${item.title} ${item.keywords} ${item.category.title}".lowercase()
    return tokens.all { haystack.contains(it) }
}
