package com.spotify.clone.ui.podcast

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.spotify.clone.core.designsystem.AppleSectionHeader
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.LocalAppTheme
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.resolvedBackground
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.common.AppleGlassHeader
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance

@Composable
fun PodcastShowScreen(
    showId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val musicController = remember { MusicController.getInstance(context) }
    val playbackState by musicController.playbackState.collectAsState()
    val positionState by musicController.positionState.collectAsState()

    LaunchedEffect(Unit) {
        PodcastProgressStore.init(context)
    }

    val show = remember(showId) { PodcastCatalog.findShow(showId) }
    val episodeTracks = remember(show) {
        show?.episodes?.map { ep -> PodcastCatalog.episodeToTrack(show, ep) } ?: emptyList()
    }
    val progressMap by PodcastProgressStore.progressMap.collectAsState()
    val subscribedIds by PodcastProgressStore.subscribedShowIds.collectAsState()
    val activeTheme = LocalAppTheme.current
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val bgColor = activeTheme.resolvedBackground(isDarkMode)
    val navBottomPadding = safeDrawingBottomPadding()
    val miniPlayerClearance = LocalMiniPlayerScrollClearance.current

    // Sync active episode playback progress back into PodcastProgressStore
    LaunchedEffect(playbackState.currentTrack?.id, positionState.currentPositionMs) {
        val currentId = playbackState.currentTrack?.id ?: return@LaunchedEffect
        val ep = show?.episodes?.firstOrNull { it.id == currentId } ?: return@LaunchedEffect
        if (positionState.currentPositionMs > 0L) {
            PodcastProgressStore.updateProgress(
                episodeId = ep.id,
                positionMs = positionState.currentPositionMs,
                durationMs = positionState.durationMs.takeIf { it > 0L }
                    ?: playbackState.durationMs.takeIf { it > 0L }
                    ?: ep.durationMs
            )
        }
    }

    GlassHeaderLayout(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
        header = { headerModifier ->
            AppleGlassHeader(
                title = show?.title ?: "Podcast Show",
                subtitle = show?.let { "${it.category} • ${it.host}" },
                onBack = onBack,
                modifier = headerModifier,
            )
        },
    ) { topInset ->
        if (show == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Show not found", style = MaterialTheme.typography.bodyLarge)
            }
            return@GlassHeaderLayout
        }

        val isSubscribed = show.id in subscribedIds

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = EchoSpacing.screenHorizontalMargin,
                end = EchoSpacing.screenHorizontalMargin,
                top = topInset + 10.dp,
                bottom = miniPlayerClearance + navBottomPadding + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "show_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = show.coverUrl,
                        contentDescription = show.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(108.dp)
                            .clip(RoundedCornerShape(18.dp))
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = show.category.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = show.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Hosted by ${show.host}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        if (isSubscribed) {
                            OutlinedButton(
                                onClick = { PodcastProgressStore.toggleSubscribe(show.id) },
                                shape = RoundedCornerShape(EchoRadius.pill)
                            ) {
                                Text("Following")
                            }
                        } else {
                            Button(
                                onClick = { PodcastProgressStore.toggleSubscribe(show.id) },
                                shape = RoundedCornerShape(EchoRadius.pill)
                            ) {
                                Text("Follow")
                            }
                        }
                    }
                }
            }

            item(key = "show_desc") {
                Text(
                    text = show.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            item(key = "show_ep_header") {
                AppleSectionHeader(title = "Episodes (${show.episodes.size})")
            }

            items(show.episodes, key = { it.id }) { ep ->
                val prog = progressMap[ep.id]
                val mins = (ep.durationMs / 60_000L).coerceAtLeast(1L)
                val isCurrentEpisode = playbackState.currentTrack?.id == ep.id
                val isEpisodePlaying = isCurrentEpisode && playbackState.isPlaying

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = if (isCurrentEpisode) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    shape = RoundedCornerShape(EchoRadius.lg)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${ep.releaseDate} • $mins min",
                                    style = MaterialTheme.typography.labelSmall.tabularFigures(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = ep.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            FilledTonalIconButton(
                                onClick = {
                                    if (isCurrentEpisode) {
                                        musicController.togglePlayPause()
                                    } else {
                                        val targetTrack = episodeTracks.firstOrNull { it.id == ep.id }
                                            ?: PodcastCatalog.episodeToTrack(show, ep)
                                        val resumePos = (prog?.positionMs ?: 0L).takeIf { prog?.isCompleted != true } ?: 0L
                                        if (resumePos == 0L) {
                                            PodcastProgressStore.updateProgress(ep.id, 30_000L, ep.durationMs)
                                        }
                                        musicController.playTrack(
                                            targetTrack,
                                            episodeTracks.ifEmpty { listOf(targetTrack) },
                                            startPositionMs = resumePos
                                        )
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = when {
                                        isEpisodePlaying -> Icons.Rounded.Pause
                                        prog?.isCompleted == true -> Icons.Rounded.CheckCircle
                                        else -> Icons.Rounded.PlayArrow
                                    },
                                    contentDescription = if (isEpisodePlaying) "Pause episode" else "Play episode"
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = ep.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (prog != null && prog.positionMs > 0L) {
                            Spacer(modifier = Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { prog.fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                            )
                        }
                    }
                }
            }
        }
    }
}
