package com.spotify.clone.ui.stats

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.designsystem.AppleEmptyState
import com.spotify.clone.core.designsystem.EchoArtistAvatar
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.ExpressiveLoadingIndicator
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.profile.PrismAvatarOption
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.ui.common.BadgePillShape
import com.spotify.clone.ui.common.ExpressiveGroupTrackRow
import com.spotify.clone.ui.common.ExpressiveHeader
import com.spotify.clone.ui.common.ExpressiveHeroShape
import com.spotify.clone.ui.common.ExpressivePillShape
import com.spotify.clone.ui.common.HeaderActionIcon
import com.spotify.clone.ui.common.HeroInnerShape
import com.spotify.clone.ui.common.ListContainerShape
import com.spotify.clone.ui.common.StatPillShape
import com.spotify.clone.ui.common.adaptiveContentWidth
import com.spotify.clone.ui.common.groupPositionFor
import com.spotify.clone.ui.common.safeHorizontalContentPadding
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.shell.FloatingNavDefaults

/**
 * LastWave-style Statistics tab:
 * ExpressiveHeader + profile/timer row + CollapsingStatsHeader + ListContainerShape recent/top list.
 */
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
    val musicController = remember { MusicController.getInstance(context) }
    val playbackState by musicController.playbackState.collectAsState()
    val state by viewModel.uiState.collectAsState()
    val userName by UserProfileManager.userName.collectAsState()
    val avatarId by UserProfileManager.avatarId.collectAsState()
    val activeAvatar = PrismAvatarOption.fromId(avatarId)

    var selectedTrackForOptions by remember { mutableStateOf<Track?>(null) }
    var periodMenuExpanded by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                ExpressiveHeader(
                    title = "Sound Capsule",
                    modifier = Modifier.adaptiveContentWidth(maxWidth = 860.dp),
                    actions = {
                        HeaderActionIcon(Icons.Filled.Search, "Search", onOpenSearch)
                        IconButton(onClick = onOpenQuickActions) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(listOf(activeAvatar.startColor, activeAvatar.endColor)),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = userName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "E",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                            }
                        }
                    },
                )
            }
        },
    ) { scaffoldPadding ->
        if (state.isLoading && state.recentTracks.isEmpty()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(scaffoldPadding)
                    .safeHorizontalContentPadding(),
                contentAlignment = Alignment.Center,
            ) {
                ExpressiveLoadingIndicator(size = 48.dp)
            }
            return@Scaffold
        }

        val listState = rememberLazyListState()
        val statsCollapse = rememberStatsHeaderCollapse()
        val statsScrollConnection = remember(statsCollapse, listState) { statsCollapse.connection(listState) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .adaptiveContentWidth(maxWidth = 860.dp)
                    .safeHorizontalContentPadding()
                    .nestedScroll(statsScrollConnection),
            ) {
                // Header row: user pill + listen time badge
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        onClick = onOpenFullStats,
                        shape = BadgePillShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.Person,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                userName.ifBlank { "Listener" },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    Surface(
                        shape = BadgePillShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                Icons.Filled.Headset,
                                contentDescription = "Listen time",
                                modifier = Modifier.size(17.dp),
                                tint = if (playbackState.isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(6.dp))
                            val hrs = state.estimatedMinutes / 60
                            val mins = state.estimatedMinutes % 60
                            Text(
                                if (hrs > 0) "${hrs}h ${mins}m" else "${mins}m",
                                style = MaterialTheme.typography.labelLarge.tabularFigures(),
                                fontWeight = FontWeight.SemiBold,
                                color = if (playbackState.isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                CollapsingStatsHeader(
                    state = statsCollapse,
                    listState = listState,
                    expanded = {
                        StatsHeroCard(
                            plays = state.totalTracksPlayed.toLong(),
                            likedCount = state.likedSongsCount.toLong(),
                            artistCount = state.topArtists.size.toLong(),
                            playlistCount = state.playlistsCount.toLong(),
                            onOpenGenres = onOpenGenres,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    },
                    compact = {
                        StatsCompactRow(
                            plays = state.totalTracksPlayed.toLong(),
                            likedCount = state.likedSongsCount.toLong(),
                            artistCount = state.topArtists.size.toLong(),
                            playlistCount = state.playlistsCount.toLong(),
                            onExpand = statsCollapse::expand,
                            onOpenGenres = onOpenGenres,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    },
                )

                Spacer(Modifier.height(10.dp))

                PullToRefreshBox(
                    isRefreshing = state.isLoading,
                    onRefresh = { viewModel.dispatch(ListeningStatsEvent.Refresh) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp)
                            .clip(ListContainerShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        // Mix / Activity Header + Period dropdown
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Listening Activity",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Box {
                                Surface(
                                    onClick = { periodMenuExpanded = true },
                                    shape = ExpressivePillShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.Sort,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = state.period.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Icon(
                                            Icons.Filled.ExpandMore,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = periodMenuExpanded,
                                    onDismissRequest = { periodMenuExpanded = false },
                                    shape = RoundedCornerShape(20.dp),
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    StatsPeriod.entries.forEach { period ->
                                        DropdownMenuItem(
                                            text = { Text(period.label) },
                                            onClick = {
                                                viewModel.dispatch(ListeningStatsEvent.SelectPeriod(period))
                                                periodMenuExpanded = false
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(
                                start = 10.dp,
                                end = 10.dp,
                                top = 2.dp,
                                bottom = FloatingNavDefaults.contentBottomPadding(),
                            ),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            if (state.topArtists.isNotEmpty()) {
                                item(key = "stats_top_artists_strip") {
                                    Column(Modifier.padding(bottom = 12.dp)) {
                                        Text(
                                            "Top Artists",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
                                        )
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            contentPadding = PaddingValues(horizontal = 4.dp),
                                        ) {
                                            items(state.topArtists, key = { it.name }) { artist ->
                                                val avatarUrl = remember(artist.name) {
                                                    WorldOnboardingCatalog.findOnboardingArtist(artist.name)?.avatarUrl.orEmpty()
                                                }
                                                Surface(
                                                    onClick = { onArtistClick(artist.name) },
                                                    shape = RoundedCornerShape(18.dp),
                                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                    ) {
                                                        EchoArtistAvatar(
                                                            name = artist.name,
                                                            avatarUrl = avatarUrl,
                                                            size = 36.dp,
                                                        )
                                                        Column {
                                                            Text(
                                                                text = artist.name,
                                                                style = MaterialTheme.typography.labelLarge,
                                                                fontWeight = FontWeight.Bold,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                            Text(
                                                                text = if (artist.playCount == 1) "1 play" else "${artist.playCount} plays",
                                                                style = MaterialTheme.typography.labelSmall.tabularFigures(),
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (state.recentTracks.isEmpty()) {
                                item(key = "stats_empty") {
                                    AppleEmptyState(
                                        icon = Icons.Filled.Headset,
                                        title = "Your Sound Capsule is waiting",
                                        subtitle = "Play some music to see your top artists and listening history here.",
                                    )
                                }
                            } else {
                                item(key = "stats_recent_header") {
                                    Text(
                                        "Recent Tracks",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp),
                                    )
                                }
                                itemsIndexed(
                                    items = state.recentTracks,
                                    key = { index, track -> "recent_${track.id}_$index" },
                                ) { index, track ->
                                    val isPlaying = playbackState.currentTrack?.id == track.id
                                    ExpressiveGroupTrackRow(
                                        title = track.title,
                                        subtitle = track.artistName,
                                        position = groupPositionFor(index, state.recentTracks.size),
                                        isPlaying = isPlaying,
                                        onClick = { viewModel.dispatch(ListeningStatsEvent.PlayTrack(track)) },
                                        onLongClick = { selectedTrackForOptions = track },
                                        leading = {
                                            EchoArtworkImage(
                                                imageUrl = track.coverArtUrl,
                                                contentDescription = track.title,
                                                modifier = Modifier.size(48.dp),
                                                cornerRadius = 10.dp,
                                            )
                                        },
                                        trailing = {
                                            IconButton(onClick = { selectedTrackForOptions = track }) {
                                                Icon(
                                                    Icons.Filled.MoreVert,
                                                    contentDescription = "Options",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        },
                                    )
                                }
                            }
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

@Composable
private fun StatsHeroCard(
    plays: Long,
    likedCount: Long,
    artistCount: Long,
    playlistCount: Long,
    onOpenGenres: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(350)) + expandVertically(tween(350)),
        modifier = modifier,
    ) {
        Surface(
            shape = ExpressiveHeroShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                Surface(
                    shape = HeroInnerShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.align(Alignment.Center),
                        ) {
                            Text(
                                text = formatStatCount(rememberAnimatedStatCount(plays)),
                                style = MaterialTheme.typography.displaySmall.tabularFigures(),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = "Plays",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                            )
                        }
                        Surface(
                            shape = ExpressivePillShape,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(46.dp)
                                .align(Alignment.CenterEnd),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                IconButton(onClick = onOpenGenres) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = "Explore genres",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatHeroPill("Liked", likedCount, Modifier.weight(1f))
                    StatHeroPill("Artists", artistCount, Modifier.weight(1f))
                    StatHeroPill("Playlists", playlistCount, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun StatHeroPill(label: String, value: Long, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = StatPillShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
    ) {
        Column(
            Modifier.padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                formatStatCount(rememberAnimatedStatCount(value)),
                style = MaterialTheme.typography.titleMedium.tabularFigures(),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatsCompactRow(
    plays: Long,
    likedCount: Long,
    artistCount: Long,
    playlistCount: Long,
    onExpand: () -> Unit,
    onOpenGenres: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onExpand,
        shape = ExpressiveHeroShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(StatsCompactHeight),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        formatStatCount(plays),
                        style = MaterialTheme.typography.titleMedium.tabularFigures(),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                    )
                    Text(
                        "Plays",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                        maxLines = 1,
                    )
                }
            }
            CompactStatCell("Liked", likedCount, Modifier.weight(1f))
            CompactStatCell("Artists", artistCount, Modifier.weight(1f))
            CompactStatCell("Lists", playlistCount, Modifier.weight(1f))
            Surface(
                shape = ExpressivePillShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp),
            ) {
                IconButton(onClick = onOpenGenres) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Explore genres",
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactStatCell(label: String, value: Long, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            formatStatCount(value),
            style = MaterialTheme.typography.titleSmall.tabularFigures(),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun rememberAnimatedStatCount(target: Long): Long {
    val animated = remember { Animatable(0f) }
    LaunchedEffect(target) {
        animated.animateTo(
            targetValue = target.toFloat(),
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessVeryLow,
            ),
        )
    }
    return animated.value.toLong()
}

private fun formatStatCount(value: Long): String = if (value <= 0L) "0" else "%,d".format(value)
