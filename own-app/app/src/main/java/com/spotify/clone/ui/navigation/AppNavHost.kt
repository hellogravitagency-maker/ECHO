package com.spotify.clone.ui.navigation

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.LocalOwnersProvider
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.notifications.EchoNotificationManager
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.social.jam.JamProtocol
import com.spotify.clone.core.social.jam.JamRepository
import com.spotify.clone.core.update.AppUpdateManager
import com.spotify.clone.core.update.UpdateInfo
import com.spotify.clone.ui.artist.ArtistDetailScreen
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.LocalEchoBackdrop
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.echoBackdropSource
import com.spotify.clone.core.designsystem.rememberEchoBackdrop
import com.spotify.clone.ui.common.PredictiveBackScreen
import com.spotify.clone.ui.components.AppUpdateDialog
import com.spotify.clone.ui.components.TasteBlendSheetHost
import com.spotify.clone.ui.discover.DiscoverScreen
import com.spotify.clone.ui.generate.GenerateScreen
import com.spotify.clone.ui.genres.GenresScreen
import com.spotify.clone.ui.home.HomeEvent
import com.spotify.clone.ui.home.HomeSectionsScreen
import com.spotify.clone.ui.home.HomeViewModel
import com.spotify.clone.ui.library.LibraryEvent
import com.spotify.clone.ui.library.LibraryViewModel
import com.spotify.clone.ui.moods.MoodsScreen
import com.spotify.clone.ui.onboarding.OnboardingScreen
import com.spotify.clone.ui.player.PlayerHost
import com.spotify.clone.ui.playlist.PlaylistDetailScreen
import com.spotify.clone.ui.podcast.PodcastShowScreen
import com.spotify.clone.ui.podcast.PodcastsScreen
import com.spotify.clone.ui.recognition.IdentifiedSongInAppBanner
import com.spotify.clone.ui.recognition.RecognitionScreen
import com.spotify.clone.ui.search.SearchEvent
import com.spotify.clone.ui.search.SearchScreen
import com.spotify.clone.ui.search.SearchViewModel
import com.spotify.clone.ui.settings.SettingsScreen
import com.spotify.clone.ui.shell.MainShell
import com.spotify.clone.ui.social.JamScreen
import com.spotify.clone.ui.stats.ListeningStatsScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private var lastPopTimeMs = 0L

/**
 * Safely pops the back stack matching LastWave's NavGraph.safePopBackStack:
 * prevents popping root screens, ignores stale entries, and debounces rapid taps (<300ms).
 */
private fun NavController.safePopBackStack(fromEntry: NavBackStackEntry? = null): Boolean {
    val now = SystemClock.elapsedRealtime()
    if (now - lastPopTimeMs < 300L) return false
    val current = currentDestination?.route
    if (current == null || current == Screen.MainShell.route || current == Screen.Onboarding.route) {
        return false
    }
    if (fromEntry != null) {
        if (currentBackStackEntry != fromEntry) return false
        if (!fromEntry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return false
    }
    if (previousBackStackEntry == null) return false
    val currentEntry = currentBackStackEntry
    if (currentEntry != null && !currentEntry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
        return false
    }
    lastPopTimeMs = now
    return popBackStack()
}

@Composable
fun AppNavHost(
    pendingIntent: Intent? = null,
    onIntentHandled: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val musicController = remember { MusicController.getInstance(context) }
    val repository = remember { AudioRepository(context) }

    var isPlayerExpanded by remember { mutableStateOf(false) }
    var requestedTabIndex by remember { mutableStateOf<Int?>(null) }
    var pendingBlendUri by remember { mutableStateOf<String?>(null) }
    var availableLiveUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var hasCheckedUpdateInSession by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !hasCheckedUpdateInSession) {
                hasCheckedUpdateInSession = true
                coroutineScope.launch {
                    runCatching {
                        val installedVer = AppUpdateManager.getInstalledVersionName(context)
                        AppUpdateManager.checkForUpdates(context, installedVer).getOrNull()?.let { update ->
                            availableLiveUpdate = update
                            EchoNotificationManager.showUpdateAvailable(
                                context = context,
                                versionName = update.versionName,
                                releaseNotes = update.releaseTitle
                            )
                        }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val onboardingDone by UserProfileManager.hasCompletedOnboarding.collectAsState()
    val startRoute = remember {
        if (UserProfileManager.hasCompletedOnboarding.value) Screen.MainShell.route else Screen.Onboarding.route
    }
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: startRoute

    val homeViewModel: HomeViewModel = viewModel()
    val searchViewModel: SearchViewModel = viewModel()
    val libraryViewModel: LibraryViewModel = viewModel()

    fun navigateToPlaylist(id: String) {
        val cleanId = id.trim()
        if (cleanId.isNotEmpty()) {
            navController.navigate(Screen.PlaylistDetail.createRoute(cleanId)) {
                launchSingleTop = true
            }
        }
    }

    fun navigateToArtist(name: String) {
        val cleanName = name.trim()
        if (cleanName.isNotEmpty()) {
            navController.navigate(Screen.ArtistDetail.createRoute(cleanName)) {
                launchSingleTop = true
            }
        }
    }

    fun returnToMainShellTab(tabIndex: Int) {
        isPlayerExpanded = false
        requestedTabIndex = tabIndex
        if (navController.currentDestination?.route != Screen.MainShell.route) {
            navController.popBackStack(Screen.MainShell.route, inclusive = false)
        }
    }

    LaunchedEffect(pendingIntent, onboardingDone) {
        val intent = pendingIntent ?: return@LaunchedEffect
        if (!onboardingDone) return@LaunchedEffect
        try {
            when (intent.getStringExtra("nav_tab")) {
                "tab_home" -> returnToMainShellTab(0)
                "tab_search" -> returnToMainShellTab(1)
                "tab_library" -> returnToMainShellTab(2)
                "tab_stats" -> {
                    isPlayerExpanded = false
                    navController.navigate(Screen.Stats.route) { launchSingleTop = true }
                }
            }

            if (intent.action == "android.media.action.MEDIA_PLAY_FROM_SEARCH") {
                val query = intent.getStringExtra(android.app.SearchManager.QUERY)?.trim().orEmpty()
                if (query.isNotBlank()) {
                    val results = repository.search(query)
                    if (results.isNotEmpty()) {
                        musicController.playTrack(results.first(), results)
                        isPlayerExpanded = true
                    } else {
                        searchViewModel.dispatch(SearchEvent.ExecuteSearch(query))
                        returnToMainShellTab(1)
                    }
                } else {
                    returnToMainShellTab(1)
                }
            }

            intent.getStringExtra(EchoNotificationManager.EXTRA_DEEP_LINK)?.let { rawLink ->
                val link = rawLink.trim()
                val path = link.substringBefore("?").lowercase()
                val query = link.substringAfter("?", "")
                when (path) {
                    "now_playing" -> {
                        if (musicController.hasActiveTrackSnapshot()) {
                            isPlayerExpanded = true
                        } else {
                            returnToMainShellTab(0)
                        }
                    }
                    "jam", "social" -> {
                        isPlayerExpanded = false
                        val code = query.split("&")
                            .firstOrNull { it.startsWith("code=") }
                            ?.substringAfter("code=")
                            .orEmpty()
                        if (code.isNotBlank()) {
                            JamRepository.getInstance(context).joinRoom(code)
                        }
                        navController.navigate(Screen.Jam.route) { launchSingleTop = true }
                    }
                    "recognition" -> {
                        isPlayerExpanded = false
                        navController.navigate(Screen.Recognition.route) { launchSingleTop = true }
                    }
                    "library" -> {
                        val tab = query.split("&")
                            .firstOrNull { it.startsWith("tab=") }
                            ?.substringAfter("tab=")
                            ?.lowercase()
                        if (tab == "downloads" || tab == "downloaded") {
                            libraryViewModel.dispatch(LibraryEvent.SelectFilter("Downloaded"))
                        }
                        returnToMainShellTab(2)
                    }
                    "discover" -> {
                        isPlayerExpanded = false
                        navController.navigate(Screen.Discover.route) { launchSingleTop = true }
                    }
                    "settings" -> {
                        isPlayerExpanded = false
                        navController.navigate(Screen.Settings.route) { launchSingleTop = true }
                    }
                    "stats" -> {
                        isPlayerExpanded = false
                        navController.navigate(Screen.Stats.route) { launchSingleTop = true }
                    }
                    "podcasts" -> {
                        isPlayerExpanded = false
                        navController.navigate(Screen.Podcasts.route) { launchSingleTop = true }
                    }
                    "home" -> returnToMainShellTab(0)
                }
            }

            val dataUri = intent.data
            val isEchoScheme = dataUri?.scheme.equals("echo", ignoreCase = true)
            val isWebScheme = dataUri?.scheme.equals("https", ignoreCase = true) ||
                dataUri?.scheme.equals("http", ignoreCase = true)
            val isEchoWebHost = isWebScheme &&
                (dataUri?.host.equals("hellogravitagency-maker.github.io", ignoreCase = true) ||
                    dataUri?.host.equals("echomusic.app", ignoreCase = true) ||
                    dataUri?.host.equals("echo.music", ignoreCase = true))
            if (dataUri != null && (isEchoScheme || isEchoWebHost)) {
                val (linkType, decodedArg) = if (isEchoWebHost) {
                    val segs = dataUri.pathSegments.let { list ->
                        if (list.firstOrNull().equals("ECHO", ignoreCase = true)) list.drop(1) else list
                    }
                    val type = segs.firstOrNull()?.lowercase().orEmpty()
                    val arg = segs.drop(1).joinToString("/").trim('/')
                    type to arg
                } else if (!dataUri.host.isNullOrBlank()) {
                    val host = dataUri.host!!.lowercase()
                    val fullPath = dataUri.path?.trimStart('/')?.takeIf { it.isNotBlank() }
                    val firstSeg = dataUri.pathSegments.firstOrNull()?.takeIf { it.isNotBlank() }
                    val seg = fullPath ?: firstSeg ?: run {
                        val raw = dataUri.schemeSpecificPart.substringAfter(':', "").substringAfter('/', "")
                        runCatching { Uri.decode(raw) }.getOrDefault(raw)
                    }
                    host to seg
                } else {
                    val parts = dataUri.schemeSpecificPart.trimStart('/').split(":", limit = 2)
                    val rawType = parts.getOrNull(0)?.lowercase() ?: ""
                    val rawArg = parts.getOrNull(1) ?: ""
                    val arg = runCatching { Uri.decode(rawArg) }.getOrDefault(rawArg)
                    rawType to arg
                }
                when (linkType) {
                    "track" -> if (decodedArg.isNotBlank()) {
                        val track = repository.getTrackById(decodedArg)
                            ?: repository.search(decodedArg.replace("_", " ")).firstOrNull()
                        if (track != null) {
                            musicController.playTrack(track)
                            isPlayerExpanded = true
                        } else {
                            Toast.makeText(context, "Track not found", Toast.LENGTH_SHORT).show()
                        }
                    }
                    "artist" -> if (decodedArg.isNotBlank()) {
                        isPlayerExpanded = false
                        navigateToArtist(decodedArg)
                    }
                    "playlist" -> if (decodedArg.isNotBlank()) {
                        isPlayerExpanded = false
                        navigateToPlaylist(decodedArg)
                    }
                    "blend" -> {
                        isPlayerExpanded = false
                        pendingBlendUri = dataUri.toString()
                    }
                    "home" -> returnToMainShellTab(0)
                    "search" -> returnToMainShellTab(1)
                    "library" -> {
                        val tab = dataUri.getQueryParameter("tab")?.lowercase()
                        if (tab == "downloads" || tab == "downloaded") {
                            libraryViewModel.dispatch(LibraryEvent.SelectFilter("Downloaded"))
                        }
                        returnToMainShellTab(2)
                    }
                    "stats" -> {
                        isPlayerExpanded = false
                        navController.navigate(Screen.Stats.route) { launchSingleTop = true }
                    }
                    "jam" -> {
                        isPlayerExpanded = false
                        val rawUri = dataUri.toString()
                        if (JamProtocol.parseInviteInput(rawUri) != null) {
                            JamRepository.getInstance(context).joinRoom(rawUri)
                        }
                        navController.navigate(Screen.Jam.route) { launchSingleTop = true }
                    }
                }
            }
        } finally {
            onIntentHandled()
        }
    }

    val backdrop = rememberEchoBackdrop()
    CompositionLocalProvider(LocalEchoBackdrop provides backdrop) {
    Box(Modifier.fillMaxSize()) {
    PlayerHost(
        musicController = musicController,
        expanded = isPlayerExpanded,
        onExpandedChange = { isPlayerExpanded = it },
        hasBottomNavigation = currentRoute == Screen.MainShell.route,
        hideMiniPlayer = currentRoute == Screen.Onboarding.route || currentRoute == Screen.Jam.route,
        onOpenArtist = ::navigateToArtist,
        onOpenJam = { navController.navigate(Screen.Jam.route) { launchSingleTop = true } },
    ) {
        val visibleEntries = navController.visibleEntries.collectAsState()
        val shellEntry = remember(navBackStackEntry) {
            runCatching { navController.getBackStackEntry(Screen.MainShell.route) }.getOrNull()
        }
        val shellStateHolder = rememberSaveableStateHolder()

        Box(
            modifier = modifier
                .fillMaxSize()
                // Source first so the recorded layer includes the page background: chrome blurs real content.
                .echoBackdropSource(backdrop)
                .background(Echo.colors.bg),
        ) {
            // KeptShell: keeps MainShell composed beneath pushed routes and only skips placement
            if (shellEntry != null) key(shellEntry.id) {
                KeptShell(
                    navController = navController,
                    entry = shellEntry,
                    stateHolder = shellStateHolder,
                    visibleEntries = visibleEntries,
                    isShellCurrent = currentRoute == Screen.MainShell.route,
                    homeViewModel = homeViewModel,
                    searchViewModel = searchViewModel,
                    libraryViewModel = libraryViewModel,
                    requestedTabIndex = requestedTabIndex,
                    onRequestedTabConsumed = { requestedTabIndex = null },
                    onOpenPlaylist = ::navigateToPlaylist,
                    onOpenArtist = ::navigateToArtist,
                )
            }

            RootNavHost(
                navController = navController,
                startRoute = startRoute,
                homeViewModel = homeViewModel,
                searchViewModel = searchViewModel,
                repository = repository,
                musicController = musicController,
                onExpandPlayer = { isPlayerExpanded = true },
                onOpenPlaylist = ::navigateToPlaylist,
                onOpenArtist = ::navigateToArtist,
            )

            availableLiveUpdate?.let { update ->
                AppUpdateDialog(
                    update = update,
                    onDismiss = { availableLiveUpdate = null },
                )
            }

            pendingBlendUri?.let { deepBlendLink ->
                var favoriteTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
                var recentTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
                var catalogPool by remember { mutableStateOf<List<Track>>(emptyList()) }
                LaunchedEffect(deepBlendLink) {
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
                    initialPartnerCode = deepBlendLink,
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
                    onDismiss = { pendingBlendUri = null },
                )
            }
        }
    }
    IdentifiedSongInAppBanner(
        onPlayTrack = { track ->
            musicController.playTrack(track)
            isPlayerExpanded = true
        },
        onOpenRecognition = {
            isPlayerExpanded = false
            navController.navigate(Screen.Recognition.route) { launchSingleTop = true }
        },
    )
    }
    }
}

@Composable
private fun KeptShell(
    navController: NavHostController,
    entry: NavBackStackEntry,
    stateHolder: SaveableStateHolder,
    visibleEntries: State<List<NavBackStackEntry>>,
    isShellCurrent: Boolean,
    homeViewModel: HomeViewModel,
    searchViewModel: SearchViewModel,
    libraryViewModel: LibraryViewModel,
    requestedTabIndex: Int?,
    onRequestedTabConsumed: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    if (visibleEntries.value.any { it.id == entry.id }) placeable.place(0, 0)
                }
            },
    ) {
        entry.LocalOwnersProvider(stateHolder) {
            MainShell(
                homeViewModel = homeViewModel,
                libraryViewModel = libraryViewModel,
                searchViewModel = searchViewModel,
                requestedTabIndex = requestedTabIndex,
                onRequestedTabConsumed = onRequestedTabConsumed,
                isCurrent = { isShellCurrent },
                onOpenSettings = { navController.navigate(Screen.Settings.route) { launchSingleTop = true } },
                onOpenSearch = { navController.navigate(Screen.Search.route) { launchSingleTop = true } },
                onOpenDiscover = { navController.navigate(Screen.Discover.route) { launchSingleTop = true } },
                onOpenGenerator = { navController.navigate(Screen.Generate.route) { launchSingleTop = true } },
                onOpenGenres = { navController.navigate(Screen.Genres.route) { launchSingleTop = true } },
                onOpenRecognition = { navController.navigate(Screen.Recognition.route) { launchSingleTop = true } },
                onOpenJam = { navController.navigate(Screen.Jam.route) { launchSingleTop = true } },
                onOpenStatsDetail = { navController.navigate(Screen.Stats.route) { launchSingleTop = true } },
                onOpenPlaylist = onOpenPlaylist,
                onOpenArtist = onOpenArtist,
                onNavigateToRoute = { route ->
                    navController.navigate(route) { launchSingleTop = true }
                },
                onReturnToHome = {
                    if (navController.currentDestination?.route != Screen.MainShell.route) {
                        navController.popBackStack(Screen.MainShell.route, inclusive = false)
                    } else {
                        false
                    }
                },
            )
        }
    }
}

@Composable
private fun RootNavHost(
    navController: NavHostController,
    startRoute: String,
    homeViewModel: HomeViewModel,
    searchViewModel: SearchViewModel,
    repository: AudioRepository,
    musicController: MusicController,
    onExpandPlayer: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
) {
    val reduced = LocalReducedMotion.current
    NavHost(
        navController = navController,
        startDestination = startRoute,
        enterTransition = {
            if (reduced) fadeIn(tween(EchoMotion.ReducedMotionFade))
            else slideInHorizontally(EchoMotion.smooth()) { it } + fadeIn(tween(EchoMotion.Fade))
        },
        exitTransition = {
            if (reduced) fadeOut(tween(EchoMotion.DurationPress))
            else slideOutHorizontally(EchoMotion.smooth()) { -it / 4 } +
                scaleOut(EchoMotion.smooth(), targetScale = 0.96f) +
                fadeOut(tween(EchoMotion.Fade))
        },
        popEnterTransition = {
            if (reduced) fadeIn(tween(EchoMotion.ReducedMotionFade))
            else slideInHorizontally(EchoMotion.smooth()) { -it / 4 } +
                scaleIn(EchoMotion.smooth(), initialScale = 0.96f) +
                fadeIn(tween(EchoMotion.Crossfade))
        },
        popExitTransition = {
            if (reduced) fadeOut(tween(EchoMotion.DurationPress))
            else slideOutHorizontally(EchoMotion.smooth()) { it } + fadeOut(tween(EchoMotion.Fade))
        },
    ) {
        composable(Screen.MainShell.route) {}

        composable(Screen.Onboarding.route) {
            OnboardingScreen(
                onFinished = {
                    homeViewModel.resetAndRefresh()
                    navController.navigate(Screen.MainShell.route) {
                        popUpTo(navController.graph.id) { inclusive = true }
                        launchSingleTop = true
                    }
                },
            )
        }

        composable(Screen.Search.route) { backStackEntry ->
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                SearchScreen(
                    viewModel = searchViewModel,
                    onBack = { navController.safePopBackStack(backStackEntry) },
                    onArtistClick = onOpenArtist,
                    onPlaylistClick = onOpenPlaylist,
                    onOpenRecognition = { navController.navigate(Screen.Recognition.route) { launchSingleTop = true } },
                    onOpenPodcastShow = { showId ->
                        navController.navigate(Screen.PodcastShow.createRoute(showId)) { launchSingleTop = true }
                    },
                )
            }
        }

        composable(Screen.Settings.route) { backStackEntry ->
            var settingsAtRoot by remember { mutableStateOf(true) }
            PredictiveBackScreen(
                enabled = settingsAtRoot,
                onBack = { navController.safePopBackStack(backStackEntry) },
            ) {
                SettingsScreen(
                    onBack = { navController.safePopBackStack(backStackEntry) },
                    onRestartOnboarding = {
                        navController.navigate(Screen.Onboarding.route) { launchSingleTop = true }
                    },
                    onNavigateToJam = {
                        navController.navigate(Screen.Jam.route) { launchSingleTop = true }
                    },
                    onNavigateToRecognition = {
                        navController.navigate(Screen.Recognition.route) { launchSingleTop = true }
                    },
                    onNavigateToHomeSections = {
                        navController.navigate(Screen.HomeSections.route) { launchSingleTop = true }
                    },
                    onAtRootChange = { settingsAtRoot = it },
                )
            }
        }

        composable(
            route = Screen.PlaylistDetail.route,
            arguments = listOf(navArgument("playlistId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val playlistId = backStackEntry.arguments?.getString("playlistId").orEmpty()
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                PlaylistDetailScreen(
                    playlistId = playlistId,
                    onBack = { navController.safePopBackStack(backStackEntry) },
                    repository = repository,
                    musicController = musicController,
                    onArtistClick = onOpenArtist,
                )
            }
        }

        composable(
            route = Screen.ArtistDetail.route,
            arguments = listOf(navArgument("artistName") { type = NavType.StringType }),
        ) { backStackEntry ->
            val artistName = backStackEntry.arguments?.getString("artistName").orEmpty()
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                ArtistDetailScreen(
                    artistName = artistName,
                    onBack = { navController.safePopBackStack(backStackEntry) },
                    repository = repository,
                    musicController = musicController,
                    onArtistClick = onOpenArtist,
                )
            }
        }

        composable(Screen.Generate.route) { backStackEntry ->
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                GenerateScreen(
                    onBack = { navController.safePopBackStack(backStackEntry) },
                    onArtistClick = onOpenArtist,
                )
            }
        }

        composable(Screen.HomeSections.route) { backStackEntry ->
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                HomeSectionsScreen(onBack = { navController.safePopBackStack(backStackEntry) })
            }
        }

        composable(Screen.Podcasts.route) { backStackEntry ->
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                PodcastsScreen(
                    onBack = { navController.safePopBackStack(backStackEntry) },
                    onShowClick = { showId ->
                        navController.navigate(Screen.PodcastShow.createRoute(showId)) { launchSingleTop = true }
                    },
                )
            }
        }

        composable(
            route = Screen.PodcastShow.route,
            arguments = listOf(navArgument("showId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val showId = backStackEntry.arguments?.getString("showId").orEmpty()
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                PodcastShowScreen(
                    showId = showId,
                    onBack = { navController.safePopBackStack(backStackEntry) },
                )
            }
        }

        composable(Screen.Discover.route) { backStackEntry ->
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                DiscoverScreen(
                    onBack = { navController.safePopBackStack(backStackEntry) },
                    onNavigateToGenerate = { navController.navigate(Screen.Generate.route) { launchSingleTop = true } },
                    onNavigateToGenres = { navController.navigate(Screen.Genres.route) { launchSingleTop = true } },
                    onNavigateToMoods = { navController.navigate(Screen.Moods.route) { launchSingleTop = true } },
                    onNavigateToPodcasts = { navController.navigate(Screen.Podcasts.route) { launchSingleTop = true } },
                    onNavigateToStats = { navController.navigate(Screen.Stats.route) { launchSingleTop = true } },
                    onNavigateToHomeSections = { navController.navigate(Screen.HomeSections.route) { launchSingleTop = true } },
                    onNavigateToRecognition = { navController.navigate(Screen.Recognition.route) { launchSingleTop = true } },
                    onArtistClick = onOpenArtist,
                )
            }
        }

        composable(Screen.Genres.route) { backStackEntry ->
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                GenresScreen(onBack = { navController.safePopBackStack(backStackEntry) })
            }
        }

        composable(Screen.Moods.route) { backStackEntry ->
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                MoodsScreen(onBack = { navController.safePopBackStack(backStackEntry) })
            }
        }

        composable(Screen.Stats.route) { backStackEntry ->
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                ListeningStatsScreen(
                    onBack = { navController.safePopBackStack(backStackEntry) },
                    onArtistClick = onOpenArtist,
                )
            }
        }

        composable(Screen.Jam.route) { backStackEntry ->
            val playbackState by musicController.playbackState.collectAsState()
            val currentTrack = playbackState.currentTrack
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                JamScreen(
                    musicController = musicController,
                    currentTrack = currentTrack,
                    onNavigateBack = { navController.safePopBackStack(backStackEntry) },
                    onOpenPlayer = onExpandPlayer,
                )
            }
        }

        composable(Screen.Recognition.route) { backStackEntry ->
            PredictiveBackScreen(onBack = { navController.safePopBackStack(backStackEntry) }) {
                RecognitionScreen(
                    onBack = { navController.safePopBackStack(backStackEntry) },
                    onPlayTrack = { track ->
                        musicController.playTrack(track)
                        onExpandPlayer()
                    },
                )
            }
        }
    }
}
