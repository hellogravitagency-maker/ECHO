package com.spotify.clone.ui.library

import com.spotify.clone.core.model.songCount
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Podcasts
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.core.content.ContextCompat
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.PinnedLibraryStore
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.data.export.PlaylistExporter
import com.spotify.clone.core.data.import.CsvPlaylistImporter
import com.spotify.clone.core.data.import.SpotifyPlaylistImporter
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoArtistAvatar
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoEmptyState
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoShelfHeader
import com.spotify.clone.core.designsystem.EchoLargeTitleScaffold
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoSearchField
import com.spotify.clone.core.designsystem.EchoShelfCard
import com.spotify.clone.core.designsystem.EchoShelfShape
import com.spotify.clone.core.designsystem.EchoTrackRow
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.GenreAlbumCreator
import com.spotify.clone.core.download.TrackDownloadManager
import com.spotify.clone.ui.common.adaptiveContentWidth
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.TasteBlendSheetHost
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.library.sections.AddAlbumSheet
import com.spotify.clone.ui.library.sections.ArtistMenuSheet
import com.spotify.clone.ui.library.sections.CreateSheet
import com.spotify.clone.ui.library.sections.DeletePlaylistAlert
import com.spotify.clone.ui.library.sections.EditPlaylistAlert
import com.spotify.clone.ui.library.sections.ImportAlert
import com.spotify.clone.ui.library.sections.NewPlaylistAlert
import com.spotify.clone.ui.library.sections.PlaylistMenuSheet
import com.spotify.clone.ui.library.sections.PodcastSheet
import com.spotify.clone.ui.library.sections.QualitySheet
import com.spotify.clone.ui.library.sections.SortSheet
import com.spotify.clone.ui.library.sections.librarySection
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import com.spotify.clone.ui.podcast.PodcastCatalog
import com.spotify.clone.ui.podcast.PodcastProgressStore
import com.spotify.clone.ui.podcast.PodcastShow
import com.spotify.clone.ui.shell.FloatingNavDefaults
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private sealed interface PinnedLibraryEntry {
    val pinKey: String
    val title: String
    val subtitle: String

    data class PinnedPlaylist(val playlist: Playlist, override val pinKey: String) : PinnedLibraryEntry {
        override val title: String get() = playlist.name
        override val subtitle: String get() = "Playlist · ${songCount(playlist.tracks.size)}"
    }

    data class PinnedArtist(val name: String, val avatarUrl: String, override val pinKey: String) : PinnedLibraryEntry {
        override val title: String get() = name
        override val subtitle: String get() = "Artist"
    }

    data class PinnedAlbum(val album: Playlist, override val pinKey: String) : PinnedLibraryEntry {
        override val title: String get() = album.name
        override val subtitle: String get() = "Album · ${album.ownerName}"
    }

    data class PinnedPodcast(val show: PodcastShow, override val pinKey: String) : PinnedLibraryEntry {
        override val title: String get() = show.title
        override val subtitle: String get() = "Podcast · ${show.host}"
    }
}

private val filterTabs = listOf("All", "Playlists", "Artists", "Albums", "Podcasts", "Downloaded", "Local")

/**
 * Your Library (spec 5.4): large title + [Search] [+Create], chip filter, sort/view strip, then per
 * category a tappable shelf header with at most five plain rows (or the full list when filtered).
 */
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onPlaylistClick: (String) -> Unit,
    onSettingsClick: () -> Unit = {},
    onArtistClick: ((String) -> Unit)? = null,
    onOpenGenerator: () -> Unit = {},
    scrollToTopTrigger: Long = 0L,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val s = Echo.spacing
    val state by viewModel.uiState.collectAsState()

    val musicController = remember { MusicController.getInstance(context) }
    val playbackState by musicController.playbackState.collectAsState()
    val downloadManager = remember { TrackDownloadManager.getInstance(context) }
    val downloadedTrackIds by downloadManager.downloadedTrackIds.collectAsState()
    val activeDownloads by downloadManager.activeDownloads.collectAsState()
    val downloadQuality by downloadManager.downloadQuality.collectAsState()

    val pinnedIds by PinnedLibraryStore.pinnedIds.collectAsState()
    val followedArtistsSet by UserProfileManager.favoriteArtists.collectAsState()
    val podcastSubscribedIds by PodcastProgressStore.subscribedShowIds.collectAsState()
    val podcastProgressMap by PodcastProgressStore.progressMap.collectAsState()

    LaunchedEffect(Unit) {
        PinnedLibraryStore.init(context)
        PodcastProgressStore.init(context)
    }

    val favIds = remember(state.likedTracks) { state.likedTracks.mapTo(HashSet()) { it.id } }
    val downloadedTracks = remember(downloadedTrackIds, favIds) {
        downloadManager.getAllDownloadedTracks().map { t ->
            val fav = t.id in favIds
            if (t.isFavorite == fav) t else t.copy(isFavorite = fav)
        }
    }

    var showCreateSheet by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showAddAlbumSheet by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showTasteBlendSheet by remember { mutableStateOf(false) }
    var playlistContextMenuTarget by remember { mutableStateOf<Playlist?>(null) }
    var artistContextMenuTarget by remember { mutableStateOf<String?>(null) }
    var playlistToEdit by remember { mutableStateOf<Playlist?>(null) }
    var editPlaylistName by remember { mutableStateOf("") }
    var editPlaylistDesc by remember { mutableStateOf("") }
    var playlistToDelete by remember { mutableStateOf<Playlist?>(null) }
    var selectedTrackForOptions by remember { mutableStateOf<Track?>(null) }
    var selectedPodcastShow by remember { mutableStateOf<PodcastShow?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }
    var spotifyImportUrl by remember { mutableStateOf("") }
    var isImporting by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    fun toast(msg: String, long: Boolean = false) =
        Toast.makeText(context, msg, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    val importFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            isImporting = true
            coroutineScope.launch {
                val res = CsvPlaylistImporter(context).importFromUri(uri, saveToLibrary = true)
                isImporting = false
                res.onSuccess { imported ->
                    showImportDialog = false
                    toast("Imported ${imported.importedCount} tracks (${imported.format.name})")
                }.onFailure { err -> toast("Import failed: ${err.message}") }
            }
        }
    }

    val libQuery = state.searchQuery.trim().lowercase()

    val sortedPlaylists = remember(state.playlists, libQuery, state.sortBy, pinnedIds) {
        val base = if (libQuery.isBlank()) state.playlists else state.playlists.filter {
            it.name.lowercase().contains(libQuery) ||
                it.description.lowercase().contains(libQuery) ||
                it.tracks.any { t -> t.title.lowercase().contains(libQuery) || t.artistName.lowercase().contains(libQuery) }
        }
        val sorted = when (state.sortBy) {
            LibrarySort.RECENT -> base
            LibrarySort.ALPHABETICAL -> base.sortedBy { it.name.lowercase() }
            LibrarySort.CREATOR -> base.sortedBy { it.ownerName.lowercase() }
            LibrarySort.TRACK_COUNT -> base.sortedByDescending { it.tracks.size }
        }
        sorted.sortedByDescending { it.id in pinnedIds }
    }

    val followedArtistsList = remember(followedArtistsSet, libQuery, pinnedIds) {
        followedArtistsSet.toList()
            .filter { libQuery.isBlank() || it.lowercase().contains(libQuery) }
            .sortedBy { it.lowercase() }
            .sortedByDescending { PinnedLibraryStore.artistPinKey(it) in pinnedIds }
    }

    val artistAvatars = remember(followedArtistsList) {
        followedArtistsList.associateWith { name ->
            SampleCatalog.sampleArtists.find { it.name.equals(name, ignoreCase = true) }?.avatarUrl
                ?: WorldOnboardingCatalog.findOnboardingArtist(name)?.avatarUrl
                ?: ""
        }
    }
    val artistFallbacks = remember(followedArtistsList, state.likedTracks, state.albums, state.playlists) {
        followedArtistsList.associateWith { name ->
            state.likedTracks.firstOrNull { it.coverArtUrl.isNotBlank() && it.artistName.contains(name, ignoreCase = true) }?.coverArtUrl
                ?: state.albums.firstOrNull { it.coverArtUrl.isNotBlank() && it.ownerName.contains(name, ignoreCase = true) }?.coverArtUrl
                ?: state.playlists.asSequence().flatMap { it.tracks.asSequence() }
                    .firstOrNull { it.coverArtUrl.isNotBlank() && it.artistName.contains(name, ignoreCase = true) }?.coverArtUrl
                ?: ""
        }
    }

    val filteredAlbums = remember(state.albums, libQuery, state.sortBy, pinnedIds) {
        val base = if (libQuery.isBlank()) state.albums else state.albums.filter {
            it.name.lowercase().contains(libQuery) || it.ownerName.lowercase().contains(libQuery)
        }
        val sorted = when (state.sortBy) {
            LibrarySort.RECENT -> base
            LibrarySort.ALPHABETICAL -> base.sortedBy { it.name.lowercase() }
            LibrarySort.CREATOR -> base.sortedBy { it.ownerName.lowercase() }
            LibrarySort.TRACK_COUNT -> base.sortedByDescending { it.tracks.size }
        }
        sorted.sortedByDescending { PinnedLibraryStore.albumPinKey(it.id) in pinnedIds }
    }

    val filteredPodcasts = remember(PodcastCatalog.shows, podcastSubscribedIds, libQuery) {
        PodcastCatalog.shows
            .filter { libQuery.isBlank() || it.title.lowercase().contains(libQuery) || it.host.lowercase().contains(libQuery) }
            .sortedByDescending { it.id in podcastSubscribedIds }
    }

    fun List<Track>.filteredSorted(): List<Track> {
        val base = if (libQuery.isBlank()) this else filter {
            it.title.lowercase().contains(libQuery) || it.artistName.lowercase().contains(libQuery)
        }
        return when (state.sortBy) {
            LibrarySort.ALPHABETICAL -> base.sortedBy { it.title.lowercase() }
            LibrarySort.CREATOR -> base.sortedBy { it.artistName.lowercase() }
            else -> base
        }
    }
    val filteredDownloads = remember(downloadedTracks, libQuery, state.sortBy) { downloadedTracks.filteredSorted() }
    val filteredLocal = remember(state.localTracks, libQuery, state.sortBy) { state.localTracks.filteredSorted() }

    val pinnedEntries = remember(
        pinnedIds, sortedPlaylists, followedArtistsList, artistAvatars, filteredAlbums, filteredPodcasts, state.selectedFilter,
    ) {
        buildList {
            if (state.selectedFilter == "All" || state.selectedFilter == "Playlists") {
                sortedPlaylists.filter { it.id in pinnedIds }.forEach { add(PinnedLibraryEntry.PinnedPlaylist(it, it.id)) }
            }
            if (state.selectedFilter == "All" || state.selectedFilter == "Artists") {
                followedArtistsList.forEach { name ->
                    val pk = PinnedLibraryStore.artistPinKey(name)
                    if (pk in pinnedIds) add(PinnedLibraryEntry.PinnedArtist(name, artistAvatars[name].orEmpty(), pk))
                }
            }
            if (state.selectedFilter == "All" || state.selectedFilter == "Albums") {
                filteredAlbums.forEach { album ->
                    val pk = PinnedLibraryStore.albumPinKey(album.id)
                    if (pk in pinnedIds) add(PinnedLibraryEntry.PinnedAlbum(album, pk))
                }
            }
            if (state.selectedFilter == "All" || state.selectedFilter == "Podcasts") {
                filteredPodcasts.forEach { show ->
                    val pk = PinnedLibraryStore.podcastPinKey(show.id)
                    if (pk in pinnedIds) add(PinnedLibraryEntry.PinnedPodcast(show, pk))
                }
            }
        }
    }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            AudioRepository.notifyAudioPermissionGranted()
            viewModel.dispatch(LibraryEvent.ScanLocalAudio)
        } else {
            toast("Audio storage permission is needed to scan local tracks")
        }
    }
    fun scanLocal() {
        val hasPerm = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) viewModel.dispatch(LibraryEvent.ScanLocalAudio) else audioPermissionLauncher.launch(audioPermission)
    }

    LaunchedEffect(Unit) {
        if (state.localTracks.isEmpty() && !state.isScanningLocal) viewModel.scanLocalFiles(forceRefresh = false)
    }

    val listState = rememberLazyListState()
    val topGenre = remember(state.likedTracks) { EchoRecommendationEngine.getTopPreferredGenre(emptyList(), state.likedTracks) }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0L) listState.animateScrollToItem(0)
    }

    val filter = state.selectedFilter
    val allView = filter == "All"
    val showPlaylists = allView || filter == "Playlists"
    val showArtists = (allView && followedArtistsList.isNotEmpty()) || filter == "Artists"
    val showAlbums = (allView && filteredAlbums.isNotEmpty()) || filter == "Albums"
    val showPodcasts = (allView && podcastSubscribedIds.isNotEmpty()) || filter == "Podcasts"
    val showDownloads = (allView && downloadedTracks.isNotEmpty()) || filter == "Downloaded"
    val showLocal = (allView && state.localTracks.isNotEmpty()) || filter == "Local"

    fun cover(p: Playlist) = p.coverArtUrl.ifBlank { p.tracks.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty() }
    fun togglePin(key: String, name: String) {
        toast(if (PinnedLibraryStore.togglePin(key)) "Pinned $name" else "Unpinned $name")
    }
    val bottom = maxOf(FloatingNavDefaults.contentBottomPadding(), LocalMiniPlayerScrollClearance.current + safeDrawingBottomPadding() + s.s6)

    @Composable
    fun art(url: String, seed: String) = EchoArtworkImage(
        imageUrl = url,
        contentDescription = null,
        seedKey = seed,
        modifier = Modifier.size(s.artRowLarge),
        cornerRadius = Echo.radius.r8,
    )

    @Composable
    fun moreButton(label: String, onClick: () -> Unit) =
        EchoIconButton(Icons.Filled.MoreHoriz, label, onClick, tint = Echo.colors.textSecondary)

    Box(
        modifier = modifier.fillMaxSize().background(Echo.colors.bg),
        contentAlignment = Alignment.TopCenter,
    ) {
        EchoLargeTitleScaffold(
            title = "Library",
            listState = listState,
            modifier = Modifier.adaptiveContentWidth(),
            actions = {
                EchoIconButton(Icons.Filled.Search, "Search library", { viewModel.dispatch(LibraryEvent.SetSearchVisible(!state.isSearchVisible)) }, EchoIconButtonStyle.Tinted)
                EchoIconButton(Icons.Filled.Add, "Create", { showCreateSheet = true }, EchoIconButtonStyle.Tinted)
                EchoIconButton(Icons.Outlined.Settings, "Settings", onSettingsClick, EchoIconButtonStyle.Tinted)
            },
        ) { padding ->
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = bottom),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "filter_chips") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = s.screenMargin),
                        horizontalArrangement = Arrangement.spacedBy(s.s2),
                    ) {
                        items(filterTabs, key = { it }) { label ->
                            EchoChip(label, filter == label, { viewModel.dispatch(LibraryEvent.SelectFilter(label)) })
                        }
                    }
                }

                item(key = "library_search") {
                    val reduced = LocalReducedMotion.current
                    AnimatedVisibility(
                        visible = state.isSearchVisible,
                        enter = if (reduced) fadeIn(tween(EchoMotion.ReducedMotionFade)) else fadeIn(EchoMotion.effectsFast()) + expandVertically(EchoMotion.snappy()),
                        exit = fadeOut(tween(EchoMotion.DurationPress)) + if (reduced) androidx.compose.animation.ExitTransition.None else shrinkVertically(tween(EchoMotion.DurationPress)),
                    ) {
                        EchoSearchField(
                            value = state.searchQuery,
                            onValueChange = { viewModel.dispatch(LibraryEvent.SearchQueryChanged(it)) },
                            placeholder = "Search your library",
                            focused = true,
                            modifier = Modifier.padding(horizontal = s.screenMargin, vertical = s.s2),
                            onCancel = { viewModel.dispatch(LibraryEvent.SetSearchVisible(false)) },
                        )
                    }
                }

                item(key = "sort_and_view_bar") {
                    Row(
                        Modifier.fillMaxWidth().padding(start = s.s3, end = s.s2),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EchoButton(
                            state.sortBy.label,
                            { showSortMenu = true },
                            style = EchoButtonStyle.Plain,
                            size = EchoButtonSize.Compact,
                            leadingIcon = Icons.AutoMirrored.Rounded.Sort,
                        )
                        EchoIconButton(
                            icon = if (state.isGridView) Icons.AutoMirrored.Filled.FormatListBulleted else Icons.Outlined.GridView,
                            contentDescription = if (state.isGridView) "Switch to list view" else "Switch to grid view",
                            onClick = { viewModel.dispatch(LibraryEvent.ToggleViewMode) },
                            tint = Echo.colors.textSecondary,
                        )
                    }
                }

                if (allView && libQuery.isBlank()) {
                    item(key = "liked_songs", contentType = "pinned_tile") {
                        EchoRow(
                            leading = {
                                Box(
                                    Modifier
                                        .size(s.artRowLarge)
                                        .clip(Echo.shapes.squircle(Echo.radius.r8))
                                        .background(Echo.colors.accent),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Filled.Favorite, null, tint = Echo.colors.onAccent, modifier = Modifier.size(s.iconDefault)) }
                            },
                            title = "Liked Songs",
                            subtitle = "${songCount(state.likedTracks.size)}",
                            onClick = { onPlaylistClick("pl_liked_songs") },
                        )
                    }
                    item(key = "instant_radio", contentType = "pinned_tile") {
                        EchoRow(
                            leading = {
                                Box(
                                    Modifier.size(s.artRowLarge).clip(Echo.shapes.squircle(Echo.radius.r8)).background(Echo.colors.fill),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Filled.AutoAwesome, null, tint = Echo.colors.accent, modifier = Modifier.size(s.iconDefault)) }
                            },
                            title = "${topGenre.shortLabel} Mix",
                            subtitle = "Instant radio",
                            onClick = {
                                musicController.playGenreRadio(topGenre)
                                toast("Playing ${topGenre.shortLabel} Mix")
                            },
                        )
                    }
                }

                if (pinnedEntries.isNotEmpty()) {
                    item(key = "pinned_hdr") {
                        EchoShelfHeader("Pinned", modifier = Modifier.padding(top = s.s5))
                    }
                    itemsIndexed(pinnedEntries, key = { _, e -> "pin_${e.pinKey}" }) { idx, entry ->
                        EchoRow(
                            leading = {
                                when (entry) {
                                    is PinnedLibraryEntry.PinnedArtist -> EchoArtistAvatar(entry.name, entry.avatarUrl, size = s.artRowLarge)
                                    is PinnedLibraryEntry.PinnedPlaylist -> art(cover(entry.playlist), entry.title)
                                    is PinnedLibraryEntry.PinnedAlbum -> art(entry.album.coverArtUrl, entry.title)
                                    is PinnedLibraryEntry.PinnedPodcast -> art(entry.show.coverUrl, entry.title)
                                }
                            },
                            title = entry.title,
                            subtitle = entry.subtitle,
                            showSeparator = idx < pinnedEntries.lastIndex,
                            onClick = {
                                when (entry) {
                                    is PinnedLibraryEntry.PinnedPlaylist -> onPlaylistClick(entry.playlist.id)
                                    is PinnedLibraryEntry.PinnedArtist -> onArtistClick?.invoke(entry.name)
                                    is PinnedLibraryEntry.PinnedAlbum -> onPlaylistClick(entry.album.id)
                                    is PinnedLibraryEntry.PinnedPodcast -> selectedPodcastShow = entry.show
                                }
                            },
                            onLongClick = {
                                PinnedLibraryStore.setPinned(entry.pinKey, false)
                                toast("Unpinned ${entry.title}")
                            },
                            trailing = { Icon(Icons.Filled.PushPin, "Pinned", tint = Echo.colors.accent, modifier = Modifier.padding(end = s.s3).size(s.iconInline)) },
                        )
                    }
                }

                if (showPlaylists) {
                    librarySection(
                        key = "pl", title = "Playlists", data = sortedPlaylists, allView = allView,
                        onOpen = { viewModel.dispatch(LibraryEvent.SelectFilter("Playlists")) },
                        grid = state.isGridView, itemKey = { it.id },
                        empty = {
                            EchoEmptyState(
                                icon = Icons.Outlined.LibraryMusic,
                                title = if (libQuery.isBlank()) "Create your first playlist" else "No matching playlists",
                                message = if (libQuery.isBlank()) "Organize your favorite songs, build an AI mix, or import from Spotify." else "Try another search term.",
                                action = if (libQuery.isBlank()) EchoAction("New Playlist", { showCreateSheet = true }) else null,
                            )
                        },
                        cell = { p, w ->
                            EchoShelfCard(p.name, "${songCount(p.tracks.size)}", cover(p), { onPlaylistClick(p.id) }, { playlistContextMenuTarget = p }, width = w)
                        },
                    ) { p, sep ->
                        EchoRow(
                            leading = { art(cover(p), p.name) },
                            title = p.name,
                            subtitle = (if (p.id in pinnedIds) "Pinned · " else "") + songCount(p.tracks.size),
                            showSeparator = sep,
                            onClick = { onPlaylistClick(p.id) },
                            onLongClick = { playlistContextMenuTarget = p },
                            trailing = { moreButton("Playlist options") { playlistContextMenuTarget = p } },
                        )
                    }
                }

                if (showArtists) {
                    librarySection(
                        key = "art", title = "Artists", data = followedArtistsList, allView = allView,
                        onOpen = { viewModel.dispatch(LibraryEvent.SelectFilter("Artists")) },
                        grid = state.isGridView, itemKey = { it.lowercase() },
                        empty = {
                            EchoEmptyState(
                                icon = Icons.Outlined.Person,
                                title = "No followed artists yet",
                                message = "Follow artists on their page to keep up with their top songs and releases here.",
                            )
                        },
                        cell = { name, _ ->
                            EchoShelfCard(
                                title = name,
                                subtitle = null,
                                artworkUrl = artistAvatars[name].orEmpty(),
                                onClick = { onArtistClick?.invoke(name) },
                                onLongClick = { artistContextMenuTarget = name },
                                shape = EchoShelfShape.Circle,
                                fallbackArtworkUrl = artistFallbacks[name].orEmpty(),
                            )
                        },
                    ) { name, sep ->
                        EchoRow(
                            leading = { EchoArtistAvatar(name, artistAvatars[name].orEmpty(), size = s.artRowLarge, fallbackUrl = artistFallbacks[name].orEmpty()) },
                            title = name,
                            subtitle = if (PinnedLibraryStore.artistPinKey(name) in pinnedIds) "Pinned · Artist" else "Artist",
                            showSeparator = sep,
                            onClick = { onArtistClick?.invoke(name) },
                            onLongClick = { artistContextMenuTarget = name },
                            trailing = { moreButton("Artist options") { artistContextMenuTarget = name } },
                        )
                    }
                }

                if (showAlbums) {
                    if (!allView) {
                        item(key = "albums_add") {
                            EchoButton("Add Album", { showAddAlbumSheet = true }, style = EchoButtonStyle.Plain, size = EchoButtonSize.Compact, leadingIcon = Icons.Filled.Add, modifier = Modifier.padding(start = s.s3))
                        }
                    }
                    librarySection(
                        key = "alb", title = "Albums", data = filteredAlbums, allView = allView,
                        onOpen = { viewModel.dispatch(LibraryEvent.SelectFilter("Albums")) },
                        grid = state.isGridView, itemKey = { it.id },
                        empty = {
                            if (state.isLoadingAlbums) {
                                Box(Modifier.fillMaxWidth().padding(vertical = s.s6), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(s.space20), strokeWidth = s.space2, color = Echo.colors.textSecondary)
                                }
                            } else {
                                EchoEmptyState(
                                    icon = Icons.Outlined.Album,
                                    title = "No albums yet",
                                    message = "Add an album or build a genre-synced album from your library.",
                                    action = EchoAction("Add Album", { showAddAlbumSheet = true }),
                                )
                            }
                        },
                        cell = { a, w ->
                            EchoShelfCard(a.name, a.ownerName, a.coverArtUrl, { onPlaylistClick(a.id) }, { togglePin(PinnedLibraryStore.albumPinKey(a.id), a.name) }, width = w)
                        },
                    ) { album, sep ->
                        val pk = PinnedLibraryStore.albumPinKey(album.id)
                        val albGenre = remember(album.id, album.tracks) {
                            EchoRecommendationEngine.dominantGenreOf(album.tracks, "${album.name} ${album.ownerName}")
                        }
                        EchoRow(
                            leading = { art(album.coverArtUrl, album.name) },
                            title = album.name,
                            subtitle = buildString {
                                if (pk in pinnedIds) append("Pinned · ")
                                append(album.ownerName)
                                if (albGenre != MusicGenre.ALL) append(" · ${albGenre.shortLabel}")
                                if (album.tracks.isNotEmpty()) append(" · ${songCount(album.tracks.size)}")
                            },
                            showSeparator = sep,
                            onClick = { onPlaylistClick(album.id) },
                            onLongClick = { togglePin(pk, album.name) },
                        )
                    }
                }

                if (showPodcasts) {
                    librarySection(
                        key = "pod", title = "Podcasts & Shows", data = filteredPodcasts, allView = allView,
                        onOpen = { viewModel.dispatch(LibraryEvent.SelectFilter("Podcasts")) },
                        grid = false, itemKey = { it.id },
                        empty = {
                            EchoEmptyState(
                                icon = Icons.Outlined.Podcasts,
                                title = "No matching podcasts",
                                message = "Try another search or browse Podcasts from Home.",
                            )
                        },
                    ) { show, sep ->
                        val inProgress = show.episodes.any { ep ->
                            val p = podcastProgressMap[ep.id]
                            p != null && p.positionMs > 0L && !p.isCompleted
                        }
                        EchoRow(
                            leading = { art(show.coverUrl, show.title) },
                            title = show.title,
                            subtitle = buildString {
                                append(show.host)
                                if (show.id in podcastSubscribedIds) append(" · Subscribed")
                                if (inProgress) append(" · In progress")
                            },
                            showSeparator = sep,
                            onClick = { selectedPodcastShow = show },
                            onLongClick = { togglePin(PinnedLibraryStore.podcastPinKey(show.id), show.title) },
                        )
                    }
                }

                if (showDownloads) {
                    if (filter == "Downloaded" || activeDownloads.isNotEmpty()) {
                        item(key = "downloads_group") {
                            EchoGroupSection(modifier = Modifier.padding(top = s.s3)) {
                                row(
                                    Icons.Outlined.DownloadForOffline, "Offline audio quality",
                                    value = downloadQuality.label, onClick = { showQualityDialog = true },
                                )
                                if (activeDownloads.isNotEmpty()) {
                                    val avg = activeDownloads.values.average().toFloat().coerceIn(0f, 1f)
                                    row(
                                        Icons.Outlined.DownloadForOffline,
                                        "Downloading ${activeDownloads.size} ${if (activeDownloads.size == 1) "song" else "songs"}",
                                        trailing = {
                                            LinearProgressIndicator(
                                                progress = { avg },
                                                color = Echo.colors.accent,
                                                trackColor = Echo.colors.fill,
                                                modifier = Modifier.width(s.s10).clip(Echo.shapes.pill),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (filter == "Downloaded" && filteredDownloads.isNotEmpty()) {
                        item(key = "downloads_play_all") {
                            EchoButton(
                                "Play All", { musicController.playTrack(filteredDownloads.first(), filteredDownloads) },
                                style = EchoButtonStyle.Plain, size = EchoButtonSize.Compact, modifier = Modifier.padding(start = s.s3),
                            )
                        }
                    }
                    librarySection(
                        key = "dl", title = "Downloaded", data = filteredDownloads, allView = allView,
                        onOpen = { viewModel.dispatch(LibraryEvent.SelectFilter("Downloaded")) },
                        grid = false, itemKey = { it.id },
                        empty = {
                            EchoEmptyState(
                                icon = Icons.Outlined.DownloadForOffline,
                                title = "No offline downloads yet",
                                message = "Download any song or playlist to listen anywhere without an internet connection.",
                            )
                        },
                    ) { track, sep ->
                        EchoRow(
                            leading = { art(track.coverArtUrl, track.title) },
                            title = track.title,
                            subtitle = track.artistName,
                            active = playbackState.currentTrack?.id == track.id,
                            showSeparator = sep,
                            onClick = { musicController.playTrack(track, filteredDownloads) },
                            onLongClick = { selectedTrackForOptions = track },
                            trailing = {
                                EchoIconButton(Icons.Filled.DeleteOutline, "Remove download", {
                                    downloadManager.removeTrackDownload(track.id)
                                    toast("Removed from downloads")
                                }, tint = Echo.colors.textSecondary)
                            },
                        )
                    }
                }

                if (showLocal) {
                    if (filter == "Local") {
                        item(key = "local_actions") {
                            Row(Modifier.fillMaxWidth().padding(start = s.s3, end = s.s2), verticalAlignment = Alignment.CenterVertically) {
                                if (filteredLocal.isNotEmpty()) {
                                    EchoButton("Play All", { musicController.playTrack(filteredLocal.first(), filteredLocal) }, style = EchoButtonStyle.Plain, size = EchoButtonSize.Compact)
                                }
                                Box(Modifier.weight(1f))
                                if (state.isScanningLocal) {
                                    CircularProgressIndicator(Modifier.size(s.space20), strokeWidth = s.space2, color = Echo.colors.textSecondary)
                                } else {
                                    EchoIconButton(Icons.Outlined.Refresh, "Rescan local audio", { scanLocal() }, tint = Echo.colors.accent)
                                }
                            }
                        }
                    }
                    librarySection(
                        key = "loc", title = "On This Device", data = filteredLocal, allView = allView,
                        onOpen = { viewModel.dispatch(LibraryEvent.SelectFilter("Local")) },
                        grid = false, itemKey = { it.id },
                        empty = {
                            if (!state.isScanningLocal) {
                                EchoEmptyState(
                                    icon = Icons.Outlined.AudioFile,
                                    title = "No local audio files found",
                                    message = "Scan your device storage to play local MP3, FLAC, or M4A music.",
                                    action = EchoAction("Scan Device", { scanLocal() }),
                                )
                            }
                        },
                    ) { track, sep ->
                        EchoTrackRow(
                            track = track,
                            isPlaying = playbackState.currentTrack?.id == track.id,
                            onClick = { musicController.playTrack(track, filteredLocal) },
                            onMore = { selectedTrackForOptions = track },
                            showSeparator = sep,
                        )
                    }
                }
            }
        }
    }

    if (showSortMenu) {
        SortSheet(state.sortBy, { viewModel.dispatch(LibraryEvent.SelectSort(it)); showSortMenu = false }, { showSortMenu = false })
    }

    if (showCreateSheet) {
        CreateSheet(
            onDismiss = { showCreateSheet = false },
            onNewPlaylist = { showCreateSheet = false; showCreatePlaylistDialog = true },
            onAddAlbum = { showCreateSheet = false; showAddAlbumSheet = true },
            onGenerator = { showCreateSheet = false; onOpenGenerator() },
            onTasteBlend = { showCreateSheet = false; showTasteBlendSheet = true },
            onImport = { showCreateSheet = false; showImportDialog = true },
        )
    }

    if (showTasteBlendSheet) {
        val repository = remember(context) { AudioRepository(context) }
        var recentTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
        var extraCatalog by remember { mutableStateOf<List<Track>>(emptyList()) }
        LaunchedEffect(Unit) {
            recentTracks = runCatching { repository.getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
            val fresh = runCatching { repository.getBestNewSongs() }.getOrDefault(emptyList()).take(20)
            val top = runCatching { repository.getMostPlayedChart(limit = 20) }.getOrDefault(emptyList())
            extraCatalog = (fresh + top).distinctBy { it.id }
        }
        val pool = remember(state.likedTracks, state.localTracks, state.playlists, recentTracks, extraCatalog) {
            (extraCatalog + state.likedTracks + recentTracks + state.localTracks + state.playlists.flatMap { it.tracks })
                .distinctBy { it.id }
        }
        TasteBlendSheetHost(
            favorites = state.likedTracks,
            recentlyPlayed = recentTracks,
            catalogPool = pool,
            onPlayTracks = { track, queue -> musicController.playTrack(track, queue) },
            onSaveBlend = { blendResult ->
                viewModel.dispatch(
                    LibraryEvent.CreatePlaylistWithTracks(
                        name = blendResult.blendedPlaylist.name,
                        description = blendResult.blendedPlaylist.description,
                        tracks = blendResult.blendedPlaylist.tracks,
                    ),
                )
                toast("Saved \"${blendResult.blendedPlaylist.name}\" to Library")
            },
            onDismiss = { showTasteBlendSheet = false },
        )
    }

    playlistContextMenuTarget?.let { pl ->
        PlaylistMenuSheet(
            playlist = pl,
            isPinned = pl.id in pinnedIds,
            onDismiss = { playlistContextMenuTarget = null },
            onPin = { PinnedLibraryStore.togglePin(pl.id); playlistContextMenuTarget = null },
            onEdit = {
                editPlaylistName = pl.name
                editPlaylistDesc = pl.description
                playlistToEdit = pl
                playlistContextMenuTarget = null
            },
            onShareLink = {
                playlistContextMenuTarget = null
                val shareIntent = PlaylistExporter.createLinkShareIntent(pl)
                context.startActivity(Intent.createChooser(shareIntent, "Share ${pl.name}"))
            },
            onCopyLink = {
                playlistContextMenuTarget = null
                clipboard.setText(AnnotatedString(PlaylistExporter.buildShareLink(pl)))
                toast("Playlist link copied")
            },
            onDelete = { playlistToDelete = pl; playlistContextMenuTarget = null },
        )
    }

    artistContextMenuTarget?.let { artistName ->
        val pk = PinnedLibraryStore.artistPinKey(artistName)
        ArtistMenuSheet(
            name = artistName,
            isPinned = pk in pinnedIds,
            onDismiss = { artistContextMenuTarget = null },
            onPin = { PinnedLibraryStore.togglePin(pk); artistContextMenuTarget = null },
            onRadio = {
                artistContextMenuTarget = null
                coroutineScope.launch {
                    val tracks = runCatching { AudioRepository(context).search(artistName) }.getOrDefault(emptyList())
                    if (tracks.isNotEmpty()) musicController.playSameGenreRadio(tracks.first()) else toast("No radio tracks found")
                }
            },
            onUnfollow = {
                UserProfileManager.toggleFavoriteArtist(artistName)
                EchoRecommendationEngine.toggleFollowedArtist(artistName, false)
                AudioRepository.forceInvalidateHomeCache()
                PinnedLibraryStore.setPinned(pk, false)
                artistContextMenuTarget = null
            },
        )
    }

    selectedPodcastShow?.let { show ->
        PodcastSheet(
            show = show,
            isSubscribed = show.id in podcastSubscribedIds,
            progressOf = { ep -> podcastProgressMap[ep.id]?.takeIf { it.positionMs > 0L }?.fraction },
            onDismiss = { selectedPodcastShow = null },
            onToggleSubscribe = { PodcastProgressStore.toggleSubscribe(show.id) },
            onEpisode = { ep ->
                val epTracks = show.episodes.map { PodcastCatalog.episodeToTrack(show, it) }
                val idx = show.episodes.indexOfFirst { it.id == ep.id }.coerceAtLeast(0)
                val target = epTracks.getOrNull(idx) ?: PodcastCatalog.episodeToTrack(show, ep)
                val prog = podcastProgressMap[ep.id]
                val resumePos = (prog?.positionMs ?: 0L).takeIf { prog?.isCompleted != true } ?: 0L
                musicController.playTrack(target, epTracks.ifEmpty { listOf(target) }, startPositionMs = resumePos)
                selectedPodcastShow = null
            },
        )
    }

    if (showAddAlbumSheet) {
        val detectedPlayedGenre = remember(playbackState.currentTrack, state.likedTracks) {
            GenreAlbumCreator.detectPlayedSongsGenre(currentTrack = playbackState.currentTrack, favorites = state.likedTracks)
        }
        AddAlbumSheet(
            detectedPlayedGenre = detectedPlayedGenre,
            searchResults = state.albumSearchResults,
            isSearching = state.isSearchingAlbums,
            savedAlbumNames = state.albums.mapTo(HashSet()) { it.name.lowercase().trim() },
            onSearch = { query -> viewModel.dispatch(LibraryEvent.SearchCatalogAlbums(query)) },
            onCreateAlbum = { albumName, genre ->
                val resolvedGenre = if (genre == MusicGenre.ALL) detectedPlayedGenre else genre
                val finalTitle = albumName.trim().ifBlank { "${resolvedGenre.displayName} Edition" }
                viewModel.dispatch(
                    LibraryEvent.CreateGenreAlbum(
                        targetGenre = resolvedGenre,
                        customName = finalTitle,
                        seedTrack = playbackState.currentTrack,
                    ),
                )
                showAddAlbumSheet = false
                viewModel.dispatch(LibraryEvent.SelectFilter("Albums"))
                toast("Packing max ${resolvedGenre.shortLabel} songs into \"$finalTitle\"...", long = true)
            },
            onSaveCatalogAlbum = { album ->
                viewModel.dispatch(LibraryEvent.AddExistingAlbum(album))
                viewModel.dispatch(LibraryEvent.SelectFilter("Albums"))
                toast("Added \"${album.name}\" to Albums")
            },
            onDismiss = {
                viewModel.dispatch(LibraryEvent.SearchCatalogAlbums(""))
                showAddAlbumSheet = false
            },
        )
    }

    if (showCreatePlaylistDialog) {
        NewPlaylistAlert(
            name = newPlaylistName,
            onNameChange = { newPlaylistName = it },
            onDismiss = { showCreatePlaylistDialog = false },
            onCreate = {
                if (newPlaylistName.isNotBlank()) {
                    viewModel.dispatch(LibraryEvent.CreatePlaylist(newPlaylistName))
                    newPlaylistName = ""
                    showCreatePlaylistDialog = false
                }
            },
        )
    }

    playlistToEdit?.let { pl ->
        EditPlaylistAlert(
            name = editPlaylistName,
            description = editPlaylistDesc,
            onNameChange = { editPlaylistName = it },
            onDescriptionChange = { editPlaylistDesc = it },
            onDismiss = { playlistToEdit = null },
            onSave = {
                if (editPlaylistName.isNotBlank()) {
                    viewModel.dispatch(LibraryEvent.RenamePlaylist(pl.id, editPlaylistName, editPlaylistDesc))
                    playlistToEdit = null
                }
            },
        )
    }

    playlistToDelete?.let { pl ->
        DeletePlaylistAlert(
            name = pl.name,
            onDismiss = { playlistToDelete = null },
            onDelete = {
                viewModel.dispatch(LibraryEvent.DeletePlaylist(pl.id))
                playlistToDelete = null
            },
        )
    }

    selectedTrackForOptions?.let { track ->
        TrackOptionsBottomSheet(
            track = track,
            musicController = musicController,
            onDismiss = { selectedTrackForOptions = null },
            onViewArtist = onArtistClick,
        )
    }

    if (showImportDialog) {
        ImportAlert(
            url = spotifyImportUrl,
            isImporting = isImporting,
            onUrlChange = { spotifyImportUrl = it },
            onPickFile = {
                importFileLauncher.launch(
                    arrayOf("text/csv", "text/comma-separated-values", "audio/x-mpegurl", "application/vnd.apple.mpegurl", "text/plain", "*/*"),
                )
            },
            onDismiss = { showImportDialog = false },
            onImport = {
                val input = spotifyImportUrl.trim()
                val echoPrefixes = listOf(
                    "https://hellogravitagency-maker.github.io/ECHO/playlist/",
                    "http://hellogravitagency-maker.github.io/ECHO/playlist/",
                    "https://echomusic.app/playlist/",
                    "https://echo.music/playlist/",
                    "echo://playlist/",
                    "echo:playlist:",
                )
                val matchedPlPrefix = echoPrefixes.firstOrNull { input.startsWith(it, ignoreCase = true) }
                val echoSlug = if (matchedPlPrefix != null) {
                    input.substring(matchedPlPrefix.length).trim('/').trim()
                } else {
                    ""
                }
                isImporting = true
                coroutineScope.launch {
                    if (echoSlug.isNotBlank()) {
                        val resolved = runCatching { AudioRepository(context).getPlaylistById(echoSlug) }.getOrNull()
                        if (resolved != null && resolved.tracks.isNotEmpty()) {
                            val alreadyInLibrary = state.playlists.any {
                                it.id == resolved.id || PlaylistExporter.slugify(it.name) == echoSlug
                            }
                            if (!alreadyInLibrary) {
                                viewModel.dispatch(
                                    LibraryEvent.CreatePlaylistWithTracks(
                                        name = resolved.name,
                                        description = resolved.description,
                                        tracks = resolved.tracks,
                                    ),
                                )
                            }
                            isImporting = false
                            spotifyImportUrl = ""
                            showImportDialog = false
                            toast(if (alreadyInLibrary) "Opened \"${resolved.name}\"" else "Saved \"${resolved.name}\" (${resolved.tracks.size} tracks)")
                            onPlaylistClick(resolved.id)
                        } else {
                            isImporting = false
                            toast("Could not open ECHO playlist link")
                        }
                    } else {
                        val res = SpotifyPlaylistImporter(context).importFromUrl(
                            urlOrUri = input,
                            saveToLibrary = true,
                            resolveStreams = false,
                        )
                        isImporting = false
                        res.onSuccess { imported ->
                            spotifyImportUrl = ""
                            showImportDialog = false
                            toast("Imported \"${imported.playlist.name}\" (${imported.totalFetched} tracks)")
                        }.onFailure { err -> toast("Spotify import failed: ${err.message}") }
                    }
                }
            },
        )
    }

    if (showQualityDialog) {
        QualitySheet(downloadQuality, { downloadManager.setDownloadQuality(it); showQualityDialog = false }, { showQualityDialog = false })
    }
}
