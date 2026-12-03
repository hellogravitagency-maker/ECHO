package com.spotify.clone.ui.artist

import com.spotify.clone.core.model.songCount
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.spotify.clone.core.data.ArtistImageResolver
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.PinnedLibraryStore
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoActionPair
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoEmptyState
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoShelfCard
import com.spotify.clone.core.designsystem.EchoShelfHeader
import com.spotify.clone.core.designsystem.EchoShelfShape
import com.spotify.clone.core.designsystem.EchoTrackRow
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.model.Artist
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.player.SmartRadioQueue
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import com.spotify.clone.ui.playlist.rememberHeroProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
 * Artist detail (spec 5.5): full-bleed hero with the name over a bottom scrim, Play / Shuffle pair,
 * Popular (5 rows + Show more), Albums shelf, Related artists (circular shelf).
 */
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
    val s = Echo.spacing
    val playbackState by musicController.playbackState.collectAsState()
    val scope = rememberCoroutineScope()

    var activeArtistName by remember(artistName) { mutableStateOf(artistName) }
    var isLoading by remember { mutableStateOf(true) }
    var isFetchingTracks by remember { mutableStateOf(false) }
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
    val listState = rememberLazyListState()
    val progress = rememberHeroProgress(listState)

    LaunchedEffect(activeArtistName) {
        PinnedLibraryStore.init(context)
        if (listState.layoutInfo.totalItemsCount > 0 &&
            (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)
        ) {
            listState.scrollToItem(0)
        }
        isLoading = true
        isFetchingTracks = true
        showAllTopSongs = false
        val primaryName = activeArtistName.split(",", "&", "•", "/").firstOrNull()?.trim()
            .orEmpty().ifBlank { activeArtistName }

        // 1. Instant local/onboarding/cached resolution (<30ms) so the screen and known songs appear immediately.
        val (instantArtist, instantTracks) = withContext(Dispatchers.IO) {
            val localTracks = runCatching {
                val direct = repository.getLocalArtistTracks(activeArtistName, limit = 20)
                if (direct.isNotEmpty() || primaryName.equals(activeArtistName, ignoreCase = true)) {
                    direct
                } else {
                    repository.getLocalArtistTracks(primaryName, limit = 20)
                }
            }.getOrDefault(emptyList())

            val catalogMatch = SampleCatalog.sampleArtists.find {
                it.name.equals(activeArtistName, ignoreCase = true) ||
                    it.name.equals(primaryName, ignoreCase = true) ||
                    it.name.contains(primaryName, ignoreCase = true)
            } ?: WorldOnboardingCatalog.findOnboardingArtist(activeArtistName)?.toArtist()
                ?: WorldOnboardingCatalog.findOnboardingArtist(primaryName)?.toArtist()

            val cachedPortrait = ArtistImageResolver.peekCached(activeArtistName)
                ?: ArtistImageResolver.peekCached(primaryName)
                ?: catalogMatch?.avatarUrl?.takeIf { ArtistImageResolver.isValidPortraitUrl(it) }
                ?: localTracks.firstOrNull()?.coverArtUrl.orEmpty()

            val resolved = (catalogMatch ?: Artist(
                id = "art_${primaryName.lowercase().replace(" ", "_")}",
                name = activeArtistName,
                avatarUrl = cachedPortrait,
                monthlyListeners = 12_400_000L
            )).let { base ->
                if (cachedPortrait.isNotBlank() && ArtistImageResolver.isValidPortraitUrl(cachedPortrait)) {
                    base.copy(avatarUrl = cachedPortrait)
                } else {
                    base
                }
            }
            resolved to localTracks
        }

        artist = instantArtist
        rawTopTracks = instantTracks
        isLoading = false

        // 2. Non-blocking parallel remote upgrades with strict timeouts so loading can never stall forever.
        coroutineScope {
            val homeArtistsJob = if (!ArtistImageResolver.isValidPortraitUrl(instantArtist.avatarUrl)) {
                launch {
                    val homeArtists = withTimeoutOrNull(2_200L) {
                        runCatching { repository.getHomeArtists() }.getOrDefault(emptyList())
                    }.orEmpty()
                    val remoteMatch = homeArtists.find {
                        it.name.equals(activeArtistName, ignoreCase = true) ||
                            it.name.equals(primaryName, ignoreCase = true) ||
                            it.name.contains(primaryName, ignoreCase = true)
                    }
                    if (remoteMatch != null && ArtistImageResolver.isValidPortraitUrl(remoteMatch.avatarUrl)) {
                        ArtistImageResolver.primeCache(remoteMatch.name, remoteMatch.avatarUrl)
                        artist = (artist ?: instantArtist).copy(
                            avatarUrl = remoteMatch.avatarUrl,
                            monthlyListeners = remoteMatch.monthlyListeners,
                            isVerified = remoteMatch.isVerified
                        )
                    }
                }
            } else null

            val tracksJob = launch {
                try {
                    val remoteTracks = withTimeoutOrNull(3_800L) {
                        runCatching {
                            val primaryTracks = repository.getArtistTracks(activeArtistName, limit = 20)
                            if (primaryTracks.isNotEmpty() || primaryName.equals(activeArtistName, ignoreCase = true)) {
                                primaryTracks
                            } else {
                                repository.getArtistTracks(primaryName, limit = 20)
                            }
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                    val merged = (remoteTracks + rawTopTracks)
                        .distinctBy { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }
                        .take(20)
                    if (merged.isNotEmpty()) {
                        rawTopTracks = merged
                        val cur = artist
                        if (cur != null && cur.avatarUrl.isBlank()) {
                            val fallbackArt = merged.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty()
                            if (fallbackArt.isNotBlank()) {
                                artist = cur.copy(avatarUrl = fallbackArt)
                            }
                        }
                    }
                } finally {
                    isFetchingTracks = false
                }
            }

            launch {
                val releases = withTimeoutOrNull(3_000L) {
                    runCatching { repository.getArtistDiscography(primaryName) }.getOrDefault(emptyList())
                }.orEmpty()
                if (releases.isNotEmpty()) {
                    discography = releases
                }
            }

            launch {
                homeArtistsJob?.join()
                val cur = artist ?: instantArtist
                if (!ArtistImageResolver.isValidPortraitUrl(cur.avatarUrl)) {
                    val resolvedUrl = withTimeoutOrNull(3_500L) {
                        val fallbackArt = rawTopTracks.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty()
                        ArtistImageResolver.resolve(primaryName, fallbackTrackArt = fallbackArt)
                    }.orEmpty()
                    if (resolvedUrl.isNotBlank()) {
                        artist = (artist ?: cur).copy(avatarUrl = resolvedUrl)
                    }
                }
            }

            tracksJob.join()
        }
    }

    if (isLoading || artist == null) {
        Box(modifier.fillMaxSize().background(Echo.colors.bg)) {
            CircularProgressIndicator(
                Modifier.size(s.space20).align(Alignment.Center),
                strokeWidth = s.space2,
                color = Echo.colors.textSecondary,
            )
            EchoNavBar(title = activeArtistName, onBack = onBack, progress = { 1f }, modifier = Modifier.align(Alignment.TopCenter))
        }
        return
    }

    val currentArtist = artist!!
    val artistPinKey = PinnedLibraryStore.artistPinKey(currentArtist.name)
    val isPinned = artistPinKey in pinnedIds
    val hasTracks = topTracks.isNotEmpty()
    val favoriteArtists by UserProfileManager.favoriteArtists.collectAsState()
    val isFollowed = remember(favoriteArtists, currentArtist.name) {
        favoriteArtists.any { it.equals(currentArtist.name, ignoreCase = true) }
    }

    val reducedMotion = LocalReducedMotion.current
    Box(modifier.fillMaxSize().background(Echo.colors.bg)) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = LocalMiniPlayerScrollClearance.current + safeDrawingBottomPadding() + s.s6),
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "artist_hero", contentType = "artist_hero") {
                Box(Modifier.fillMaxWidth().height(s.space80 * 4).clipToBounds()) {
                    EchoArtworkImage(
                        imageUrl = currentArtist.avatarUrl,
                        contentDescription = currentArtist.name,
                        seedKey = currentArtist.name,
                        iconSize = s.space56,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                if (!reducedMotion) {
                                    val p = progress()
                                    val zoom = 1f + 0.08f * p
                                    scaleX = zoom
                                    scaleY = zoom
                                    translationY = p * 36f
                                }
                            }
                    )
                    Box(Modifier.fillMaxSize().background(Echo.colors.onArtScrim))
                    Column(Modifier.align(Alignment.BottomStart).padding(horizontal = s.screenMargin, vertical = s.s4)) {
                        if (currentArtist.isVerified) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(s.s1)) {
                                Icon(Icons.Filled.Verified, "Verified Artist", tint = Echo.colors.onArt, modifier = Modifier.size(s.iconInline))
                                Text("Verified Artist", style = Echo.type.caption1, color = Echo.colors.onArtSecondary)
                            }
                        }
                        Text(
                            currentArtist.name,
                            style = Echo.type.largeTitle,
                            color = Echo.colors.onArt,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            formatMonthlyListeners(currentArtist.monthlyListeners),
                            style = Echo.type.footnote,
                            color = Echo.colors.onArtSecondary
                        )
                    }
                }
            }

            item(key = "artist_actions", contentType = "artist_actions") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = s.screenMargin, vertical = s.s3),
                    verticalArrangement = Arrangement.spacedBy(s.s3)
                ) {
                    EchoActionPair(
                        primary = EchoAction("Play", {
                            if (hasTracks) musicController.playTrack(topTracks.first(), topTracks)
                            else Toast.makeText(context, "No tracks available", Toast.LENGTH_SHORT).show()
                        }, Icons.Filled.PlayArrow),
                        secondary = EchoAction("Shuffle", {
                            if (hasTracks) {
                                val shuffled = topTracks.shuffled()
                                musicController.playTrack(shuffled.first(), shuffled)
                            }
                        }, Icons.Filled.Shuffle),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(s.s2)) {
                        // Engine call site: follow (profile + recommendation engine).
                        EchoButton(
                            if (isFollowed) "Following" else "Follow",
                            {
                                val nowFollowed = UserProfileManager.toggleFavoriteArtist(currentArtist.name)
                                EchoRecommendationEngine.toggleFollowedArtist(currentArtist.name, nowFollowed)
                                AudioRepository.forceInvalidateHomeCache()
                                Toast.makeText(
                                    context,
                                    if (nowFollowed) "Following ${currentArtist.name}" else "Unfollowed ${currentArtist.name}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            style = EchoButtonStyle.Tinted,
                            size = EchoButtonSize.Compact,
                            leadingIcon = if (isFollowed) Icons.Filled.Check else null,
                        )
                        EchoButton(
                            "Artist Radio",
                            {
                                topTracks.firstOrNull()?.let { seed ->
                                    musicController.playSameGenreRadio(seed)
                                    Toast.makeText(context, "${currentArtist.name} Radio", Toast.LENGTH_SHORT).show()
                                }
                            },
                            style = EchoButtonStyle.Tinted,
                            size = EchoButtonSize.Compact,
                            leadingIcon = Icons.Filled.Radio,
                            enabled = hasTracks,
                        )
                    }
                }
            }

            if (hasTracks) {
                val visibleTracks = if (showAllTopSongs) topTracks else topTracks.take(5)
                item(key = "artist_popular_header", contentType = "section_header") { EchoShelfHeader("Popular") }
                items(visibleTracks.size, key = { "pop_${visibleTracks[it].id}_$it" }) { index ->
                    val track = visibleTracks[index]
                    EchoTrackRow(
                        track = track,
                        isPlaying = playbackState.currentTrack?.id == track.id && playbackState.isPlaying,
                        showSeparator = index < visibleTracks.lastIndex,
                        onClick = { musicController.playTrack(track, topTracks) },
                        onMore = { selectedTrackForOptions = track },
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
                        },
                    )
                }
                if (topTracks.size > 5) {
                    item(key = "artist_show_more") {
                        EchoButton(
                            if (showAllTopSongs) "Show less" else "Show more",
                            { showAllTopSongs = !showAllTopSongs },
                            style = EchoButtonStyle.Plain,
                            size = EchoButtonSize.Compact,
                            modifier = Modifier.padding(start = s.s3),
                        )
                    }
                }
            } else if (isFetchingTracks) {
                item(key = "artist_tracks_loading") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = s.s6),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(s.space20),
                            strokeWidth = s.space2,
                            color = Echo.colors.textSecondary,
                        )
                    }
                }
            } else {
                item(key = "artist_no_tracks", contentType = "empty_state") {
                    EchoEmptyState(
                        icon = Icons.Filled.Radio,
                        title = "No songs yet",
                        message = "No songs found for ${currentArtist.name} right now.",
                    )
                }
            }

            if (discography.isNotEmpty()) {
                item(key = "artist_discography", contentType = "discography_carousel") {
                    EchoShelfHeader("Albums", modifier = Modifier.padding(top = s.s5))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = s.screenMargin),
                        horizontalArrangement = Arrangement.spacedBy(s.shelfCardGap)
                    ) {
                        items(discography, key = { "disc_${it.id}" }, contentType = { "album_card" }) { release ->
                            EchoShelfCard(
                                title = release.name,
                                subtitle = release.description.ifBlank { "Release" },
                                artworkUrl = release.coverArtUrl,
                                onClick = {
                                    if (onPlaylistClick != null) {
                                        onPlaylistClick(release.id)
                                    } else {
                                        scope.launch {
                                            selectedReleaseSheet = runCatching { repository.getPlaylistById(release.id) }.getOrNull() ?: release
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            item(key = "fans_also_like", contentType = "artist_carousel") {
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
                    } else emptyList()
                    (relatedFromGraph + SampleCatalog.sampleArtists)
                        .filter { !it.name.equals(currentArtist.name, ignoreCase = true) }
                        .distinctBy { it.name.lowercase() }
                        .take(8)
                }
                EchoShelfHeader("Fans Also Like", modifier = Modifier.padding(top = s.s5))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = s.screenMargin),
                    horizontalArrangement = Arrangement.spacedBy(s.shelfCardGap)
                ) {
                    items(related, key = { "rel_${it.id}" }, contentType = { "artist_card" }) { rel ->
                        EchoShelfCard(
                            title = rel.name,
                            subtitle = null,
                            artworkUrl = rel.avatarUrl,
                            shape = EchoShelfShape.Circle,
                            onClick = { if (onArtistClick != null) onArtistClick(rel.name) else activeArtistName = rel.name },
                        )
                    }
                }
            }
        }

        EchoNavBar(
            title = currentArtist.name,
            onBack = onBack,
            progress = progress,
            modifier = Modifier.align(Alignment.TopCenter),
            actions = {
                EchoIconButton(
                    if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    if (isPinned) "Unpin artist" else "Pin artist",
                    {
                        val nowPinned = PinnedLibraryStore.togglePin(artistPinKey)
                        Toast.makeText(
                            context,
                            if (nowPinned) "Pinned ${currentArtist.name} to Library" else "Unpinned ${currentArtist.name}",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    EchoIconButtonStyle.Tinted,
                    tint = if (isPinned) Echo.colors.accent else null,
                )
            },
        )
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
        EchoSheet(onDismiss = { selectedReleaseSheet = null }, title = release.name) {
            Text(
                "${release.ownerName} · ${songCount(release.tracks.size)}",
                style = Echo.type.subhead,
                color = Echo.colors.textSecondary,
                modifier = Modifier.padding(bottom = s.s3)
            )
            if (release.tracks.isNotEmpty()) {
                EchoActionPair(
                    primary = EchoAction("Play", {
                        musicController.playTrack(release.tracks.first(), release.tracks)
                        selectedReleaseSheet = null
                    }, Icons.Filled.PlayArrow),
                    secondary = EchoAction("Shuffle", {
                        val shuffled = release.tracks.shuffled()
                        musicController.playTrack(shuffled.first(), shuffled)
                        selectedReleaseSheet = null
                    }, Icons.Filled.Shuffle),
                )
                LazyColumn(Modifier.height(s.space80 * 3)) {
                    items(release.tracks.size, key = { "rel_tr_${release.tracks[it].id}_$it" }) { i ->
                        val tr = release.tracks[i]
                        EchoRow(
                            title = tr.title,
                            subtitle = tr.artistName,
                            showSeparator = i < release.tracks.lastIndex,
                            onClick = {
                                musicController.playTrack(tr, release.tracks)
                                selectedReleaseSheet = null
                            },
                        )
                    }
                }
            } else {
                Text("No tracks available for this release yet.", style = Echo.type.body, color = Echo.colors.textSecondary)
            }
        }
    }
}
