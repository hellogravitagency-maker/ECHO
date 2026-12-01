package com.spotify.clone.ui.shell

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewmodel.compose.viewModel
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoAlert
import com.spotify.clone.core.designsystem.EchoAvatar
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoSheetDetent
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.profile.PrismAvatarOption
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.settings.NavBarStyle
import com.spotify.clone.core.social.jam.JamConnectionStatus
import com.spotify.clone.core.social.jam.JamRepository
import com.spotify.clone.ui.common.AmbientAnimationsGate
import com.spotify.clone.ui.common.PredictiveBackScreen
import com.spotify.clone.ui.components.TasteBlendSheetHost
import com.spotify.clone.ui.home.HomeEvent
import com.spotify.clone.ui.home.HomeScreen
import com.spotify.clone.ui.home.HomeViewModel
import com.spotify.clone.ui.library.LibraryEvent
import com.spotify.clone.ui.library.LibraryScreen
import com.spotify.clone.ui.library.LibraryViewModel
import com.spotify.clone.ui.navigation.Screen
import com.spotify.clone.ui.player.LocalBottomNavSlot
import com.spotify.clone.ui.player.LocalChromeCollapse
import com.spotify.clone.ui.player.LocalMusicController
import com.spotify.clone.ui.player.collapsedNavPill
import com.spotify.clone.ui.player.collapsingNavBar
import com.spotify.clone.ui.search.SearchScreen
import com.spotify.clone.ui.search.SearchViewModel
import com.spotify.clone.ui.settings.EditProfileAlert
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 3-tab shell: a HorizontalPager over [Home, Search, Library] with lazy tab hydration, the tab bar hosted
 * through the PlayerHost slot, the Create sheet and the profile sheet. The screen backdrop that the tab bar
 * and mini-player blur is provided by AppNavHost.
 */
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
    val musicController = LocalMusicController.current

    var selectedTabIndex by remember { mutableIntStateOf(pagerState.currentPage) }
    var homeScrollTrigger by remember { mutableLongStateOf(0L) }
    var searchScrollTrigger by remember { mutableLongStateOf(0L) }
    var libraryScrollTrigger by remember { mutableLongStateOf(0L) }

    /** Tab taps jump (no slide: tabs are used constantly) and the page fades in. Swiping still slides. */
    val goToTab: (Int) -> Unit = { index ->
        selectedTabIndex = index
        scope.launch { pagerState.scrollToPage(index) }
    }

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
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showCreateSheet by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showNewAlbumDialog by remember { mutableStateOf(false) }
    var newAlbumName by remember { mutableStateOf("") }
    var newAlbumGenre by remember { mutableStateOf(MusicGenre.ALL) }
    var showBlendSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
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
            val pageAlpha by animateFloatAsState(
                targetValue = if (pageShown) 1f else 0f,
                animationSpec = tween(EchoMotion.Fade),
                label = "tab_fade",
            )
            AmbientAnimationsGate(visible = { pageShown }) {
                PredictiveBackScreen(
                    modifier = Modifier.graphicsLayer { alpha = pageAlpha },
                    enabled = isPageCurrent && tabs[page] != MainTab.HOME,
                    onBack = { goToTab(homeIndex) },
                ) {
                    when (tabs[page]) {
                        MainTab.HOME -> HomeScreen(
                            viewModel = homeViewModel,
                            onPlaylistClick = onOpenPlaylist,
                            onArtistClick = onOpenArtist,
                            onSettingsClick = { showProfileShortcuts = true },
                            onOpenSearch = { goToTab(searchIndex) },
                            onOpenDiscover = onOpenDiscover,
                            onNavigateToRoute = onNavigateToRoute,
                            scrollToTopTrigger = homeScrollTrigger,
                            onOpenStats = onOpenStatsDetail,
                            onOpenSettings = onOpenSettings,
                        )
                        MainTab.SEARCH -> SearchScreen(
                            viewModel = searchViewModel,
                            onBack = { goToTab(homeIndex) },
                            onArtistClick = onOpenArtist,
                            onPlaylistClick = onOpenPlaylist,
                            onOpenRecognition = onOpenRecognition,
                            scrollToTopTrigger = searchScrollTrigger,
                            showBack = false,
                            isActiveTab = isPageCurrent,
                            onOpenPodcastShow = { showId -> onNavigateToRoute(Screen.PodcastShow.createRoute(showId)) },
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
        val currentCreateOpen by rememberUpdatedState(showCreateSheet)
        val currentPagerPosition = remember(pagerState) {
            { pagerState.currentPage + pagerState.currentPageOffsetFraction }
        }

        // Tap = switch tab (the tab itself fires the Selection haptic). Re-tap = scroll to top / refresh.
        val onSelectTab by rememberUpdatedState { index: Int ->
            when (tabs[index]) {
                MainTab.HOME -> {
                    val returnedFromDetail = onReturnToHome()
                    if (returnedFromDetail || pagerState.currentPage != homeIndex) {
                        goToTab(homeIndex)
                    } else {
                        homeScrollTrigger = System.currentTimeMillis()
                        homeViewModel.dispatch(HomeEvent.Refresh)
                    }
                }
                MainTab.SEARCH ->
                    if (selectedTabIndex == searchIndex) searchScrollTrigger = System.currentTimeMillis() else goToTab(searchIndex)
                MainTab.LIBRARY ->
                    if (selectedTabIndex == libraryIndex) libraryScrollTrigger = System.currentTimeMillis() else goToTab(libraryIndex)
            }
            Unit
        }

        DisposableEffect(tabs) {
            bottomNavSlot.value = { navBarStyle ->
                if (navBarStyle != NavBarStyle.HIDDEN && currentIsCurrent()) {
                    Box(Modifier.fillMaxSize()) {
                        val collapse = LocalChromeCollapse.current
                        val collapseProgress = collapse?.progress ?: { 0f }
                        EchoTabBar(
                            tabs = tabs,
                            selectedIndex = currentSelectedIndex,
                            onSelect = onSelectTab,
                            navBarStyle = navBarStyle,
                            onOpenCreate = { showCreateSheet = true },
                            createSheetOpen = currentCreateOpen,
                            pagerPosition = currentPagerPosition,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .collapsingNavBar(collapseProgress),
                        )
                        EchoTabPill(
                            tab = tabs[currentSelectedIndex],
                            onClick = { collapse?.expand() },
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .collapsedNavPill(collapseProgress),
                        )
                    }
                }
            }
            onDispose { bottomNavSlot.value = { _ -> } }
        }
    }

    if (showCreateSheet) {
        EchoSheet(onDismiss = { showCreateSheet = false }, title = "Create", detents = setOf(EchoSheetDetent.Large)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                EchoGroupSection(footer = "Start a playlist, custom mix, or group session") {
                    row(
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        title = "New Playlist",
                        subtitle = "Build a collection with your favorite songs",
                        onClick = {
                            showCreateSheet = false
                            newPlaylistName = ""
                            showNewPlaylistDialog = true
                        },
                    )
                    row(
                        icon = Icons.Rounded.Album,
                        title = "Add Album",
                        subtitle = "Create a genre-synced album from your songs",
                        onClick = {
                            showCreateSheet = false
                            newAlbumName = ""
                            newAlbumGenre = MusicGenre.ALL
                            showNewAlbumDialog = true
                        },
                    )
                    row(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "Auto Mix & Albums",
                        subtitle = "Instantly generates synced mixes & albums for you",
                        onClick = {
                            showCreateSheet = false
                            onOpenGenerator()
                        },
                    )
                    row(
                        icon = Icons.Rounded.Group,
                        title = "Taste Blend",
                        subtitle = "Combine your music taste with a friend",
                        onClick = {
                            showCreateSheet = false
                            showBlendSheet = true
                        },
                    )
                    row(
                        icon = Icons.Rounded.GraphicEq,
                        title = "Listen Together (Jam)",
                        subtitle = "Play music in sync with friends nearby or online",
                        onClick = {
                            showCreateSheet = false
                            onOpenJam()
                        },
                    )
                }
            }
        }
    }

    if (showNewPlaylistDialog) {
        EchoAlert(
            onDismiss = { showNewPlaylistDialog = false },
            title = "New Playlist",
            confirmLabel = "Create",
            onConfirm = {
                val trimmed = newPlaylistName.trim()
                if (trimmed.isNotEmpty()) {
                    libraryViewModel.dispatch(LibraryEvent.CreatePlaylist(trimmed))
                    showNewPlaylistDialog = false
                    goToTab(libraryIndex)
                    Toast.makeText(context, "Created \"$trimmed\"", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Enter a playlist name", Toast.LENGTH_SHORT).show()
                }
            },
        ) {
            OutlinedTextField(
                value = newPlaylistName,
                onValueChange = { newPlaylistName = it },
                label = { Text("Playlist name") },
                placeholder = { Text("Late Night Favorites") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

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
        EchoAlert(
            onDismiss = { showNewAlbumDialog = false },
            title = "Add Album",
            message = "Songs inside every album follow your chosen genre & smooth flow sync.",
            confirmLabel = "Add Album",
            onConfirm = {
                val trimmed = newAlbumName.trim()
                if (trimmed.isNotEmpty()) {
                    libraryViewModel.dispatch(LibraryEvent.CreateAlbum(trimmed, newAlbumGenre))
                    libraryViewModel.dispatch(LibraryEvent.SelectFilter("Albums"))
                    showNewAlbumDialog = false
                    goToTab(libraryIndex)
                    Toast.makeText(context, "Added album \"$trimmed\"", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Enter an album name", Toast.LENGTH_SHORT).show()
                }
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(EchoSpacing.s3)) {
                Spacer(Modifier.height(EchoSpacing.s1))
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
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(EchoSpacing.s2),
                ) {
                    quickGenres.forEach { genre ->
                        EchoChip(
                            text = if (genre == MusicGenre.ALL) "Auto Genre" else genre.shortLabel,
                            selected = newAlbumGenre == genre,
                            onClick = { newAlbumGenre = genre },
                        )
                    }
                }
            }
        }
    }

    if (showBlendSheet) {
        val repository = remember(context) { AudioRepository(context) }
        var favoriteTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
        var recentTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
        var catalogPool by remember { mutableStateOf<List<Track>>(emptyList()) }

        LaunchedEffect(Unit) {
            favoriteTracks = runCatching { repository.getFavoriteTracks().first() }.getOrDefault(emptyList())
            recentTracks = runCatching { repository.getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
            val fresh = runCatching { repository.getBestNewSongs() }.getOrDefault(emptyList()).take(25)
            val top = runCatching { repository.getMostPlayedChart(limit = 25) }.getOrDefault(emptyList())
            catalogPool = (fresh + top + favoriteTracks + recentTracks).distinctBy { it.id }
        }

        TasteBlendSheetHost(
            favorites = favoriteTracks,
            recentlyPlayed = recentTracks,
            catalogPool = catalogPool,
            onPlayTracks = { track, queue -> musicController.playTrack(track, queue) },
            onSaveBlend = { blendResult ->
                libraryViewModel.dispatch(
                    LibraryEvent.CreatePlaylistWithTracks(
                        name = blendResult.blendedPlaylist.name,
                        description = blendResult.blendedPlaylist.description,
                        tracks = blendResult.blendedPlaylist.tracks,
                    ),
                )
                Toast.makeText(context, "Saved \"${blendResult.blendedPlaylist.name}\" to Library", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showBlendSheet = false },
        )
    }

    if (showProfileShortcuts) {
        val userName by UserProfileManager.userName.collectAsState()
        val avatarId by UserProfileManager.avatarId.collectAsState()
        val libraryState by libraryViewModel.uiState.collectAsState()
        val jamRoom by remember { JamRepository.getInstance(context) }.roomState.collectAsState()
        val sleepRemainingSec by musicController.sleepTimerRemainingSeconds.collectAsState()
        val activeAvatar = PrismAvatarOption.fromId(avatarId)
        val displayName = userName.ifBlank { "Listener" }
        val initial = remember(displayName) { displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "E" }
        val jamIsLive = jamRoom.status == JamConnectionStatus.CONNECTED && jamRoom.roomCode.isNotBlank()
        val playlistCount = libraryState.playlists.size
        val likedCount = libraryState.likedTracks.size
        val summaryLine = "$likedCount liked · $playlistCount ${if (playlistCount == 1) "playlist" else "playlists"}"

        EchoSheet(
            onDismiss = { showProfileShortcuts = false },
            title = "Profile",
            trailingAction = EchoAction("Done", onClick = { showProfileShortcuts = false }),
            detents = setOf(EchoSheetDetent.Large),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(EchoSpacing.s4),
            ) {
                EchoGroupSection {
                    custom {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = EchoSpacing.s4, vertical = EchoSpacing.s3),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EchoAvatar(
                                initial = initial,
                                gradient = listOf(activeAvatar.startColor, activeAvatar.endColor),
                                size = EchoSpacing.artRowLarge,
                                onClick = {
                                    showProfileShortcuts = false
                                    showEditProfileDialog = true
                                },
                                contentDescription = "Edit profile",
                            )
                            Spacer(Modifier.width(EchoSpacing.s3))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = displayName,
                                    style = Echo.type.title3,
                                    color = Echo.colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = summaryLine,
                                    style = Echo.type.footnote,
                                    color = Echo.colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(EchoSpacing.s2))
                            EchoButton(
                                text = "Edit",
                                onClick = {
                                    showProfileShortcuts = false
                                    showEditProfileDialog = true
                                },
                                style = EchoButtonStyle.Tinted,
                                size = EchoButtonSize.Compact,
                            )
                        }
                    }
                }

                EchoGroupSection(header = "Listening") {
                    row(
                        icon = Icons.Rounded.BarChart,
                        title = "Your Sound Capsule",
                        subtitle = "Top artists, genres & minutes",
                        onClick = {
                            showProfileShortcuts = false
                            onOpenStatsDetail()
                        },
                    )
                    row(
                        icon = Icons.Rounded.GraphicEq,
                        title = "Listen Together (Jam)",
                        subtitle = if (jamIsLive) "Room ${jamRoom.roomCode}" else "Start or join a synced session",
                        value = if (jamIsLive) "Live · ${jamRoom.participants.size}" else null,
                        onClick = {
                            showProfileShortcuts = false
                            onOpenJam()
                        },
                    )
                }

                EchoGroupSection(header = "Discover & Tools") {
                    row(
                        icon = Icons.Rounded.Explore,
                        title = "Discover & Podcasts",
                        subtitle = "Mixes, moods, genres & shows",
                        onClick = {
                            showProfileShortcuts = false
                            onOpenDiscover()
                        },
                    )
                    row(
                        icon = Icons.Rounded.Mic,
                        title = "Identify Song",
                        subtitle = "Recognize music playing nearby",
                        onClick = {
                            showProfileShortcuts = false
                            onOpenRecognition()
                        },
                    )
                    row(
                        icon = Icons.Rounded.Bedtime,
                        title = "Sleep Timer",
                        subtitle = "Stop playback automatically",
                        value = sleepRemainingSec?.let { "${it / 60}m ${it % 60}s" },
                        onClick = {
                            showProfileShortcuts = false
                            showSleepTimerSheet = true
                        },
                    )
                }

                EchoGroupSection(header = "Preferences") {
                    row(
                        icon = Icons.Rounded.Settings,
                        title = "Settings",
                        subtitle = "Appearance, audio quality, lyrics & backup",
                        onClick = {
                            showProfileShortcuts = false
                            onOpenSettings()
                        },
                    )
                }
            }
        }
    }

    if (showEditProfileDialog) {
        EditProfileAlert(onDismiss = { showEditProfileDialog = false })
    }

    if (showSleepTimerSheet) {
        val remainingSec by musicController.sleepTimerRemainingSeconds.collectAsState()
        EchoSheet(onDismiss = { showSleepTimerSheet = false }, title = "Sleep Timer", detents = setOf(EchoSheetDetent.Large)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                EchoGroupSection(footer = remainingSec?.let { "${it / 60}m ${it % 60}s remaining" }) {
                    listOf(0, 15, 30, 45, 60).forEach { minutes ->
                        row(
                            title = if (minutes == 0) "Turn timer off" else "$minutes minutes",
                            onClick = {
                                if (minutes == 0) musicController.cancelSleepTimer() else musicController.setSleepTimer(minutes)
                                showSleepTimerSheet = false
                            },
                        )
                    }
                    row(
                        title = "End of track",
                        onClick = {
                            musicController.setSleepTimerEndOfTrack()
                            showSleepTimerSheet = false
                        },
                    )
                    row(
                        title = "Custom...",
                        onClick = {
                            showSleepTimerSheet = false
                            customDurationText = ""
                            showCustomTimerDialog = true
                        },
                    )
                }
            }
        }
    }

    if (showCustomTimerDialog) {
        EchoAlert(
            onDismiss = { showCustomTimerDialog = false },
            title = "Set Custom Timer",
            confirmLabel = "Set timer",
            onConfirm = {
                val mins = customDurationText.toIntOrNull() ?: 0
                if (mins > 0) {
                    musicController.setSleepTimer(mins)
                    showCustomTimerDialog = false
                } else {
                    Toast.makeText(context, "Enter a duration greater than 0 minutes", Toast.LENGTH_SHORT).show()
                }
            },
        ) {
            OutlinedTextField(
                value = customDurationText,
                onValueChange = { customDurationText = it.filter(Char::isDigit).take(4) },
                label = { Text("Duration (minutes)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
