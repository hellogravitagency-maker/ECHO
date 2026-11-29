package com.spotify.clone.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

/**
 * 6 crystal-clear Apple-grouped Settings categories with plain-language subtitles
 * and instant search across all preferences.
 */
internal enum class SettingsCategory(
    val title: String,
    val subtitle: String,
) {
    PROFILE_THEME("Profile & Theme", "Name, badge, colors, dark mode, text & layout"),
    PLAYBACK_SOUND("Playback & Sound", "Sound presets, crossfade, autoplay, speed & haptics"),
    LYRICS_DISPLAY("Lyrics & Display", "Pronunciation, word sync, text size & artwork video"),
    DOWNLOADS_STORAGE("Downloads & Storage", "Offline quality, folders, lyrics files & cache"),
    CONNECT_SOCIAL("Connect & Social", "Listen Together, song recognition, feed & scrobbling"),
    ABOUT_BACKUP("About, Backup & Updates", "Backups, reset taste, app updates & legal"),
}

internal fun SettingsCategory.icon(): ImageVector = when (this) {
    SettingsCategory.PROFILE_THEME -> Icons.Outlined.Palette
    SettingsCategory.PLAYBACK_SOUND -> Icons.Outlined.GraphicEq
    SettingsCategory.LYRICS_DISPLAY -> Icons.Outlined.Subtitles
    SettingsCategory.DOWNLOADS_STORAGE -> Icons.Outlined.CloudDownload
    SettingsCategory.CONNECT_SOCIAL -> Icons.Outlined.Group
    SettingsCategory.ABOUT_BACKUP -> Icons.Outlined.Info
}

internal data class SettingsSearchItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val keywords: String,
    val category: SettingsCategory,
    val onOpen: () -> Unit,
)

internal fun matchesSettingsQuery(item: SettingsSearchItem, query: String): Boolean {
    val tokens = query.trim().lowercase().split(' ').filter { it.isNotBlank() }
    if (tokens.isEmpty()) return false
    val haystack = "${item.title} ${item.subtitle} ${item.keywords} ${item.category.title}".lowercase()
    return tokens.all { token -> haystack.contains(token) }
}

@Composable
internal fun SettingsSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search settings, sound, downloads, theme…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Clear search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
