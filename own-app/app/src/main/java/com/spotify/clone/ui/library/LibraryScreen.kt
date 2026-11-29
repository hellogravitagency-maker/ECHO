package com.spotify.clone.ui.library

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Podcasts
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.PinnedLibraryStore
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.data.export.PlaylistExporter
import com.spotify.clone.core.data.import.CsvPlaylistImporter
import com.spotify.clone.core.data.import.SpotifyPlaylistImporter
import com.spotify.clone.core.designsystem.AppleEmptyState
import com.spotify.clone.core.designsystem.AppleSectionHeader
import com.spotify.clone.core.designsystem.EchoAccentCoral
import com.spotify.clone.core.designsystem.EchoArtistAvatar
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoFilterChip
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.ExpressiveLoadingIndicator
import com.spotify.clone.core.designsystem.echoPressable
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.download.DownloadQuality
import com.spotify.clone.core.download.TrackDownloadManager
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.GenreAlbumCreator
import com.spotify.clone.core.recommendation.TasteBlendEngine
import com.spotify.clone.core.recommendation.TasteMatchResult
import com.spotify.clone.ui.common.AppleGlassHeader
import com.spotify.clone.ui.common.ExpressiveGroup
import com.spotify.clone.ui.common.ExpressiveGroupRow
import com.spotify.clone.ui.common.ExpressiveGroupTrackRow
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.GroupGap
import com.spotify.clone.ui.common.HeaderActionIcon
import com.spotify.clone.ui.common.TopCurvedSectionClipShape
import com.spotify.clone.ui.common.adaptiveContentWidth
import com.spotify.clone.ui.common.groupPositionFor
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.common.safeHorizontalContentPadding
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import com.spotify.clone.ui.podcast.PodcastCatalog
import com.spotify.clone.ui.podcast.PodcastProgressStore
import com.spotify.clone.ui.podcast.PodcastShow
import com.spotify.clone.ui.shell.FloatingNavDefaults
import kotlinx.coroutines.launch

private fun heroPillShape(index: Int, count: Int, hasItemsBelow: Boolean): RoundedCornerShape {
    val outer = 22.dp
    val inner = 6.dp
    if (count <= 1) {
        return RoundedCornerShape(
            topStart = outer, topEnd = outer,
            bottomStart = if (hasItemsBelow) inner else outer,
            bottomEnd = if (hasItemsBelow) inner else outer,
        )
    }
    return RoundedCornerShape(
        topStart = if (index == 0) outer else inner,
        topEnd = if (index == count - 1) outer else inner,
        bottomStart = if (index == 0 && !hasItemsBelow) outer else inner,
        bottomEnd = if (index == count - 1 && !hasItemsBelow) outer else inner,
    )
}

private sealed interface PinnedLibraryEntry {
    val pinKey: String
    val title: String
    val subtitle: String

    data class PinnedPlaylist(val playlist: Playlist, override val pinKey: String) : PinnedLibraryEntry {
        override val title: String get() = playlist.name
        override val subtitle: String get() = "Playlist • ${playlist.tracks.size} songs"
    }

    data class PinnedArtist(val name: String, val avatarUrl: String, override val pinKey: String) : PinnedLibraryEntry {
        override val title: String get() = name
        override val subtitle: String get() = "Artist"
    }

    data class PinnedAlbum(val album: Playlist, override val pinKey: String) : PinnedLibraryEntry {
        override val title: String get() = album.name
        override val subtitle: String get() = "Album • ${album.ownerName}"
    }

    data class PinnedPodcast(val show: PodcastShow, override val pinKey: String) : PinnedLibraryEntry {
        override val title: String get() = show.title
        override val subtitle: String get() = "Podcast • ${show.host}"
    }
}

/**
 * Apple-crafted Your Library screen:
 * Translucent glass header + progressive scroll fade, Filter pills (All, Playlists, Artists, Albums,
 * Podcasts, Downloaded, Local), Sort & Grid/List toggle, Pinned items, Liked Songs hero,
 * unified + Create sheet (New Playlist, AI Prompt Mix, Taste Blend, Import), and Offline Downloads.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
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
                    Toast.makeText(
                        context,
                        "Imported ${imported.importedCount} tracks (${imported.format.name})",
                        Toast.LENGTH_SHORT,
                    ).show()
                }.onFailure { err ->
                    Toast.makeText(context, "Import failed: ${err.message}", Toast.LENGTH_SHORT).show()
                }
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

    val followedArtistsList = remember(followedArtistsSet, libQuery, state.sortBy, pinnedIds) {
        val names = followedArtistsSet.toList().filter {
            libQuery.isBlank() || it.lowercase().contains(libQuery)
        }
        val sorted = when (state.sortBy) {
            LibrarySort.ALPHABETICAL -> names.sortedBy { it.lowercase() }
            else -> names.sortedBy { it.lowercase() }
        }
        sorted.sortedByDescending { PinnedLibraryStore.artistPinKey(it) in pinnedIds }
    }

    val artistAvatars = remember(followedArtistsList, state.albums) {
        followedArtistsList.associateWith { name ->
            SampleCatalog.sampleArtists.find { it.name.equals(name, ignoreCase = true) }?.avatarUrl
                ?: WorldOnboardingCatalog.findOnboardingArtist(name)?.avatarUrl
                ?: state.albums.firstOrNull { it.ownerName.contains(name, ignoreCase = true) }?.coverArtUrl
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

    val filteredDownloads = remember(downloadedTracks, libQuery, state.sortBy) {
        val base = if (libQuery.isBlank()) downloadedTracks else downloadedTracks.filter {
            it.title.lowercase().contains(libQuery) || it.artistName.lowercase().contains(libQuery)
        }
        when (state.sortBy) {
            LibrarySort.ALPHABETICAL -> base.sortedBy { it.title.lowercase() }
            LibrarySort.CREATOR -> base.sortedBy { it.artistName.lowercase() }
            else -> base
        }
    }

    val filteredLocal = remember(state.localTracks, libQuery, state.sortBy) {
        val base = if (libQuery.isBlank()) state.localTracks else state.localTracks.filter {
            it.title.lowercase().contains(libQuery) || it.artistName.lowercase().contains(libQuery)
        }
        when (state.sortBy) {
            LibrarySort.ALPHABETICAL -> base.sortedBy { it.title.lowercase() }
            LibrarySort.CREATOR -> base.sortedBy { it.artistName.lowercase() }
            else -> base
        }
    }

    val pinnedEntries = remember(
        pinnedIds,
        sortedPlaylists,
        followedArtistsList,
        artistAvatars,
        filteredAlbums,
        filteredPodcasts,
        state.selectedFilter,
    ) {
        buildList {
            if (state.selectedFilter == "All" || state.selectedFilter == "Playlists") {
                sortedPlaylists.filter { it.id in pinnedIds }.forEach {
                    add(PinnedLibraryEntry.PinnedPlaylist(it, it.id))
                }
            }
            if (state.selectedFilter == "All" || state.selectedFilter == "Artists") {
                followedArtistsList.forEach { name ->
                    val pk = PinnedLibraryStore.artistPinKey(name)
                    if (pk in pinnedIds) {
                        add(PinnedLibraryEntry.PinnedArtist(name, artistAvatars[name].orEmpty(), pk))
                    }
                }
            }
            if (state.selectedFilter == "All" || state.selectedFilter == "Albums") {
                filteredAlbums.forEach { album ->
                    val pk = PinnedLibraryStore.albumPinKey(album.id)
                    if (pk in pinnedIds) {
                        add(PinnedLibraryEntry.PinnedAlbum(album, pk))
                    }
                }
            }
            if (state.selectedFilter == "All" || state.selectedFilter == "Podcasts") {
                filteredPodcasts.forEach { show ->
                    val pk = PinnedLibraryStore.podcastPinKey(show.id)
                    if (pk in pinnedIds) {
                        add(PinnedLibraryEntry.PinnedPodcast(show, pk))
                    }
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
            Toast.makeText(context, "Audio storage permission is needed to scan local tracks", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        if (state.localTracks.isEmpty() && !state.isScanningLocal) {
            viewModel.scanLocalFiles(forceRefresh = false)
        }
    }

    val listState = rememberLazyListState()
    val topGenre = remember(state.likedTracks) {
        EchoRecommendationEngine.getTopPreferredGenre(emptyList(), state.likedTracks)
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0L) {
            listState.animateScrollToItem(0)
        }
    }

    val filterTabs = listOf(
        "All",
        "Playlists",
        "Artists",
        "Albums",
        "Podcasts",
        "Downloaded",
        "Local",
    )

    val showPlaylists = state.selectedFilter == "All" || state.selectedFilter == "Playlists"
    val showArtists = (state.selectedFilter == "All" && followedArtistsList.isNotEmpty()) || state.selectedFilter == "Artists"
    val showAlbums = (state.selectedFilter == "All" && filteredAlbums.isNotEmpty()) || state.selectedFilter == "Albums"
    val showPodcasts = (state.selectedFilter == "All" && podcastSubscribedIds.isNotEmpty()) || state.selectedFilter == "Podcasts"
    val showDownloads = (state.selectedFilter == "All" && downloadedTracks.isNotEmpty()) || state.selectedFilter == "Downloaded"
    val showLocal = (state.selectedFilter == "All" && state.localTracks.isNotEmpty()) || state.selectedFilter == "Local"

    val navBottomPadding = safeDrawingBottomPadding()
    val miniPlayerClearance = LocalMiniPlayerScrollClearance.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        GlassHeaderLayout(
            modifier = Modifier
                .fillMaxSize()
                .adaptiveContentWidth(maxWidth = 860.dp),
            header = { headerModifier ->
                AppleGlassHeader(
                    title = "Library",
                    subtitle = "${state.playlists.size} playlists • ${followedArtistsSet.size} artists • ${state.likedTracks.size} liked",
                    modifier = headerModifier,
                    actions = {
                        val navBarStyle by com.spotify.clone.core.settings.SettingsManager.navBarStyle.collectAsState()
                        HeaderActionIcon(Icons.Filled.Search, "Search library") {
                            viewModel.dispatch(LibraryEvent.SetSearchVisible(!state.isSearchVisible))
                        }
                        if (navBarStyle == com.spotify.clone.core.settings.NavBarStyle.HIDDEN) {
                            HeaderActionIcon(Icons.Filled.Add, "Create") {
                                showCreateSheet = true
                            }
                        }
                        HeaderActionIcon(Icons.Outlined.Settings, "Settings") {
                            onSettingsClick()
                        }
                    },
                    bottomContent = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                filterTabs.forEach { label ->
                                    val isSelected = state.selectedFilter == label
                                    Surface(
                                        onClick = { viewModel.dispatch(LibraryEvent.SelectFilter(label)) },
                                        shape = RoundedCornerShape(EchoRadius.pill),
                                        color = if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.height(34.dp),
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 14.dp),
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(visible = state.isSearchVisible) {
                                OutlinedTextField(
                                    value = state.searchQuery,
                                    onValueChange = { viewModel.dispatch(LibraryEvent.SearchQueryChanged(it)) },
                                    placeholder = {
                                        Text(
                                            "Search playlists, artists, albums, songs…",
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                    },
                                    trailingIcon = {
                                        if (state.searchQuery.isNotEmpty()) {
                                            IconButton(onClick = { viewModel.dispatch(LibraryEvent.SearchQueryChanged("")) }) {
                                                Icon(Icons.Filled.Clear, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(EchoRadius.pill),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = Color.Transparent,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp)
                                        .heightIn(min = 48.dp),
                                )
                            }
                        }
                    },
                )
            },
        ) { topInset ->
            val hasHeroes = state.selectedFilter == "All" && libQuery.isBlank()
            val hasItemsBelow = sortedPlaylists.isNotEmpty() || showArtists || showAlbums || showPodcasts || showDownloads || showLocal

            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = topInset + 8.dp,
                    bottom = maxOf(FloatingNavDefaults.contentBottomPadding(), miniPlayerClearance + navBottomPadding + 24.dp),
                ),
                verticalArrangement = Arrangement.spacedBy(GroupGap),
                modifier = Modifier
                    .fillMaxSize()
                    .safeHorizontalContentPadding()
                    .clip(TopCurvedSectionClipShape(horizontalInset = 16.dp, cornerRadius = 28.dp)),
            ) {
                // Sort + Grid/List Control Strip
                item(key = "sort_and_view_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box {
                            Surface(
                                onClick = { showSortMenu = true },
                                shape = RoundedCornerShape(EchoRadius.pill),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Sort,
                                        contentDescription = "Sort",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = state.sortBy.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                            ) {
                                LibrarySort.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = option.label,
                                                fontWeight = if (state.sortBy == option) FontWeight.Bold else FontWeight.Normal,
                                            )
                                        },
                                        onClick = {
                                            viewModel.dispatch(LibraryEvent.SelectSort(option))
                                            showSortMenu = false
                                        },
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { viewModel.dispatch(LibraryEvent.ToggleViewMode) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = if (state.isGridView) Icons.AutoMirrored.Filled.FormatListBulleted else Icons.Outlined.GridView,
                                contentDescription = if (state.isGridView) "Switch to list view" else "Switch to grid view",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                // Liked Songs & Quick Mix Hero Cards in "All" view
                if (hasHeroes) {
                    item(key = "heroes_side_by_side", contentType = "heroes") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Surface(
                                onClick = { onPlaylistClick("pl_liked_songs") },
                                shape = heroPillShape(0, 2, hasItemsBelow),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.primary),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.Favorite,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Liked Songs",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "${state.likedTracks.size} songs",
                                            style = MaterialTheme.typography.labelSmall.tabularFigures(),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                        )
                                    }
                                }
                            }

                            Surface(
                                onClick = {
                                    musicController.playGenreRadio(topGenre)
                                    Toast.makeText(context, "Playing ${topGenre.shortLabel} Mix", Toast.LENGTH_SHORT).show()
                                },
                                shape = heroPillShape(1, 2, hasItemsBelow),
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.tertiary),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onTertiary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "${topGenre.shortLabel} Mix",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "Instant radio",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.78f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Pinned Section
                if (pinnedEntries.isNotEmpty()) {
                    item(key = "pinned_header") {
                        AppleSectionHeader(
                            title = "Pinned",
                            subtitle = "Long-press any item to unpin",
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    itemsIndexed(pinnedEntries, key = { _, e -> "pin_${e.pinKey}" }) { idx, entry ->
                        ExpressiveGroupTrackRow(
                            title = entry.title,
                            subtitle = entry.subtitle,
                            position = groupPositionFor(idx, pinnedEntries.size),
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
                                Toast.makeText(context, "Unpinned ${entry.title}", Toast.LENGTH_SHORT).show()
                            },
                            leading = {
                                when (entry) {
                                    is PinnedLibraryEntry.PinnedArtist -> EchoArtistAvatar(
                                        name = entry.name,
                                        avatarUrl = entry.avatarUrl,
                                        size = 48.dp,
                                    )
                                    is PinnedLibraryEntry.PinnedPlaylist -> EchoArtworkImage(
                                        imageUrl = entry.playlist.coverArtUrl.ifBlank {
                                            entry.playlist.tracks.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty()
                                        },
                                        contentDescription = entry.title,
                                        seedKey = entry.title,
                                        modifier = Modifier.size(48.dp),
                                        cornerRadius = 12.dp,
                                    )
                                    is PinnedLibraryEntry.PinnedAlbum -> EchoArtworkImage(
                                        imageUrl = entry.album.coverArtUrl,
                                        contentDescription = entry.title,
                                        seedKey = entry.title,
                                        modifier = Modifier.size(48.dp),
                                        cornerRadius = 12.dp,
                                    )
                                    is PinnedLibraryEntry.PinnedPodcast -> EchoArtworkImage(
                                        imageUrl = entry.show.coverUrl,
                                        contentDescription = entry.title,
                                        seedKey = entry.title,
                                        modifier = Modifier.size(48.dp),
                                        cornerRadius = 12.dp,
                                    )
                                }
                            },
                            trailing = {
                                Icon(
                                    imageVector = Icons.Filled.PushPin,
                                    contentDescription = "Pinned",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                }

                // Playlists Section
                if (showPlaylists) {
                    item(key = "playlists_header") {
                        AppleSectionHeader(
                            title = "Playlists",
                            subtitle = "${sortedPlaylists.size} saved",
                            actionLabel = "Create",
                            onActionClick = { showCreateSheet = true },
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }

                    if (sortedPlaylists.isEmpty()) {
                        item(key = "empty_playlists") {
                            AppleEmptyState(
                                icon = Icons.Outlined.LibraryMusic,
                                title = if (libQuery.isBlank()) "Create your first playlist" else "No matching playlists",
                                subtitle = if (libQuery.isBlank()) {
                                    "Organize your favorite songs, build an AI mix, or import from Spotify."
                                } else {
                                    "Try another search term."
                                },
                                actionLabel = if (libQuery.isBlank()) "New Playlist" else null,
                                onAction = if (libQuery.isBlank()) {
                                    { showCreateSheet = true }
                                } else null,
                            )
                        }
                    } else if (state.isGridView) {
                        val pairs = sortedPlaylists.chunked(2)
                        itemsIndexed(pairs, key = { idx, _ -> "pl_grid_$idx" }) { _, pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { playlist ->
                                    val cover = playlist.coverArtUrl.ifBlank {
                                        playlist.tracks.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty()
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(20.dp))
                                            .combinedClickable(
                                                onClick = { onPlaylistClick(playlist.id) },
                                                onLongClick = { playlistContextMenuTarget = playlist },
                                            ),
                                    ) {
                                        Column(Modifier.padding(10.dp)) {
                                            EchoArtworkImage(
                                                imageUrl = cover,
                                                contentDescription = playlist.name,
                                                seedKey = playlist.name,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1f),
                                                cornerRadius = 14.dp,
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                if (playlist.id in pinnedIds) {
                                                    Icon(
                                                        imageVector = Icons.Filled.PushPin,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(13.dp),
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                }
                                                Text(
                                                    playlist.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Text(
                                                "${playlist.tracks.size} songs",
                                                style = MaterialTheme.typography.bodySmall.tabularFigures(),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        itemsIndexed(sortedPlaylists, key = { _, p -> "pl_${p.id}" }) { idx, playlist ->
                            val cover = playlist.coverArtUrl.ifBlank {
                                playlist.tracks.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty()
                            }
                            val isPinned = playlist.id in pinnedIds
                            ExpressiveGroupTrackRow(
                                title = playlist.name,
                                subtitle = buildString {
                                    if (isPinned) append("Pinned • ")
                                    append("${playlist.tracks.size} ${if (playlist.tracks.size == 1) "song" else "songs"}")
                                },
                                position = groupPositionFor(idx, sortedPlaylists.size),
                                onClick = { onPlaylistClick(playlist.id) },
                                onLongClick = { playlistContextMenuTarget = playlist },
                                leading = {
                                    EchoArtworkImage(
                                        imageUrl = cover,
                                        contentDescription = playlist.name,
                                        seedKey = playlist.name,
                                        modifier = Modifier.size(50.dp),
                                        cornerRadius = 12.dp,
                                    )
                                },
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (playlist.tracks.isNotEmpty()) {
                                            IconButton(
                                                onClick = { musicController.playTrack(playlist.tracks.first(), playlist.tracks) },
                                                modifier = Modifier.size(36.dp),
                                            ) {
                                                Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                        IconButton(
                                            onClick = { playlistContextMenuTarget = playlist },
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(Icons.Filled.MoreHoriz, contentDescription = "Playlist options", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                },
                            )
                        }
                    }
                }

                // Followed Artists Section
                if (showArtists) {
                    item(key = "artists_header") {
                        AppleSectionHeader(
                            title = "Artists",
                            subtitle = "${followedArtistsList.size} following",
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }

                    if (followedArtistsList.isEmpty()) {
                        item(key = "empty_artists") {
                            AppleEmptyState(
                                icon = Icons.Outlined.Person,
                                title = "No followed artists yet",
                                subtitle = "Follow artists on their page to keep up with their top songs and releases here.",
                            )
                        }
                    } else if (state.isGridView) {
                        val pairs = followedArtistsList.chunked(2)
                        itemsIndexed(pairs, key = { idx, _ -> "art_grid_$idx" }) { _, pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { artistName ->
                                    val avatar = artistAvatars[artistName].orEmpty()
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(20.dp))
                                            .combinedClickable(
                                                onClick = { onArtistClick?.invoke(artistName) },
                                                onLongClick = { artistContextMenuTarget = artistName },
                                            ),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            EchoArtistAvatar(
                                                name = artistName,
                                                avatarUrl = avatar,
                                                size = 92.dp,
                                            )
                                            Spacer(Modifier.height(10.dp))
                                            Text(
                                                text = artistName,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                            )
                                            Text(
                                                text = "Artist",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        itemsIndexed(followedArtistsList, key = { _, name -> "art_${name.lowercase()}" }) { idx, artistName ->
                            val avatar = artistAvatars[artistName].orEmpty()
                            val pk = PinnedLibraryStore.artistPinKey(artistName)
                            ExpressiveGroupTrackRow(
                                title = artistName,
                                subtitle = if (pk in pinnedIds) "Pinned • Artist" else "Artist",
                                position = groupPositionFor(idx, followedArtistsList.size),
                                onClick = { onArtistClick?.invoke(artistName) },
                                onLongClick = { artistContextMenuTarget = artistName },
                                leading = {
                                    EchoArtistAvatar(
                                        name = artistName,
                                        avatarUrl = avatar,
                                        size = 48.dp,
                                    )
                                },
                                trailing = {
                                    IconButton(
                                        onClick = { artistContextMenuTarget = artistName },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(Icons.Filled.MoreHoriz, contentDescription = "Artist options", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                    }
                                },
                            )
                        }
                    }
                }

                // Albums Section
                if (showAlbums) {
                    item(key = "albums_header") {
                        AppleSectionHeader(
                            title = "Albums",
                            subtitle = "${filteredAlbums.size} synced releases",
                            actionLabel = "Add Album",
                            onActionClick = { showAddAlbumSheet = true },
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }

                    if (state.isLoadingAlbums && filteredAlbums.isEmpty()) {
                        item(key = "albums_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                ExpressiveLoadingIndicator(size = 36.dp)
                            }
                        }
                    } else if (filteredAlbums.isEmpty()) {
                        item(key = "empty_albums") {
                            AppleEmptyState(
                                icon = Icons.Outlined.Album,
                                title = "No albums yet",
                                subtitle = "Add an album or build a genre-synced album from your library.",
                                actionLabel = "Add Album",
                                onAction = { showAddAlbumSheet = true },
                            )
                        }
                    } else if (state.isGridView) {
                        val pairs = filteredAlbums.chunked(2)
                        itemsIndexed(pairs, key = { idx, _ -> "alb_grid_$idx" }) { _, pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { album ->
                                    val albGenre = remember(album.id, album.tracks) {
                                        EchoRecommendationEngine.dominantGenreOf(album.tracks, "${album.name} ${album.ownerName}")
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(20.dp))
                                            .combinedClickable(
                                                onClick = { onPlaylistClick(album.id) },
                                                onLongClick = {
                                                    val pk = PinnedLibraryStore.albumPinKey(album.id)
                                                    val nowPinned = PinnedLibraryStore.togglePin(pk)
                                                    Toast.makeText(
                                                        context,
                                                        if (nowPinned) "Pinned ${album.name}" else "Unpinned ${album.name}",
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                },
                                            ),
                                    ) {
                                        Column(Modifier.padding(10.dp)) {
                                            EchoArtworkImage(
                                                imageUrl = album.coverArtUrl,
                                                contentDescription = album.name,
                                                seedKey = album.name,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1f),
                                                cornerRadius = 14.dp,
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                text = album.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = buildString {
                                                    append(album.ownerName)
                                                    if (albGenre != com.spotify.clone.core.model.MusicGenre.ALL) {
                                                        append(" • ${albGenre.shortLabel}")
                                                    }
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        itemsIndexed(filteredAlbums, key = { _, alb -> "alb_${alb.id}" }) { idx, album ->
                            val pk = PinnedLibraryStore.albumPinKey(album.id)
                            val albGenre = remember(album.id, album.tracks) {
                                EchoRecommendationEngine.dominantGenreOf(album.tracks, "${album.name} ${album.ownerName}")
                            }
                            ExpressiveGroupTrackRow(
                                title = album.name,
                                subtitle = buildString {
                                    if (pk in pinnedIds) append("Pinned • ")
                                    append(album.ownerName)
                                    if (albGenre != com.spotify.clone.core.model.MusicGenre.ALL) {
                                        append(" • ${albGenre.shortLabel}")
                                    }
                                    if (album.tracks.isNotEmpty()) {
                                        append(" • ${album.tracks.size} songs")
                                    }
                                },
                                position = groupPositionFor(idx, filteredAlbums.size),
                                onClick = { onPlaylistClick(album.id) },
                                onLongClick = {
                                    val nowPinned = PinnedLibraryStore.togglePin(pk)
                                    Toast.makeText(
                                        context,
                                        if (nowPinned) "Pinned ${album.name}" else "Unpinned ${album.name}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                leading = {
                                    EchoArtworkImage(
                                        imageUrl = album.coverArtUrl,
                                        contentDescription = album.name,
                                        seedKey = album.name,
                                        modifier = Modifier.size(50.dp),
                                        cornerRadius = 12.dp,
                                    )
                                },
                            )
                        }
                    }
                }

                // Podcasts Section
                if (showPodcasts) {
                    item(key = "podcasts_header") {
                        AppleSectionHeader(
                            title = "Podcasts & Shows",
                            subtitle = "${podcastSubscribedIds.size} subscribed",
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }

                    if (filteredPodcasts.isEmpty()) {
                        item(key = "empty_podcasts") {
                            AppleEmptyState(
                                icon = Icons.Outlined.Podcasts,
                                title = "No matching podcasts",
                                subtitle = "Try another search or browse Podcasts from Home.",
                            )
                        }
                    } else {
                        itemsIndexed(filteredPodcasts, key = { _, show -> "pod_${show.id}" }) { idx, show ->
                            val isSub = show.id in podcastSubscribedIds
                            val inProgressCount = show.episodes.count { ep ->
                                val p = podcastProgressMap[ep.id]
                                p != null && p.positionMs > 0L && !p.isCompleted
                            }
                            val pk = PinnedLibraryStore.podcastPinKey(show.id)
                            ExpressiveGroupTrackRow(
                                title = show.title,
                                subtitle = buildString {
                                    append(show.host)
                                    if (isSub) append(" • Subscribed")
                                    if (inProgressCount > 0) append(" • In progress")
                                },
                                position = groupPositionFor(idx, filteredPodcasts.size),
                                onClick = { selectedPodcastShow = show },
                                onLongClick = {
                                    val nowPinned = PinnedLibraryStore.togglePin(pk)
                                    Toast.makeText(
                                        context,
                                        if (nowPinned) "Pinned ${show.title}" else "Unpinned ${show.title}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                leading = {
                                    EchoArtworkImage(
                                        imageUrl = show.coverUrl,
                                        contentDescription = show.title,
                                        seedKey = show.title,
                                        modifier = Modifier.size(50.dp),
                                        cornerRadius = 12.dp,
                                    )
                                },
                            )
                        }
                    }
                }

                // Downloads Section
                if (showDownloads) {
                    item(key = "downloads_header") {
                        AppleSectionHeader(
                            title = "Downloaded",
                            subtitle = "${filteredDownloads.size} offline songs • ${downloadQuality.label}",
                            actionLabel = if (filteredDownloads.isNotEmpty()) "Play All" else "Quality",
                            onActionClick = {
                                if (filteredDownloads.isNotEmpty()) {
                                    musicController.playTrack(filteredDownloads.first(), filteredDownloads)
                                } else {
                                    showQualityDialog = true
                                }
                            },
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }

                    if (state.selectedFilter == "Downloaded") {
                        item(key = "download_quality_row") {
                            ExpressiveGroupRow(
                                icon = Icons.Outlined.DownloadForOffline,
                                title = "Offline Audio Quality",
                                subtitle = "${downloadQuality.label} • Tap to change",
                                position = com.spotify.clone.ui.common.GroupPosition.SINGLE,
                                onClick = { showQualityDialog = true },
                            )
                        }
                    }

                    if (activeDownloads.isNotEmpty()) {
                        item(key = "active_downloads_card") {
                            val avgProgress = activeDownloads.values.average().toFloat().coerceIn(0f, 1f)
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Downloading ${activeDownloads.size} ${if (activeDownloads.size == 1) "song" else "songs"}…",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    LinearProgressIndicator(
                                        progress = { avgProgress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp)),
                                    )
                                }
                            }
                        }
                    }

                    if (filteredDownloads.isEmpty()) {
                        item(key = "empty_downloads") {
                            AppleEmptyState(
                                icon = Icons.Outlined.DownloadForOffline,
                                title = "No offline downloads yet",
                                subtitle = "Download any song or playlist to listen anywhere without an internet connection.",
                            )
                        }
                    } else {
                        itemsIndexed(filteredDownloads, key = { _, t -> "dl_${t.id}" }) { idx, track ->
                            val isPlaying = playbackState.currentTrack?.id == track.id
                            ExpressiveGroupTrackRow(
                                title = track.title,
                                subtitle = track.artistName,
                                position = groupPositionFor(idx, filteredDownloads.size),
                                isPlaying = isPlaying,
                                onClick = { musicController.playTrack(track, filteredDownloads) },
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
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Filled.DownloadDone,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        IconButton(
                                            onClick = {
                                                downloadManager.removeTrackDownload(track.id)
                                                Toast.makeText(context, "Removed from downloads", Toast.LENGTH_SHORT).show()
                                            },
                                        ) {
                                            Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove download", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                },
                            )
                        }
                    }
                }

                // Local Device Audio
                if (showLocal) {
                    item(key = "local_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppleSectionHeader(
                                title = "On This Device",
                                subtitle = "${filteredLocal.size} local files",
                                actionLabel = if (filteredLocal.isNotEmpty()) "Play All" else null,
                                onActionClick = if (filteredLocal.isNotEmpty()) {
                                    { musicController.playTrack(filteredLocal.first(), filteredLocal) }
                                } else null,
                                modifier = Modifier.weight(1f),
                            )
                            if (state.isScanningLocal) {
                                ExpressiveLoadingIndicator(size = 28.dp)
                            } else {
                                IconButton(
                                    onClick = {
                                        val hasPerm = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
                                        if (hasPerm) viewModel.dispatch(LibraryEvent.ScanLocalAudio)
                                        else audioPermissionLauncher.launch(audioPermission)
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = "Rescan local audio", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }

                    if (filteredLocal.isEmpty() && !state.isScanningLocal) {
                        item(key = "empty_local") {
                            AppleEmptyState(
                                icon = Icons.Outlined.AudioFile,
                                title = "No local audio files found",
                                subtitle = "Scan your device storage to play local MP3, FLAC, or M4A music.",
                                actionLabel = "Scan Device",
                                onAction = {
                                    val hasPerm = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
                                    if (hasPerm) viewModel.dispatch(LibraryEvent.ScanLocalAudio)
                                    else audioPermissionLauncher.launch(audioPermission)
                                },
                            )
                        }
                    } else {
                        itemsIndexed(filteredLocal, key = { _, t -> "loc_${t.id}" }) { idx, track ->
                            val isPlaying = playbackState.currentTrack?.id == track.id
                            ExpressiveGroupTrackRow(
                                title = track.title,
                                subtitle = track.artistName,
                                position = groupPositionFor(idx, filteredLocal.size),
                                isPlaying = isPlaying,
                                onClick = { musicController.playTrack(track, filteredLocal) },
                                onLongClick = { selectedTrackForOptions = track },
                                leading = {
                                    EchoArtworkImage(
                                        imageUrl = track.coverArtUrl,
                                        contentDescription = track.title,
                                        modifier = Modifier.size(48.dp),
                                        cornerRadius = 10.dp,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // Unified + Create Sheet
    if (showCreateSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCreateSheet = false },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Create",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                ExpressiveGroup(rowCount = 5) { index, pos ->
                    when (index) {
                        0 -> ExpressiveGroupRow(
                            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            title = "New Playlist",
                            subtitle = "Build a custom playlist from any song",
                            position = pos,
                            onClick = {
                                showCreateSheet = false
                                showCreatePlaylistDialog = true
                            },
                        )
                        1 -> ExpressiveGroupRow(
                            icon = Icons.Rounded.Album,
                            title = "Add Album",
                            subtitle = "Create a genre-synced album or save releases to Library",
                            position = pos,
                            onClick = {
                                showCreateSheet = false
                                showAddAlbumSheet = true
                            },
                        )
                        2 -> ExpressiveGroupRow(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "Auto Mix & Albums",
                            subtitle = "Instantly build synced mixes & albums for your taste",
                            position = pos,
                            onClick = {
                                showCreateSheet = false
                                onOpenGenerator()
                            },
                        )
                        3 -> ExpressiveGroupRow(
                            icon = Icons.Rounded.GroupAdd,
                            title = "Taste Blend",
                            subtitle = "Merge your music taste with a friend or vibe profile",
                            position = pos,
                            onClick = {
                                showCreateSheet = false
                                showTasteBlendSheet = true
                            },
                        )
                        else -> ExpressiveGroupRow(
                            icon = Icons.Filled.FileOpen,
                            title = "Import Playlist",
                            subtitle = "Import from a Spotify link, CSV, or M3U file",
                            position = pos,
                            onClick = {
                                showCreateSheet = false
                                showImportDialog = true
                            },
                        )
                    }
                }
            }
        }
    }

    // Taste Blend Sheet
    if (showTasteBlendSheet) {
        TasteBlendCreatorSheet(
            favorites = state.likedTracks,
            onDismiss = { showTasteBlendSheet = false },
            onSaveAndPlay = { blendResult ->
                viewModel.dispatch(
                    LibraryEvent.CreatePlaylistWithTracks(
                        name = blendResult.blendedPlaylist.name,
                        description = blendResult.blendedPlaylist.description,
                        tracks = blendResult.blendedPlaylist.tracks,
                    ),
                )
                if (blendResult.blendedPlaylist.tracks.isNotEmpty()) {
                    musicController.playTrack(
                        blendResult.blendedPlaylist.tracks.first(),
                        blendResult.blendedPlaylist.tracks,
                    )
                }
                showTasteBlendSheet = false
                Toast.makeText(context, "Saved \"${blendResult.blendedPlaylist.name}\" to Library", Toast.LENGTH_SHORT).show()
            },
        )
    }

    // Playlist Context Menu Sheet (Pin, Play, Rename, Export, Delete)
    playlistContextMenuTarget?.let { pl ->
        val isPinned = pl.id in pinnedIds
        ModalBottomSheet(
            onDismissRequest = { playlistContextMenuTarget = null },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = pl.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ExpressiveGroup(rowCount = 4) { idx, pos ->
                    when (idx) {
                        0 -> ExpressiveGroupRow(
                            icon = Icons.Filled.PushPin,
                            title = if (isPinned) "Unpin from Library" else "Pin to Top",
                            subtitle = if (isPinned) "Remove from pinned shortcuts" else "Keep at the top of Library",
                            position = pos,
                            onClick = {
                                PinnedLibraryStore.togglePin(pl.id)
                                playlistContextMenuTarget = null
                            },
                        )
                        1 -> ExpressiveGroupRow(
                            icon = Icons.Filled.Edit,
                            title = "Rename & Edit Details",
                            subtitle = "Update playlist title or description",
                            position = pos,
                            onClick = {
                                editPlaylistName = pl.name
                                editPlaylistDesc = pl.description
                                playlistToEdit = pl
                                playlistContextMenuTarget = null
                            },
                        )
                        2 -> ExpressiveGroupRow(
                            icon = Icons.Filled.Share,
                            title = "Export Playlist (.m3u8)",
                            subtitle = "Share or save your tracklist",
                            position = pos,
                            onClick = {
                                playlistContextMenuTarget = null
                                coroutineScope.launch {
                                    PlaylistExporter(context).createShareIntent(pl).onSuccess { intent ->
                                        context.startActivity(Intent.createChooser(intent, "Export ${pl.name}"))
                                    }.onFailure { err ->
                                        Toast.makeText(context, "Export failed: ${err.message}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                        )
                        else -> ExpressiveGroupRow(
                            icon = Icons.Filled.DeleteOutline,
                            title = "Delete Playlist",
                            subtitle = "Remove this playlist permanently",
                            position = pos,
                            onClick = {
                                playlistToDelete = pl
                                playlistContextMenuTarget = null
                            },
                        )
                    }
                }
            }
        }
    }

    // Artist Context Menu Sheet (Pin, Radio, Unfollow)
    artistContextMenuTarget?.let { artistName ->
        val pk = PinnedLibraryStore.artistPinKey(artistName)
        val isPinned = pk in pinnedIds
        ModalBottomSheet(
            onDismissRequest = { artistContextMenuTarget = null },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = artistName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                ExpressiveGroup(rowCount = 3) { idx, pos ->
                    when (idx) {
                        0 -> ExpressiveGroupRow(
                            icon = Icons.Filled.PushPin,
                            title = if (isPinned) "Unpin Artist" else "Pin to Top",
                            subtitle = "Quick access in your Library",
                            position = pos,
                            onClick = {
                                PinnedLibraryStore.togglePin(pk)
                                artistContextMenuTarget = null
                            },
                        )
                        1 -> ExpressiveGroupRow(
                            icon = Icons.Filled.Radio,
                            title = "Play Artist Radio",
                            subtitle = "Start a mix inspired by $artistName",
                            position = pos,
                            onClick = {
                                artistContextMenuTarget = null
                                coroutineScope.launch {
                                    val tracks = runCatching { AudioRepository(context).search(artistName) }.getOrDefault(emptyList())
                                    if (tracks.isNotEmpty()) {
                                        musicController.playSameGenreRadio(tracks.first())
                                    } else {
                                        Toast.makeText(context, "No radio tracks found", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                        )
                        else -> ExpressiveGroupRow(
                            icon = Icons.Filled.DeleteOutline,
                            title = "Unfollow Artist",
                            subtitle = "Remove from your followed artists",
                            position = pos,
                            onClick = {
                                UserProfileManager.toggleFavoriteArtist(artistName)
                                EchoRecommendationEngine.toggleFollowedArtist(artistName, false)
                                PinnedLibraryStore.setPinned(pk, false)
                                artistContextMenuTarget = null
                            },
                        )
                    }
                }
            }
        }
    }

    // Podcast Show Episodes Sheet
    selectedPodcastShow?.let { show ->
        val isSub = show.id in podcastSubscribedIds
        ModalBottomSheet(
            onDismissRequest = { selectedPodcastShow = null },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EchoArtworkImage(
                        imageUrl = show.coverUrl,
                        contentDescription = show.title,
                        seedKey = show.title,
                        modifier = Modifier.size(64.dp),
                        cornerRadius = 14.dp,
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(show.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(show.host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (isSub) {
                        OutlinedButton(onClick = { PodcastProgressStore.toggleSubscribe(show.id) }) {
                            Text("Subscribed")
                        }
                    } else {
                        Button(onClick = { PodcastProgressStore.toggleSubscribe(show.id) }) {
                            Text("Subscribe")
                        }
                    }
                }
                Text(show.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                show.episodes.forEach { ep ->
                    val prog = podcastProgressMap[ep.id]
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(ep.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${ep.releaseDate} • ${(ep.durationMs / 60_000L).coerceAtLeast(1)} min",
                                        style = MaterialTheme.typography.labelSmall.tabularFigures(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val nextPos = ((prog?.positionMs ?: 0L) + 5 * 60_000L).coerceAtMost(ep.durationMs)
                                        PodcastProgressStore.updateProgress(ep.id, nextPos, ep.durationMs)
                                        Toast.makeText(context, "Resuming ${ep.title}", Toast.LENGTH_SHORT).show()
                                    },
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Play episode", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                            if (prog != null && prog.positionMs > 0L) {
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { prog.fraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddAlbumSheet) {
        val detectedPlayedGenre = remember(playbackState.currentTrack, state.likedTracks) {
            GenreAlbumCreator.detectPlayedSongsGenre(
                currentTrack = playbackState.currentTrack,
                favorites = state.likedTracks,
            )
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
                Toast.makeText(
                    context,
                    "Packing max ${resolvedGenre.shortLabel} songs into \"$finalTitle\"...",
                    Toast.LENGTH_LONG,
                ).show()
            },
            onSaveCatalogAlbum = { album ->
                viewModel.dispatch(LibraryEvent.AddExistingAlbum(album))
                viewModel.dispatch(LibraryEvent.SelectFilter("Albums"))
                Toast.makeText(
                    context,
                    "Added \"${album.name}\" to Albums",
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onDismiss = {
                viewModel.dispatch(LibraryEvent.SearchCatalogAlbums(""))
                showAddAlbumSheet = false
            },
        )
    }

    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("New Playlist", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPlaylistName.isNotBlank()) {
                            viewModel.dispatch(LibraryEvent.CreatePlaylist(newPlaylistName))
                            newPlaylistName = ""
                            showCreatePlaylistDialog = false
                        }
                    },
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) { Text("Cancel") }
            },
        )
    }

    playlistToEdit?.let { pl ->
        AlertDialog(
            onDismissRequest = { playlistToEdit = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Edit Playlist", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = editPlaylistName,
                        onValueChange = { editPlaylistName = it },
                        label = { Text("Playlist name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = editPlaylistDesc,
                        onValueChange = { editPlaylistDesc = it },
                        label = { Text("Description (optional)") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editPlaylistName.isNotBlank()) {
                            viewModel.dispatch(LibraryEvent.RenamePlaylist(pl.id, editPlaylistName, editPlaylistDesc))
                            playlistToEdit = null
                        }
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { playlistToEdit = null }) { Text("Cancel") }
            },
        )
    }

    playlistToDelete?.let { pl ->
        AlertDialog(
            onDismissRequest = { playlistToDelete = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Delete Playlist?", fontWeight = FontWeight.Bold) },
            text = { Text("Are you sure you want to delete \"${pl.name}\"?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dispatch(LibraryEvent.DeletePlaylist(pl.id))
                        playlistToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EchoAccentCoral),
                ) { Text("Delete", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { playlistToDelete = null }) { Text("Cancel") }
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
        AlertDialog(
            onDismissRequest = { if (!isImporting) showImportDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Import Playlist", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Import from a Spotify playlist URL or pick a local CSV / M3U / M3U8 file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = spotifyImportUrl,
                        onValueChange = { spotifyImportUrl = it },
                        label = { Text("Spotify Playlist URL or URI") },
                        singleLine = true,
                        enabled = !isImporting,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = {
                            importFileLauncher.launch(
                                arrayOf("text/csv", "text/comma-separated-values", "audio/x-mpegurl", "application/vnd.apple.mpegurl", "text/plain", "*/*"),
                            )
                        },
                        enabled = !isImporting,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Pick CSV / M3U / M3U8 File")
                    }
                    if (isImporting) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Importing playlist...", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (spotifyImportUrl.isNotBlank()) {
                            isImporting = true
                            coroutineScope.launch {
                                val res = SpotifyPlaylistImporter(context).importFromUrl(
                                    urlOrUri = spotifyImportUrl,
                                    saveToLibrary = true,
                                    resolveStreams = false,
                                )
                                isImporting = false
                                res.onSuccess { imported ->
                                    spotifyImportUrl = ""
                                    showImportDialog = false
                                    Toast.makeText(context, "Imported \"${imported.playlist.name}\" (${imported.totalFetched} tracks)", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, "Spotify import failed: ${err.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    enabled = !isImporting && spotifyImportUrl.isNotBlank(),
                ) { Text("Import Spotify") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }, enabled = !isImporting) { Text("Cancel") }
            },
        )
    }

    if (showQualityDialog) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Offline Audio Quality", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DownloadQuality.entries.forEach { quality ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .echoPressable {
                                    downloadManager.setDownloadQuality(quality)
                                    showQualityDialog = false
                                }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = downloadQuality == quality,
                                onClick = {
                                    downloadManager.setDownloadQuality(quality)
                                    showQualityDialog = false
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(text = quality.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) { Text("Done") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TasteBlendCreatorSheet(
    favorites: List<Track>,
    onDismiss: () -> Unit,
    onSaveAndPlay: (TasteMatchResult) -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var partnerCode by remember { mutableStateOf("") }
    var activeResult by remember {
        mutableStateOf(
            TasteBlendEngine.computeBlend(
                partnerName = TasteBlendEngine.partnerPresets.first().name,
                partnerVector = TasteBlendEngine.partnerPresets.first().tasteVector,
                favorites = favorites,
                recentlyPlayed = emptyList(),
                catalogPool = SampleCatalog.sampleTracks,
            ),
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Create Taste Blend",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Mix your favorites with a friend's taste code or pick a music archetype.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TasteBlendEngine.partnerPresets.forEach { preset ->
                    val selected = activeResult.partnerName == preset.name
                    Surface(
                        onClick = {
                            activeResult = TasteBlendEngine.computeBlend(
                                partnerName = preset.name,
                                partnerVector = preset.tasteVector,
                                favorites = favorites,
                                recentlyPlayed = emptyList(),
                                catalogPool = SampleCatalog.sampleTracks,
                            )
                        },
                        shape = RoundedCornerShape(EchoRadius.pill),
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            OutlinedTextField(
                value = partnerCode,
                onValueChange = { partnerCode = it },
                label = { Text("Paste friend's echo://blend/... code (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    if (partnerCode.isNotBlank()) {
                        TextButton(
                            onClick = {
                                val parsed = TasteBlendEngine.parseTasteCode(partnerCode)
                                if (parsed != null) {
                                    activeResult = TasteBlendEngine.computeBlend(
                                        partnerName = "Friend",
                                        partnerVector = parsed,
                                        favorites = favorites,
                                        recentlyPlayed = emptyList(),
                                        catalogPool = SampleCatalog.sampleTracks,
                                    )
                                } else {
                                    Toast.makeText(context, "Invalid taste code", Toast.LENGTH_SHORT).show()
                                }
                            },
                        ) { Text("Apply") }
                    }
                },
            )

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "${activeResult.matchPercent}% Taste Match • ${activeResult.tier.label}",
                        style = MaterialTheme.typography.titleMedium.tabularFigures(),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = "${activeResult.blendedPlaylist.tracks.size} songs • Shared: ${activeResult.sharedArtists.take(3).joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        val myCode = TasteBlendEngine.exportUserTasteCode(favorites, emptyList())
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "Blend our music taste on ECHO: $myCode")
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share Taste Code"))
                    },
                    shape = RoundedCornerShape(EchoRadius.pill),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share My Code")
                }
                Button(
                    onClick = { onSaveAndPlay(activeResult) },
                    shape = RoundedCornerShape(EchoRadius.pill),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save & Play")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddAlbumSheet(
    detectedPlayedGenre: MusicGenre,
    searchResults: List<Playlist>,
    isSearching: Boolean,
    savedAlbumNames: Set<String>,
    onSearch: (String) -> Unit,
    onCreateAlbum: (String, MusicGenre) -> Unit,
    onSaveCatalogAlbum: (Playlist) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var albumName by remember { mutableStateOf("") }
    var selectedGenre by remember { mutableStateOf(MusicGenre.ALL) }
    var searchQuery by remember { mutableStateOf("") }

    val quickGenres = remember {
        listOf(MusicGenre.ALL) + MusicGenre.selectableGenres
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Add Album",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Every album automatically follows the genre & harmonic sync of its songs.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // 1. Create a Genre-Synced Album
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Create Max-Song Genre Album",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    OutlinedTextField(
                        value = albumName,
                        onValueChange = { albumName = it },
                        label = { Text("Album name (optional)") },
                        placeholder = {
                            val effective = if (selectedGenre == MusicGenre.ALL) detectedPlayedGenre else selectedGenre
                            Text("Default: ${effective.displayName} Edition")
                        },
                        singleLine = true,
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
                                text = if (genre == MusicGenre.ALL) {
                                    "Auto (${detectedPlayedGenre.shortLabel})"
                                } else {
                                    genre.shortLabel
                                },
                                isSelected = selectedGenre == genre,
                                onClick = { selectedGenre = genre },
                            )
                        }
                    }
                    Button(
                        onClick = { onCreateAlbum(albumName.trim(), selectedGenre) },
                        shape = RoundedCornerShape(EchoRadius.pill),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Album, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Create Album & Pack Max Songs")
                    }
                }
            }

            // 2. Or Search & Save an Official Album
            Text(
                text = "Or Search Official Albums",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = searchQuery,
                onValueChange = {
                    searchQuery = it
                    onSearch(it)
                },
                label = { Text("Search album or soundtrack") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = {
                            searchQuery = ""
                            onSearch("")
                        }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (isSearching) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ExpressiveLoadingIndicator(size = 32.dp)
                }
            } else if (searchResults.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    searchResults.take(6).forEach { album ->
                        val isSaved = album.name.lowercase().trim() in savedAlbumNames
                        val genre = EchoRecommendationEngine.dominantGenreOf(
                            album.tracks,
                            "${album.name} ${album.ownerName}",
                        )
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                EchoArtworkImage(
                                    imageUrl = album.coverArtUrl,
                                    contentDescription = album.name,
                                    seedKey = album.name,
                                    modifier = Modifier.size(48.dp),
                                    cornerRadius = 10.dp,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = album.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = buildString {
                                            append(album.ownerName)
                                            if (genre != MusicGenre.ALL) append(" • ${genre.shortLabel}")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = { onSaveCatalogAlbum(album) },
                                    enabled = !isSaved,
                                    shape = RoundedCornerShape(EchoRadius.pill),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isSaved) Icons.Rounded.Check else Icons.Filled.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isSaved) "Saved" else "Add")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
