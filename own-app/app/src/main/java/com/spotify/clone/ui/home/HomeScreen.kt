package com.spotify.clone.ui.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoAvatar
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoEmptyState
import com.spotify.clone.core.designsystem.EchoFeatureCard
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.social.jam.JamConnectionStatus
import com.spotify.clone.core.social.jam.JamRepository
import com.spotify.clone.core.designsystem.EchoShelfCard
import com.spotify.clone.core.designsystem.EchoShelfHeader
import com.spotify.clone.core.designsystem.EchoShelfShape
import com.spotify.clone.core.designsystem.EchoTrackRow
import com.spotify.clone.core.designsystem.LivingEqualizer
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.echoStaggeredEntrance
import com.spotify.clone.core.designsystem.emphasized
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.profile.PrismAvatarOption
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.feed.FeedBuilders
import com.spotify.clone.ui.common.adaptiveContentWidth
import com.spotify.clone.ui.common.rememberAmbientAnimationsAllowed
import com.spotify.clone.ui.common.safeHorizontalContentPadding
import com.spotify.clone.ui.components.AiDjBottomSheet
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.navigation.Screen
import com.spotify.clone.ui.podcast.EpisodeProgress
import com.spotify.clone.ui.podcast.PodcastCatalog
import com.spotify.clone.ui.podcast.PodcastEpisode
import com.spotify.clone.ui.podcast.PodcastShow
import com.spotify.clone.ui.podcast.PodcastProgressStore
import com.spotify.clone.ui.shell.FloatingNavDefaults
import com.spotify.clone.ui.splash.EchoAcousticLogoMark
import java.util.Calendar
import kotlin.math.PI
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private enum class HomeFilter(val label: String) {
    ALL("All"),
    MUSIC("Music"),
    PODCASTS("Podcasts"),
}

/** The made-for-you shelves, ordered by the shelf bandit (best arm of each block decides its place). */
private enum class MadeBlock { Playlists, Recommended, LikedInspired }

private val MaxContentWidth = 920.dp
private val ResumeProgressHeight = 3.dp
private const val ResumeCardWidthFraction = 0.7f
private const val QuickPickRows = 3

/**
 * Home: large greeting title with the profile avatar, then Jump back in, made-for-you shelves in bandit
 * order, AI DJ, recents, podcasts, new releases, trending and artists. Section order and visibility come
 * from [HomeSectionsManager]. Settings, Sound Capsule and the rest live behind the avatar (profile sheet).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("UNUSED_PARAMETER")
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

    val s = Echo.spacing
    val homeSections by HomeSectionsManager.sections.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val musicController = remember { MusicController.getInstance(context) }
    val state by viewModel.uiState.collectAsState()
    // Only the playing track id matters here; reading the whole playback state would recompose Home on every tick.
    val playingId by remember(musicController) {
        musicController.playbackState.map { if (it.isPlaying) it.currentTrack?.id else null }.distinctUntilChanged()
    }.collectAsState(initial = null)
    val podcastProgress by PodcastProgressStore.progressMap.collectAsState()
    val subscribedPodcastIds by PodcastProgressStore.subscribedShowIds.collectAsState()
    val userName by UserProfileManager.userName.collectAsState()
    val avatarId by UserProfileManager.avatarId.collectAsState()
    val activeAvatar = PrismAvatarOption.fromId(avatarId)
    val avatarInitial = remember(userName) { userName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "E" }
    val jamState by remember { JamRepository.getInstance(context) }.roomState.collectAsState()
    val jamActive = jamState.status == JamConnectionStatus.CONNECTED && jamState.roomCode.isNotBlank()

    var selectedTrackForOptions by remember { mutableStateOf<Track?>(null) }
    var showAiDjSheet by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf(HomeFilter.ALL) }
    var activeHomeArtistFilter by remember { mutableStateOf<String?>(null) }
    val followedArtists by UserProfileManager.favoriteArtists.collectAsState()
    val listState = rememberLazyListState()
    val isScrolled by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    val greeting = remember { timeGreeting() }

    val inProgressPodcasts = remember(podcastProgress) {
        PodcastCatalog.shows.flatMap { show ->
            show.episodes.mapNotNull { ep ->
                val prog = podcastProgress[ep.id]
                if (prog != null && prog.positionMs > 0L && !prog.isCompleted) Triple(show, ep, prog) else null
            }
        }.sortedByDescending { it.third.updatedAtMs }
    }

    val madeBlocks = remember(state.shelfOrder, state.madeForYouPlaylists, state.recommendedTracks, state.likedInspiredTracks) {
        val rank = state.shelfOrder.withIndex().associate { it.value to it.index }
        val none = Int.MAX_VALUE
        buildList {
            if (state.madeForYouPlaylists.isNotEmpty()) {
                add(MadeBlock.Playlists to state.madeForYouPlaylists.minOf { rank[homeShelfId(it)] ?: none })
            }
            if (state.recommendedTracks.isNotEmpty()) add(MadeBlock.Recommended to (rank[FeedBuilders.HOME] ?: none))
            if (state.likedInspiredTracks.isNotEmpty()) add(MadeBlock.LikedInspired to (rank[FeedBuilders.LIKED_INSPIRED] ?: none))
        }.sortedBy { it.second }.map { it.first }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.dispatch(HomeEvent.CheckDailyRollover)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0L) listState.animateScrollToItem(0)
    }

    val screenMode = when {
        state.isLoading -> 0
        state.errorMessage != null && state.featuredPlaylists.isEmpty() -> 1
        else -> 2
    }

    val c = Echo.colors
    val reducedMotion = LocalReducedMotion.current
    val allowAmbient = rememberAmbientAnimationsAllowed()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val headerScope = rememberCoroutineScope()

    val staticZero = remember { mutableFloatStateOf(0f) }
    val breathPhaseState: State<Float>?
    val shimmerShiftState: State<Float>?
    if (allowAmbient) {
        val logoTransition = rememberInfiniteTransition(label = "home_nav_logo")
        breathPhaseState = logoTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI * 8f).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "home_logo_breath",
        )
        shimmerShiftState = logoTransition.animateFloat(
            initialValue = -0.35f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3_600, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "home_logo_shimmer",
        )
    } else {
        breathPhaseState = null
        shimmerShiftState = staticZero
    }
    val playingWaveStrengthState = animateFloatAsState(
        targetValue = if (playingId != null && allowAmbient) 1f else 0f,
        animationSpec = EchoMotion.Smooth,
        label = "home_logo_wave_strength",
    )

    Box(
        modifier = modifier.fillMaxSize().background(c.bg),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(Modifier.fillMaxSize().adaptiveContentWidth(maxWidth = MaxContentWidth)) {
            Crossfade(
                targetState = screenMode,
                animationSpec = tween(EchoMotion.Crossfade),
                modifier = Modifier.fillMaxSize(),
                label = "home_state",
            ) { mode ->
                when (mode) {
                    0 -> HomeScreenSkeleton(
                        contentPadding = PaddingValues(
                            top = statusBarTop + s.s3,
                            bottom = FloatingNavDefaults.contentBottomPadding(),
                        ),
                    )
                    1 -> Box(Modifier.fillMaxSize().padding(top = statusBarTop), contentAlignment = Alignment.Center) {
                        EchoEmptyState(
                            icon = Icons.Rounded.CloudOff,
                            title = "Couldn't load your feed",
                            message = state.errorMessage ?: "Check your connection and try again.",
                            action = EchoAction("Try again", { viewModel.dispatch(HomeEvent.Refresh) }),
                        )
                    }
                    else -> PullToRefreshBox(
                        isRefreshing = state.isRefreshing,
                        onRefresh = { viewModel.dispatch(HomeEvent.Refresh) },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().safeHorizontalContentPadding(),
                            contentPadding = PaddingValues(
                                top = statusBarTop + s.s3,
                                bottom = FloatingNavDefaults.contentBottomPadding(),
                            ),
                            verticalArrangement = Arrangement.spacedBy(s.s6),
                        ) {
                            item(key = "home_header", contentType = "home_header") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer {
                                            if (!reducedMotion && listState.firstVisibleItemIndex == 0) {
                                                val offset = listState.firstVisibleItemScrollOffset.toFloat()
                                                alpha = (1f - offset / 380f).coerceIn(0.4f, 1f)
                                                translationY = offset * 0.12f
                                            }
                                        },
                                    verticalArrangement = Arrangement.spacedBy(s.s2),
                                ) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = s.screenMargin),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .echoPress(
                                                    pressedScale = 0.95f,
                                                    haptic = com.spotify.clone.core.designsystem.EchoHapticType.Selection,
                                                    onClickLabel = "Scroll to top",
                                                ) {
                                                    headerScope.launch { listState.animateScrollToItem(0) }
                                                }
                                                .padding(vertical = s.s1),
                                            horizontalArrangement = Arrangement.spacedBy(s.s2),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            EchoAcousticLogoMark(
                                                breathPhaseState = breathPhaseState,
                                                shimmerShiftState = shimmerShiftState,
                                                playingWaveStrengthState = playingWaveStrengthState,
                                                modifier = Modifier.size(s.iconTransportSecondary),
                                            )
                                            Text(
                                                text = "echo",
                                                style = Echo.type.title3.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    letterSpacing = (-0.4).sp,
                                                ),
                                                color = c.textPrimary,
                                                maxLines = 1,
                                            )
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(s.s1),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            EchoIconButton(
                                                icon = Icons.Rounded.Group,
                                                contentDescription = if (jamActive) "Live Jam" else "Listen Together (Jam)",
                                                onClick = { onNavigateToRoute(Screen.Jam.route) },
                                                style = EchoIconButtonStyle.Tinted,
                                                tint = if (jamActive) c.accent else c.textPrimary,
                                            )
                                            EchoIconButton(
                                                icon = Icons.Rounded.Explore,
                                                contentDescription = "Discover",
                                                onClick = onOpenDiscover,
                                                style = EchoIconButtonStyle.Tinted,
                                            )
                                            EchoIconButton(
                                                icon = Icons.Rounded.BarChart,
                                                contentDescription = "Sound Capsule",
                                                onClick = onOpenStats,
                                                style = EchoIconButtonStyle.Tinted,
                                            )
                                            EchoAvatar(
                                                initial = avatarInitial,
                                                gradient = listOf(activeAvatar.startColor, activeAvatar.endColor),
                                                onClick = onSettingsClick,
                                                contentDescription = "Profile and settings",
                                            )
                                        }
                                    }

                                    Text(
                                        text = greeting,
                                        style = Echo.type.largeTitle,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = s.screenMargin),
                                    )

                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = s.screenMargin)
                                            .padding(top = s.s1),
                                        horizontalArrangement = Arrangement.spacedBy(s.s2),
                                    ) {
                                        HomeFilter.entries.forEach { filter ->
                                            EchoChip(filter.label, selected = selectedFilter == filter, onClick = { selectedFilter = filter })
                                        }
                                    }

                                    if (jamActive) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = s.screenMargin)
                                                .padding(top = s.s1)
                                                .clip(Echo.shapes.card)
                                                .background(if (c.isDark) c.surface else c.surfaceContainer)
                                                .border(s.hairline, c.separator, Echo.shapes.card)
                                                .echoPress(onClick = { onNavigateToRoute(Screen.Jam.route) })
                                                .padding(horizontal = s.s3, vertical = s.s2),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(s.s2),
                                        ) {
                                            Icon(
                                                Icons.Rounded.Group,
                                                contentDescription = null,
                                                tint = c.accent,
                                                modifier = Modifier.size(s.iconDefault),
                                            )
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    "Live Jam · ${jamState.roomCode}",
                                                    style = Echo.type.subhead,
                                                    color = c.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    "${jamState.participants.size} listening · Tap to open",
                                                    style = Echo.type.caption1,
                                                    color = c.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Text("Open", style = Echo.type.subhead, color = c.accent)
                                        }
                                    }
                                }
                            }

                            if (selectedFilter == HomeFilter.PODCASTS) {
                                if (inProgressPodcasts.isNotEmpty()) {
                                    item(key = "pod_resume_only", contentType = "podcasts_resume") {
                                        Column(verticalArrangement = Arrangement.spacedBy(s.sectionHeaderGap)) {
                                            EchoShelfHeader(title = "Jump back in", onClick = onOpenPodcasts)
                                            ResumeRow(inProgressPodcasts, onOpenPodcastShow)
                                        }
                                    }
                                }
                                item(key = "pod_shows_only", contentType = "podcast_shows") {
                                    Column {
                                        EchoShelfHeader(title = "Podcasts for you", onClick = onOpenPodcasts)
                                        Spacer(Modifier.height(s.sectionHeaderGap))
                                        PodcastCatalog.shows.forEachIndexed { i, show ->
                                            EchoRow(
                                                leading = {
                                                    EchoArtworkImage(
                                                        imageUrl = show.coverUrl,
                                                        contentDescription = null,
                                                        seedKey = show.title,
                                                        modifier = Modifier.size(s.artRow).clip(Echo.shapes.thumb),
                                                    )
                                                },
                                                title = show.title,
                                                subtitle = buildString {
                                                    append(show.host).append(" · ").append(show.episodes.size).append(" episodes")
                                                    if (show.id in subscribedPodcastIds) append(" · Following")
                                                },
                                                onClick = { onOpenPodcastShow(show.id) },
                                                showSeparator = i < PodcastCatalog.shows.lastIndex,
                                            )
                                        }
                                    }
                                }
                            } else {
                                homeSections.filter { it.isEnabled }.forEach { sectionConfig ->
                                    when (sectionConfig.id) {
                                        "quick_picks" -> if (state.quickPicks.isNotEmpty()) {
                                            item(key = "sec_quick_picks", contentType = "quick_picks") {
                                                Column(
                                                    Modifier.animateItem().echoStaggeredEntrance(0),
                                                    verticalArrangement = Arrangement.spacedBy(s.sectionHeaderGap),
                                                ) {
                                                    EchoShelfHeader(title = "Jump back in")
                                                    Column(
                                                        Modifier.padding(horizontal = s.screenMargin),
                                                        verticalArrangement = Arrangement.spacedBy(s.s3),
                                                    ) {
                                                        state.quickPicks.take(QuickPickRows * 2).chunked(2).forEach { rowItems ->
                                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(s.s3)) {
                                                                rowItems.forEach { playlist ->
                                                                    QuickPickTile(
                                                                        playlist = playlist,
                                                                        isPlaying = playingId != null && playlist.tracks.any { it.id == playingId },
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

                                        "made_for_you" -> madeBlocks.forEachIndexed { index, block ->
                                            when (block) {
                                                MadeBlock.Playlists -> item(key = "sec_made_playlists", contentType = "made_playlists") {
                                                    LaunchedEffect(state.madeForYouPlaylists) { viewModel.onPlaylistsShown(state.madeForYouPlaylists) }
                                                    val playlists = state.madeForYouPlaylists
                                                    val featured = if (index == 0) playlists.first() else null
                                                    val rest = if (featured != null) playlists.drop(1) else playlists
                                                    fun open(p: Playlist) {
                                                        viewModel.onShelfOutcome(homeShelfId(p), p.tracks.firstOrNull())
                                                        onPlaylistClick(p.id)
                                                    }
                                                    Column(
                                                        Modifier.animateItem().echoStaggeredEntrance(index + 1),
                                                        verticalArrangement = Arrangement.spacedBy(s.sectionHeaderGap),
                                                    ) {
                                                        if (featured != null) {
                                                            EchoFeatureCard(
                                                                eyebrow = "Made for you",
                                                                title = featured.name,
                                                                subtitle = featured.description.ifBlank { null },
                                                                artworkUrl = featured.coverArtUrl,
                                                                onClick = { open(featured) },
                                                            )
                                                        }
                                                        if (rest.isNotEmpty()) {
                                                            if (featured == null) EchoShelfHeader(title = "Made for you")
                                                            ShelfRow {
                                                                items(rest, key = { "mfy_${it.id}" }) { playlist ->
                                                                    EchoShelfCard(
                                                                        title = playlist.name,
                                                                        subtitle = playlist.description.ifBlank { playlist.ownerName },
                                                                        artworkUrl = playlist.coverArtUrl,
                                                                        onClick = { open(playlist) },
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }

                                                MadeBlock.Recommended -> item(key = "sec_recommended", contentType = "recommended") {
                                                    LaunchedEffect(state.recommendedTracks) {
                                                        viewModel.onShelfShown(FeedBuilders.HOME, state.recommendedTracks)
                                                    }
                                                    TrackShelf(
                                                        title = "Recommended for you",
                                                        tracks = state.recommendedTracks,
                                                        keyPrefix = "rec",
                                                        onPlay = { track ->
                                                            viewModel.onShelfOutcome(FeedBuilders.HOME, track)
                                                            viewModel.dispatch(HomeEvent.PlayTrack(track, state.recommendedTracks))
                                                        },
                                                        onMore = { selectedTrackForOptions = it },
                                                    )
                                                }

                                                MadeBlock.LikedInspired -> item(key = "sec_liked_inspired", contentType = "liked_inspired") {
                                                    LaunchedEffect(state.likedInspiredTracks) {
                                                        viewModel.onShelfShown(FeedBuilders.LIKED_INSPIRED, state.likedInspiredTracks)
                                                    }
                                                    TrackShelf(
                                                        title = state.likedAnchorSubtitle.ifBlank { "Inspired by your likes" },
                                                        tracks = state.likedInspiredTracks,
                                                        keyPrefix = "liked",
                                                        onPlay = { track ->
                                                            viewModel.onShelfOutcome(FeedBuilders.LIKED_INSPIRED, track)
                                                            viewModel.dispatch(HomeEvent.PlayTrack(track, state.likedInspiredTracks))
                                                        },
                                                        onMore = { selectedTrackForOptions = it },
                                                    )
                                                }
                                            }
                                        }

                                        "ai_dj" -> item(key = "sec_ai_dj", contentType = "ai_dj") {
                                            Box(Modifier.animateItem().echoStaggeredEntrance(3)) {
                                                AiDjCard(
                                                    personaName = state.aiDjState.selectedPersona.displayName,
                                                    onClick = {
                                                        viewModel.dispatch(HomeEvent.LaunchAiDj)
                                                        showAiDjSheet = true
                                                    },
                                                )
                                            }
                                        }

                                        "recents" -> if (state.recentlyPlayed.isNotEmpty()) {
                                            item(key = "sec_recent", contentType = "recent") {
                                                TrackShelf(
                                                    title = "Recently played",
                                                    tracks = state.recentlyPlayed.take(14),
                                                    keyPrefix = "recent",
                                                    onPlay = { viewModel.dispatch(HomeEvent.PlayTrack(it, state.recentlyPlayed)) },
                                                    onMore = { selectedTrackForOptions = it },
                                                    modifier = Modifier.animateItem().echoStaggeredEntrance(4),
                                                )
                                            }
                                        }

                                        "podcasts" -> if (selectedFilter == HomeFilter.ALL) {
                                            item(key = "sec_podcasts", contentType = "podcasts") {
                                                Column(
                                                    Modifier.animateItem().echoStaggeredEntrance(4),
                                                    verticalArrangement = Arrangement.spacedBy(s.sectionHeaderGap),
                                                ) {
                                                    EchoShelfHeader(
                                                        title = if (inProgressPodcasts.isNotEmpty()) "Jump back into podcasts" else "Podcasts to explore",
                                                        onClick = onOpenPodcasts,
                                                    )
                                                    ShelfRow {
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
                                                        items(PodcastCatalog.shows, key = { "hshow_${it.id}" }) { show ->
                                                            EchoShelfCard(
                                                                title = show.title,
                                                                subtitle = "${show.host} · ${show.category}",
                                                                artworkUrl = show.coverUrl,
                                                                onClick = { onOpenPodcastShow(show.id) },
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        "new_releases" -> {
                                            if (state.newAlbums.isNotEmpty()) {
                                                item(key = "sec_new_albums", contentType = "new_albums") {
                                                    Column(
                                                        Modifier.animateItem().echoStaggeredEntrance(5),
                                                        verticalArrangement = Arrangement.spacedBy(s.sectionHeaderGap),
                                                    ) {
                                                        EchoShelfHeader(title = "New releases")
                                                        ShelfRow {
                                                            items(state.newAlbums.take(12), key = { "album_${it.id}" }) { album ->
                                                                EchoShelfCard(
                                                                    title = album.name,
                                                                    subtitle = album.ownerName.ifBlank { "Album" },
                                                                    artworkUrl = album.coverArtUrl,
                                                                    onClick = { onPlaylistClick(album.id) },
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            if (state.newSongsToday.isNotEmpty()) {
                                                item(key = "sec_new_songs", contentType = "new_songs") {
                                                    TrackShelf(
                                                        title = if (state.newAlbums.isNotEmpty()) "New release songs" else "New releases",
                                                        tracks = state.newSongsToday.take(12),
                                                        keyPrefix = "new",
                                                        onPlay = { viewModel.dispatch(HomeEvent.PlayTrack(it, state.newSongsToday)) },
                                                        onMore = { selectedTrackForOptions = it },
                                                        modifier = Modifier.animateItem().echoStaggeredEntrance(5),
                                                    )
                                                }
                                            }
                                        }

                                        "top_charts" -> if (state.trendingTracks.isNotEmpty()) {
                                            item(key = "sec_charts", contentType = "charts") {
                                                val chart = state.trendingTracks.take(5)
                                                Column(Modifier.animateItem().echoStaggeredEntrance(5)) {
                                                    EchoShelfHeader(title = "Trending now")
                                                    Spacer(Modifier.height(s.sectionHeaderGap))
                                                    chart.forEachIndexed { idx, track ->
                                                        EchoTrackRow(
                                                            track = track,
                                                            isPlaying = playingId == track.id,
                                                            onClick = { viewModel.dispatch(HomeEvent.PlayTrack(track, state.trendingTracks)) },
                                                            onMore = { selectedTrackForOptions = track },
                                                            showSeparator = idx < chart.lastIndex,
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        "favorite_artists" -> {
                                            if (state.artists.isNotEmpty()) {
                                                item(key = "sec_artists", contentType = "artists") {
                                                    Column(
                                                        Modifier.animateItem().echoStaggeredEntrance(5),
                                                        verticalArrangement = Arrangement.spacedBy(s.sectionHeaderGap),
                                                    ) {
                                                        EchoShelfHeader(title = "Your artists", onClick = onOpenDiscover)
                                                        ShelfRow {
                                                            items(state.artists, key = { "artist_${it.id}" }) { artist ->
                                                                EchoShelfCard(
                                                                    title = artist.name,
                                                                    subtitle = null,
                                                                    artworkUrl = artist.avatarUrl,
                                                                    shape = EchoShelfShape.Circle,
                                                                    onClick = { onArtistClick(artist.name) },
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            if (state.selectedArtistTracks.isNotEmpty()) {
                                                item(key = "sec_selected_artist_songs", contentType = "selected_artist_songs") {
                                                    val artistChips = remember(followedArtists, state.selectedArtistTracks) {
                                                        val fromTracks = state.selectedArtistTracks
                                                            .map { EchoRecommendationEngine.primaryArtistOf(it.artistName) }
                                                            .filter { it.isNotBlank() }
                                                        (followedArtists.toList() + fromTracks)
                                                            .distinctBy { it.lowercase() }
                                                            .filter { chipName ->
                                                                state.selectedArtistTracks.any { tr ->
                                                                    EchoRecommendationEngine.matchesSelectedArtist(tr, setOf(chipName))
                                                                }
                                                            }
                                                            .take(8)
                                                    }
                                                    val validFilter = activeHomeArtistFilter?.takeIf { filter ->
                                                        artistChips.any { it.equals(filter, ignoreCase = true) }
                                                    }
                                                    val visibleTracks = remember(state.selectedArtistTracks, validFilter) {
                                                        if (validFilter == null) state.selectedArtistTracks
                                                        else state.selectedArtistTracks.filter {
                                                            EchoRecommendationEngine.matchesSelectedArtist(it, setOf(validFilter))
                                                        }
                                                    }
                                                    Column(
                                                        Modifier.animateItem().echoStaggeredEntrance(5),
                                                        verticalArrangement = Arrangement.spacedBy(s.sectionHeaderGap),
                                                    ) {
                                                        EchoShelfHeader(title = "From your artists")
                                                        if (artistChips.size > 1) {
                                                            Row(
                                                                Modifier
                                                                    .fillMaxWidth()
                                                                    .horizontalScroll(rememberScrollState())
                                                                    .padding(horizontal = s.screenMargin),
                                                                horizontalArrangement = Arrangement.spacedBy(s.s2),
                                                            ) {
                                                                EchoChip(
                                                                    text = "All",
                                                                    selected = validFilter == null,
                                                                    onClick = { activeHomeArtistFilter = null },
                                                                )
                                                                artistChips.forEach { chipArtist ->
                                                                    EchoChip(
                                                                        text = chipArtist,
                                                                        selected = validFilter.equals(chipArtist, ignoreCase = true),
                                                                        onClick = {
                                                                            activeHomeArtistFilter = if (validFilter.equals(chipArtist, ignoreCase = true)) null else chipArtist
                                                                        },
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        ShelfRow {
                                                            items(visibleTracks, key = { "art_song_${it.id}" }) { track ->
                                                                EchoShelfCard(
                                                                    title = track.title,
                                                                    subtitle = track.artistName,
                                                                    artworkUrl = track.coverArtUrl,
                                                                    onClick = { viewModel.dispatch(HomeEvent.PlayTrack(track, visibleTracks)) },
                                                                    onLongClick = { selectedTrackForOptions = track },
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

            // Solid frosted status-bar backing when scrolled (no gradient)
            if (statusBarTop > 0.dp && isScrolled) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(statusBarTop)
                        .background(c.bg.copy(alpha = 0.88f))
                )
            }
        }
    }

    selectedTrackForOptions?.let { track ->
        TrackOptionsBottomSheet(
            track = track,
            musicController = musicController,
            onDismiss = { selectedTrackForOptions = null },
            onViewArtist = onArtistClick,
            onDismissRecommendation = { dismissed -> viewModel.dispatch(HomeEvent.DismissRecommendation(dismissed)) },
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
private fun ShelfRow(content: LazyListScope.() -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Echo.spacing.screenMargin),
        horizontalArrangement = Arrangement.spacedBy(Echo.spacing.shelfCardGap),
        content = content,
    )
}

/** Header plus a row of track cards; a card tap plays, a long press opens the options sheet. */
@Composable
private fun TrackShelf(
    title: String,
    tracks: List<Track>,
    keyPrefix: String,
    onPlay: (Track) -> Unit,
    onMore: (Track) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Echo.spacing.sectionHeaderGap)) {
        EchoShelfHeader(title = title)
        ShelfRow {
            items(tracks, key = { "${keyPrefix}_${it.id}" }) { track ->
                EchoShelfCard(
                    title = track.title,
                    subtitle = track.artistName,
                    artworkUrl = track.coverArtUrl,
                    onClick = { onPlay(track) },
                    onLongClick = { onMore(track) },
                )
            }
        }
    }
}

@Composable
private fun ResumeRow(
    episodes: List<Triple<PodcastShow, PodcastEpisode, EpisodeProgress>>,
    onOpenShow: (String) -> Unit,
) {
    ShelfRow {
        items(episodes, key = { "pod_prog_${it.second.id}" }) { (show, ep, prog) ->
            PodcastResumeCard(
                showTitle = show.title,
                episodeTitle = ep.title,
                coverUrl = show.coverUrl,
                remainingMins = (((ep.durationMs - prog.positionMs).coerceAtLeast(0L)) / 60_000L).coerceAtLeast(1L),
                progress = prog.fraction,
                onClick = { onOpenShow(show.id) },
            )
        }
    }
}

/** Rich info card (spec 4.3): clean Apple monochrome surface with hairline border, honest one-line subtitle. */
@Composable
private fun AiDjCard(personaName: String, onClick: () -> Unit) {
    val c = Echo.colors
    val s = Echo.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = s.screenMargin)
            .clip(Echo.shapes.card)
            .background(if (c.isDark) c.surface else c.surfaceContainer)
            .border(s.hairline, c.separator, Echo.shapes.card)
            .echoPress(haptic = com.spotify.clone.core.designsystem.EchoHapticType.Selection, onClickLabel = "Start AI DJ", onClick = onClick)
            .padding(s.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(s.artMini)
                .clip(CircleShape)
                .background(c.accent)
                .border(1.5.dp, c.onAccent.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(s.iconDefault))
        }
        Spacer(Modifier.width(s.s3))
        Column(Modifier.weight(1f)) {
            Text("AI DJ", style = Echo.type.headline, color = c.textPrimary)
            Text("$personaName · Voice-hosted mix", style = Echo.type.footnote, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = c.accent, modifier = Modifier.size(s.iconPlayPause))
    }
}

/** Podcast resume card (spec 4.3): surface r16, 3 dp accent progress on `fill`. */
@Composable
private fun PodcastResumeCard(
    showTitle: String,
    episodeTitle: String,
    coverUrl: String,
    remainingMins: Long,
    progress: Float,
    onClick: () -> Unit,
) {
    val c = Echo.colors
    val s = Echo.spacing
    Column(
        modifier = Modifier
            .width(LocalConfiguration.current.screenWidthDp.dp * ResumeCardWidthFraction)
            .clip(Echo.shapes.card)
            .background(if (c.isDark) c.surface else c.surfaceContainer)
            .border(s.hairline, c.separator, Echo.shapes.card)
            .echoPress(onClick = onClick)
            .padding(s.s4),
        verticalArrangement = Arrangement.spacedBy(s.s2),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EchoArtworkImage(
                imageUrl = coverUrl,
                contentDescription = null,
                seedKey = showTitle,
                modifier = Modifier.size(s.artMini).clip(Echo.shapes.thumb),
            )
            Spacer(Modifier.width(s.s3))
            Column(Modifier.weight(1f)) {
                Text(showTitle, style = Echo.type.headline, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${remainingMins} min left", style = Echo.type.footnote, color = c.textSecondary)
            }
        }
        Text(episodeTitle, style = Echo.type.subhead, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(ResumeProgressHeight)
                .clip(RoundedCornerShape(Echo.radius.r4))
                .semantics { contentDescription = "${(progress * 100).toInt()} percent played" },
            color = c.accent,
            trackColor = c.fill,
        )
    }
}

/** Jump back in tile (spec 4.3): `surfaceContainer` r12, 56 dp art flush left, two-line title, accent tint + equalizer when playing. */
@Composable
private fun QuickPickTile(
    playlist: Playlist,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    val baseBg = if (c.isDark) c.surfaceContainer else c.fill
    val tileBg by animateColorAsState(
        targetValue = if (isPlaying) c.accentFill else baseBg,
        animationSpec = EchoMotion.effectsFast(),
        label = "quick_pick_bg",
    )
    val tileBorder by animateColorAsState(
        targetValue = if (isPlaying) c.accent.copy(alpha = 0.45f) else c.separator.copy(alpha = 0.45f),
        animationSpec = EchoMotion.effectsFast(),
        label = "quick_pick_border",
    )
    Row(
        modifier = modifier
            .height(Echo.spacing.artRowLarge)
            .clip(Echo.shapes.shelfArt)
            .background(tileBg)
            .border(Echo.spacing.hairline, tileBorder, Echo.shapes.shelfArt)
            .echoPress(pressedScale = 0.96f, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(Echo.spacing.artRowLarge)) {
            if (playlist.id == "pl_liked_songs") {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(c.accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Favorite,
                        contentDescription = null,
                        tint = c.onAccent,
                        modifier = Modifier.size(Echo.spacing.iconDefault),
                    )
                }
            } else {
                EchoArtworkImage(
                    imageUrl = playlist.coverArtUrl,
                    contentDescription = null,
                    seedKey = playlist.name,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (isPlaying) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.42f)),
                    contentAlignment = Alignment.Center,
                ) {
                    LivingEqualizer(isPlaying = true, barColor = c.onArt, maxHeight = Echo.spacing.s4)
                }
            }
        }
        Text(
            text = playlist.name,
            style = Echo.type.subhead.emphasized(),
            color = if (isPlaying) c.accent else c.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = Echo.spacing.s3),
        )
    }
}
