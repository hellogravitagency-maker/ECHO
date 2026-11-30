package com.spotify.clone.ui.podcast

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoDivider
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoShelfHeader
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.playlist.rememberHeroProgress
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
    val s = Echo.spacing

    LaunchedEffect(Unit) {
        PodcastProgressStore.init(context)
    }

    val show = remember(showId) { PodcastCatalog.findShow(showId) }
    val episodeTracks = remember(show) {
        show?.episodes?.map { ep -> PodcastCatalog.episodeToTrack(show, ep) } ?: emptyList()
    }
    val progressMap by PodcastProgressStore.progressMap.collectAsState()
    val subscribedIds by PodcastProgressStore.subscribedShowIds.collectAsState()
    val listState = rememberLazyListState()
    val progress = rememberHeroProgress(listState)

    // Sync active episode playback progress back into PodcastProgressStore (throttled every 3s)
    val lastSavedEpisodePosMs = androidx.compose.runtime.remember(showId) { androidx.compose.runtime.mutableLongStateOf(-1L) }
    LaunchedEffect(playbackState.currentTrack?.id, positionState.currentPositionMs) {
        val currentId = playbackState.currentTrack?.id ?: return@LaunchedEffect
        val ep = show?.episodes?.firstOrNull { it.id == currentId } ?: return@LaunchedEffect
        val pos = positionState.currentPositionMs
        if (pos > 0L && (lastSavedEpisodePosMs.longValue < 0L || kotlin.math.abs(pos - lastSavedEpisodePosMs.longValue) >= 3_000L)) {
            lastSavedEpisodePosMs.longValue = pos
            PodcastProgressStore.updateProgress(
                episodeId = ep.id,
                positionMs = pos,
                durationMs = positionState.durationMs.takeIf { it > 0L }
                    ?: playbackState.durationMs.takeIf { it > 0L }
                    ?: ep.durationMs
            )
        }
    }

    Box(modifier.fillMaxSize().background(Echo.colors.bg)) {
        if (show == null) {
            Text("Show not found", style = Echo.type.body, color = Echo.colors.textSecondary, modifier = Modifier.align(Alignment.Center))
        } else {
            val isSubscribed = show.id in subscribedIds
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = LocalMiniPlayerScrollClearance.current + safeDrawingBottomPadding() + s.s6),
            ) {
                item(key = "show_header") {
                    Column(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(top = Echo.insets.navBarHeight + s.s4, start = s.screenMargin, end = s.screenMargin),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        EchoArtworkImage(
                            imageUrl = show.coverUrl,
                            contentDescription = show.title,
                            modifier = Modifier
                                .size(s.artDetailHero)
                                .clip(Echo.shapes.feature)
                                .border(s.hairline, Echo.colors.separator, Echo.shapes.feature),
                        )
                        Spacer(Modifier.height(s.s4))
                        Text(
                            show.title,
                            style = Echo.type.title1,
                            color = Echo.colors.textPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text("Hosted by ${show.host}", style = Echo.type.callout, color = Echo.colors.accent, textAlign = TextAlign.Center)
                        Text(show.category, style = Echo.type.footnote, color = Echo.colors.textSecondary, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(s.s3))
                        EchoButton(
                            if (isSubscribed) "Following" else "Follow",
                            { PodcastProgressStore.toggleSubscribe(show.id) },
                            style = EchoButtonStyle.Tinted,
                        )
                        Spacer(Modifier.height(s.s4))
                        Text(show.description, style = Echo.type.subhead, color = Echo.colors.textSecondary)
                    }
                }

                item(key = "show_ep_header") {
                    EchoShelfHeader("Episodes (${show.episodes.size})", modifier = Modifier.padding(top = s.s5))
                }

                items(show.episodes, key = { it.id }) { ep ->
                    val prog = progressMap[ep.id]
                    val mins = (ep.durationMs / 60_000L).coerceAtLeast(1L)
                    val isCurrentEpisode = playbackState.currentTrack?.id == ep.id
                    val isEpisodePlaying = isCurrentEpisode && playbackState.isPlaying
                    val play = {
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
                    Column {
                        EchoRow(
                            title = ep.title,
                            subtitle = "${ep.releaseDate} · $mins min",
                            active = isCurrentEpisode,
                            showSeparator = false,
                            onClick = play,
                            trailing = {
                                EchoIconButton(
                                    icon = when {
                                        isEpisodePlaying -> Icons.Rounded.Pause
                                        prog?.isCompleted == true -> Icons.Rounded.CheckCircle
                                        else -> Icons.Rounded.PlayArrow
                                    },
                                    contentDescription = if (isEpisodePlaying) "Pause episode" else "Play episode",
                                    onClick = play,
                                    tint = Echo.colors.accent,
                                )
                            },
                        )
                        Text(
                            ep.summary,
                            style = Echo.type.footnote,
                            color = Echo.colors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = s.screenMargin),
                        )
                        if (prog != null && prog.positionMs > 0L) {
                            LinearProgressIndicator(
                                progress = { prog.fraction },
                                color = Echo.colors.accent,
                                trackColor = Echo.colors.fill,
                                modifier = Modifier
                                    .padding(horizontal = s.screenMargin, vertical = s.s2)
                                    .fillMaxWidth()
                                    .height(s.s1 - s.hairline * 2)
                                    .clip(Echo.shapes.pill),
                            )
                        }
                        Spacer(Modifier.height(s.s3))
                        EchoDivider(s.screenMargin)
                    }
                }
            }
        }
        EchoNavBar(
            title = show?.title ?: "Podcast",
            onBack = onBack,
            progress = progress,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}
