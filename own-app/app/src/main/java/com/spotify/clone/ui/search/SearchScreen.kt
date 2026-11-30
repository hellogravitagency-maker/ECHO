package com.spotify.clone.ui.search

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.spotify.clone.core.data.SearchHighlightType
import com.spotify.clone.core.data.TrendingRegion
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoEmptyState
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoInsets
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoSearchField
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoShelfCard
import com.spotify.clone.core.designsystem.EchoShelfHeader
import com.spotify.clone.core.designsystem.EchoShelfShape
import com.spotify.clone.core.designsystem.EchoTrackRow
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.adaptiveContentWidth
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.CategoryCard
import com.spotify.clone.ui.components.SoundCodeScannerBottomSheet
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import com.spotify.clone.ui.podcast.PodcastCatalog
import com.spotify.clone.ui.podcast.PodcastProgressStore
import com.spotify.clone.ui.podcast.PodcastShow
import com.spotify.clone.ui.shell.FloatingNavDefaults
import java.util.Locale

/**
 * Search (spec 5.3). Embedded tab mode (`showBack = false`) shows a collapsing large title; pushed
 * route mode (`showBack = true`) shows a back button. One list hosts all three states (idle,
 * suggestions, results) so the pinned [EchoSearchField] keeps focus while typing.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onBack: () -> Unit = {},
    onArtistClick: ((String) -> Unit)? = null,
    onPlaylistClick: ((String) -> Unit)? = null,
    onOpenRecognition: () -> Unit = {},
    scrollToTopTrigger: Long = 0L,
    modifier: Modifier = Modifier,
    showBack: Boolean = true,
    isActiveTab: Boolean = true,
    onOpenPodcastShow: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val musicController = remember { MusicController.getInstance(context) }
    val playbackState by musicController.playbackState.collectAsState()
    val state by viewModel.uiState.collectAsState()
    val s = Echo.spacing

    var selectedTrackForOptions by remember { mutableStateOf<Track?>(null) }
    var selectedPodcastShow by remember { mutableStateOf<PodcastShow?>(null) }
    var showSoundCodeScanner by remember { mutableStateOf(false) }
    var filterMenuExpanded by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    fun submitQueryOrEchoUri(rawInput: String) {
        val raw = rawInput.trim()
        if (raw.isBlank()) return
        val normalized = raw.removePrefix("echo://").removePrefix("echo:")
        when {
            raw.startsWith("echo:artist:", ignoreCase = true) ||
                raw.startsWith("echo://artist/", ignoreCase = true) -> {
                val artist = normalized.substringAfter("artist").trimStart(':', '/').trim()
                if (artist.isNotBlank()) onArtistClick?.invoke(artist)
            }
            raw.startsWith("echo:playlist:", ignoreCase = true) ||
                raw.startsWith("echo://playlist/", ignoreCase = true) -> {
                val pl = normalized.substringAfter("playlist").trimStart(':', '/').trim()
                if (pl.isNotBlank()) onPlaylistClick?.invoke(pl)
            }
            raw.startsWith("echo:", ignoreCase = true) -> {
                val q = normalized.removePrefix("track:").removePrefix("track/").replace("_", " ").trim()
                if (q.isNotBlank()) viewModel.dispatch(SearchEvent.ExecuteSearch(q))
            }
            else -> viewModel.dispatch(SearchEvent.ExecuteSearch(raw))
        }
    }

    val searchMode = when {
        state.query.isNotBlank() && state.isShowingSuggestions -> 1
        state.query.isNotBlank() -> 2
        else -> 0
    }

    LaunchedEffect(searchMode) { listState.scrollToItem(0) }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0L) listState.animateScrollToItem(0)
    }

    BackHandler(enabled = (showBack || isActiveTab) && state.query.isNotBlank()) {
        focusManager.clearFocus()
        viewModel.dispatch(SearchEvent.ClearQuery)
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) viewModel.dispatch(SearchEvent.ExecuteSearch(spoken))
        }
    }

    fun launchVoiceSearch() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Search songs, artists, or podcasts...")
            }
            speechLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Voice search unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    val bottomPadding = if (showBack) {
        s.s6 + LocalMiniPlayerScrollClearance.current + safeDrawingBottomPadding()
    } else {
        s.s4 + FloatingNavDefaults.contentBottomPadding()
    }

    // Large title (tab mode, idle only) collapses over its own height into the nav bar's inline title.
    val hasLargeTitle = !showBack && searchMode == 0
    val collapsePx = with(LocalDensity.current) { s.s9.toPx() }
    val progress = remember(listState, collapsePx, hasLargeTitle) {
        {
            when {
                !hasLargeTitle -> 1f
                listState.firstVisibleItemIndex == 0 -> (listState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f)
                else -> 1f
            }
        }
    }

    val baseTracks = when (state.selectedTab) {
        SearchTab.LOCAL -> state.localAudioTracks
        SearchTab.ALL, SearchTab.TRACKS -> state.searchResults
        else -> emptyList()
    }
    val tracksToShow = when (state.resultFilter) {
        SearchResultFilter.ALL -> baseTracks
        SearchResultFilter.NEW_2026 -> baseTracks.filter {
            it.releaseYear == "2026" || it.badgeLabel?.contains("2026") == true
        }.ifEmpty { baseTracks }
        SearchResultFilter.SOUNDTRACKS -> baseTracks.filter {
            !it.albumName.equals("Single", ignoreCase = true)
        }.ifEmpty { baseTracks }
        SearchResultFilter.LYRICS -> state.lyricsMatches.map { it.track }.ifEmpty { baseTracks }
        SearchResultFilter.MOST_PLAYED -> baseTracks.sortedByDescending { it.playCountHint }
    }
    val albumsToShow = when (state.selectedTab) {
        SearchTab.ALL, SearchTab.ALBUMS -> state.searchAlbums
        SearchTab.PLAYLISTS -> (state.searchPlaylists + state.searchAlbums).distinctBy { it.id }
        else -> emptyList()
    }
    val artistsToShow = when (state.selectedTab) {
        SearchTab.ALL, SearchTab.ARTISTS -> state.searchArtists
        else -> emptyList()
    }
    val podcastsToShow = when (state.selectedTab) {
        SearchTab.ALL, SearchTab.PODCASTS -> state.searchPodcasts
        else -> emptyList()
    }
    val sectionTop = Modifier.padding(top = s.s5)
    val shelfPadding = PaddingValues(horizontal = s.screenMargin)

    GlassHeaderLayout(
        modifier = modifier.fillMaxSize().background(Echo.colors.bg),
        header = { mod ->
            EchoNavBar(
                title = "Search",
                onBack = if (showBack) onBack else null,
                progress = progress,
                modifier = mod,
            )
        },
    ) { topInset ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().adaptiveContentWidth(),
                contentPadding = PaddingValues(top = topInset, bottom = bottomPadding),
            ) {
                if (hasLargeTitle) {
                    item(key = "title") {
                        Text(
                            "Search",
                            style = Echo.type.largeTitle,
                            color = Echo.colors.textPrimary,
                            modifier = Modifier.padding(horizontal = s.screenMargin).semantics { heading() },
                        )
                    }
                }
                stickyHeader(key = "field") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(Echo.colors.bg)
                            .padding(horizontal = s.screenMargin, vertical = s.s2),
                    ) {
                        EchoSearchField(
                            value = state.query,
                            onValueChange = {
                                if (it.isEmpty()) viewModel.dispatch(SearchEvent.ClearQuery)
                                else viewModel.dispatch(SearchEvent.QueryChanged(it))
                            },
                            placeholder = "Songs, artists, podcasts, lyrics",
                            onSearch = { submitQueryOrEchoUri(state.query) },
                            focused = showBack,
                        )
                    }
                }

                when (searchMode) {
                    1 -> {
                        item(key = "search_direct") {
                            EchoRow(
                                leading = { Icon(Icons.Filled.Search, null, tint = Echo.colors.textSecondary, modifier = Modifier.size(s.iconRowTrailing)) },
                                title = state.query.trim(),
                                subtitle = "Search songs, podcasts and local files",
                                onClick = {
                                    focusManager.clearFocus()
                                    submitQueryOrEchoUri(state.query)
                                },
                            )
                        }
                        if (state.songRecommendations.isNotEmpty()) {
                            item(key = "instant_hdr") { EchoShelfHeader("Top Matches", modifier = sectionTop) }
                            itemsIndexed(state.songRecommendations, key = { _, t -> "inst_${t.id}" }) { idx, track ->
                                EchoTrackRow(
                                    track = track,
                                    isPlaying = playbackState.currentTrack?.id == track.id,
                                    onClick = {
                                        focusManager.clearFocus()
                                        viewModel.dispatch(SearchEvent.PlayTrack(track, state.songRecommendations))
                                    },
                                    onMore = { selectedTrackForOptions = track },
                                    showSeparator = idx < state.songRecommendations.lastIndex,
                                )
                            }
                        }
                        val sugList = state.liveSuggestions.take(6)
                        if (sugList.isNotEmpty()) {
                            item(key = "sug_hdr") { EchoShelfHeader("Suggestions", modifier = sectionTop) }
                            itemsIndexed(sugList, key = { _, q -> "sug_$q" }) { idx, suggestion ->
                                EchoRow(
                                    leading = { Icon(Icons.Filled.Search, null, tint = Echo.colors.textSecondary, modifier = Modifier.size(s.iconRowTrailing)) },
                                    title = suggestion,
                                    showSeparator = idx < sugList.lastIndex,
                                    onClick = {
                                        focusManager.clearFocus()
                                        viewModel.dispatch(SearchEvent.SelectSuggestion(suggestion))
                                    },
                                )
                            }
                        }
                    }

                    2 -> {
                        item(key = "tabs") {
                            LazyRow(
                                contentPadding = shelfPadding,
                                horizontalArrangement = Arrangement.spacedBy(s.s2),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                items(SearchTab.entries.toList(), key = { it.name }) { tab ->
                                    EchoChip(tab.title, state.selectedTab == tab, { viewModel.dispatch(SearchEvent.TabSelected(tab)) })
                                }
                                if (state.selectedTab == SearchTab.ALL || state.selectedTab == SearchTab.TRACKS) {
                                    item(key = "filter") {
                                        Box {
                                            EchoChip(
                                                if (state.resultFilter == SearchResultFilter.ALL) "Filter" else state.resultFilter.label,
                                                state.resultFilter != SearchResultFilter.ALL,
                                                { filterMenuExpanded = true },
                                            )
                                            DropdownMenu(
                                                expanded = filterMenuExpanded,
                                                onDismissRequest = { filterMenuExpanded = false },
                                                shape = Echo.shapes.card,
                                            ) {
                                                SearchResultFilter.entries.forEach { rf ->
                                                    DropdownMenuItem(
                                                        text = { Text(rf.label) },
                                                        onClick = {
                                                            viewModel.dispatch(SearchEvent.FilterSelected(rf))
                                                            filterMenuExpanded = false
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val nothing = tracksToShow.isEmpty() && albumsToShow.isEmpty() && artistsToShow.isEmpty() && podcastsToShow.isEmpty()
                        if (state.isSearching) {
                            item(key = "loading") {
                                Box(Modifier.fillMaxWidth().padding(top = s.s10), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(s.space20),
                                        strokeWidth = s.space2,
                                        color = Echo.colors.textSecondary,
                                    )
                                }
                            }
                        } else if (nothing) {
                            item(key = "empty") {
                                EchoEmptyState(
                                    icon = Icons.Outlined.SearchOff,
                                    title = "No results for \"${state.query.trim()}\"",
                                    message = "Try another keyword, use Voice Search, or tap Identify Song.",
                                    modifier = Modifier.padding(top = s.s7),
                                )
                            }
                        } else {
                            val topHit = tracksToShow.firstOrNull()
                            if (topHit != null && state.selectedTab == SearchTab.ALL) {
                                val badge = state.rankedHits.firstOrNull { it.track.id == topHit.id }
                                    ?.highlightType?.takeIf { it != SearchHighlightType.NONE }?.badgeLabel
                                    ?: if (topHit.releaseYear == "2026") "2026 release" else "Top match"
                                item(key = "top_result") {
                                    EchoShelfHeader("Top Result", eyebrow = badge, modifier = sectionTop)
                                    EchoRow(
                                        leading = {
                                            EchoArtworkImage(
                                                imageUrl = topHit.coverArtUrl,
                                                contentDescription = null,
                                                seedKey = topHit.title,
                                                modifier = Modifier.size(s.space56 + s.s4),
                                                cornerRadius = Echo.radius.r12,
                                            )
                                        },
                                        title = topHit.title,
                                        subtitle = "Song · ${topHit.artistName}" + if (topHit.releaseYear.isNotBlank()) " · ${topHit.releaseYear}" else "",
                                        trailing = {
                                            EchoIconButton(Icons.Filled.Radio, "Start radio", { viewModel.dispatch(SearchEvent.PlayRadio(topHit)) }, tint = Echo.colors.accent)
                                        },
                                        onClick = { viewModel.dispatch(SearchEvent.PlayTrack(topHit, tracksToShow)) },
                                        onLongClick = { selectedTrackForOptions = topHit },
                                        showSeparator = false,
                                    )
                                }
                            }

                            if (podcastsToShow.isNotEmpty()) {
                                item(key = "res_podcasts_hdr") { EchoShelfHeader("Podcasts & Shows", modifier = sectionTop) }
                                itemsIndexed(podcastsToShow, key = { _, p -> "pod_${p.id}" }) { idx, show ->
                                    EchoRow(
                                        leading = {
                                            EchoArtworkImage(
                                                imageUrl = show.coverUrl,
                                                contentDescription = null,
                                                seedKey = show.title,
                                                modifier = Modifier.size(s.artRowLarge),
                                                cornerRadius = Echo.radius.r8,
                                            )
                                        },
                                        title = show.title,
                                        subtitle = "${show.host} · ${show.category} · ${show.episodes.size} episodes",
                                        showSeparator = idx < podcastsToShow.lastIndex,
                                        onClick = {
                                            if (onOpenPodcastShow != null) onOpenPodcastShow.invoke(show.id) else selectedPodcastShow = show
                                        },
                                    )
                                }
                            }

                            if (state.lyricsMatches.isNotEmpty() && state.selectedTab == SearchTab.ALL) {
                                val hits = state.lyricsMatches.take(3)
                                item(key = "lyrics_matches_hdr") { EchoShelfHeader("Lyrics Matches", modifier = sectionTop) }
                                itemsIndexed(hits, key = { _, h -> "lyr_${h.track.id}" }) { idx, hit ->
                                    EchoRow(
                                        leading = {
                                            EchoArtworkImage(
                                                imageUrl = hit.track.coverArtUrl,
                                                contentDescription = null,
                                                seedKey = hit.track.title,
                                                modifier = Modifier.size(s.artRow),
                                                cornerRadius = Echo.radius.r8,
                                            )
                                        },
                                        title = hit.track.title,
                                        subtitle = hit.lyricsSnippet?.let { "“$it”" } ?: hit.track.artistName,
                                        showSeparator = idx < hits.lastIndex,
                                        onClick = { viewModel.dispatch(SearchEvent.PlayTrack(hit.track, state.lyricsMatches.map { it.track })) },
                                        onLongClick = { selectedTrackForOptions = hit.track },
                                    )
                                }
                            }

                            if (state.relatedMixes.isNotEmpty() && state.selectedTab == SearchTab.ALL) {
                                item(key = "related_mixes") {
                                    EchoShelfHeader("Related Mixes & Radio", modifier = sectionTop)
                                    LazyRow(contentPadding = shelfPadding, horizontalArrangement = Arrangement.spacedBy(s.shelfCardGap)) {
                                        items(state.relatedMixes, key = { "rmix_${it.playlist.id}" }) { mix ->
                                            EchoShelfCard(
                                                title = mix.playlist.name,
                                                subtitle = mix.playlist.ownerName,
                                                artworkUrl = mix.playlist.coverArtUrl,
                                                onClick = { onPlaylistClick?.invoke(mix.playlist.id) },
                                            )
                                        }
                                    }
                                }
                            }

                            if (state.relatedQueries.isNotEmpty() && state.selectedTab == SearchTab.ALL) {
                                item(key = "related_queries") {
                                    LazyRow(
                                        modifier = sectionTop,
                                        contentPadding = shelfPadding,
                                        horizontalArrangement = Arrangement.spacedBy(s.s2),
                                    ) {
                                        items(state.relatedQueries, key = { "rq_$it" }) { rq ->
                                            EchoChip(rq, false, { viewModel.dispatch(SearchEvent.ExecuteSearch(rq)) })
                                        }
                                    }
                                }
                            }

                            if (artistsToShow.isNotEmpty()) {
                                item(key = "res_artists") {
                                    EchoShelfHeader("Artists", modifier = sectionTop)
                                    LazyRow(contentPadding = shelfPadding, horizontalArrangement = Arrangement.spacedBy(s.shelfCardGap)) {
                                        items(artistsToShow.take(12), key = { "art_$it" }) { artist ->
                                            val knownAvatar = remember(artist) {
                                                WorldOnboardingCatalog.findOnboardingArtist(artist)?.avatarUrl.orEmpty()
                                            }
                                            EchoShelfCard(
                                                title = artist,
                                                subtitle = null,
                                                artworkUrl = knownAvatar,
                                                shape = EchoShelfShape.Circle,
                                                onClick = { onArtistClick?.invoke(artist) },
                                            )
                                        }
                                    }
                                }
                            }

                            if (albumsToShow.isNotEmpty()) {
                                item(key = "res_albums") {
                                    EchoShelfHeader("Albums & Playlists", modifier = sectionTop)
                                    LazyRow(contentPadding = shelfPadding, horizontalArrangement = Arrangement.spacedBy(s.shelfCardGap)) {
                                        items(albumsToShow, key = { "alb_${it.id}" }) { album ->
                                            EchoShelfCard(
                                                title = album.name,
                                                subtitle = album.ownerName.ifBlank { "Album" },
                                                artworkUrl = album.coverArtUrl,
                                                onClick = { onPlaylistClick?.invoke(album.id) },
                                            )
                                        }
                                    }
                                }
                            }

                            if (tracksToShow.isNotEmpty()) {
                                item(key = "res_songs_hdr") {
                                    EchoShelfHeader(if (state.selectedTab == SearchTab.LOCAL) "Local Audio" else "Songs", modifier = sectionTop.animateItem())
                                }
                                itemsIndexed(tracksToShow, key = { _, t -> "res_${t.id}" }) { idx, track ->
                                    EchoTrackRow(
                                        track = track,
                                        isPlaying = playbackState.currentTrack?.id == track.id,
                                        onClick = { viewModel.dispatch(SearchEvent.PlayTrack(track, tracksToShow)) },
                                        onMore = { selectedTrackForOptions = track },
                                        showSeparator = idx < tracksToShow.lastIndex,
                                        modifier = Modifier.animateItem(),
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        item(key = "search_tools") {
                            EchoGroupSection(header = "Tools", modifier = Modifier.padding(top = s.s3)) {
                                row(Icons.Filled.Mic, "Voice search", onClick = ::launchVoiceSearch)
                                row(Icons.Filled.GraphicEq, "Identify song", onClick = onOpenRecognition)
                                row(Icons.Rounded.QrCodeScanner, "Scan code", onClick = { showSoundCodeScanner = true })
                            }
                        }

                        item(key = "quick_tags") {
                            val quickTags = remember(state.recommendedSearchChips) {
                                (state.recommendedSearchChips + listOf("Melodies", "Lo-Fi", "Rock", "Anirudh"))
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                                    .distinctBy { it.lowercase(Locale.ROOT) }
                                    .take(7)
                            }
                            LazyRow(
                                modifier = sectionTop,
                                contentPadding = shelfPadding,
                                horizontalArrangement = Arrangement.spacedBy(s.s2),
                            ) {
                                items(quickTags, key = { it }) { tag ->
                                    EchoChip(tag, false, { viewModel.dispatch(SearchEvent.ExecuteSearch(tag)) })
                                }
                            }
                        }

                        if (state.recentSearches.isNotEmpty()) {
                            item(key = "recent_hdr") {
                                Row(sectionTop.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    EchoShelfHeader("Recent searches", modifier = Modifier.weight(1f))
                                    EchoButton(
                                        "Clear",
                                        { viewModel.dispatch(SearchEvent.ClearRecentSearches) },
                                        style = EchoButtonStyle.Plain,
                                        size = EchoButtonSize.Compact,
                                        modifier = Modifier.padding(end = s.s2),
                                    )
                                }
                            }
                            val recents = state.recentSearches.take(5)
                            itemsIndexed(recents, key = { _, r -> "rec_$r" }) { idx, recent ->
                                EchoRow(
                                    leading = { Icon(Icons.Filled.History, null, tint = Echo.colors.textSecondary, modifier = Modifier.size(s.iconRowTrailing)) },
                                    title = recent,
                                    showSeparator = idx < recents.lastIndex,
                                    onClick = { viewModel.dispatch(SearchEvent.ExecuteSearch(recent)) },
                                    trailing = {
                                        EchoIconButton(
                                            Icons.Filled.Close,
                                            "Remove $recent",
                                            { viewModel.dispatch(SearchEvent.RemoveRecentSearch(recent)) },
                                            tint = Echo.colors.textSecondary,
                                        )
                                    },
                                )
                            }
                        }

                        item(key = "browse_hdr") { EchoShelfHeader("Browse all", modifier = sectionTop) }
                        val categoryRows = state.categories.chunked(2)
                        items(
                            count = categoryRows.size,
                            key = { idx -> categoryRows[idx].joinToString("_") { it.id } },
                        ) { rowIndex ->
                            Row(
                                Modifier.fillMaxWidth().animateItem().padding(horizontal = s.screenMargin).padding(top = s.s3),
                                horizontalArrangement = Arrangement.spacedBy(s.s3),
                            ) {
                                val pair = categoryRows[rowIndex]
                                pair.forEach { category ->
                                    CategoryCard(
                                        category = category,
                                        onClick = { viewModel.dispatch(SearchEvent.ExecuteSearch(category.searchQuery)) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }

                        if (state.trendingRegionTracks.isNotEmpty()) {
                            item(key = "trending_near_you") {
                                EchoShelfHeader("Trending · ${state.selectedRegion.label}", modifier = sectionTop)
                                LazyRow(contentPadding = shelfPadding, horizontalArrangement = Arrangement.spacedBy(s.s2)) {
                                    items(TrendingRegion.entries.toList(), key = { it.name }) { region ->
                                        EchoChip(region.label, state.selectedRegion == region, { viewModel.dispatch(SearchEvent.RegionSelected(region)) })
                                    }
                                }
                                Spacer(Modifier.height(s.s3))
                                LazyRow(contentPadding = shelfPadding, horizontalArrangement = Arrangement.spacedBy(s.shelfCardGap)) {
                                    items(state.trendingRegionTracks.take(10), key = { "tr_${it.id}" }) { tr ->
                                        EchoShelfCard(
                                            title = tr.title,
                                            subtitle = tr.artistName,
                                            artworkUrl = tr.coverArtUrl,
                                            onClick = { viewModel.dispatch(SearchEvent.PlayTrack(tr, state.trendingRegionTracks)) },
                                            onLongClick = { selectedTrackForOptions = tr },
                                        )
                                    }
                                }
                            }
                        }

                        if (state.mostPlayedChart.isNotEmpty()) {
                            item(key = "most_played_hdr") { EchoShelfHeader("Most played right now", modifier = sectionTop) }
                            val topChart = state.mostPlayedChart.take(5)
                            itemsIndexed(topChart, key = { _, t -> "mp_${t.id}" }) { idx, track ->
                                EchoTrackRow(
                                    track = track,
                                    isPlaying = playbackState.currentTrack?.id == track.id,
                                    onClick = { viewModel.dispatch(SearchEvent.PlayTrack(track, state.mostPlayedChart)) },
                                    onMore = { selectedTrackForOptions = track },
                                    showSeparator = idx < topChart.lastIndex,
                                )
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
            onViewArtist = { artist -> onArtistClick?.invoke(artist) },
        )
    }

    if (showSoundCodeScanner) {
        SoundCodeScannerBottomSheet(
            sampleTrack = playbackState.currentTrack ?: state.mostPlayedChart.firstOrNull(),
            onSubmitCode = ::submitQueryOrEchoUri,
            onDismiss = { showSoundCodeScanner = false },
        )
    }

    selectedPodcastShow?.let { show ->
        LaunchedEffect(show.id) { PodcastProgressStore.init(context) }
        val subscribedIds by PodcastProgressStore.subscribedShowIds.collectAsState()
        val isFollowing = show.id in subscribedIds
        val showTracks = remember(show) { show.episodes.map { PodcastCatalog.episodeToTrack(show, it) } }
        EchoSheet(
            onDismiss = { selectedPodcastShow = null },
            title = show.title,
            trailingAction = EchoAction(if (isFollowing) "Following" else "Follow", { PodcastProgressStore.toggleSubscribe(show.id) }),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "${show.host} · ${show.category}",
                    style = Echo.type.subhead,
                    color = Echo.colors.textSecondary,
                    modifier = Modifier.padding(horizontal = s.screenMargin),
                )
                Text(
                    show.description,
                    style = Echo.type.footnote,
                    color = Echo.colors.textSecondary,
                    modifier = Modifier.padding(horizontal = s.screenMargin, vertical = s.s3),
                )
                show.episodes.forEachIndexed { idx, ep ->
                    val mins = (ep.durationMs / 60_000L).coerceAtLeast(1L)
                    EchoRow(
                        title = ep.title,
                        subtitle = "${ep.releaseDate} · ${mins}m",
                        showSeparator = idx < show.episodes.lastIndex,
                        trailing = { Icon(Icons.Filled.PlayArrow, "Play episode", tint = Echo.colors.accent) },
                        onClick = {
                            val t = showTracks.getOrNull(idx) ?: PodcastCatalog.episodeToTrack(show, ep)
                            musicController.playTrack(t, showTracks)
                            selectedPodcastShow = null
                        },
                    )
                }
            }
        }
    }
}
