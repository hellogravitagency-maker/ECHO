package com.spotify.clone.ui.stats

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoArtistAvatar
import com.spotify.clone.core.designsystem.EchoEmptyState
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoSegmented
import com.spotify.clone.core.designsystem.EchoShelfHeader
import com.spotify.clone.core.designsystem.EchoTrackRow
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance

private val SpinnerSize = 20.dp
private val SpinnerStroke = 2.dp
private val BarHeight = 4.dp
private val CollapseDistance = 52.dp

// Single-hue ramp: accent at 100%, 60%, 30% for the top genres.
private val GenreRamp = floatArrayOf(1f, 0.6f, 0.3f)

/** Full listening stats: hero card, genre bars, top artists, recent tracks. */
@Composable
fun ListeningStatsScreen(
    onBack: () -> Unit,
    onArtistClick: (String) -> Unit = {},
    viewModel: ListeningStatsViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val c = Echo.colors
    val musicController = remember { MusicController.getInstance(context) }
    val state by viewModel.uiState.collectAsState()
    val playbackState by musicController.playbackState.collectAsState()
    var selectedTrackForOptions by remember { mutableStateOf<Track?>(null) }
    val miniPlayerClearance = LocalMiniPlayerScrollClearance.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + Echo.insets.navBarHeight
    val listState = rememberLazyListState()
    val collapsePx = with(LocalDensity.current) { CollapseDistance.toPx() }
    val progress = remember(listState, collapsePx) {
        { if (listState.firstVisibleItemIndex == 0) (listState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f) else 1f }
    }

    Box(modifier.fillMaxSize().background(c.bgGrouped)) {
        when {
            state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(SpinnerSize), color = c.textSecondary, strokeWidth = SpinnerStroke)
            }

            state.recentTracks.isEmpty() && state.totalTracksPlayed == 0 -> EchoEmptyState(
                icon = Icons.Rounded.BarChart,
                title = "Your Sound Capsule is waiting",
                message = "Play a few songs to see your minutes listened, favorite artists, and top sounds.",
                modifier = Modifier.fillMaxSize().padding(top = topInset),
            )

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = topInset, bottom = miniPlayerClearance + navBottom + Echo.insets.contentTailPadding),
                verticalArrangement = Arrangement.spacedBy(Echo.spacing.s5)
            ) {
                item(key = "stats_title") {
                    Text(
                        "Your Sound Capsule",
                        style = Echo.type.largeTitle,
                        color = c.textPrimary,
                        modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin),
                    )
                }

                item(key = "stats_period") {
                    EchoSegmented(
                        options = StatsPeriod.entries,
                        selected = state.period,
                        label = { it.label },
                        onSelect = { viewModel.dispatch(ListeningStatsEvent.SelectPeriod(it)) },
                        modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin),
                    )
                }

                item(key = "stats_summary") {
                    StatsHeroCard(
                        plays = state.totalTracksPlayed.toLong(),
                        minutes = state.estimatedMinutes,
                        likedCount = state.likedSongsCount.toLong(),
                        artistCount = state.topArtists.size.toLong(),
                        playlistCount = state.playlistsCount.toLong(),
                        modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin),
                    )
                }

                if (state.topGenres.isNotEmpty()) {
                    item(key = "stats_genres") {
                        Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                            EchoShelfHeader("Top Genres")
                            Column(
                                Modifier
                                    .padding(horizontal = Echo.spacing.screenMargin)
                                    .fillMaxWidth()
                                    .clip(Echo.shapes.card)
                                    .background(c.surface)
                                    .padding(Echo.spacing.s4),
                                verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
                            ) {
                                state.topGenres.forEachIndexed { rank, stat ->
                                    val targetShare = stat.shareFraction.coerceIn(0f, 1f)
                                    val animatedShare by animateFloatAsState(
                                        targetValue = targetShare,
                                        animationSpec = if (LocalReducedMotion.current) snap() else EchoMotion.Gentle,
                                        label = "genre_bar_$rank",
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s1)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(stat.genre.displayName, style = Echo.type.subhead, color = c.textPrimary)
                                            Text("${(stat.shareFraction * 100).toInt()}%", style = Echo.type.footnote.tabular(), color = c.textSecondary)
                                        }
                                        Box(Modifier.fillMaxWidth().height(BarHeight).clip(Echo.shapes.pill).background(c.fill)) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth(animatedShare)
                                                    .fillMaxHeight()
                                                    .background(c.accent.copy(alpha = GenreRamp[rank.coerceAtMost(GenreRamp.lastIndex)]))
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (state.topArtists.isNotEmpty()) {
                    item(key = "stats_artists_header") { EchoShelfHeader("Top Artists") }
                    items(state.topArtists, key = { "stat_artist_${it.name}" }) { artist ->
                        val avatarUrl = remember(artist.name) {
                            WorldOnboardingCatalog.findOnboardingArtist(artist.name)?.avatarUrl.orEmpty()
                        }
                        val trackFallback = remember(artist.name, state.recentTracks) {
                            state.recentTracks.firstOrNull { tr ->
                                tr.coverArtUrl.isNotBlank() &&
                                    WorldOnboardingCatalog.extractArtistTokens(tr.artistName)
                                        .any { it.equals(artist.name, ignoreCase = true) }
                            }?.coverArtUrl.orEmpty()
                        }
                        EchoRow(
                            leading = { EchoArtistAvatar(name = artist.name, avatarUrl = avatarUrl, size = Echo.spacing.artRow, fallbackUrl = trackFallback) },
                            title = artist.name,
                            trailing = {
                                Text(
                                    if (artist.playCount == 1) "1 play" else "${artist.playCount} plays",
                                    style = Echo.type.footnote.tabular(),
                                    color = c.textSecondary,
                                    modifier = Modifier.padding(end = Echo.spacing.s3),
                                )
                            },
                            onClick = { onArtistClick(artist.name) },
                        )
                    }
                }

                if (state.recentTracks.isNotEmpty()) {
                    item(key = "stats_recent_header") { EchoShelfHeader("Recently Played") }
                    val recent = state.recentTracks.take(10)
                    items(recent.size, key = { idx -> "stat_track_${recent[idx].id}_$idx" }) { idx ->
                        val track = recent[idx]
                        EchoTrackRow(
                            track = track,
                            isPlaying = playbackState.currentTrack?.id == track.id && playbackState.isPlaying,
                            onClick = { viewModel.dispatch(ListeningStatsEvent.PlayTrack(track)) },
                            onMore = { selectedTrackForOptions = track },
                            onSwipeQueue = { musicController.playNext(track) },
                            onSwipeFavorite = { musicController.toggleFavorite(track) },
                            showSeparator = idx < recent.lastIndex,
                        )
                    }
                }
            }
        }

        EchoNavBar(title = "Your Sound Capsule", onBack = onBack, progress = progress)

        selectedTrackForOptions?.let { track ->
            TrackOptionsBottomSheet(
                track = track,
                musicController = musicController,
                onDismiss = { selectedTrackForOptions = null },
                onViewArtist = { artist ->
                    selectedTrackForOptions = null
                    onArtistClick(artist)
                },
            )
        }
    }
}
