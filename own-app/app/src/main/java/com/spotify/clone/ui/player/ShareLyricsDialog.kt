package com.spotify.clone.ui.player

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import com.spotify.clone.core.designsystem.ArtworkColors
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoSheetDetent
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.Track

private const val MAX_LINES = 4

/**
 * Share a quote as text: pick up to four lines, preview the card, hand it to the share sheet.
 * [lines] are plain line texts, [activeLineIndex] is pre-selected.
 */
@Composable
fun ShareLyricsDialog(
    track: Track,
    lines: List<String>,
    activeLineIndex: Int,
    artworkColors: ArtworkColors,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val c = Echo.colors
    val selected = remember {
        mutableStateListOf<Int>().apply {
            if (activeLineIndex in lines.indices) add(activeLineIndex) else if (lines.isNotEmpty()) add(0)
        }
    }
    val quote = selected.sorted().mapNotNull { lines.getOrNull(it) }

    EchoSheet(onDismiss = onDismiss, title = "Share lyric quote", detents = setOf(EchoSheetDetent.Medium, EchoSheetDetent.Large)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(Echo.shapes.feature)
                .background(c.surfaceContainer)
                .border(Echo.spacing.hairline, c.separator, Echo.shapes.feature)
                .padding(Echo.spacing.s5)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EchoArtworkImage(
                    imageUrl = track.coverArtUrl,
                    contentDescription = null,
                    seedKey = "${track.title}_${track.artistName}",
                    modifier = Modifier.size(Echo.spacing.artRow).clip(Echo.shapes.thumb),
                )
                Column(Modifier.padding(start = Echo.spacing.s3)) {
                    Text(track.title, style = Echo.type.headline, color = c.textPrimary, maxLines = 1)
                    Text(track.artistName, style = Echo.type.subhead, color = c.textSecondary, maxLines = 1)
                }
            }
            Spacer(Modifier.height(Echo.spacing.s4))
            Text(
                if (quote.isEmpty()) "Select up to $MAX_LINES lines below" else quote.joinToString("\n"),
                style = Echo.type.title3,
                color = c.textPrimary,
            )
        }
        Text(
            "Tap up to $MAX_LINES lines (${selected.size}/$MAX_LINES)",
            style = Echo.type.footnote.tabularFigures(),
            color = c.textSecondary,
            modifier = Modifier.padding(vertical = Echo.spacing.s3),
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = Echo.spacing.artDetailHero)) {
            itemsIndexed(lines) { idx, text ->
                val on = idx in selected
                EchoRow(
                    title = text,
                    active = on,
                    trailing = if (on) {
                        { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = c.accent) }
                    } else null,
                    onClick = { if (on) selected.remove(idx) else if (selected.size < MAX_LINES) selected.add(idx) },
                    showSeparator = idx < lines.lastIndex,
                )
            }
        }
        Spacer(Modifier.height(Echo.spacing.s3))
        EchoButton(
            "Share quote",
            onClick = {
                val body = "\"${quote.joinToString("\n")}\"\n\n- ${track.title} by ${track.artistName} (on ECHO)"
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, body)
                }
                context.startActivity(Intent.createChooser(send, "Share lyric quote"))
                onDismiss()
            },
            leadingIcon = Icons.Rounded.Share,
            enabled = quote.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
