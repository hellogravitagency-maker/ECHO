package com.spotify.clone.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.spotify.clone.core.designsystem.EchoArtistAvatar
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.LivingEqualizer
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.echoPressable
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.Artist
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.profile.PrismAvatarOption
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.ui.common.AppleGlassHeader
import com.spotify.clone.ui.common.ExpressiveGroupTrackRow
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.HeaderActionIcon
import com.spotify.clone.ui.common.adaptiveContentWidth
import com.spotify.clone.ui.common.groupPositionFor
import com.spotify.clone.ui.common.safeHorizontalContentPadding
import com.spotify.clone.ui.components.AiDjBottomSheet
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.feed.CardTokens
import com.spotify.clone.ui.feed.FeedSectionHeader
import com.spotify.clone.ui.feed.ShelfSquareCard
import com.spotify.clone.ui.feed.rememberSquareCardWidth
import com.spotify.clone.ui.navigation.Screen
import com.spotify.clone.ui.podcast.PodcastCatalog
import com.spotify.clone.ui.podcast.PodcastProgressStore
import com.spotify.clone.ui.shell.FloatingNavDefaults
import java.util.Calendar
import java.util.Locale

private enum class HomeFilter(val label: String) {
    ALL("All"),
    MUSIC("Music"),
    PODCASTS("Podcasts"),
}

/**
 * Uncluttered, Apple-crafted Home screen:
 * - Single floating translucent greeting header with All / Music / Podcasts filter pills
 * - Zero nested section cards; generous breathing room directly on canvas
 * - Spotify Jump Back In 2-column grid, Made For You (Discover Weekly, Release Radar, Daylist, Daily Mixes),
 *   1-tap AI DJ launcher, Recently Played, Podcasts to resume, New Releases, Top Charts, and Artists.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onPlaylistClick: (String) -> Unit,
    onArtistClick: (String) -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenDiscover: () -> Unit = {},
    onNavigateToRoute: (String) -> Unit = {},
    scrollToTopTrigger: Long = 0L,
    modifier: Modifier = Modifier,
    onOpenStats: () -> Unit = { onNavigateToRoute(Screen.Stats.route) },
    onOpenSettings: () -> Unit = { onNavigateToRoute(Screen.Settings.route) },
    onOpenPodcasts: () -> Unit = { onNavigateToRoute(Screen.Podcasts.route) },
    onOpenPodcastShow: (String) -> Unit = { showId -> onNavigateToRoute(Screen.PodcastShow.createRoute(showId)) },
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        HomeSectionsManager.init(context)
        PodcastProgressStore.init(context)
    }

    val homeSections by HomeSectionsManager.sections.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val musicController = remember { MusicController.getInstance(context) }
    val state by viewModel.uiState.collectAsState()
    val playbackState by musicController.playbackState.collectAsState()
    val podcastProgress by PodcastProgressStore.progressMap.collectAsState()
    val subscribedPodcastIds by PodcastProgressStore.subscribedShowIds.collectAsState()
    val userName by UserProfileManager.userName.collectAsState()
    val avatarId by UserProfileManager.avatarId.collectAsState()
    val activeAvatar = PrismAvatarOption.fromId(avatarId)
    val avatarInitial = remember(userName) {
        userName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "E"
    }

    var selectedTrackForOptions by remember { mutableStateOf<Track?>(null) }
    var showAiDjSheet by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf(HomeFilter.ALL) }
    val listState = rememberLazyListState()
    val greetingText = remember { timeGreeting() }
    val greetingSubtitle = remember(userName, state.dailyDateLabel) {
        val cleanName = userName.trim()
        if (cleanName.isNotBlank() && !cleanName.equals("Listener", ignoreCase = true)) {
            "$cleanName • ${state.dailyDateLabel}"
        } else {
            state.dailyDateLabel
        }
    }

    val inProgressPodcasts = remember(podcastProgress) {
        PodcastCatalog.shows.flatMap { show ->
            show.episodes.mapNotNull { ep ->
                val prog = podcastProgress[ep.id]
                if (prog != null && prog.positionMs > 0L && !prog.isCompleted) {
                    Triple(show, ep, prog)
                } else null
            }
        }.sortedByDescending { it.third.updatedAtMs }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.dispatch(HomeEvent.CheckDailyRollover)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0L) {
            listState.animateScrollToItem(0)
        }
    }

    val screenBg = MaterialTheme.colorScheme.background
    val screenMode = when {
        state.isLoading -> 0
        state.errorMessage != null && state.featuredPlaylists.isEmpty() -> 1
        else -> 2
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(screenBg),
        contentAlignment = Alignment.TopCenter,
    ) {
        GlassHeaderLayout(
            modifier = Modifier
                .fillMaxSize()
                .adaptiveContentWidth(maxWidth = 920.dp),
            header = { headerModifier ->
                AppleGlassHeader(
                    title = greetingText,
                    subtitle = greetingSubtitle,
                    modifier = headerModifier,
                    scrollFadeEnabled = true,
                    actions = {
                        HeaderActionIcon(Icons.Rounded.BarChart, "Sound Capsule", onOpenStats)
                        HeaderActionIcon(Icons.Rounded.Settings, "Settings", onOpenSettings)
                        IconButton(onClick = onSettingsClick) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(listOf(activeAvatar.startColor, activeAvatar.endColor)),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = avatarInitial,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                            }
                        }
                    },
                    bottomContent = {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HomeFilter.entries.forEach { filter ->
                                val isSelected = selectedFilter == filter
                                Surface(
                                    onClick = { selectedFilter = filter },
                                    shape = CircleShape,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Text(
                                        text = filter.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    },
                )
            },
        ) { topInset ->
            AnimatedContent(
                targetState = screenMode,
                transitionSpec = {
                    fadeIn(tween(220, easing = EchoMotion.EaseOutStrong)) togetherWith fadeOut(tween(150))
                },
                modifier = Modifier.fillMaxSize(),
                label = "home_state_transition",
            ) { mode ->
                when (mode) {
                    0 -> Box(Modifier.padding(top = topInset)) {
                        HomeScreenSkeleton(isDarkMode = isDarkMode)
                    }
                    1 -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = topInset, start = 32.dp, end = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = state.errorMessage ?: "Couldn't load your feed",
                                color = MaterialTheme.colorScheme.onBackground,
                                style = MaterialTheme.typography.titleLarge,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { viewModel.dispatch(HomeEvent.Refresh) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                shape = RoundedCornerShape(EchoRadius.pill),
                            ) {
                                Text("Try Again", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    else -> PullToRefreshBox(
                        isRefreshing = state.isRefreshing,
                        onRefresh = { viewModel.dispatch(HomeEvent.Refresh) },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        val madeForYouItems = remember(
                            state.madeForYouPlaylists,
                            state.featuredPlaylists,
                        ) {
                            state.madeForYouPlaylists.ifEmpty { state.featuredPlaylists }
                        }

                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .safeHorizontalContentPadding(),
                            contentPadding = PaddingValues(
                                top = topInset + 10.dp,
                                bottom = FloatingNavDefaults.contentBottomPadding(),
                            ),
                            verticalArrangement = Arrangement.spacedBy(EchoSpacing.sectionSpacing),
                        ) {
                            if (selectedFilter == HomeFilter.PODCASTS) {
                                // Dedicated Podcasts View
                                if (inProgressPodcasts.isNotEmpty()) {
                                    item(key = "pod_resume_only", contentType = "podcasts_resume") {
                                        Column {
                                            FeedSectionHeader(
                                                title = "Jump Back Into Podcasts",
                                                subtitle = "Pick up where you left off",
                                                actionLabel = "See all",
                                                onActionClick = onOpenPodcasts,
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 20.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                items(inProgressPodcasts, key = { "pod_prog_${it.second.id}" }) { (show, ep, prog) ->
                                                    PodcastResumeCard(
                                                        showTitle = show.title,
                                                        episodeTitle = ep.title,
                                                        coverUrl = show.coverUrl,
                                                        remainingMins = (((ep.durationMs - prog.positionMs).coerceAtLeast(0L)) / 60_000L).coerceAtLeast(1L),
                                                        progress = prog.fraction,
                                                        onClick = { onOpenPodcastShow(show.id) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                item(key = "pod_shows_only", contentType = "podcast_shows") {
                                    Column {
                                        FeedSectionHeader(
                                            title = "Podcasts For You",
                                            subtitle = "Shows & stories worth a listen",
                                            actionLabel = "Browse",
                                            onActionClick = onOpenPodcasts,
                                        )
                                        Spacer(Modifier.height(12.dp))
                                        Column(
                                            modifier = Modifier.padding(horizontal = 20.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            PodcastCatalog.shows.forEach { show ->
                                                val isFollowing = show.id in subscribedPodcastIds
                                                Surface(
                                                    onClick = { onOpenPodcastShow(show.id) },
                                                    shape = RoundedCornerShape(EchoRadius.lg),
                                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(14.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        AsyncImage(
                                                            model = show.coverUrl,
                                                            contentDescription = show.title,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier
                                                                .size(64.dp)
                                                                .clip(RoundedCornerShape(14.dp)),
                                                        )
                                                        Spacer(Modifier.width(14.dp))
                                                        Column(Modifier.weight(1f)) {
                                                            Text(
                                                                text = if (isFollowing) "${show.category} • Following" else show.category,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.primary,
                                                                fontWeight = FontWeight.SemiBold,
                                                            )
                                                            Text(
                                                                text = show.title,
                                                                style = MaterialTheme.typography.titleMedium,
                                                                fontWeight = FontWeight.Bold,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                            Text(
                                                                text = "${show.host} • ${show.episodes.size} episodes",
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                // ALL or MUSIC view — ordered by HomeSectionsManager
                                homeSections.filter { it.isEnabled }.forEach { sectionConfig ->
                                    when (sectionConfig.id) {
                                        "quick_picks" -> {
                                if (state.quickPicks.isNotEmpty()) {
                                    item(key = "sec_quick_picks", contentType = "quick_picks") {
                                        Column {
                                            FeedSectionHeader(
                                                title = "Jump Back In",
                                                onLongClick = { onNavigateToRoute(Screen.HomeSections.route) },
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            Column(
                                                modifier = Modifier.padding(horizontal = 20.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                state.quickPicks.take(6).chunked(2).forEach { rowItems ->
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        rowItems.forEach { playlist ->
                                                            val isActive = playbackState.isPlaying &&
                                                                playlist.tracks.any { it.id == playbackState.currentTrack?.id }
                                                            QuickPickBentoTile(
                                                                playlist = playlist,
                                                                isPlaying = isActive,
                                                                onClick = { onPlaylistClick(playlist.id) },
                                                                modifier = Modifier.weight(1f),
                                                            )
                                                        }
                                                        if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                        }
                                        "made_for_you" -> {
                                if (madeForYouItems.isNotEmpty()) {
                                    item(key = "sec_made_for_you", contentType = "made_for_you") {
                                        Column {
                                            FeedSectionHeader(
                                                title = "Made For You",
                                                subtitle = "Fresh daily mixes & weekly picks",
                                                actionLabel = "Auto Mix",
                                                onActionClick = { onNavigateToRoute(Screen.Generate.route) },
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 20.dp),
                                                horizontalArrangement = Arrangement.spacedBy(CardTokens.cardGap),
                                            ) {
                                                items(madeForYouItems, key = { "mfy_${it.id}" }) { playlist ->
                                                    ShelfSquareCard(
                                                        title = playlist.name,
                                                        infoLine = playlist.ownerName.ifBlank { "Personalized mix" },
                                                        artworkUrl = playlist.coverArtUrl,
                                                        onClick = { onPlaylistClick(playlist.id) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                        }
                                        "ai_dj" -> {
                                if (true) {
                                    item(key = "sec_ai_dj", contentType = "ai_dj") {
                                        Surface(
                                            onClick = {
                                                viewModel.dispatch(HomeEvent.LaunchAiDj)
                                                showAiDjSheet = true
                                            },
                                            shape = RoundedCornerShape(22.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(46.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.GraphicEq,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onPrimary,
                                                        modifier = Modifier.size(22.dp),
                                                    )
                                                }
                                                Spacer(Modifier.width(14.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        text = "Play your AI DJ",
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    )
                                                    Text(
                                                        text = "${state.aiDjState.selectedPersona.displayName} • Voice-hosted personal mix",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                Spacer(Modifier.width(8.dp))
                                                Box(
                                                    modifier = Modifier
                                                        .size(36.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.PlayArrow,
                                                        contentDescription = "Start AI DJ",
                                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                        }
                                        "recents" -> {
                                if (state.recentlyPlayed.isNotEmpty()) {
                                    item(key = "sec_recent", contentType = "recent") {
                                        Column {
                                            FeedSectionHeader(
                                                title = "Recently Played",
                                                subtitle = "Jump right back in",
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 20.dp),
                                                horizontalArrangement = Arrangement.spacedBy(CardTokens.cardGap),
                                            ) {
                                                items(state.recentlyPlayed.take(14), key = { "recent_${it.id}" }) { track ->
                                                    ShelfSquareCard(
                                                        title = track.title,
                                                        infoLine = track.artistName,
                                                        artworkUrl = track.coverArtUrl,
                                                        cardWidth = rememberSquareCardWidth() * 0.88f,
                                                        onClick = { viewModel.dispatch(HomeEvent.PlayTrack(track, state.recentlyPlayed)) },
                                                        onLongClick = { selectedTrackForOptions = track },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                        }
                                        "podcasts" -> {
                                if (selectedFilter == HomeFilter.ALL) {
                                    item(key = "sec_podcasts", contentType = "podcasts") {
                                        Column {
                                            FeedSectionHeader(
                                                title = if (inProgressPodcasts.isNotEmpty()) "Jump Back Into Podcasts" else "Podcasts To Explore",
                                                actionLabel = "See all",
                                                onActionClick = onOpenPodcasts,
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 20.dp),
                                                horizontalArrangement = Arrangement.spacedBy(CardTokens.cardGap),
                                            ) {
                                                if (inProgressPodcasts.isNotEmpty()) {
                                                    items(inProgressPodcasts, key = { "hp_${it.second.id}" }) { (show, ep, prog) ->
                                                        PodcastResumeCard(
                                                            showTitle = show.title,
                                                            episodeTitle = ep.title,
                                                            coverUrl = show.coverUrl,
                                                            remainingMins = (((ep.durationMs - prog.positionMs).coerceAtLeast(0L)) / 60_000L).coerceAtLeast(1L),
                                                            progress = prog.fraction,
                                                            onClick = { onOpenPodcastShow(show.id) },
                                                        )
                                                    }
                                                }
                                                items(PodcastCatalog.shows, key = { "hshow_${it.id}" }) { show ->
                                                    ShelfSquareCard(
                                                        title = show.title,
                                                        infoLine = "${show.host} • ${show.category}",
                                                        artworkUrl = show.coverUrl,
                                                        onClick = { onOpenPodcastShow(show.id) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                        }
                                        "new_releases" -> {
                                if (state.newAlbums.isNotEmpty() || state.newSongsToday.isNotEmpty()) {
                                    if (state.newAlbums.isNotEmpty()) {
                                        item(key = "sec_new_albums", contentType = "new_albums") {
                                            Column {
                                                FeedSectionHeader(
                                                    title = "New Releases",
                                                    subtitle = "Fresh albums & singles for you",
                                                )
                                                Spacer(Modifier.height(12.dp))
                                                LazyRow(
                                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(CardTokens.cardGap),
                                                ) {
                                                    items(state.newAlbums.take(12), key = { "album_${it.id}" }) { album ->
                                                        val albGenre = remember(album.id, album.tracks) {
                                                            com.spotify.clone.core.recommendation.EchoRecommendationEngine.dominantGenreOf(
                                                                album.tracks,
                                                                "${album.name} ${album.ownerName}"
                                                            )
                                                        }
                                                        ShelfSquareCard(
                                                            title = album.name,
                                                            infoLine = buildString {
                                                                append(album.ownerName.ifBlank { "Album" })
                                                                if (albGenre != com.spotify.clone.core.model.MusicGenre.ALL) {
                                                                    append(" • ${albGenre.shortLabel}")
                                                                }
                                                            },
                                                            artworkUrl = album.coverArtUrl,
                                                            badgeText = "NEW",
                                                            onClick = { onPlaylistClick(album.id) },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        item(key = "sec_new_songs", contentType = "new_songs") {
                                            Column {
                                                FeedSectionHeader(
                                                    title = "New Releases",
                                                    subtitle = "Fresh songs for you",
                                                    onShuffleClick = {
                                                        val shuffled = state.newSongsToday.shuffled()
                                                        shuffled.firstOrNull()?.let { viewModel.dispatch(HomeEvent.PlayTrack(it, shuffled)) }
                                                    },
                                                )
                                                Spacer(Modifier.height(12.dp))
                                                LazyRow(
                                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(CardTokens.cardGap),
                                                ) {
                                                    items(state.newSongsToday.take(12), key = { "new_${it.id}" }) { track ->
                                                        ShelfSquareCard(
                                                            title = track.title,
                                                            infoLine = track.artistName,
                                                            artworkUrl = track.coverArtUrl,
                                                            badgeText = "NEW",
                                                            onClick = { viewModel.dispatch(HomeEvent.PlayTrack(track, state.newSongsToday)) },
                                                            onLongClick = { selectedTrackForOptions = track },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                        }
                                        "top_charts" -> {
                                if (state.trendingTracks.isNotEmpty()) {
                                    item(key = "sec_charts", contentType = "charts") {
                                        val chartTracks = state.trendingTracks.take(5)
                                        Column {
                                            FeedSectionHeader(
                                                title = "Trending Now",
                                                onShuffleClick = {
                                                    val shuffled = state.trendingTracks.shuffled()
                                                    shuffled.firstOrNull()?.let { viewModel.dispatch(HomeEvent.PlayTrack(it, shuffled)) }
                                                },
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            Column(
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                chartTracks.forEachIndexed { idx, track ->
                                                    val isCurrent = playbackState.currentTrack?.id == track.id
                                                    ExpressiveGroupTrackRow(
                                                        title = track.title,
                                                        subtitle = track.artistName,
                                                        position = groupPositionFor(idx, chartTracks.size),
                                                        isPlaying = isCurrent,
                                                        onClick = { viewModel.dispatch(HomeEvent.PlayTrack(track, state.trendingTracks)) },
                                                        onLongClick = { selectedTrackForOptions = track },
                                                        leading = {
                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                Text(
                                                                    text = String.format(Locale.US, "%02d", idx + 1),
                                                                    style = MaterialTheme.typography.labelLarge.tabularFigures(),
                                                                    fontWeight = FontWeight.ExtraBold,
                                                                    color = if (idx < 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                                    modifier = Modifier.width(26.dp),
                                                                )
                                                                Spacer(Modifier.width(6.dp))
                                                                EchoArtworkImage(
                                                                    imageUrl = track.coverArtUrl,
                                                                    contentDescription = track.title,
                                                                    modifier = Modifier.size(46.dp),
                                                                    cornerRadius = 8.dp,
                                                                )
                                                            }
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
                                        "favorite_artists" -> {
                                if (state.artists.isNotEmpty()) {
                                    item(key = "sec_artists", contentType = "artists") {
                                        Column {
                                            FeedSectionHeader(
                                                title = "Your Favorite Artists",
                                                actionLabel = "Discover",
                                                onActionClick = onOpenDiscover,
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 20.dp),
                                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                            ) {
                                                items(state.artists, key = { "artist_${it.id}" }) { artist ->
                                                    ArtistPortraitCard(
                                                        artist = artist,
                                                        onClick = { onArtistClick(artist.name) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                        }
                                    }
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
            onDismissRecommendation = { dismissed ->
                viewModel.dispatch(HomeEvent.DismissRecommendation(dismissed))
            },
        )
    }

    if (showAiDjSheet) {
        AiDjBottomSheet(
            state = state.aiDjState,
            onSelectPersona = { viewModel.dispatch(HomeEvent.SelectDjPersona(it)) },
            onToggleVoice = { viewModel.dispatch(HomeEvent.ToggleDjVoice) },
            onSubmitPrompt = { viewModel.dispatch(HomeEvent.PromptAiDj(it)) },
            onNextSegment = { viewModel.dispatch(HomeEvent.NextDjSegment) },
            onPlayCurrentSegment = { viewModel.dispatch(HomeEvent.PlayDjSegment) },
            onDismiss = { showAiDjSheet = false },
        )
    }
}

private fun timeGreeting(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Good night"
    }
}

@Composable
private fun PodcastResumeCard(
    showTitle: String,
    episodeTitle: String,
    coverUrl: String,
    remainingMins: Long,
    progress: Float,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(EchoRadius.lg),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.width(236.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = coverUrl,
                    contentDescription = showTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Podcasts,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = showTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "${remainingMins}m left",
                        style = MaterialTheme.typography.labelSmall.tabularFigures(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = episodeTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
            )
        }
    }
}

@Composable
private fun QuickPickBentoTile(
    playlist: Playlist,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isReducedMotion = LocalReducedMotion.current
    val corner by animateDpAsState(
        targetValue = if (isPlaying) EchoRadius.md else 10.dp,
        animationSpec = if (isReducedMotion) tween(100) else EchoMotion.spatialFast(),
        label = "quick_pick_corner",
    )
    val tileFill by animateColorAsState(
        targetValue = if (isPlaying) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = tween(EchoMotion.DurationMicro, easing = EchoMotion.EaseOutStrong),
        label = "quick_pick_fill",
    )
    val tileTextColor = if (isPlaying) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface

    Row(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(corner))
            .background(tileFill)
            .border(
                width = 0.6.dp,
                color = if (isPlaying) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f)
                },
                shape = RoundedCornerShape(corner),
            )
            .echoPressable(scaleOnPress = 0.96f, hapticOnClick = true, onClick = onClick)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EchoArtworkImage(
            imageUrl = playlist.coverArtUrl,
            contentDescription = playlist.name,
            seedKey = playlist.name,
            iconSize = 20.dp,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = playlist.name,
            color = tileTextColor,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 6.dp),
        )
        AnimatedVisibility(
            visible = isPlaying,
            enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.85f),
            exit = fadeOut(tween(110)) + scaleOut(targetScale = 0.85f),
        ) {
            LivingEqualizer(
                isPlaying = true,
                barCount = 3,
                barColor = MaterialTheme.colorScheme.onPrimaryContainer,
                barWidth = 2.dp,
                barSpacing = 1.5.dp,
                maxHeight = 12.dp,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
    }
}

@Composable
private fun ArtistPortraitCard(
    artist: Artist,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(92.dp)
            .echoPressable(scaleOnPress = 0.96f, hapticOnClick = true, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EchoArtistAvatar(
            name = artist.name,
            avatarUrl = artist.avatarUrl,
            size = 86.dp,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = artist.name,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
