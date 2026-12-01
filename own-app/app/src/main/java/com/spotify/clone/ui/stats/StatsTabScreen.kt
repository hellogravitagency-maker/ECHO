package com.spotify.clone.ui.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAvatar
import com.spotify.clone.core.designsystem.EchoEmptyState
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoLargeTitleScaffold
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoSegmented
import com.spotify.clone.core.designsystem.EchoShelfCard
import com.spotify.clone.core.designsystem.EchoShelfHeader
import com.spotify.clone.core.designsystem.EchoShelfShape
import com.spotify.clone.core.designsystem.EchoTrackRow
import com.spotify.clone.core.designsystem.LocalEchoChromeBottom
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.profile.PrismAvatarOption
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.ui.common.adaptiveContentWidth
import com.spotify.clone.ui.components.TrackOptionsBottomSheet

private val SpinnerSize = 20.dp
private val SpinnerStroke = 2.dp

/** Sound Capsule tab: large title, one hero card, period picker, top artists and recent tracks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsTabScreen(
    onOpenSearch: () -> Unit,
    onOpenQuickActions: () -> Unit,
    onOpenGenres: () -> Unit,
    onOpenFullStats: () -> Unit,
    onArtistClick: (String) -> Unit,
    viewModel: ListeningStatsViewModel = viewModel(),
) {
    val context = LocalContext.current
    val c = Echo.colors
    val musicController = remember { MusicController.getInstance(context) }
    val playbackState by musicController.playbackState.collectAsState()
    val state by viewModel.uiState.collectAsState()
    val userName by UserProfileManager.userName.collectAsState()
    val avatarId by UserProfileManager.avatarId.collectAsState()
    val activeAvatar = PrismAvatarOption.fromId(avatarId)
    val listState = rememberLazyListState()

    var selectedTrackForOptions by remember { mutableStateOf<Track?>(null) }

    EchoLargeTitleScaffold(
        title = "Sound Capsule",
        actions = {
            EchoIconButton(Icons.Filled.Search, "Search", onOpenSearch, EchoIconButtonStyle.Tinted)
            EchoAvatar(
                initial = userName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "E",
                gradient = listOf(activeAvatar.startColor, activeAvatar.endColor),
                onClick = onOpenQuickActions,
            )
        },
        listState = listState,
        modifier = Modifier.fillMaxSize().background(c.bgGrouped),
    ) { padding ->
        if (state.isLoading && state.recentTracks.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.padding(padding).size(SpinnerSize), color = c.textSecondary, strokeWidth = SpinnerStroke)
            }
            return@EchoLargeTitleScaffold
        }

        PullToRefreshBox(
            isRefreshing = state.isLoading,
            onRefresh = { viewModel.dispatch(ListeningStatsEvent.Refresh) },
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        top = padding.calculateTopPadding() + Echo.spacing.s2,
                        bottom = LocalEchoChromeBottom.current + Echo.insets.contentTailPadding,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Echo.spacing.s5),
                    modifier = Modifier.fillMaxSize().adaptiveContentWidth(),
                ) {
                    item(key = "stats_hero") {
                        StatsHeroCard(
                            plays = state.totalTracksPlayed.toLong(),
                            minutes = state.estimatedMinutes,
                            likedCount = state.likedSongsCount.toLong(),
                            artistCount = state.topArtists.size.toLong(),
                            playlistCount = state.playlistsCount.toLong(),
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

                    item(key = "stats_links") {
                        EchoGroupSection {
                            row(Icons.Filled.Person, userName.ifBlank { "Listener" }, value = "Full stats", onClick = onOpenFullStats)
                            row(Icons.Filled.Headset, "Explore genres", onClick = onOpenGenres)
                        }
                    }

                    if (state.topArtists.isNotEmpty()) {
                        item(key = "stats_top_artists_strip") {
                            Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                                EchoShelfHeader("Top Artists")
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(Echo.spacing.shelfCardGap),
                                    contentPadding = PaddingValues(horizontal = Echo.spacing.screenMargin),
                                ) {
                                    items(state.topArtists, key = { it.name }) { artist ->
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
                                        EchoShelfCard(
                                            title = artist.name,
                                            subtitle = null,
                                            artworkUrl = avatarUrl,
                                            onClick = { onArtistClick(artist.name) },
                                            shape = EchoShelfShape.Circle,
                                            fallbackArtworkUrl = trackFallback,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.recentTracks.isEmpty()) {
                        item(key = "stats_empty") {
                            EchoEmptyState(
                                icon = Icons.Filled.Headset,
                                title = "Your Sound Capsule is waiting",
                                message = "Play some music to see your top artists and listening history here.",
                            )
                        }
                    } else {
                        item(key = "stats_recent_header") { EchoShelfHeader("Recent Tracks") }
                        itemsIndexed(
                            items = state.recentTracks,
                            key = { index, track -> "recent_${track.id}_$index" },
                        ) { index, track ->
                            EchoTrackRow(
                                track = track,
                                isPlaying = playbackState.currentTrack?.id == track.id,
                                onClick = { viewModel.dispatch(ListeningStatsEvent.PlayTrack(track)) },
                                onMore = { selectedTrackForOptions = track },
                                showSeparator = index < state.recentTracks.lastIndex,
                            )
                        }
                    }
                }
            }
        }
    }

    selectedTrackForOptions?.let { track ->
        TrackOptionsBottomSheet(
            track = track,
            musicController = musicController,
            onDismiss = { selectedTrackForOptions = null },
            onViewArtist = onArtistClick,
        )
    }
}

/** One `surface` r20 card: plays as the hero numeral, listen time, then three stat blocks. */
@Composable
internal fun StatsHeroCard(
    plays: Long,
    minutes: Int,
    likedCount: Long,
    artistCount: Long,
    playlistCount: Long,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    val hrs = minutes / 60
    val mins = minutes % 60
    Column(
        modifier
            .fillMaxWidth()
            .clip(Echo.shapes.feature)
            .background(c.surface)
            .padding(Echo.spacing.s5),
        verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4),
    ) {
        Column {
            Text(formatStatCount(rememberAnimatedStatCount(plays)), style = Echo.type.display.tabular(), color = c.textPrimary, maxLines = 1)
            Text(
                "Plays · ${if (hrs > 0) "${hrs}h ${mins}m" else "${mins}m"} listened",
                style = Echo.type.footnote.tabular(),
                color = c.textSecondary,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s3)) {
            StatBlock("Liked", likedCount, Modifier.weight(1f))
            StatBlock("Artists", artistCount, Modifier.weight(1f))
            StatBlock("Playlists", playlistCount, Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatBlock(label: String, value: Long, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(formatStatCount(rememberAnimatedStatCount(value)), style = Echo.type.title1.tabular(), color = Echo.colors.accent, maxLines = 1)
        Text(label, style = Echo.type.footnote, color = Echo.colors.textSecondary, maxLines = 1)
    }
}

/** Counts up once on first show. Reduced motion: no count-up. */
@Composable
private fun rememberAnimatedStatCount(target: Long): Long {
    val reduced = LocalReducedMotion.current
    val animated = remember { Animatable(if (reduced) target.toFloat() else 0f) }
    LaunchedEffect(target, reduced) {
        if (reduced) animated.snapTo(target.toFloat()) else animated.animateTo(target.toFloat(), EchoMotion.Gentle)
    }
    return animated.value.toLong()
}

internal fun formatStatCount(value: Long): String = if (value <= 0L) "0" else "%,d".format(value)
