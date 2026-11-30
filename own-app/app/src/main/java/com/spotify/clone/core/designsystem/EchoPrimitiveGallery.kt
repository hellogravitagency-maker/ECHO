package com.spotify.clone.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.spotify.clone.core.model.Track

/**
 * DEBUG-ONLY primitive gallery (previews only, not routed). Pairs with [EchoTokenGallery]; check
 * each primitive in light/dark, 1.0x/1.5x font scale and with reduced motion.
 */
@Composable
fun EchoPrimitiveGallery(modifier: Modifier = Modifier) {
    var chip by remember { mutableStateOf(true) }
    var seg by remember { mutableStateOf("Songs") }
    var query by remember { mutableStateOf("") }
    var toggle by remember { mutableStateOf(true) }
    var sheet by remember { mutableStateOf(false) }
    val track = remember {
        Track("1", "A very long track title that should marquee when playing", "Artist", "Album", "", 180_000L, "", isExplicit = true)
    }
    Column(
        modifier.fillMaxSize().background(Echo.colors.bg).verticalScroll(rememberScrollState()).padding(vertical = Echo.spacing.s6),
        verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4),
    ) {
        Column(Modifier.padding(horizontal = Echo.spacing.screenMargin), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)) {
            EchoButton("Filled", {}, modifier = Modifier.fillMaxWidth())
            EchoButton("Tinted", {}, EchoButtonStyle.Tinted, leadingIcon = Icons.Filled.PlayArrow, modifier = Modifier.fillMaxWidth())
            EchoButton("Destructive", {}, EchoButtonStyle.Destructive, EchoButtonSize.Compact)
            EchoButton("Plain", {}, EchoButtonStyle.Plain)
            EchoActionPair(EchoAction("Play", {}, Icons.Filled.PlayArrow), EchoAction("Shuffle", {}, Icons.Filled.Shuffle))
            EchoChip("Chip", chip, { chip = !chip })
            EchoSegmented(listOf("Songs", "Albums", "Artists"), seg, { it }, { seg = it })
            EchoSearchField(query, { query = it })
            EchoIconButton(Icons.Filled.Settings, "Settings", {}, EchoIconButtonStyle.Tinted)
        }
        EchoShelfHeader("Shelf header", eyebrow = "Eyebrow", onClick = {})
        EchoTrackRow(track, isPlaying = true, onClick = {}, onMore = { sheet = true })
        EchoTrackRow(track.copy(isExplicit = false), isPlaying = false, onClick = {}, onMore = {}, showSeparator = false)
        EchoRow(title = "Row", subtitle = "Subtitle", onClick = {})
        EchoGroupSection(header = "Group", footer = "Footer") {
            row(Icons.Filled.Settings, "Settings", value = "Value", onClick = {})
            switchRow(Icons.Filled.MusicNote, "Switch", toggle, { toggle = it })
            row(title = "Delete", danger = true, onClick = {})
        }
        EchoEmptyState(Icons.Filled.MusicNote, "Nothing here", "Songs you add will show up here.", EchoAction("Browse", {}))
        Box { EchoAvatar("E", onClick = {}) }
    }
    if (sheet) EchoSheet({ sheet = false }, title = "Sheet", trailingAction = EchoAction("Done", { sheet = false })) {
        EchoRow(title = "Row in sheet", onClick = {})
    }
}

@Preview(name = "Primitives light", showBackground = true, heightDp = 1600)
@Composable
private fun EchoPrimitiveGalleryLightPreview() {
    EchoTheme { EchoPrimitiveGallery() }
}

@Preview(name = "Primitives dark", showBackground = true, heightDp = 1600, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun EchoPrimitiveGalleryDarkPreview() {
    EchoTheme { EchoPrimitiveGallery() }
}
