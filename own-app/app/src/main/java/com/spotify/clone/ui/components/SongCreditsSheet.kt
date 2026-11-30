package com.spotify.clone.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.legal.GravitLegalCatalog
import com.spotify.clone.core.model.LyricsSyncType
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.automix.CamelotKey
import com.spotify.clone.core.player.automix.TrackAnalyzer
import java.util.Locale

/** Artist, release, source and audio profile as grouped rows, plus the scannable Sound Code. */
@Composable
fun SongCreditsSheet(
    track: Track,
    onDismiss: () -> Unit
) {
    val c = Echo.colors
    val sourceLabel = when {
        track.id.startsWith("local_") || track.mediaUri.startsWith("content://") -> "On this device"
        track.mediaUri.startsWith("file://") -> "Downloaded offline"
        else -> "Streaming"
    }
    val durationLabel = if (track.durationMs > 0L) {
        val totalSec = track.durationMs / 1000L
        String.format(Locale.US, "%d:%02d", totalSec / 60L, totalSec % 60L)
    } else {
        "Unknown"
    }
    val syncLabel = when (track.lyricsSyncType) {
        LyricsSyncType.SYLLABLE_SYNCED -> "Word-by-word"
        LyricsSyncType.LINE_SYNCED -> "Line-by-line"
        LyricsSyncType.UNSYNCED -> "Text"
        LyricsSyncType.NONE -> "Auto lookup"
    }
    val audioProfile = TrackAnalyzer.analyze(track)
    val modeLabel = if (audioProfile.camelotKey.mode == CamelotKey.Mode.B) "Major" else "Minor"

    EchoSheet(onDismiss = onDismiss, title = "Song Credits") {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                EchoArtworkImage(
                    imageUrl = track.coverArtUrl,
                    contentDescription = null,
                    seedKey = "${track.title}_${track.artistName}",
                    iconSize = Echo.spacing.iconDefault,
                    modifier = Modifier
                        .size(Echo.spacing.artRowLarge)
                        .clip(Echo.shapes.art)
                        .border(Echo.spacing.hairline, c.separator, Echo.shapes.art),
                )
                Spacer(Modifier.width(Echo.spacing.s3))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = Echo.type.headline, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artistName, style = Echo.type.subhead, color = c.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (track.albumName.isNotBlank()) {
                        Text(track.albumName, style = Echo.type.footnote, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            EchoGroupSection(header = "Credits") {
                row(title = "Artist", value = track.artistName.ifBlank { "Unknown Artist" })
                row(title = "Album", value = track.albumName.ifBlank { "Single" })
                row(title = "Release", value = track.releaseYear.ifBlank { "Catalog" })
                row(title = "Rating", value = if (track.isExplicit) "Explicit" else "Clean")
            }

            EchoGroupSection(header = "Song details") {
                row(title = "Genre", value = MusicGenre.inferGenre(track).displayName)
                row(title = "Duration", value = durationLabel)
                row(title = "Tempo", value = "${audioProfile.bpm.toInt()} BPM · $modeLabel")
                row(title = "Lyrics", value = syncLabel)
                row(title = "Source", value = sourceLabel)
            }

            EchoScannableBarcode(trackId = track.id, trackTitle = track.title, modifier = Modifier.fillMaxWidth())

            Text(
                "${GravitLegalCatalog.COPYRIGHT_NOTICE} Recordings, lyrics, and artwork belong to their respective rights holders.",
                style = Echo.type.footnote,
                color = c.textSecondary,
                modifier = Modifier.padding(horizontal = Echo.spacing.s1),
            )
        }
    }
}
