package com.spotify.clone.ui.artist

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.PinnedLibraryStore
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.designsystem.AppleSectionHeader
import com.spotify.clone.core.designsystem.EchoArtistAvatar
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoConnectedButtonGroup
import com.spotify.clone.core.designsystem.EchoIconCircleButton
import com.spotify.clone.core.designsystem.EchoInsetCard
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoSectionHeader
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.ExpressiveLoadingIndicator
import com.spotify.clone.core.designsystem.LivingEqualizer
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.SwipeableTrackRow
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.echoPressable
import com.spotify.clone.core.designsystem.rememberAnimatedArtworkColors
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.Artist
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import kotlinx.coroutines.launch
import java.util.Locale

private fun formatMonthlyListeners(count: Long): String {
    return when {
        count >= 1_000_000L -> String.format(Locale.US, "%.1fM monthly listeners", count / 1_000_000.0)
        count >= 1_000L -> String.format(Locale.US, "%,dK monthly listeners", count / 1_000L)
        count > 0L -> "$count monthly listeners"
        else -> "Verified Artist"
    }
}

/**
 * Apple Music + Spotify Artist Detail Screen:
 * Verified Artist badge, formatted monthly listeners, Follow/Following toggle, Play/Shuffle + Artist Radio,
 * Popular Top 5 (expandable), Discography (Albums & Singles), and Fans Also Like.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistDetailScreen(
    artistName: String,
    onBack: () -> Unit,
    repository: AudioRepository,
    musicController: MusicController,
    onArtistClick: ((String) -> Unit)? = null,
    onPlaylistClick: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val isReducedMotion = LocalReducedMotion.current
    val playbackState by musicController.playbackState.collectAsState()
    val scope = rememberCoroutineScope()

    val screenBg = MaterialTheme.colorScheme.background
    val borderColor = MaterialTheme.colorScheme.outlineVariant
    val primaryColor = MaterialTheme.colorScheme.primary
    val textPrimary = MaterialTheme.colorScheme.onBackground
    val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant

    var activeArtistName by remember(artistName) { mutableStateOf(artistName) }
    var isLoading by remember { mutableStateOf(true) }
    var artist by remember { mutableStateOf<Artist?>(null) }
    var rawTopTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var discography by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var showAllTopSongs by remember { mutableStateOf(false) }
    var selectedTrackForOptions by remember { mutableStateOf<Track?>(null) }
    var selectedReleaseSheet by remember { mutableStateOf<Playlist?>(null) }

    val favoriteTracks by repository.getFavoriteTracks().collectAsState(initial = emptyList())
    val favIds = remember(favoriteTracks) { favoriteTracks.mapTo(HashSet()) { it.id } }
    val topTracks = remember(rawTopTracks, favIds) {
        rawTopTracks.map { t ->
            val fav = t.id in favIds
            if (t.isFavorite == fav) t else t.copy(isFavorite = fav)
        }
    }

    val pinnedIds by PinnedLibraryStore.pinnedIds.collectAsState()

    LaunchedEffect(activeArtistName) {
        PinnedLibraryStore.init(context)
        isLoading = true
        showAllTopSongs = false
        val primaryName = activeArtistName.split(",", "&", "•", "/").firstOrNull()?.trim()
            .orEmpty().ifBlank { activeArtistName }
        val homeArtists = runCatching { repository.getHomeArtists() }.getOrDefault(emptyList())
        val initialTracks = runCatching { repository.search(activeArtistName).take(15) }.getOrDefault(emptyList())
        val tracks = if (initialTracks.isNotEmpty() || primaryName.equals(activeArtistName, ignoreCase = true)) {
            initialTracks
        } else {
            runCatching { repository.search(primaryName).take(15) }.getOrDefault(emptyList())
        }
        val matched = homeArtists.find {
            it.name.equals(activeArtistName, ignoreCase = true) ||
                it.name.equals(primaryName, ignoreCase = true) ||
                it.name.contains(primaryName, ignoreCase = true)
        } ?: SampleCatalog.sampleArtists.find {
            it.name.contains(primaryName, ignoreCase = true)
        } ?: WorldOnboardingCatalog.findOnboardingArtist(primaryName)?.toArtist()?.let { onb ->
            if (onb.avatarUrl.isBlank() && tracks.isNotEmpty()) {
                onb.copy(avatarUrl = tracks.first().coverArtUrl)
            } else {
                onb
            }
        } ?: Artist(
            id = "art_${primaryName.lowercase().replace(" ", "_")}",
            name = activeArtistName,
            avatarUrl = tracks.firstOrNull()?.coverArtUrl.orEmpty(),
            monthlyListeners = 12_400_000L
        )
        artist = matched
        rawTopTracks = tracks
        discography = runCatching { repository.getArtistDiscography(matched.name) }.getOrDefault(emptyList())
        isLoading = false
    }

    if (isLoading || artist == null) {
        Box(
            modifier = modifier.fillMaxSize().background(screenBg),
            contentAlignment = Alignment.Center
        ) {
            ExpressiveLoadingIndicator(size = 52.dp)
        }
        return
    }

    val currentArtist = artist!!
    val artistPinKey = PinnedLibraryStore.artistPinKey(currentArtist.name)
    val isPinned = artistPinKey in pinnedIds

    val artistSeed = remember(currentArtist.id, currentArtist.avatarUrl) {
        Track(
            id = currentArtist.id,
            title = currentArtist.name,
            artistName = currentArtist.name,
            albumName = currentArtist.name,
            coverArtUrl = currentArtist.avatarUrl,
            durationMs = 0L,
            mediaUri = ""
        )
    }
    val artworkPalette = rememberAnimatedArtworkColors(artistSeed)

    val listState = rememberLazyListState()
    val showStickyTitle by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 360 }
    }
    val heroScrollProgress by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / 500f).coerceIn(0f, 1f)
        }
    }
    val topBarBg by animateColorAsState(
        targetValue = if (showStickyTitle) screenBg.copy(alpha = 0.94f) else Color.Transparent,
        animationSpec = tween(EchoMotion.DurationMicro, easing = EchoMotion.EncoreButtonEase),
        label = "art_topbar_bg"
    )
    val backdropGradient = remember(artworkPalette.vibrantAccent, isDarkMode) {
        Brush.verticalGradient(
            colors = listOf(
                artworkPalette.vibrantAccent.copy(alpha = if (isDarkMode) 0.24f else 0.12f),
                Color.Transparent
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(screenBg)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(360.dp)
                .background(backdropGradient)
        )

        val navBottomPadding = safeDrawingBottomPadding()
        val miniPlayerClearance = LocalMiniPlayerScrollClearance.current
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = miniPlayerClearance + navBottomPadding + 24.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // 1. Parallax Artist Hero Header with Verified Badge & Monthly Listeners
            item(key = "artist_hero", contentType = "artist_hero") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                ) {
                    EchoArtworkImage(
                        imageUrl = currentArtist.avatarUrl,
                        contentDescription = currentArtist.name,
                        seedKey = currentArtist.name,
                        iconSize = 72.dp,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                if (!isReducedMotion) {
                                    val s = 1f + heroScrollProgress * 0.08f
                                    scaleX = s
                                    scaleY = s
                                    translationY = heroScrollProgress * 60f
                                    alpha = 1f - heroScrollProgress * 0.65f
                                }
                            }
                    )
                    val heroScrim = remember(screenBg) {
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                screenBg.copy(alpha = 0.65f),
                                screenBg
                            )
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(heroScrim)
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                    ) {
                        if (currentArtist.isVerified) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Verified,
                                    contentDescription = "Verified Artist",
                                    tint = primaryColor,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Verified Artist",
                                    color = primaryColor,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                        Text(
                            text = currentArtist.name,
                            color = textPrimary,
                            style = MaterialTheme.typography.displayLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = formatMonthlyListeners(currentArtist.monthlyListeners),
                            color = textSecondary,
                            style = MaterialTheme.typography.bodyMedium.tabularFigures().copy(fontSize = 13.5.sp)
                        )
                    }
                }
            }

            // 2. Play, Shuffle, Follow/Following & Artist Radio Controls
            item(key = "artist_actions", contentType = "artist_actions") {
                val hasTracks = topTracks.isNotEmpty()
                val favoriteArtists by UserProfileManager.favoriteArtists.collectAsState()
                val isFollowed = remember(favoriteArtists, currentArtist.name) {
                    favoriteArtists.any { it.equals(currentArtist.name, ignoreCase = true) }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    EchoConnectedButtonGroup(
                        primaryLabel = "Play",
                        primaryIcon = Icons.Filled.PlayArrow,
                        onPrimaryClick = {
                            if (topTracks.isNotEmpty()) {
                                musicController.playTrack(topTracks.first(), topTracks)
                            } else {
                                Toast.makeText(context, "No tracks available", Toast.LENGTH_SHORT).show()
                            }
                        },
                        secondaryLabel = "Shuffle",
                        secondaryIcon = Icons.Filled.Shuffle,
                        onSecondaryClick = {
                            if (topTracks.isNotEmpty()) {
                                val shuffled = topTracks.shuffled()
                                musicController.playTrack(shuffled.first(), shuffled)
                            }
                        },
                        primaryContainer = if (hasTracks) primaryColor else primaryColor.copy(alpha = 0.4f),
                        onPrimaryContainer = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                val nowFollowed = UserProfileManager.toggleFavoriteArtist(currentArtist.name)
                                EchoRecommendationEngine.toggleFollowedArtist(currentArtist.name, nowFollowed)
                                Toast.makeText(
                                    context,
                                    if (nowFollowed) "Following ${currentArtist.name}" else "Unfollowed ${currentArtist.name}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            shape = RoundedCornerShape(EchoRadius.pill),
                            color = if (isFollowed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isFollowed) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Text(
                                    text = if (isFollowed) "Following" else "Follow",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isFollowed) MaterialTheme.colorScheme.onPrimaryContainer else textPrimary
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                val seed = topTracks.firstOrNull()
                                if (seed != null) {
                                    musicController.playSameGenreRadio(seed)
                                    Toast.makeText(context, "${currentArtist.name} Radio", Toast.LENGTH_SHORT).show()
                                }
                            },
                            enabled = hasTracks,
                            shape = RoundedCornerShape(EchoRadius.pill),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Radio,
                                    contentDescription = null,
                                    tint = primaryColor,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Artist Radio",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = textPrimary
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }

            // 3. Popular Top 5 (with "See more" toggle)
            if (topTracks.isNotEmpty()) {
                val visibleTracks = if (showAllTopSongs) topTracks else topTracks.take(5)
                item(key = "artist_popular_header", contentType = "section_header") {
                    AppleSectionHeader(
                        title = "Popular",
                        actionLabel = if (topTracks.size > 5) {
                            if (showAllTopSongs) "Show less" else "See all (${topTracks.size})"
                        } else null,
                        onActionClick = if (topTracks.size > 5) {
                            { showAllTopSongs = !showAllTopSongs }
                        } else null
                    )
                }
                item(key = "artist_top_songs_card", contentType = "track_card_list") {
                    EchoInsetCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        visibleTracks.forEachIndexed { index, track ->
                            val isPlaying = playbackState.currentTrack?.id == track.id && playbackState.isPlaying
                            SwipeableTrackRow(
                                isFavorite = track.isFavorite,
                                onSwipeQueue = {
                                    musicController.playNext(track)
                                    Toast.makeText(context, "Playing next: ${track.title}", Toast.LENGTH_SHORT).show()
                                },
                                onSwipeFavorite = {
                                    musicController.toggleFavorite(track)
                                    Toast.makeText(
                                        context,
                                        if (track.isFavorite) "Removed from Liked Songs" else "Added to Liked Songs",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (isPlaying) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent)
                                        .echoPressable(scaleOnPress = 1.0f) {
                                            musicController.playTrack(track, topTracks)
                                        }
                                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier.width(26.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AnimatedContent(
                                            targetState = isPlaying,
                                            transitionSpec = {
                                                (fadeIn(tween(150)) + scaleIn(initialScale = 0.85f, animationSpec = tween(150))) togetherWith
                                                    (fadeOut(tween(110)) + scaleOut(targetScale = 0.85f, animationSpec = tween(110)))
                                            },
                                            label = "artist_track_idx_$index"
                                        ) { playing ->
                                            if (playing) {
                                                LivingEqualizer(
                                                    isPlaying = true,
                                                    barCount = 3,
                                                    barColor = primaryColor,
                                                    maxHeight = 14.dp
                                                )
                                            } else {
                                                Text(
                                                    text = "${index + 1}",
                                                    color = textSecondary,
                                                    style = MaterialTheme.typography.bodyMedium.tabularFigures().copy(
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    EchoArtworkImage(
                                        imageUrl = track.coverArtUrl,
                                        contentDescription = track.title,
                                        seedKey = "${track.title}_${track.artistName}",
                                        iconSize = 18.dp,
                                        modifier = Modifier
                                            .size(50.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            color = if (isPlaying) primaryColor else textPrimary,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.SemiBold
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = track.albumName,
                                            color = textSecondary,
                                            fontSize = 12.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(EchoSpacing.minTouchTarget)
                                            .clip(CircleShape)
                                            .echoPressable(scaleOnPress = 0.88f) { selectedTrackForOptions = track },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.MoreHoriz,
                                            contentDescription = "More",
                                            tint = textSecondary
                                        )
                                    }
                                }
                            }
                            if (index < visibleTracks.lastIndex) {
                                HorizontalDivider(
                                    color = borderColor,
                                    thickness = 0.5.dp,
                                    modifier = Modifier.padding(start = 94.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                item(key = "artist_no_tracks", contentType = "empty_state") {
                    Text(
                        text = "No songs found for ${currentArtist.name} right now.",
                        color = textSecondary,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp)
                    )
                }
            }

            // 4. Discography (Albums & Singles)
            if (discography.isNotEmpty()) {
                item(key = "artist_discography", contentType = "discography_carousel") {
                    Spacer(modifier = Modifier.height(16.dp))
                    AppleSectionHeader(title = "Discography")
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(
                            items = discography,
                            key = { "disc_${it.id}" },
                            contentType = { "album_card" }
                        ) { release ->
                            Column(
                                modifier = Modifier
                                    .width(136.dp)
                                    .echoPressable(scaleOnPress = 0.96f) {
                                        if (onPlaylistClick != null) {
                                            onPlaylistClick(release.id)
                                        } else {
                                            scope.launch {
                                                val hydrated = runCatching { repository.getPlaylistById(release.id) }.getOrNull() ?: release
                                                selectedReleaseSheet = hydrated
                                            }
                                        }
                                    }
                            ) {
                                EchoArtworkImage(
                                    imageUrl = release.coverArtUrl,
                                    contentDescription = release.name,
                                    seedKey = release.name,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f),
                                    cornerRadius = 14.dp
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = release.name,
                                    color = textPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = release.description.ifBlank { "Release" },
                                    color = textSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // 5. Fans Also Like
            item(key = "fans_also_like", contentType = "artist_carousel") {
                Spacer(modifier = Modifier.height(16.dp))
                AppleSectionHeader(title = "Fans Also Like")
                val related = remember(currentArtist.name) {
                    val onbMatch = WorldOnboardingCatalog.findOnboardingArtist(currentArtist.name)
                    val relatedFromGraph = if (onbMatch != null) {
                        WorldOnboardingCatalog.getSimilarArtistsStrip(
                            selectedLanguages = onbMatch.languages,
                            selectedGenreIds = onbMatch.genreIds,
                            selectedSongTracks = emptyList(),
                            selectedArtists = setOf(onbMatch.name),
                            limit = 8
                        ).map { it.artist.toArtist() }
                    } else {
                        emptyList()
                    }
                    (relatedFromGraph + SampleCatalog.sampleArtists)
                        .filter { !it.name.equals(currentArtist.name, ignoreCase = true) }
                        .distinctBy { it.name.lowercase() }
                        .take(8)
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(
                        items = related,
                        key = { "rel_${it.id}" },
                        contentType = { "artist_card" }
                    ) { rel ->
                        Column(
                            modifier = Modifier
                                .width(92.dp)
                                .echoPressable(scaleOnPress = 0.95f) {
                                    if (onArtistClick != null) {
                                        onArtistClick(rel.name)
                                    } else {
                                        activeArtistName = rel.name
                                    }
                                },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            EchoArtistAvatar(
                                name = rel.name,
                                avatarUrl = rel.avatarUrl,
                                size = 84.dp,
                                borderColor = borderColor,
                                borderWidth = 0.6.dp
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = rel.name,
                                color = textPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        // Frosted Sticky Top Bar with floating Liquid Glass back & pin buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(topBarBg)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EchoIconCircleButton(
                onClick = onBack,
                floatingGlass = true
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            AnimatedVisibility(
                visible = showStickyTitle,
                enter = fadeIn(tween(180, easing = EchoMotion.EaseOutStrong)) +
                    slideInVertically(tween(180, easing = EchoMotion.EaseOutStrong)) { 8 },
                exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { 8 },
                modifier = Modifier.weight(1f)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = currentArtist.name,
                        color = textPrimary,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!showStickyTitle) {
                Spacer(modifier = Modifier.weight(1f))
            }
            EchoIconCircleButton(
                onClick = {
                    val nowPinned = PinnedLibraryStore.togglePin(artistPinKey)
                    Toast.makeText(
                        context,
                        if (nowPinned) "Pinned ${currentArtist.name} to Library" else "Unpinned ${currentArtist.name}",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                floatingGlass = true
            ) {
                Icon(
                    imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = if (isPinned) "Unpin Artist" else "Pin Artist",
                    tint = if (isPinned) primaryColor else textPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    selectedTrackForOptions?.let { track ->
        TrackOptionsBottomSheet(
            track = track,
            musicController = musicController,
            onDismiss = { selectedTrackForOptions = null },
            onViewArtist = onArtistClick
        )
    }

    selectedReleaseSheet?.let { release ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { selectedReleaseSheet = null },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = EchoRadius.xl, topEnd = EchoRadius.xl),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EchoArtworkImage(
                        imageUrl = release.coverArtUrl,
                        contentDescription = release.name,
                        seedKey = release.name,
                        modifier = Modifier.size(64.dp),
                        cornerRadius = 12.dp
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = release.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${release.ownerName} • ${release.tracks.size} songs",
                            style = MaterialTheme.typography.bodySmall.tabularFigures(),
                            color = textSecondary
                        )
                    }
                }
                if (release.tracks.isNotEmpty()) {
                    EchoConnectedButtonGroup(
                        primaryLabel = "Play",
                        primaryIcon = Icons.Filled.PlayArrow,
                        onPrimaryClick = {
                            musicController.playTrack(release.tracks.first(), release.tracks)
                            selectedReleaseSheet = null
                        },
                        secondaryLabel = "Shuffle",
                        secondaryIcon = Icons.Filled.Shuffle,
                        onSecondaryClick = {
                            val shuffled = release.tracks.shuffled()
                            musicController.playTrack(shuffled.first(), shuffled)
                            selectedReleaseSheet = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(modifier = Modifier.height(260.dp)) {
                        items(release.tracks, key = { "rel_tr_${it.id}" }) { tr ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .echoPressable(scaleOnPress = 0.99f) {
                                        musicController.playTrack(tr, release.tracks)
                                        selectedReleaseSheet = null
                                    }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(tr.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(tr.artistName, style = MaterialTheme.typography.bodySmall, color = textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = "No tracks available for this release yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = textSecondary
                    )
                }
            }
        }
    }
}
