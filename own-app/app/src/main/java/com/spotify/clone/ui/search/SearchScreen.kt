package com.spotify.clone.ui.search

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.SearchOff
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.data.ArtistImageResolver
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
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoInsets
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoSearchField
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoShelfCard
import com.spotify.clone.core.designsystem.EchoShelfHeader
import com.spotify.clone.core.designsystem.EchoShelfShape
import com.spotify.clone.core.designsystem.EchoTrackRow
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.eyebrow
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.adaptiveContentWidth
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.CategoryCard
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import com.spotify.clone.ui.podcast.PodcastCatalog
import kotlinx.coroutines.withTimeoutOrNull
import com.spotify.clone.ui.podcast.PodcastProgressStore
import com.spotify.clone.ui.podcast.PodcastShow
import com.spotify.clone.ui.shell.FloatingNavDefaults
import java.util.Locale

/**
 * Search (spec 5.3). Embedded tab mode (`showBack = false`) shows a collapsing large title; pushed
 * route mode (`showBack = true`) shows a back button. One list hosts all three states (idle,
 * suggestions, results) so the pinned [EchoSearchField] keeps focus while typing.
 */
@Suppress("UNUSED_PARAMETER")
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
    var filterMenuExpanded by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    fun isEchoLink(rawInput: String): Boolean {
        val raw = rawInput.trim().lowercase()
        return raw.startsWith("echo:") ||
            raw.startsWith("https://hellogravitagency-maker.github.io/echo/") ||
            raw.startsWith("http://hellogravitagency-maker.github.io/echo/") ||
            raw.startsWith("https://echomusic.app/") ||
            raw.startsWith("http://echomusic.app/") ||
            raw.startsWith("https://echo.music/") ||
            raw.startsWith("http://echo.music/")
    }

    fun submitQueryOrEchoUri(rawInput: String) {
        val raw = rawInput.trim()
        if (raw.isBlank()) return
        val knownPrefixes = listOf(
            "https://hellogravitagency-maker.github.io/ECHO/",
            "http://hellogravitagency-maker.github.io/ECHO/",
            "https://echomusic.app/",
            "http://echomusic.app/",
            "https://echo.music/",
            "http://echo.music/",
            "echo://",
            "echo:",
        )
        val matched = knownPrefixes.firstOrNull { raw.startsWith(it, ignoreCase = true) }
        val normalized = if (matched != null) raw.substring(matched.length) else raw
        when {
            normalized.startsWith("artist:", ignoreCase = true) ||
                normalized.startsWith("artist/", ignoreCase = true) -> {
                val rawArtist = normalized.substring(7).substringBefore("?").trim('/', ':').trim()
                val artist = runCatching { Uri.decode(rawArtist) }.getOrDefault(rawArtist).trim()
                if (artist.isNotBlank()) onArtistClick?.invoke(artist)
            }
            normalized.startsWith("playlist:", ignoreCase = true) ||
                normalized.startsWith("playlist/", ignoreCase = true) -> {
                val rawPl = normalized.substring(9).substringBefore("?").trim('/', ':').trim()
                val pl = runCatching { Uri.decode(rawPl) }.getOrDefault(rawPl).trim()
                if (pl.isNotBlank()) onPlaylistClick?.invoke(pl)
            }
            normalized.startsWith("blend:", ignoreCase = true) ||
                normalized.startsWith("blend/", ignoreCase = true) -> {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(raw)).setPackage(context.packageName)
                runCatching { context.startActivity(intent) }.onFailure {
                    Toast.makeText(context, "Could not open Taste Blend link", Toast.LENGTH_SHORT).show()
                }
            }
            isEchoLink(raw) -> {
                val isTrackPrefix = normalized.startsWith("track:", ignoreCase = true) ||
                    normalized.startsWith("track/", ignoreCase = true)
                val rawTrackArg = if (isTrackPrefix) {
                    normalized.substring(6).substringBefore("?").trim('/', ':').trim()
                } else {
                    ""
                }
                val decodedTrackArg = runCatching { Uri.decode(rawTrackArg) }.getOrDefault(rawTrackArg).trim()
                val looksLikeTrackId = decodedTrackArg.startsWith("saavn_", ignoreCase = true) ||
                    decodedTrackArg.startsWith("audius_", ignoreCase = true) ||
                    decodedTrackArg.startsWith("apple_", ignoreCase = true) ||
                    decodedTrackArg.startsWith("jamendo_", ignoreCase = true) ||
                    decodedTrackArg.startsWith("yt_", ignoreCase = true) ||
                    decodedTrackArg.startsWith("sample_", ignoreCase = true) ||
                    decodedTrackArg.startsWith("local_", ignoreCase = true) ||
                    decodedTrackArg.startsWith("echo_", ignoreCase = true)
                if (isTrackPrefix && looksLikeTrackId) {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(raw)).setPackage(context.packageName)
                    runCatching { context.startActivity(intent) }.onFailure {
                        viewModel.dispatch(SearchEvent.ExecuteSearch(decodedTrackArg.replace("_", " ")))
                    }
                } else if (decodedTrackArg.isNotBlank()) {
                    viewModel.dispatch(SearchEvent.ExecuteSearch(decodedTrackArg.replace("_", " ")))
                } else {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(raw)).setPackage(context.packageName)
                    runCatching { context.startActivity(intent) }.onFailure {
                        Toast.makeText(context, "Unsupported Echo link", Toast.LENGTH_SHORT).show()
                    }
                }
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
        } catch (_: Exception) {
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
        }
        SearchResultFilter.SOUNDTRACKS -> baseTracks.filter {
            !it.albumName.equals("Single", ignoreCase = true)
        }
        SearchResultFilter.LYRICS -> state.lyricsMatches.map { it.track }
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
    val artistTrackFallbackMap = remember(state.searchResults, state.localAudioTracks, state.songRecommendations) {
        buildMap<String, String> {
            (state.searchResults + state.localAudioTracks + state.songRecommendations).forEach { track ->
                val art = track.coverArtUrl
                if (art.isNotBlank()) {
                    WorldOnboardingCatalog.extractArtistTokens(track.artistName).forEach { token ->
                        val key = token.trim().lowercase()
                        if (key.isNotEmpty()) putIfAbsent(key, art)
                    }
                }
            }
        }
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
                item(key = "field") {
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
                            onVoiceSearch = ::launchVoiceSearch,
                            focused = showBack,
                        )
                    }
                }

                when (searchMode) {
                    1 -> {
                        val directIsLink = isEchoLink(state.query)
                        item(key = "search_direct") {
                            Box(Modifier.padding(top = s.s2)) {
                                EchoGroupSection {
                                    custom {
                                        EchoRow(
                                            leading = { Icon(Icons.Filled.Search, null, tint = Echo.colors.accent, modifier = Modifier.size(s.iconRowTrailing)) },
                                            title = if (directIsLink) "Open ECHO Link" else "Search \"${state.query.trim()}\"",
                                            subtitle = if (directIsLink) state.query.trim() else "Songs, artists, albums and podcasts",
                                            showSeparator = false,
                                            onClick = {
                                                focusManager.clearFocus()
                                                submitQueryOrEchoUri(state.query)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        if (state.instantArtists.isNotEmpty()) {
                            item(key = "instant_artists_grp") {
                                Column {
                                    EchoShelfHeader("Artists", modifier = sectionTop)
                                    LazyRow(
                                        contentPadding = shelfPadding,
                                        horizontalArrangement = Arrangement.spacedBy(s.shelfCardGap),
                                    ) {
                                        items(state.instantArtists.take(10), key = { "inst_art_$it" }) { artist ->
                                            SearchArtistItem(
                                                artist = artist,
                                                fallbackUrl = artistTrackFallbackMap[artist.trim().lowercase()].orEmpty(),
                                                onClick = {
                                                    focusManager.clearFocus()
                                                    onArtistClick?.invoke(artist)
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (state.songRecommendations.isNotEmpty()) {
                            item(key = "instant_grp") {
                                val topRecs = state.songRecommendations.take(5)
                                Column {
                                    EchoShelfHeader("Top Matches", modifier = sectionTop)
                                    EchoGroupSection {
                                        topRecs.forEachIndexed { idx, track ->
                                            custom {
                                                EchoTrackRow(
                                                    track = track,
                                                    isPlaying = playbackState.currentTrack?.id == track.id,
                                                    onClick = {
                                                        focusManager.clearFocus()
                                                        viewModel.dispatch(SearchEvent.PlayTrack(track, state.songRecommendations))
                                                    },
                                                    onMore = { selectedTrackForOptions = track },
                                                    showSeparator = idx < topRecs.lastIndex,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        val sugList = state.liveSuggestions.take(6)
                        if (sugList.isNotEmpty()) {
                            item(key = "sug_grp") {
                                Column {
                                    EchoShelfHeader("Suggestions", modifier = sectionTop)
                                    EchoGroupSection {
                                        sugList.forEachIndexed { idx, suggestion ->
                                            custom {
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
                                }
                            }
                        }
                    }

                    2 -> {
                        item(key = "tabs") {
                            LazyRow(
                                modifier = Modifier.padding(top = s.s1),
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
                                    message = "Try another keyword or use Voice Search.",
                                    modifier = Modifier.padding(top = s.s7),
                                )
                            }
                        } else {
                            // 1. Featured Top Result Card (All tab)
                            val topHit = tracksToShow.firstOrNull()
                            if (topHit != null && state.selectedTab == SearchTab.ALL) {
                                val badge = state.rankedHits.firstOrNull { it.track.id == topHit.id }
                                    ?.highlightType?.takeIf { it != SearchHighlightType.NONE }?.badgeLabel
                                    ?: if (topHit.releaseYear == "2026") "2026 Release" else "Top Match"
                                val isPlayingTop = playbackState.currentTrack?.id == topHit.id && playbackState.isPlaying
                                item(key = "top_result") {
                                    val c = Echo.colors
                                    Column(
                                        Modifier
                                            .padding(horizontal = s.screenMargin)
                                            .padding(top = s.s4)
                                            .fillMaxWidth()
                                            .clip(Echo.shapes.card)
                                            .background(c.surface)
                                            .border(s.hairline, c.separator, Echo.shapes.card)
                                            .echoPress(
                                                haptic = EchoHapticType.Selection,
                                                onLongClick = { selectedTrackForOptions = topHit },
                                                onClick = { viewModel.dispatch(SearchEvent.PlayTrack(topHit, tracksToShow)) },
                                            )
                                            .padding(s.s4),
                                        verticalArrangement = Arrangement.spacedBy(s.s3),
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                Modifier
                                                    .clip(Echo.shapes.pill)
                                                    .background(c.accentFill)
                                                    .padding(horizontal = s.s2, vertical = 3.dp)
                                            ) {
                                                Text(badge.uppercase(), style = Echo.type.caption2.eyebrow(), color = c.accent)
                                            }
                                            Text("Song", style = Echo.type.caption1, color = c.textTertiary)
                                        }
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(s.s3),
                                        ) {
                                            EchoArtworkImage(
                                                imageUrl = topHit.coverArtUrl,
                                                contentDescription = null,
                                                seedKey = topHit.title,
                                                modifier = Modifier
                                                    .size(72.dp)
                                                    .clip(Echo.shapes.squircle(Echo.radius.r12))
                                                    .border(s.hairline, c.separator, Echo.shapes.squircle(Echo.radius.r12)),
                                                cornerRadius = Echo.radius.r12,
                                            )
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(
                                                    text = topHit.title,
                                                    style = Echo.type.title3,
                                                    color = c.textPrimary,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = buildList {
                                                        add(topHit.artistName.ifBlank { "Unknown Artist" })
                                                        if (topHit.releaseYear.isNotBlank()) add(topHit.releaseYear)
                                                    }.joinToString(" · "),
                                                    style = Echo.type.subhead,
                                                    color = c.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            EchoIconButton(
                                                icon = Icons.Filled.Radio,
                                                contentDescription = "Start radio",
                                                onClick = { viewModel.dispatch(SearchEvent.PlayRadio(topHit)) },
                                                style = EchoIconButtonStyle.Tinted,
                                                tint = c.textPrimary,
                                            )
                                            Box(
                                                Modifier
                                                    .size(44.dp)
                                                    .clip(CircleShape)
                                                    .background(c.accent)
                                                    .echoPress(
                                                        haptic = EchoHapticType.Selection,
                                                        onClickLabel = if (isPlayingTop) "Pause" else "Play",
                                                        onClick = { viewModel.dispatch(SearchEvent.PlayTrack(topHit, tracksToShow)) },
                                                    ),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = if (isPlayingTop) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                    contentDescription = if (isPlayingTop) "Pause" else "Play",
                                                    tint = c.onAccent,
                                                    modifier = Modifier.size(s.iconDefault),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 2. Songs (promoted directly below Top Result for immediate access)
                            if (tracksToShow.isNotEmpty()) {
                                val showPreviewSlice = state.selectedTab == SearchTab.ALL && tracksToShow.size > 5
                                val displayedSongs = if (state.selectedTab == SearchTab.ALL) tracksToShow.take(5) else tracksToShow
                                item(key = "res_songs_hdr") {
                                    EchoShelfHeader(
                                        title = if (state.selectedTab == SearchTab.LOCAL) "Local Audio" else "Songs",
                                        onClick = if (showPreviewSlice) {
                                            { viewModel.dispatch(SearchEvent.TabSelected(SearchTab.TRACKS)) }
                                        } else null,
                                        modifier = sectionTop.animateItem(),
                                    )
                                }
                                item(key = "res_songs_grp") {
                                    EchoGroupSection {
                                        displayedSongs.forEachIndexed { idx, track ->
                                            custom {
                                                EchoTrackRow(
                                                    track = track,
                                                    isPlaying = playbackState.currentTrack?.id == track.id,
                                                    onClick = { viewModel.dispatch(SearchEvent.PlayTrack(track, tracksToShow)) },
                                                    onMore = { selectedTrackForOptions = track },
                                                    showSeparator = idx < displayedSongs.lastIndex,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 3. Artists (grid when Artists tab selected; horizontal shelf on All tab)
                            if (artistsToShow.isNotEmpty()) {
                                if (state.selectedTab == SearchTab.ARTISTS) {
                                    item(key = "res_artists_grid_hdr") {
                                        EchoShelfHeader("Artists", modifier = sectionTop)
                                    }
                                    val artistRows = artistsToShow.chunked(3)
                                    items(artistRows.size, key = { idx -> "art_row_$idx" }) { rowIdx ->
                                        val rowItems = artistRows[rowIdx]
                                        BoxWithConstraints(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = s.screenMargin)
                                                .padding(top = s.s3)
                                        ) {
                                            val tileWidth = ((maxWidth - s.s3 * 2) / 3).coerceAtLeast(72.dp)
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(s.s3),
                                            ) {
                                                rowItems.forEach { artist ->
                                                    SearchArtistItem(
                                                        artist = artist,
                                                        fallbackUrl = artistTrackFallbackMap[artist.trim().lowercase()].orEmpty(),
                                                        width = tileWidth,
                                                        onClick = { onArtistClick?.invoke(artist) },
                                                    )
                                                }
                                                repeat((3 - rowItems.size).coerceAtLeast(0)) {
                                                    Spacer(Modifier.size(tileWidth))
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    item(key = "res_artists") {
                                        Column {
                                            EchoShelfHeader(
                                                title = "Artists",
                                                onClick = if (artistsToShow.size > 3) {
                                                    { viewModel.dispatch(SearchEvent.TabSelected(SearchTab.ARTISTS)) }
                                                } else null,
                                                modifier = sectionTop,
                                            )
                                            LazyRow(contentPadding = shelfPadding, horizontalArrangement = Arrangement.spacedBy(s.shelfCardGap)) {
                                                items(artistsToShow.take(12), key = { "art_$it" }) { artist ->
                                                    SearchArtistItem(
                                                        artist = artist,
                                                        fallbackUrl = artistTrackFallbackMap[artist.trim().lowercase()].orEmpty(),
                                                        onClick = { onArtistClick?.invoke(artist) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 4. Albums & Playlists (2-column grid on Albums/Playlists tabs; shelf on All tab)
                            if (albumsToShow.isNotEmpty()) {
                                if (state.selectedTab == SearchTab.ALBUMS || state.selectedTab == SearchTab.PLAYLISTS) {
                                    item(key = "res_albums_grid_hdr") {
                                        EchoShelfHeader(
                                            if (state.selectedTab == SearchTab.ALBUMS) "Albums" else "Playlists",
                                            modifier = sectionTop,
                                        )
                                    }
                                    val albumRows = albumsToShow.chunked(2)
                                    items(albumRows.size, key = { idx -> "alb_row_$idx" }) { rowIdx ->
                                        val pair = albumRows[rowIdx]
                                        BoxWithConstraints(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = s.screenMargin)
                                                .padding(top = s.s3)
                                        ) {
                                            val cardWidth = ((maxWidth - s.s3) / 2).coerceAtLeast(120.dp)
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(s.s3),
                                            ) {
                                                pair.forEach { album ->
                                                    EchoShelfCard(
                                                        title = album.name,
                                                        subtitle = album.ownerName.ifBlank { "Album" },
                                                        artworkUrl = album.coverArtUrl,
                                                        width = cardWidth,
                                                        onClick = { onPlaylistClick?.invoke(album.id) },
                                                    )
                                                }
                                                if (pair.size == 1) Spacer(Modifier.size(cardWidth))
                                            }
                                        }
                                    }
                                } else {
                                    item(key = "res_albums") {
                                        Column {
                                            EchoShelfHeader(
                                                title = "Albums & Playlists",
                                                onClick = if (albumsToShow.size > 3) {
                                                    { viewModel.dispatch(SearchEvent.TabSelected(SearchTab.ALBUMS)) }
                                                } else null,
                                                modifier = sectionTop,
                                            )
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
                                }
                            }

                            // 5. Podcasts & Shows
                            if (podcastsToShow.isNotEmpty()) {
                                item(key = "res_podcasts_grp") {
                                    Column {
                                        EchoShelfHeader("Podcasts & Shows", modifier = sectionTop)
                                        EchoGroupSection {
                                            podcastsToShow.forEachIndexed { idx, show ->
                                                custom {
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
                                        }
                                    }
                                }
                            }

                            // 6. Lyrics Matches
                            if (state.lyricsMatches.isNotEmpty() && state.selectedTab == SearchTab.ALL) {
                                val hits = state.lyricsMatches.take(3)
                                item(key = "lyrics_matches_grp") {
                                    Column {
                                        EchoShelfHeader("Lyrics Matches", modifier = sectionTop)
                                        EchoGroupSection {
                                            hits.forEachIndexed { idx, hit ->
                                                custom {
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
                                        }
                                    }
                                }
                            }

                            // 7. Related Mixes & Radio
                            if (state.relatedMixes.isNotEmpty() && state.selectedTab == SearchTab.ALL) {
                                item(key = "related_mixes") {
                                    Column {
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
                            }
                        }
                    }

                    else -> {
                        item(key = "quick_tags") {
                            val quickTags = remember(state.recommendedSearchChips) {
                                (state.recommendedSearchChips + listOf("Melodies", "Lo-Fi", "Rock", "Anirudh"))
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                                    .distinctBy { it.lowercase(Locale.ROOT) }
                                    .take(7)
                            }
                            LazyRow(
                                modifier = Modifier.padding(top = s.s2),
                                contentPadding = shelfPadding,
                                horizontalArrangement = Arrangement.spacedBy(s.s2),
                            ) {
                                items(quickTags, key = { it }) { tag ->
                                    EchoChip(tag, false, { viewModel.dispatch(SearchEvent.ExecuteSearch(tag)) })
                                }
                            }
                        }

                        if (state.recentSearches.isNotEmpty()) {
                            item(key = "recent_grp") {
                                val recents = state.recentSearches.take(5)
                                Column {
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
                                    EchoGroupSection {
                                        recents.forEachIndexed { idx, recent ->
                                            custom {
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
                                    }
                                }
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
                                Column {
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
                        }

                        if (state.mostPlayedChart.isNotEmpty()) {
                            item(key = "most_played_grp") {
                                val topChart = state.mostPlayedChart.take(5)
                                Column {
                                    EchoShelfHeader("Most played right now", modifier = sectionTop)
                                    EchoGroupSection {
                                        topChart.forEachIndexed { idx, track ->
                                            custom {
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

    selectedPodcastShow?.let { show ->
        LaunchedEffect(show.id) { PodcastProgressStore.init(context) }
        val subscribedIds by PodcastProgressStore.subscribedShowIds.collectAsState()
        val progressMap by PodcastProgressStore.progressMap.collectAsState()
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
                    val epProgress = progressMap[ep.id]
                    EchoRow(
                        title = ep.title,
                        subtitle = buildString {
                            append("${ep.releaseDate} · ${mins}m")
                            if (epProgress != null && epProgress.fraction > 0.02f) {
                                append(" · ${(epProgress.fraction * 100).toInt()}%")
                            }
                        },
                        showSeparator = idx < show.episodes.lastIndex,
                        trailing = { Icon(Icons.Filled.PlayArrow, "Play episode", tint = Echo.colors.accent) },
                        onClick = {
                            val t = showTracks.getOrNull(idx) ?: PodcastCatalog.episodeToTrack(show, ep)
                            musicController.playTrack(t, showTracks)
                            val resumeMs = if (epProgress != null && !epProgress.isCompleted) epProgress.positionMs else 0L
                            if (resumeMs > 5_000L) musicController.seekTo(resumeMs)
                            selectedPodcastShow = null
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchArtistItem(
    artist: String,
    fallbackUrl: String,
    width: Dp? = null,
    onClick: () -> Unit,
) {
    var portraitUrl by remember(artist, fallbackUrl) {
        mutableStateOf(
            ArtistImageResolver.peekCached(artist)
                ?: WorldOnboardingCatalog.findOnboardingArtist(artist)?.avatarUrl.orEmpty()
        )
    }
    LaunchedEffect(artist, fallbackUrl) {
        if (!ArtistImageResolver.isValidPortraitUrl(portraitUrl)) {
            val resolved = withTimeoutOrNull(3_000L) {
                ArtistImageResolver.resolve(artist, fallbackTrackArt = fallbackUrl)
            }.orEmpty()
            if (resolved.isNotBlank()) portraitUrl = resolved
        }
    }
    EchoShelfCard(
        title = artist,
        subtitle = null,
        artworkUrl = portraitUrl,
        shape = EchoShelfShape.Circle,
        width = width,
        onClick = onClick,
        fallbackArtworkUrl = fallbackUrl,
    )
}
