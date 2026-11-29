package com.spotify.clone.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoTonalIconBadge
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.legal.GravitLegalCatalog
import com.spotify.clone.core.model.LyricsSyncType
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.automix.CamelotKey
import com.spotify.clone.core.player.automix.TrackAnalyzer
import java.util.Locale

/**
 * Song Credits & Liner Notes Sheet (Apple Music & Spotify style):
 * Cleanly presents artist, release, source, audio profile, and scannable Sound Code.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongCreditsSheet(
    track: Track,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = EchoRadius.xl, topEnd = EchoRadius.xl),
        containerColor = colors.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EchoTonalIconBadge(icon = Icons.Outlined.Info, size = 42.dp, iconSize = 22.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Song Credits",
                        color = colors.onSurface,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Artists, release info, and Sound Code",
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(EchoRadius.lg))
                    .background(colors.surfaceContainerHigh)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EchoArtworkImage(
                    imageUrl = track.coverArtUrl,
                    contentDescription = track.title,
                    seedKey = "${track.title}_${track.artistName}",
                    iconSize = 26.dp,
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = colors.onSurface,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artistName,
                        color = colors.primary,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (track.albumName.isNotBlank()) {
                        Text(
                            text = track.albumName,
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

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
                LyricsSyncType.SYLLABLE_SYNCED -> "Word-by-word synced"
                LyricsSyncType.LINE_SYNCED -> "Line-by-line synced"
                LyricsSyncType.UNSYNCED -> "Text lyrics"
                LyricsSyncType.NONE -> "Auto lookup"
            }

            val inferredGenre = MusicGenre.inferGenre(track).displayName
            val audioProfile = TrackAnalyzer.analyze(track)
            val modeLabel = if (audioProfile.camelotKey.mode == CamelotKey.Mode.B) "Major" else "Minor"

            CreditGroup(
                title = "CREDITS",
                items = listOf(
                    "Artist" to track.artistName.ifBlank { "Unknown Artist" },
                    "Album" to track.albumName.ifBlank { "Single" },
                    "Release" to track.releaseYear.ifBlank { "Catalog" },
                    "Rating" to if (track.isExplicit) "Explicit" else "Clean"
                )
            )

            CreditGroup(
                title = "SONG DETAILS",
                items = listOf(
                    "Genre" to inferredGenre,
                    "Duration" to durationLabel,
                    "Tempo" to "${audioProfile.bpm.toInt()} BPM · $modeLabel",
                    "Lyrics" to syncLabel,
                    "Source" to sourceLabel
                )
            )

            EchoScannableBarcode(
                trackId = track.id,
                trackTitle = track.title,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = "${GravitLegalCatalog.COPYRIGHT_NOTICE} Recordings, lyrics, and artwork belong to their respective rights holders.",
                color = colors.onSurfaceVariant,
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun CreditGroup(
    title: String,
    items: List<Pair<String, String>>
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            ),
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(EchoRadius.lg))
                .background(colors.surfaceContainerHigh.copy(alpha = 0.65f))
        ) {
            items.forEachIndexed { idx, (role, value) ->
                if (idx > 0) {
                    HorizontalDivider(
                        color = colors.outlineVariant.copy(alpha = 0.35f),
                        thickness = 0.6.dp,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = role,
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = value,
                        color = colors.onSurface,
                        style = MaterialTheme.typography.bodyMedium.tabularFigures().copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
