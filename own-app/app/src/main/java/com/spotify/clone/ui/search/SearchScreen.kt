package com.spotify.clone.ui.search

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.spotify.clone.core.data.SearchHighlightType
import com.spotify.clone.core.data.TrendingRegion
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.designsystem.AppleEmptyState
import com.spotify.clone.core.designsystem.EchoArtistAvatar
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.ExpressiveLoadingIndicator
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.common.ExpressiveGroupRow
import com.spotify.clone.ui.common.ExpressiveGroupTrackRow
import com.spotify.clone.ui.common.ExpressiveSectionLabel
import com.spotify.clone.ui.common.GroupGap
import com.spotify.clone.ui.common.GroupPosition
import com.spotify.clone.ui.common.HeaderActionIcon
import com.spotify.clone.ui.common.adaptiveContentWidth
import com.spotify.clone.ui.common.groupPositionFor
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.common.safeHorizontalContentPadding
import com.spotify.clone.ui.components.CategoryCard
import com.spotify.clone.ui.components.SoundCodeScannerBottomSheet
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.feed.CardTokens
import com.spotify.clone.ui.feed.ShelfSquareCard
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import com.spotify.clone.ui.podcast.PodcastCatalog
import com.spotify.clone.ui.podcast.PodcastProgressStore
import com.spotify.clone.ui.podcast.PodcastShow
import com.spotify.clone.ui.shell.FloatingNavDefaults
import java.util.Locale

/**
 * First-class, effortless Spotify-grade Search experience:
 * - Supports embedded tab mode (`showBack = false`) and pushed route mode (`showBack = true`)
 * - Rounded pill search bar with clear Voice Search, Identify Song, and Scan Code buttons
 * - Idle: Recent Searches, Browse Moods & Genres 2-column grid, Regional Trending & Top 5
 * - Results: Single clean category tab bar (`All`, `Songs`, `Artists`, `Albums`, `Playlists`, `Podcasts`, `Local`)
 *   + compact filter dropdown + Top Result hero card.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val musicController = remember { MusicController.getInstance(context) }
    val playbackState by musicController.playbackState.collectAsState()
    val state by viewModel.uiState.collectAsState()

    var selectedTrackForOptions by remember { mutableStateOf<Track?>(null) }
    var selectedPodcastShow by remember { mutableStateOf<PodcastShow?>(null) }
    var showSoundCodeScanner by remember { mutableStateOf(false) }
    var filterMenuExpanded by remember { mutableStateOf(false) }
    val idleListState = rememberLazyListState()
    val resultsListState = rememberLazyListState()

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

    LaunchedEffect(showBack) {
        if (showBack) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0L) {
            idleListState.animateScrollToItem(0)
            resultsListState.animateScrollToItem(0)
        }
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
            if (!spoken.isNullOrBlank()) {
                viewModel.dispatch(SearchEvent.ExecuteSearch(spoken))
            }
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
        24.dp + LocalMiniPlayerScrollClearance.current + safeDrawingBottomPadding()
    } else {
        16.dp + FloatingNavDefaults.contentBottomPadding()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .adaptiveContentWidth(maxWidth = 860.dp),
        ) {
            // Clean floating Apple-style search header without heavy bottom box border
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    )
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!showBack) {
                    Text(
                        text = "Search",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showBack) {
                        HeaderActionIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                        Spacer(Modifier.width(10.dp))
                    }

                    BasicTextField(
                        value = state.query,
                        onValueChange = { viewModel.dispatch(SearchEvent.QueryChanged(it)) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                submitQueryOrEchoUri(state.query)
                            },
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .focusRequester(focusRequester),
                        decorationBox = { innerTextField ->
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(start = 16.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Filled.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                    if (state.query.isEmpty()) {
                                        Text(
                                            "Songs, artists, podcasts, or lyrics",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    innerTextField()
                                }
                                if (state.query.isNotEmpty()) {
                                    IconButton(
                                        onClick = { viewModel.dispatch(SearchEvent.ClearQuery) },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    IconButton(
                                        onClick = ::launchVoiceSearch,
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(Icons.Filled.Mic, contentDescription = "Voice search", modifier = Modifier.size(19.dp))
                                    }
                                    if (showBack) {
                                        IconButton(
                                            onClick = onOpenRecognition,
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                Icons.Filled.GraphicEq,
                                                contentDescription = "Identify song",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { showSoundCodeScanner = true },
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                Icons.Rounded.QrCodeScanner,
                                                contentDescription = "Scan code",
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        },
                    )
                }
            }

            val searchMode = when {
                state.query.isNotBlank() && state.isShowingSuggestions -> 1
                state.query.isNotBlank() -> 2
                else -> 0
            }

            Crossfade(
                targetState = searchMode,
                animationSpec = tween(180, easing = FastOutSlowInEasing),
                label = "search_mode_crossfade",
                modifier = Modifier
                    .fillMaxSize()
                    .safeHorizontalContentPadding(),
            ) { mode ->
                when (mode) {
                    1 -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
                        verticalArrangement = Arrangement.spacedBy(GroupGap),
                    ) {
                        item(key = "search_direct") {
                            ExpressiveGroupRow(
                                icon = Icons.Filled.Search,
                                title = "Search for \"${state.query.trim()}\"",
                                subtitle = "Songs, podcasts & local files",
                                position = GroupPosition.SINGLE,
                                onClick = {
                                    focusManager.clearFocus()
                                    submitQueryOrEchoUri(state.query)
                                },
                            )
                        }

                        if (state.songRecommendations.isNotEmpty()) {
                            item(key = "instant_hdr") {
                                ExpressiveSectionLabel("Top Matches", Modifier.padding(top = 8.dp))
                            }
                            itemsIndexed(state.songRecommendations, key = { _, t -> "inst_${t.id}" }) { idx, track ->
                                ExpressiveGroupTrackRow(
                                    title = track.title,
                                    subtitle = track.artistName,
                                    position = groupPositionFor(idx, state.songRecommendations.size),
                                    isPlaying = playbackState.currentTrack?.id == track.id,
                                    onClick = {
                                        focusManager.clearFocus()
                                        viewModel.dispatch(SearchEvent.PlayTrack(track, state.songRecommendations))
                                    },
                                    onLongClick = { selectedTrackForOptions = track },
                                    leading = {
                                        EchoArtworkImage(
                                            imageUrl = track.coverArtUrl,
                                            contentDescription = track.title,
                                            modifier = Modifier.size(46.dp),
                                            cornerRadius = 10.dp,
                                        )
                                    },
                                    trailing = {
                                        IconButton(onClick = { selectedTrackForOptions = track }) {
                                            Icon(Icons.Filled.MoreVert, contentDescription = "Options")
                                        }
                                    },
                                )
                            }
                        }

                        val sugList = state.liveSuggestions.take(6)
                        if (sugList.isNotEmpty()) {
                            item(key = "sug_hdr") {
                                ExpressiveSectionLabel("Suggestions", Modifier.padding(top = 8.dp))
                            }
                            itemsIndexed(sugList, key = { _, s -> "sug_$s" }) { idx, suggestion ->
                                ExpressiveGroupRow(
                                    icon = Icons.Filled.Search,
                                    title = suggestion,
                                    position = groupPositionFor(idx, sugList.size),
                                    iconContainer = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    onClick = {
                                        focusManager.clearFocus()
                                        viewModel.dispatch(SearchEvent.SelectSuggestion(suggestion))
                                    },
                                )
                            }
                        }
                    }

                    2 -> Column(modifier = Modifier.fillMaxSize()) {
                        // Single clean horizontal category bar + compact Filter pill
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SearchTab.entries.forEach { tab ->
                                val selected = state.selectedTab == tab
                                Surface(
                                    onClick = { viewModel.dispatch(SearchEvent.TabSelected(tab)) },
                                    shape = CircleShape,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Text(
                                        text = tab.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                    )
                                }
                            }
                            if (state.selectedTab == SearchTab.ALL || state.selectedTab == SearchTab.TRACKS) {
                                Box {
                                    Surface(
                                        onClick = { filterMenuExpanded = true },
                                        shape = CircleShape,
                                        color = if (state.resultFilter != SearchResultFilter.ALL) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                Icons.Rounded.FilterList,
                                                contentDescription = "Filter results",
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Text(
                                                text = if (state.resultFilter == SearchResultFilter.ALL) "Filter" else state.resultFilter.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Medium,
                                            )
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = filterMenuExpanded,
                                        onDismissRequest = { filterMenuExpanded = false },
                                        shape = RoundedCornerShape(18.dp),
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

                        when {
                            state.isSearching -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                ExpressiveLoadingIndicator(size = 48.dp)
                            }
                            tracksToShow.isEmpty() && albumsToShow.isEmpty() && artistsToShow.isEmpty() && podcastsToShow.isEmpty() -> Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                AppleEmptyState(
                                    icon = Icons.Outlined.SearchOff,
                                    title = "No results for \"${state.query.trim()}\"",
                                    subtitle = "Try another keyword, use Voice Search, or tap Identify Song.",
                                )
                            }
                            else -> LazyColumn(
                                state = resultsListState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomPadding),
                                verticalArrangement = Arrangement.spacedBy(GroupGap),
                            ) {
                                val topHit = tracksToShow.firstOrNull()
                                val topRankedMeta = state.rankedHits.firstOrNull { it.track.id == topHit?.id }
                                if (topHit != null && state.selectedTab == SearchTab.ALL) {
                                    item(key = "top_result") {
                                        ExpressiveSectionLabel("Top Result")
                                        Spacer(Modifier.height(6.dp))
                                        val heroGradient = Brush.linearGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                                            ),
                                        )
                                        Surface(
                                            onClick = { viewModel.dispatch(SearchEvent.PlayTrack(topHit, tracksToShow)) },
                                            shape = RoundedCornerShape(24.dp),
                                            color = Color.Transparent,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(24.dp))
                                                .background(heroGradient),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(16.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                EchoArtworkImage(
                                                    imageUrl = topHit.coverArtUrl,
                                                    contentDescription = topHit.title,
                                                    modifier = Modifier.size(72.dp),
                                                    cornerRadius = 14.dp,
                                                )
                                                Spacer(Modifier.width(14.dp))
                                                Column(Modifier.weight(1f)) {
                                                    val badge = topRankedMeta?.highlightType?.takeIf { it != SearchHighlightType.NONE }?.badgeLabel
                                                        ?: if (topHit.releaseYear == "2026") "2026 RELEASE" else "TOP MATCH"
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.primary,
                                                    ) {
                                                        Text(
                                                            text = badge,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onPrimary,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                        )
                                                    }
                                                    Spacer(Modifier.height(5.dp))
                                                    Text(
                                                        topHit.title,
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    val metaYear = if (topHit.releaseYear.isNotBlank()) " • ${topHit.releaseYear}" else ""
                                                    Text(
                                                        "Song • ${topHit.artistName}$metaYear",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                IconButton(onClick = { viewModel.dispatch(SearchEvent.PlayRadio(topHit)) }) {
                                                    Icon(Icons.Filled.Radio, contentDescription = "Start Radio", tint = MaterialTheme.colorScheme.primary)
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .size(44.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = MaterialTheme.colorScheme.onPrimary)
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                    }
                                }

                                if (podcastsToShow.isNotEmpty()) {
                                    item(key = "res_podcasts_hdr") {
                                        ExpressiveSectionLabel("Podcasts & Shows", Modifier.padding(top = 4.dp))
                                    }
                                    items(podcastsToShow, key = { "pod_${it.id}" }) { show ->
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(EchoRadius.lg))
                                                .clickable {
                                                    if (onOpenPodcastShow != null) {
                                                        onOpenPodcastShow.invoke(show.id)
                                                    } else {
                                                        selectedPodcastShow = show
                                                    }
                                                },
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            shape = RoundedCornerShape(EchoRadius.lg),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                AsyncImage(
                                                    model = show.coverUrl,
                                                    contentDescription = show.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(54.dp)
                                                        .clip(RoundedCornerShape(12.dp)),
                                                )
                                                Spacer(Modifier.width(12.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        text = show.title,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = "${show.host} • ${show.category} • ${show.episodes.size} episodes",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.Rounded.Podcasts,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                if (state.lyricsMatches.isNotEmpty() && state.selectedTab == SearchTab.ALL) {
                                    item(key = "lyrics_matches_hdr") {
                                        ExpressiveSectionLabel("Lyrics Matches")
                                    }
                                    itemsIndexed(state.lyricsMatches.take(3), key = { _, h -> "lyr_${h.track.id}" }) { idx, hit ->
                                        ExpressiveGroupTrackRow(
                                            title = hit.track.title,
                                            subtitle = hit.lyricsSnippet ?: hit.track.artistName,
                                            position = groupPositionFor(idx, minOf(3, state.lyricsMatches.size)),
                                            isPlaying = playbackState.currentTrack?.id == hit.track.id,
                                            onClick = { viewModel.dispatch(SearchEvent.PlayTrack(hit.track, state.lyricsMatches.map { it.track })) },
                                            onLongClick = { selectedTrackForOptions = hit.track },
                                            leading = {
                                                EchoArtworkImage(
                                                    imageUrl = hit.track.coverArtUrl,
                                                    contentDescription = hit.track.title,
                                                    modifier = Modifier.size(44.dp),
                                                    cornerRadius = 10.dp,
                                                )
                                            },
                                        )
                                    }
                                }

                                if (state.relatedMixes.isNotEmpty() && state.selectedTab == SearchTab.ALL) {
                                    item(key = "related_mixes") {
                                        ExpressiveSectionLabel("Related Mixes & Radio")
                                        LazyRow(
                                            contentPadding = PaddingValues(vertical = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(CardTokens.cardGap),
                                        ) {
                                            items(state.relatedMixes, key = { "rmix_${it.playlist.id}" }) { mix ->
                                                ShelfSquareCard(
                                                    title = mix.playlist.name,
                                                    infoLine = mix.playlist.ownerName,
                                                    artworkUrl = mix.playlist.coverArtUrl,
                                                    badgeText = "MIX",
                                                    onClick = { onPlaylistClick?.invoke(mix.playlist.id) },
                                                )
                                            }
                                        }
                                    }
                                }

                                if (state.relatedQueries.isNotEmpty() && state.selectedTab == SearchTab.ALL) {
                                    item(key = "related_queries") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState())
                                                .padding(vertical = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            state.relatedQueries.forEach { rq ->
                                                Surface(
                                                    onClick = { viewModel.dispatch(SearchEvent.ExecuteSearch(rq)) },
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                                ) {
                                                    Text(
                                                        text = rq,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                if (artistsToShow.isNotEmpty()) {
                                    item(key = "res_artists") {
                                        ExpressiveSectionLabel("Artists")
                                        LazyRow(
                                            contentPadding = PaddingValues(vertical = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            items(artistsToShow.take(12), key = { "art_$it" }) { artist ->
                                                val knownAvatar = remember(artist) {
                                                    WorldOnboardingCatalog.findOnboardingArtist(artist)?.avatarUrl.orEmpty()
                                                }
                                                Surface(
                                                    onClick = { onArtistClick?.invoke(artist) },
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        EchoArtistAvatar(name = artist, avatarUrl = knownAvatar, size = 30.dp)
                                                        Spacer(Modifier.width(10.dp))
                                                        Text(artist, style = MaterialTheme.typography.labelLarge)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (albumsToShow.isNotEmpty()) {
                                    item(key = "res_albums") {
                                        ExpressiveSectionLabel("Albums & Playlists")
                                        LazyRow(
                                            contentPadding = PaddingValues(vertical = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(CardTokens.cardGap),
                                        ) {
                                            items(albumsToShow, key = { "alb_${it.id}" }) { album ->
                                                ShelfSquareCard(
                                                    title = album.name,
                                                    infoLine = album.ownerName.ifBlank { "Album" },
                                                    artworkUrl = album.coverArtUrl,
                                                    onClick = { onPlaylistClick?.invoke(album.id) },
                                                )
                                            }
                                        }
                                    }
                                }

                                if (tracksToShow.isNotEmpty()) {
                                    item(key = "res_songs_hdr") {
                                        ExpressiveSectionLabel(
                                            if (state.selectedTab == SearchTab.LOCAL) "Local Audio" else "Songs",
                                            Modifier.padding(top = 6.dp),
                                        )
                                    }
                                    itemsIndexed(tracksToShow, key = { _, t -> "res_${t.id}" }) { idx, track ->
                                        val isPlaying = playbackState.currentTrack?.id == track.id
                                        ExpressiveGroupTrackRow(
                                            title = track.title,
                                            subtitle = track.artistName,
                                            position = groupPositionFor(idx, tracksToShow.size),
                                            isPlaying = isPlaying,
                                            onClick = { viewModel.dispatch(SearchEvent.PlayTrack(track, tracksToShow)) },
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
                                                    Icon(Icons.Filled.MoreVert, contentDescription = "Options")
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    else -> LazyColumn(
                        state = idleListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
                        verticalArrangement = Arrangement.spacedBy(GroupGap),
                    ) {
                        // Clear beginner-friendly action pills: Voice Search, Identify Song, Scan Code
                        item(key = "search_tools") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(bottom = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                SearchToolPill(
                                    icon = Icons.Filled.Mic,
                                    label = "Voice",
                                    onClick = ::launchVoiceSearch,
                                )
                                SearchToolPill(
                                    icon = Icons.Filled.GraphicEq,
                                    label = "Identify Song",
                                    highlighted = true,
                                    onClick = onOpenRecognition,
                                )
                                SearchToolPill(
                                    icon = Icons.Rounded.QrCodeScanner,
                                    label = "Scan Code",
                                    onClick = { showSoundCodeScanner = true },
                                )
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
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                quickTags.forEachIndexed { idx, tag ->
                                    Surface(
                                        onClick = { viewModel.dispatch(SearchEvent.ExecuteSearch(tag)) },
                                        shape = CircleShape,
                                        color = if (idx % 2 == 0) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                                    ) {
                                        Text(
                                            text = tag,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (idx % 2 == 0) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                        )
                                    }
                                }
                            }
                        }

                        if (state.recentSearches.isNotEmpty()) {
                            item(key = "recent_hdr") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ExpressiveSectionLabel("Recent Searches", Modifier.weight(1f))
                                    TextButton(onClick = { viewModel.dispatch(SearchEvent.ClearRecentSearches) }) {
                                        Text("Clear")
                                    }
                                }
                            }
                            val recents = state.recentSearches.take(5)
                            itemsIndexed(recents, key = { _, r -> "rec_$r" }) { idx, recent ->
                                ExpressiveGroupRow(
                                    icon = Icons.Filled.History,
                                    title = recent,
                                    position = groupPositionFor(idx, recents.size),
                                    iconContainer = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    onClick = { viewModel.dispatch(SearchEvent.ExecuteSearch(recent)) },
                                    trailing = {
                                        IconButton(onClick = { viewModel.dispatch(SearchEvent.RemoveRecentSearch(recent)) }) {
                                            Icon(Icons.Filled.Close, contentDescription = "Remove", modifier = Modifier.size(18.dp))
                                        }
                                    },
                                )
                            }
                            item(key = "recent_sp") { Spacer(Modifier.height(6.dp)) }
                        }

                        item(key = "browse_hdr") {
                            ExpressiveSectionLabel("Browse Moods & Genres")
                            Spacer(Modifier.height(6.dp))
                        }

                        val categoryRows = state.categories.chunked(2)
                        items(
                            count = categoryRows.size,
                            key = { idx -> categoryRows[idx].joinToString("_") { it.id } },
                        ) { rowIndex ->
                            val pair = categoryRows[rowIndex]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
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

                        // Trending Near You Region Picker + Live Regional Trending Carousel
                        if (state.trendingRegionTracks.isNotEmpty()) {
                            item(key = "trending_near_you") {
                                Column(Modifier.padding(top = 8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Filled.TrendingUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                        ExpressiveSectionLabel("Trending • ${state.selectedRegion.label}")
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        TrendingRegion.entries.forEach { region ->
                                            FilterChip(
                                                selected = state.selectedRegion == region,
                                                onClick = { viewModel.dispatch(SearchEvent.RegionSelected(region)) },
                                                label = { Text(region.label, fontSize = 11.5.sp) },
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(CardTokens.cardGap),
                                    ) {
                                        items(state.trendingRegionTracks.take(10), key = { "tr_${it.id}" }) { tr ->
                                            ShelfSquareCard(
                                                title = tr.title,
                                                infoLine = tr.artistName,
                                                artworkUrl = tr.coverArtUrl,
                                                badgeText = tr.badgeLabel,
                                                cardWidth = 128.dp,
                                                onClick = { viewModel.dispatch(SearchEvent.PlayTrack(tr, state.trendingRegionTracks)) },
                                                onLongClick = { selectedTrackForOptions = tr },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Most Played Right Now Chart
                        if (state.mostPlayedChart.isNotEmpty()) {
                            item(key = "most_played_hdr") {
                                ExpressiveSectionLabel("Most Played Right Now", Modifier.padding(top = 8.dp))
                            }
                            val topChart = state.mostPlayedChart.take(5)
                            itemsIndexed(topChart, key = { _, t -> "mp_${t.id}" }) { idx, track ->
                                ExpressiveGroupTrackRow(
                                    title = track.title,
                                    subtitle = track.artistName,
                                    position = groupPositionFor(idx, topChart.size),
                                    isPlaying = playbackState.currentTrack?.id == track.id,
                                    onClick = { viewModel.dispatch(SearchEvent.PlayTrack(track, state.mostPlayedChart)) },
                                    onLongClick = { selectedTrackForOptions = track },
                                    leading = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = String.format(Locale.US, "%02d", idx + 1),
                                                style = MaterialTheme.typography.labelLarge.tabularFigures(),
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (idx < 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.width(24.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            EchoArtworkImage(
                                                imageUrl = track.coverArtUrl,
                                                contentDescription = track.title,
                                                modifier = Modifier.size(44.dp),
                                                cornerRadius = 10.dp,
                                            )
                                        }
                                    },
                                    trailing = {
                                        IconButton(onClick = { selectedTrackForOptions = track }) {
                                            Icon(Icons.Filled.MoreVert, contentDescription = "Options")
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
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { selectedPodcastShow = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = EchoRadius.xl, topEnd = EchoRadius.xl),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(
                        model = show.coverUrl,
                        contentDescription = show.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(14.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(show.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("${show.host} • ${show.category}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { PodcastProgressStore.toggleSubscribe(show.id) }) {
                        Text(if (isFollowing) "Following" else "Follow")
                    }
                }
                Text(show.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val showTracks = remember(show) { show.episodes.map { PodcastCatalog.episodeToTrack(show, it) } }
                show.episodes.forEachIndexed { idx, ep ->
                    val mins = (ep.durationMs / 60_000L).coerceAtLeast(1L)
                    Surface(
                        onClick = {
                            val t = showTracks.getOrNull(idx) ?: PodcastCatalog.episodeToTrack(show, ep)
                            musicController.playTrack(t, showTracks)
                            selectedPodcastShow = null
                        },
                        shape = RoundedCornerShape(EchoRadius.md),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(ep.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("${ep.releaseDate} • ${mins}m", style = MaterialTheme.typography.labelSmall.tabularFigures(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Play episode", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchToolPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
