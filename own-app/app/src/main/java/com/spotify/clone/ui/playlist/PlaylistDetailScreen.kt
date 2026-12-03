package com.spotify.clone.ui.playlist

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Reorder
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.PinnedLibraryStore
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.data.export.PlaylistExporter
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoActionPair
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoEmptyState
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoSearchField
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoSheetDetent
import com.spotify.clone.core.designsystem.EchoTrackRow
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.download.DownloadQuality
import com.spotify.clone.core.download.TrackDownloadManager
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.ShuffleMode
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.GenreAlbumCreator
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.library.sections.EditPlaylistAlert
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Playlist / album detail (spec 5.5): hero art, Play / Shuffle pair, icon row, then the track list.
 * The nav bar's inline title fades in as the hero scrolls away.
 */
@Composable
fun PlaylistDetailScreen(
    playlistId: String,
    onBack: () -> Unit,
    repository: AudioRepository,
    musicController: MusicController,
    onArtistClick: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val s = Echo.spacing
    val playbackState by musicController.playbackState.collectAsState()

    var playlist by remember { mutableStateOf<Playlist?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isDownloading by remember { mutableStateOf(false) }
    var isExtendingMaxGenre by remember { mutableStateOf(false) }
    var selectedTrackForOptions by remember { mutableStateOf<Track?>(null) }
    var filterQuery by remember { mutableStateOf("") }
    var isReorderMode by remember { mutableStateOf(false) }
    var showAddSongsSheet by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showEditPlaylistDialog by remember { mutableStateOf(false) }
    var editNameDraft by remember { mutableStateOf("") }
    var editDescDraft by remember { mutableStateOf("") }
    var showDownloadQualityPrompt by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val favoriteTracks by repository.getFavoriteTracks().collectAsState(initial = emptyList())
    val favIds = remember(favoriteTracks) { favoriteTracks.mapTo(HashSet()) { it.id } }

    val pinnedIds by PinnedLibraryStore.pinnedIds.collectAsState()
    val isPinned = remember(pinnedIds, playlistId) {
        playlistId in pinnedIds || PinnedLibraryStore.albumPinKey(playlistId) in pinnedIds
    }

    val downloadManager = remember { TrackDownloadManager.getInstance(context) }
    val downloadedPlaylistIds by downloadManager.downloadedPlaylistIds.collectAsState()
    val downloadedTrackIds by downloadManager.downloadedTrackIds.collectAsState()
    val configuredDownloadQuality by downloadManager.downloadQuality.collectAsState()

    LaunchedEffect(playlistId) {
        PinnedLibraryStore.init(context)
        isLoading = true
        playlist = repository.getPlaylistById(playlistId)
        isLoading = false
    }

    LaunchedEffect(playlistId, favIds) {
        if (playlistId == "pl_liked_songs" && !isLoading) {
            playlist = repository.getPlaylistById(playlistId)
        }
    }

    LaunchedEffect(playlistId) {
        if (playlistId.startsWith("pl_custom_")) {
            repository.getUserPlaylists().collect { all ->
                all.firstOrNull { it.id == playlistId }?.let { updated ->
                    playlist = updated
                }
            }
        } else if (playlistId.startsWith("album_custom_")) {
            repository.getCustomAlbumsFlow().collect { all ->
                all.firstOrNull { it.id == playlistId }?.let { updated ->
                    playlist = updated
                }
            }
        }
    }

    val listState = rememberLazyListState()
    val progress = rememberHeroProgress(listState)

    if (isLoading) {
        Box(modifier.fillMaxSize().background(Echo.colors.bg)) {
            CircularProgressIndicator(
                Modifier.size(s.space20).align(Alignment.Center),
                strokeWidth = s.space2,
                color = Echo.colors.textSecondary,
            )
            EchoNavBar(title = "Playlist", onBack = onBack, progress = { 1f }, modifier = Modifier.align(Alignment.TopCenter))
        }
        return
    }

    val rawPlaylist = playlist
    if (rawPlaylist == null) {
        Box(modifier.fillMaxSize().background(Echo.colors.bg)) {
            EchoEmptyState(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                title = "Playlist unavailable",
                message = "This playlist could not be loaded.",
                action = EchoAction("Go Back", onBack),
                modifier = Modifier.align(Alignment.Center),
            )
            EchoNavBar(title = "Playlist", onBack = onBack, progress = { 1f }, modifier = Modifier.align(Alignment.TopCenter))
        }
        return
    }

    val isAlbum = rawPlaylist.id.startsWith("album_") || rawPlaylist.id.startsWith("liked_album_")
    val isCustomAlbum = rawPlaylist.id.startsWith("album_custom_")
    val isCustomPlaylist = rawPlaylist.id.startsWith("pl_custom_") || isCustomAlbum
    val currentPlaylist = remember(rawPlaylist, favIds) {
        rawPlaylist.copy(
            tracks = rawPlaylist.tracks.map { t ->
                val fav = t.id in favIds
                if (t.isFavorite == fav) t else t.copy(isFavorite = fav)
            }
        )
    }
    val dominantGenre = remember(currentPlaylist.id, currentPlaylist.tracks) {
        EchoRecommendationEngine.dominantGenreOf(currentPlaylist.tracks, "${currentPlaylist.name} ${currentPlaylist.ownerName}")
    }
    val isDownloaded = remember(currentPlaylist.id, currentPlaylist.tracks, downloadedPlaylistIds, downloadedTrackIds) {
        downloadedPlaylistIds.contains(currentPlaylist.id) ||
            (currentPlaylist.tracks.isNotEmpty() && currentPlaylist.tracks.all { downloadedTrackIds.contains(it.id) })
    }
    val totalMinutes = remember(currentPlaylist.tracks) {
        (currentPlaylist.tracks.sumOf { it.durationMs } / 60_000L).coerceAtLeast(if (currentPlaylist.tracks.isEmpty()) 0L else 1L)
    }
    val hasTracks = currentPlaylist.tracks.isNotEmpty()

    fun moveTrack(index: Int, delta: Int) {
        val tracks = currentPlaylist.tracks.toMutableList()
        val target = index + delta
        if (index !in tracks.indices || target !in tracks.indices) return
        val item = tracks.removeAt(index)
        tracks.add(target, item)
        playlist = currentPlaylist.copy(tracks = tracks)
        scope.launch { repository.reorderPlaylistTracks(currentPlaylist.id, tracks.map { it.id }) }
    }

    fun removeTrackAt(track: Track) {
        val remaining = currentPlaylist.tracks.filterNot { it.id == track.id }
        playlist = currentPlaylist.copy(tracks = remaining)
        scope.launch {
            repository.removeTrackFromPlaylist(currentPlaylist.id, track.id)
            Toast.makeText(context, "Removed \"${track.title}\"", Toast.LENGTH_SHORT).show()
        }
    }

    fun startDownload(quality: DownloadQuality) {
        isDownloading = true
        Toast.makeText(context, "Downloading ${currentPlaylist.tracks.size} songs...", Toast.LENGTH_SHORT).show()
        downloadManager.downloadPlaylist(
            playlist = currentPlaylist,
            quality = quality,
            onProgress = { _, _ -> },
            onComplete = { count ->
                isDownloading = false
                Toast.makeText(context, "Downloaded $count songs", Toast.LENGTH_SHORT).show()
            }
        )
    }

    fun onDownloadClick() {
        when {
            isDownloaded -> {
                downloadManager.removePlaylistDownload(currentPlaylist.id)
                Toast.makeText(context, "Removed offline downloads", Toast.LENGTH_SHORT).show()
            }
            configuredDownloadQuality == DownloadQuality.PROMPT -> showDownloadQualityPrompt = true
            else -> startDownload(configuredDownloadQuality)
        }
    }

    fun playAll(shuffle: Boolean) {
        if (!hasTracks) return
        if (isAlbum && dominantGenre != MusicGenre.ALL) musicController.setGenreLock(dominantGenre)
        val queue = if (shuffle) currentPlaylist.tracks.shuffled() else currentPlaylist.tracks
        musicController.playTrack(queue.first(), queue)
    }

    // Smart Shuffle is a player mode: switch to it, then play. The controller weaves recommendations in off Main.
    fun smartShuffle() {
        if (!hasTracks) return
        if (isAlbum && dominantGenre != MusicGenre.ALL) musicController.setGenreLock(dominantGenre)
        musicController.setShuffleMode(ShuffleMode.SMART_SHUFFLE)
        musicController.playTrack(currentPlaylist.tracks.first(), currentPlaylist.tracks)
        Toast.makeText(
            context,
            if (isAlbum && dominantGenre != MusicGenre.ALL) "Smart Shuffle synced to ${dominantGenre.shortLabel}"
            else "Smart Shuffle on",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun smoothFlow() {
        scope.launch {
            val (harmonized, flowScore) = withContext(Dispatchers.Default) {
                EchoRecommendationEngine.harmonizeTracks(currentPlaylist.tracks)
            }
            playlist = currentPlaylist.copy(tracks = harmonized)
            if (isCustomPlaylist) repository.reorderPlaylistTracks(currentPlaylist.id, harmonized.map { it.id })
            Toast.makeText(context, "Smooth order applied (${(flowScore * 100).roundToInt()}% flow)", Toast.LENGTH_SHORT).show()
        }
    }

    val detectedPlaylistGenre = remember(currentPlaylist.tracks, currentPlaylist.name) {
        GenreAlbumCreator.detectPlayedSongsGenre(
            currentTrack = currentPlaylist.tracks.firstOrNull(),
            recentlyPlayed = currentPlaylist.tracks
        )
    }

    fun packMaxGenre() {
        if (isExtendingMaxGenre) return
        isExtendingMaxGenre = true
        scope.launch {
            val (extended, addedCount) = repository.extendPlaylistWithMaxGenreSongs(
                playlistId = currentPlaylist.id,
                targetGenreOverride = detectedPlaylistGenre
            )
            isExtendingMaxGenre = false
            if (extended != null) {
                playlist = extended
                Toast.makeText(
                    context,
                    "Added $addedCount ${detectedPlaylistGenre.shortLabel} songs (Total ${extended.tracks.size})",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val displayedTracks = remember(currentPlaylist.tracks, filterQuery, isReorderMode) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty() || isReorderMode) currentPlaylist.tracks
        else currentPlaylist.tracks.filter {
            it.title.lowercase().contains(q) || it.artistName.lowercase().contains(q) || it.albumName.lowercase().contains(q)
        }
    }

    val reducedMotion = LocalReducedMotion.current

    Box(modifier.fillMaxSize().background(Echo.colors.bg)) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = LocalMiniPlayerScrollClearance.current + safeDrawingBottomPadding() + s.s6),
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "playlist_hero", contentType = "playlist_hero") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = Echo.insets.navBarHeight + s.s4, start = s.screenMargin, end = s.screenMargin),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier
                            .size(s.artDetailHero)
                            .graphicsLayer {
                                if (!reducedMotion) {
                                    val p = progress()
                                    val heroScale = 1f - 0.10f * p
                                    scaleX = heroScale
                                    scaleY = heroScale
                                    translationY = p * 18f
                                    alpha = 1f - 0.35f * p
                                }
                            }
                            .shadow(s.s4, Echo.shapes.feature, spotColor = Echo.colors.scrim)
                            .clip(Echo.shapes.feature)
                            .border(s.hairline, Echo.colors.separator, Echo.shapes.feature)
                            .background(Echo.colors.fill),
                        contentAlignment = Alignment.Center
                    ) {
                        if (currentPlaylist.id == "pl_liked_songs") {
                            Box(Modifier.fillMaxSize().background(Echo.colors.accent), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Favorite, "Liked Songs", tint = Echo.colors.onAccent, modifier = Modifier.size(s.s10))
                            }
                        } else {
                            EchoArtworkImage(
                                imageUrl = currentPlaylist.coverArtUrl,
                                contentDescription = currentPlaylist.name,
                                seedKey = currentPlaylist.name,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Spacer(Modifier.height(s.s5))
                    Text(
                        currentPlaylist.name,
                        style = Echo.type.title1,
                        color = Echo.colors.textPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                    val owner = currentPlaylist.ownerName
                    if (owner.isNotBlank()) {
                        Text(
                            owner,
                            style = Echo.type.callout,
                            color = Echo.colors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = if (isAlbum && onArtistClick != null) Modifier.echoPress { onArtistClick(owner) } else Modifier
                        )
                    }
                    Text(
                        buildString {
                            append("${currentPlaylist.tracks.size} ${if (currentPlaylist.tracks.size == 1) "song" else "songs"}")
                            if (totalMinutes > 0L) append(" · $totalMinutes min")
                            if (dominantGenre != MusicGenre.ALL) append(" · ${dominantGenre.shortLabel}")
                        },
                        style = Echo.type.footnote,
                        color = Echo.colors.textSecondary,
                    )
                    if (currentPlaylist.description.isNotBlank()) {
                        Text(
                            currentPlaylist.description,
                            style = Echo.type.footnote,
                            color = Echo.colors.textSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = s.s2)
                        )
                    }
                    Spacer(Modifier.height(s.s4))
                    EchoActionPair(
                        primary = EchoAction("Play", { playAll(false) }, Icons.Filled.PlayArrow),
                        secondary = EchoAction("Shuffle", { playAll(true) }, Icons.Filled.Shuffle),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = s.s2),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isDownloading) {
                            Box(Modifier.size(s.minHitArea), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(s.space20), strokeWidth = s.space2, color = Echo.colors.accent)
                            }
                        } else {
                            EchoIconButton(
                                if (isDownloaded) Icons.Filled.DownloadDone else Icons.Filled.Download,
                                if (isDownloaded) "Remove download" else "Download",
                                { onDownloadClick() },
                                tint = Echo.colors.accent,
                                enabled = hasTracks,
                            )
                        }
                        if (isCustomPlaylist) {
                            EchoIconButton(Icons.Filled.Add, "Add songs", { showAddSongsSheet = true }, tint = Echo.colors.accent)
                        }
                        EchoIconButton(
                            Icons.Filled.Share,
                            "Share playlist",
                            {
                                val shareIntent = PlaylistExporter.createLinkShareIntent(currentPlaylist)
                                context.startActivity(Intent.createChooser(shareIntent, "Share ${currentPlaylist.name}"))
                            },
                            tint = Echo.colors.accent,
                            enabled = hasTracks,
                        )
                        EchoIconButton(Icons.Filled.MoreHoriz, "More", { showMoreSheet = true }, tint = Echo.colors.accent)
                    }
                }
            }

            if (!hasTracks) {
                item(key = "playlist_empty", contentType = "empty_state") {
                    EchoEmptyState(
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        title = if (currentPlaylist.id == "pl_liked_songs") "No liked songs yet" else "This playlist is empty",
                        message = if (currentPlaylist.id == "pl_liked_songs") "Tap the heart button on any song to save it here."
                        else "Add your favorite songs to start listening.",
                        action = if (isCustomPlaylist) EchoAction("Add Songs", { showAddSongsSheet = true }) else null,
                    )
                }
            } else {
                if (isCustomPlaylist) {
                    item(key = "playlist_add_songs_row", contentType = "action_row") {
                        EchoRow(
                            leading = { Icon(Icons.Filled.Add, null, tint = Echo.colors.accent, modifier = Modifier.size(s.iconDefault)) },
                            title = "Add songs",
                            onClick = { showAddSongsSheet = true },
                        )
                    }
                }
                if (currentPlaylist.tracks.size > 4 && !isReorderMode) {
                    item(key = "playlist_find_bar", contentType = "search_bar") {
                        EchoSearchField(
                            value = filterQuery,
                            onValueChange = { filterQuery = it },
                            placeholder = "Find in ${currentPlaylist.name}",
                            modifier = Modifier.padding(horizontal = s.screenMargin, vertical = s.s2),
                        )
                    }
                }
                if (displayedTracks.isEmpty()) {
                    item(key = "playlist_no_match") {
                        Text(
                            "No tracks matching \"$filterQuery\"",
                            style = Echo.type.subhead,
                            color = Echo.colors.textSecondary,
                            modifier = Modifier.padding(s.screenMargin)
                        )
                    }
                } else if (isReorderMode && isCustomPlaylist) {
                    itemsIndexedReorder(displayedTracks, ::moveTrack, ::removeTrackAt)
                } else {
                    items(displayedTracks.size, key = { "${displayedTracks[it].id}_$it" }) { index ->
                        val track = displayedTracks[index]
                        EchoTrackRow(
                            track = track,
                            isPlaying = playbackState.currentTrack?.id == track.id && playbackState.isPlaying,
                            showSeparator = index < displayedTracks.lastIndex,
                            onClick = {
                                if (isAlbum && dominantGenre != MusicGenre.ALL) {
                                    musicController.setGenreLock(dominantGenre)
                                }
                                musicController.playTrack(track, currentPlaylist.tracks)
                            },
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
                }
            }
        }

        EchoNavBar(
            title = currentPlaylist.name,
            onBack = onBack,
            progress = progress,
            modifier = Modifier.align(Alignment.TopCenter),
            actions = {
                if (currentPlaylist.id != "pl_liked_songs") {
                    val pinKey = if (currentPlaylist.id.startsWith("album_")) PinnedLibraryStore.albumPinKey(currentPlaylist.id) else currentPlaylist.id
                    EchoIconButton(
                        if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        if (isPinned) "Unpin" else "Pin to Library",
                        {
                            val nowPinned = PinnedLibraryStore.togglePin(pinKey)
                            Toast.makeText(context, if (nowPinned) "Pinned to Library" else "Unpinned", Toast.LENGTH_SHORT).show()
                        },
                        EchoIconButtonStyle.Tinted,
                        tint = if (isPinned) Echo.colors.accent else null,
                    )
                }
                if (isCustomPlaylist) {
                    EchoIconButton(
                        Icons.Filled.Edit,
                        "Edit playlist",
                        {
                            editNameDraft = currentPlaylist.name
                            editDescDraft = currentPlaylist.description
                            showEditPlaylistDialog = true
                        },
                        EchoIconButtonStyle.Tinted,
                    )
                }
            },
        )
    }

    if (showMoreSheet) {
        EchoSheet(onDismiss = { showMoreSheet = false }, title = currentPlaylist.name, detents = setOf(EchoSheetDetent.Medium)) {
            EchoGroupSection {
                if (currentPlaylist.tracks.size >= 2) {
                    row(Icons.Rounded.AutoAwesome, "Smart Shuffle", subtitle = "Shuffle with fresh picks mixed in", onClick = { showMoreSheet = false; smartShuffle() })
                    row(Icons.Rounded.GraphicEq, "Smooth Flow", subtitle = "Reorder for smoother transitions", onClick = { showMoreSheet = false; smoothFlow() })
                }
                row(
                    Icons.Filled.Add,
                    if (isExtendingMaxGenre) "Packing ${detectedPlaylistGenre.shortLabel} songs..." else "Add Max ${detectedPlaylistGenre.shortLabel} Songs",
                    onClick = { showMoreSheet = false; packMaxGenre() },
                )
                if (isCustomPlaylist && currentPlaylist.tracks.size >= 2) {
                    row(
                        if (isReorderMode) Icons.Filled.Check else Icons.Rounded.Reorder,
                        if (isReorderMode) "Done reordering" else "Reorder songs",
                        onClick = {
                            isReorderMode = !isReorderMode
                            if (isReorderMode) filterQuery = ""
                            showMoreSheet = false
                        },
                    )
                }
                row(
                    Icons.Rounded.ContentCopy,
                    "Copy Playlist Link",
                    onClick = {
                        clipboard.setText(AnnotatedString(PlaylistExporter.buildShareLink(currentPlaylist)))
                        showMoreSheet = false
                        Toast.makeText(context, "Playlist link copied", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
    }

    if (showEditPlaylistDialog) {
        EditPlaylistAlert(
            name = editNameDraft,
            description = editDescDraft,
            onNameChange = { editNameDraft = it },
            onDescriptionChange = { editDescDraft = it },
            onDismiss = { showEditPlaylistDialog = false },
            onSave = {
                val clean = editNameDraft.trim()
                if (clean.isNotBlank()) {
                    scope.launch {
                        repository.updatePlaylistDetails(currentPlaylist.id, clean, editDescDraft)
                        playlist = repository.getPlaylistById(currentPlaylist.id)
                        showEditPlaylistDialog = false
                        Toast.makeText(context, "Playlist updated", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    if (showAddSongsSheet) {
        AddSongsToPlaylistSheet(
            playlist = currentPlaylist,
            repository = repository,
            onDismiss = { showAddSongsSheet = false },
            onTrackAdded = { addedTrack ->
                scope.launch {
                    repository.addTrackToPlaylist(addedTrack, currentPlaylist.id)
                    playlist = repository.getPlaylistById(currentPlaylist.id)
                }
            }
        )
    }

    selectedTrackForOptions?.let { track ->
        TrackOptionsBottomSheet(
            track = track,
            musicController = musicController,
            onDismiss = { selectedTrackForOptions = null },
            onViewArtist = onArtistClick,
            onRemoveFromPlaylist = if (isCustomPlaylist) {
                { removeTrackAt(track) }
            } else null
        )
    }

    if (showDownloadQualityPrompt) {
        EchoSheet(
            onDismiss = { showDownloadQualityPrompt = false },
            title = "Download quality",
            detents = setOf(EchoSheetDetent.Medium),
        ) {
            DownloadQuality.entries.filter { it != DownloadQuality.PROMPT }.forEach { quality ->
                EchoRow(
                    title = quality.label,
                    onClick = {
                        showDownloadQualityPrompt = false
                        startDownload(quality)
                    },
                )
            }
        }
    }
}

/** Reorder-mode rows: move up / down / remove as three 44 dp icon buttons. */
private fun androidx.compose.foundation.lazy.LazyListScope.itemsIndexedReorder(
    tracks: List<Track>,
    move: (Int, Int) -> Unit,
    remove: (Track) -> Unit,
) {
    items(tracks.size, key = { "reorder_${tracks[it].id}_$it" }) { index ->
        val track = tracks[index]
        EchoRow(
            leading = {
                EchoArtworkImage(
                    imageUrl = track.coverArtUrl,
                    contentDescription = null,
                    seedKey = track.title,
                    modifier = Modifier.size(Echo.spacing.artRow),
                    cornerRadius = Echo.radius.r8,
                )
            },
            title = track.title,
            subtitle = track.artistName,
            showSeparator = index < tracks.lastIndex,
            trailing = {
                Row {
                    EchoIconButton(Icons.Filled.KeyboardArrowUp, "Move up", { move(index, -1) }, enabled = index > 0, tint = Echo.colors.textPrimary)
                    EchoIconButton(Icons.Filled.KeyboardArrowDown, "Move down", { move(index, +1) }, enabled = index < tracks.lastIndex, tint = Echo.colors.textPrimary)
                    EchoIconButton(Icons.Filled.DeleteOutline, "Remove song", { remove(track) }, tint = Echo.colors.danger)
                }
            },
        )
    }
}

@Composable
private fun AddSongsToPlaylistSheet(
    playlist: Playlist,
    repository: AudioRepository,
    onDismiss: () -> Unit,
    onTrackAdded: (Track) -> Unit
) {
    val s = Echo.spacing
    var query by remember { mutableStateOf("") }
    var remoteResults by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var addedIds by remember(playlist.id, playlist.tracks) {
        mutableStateOf(playlist.tracks.map { it.id }.toSet())
    }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            remoteResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        delay(280L)
        remoteResults = runCatching { repository.search(q) }.getOrDefault(emptyList())
        isSearching = false
    }

    val curatedCandidates = remember(query) {
        val q = query.trim().lowercase()
        val all = WorldOnboardingCatalog.allOnboardingTracks()
        if (q.isBlank()) all.take(25)
        else all.filter {
            it.title.lowercase().contains(q) || it.artistName.lowercase().contains(q) || it.albumName.lowercase().contains(q)
        }.take(20)
    }

    val displayTracks = remember(remoteResults, curatedCandidates) {
        (remoteResults + curatedCandidates).distinctBy { "${it.title.lowercase()}|${it.artistName.lowercase()}" }
    }

    EchoSheet(onDismiss, title = "Add to ${playlist.name}", detents = setOf(EchoSheetDetent.Large)) {
        EchoSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = "Search any song worldwide",
            modifier = Modifier.padding(bottom = s.s2),
        )
        if (isSearching) {
            Box(Modifier.fillMaxWidth().padding(vertical = s.s2), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(s.space20), strokeWidth = s.space2, color = Echo.colors.textSecondary)
            }
        }
        LazyColumn(Modifier.fillMaxWidth().height(s.space80 * 5)) {
            items(displayTracks.size, key = { idx -> "add_${displayTracks[idx].id}_$idx" }) { idx ->
                val tr = displayTracks[idx]
                val alreadyAdded = tr.id in addedIds
                EchoRow(
                    leading = {
                        EchoArtworkImage(
                            imageUrl = tr.coverArtUrl,
                            contentDescription = null,
                            seedKey = tr.title,
                            modifier = Modifier.size(s.artRow),
                            cornerRadius = Echo.radius.r8,
                        )
                    },
                    title = tr.title,
                    subtitle = tr.artistName,
                    onClick = if (alreadyAdded) null else ({
                        addedIds = addedIds + tr.id
                        onTrackAdded(tr)
                    }),
                    trailing = {
                        Icon(
                            if (alreadyAdded) Icons.Filled.Check else Icons.Filled.Add,
                            if (alreadyAdded) "Added" else "Add",
                            tint = Echo.colors.accent,
                            modifier = Modifier.padding(end = s.s3).size(s.iconDefault),
                        )
                    },
                )
            }
        }
    }
}
