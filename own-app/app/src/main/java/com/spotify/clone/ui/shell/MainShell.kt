package com.spotify.clone.ui.shell

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.designsystem.EchoFilterChip
import com.spotify.clone.core.designsystem.EchoProfileButton
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.profile.PrismAvatarOption
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.TasteBlendEngine
import com.spotify.clone.core.recommendation.TasteMatchResult
import com.spotify.clone.core.settings.NavBarStyle
import com.spotify.clone.ui.common.AmbientAnimationsGate
import com.spotify.clone.ui.common.ExpressiveGroup
import com.spotify.clone.ui.common.ExpressiveGroupRow
import com.spotify.clone.ui.common.PredictiveBackScreen
import com.spotify.clone.ui.components.TasteBlendBottomSheet
import com.spotify.clone.ui.home.HomeEvent
import com.spotify.clone.ui.home.HomeScreen
import com.spotify.clone.ui.home.HomeViewModel
import com.spotify.clone.ui.library.LibraryEvent
import com.spotify.clone.ui.library.LibraryScreen
import com.spotify.clone.ui.library.LibraryViewModel
import com.spotify.clone.ui.player.LocalBottomNavSlot
import com.spotify.clone.ui.player.LocalChromeCollapse
import com.spotify.clone.ui.player.LocalMusicController
import com.spotify.clone.ui.player.collapsedNavPill
import com.spotify.clone.ui.player.collapsingNavBar
import com.spotify.clone.ui.search.SearchScreen
import com.spotify.clone.ui.search.SearchViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Apple-style 3-tab MainShell:
 * HorizontalPager over [Home, Search, Library] with lazy tab hydration,
 * floating Liquid Glass pill + detached '+' Create button, unified Create Sheet,
 * and plain-language Profile & Shortcuts sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShell(
    homeViewModel: HomeViewModel,
    libraryViewModel: LibraryViewModel,
    requestedTabIndex: Int? = null,
    onRequestedTabConsumed: () -> Unit = {},
    isCurrent: () -> Boolean,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenDiscover: () -> Unit,
    onOpenGenerator: () -> Unit,
    onOpenGenres: () -> Unit,
    onOpenRecognition: () -> Unit,
    onOpenJam: () -> Unit,
    onOpenStatsDetail: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onNavigateToRoute: (String) -> Unit,
    onReturnToHome: () -> Boolean,
    searchViewModel: SearchViewModel = viewModel(),
) {
    val context = LocalContext.current
    val tabs = MainTab.entries
    val pagerState = rememberPagerState(pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val musicController = LocalMusicController.current

    var selectedTabIndex by remember { mutableIntStateOf(pagerState.currentPage) }
    var homeScrollTrigger by remember { mutableLongStateOf(0L) }
    var searchScrollTrigger by remember { mutableLongStateOf(0L) }
    var libraryScrollTrigger by remember { mutableLongStateOf(0L) }

    LaunchedEffect(requestedTabIndex) {
        val target = requestedTabIndex ?: return@LaunchedEffect
        if (target in tabs.indices) {
            selectedTabIndex = target
            pagerState.scrollToPage(target)
        }
        onRequestedTabConsumed()
    }

    LaunchedEffect(pagerState.settledPage, pagerState.isScrollInProgress) {
        if (!pagerState.isScrollInProgress && selectedTabIndex != pagerState.settledPage) {
            selectedTabIndex = pagerState.settledPage
        }
    }

    var showProfileShortcuts by remember { mutableStateOf(false) }
    var showCreateSheet by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showNewAlbumDialog by remember { mutableStateOf(false) }
    var newAlbumName by remember { mutableStateOf("") }
    var newAlbumGenre by remember { mutableStateOf(MusicGenre.ALL) }
    var showBlendSheet by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showCustomTimerDialog by remember { mutableStateOf(false) }
    var customDurationText by remember { mutableStateOf("") }

    val chromeCollapse = LocalChromeCollapse.current
    LaunchedEffect(chromeCollapse, pagerState.settledPage) {
        chromeCollapse?.expand()
    }

    val homeIndex = tabs.indexOf(MainTab.HOME)
    val searchIndex = tabs.indexOf(MainTab.SEARCH)
    val libraryIndex = tabs.indexOf(MainTab.LIBRARY)

    Box(Modifier.fillMaxSize()) {
        var composeAllTabs by remember { mutableStateOf(false) }
        val allTabs = composeAllTabs || selectedTabIndex != homeIndex || pagerState.isScrollInProgress
        if (allTabs) LaunchedEffect(Unit) { composeAllTabs = true }

        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = if (allTabs) tabs.size - 1 else 0,
            modifier = Modifier
                .fillMaxSize()
                .then(if (chromeCollapse != null) Modifier.nestedScroll(chromeCollapse.connection) else Modifier),
        ) { page ->
            val isPageCurrent by remember(page) { derivedStateOf { page == pagerState.currentPage } }
            val pageShown by remember(page) {
                derivedStateOf { page == pagerState.currentPage || pagerState.isScrollInProgress }
            }
            AmbientAnimationsGate(visible = { pageShown }) {
                PredictiveBackScreen(
                    enabled = isPageCurrent && tabs[page] != MainTab.HOME,
                    onBack = { scope.launch { pagerState.animateScrollToPage(homeIndex) } },
                ) {
                    when (tabs[page]) {
                        MainTab.HOME -> HomeScreen(
                            viewModel = homeViewModel,
                            onPlaylistClick = onOpenPlaylist,
                            onArtistClick = onOpenArtist,
                            onSettingsClick = { showProfileShortcuts = true },
                            onOpenSearch = {
                                selectedTabIndex = searchIndex
                                scope.launch { pagerState.animateScrollToPage(searchIndex) }
                            },
                            onOpenDiscover = onOpenDiscover,
                            onNavigateToRoute = onNavigateToRoute,
                            scrollToTopTrigger = homeScrollTrigger,
                            onOpenStats = onOpenStatsDetail,
                            onOpenSettings = onOpenSettings,
                        )
                        MainTab.SEARCH -> SearchScreen(
                            viewModel = searchViewModel,
                            onBack = { scope.launch { pagerState.animateScrollToPage(homeIndex) } },
                            onArtistClick = onOpenArtist,
                            onPlaylistClick = onOpenPlaylist,
                            onOpenRecognition = onOpenRecognition,
                            scrollToTopTrigger = searchScrollTrigger,
                            showBack = false,
                            isActiveTab = isPageCurrent,
                        )
                        MainTab.LIBRARY -> LibraryScreen(
                            viewModel = libraryViewModel,
                            onPlaylistClick = onOpenPlaylist,
                            onSettingsClick = onOpenSettings,
                            onArtistClick = onOpenArtist,
                            onOpenGenerator = onOpenGenerator,
                            scrollToTopTrigger = libraryScrollTrigger,
                        )
                    }
                }
            }
        }

        val bottomNavSlot = LocalBottomNavSlot.current
        val currentSelectedIndex by rememberUpdatedState(selectedTabIndex)
        val currentIsCurrent by rememberUpdatedState(isCurrent)

        val onSelectTab by rememberUpdatedState { index: Int ->
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            when (tabs[index]) {
                MainTab.HOME -> {
                    val returnedFromDetail = onReturnToHome()
                    if (returnedFromDetail || pagerState.currentPage != homeIndex) {
                        selectedTabIndex = homeIndex
                        scope.launch { pagerState.animateScrollToPage(homeIndex) }
                    } else {
                        homeScrollTrigger = System.currentTimeMillis()
                        homeViewModel.dispatch(HomeEvent.Refresh)
                    }
                }
                MainTab.SEARCH -> {
                    if (selectedTabIndex == searchIndex) {
                        searchScrollTrigger = System.currentTimeMillis()
                    } else {
                        selectedTabIndex = searchIndex
                        scope.launch { pagerState.animateScrollToPage(searchIndex) }
                    }
                }
                MainTab.LIBRARY -> {
                    if (selectedTabIndex == libraryIndex) {
                        libraryScrollTrigger = System.currentTimeMillis()
                    } else {
                        selectedTabIndex = libraryIndex
                        scope.launch { pagerState.animateScrollToPage(libraryIndex) }
                    }
                }
            }
            Unit
        }

        DisposableEffect(tabs) {
            bottomNavSlot.value = { navBarStyle ->
                if (navBarStyle != NavBarStyle.HIDDEN) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .layout { measurable, constraints ->
                                val placeable = measurable.measure(constraints)
                                layout(placeable.width, placeable.height) {
                                    if (currentIsCurrent()) placeable.place(0, 0)
                                }
                            },
                    ) {
                        val collapse = LocalChromeCollapse.current
                        val collapseProgress = collapse?.progress ?: { 0f }
                        val edgeBg = MaterialTheme.colorScheme.background
                        // Apple-style bottom scroll-edge feathering so scrolled text softens behind floating chrome
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(104.dp)
                                .graphicsLayer {
                                    alpha = (1f - collapseProgress() * 0.7f).coerceIn(0f, 1f)
                                }
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Transparent,
                                            edgeBg.copy(alpha = 0.62f),
                                            edgeBg.copy(alpha = 0.92f),
                                        ),
                                    ),
                                ),
                        )
                        val barModifier = Modifier
                            .align(Alignment.BottomCenter)
                            .collapsingNavBar(collapseProgress)
                        val pillModifier = Modifier
                            .align(Alignment.BottomStart)
                            .collapsedNavPill(collapseProgress)
                        val expand = { collapse?.expand(); Unit }

                        FloatingNavBar(
                            tabs = tabs,
                            selectedIndex = currentSelectedIndex,
                            onSelect = onSelectTab,
                            navBarStyle = navBarStyle,
                            onOpenCreate = { showCreateSheet = true },
                            modifier = barModifier,
                        )
                        FloatingNavPill(
                            tab = tabs[currentSelectedIndex],
                            onClick = expand,
                            modifier = pillModifier,
                        )
                    }
                }
            }
            onDispose { bottomNavSlot.value = { _ -> } }
        }
    }

    // Unified '+' Create Sheet
    if (showCreateSheet) {
        val createSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showCreateSheet = false },
            sheetState = createSheetState,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "Create",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Start a playlist, custom mix, or group session",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { showCreateSheet = false }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }

                ExpressiveGroup(rowCount = 5) { index, pos ->
                    when (index) {
                        0 -> ExpressiveGroupRow(
                            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            title = "New Playlist",
                            subtitle = "Build a collection with your favorite songs",
                            position = pos,
                            iconContainer = MaterialTheme.colorScheme.primaryContainer,
                            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                            onClick = {
                                showCreateSheet = false
                                newPlaylistName = ""
                                showNewPlaylistDialog = true
                            },
                        )
                        1 -> ExpressiveGroupRow(
                            icon = Icons.Rounded.Album,
                            title = "Add Album",
                            subtitle = "Create a genre-synced album from your songs",
                            position = pos,
                            iconContainer = MaterialTheme.colorScheme.secondaryContainer,
                            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                            onClick = {
                                showCreateSheet = false
                                newAlbumName = ""
                                newAlbumGenre = MusicGenre.ALL
                                showNewAlbumDialog = true
                            },
                        )
                        2 -> ExpressiveGroupRow(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "Auto Mix & Albums",
                            subtitle = "Instantly generates synced mixes & albums for you",
                            position = pos,
                            iconContainer = MaterialTheme.colorScheme.tertiaryContainer,
                            iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                            onClick = {
                                showCreateSheet = false
                                onOpenGenerator()
                            },
                        )
                        3 -> ExpressiveGroupRow(
                            icon = Icons.Rounded.Group,
                            title = "Taste Blend",
                            subtitle = "Combine your music taste with a friend",
                            position = pos,
                            iconContainer = MaterialTheme.colorScheme.secondaryContainer,
                            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                            onClick = {
                                showCreateSheet = false
                                showBlendSheet = true
                            },
                        )
                        else -> ExpressiveGroupRow(
                            icon = Icons.Rounded.GraphicEq,
                            title = "Listen Together (Jam)",
                            subtitle = "Play music in sync with friends nearby or online",
                            position = pos,
                            iconContainer = MaterialTheme.colorScheme.surfaceContainerHighest,
                            iconTint = MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                showCreateSheet = false
                                onOpenJam()
                            },
                        )
                    }
                }
            }
        }
    }

    // Inline New Playlist Dialog from '+' Create
    if (showNewPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            title = { Text("New Playlist") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text("Playlist name") },
                    placeholder = { Text("Late Night Favorites") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newPlaylistName.isNotBlank(),
                    onClick = {
                        val trimmed = newPlaylistName.trim()
                        if (trimmed.isNotEmpty()) {
                            libraryViewModel.dispatch(LibraryEvent.CreatePlaylist(trimmed))
                            showNewPlaylistDialog = false
                            selectedTabIndex = libraryIndex
                            scope.launch { pagerState.animateScrollToPage(libraryIndex) }
                            Toast.makeText(context, "Created \"$trimmed\"", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) { Text("Cancel") }
            },
        )
    }

    // Inline Add Album Dialog from '+' Create
    if (showNewAlbumDialog) {
        val quickGenres = remember {
            listOf(
                MusicGenre.ALL,
                MusicGenre.TOL_TELUGU,
                MusicGenre.MELODIES,
                MusicGenre.BOLLYWOOD,
                MusicGenre.GLOBAL_POP,
                MusicGenre.LO_FI,
                MusicGenre.HIP_HOP,
            )
        }
        AlertDialog(
            onDismissRequest = { showNewAlbumDialog = false },
            title = { Text("Add Album") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Songs inside every album follow your chosen genre & smooth flow sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = newAlbumName,
                        onValueChange = { newAlbumName = it },
                        label = { Text("Album name") },
                        placeholder = { Text("Evening Soundtracks") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        quickGenres.forEach { genre ->
                            EchoFilterChip(
                                text = if (genre == MusicGenre.ALL) "Auto Genre" else genre.shortLabel,
                                isSelected = newAlbumGenre == genre,
                                onClick = { newAlbumGenre = genre },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newAlbumName.isNotBlank(),
                    onClick = {
                        val trimmed = newAlbumName.trim()
                        if (trimmed.isNotEmpty()) {
                            libraryViewModel.dispatch(LibraryEvent.CreateAlbum(trimmed, newAlbumGenre))
                            libraryViewModel.dispatch(LibraryEvent.SelectFilter("Albums"))
                            showNewAlbumDialog = false
                            selectedTabIndex = libraryIndex
                            scope.launch { pagerState.animateScrollToPage(libraryIndex) }
                            Toast.makeText(context, "Added album \"$trimmed\"", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) { Text("Add Album") }
            },
            dismissButton = {
                TextButton(onClick = { showNewAlbumDialog = false }) { Text("Cancel") }
            },
        )
    }

    // Inline Taste Blend Sheet from '+' Create
    if (showBlendSheet) {
        val repository = remember(context) { AudioRepository(context) }
        var favoriteTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
        var recentTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
        var catalogPool by remember { mutableStateOf<List<Track>>(emptyList()) }
        var activeBlend by remember { mutableStateOf<TasteMatchResult?>(null) }

        LaunchedEffect(Unit) {
            favoriteTracks = runCatching { repository.getFavoriteTracks().first() }.getOrDefault(emptyList())
            recentTracks = runCatching { repository.getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
            val fresh = runCatching { repository.getBestNewSongs() }.getOrDefault(emptyList()).take(15)
            val top = runCatching { repository.getMostPlayedChart(limit = 15) }.getOrDefault(emptyList())
            catalogPool = (fresh + top + favoriteTracks + recentTracks).distinctBy { it.id }
            val defaultPreset = TasteBlendEngine.partnerPresets.firstOrNull()
            if (defaultPreset != null && catalogPool.isNotEmpty()) {
                activeBlend = TasteBlendEngine.computeBlend(
                    partnerName = defaultPreset.name,
                    partnerVector = defaultPreset.tasteVector,
                    favorites = favoriteTracks,
                    recentlyPlayed = recentTracks,
                    catalogPool = catalogPool,
                )
            }
        }

        val tasteCode = remember(favoriteTracks, recentTracks) {
            TasteBlendEngine.exportUserTasteCode(favoriteTracks, recentTracks)
        }
        TasteBlendBottomSheet(
            userTasteCode = tasteCode,
            activeResult = activeBlend,
            onSelectPreset = { partnerName, vector ->
                activeBlend = TasteBlendEngine.computeBlend(
                    partnerName = partnerName,
                    partnerVector = vector,
                    favorites = favoriteTracks,
                    recentlyPlayed = recentTracks,
                    catalogPool = catalogPool,
                )
            },
            onApplyCustomCode = { rawCode ->
                val parsed = TasteBlendEngine.parseTasteCode(rawCode)
                if (parsed == null) {
                    Toast.makeText(context, "Invalid Blend code", Toast.LENGTH_SHORT).show()
                } else {
                    activeBlend = TasteBlendEngine.computeBlend(
                        partnerName = "Friend Match",
                        partnerVector = parsed,
                        favorites = favoriteTracks,
                        recentlyPlayed = recentTracks,
                        catalogPool = catalogPool,
                    )
                }
            },
            onPlayBlend = { playlist ->
                if (playlist.tracks.isNotEmpty()) {
                    musicController.playTrack(playlist.tracks.first(), playlist.tracks)
                    showBlendSheet = false
                }
            },
            onDismiss = { showBlendSheet = false },
        )
    }

    // Profile & Shortcuts Sheet (replaces legacy Quick Actions)
    if (showProfileShortcuts) {
        val userName by UserProfileManager.userName.collectAsState()
        val avatarId by UserProfileManager.avatarId.collectAsState()
        val activeAvatar = PrismAvatarOption.fromId(avatarId)
        val initial = remember(userName) {
            userName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "E"
        }

        val profileSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showProfileShortcuts = false },
            sheetState = profileSheetState,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    EchoProfileButton(
                        initial = initial,
                        gradientColors = listOf(activeAvatar.startColor, activeAvatar.endColor),
                        onClick = {
                            showProfileShortcuts = false
                            onOpenSettings()
                        },
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = userName.ifBlank { "Listener" },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Profile, Sound Capsule & shortcuts",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { showProfileShortcuts = false }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }

                ExpressiveGroup(rowCount = 5) { index, pos ->
                    when (index) {
                        0 -> ExpressiveGroupRow(
                            icon = Icons.Rounded.BarChart,
                            title = "Your Sound Capsule",
                            subtitle = "Listening time, top artists & streaks",
                            position = pos,
                            iconContainer = MaterialTheme.colorScheme.primaryContainer,
                            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                            onClick = {
                                showProfileShortcuts = false
                                onOpenStatsDetail()
                            },
                        )
                        1 -> ExpressiveGroupRow(
                            icon = Icons.Rounded.Explore,
                            title = "Discover & Podcasts",
                            subtitle = "Curated mixes, moods, genres & shows",
                            position = pos,
                            iconContainer = MaterialTheme.colorScheme.secondaryContainer,
                            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                            onClick = {
                                showProfileShortcuts = false
                                onOpenDiscover()
                            },
                        )
                        2 -> ExpressiveGroupRow(
                            icon = Icons.Rounded.Mic,
                            title = "Identify Song",
                            subtitle = "Find out what's playing nearby",
                            position = pos,
                            iconContainer = MaterialTheme.colorScheme.tertiaryContainer,
                            iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                            onClick = {
                                showProfileShortcuts = false
                                onOpenRecognition()
                            },
                        )
                        3 -> ExpressiveGroupRow(
                            icon = Icons.Rounded.Bedtime,
                            title = "Sleep Timer",
                            subtitle = "Stop playback automatically",
                            position = pos,
                            iconContainer = MaterialTheme.colorScheme.surfaceContainerHighest,
                            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = {
                                showProfileShortcuts = false
                                showSleepTimerDialog = true
                            },
                        )
                        else -> ExpressiveGroupRow(
                            icon = Icons.Rounded.Settings,
                            title = "Settings",
                            subtitle = "Theme, playback, downloads & profile",
                            position = pos,
                            iconContainer = MaterialTheme.colorScheme.surfaceContainerHighest,
                            iconTint = MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                showProfileShortcuts = false
                                onOpenSettings()
                            },
                        )
                    }
                }
            }
        }
    }

    if (showSleepTimerDialog) {
        val remainingSec by musicController.sleepTimerRemainingSeconds.collectAsState()
        Dialog(onDismissRequest = { showSleepTimerDialog = false }) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Sleep Timer",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            remainingSec?.let { sec ->
                                Text(
                                    "${sec / 60}m ${sec % 60}s remaining",
                                    style = MaterialTheme.typography.bodySmall.tabularFigures(),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                showSleepTimerDialog = false
                                customDurationText = ""
                                showCustomTimerDialog = true
                            },
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Custom timer")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    listOf(0, 15, 30, 45, 60).forEach { minutes ->
                        TextButton(
                            onClick = {
                                if (minutes == 0) musicController.cancelSleepTimer()
                                else musicController.setSleepTimer(minutes)
                                showSleepTimerDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                if (minutes == 0) "Turn timer off" else "$minutes minutes",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    TextButton(
                        onClick = {
                            musicController.setSleepTimerEndOfTrack()
                            showSleepTimerDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("End of track", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }

    if (showCustomTimerDialog) {
        AlertDialog(
            onDismissRequest = { showCustomTimerDialog = false },
            title = { Text("Set Custom Timer") },
            text = {
                OutlinedTextField(
                    value = customDurationText,
                    onValueChange = { customDurationText = it.filter(Char::isDigit).take(4) },
                    label = { Text("Duration (minutes)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = customDurationText.toIntOrNull()?.let { it > 0 } == true,
                    onClick = {
                        val mins = customDurationText.toIntOrNull() ?: 0
                        if (mins > 0) musicController.setSleepTimer(mins)
                        showCustomTimerDialog = false
                    },
                ) { Text("Set timer") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomTimerDialog = false }) { Text("Cancel") }
            },
        )
    }
}
