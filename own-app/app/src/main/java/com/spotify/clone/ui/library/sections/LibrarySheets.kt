package com.spotify.clone.ui.library.sections

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoSheetDetent
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.download.DownloadQuality
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.TasteBlendEngine
import com.spotify.clone.core.recommendation.TasteMatchResult
import com.spotify.clone.ui.library.LibrarySort
import com.spotify.clone.ui.podcast.PodcastEpisode
import com.spotify.clone.ui.podcast.PodcastShow

@Composable
internal fun CreateSheet(
    onDismiss: () -> Unit,
    onNewPlaylist: () -> Unit,
    onAddAlbum: () -> Unit,
    onGenerator: () -> Unit,
    onTasteBlend: () -> Unit,
    onImport: () -> Unit,
) {
    EchoSheet(onDismiss, title = "Create") {
        EchoGroupSection {
            row(Icons.AutoMirrored.Rounded.PlaylistAdd, "New Playlist", subtitle = "Build a custom playlist from any song", onClick = onNewPlaylist)
            row(Icons.Rounded.Album, "Add Album", subtitle = "Genre-synced album or save releases", onClick = onAddAlbum)
            row(Icons.Rounded.AutoAwesome, "Auto Mix & Albums", subtitle = "Build synced mixes for your taste", onClick = onGenerator)
            row(Icons.Rounded.GroupAdd, "Taste Blend", subtitle = "Merge your taste with a friend or vibe", onClick = onTasteBlend)
            row(Icons.Filled.FileOpen, "Import Playlist", subtitle = "Spotify link, CSV, or M3U file", onClick = onImport)
        }
    }
}

@Composable
internal fun SortSheet(current: LibrarySort, onSelect: (LibrarySort) -> Unit, onDismiss: () -> Unit) {
    EchoSheet(onDismiss, title = "Sort by", detents = setOf(EchoSheetDetent.Medium)) {
        LibrarySort.entries.forEach { option ->
            EchoRow(
                title = option.label,
                active = option == current,
                onClick = { onSelect(option) },
                trailing = if (option == current) {
                    { Icon(Icons.Filled.Check, null, tint = Echo.colors.accent, modifier = Modifier.size(Echo.spacing.iconDefault)) }
                } else null,
            )
        }
    }
}

@Composable
internal fun QualitySheet(current: DownloadQuality, onSelect: (DownloadQuality) -> Unit, onDismiss: () -> Unit) {
    EchoSheet(onDismiss, title = "Offline audio quality", detents = setOf(EchoSheetDetent.Medium)) {
        DownloadQuality.entries.forEach { quality ->
            EchoRow(
                title = quality.label,
                active = quality == current,
                onClick = { onSelect(quality) },
                trailing = if (quality == current) {
                    { Icon(Icons.Filled.Check, null, tint = Echo.colors.accent, modifier = Modifier.size(Echo.spacing.iconDefault)) }
                } else null,
            )
        }
    }
}

@Composable
internal fun PlaylistMenuSheet(
    playlist: Playlist,
    isPinned: Boolean,
    onDismiss: () -> Unit,
    onPin: () -> Unit,
    onEdit: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    EchoSheet(onDismiss, title = playlist.name, detents = setOf(EchoSheetDetent.Medium)) {
        EchoGroupSection {
            row(Icons.Filled.PushPin, if (isPinned) "Unpin from Library" else "Pin to Top", onClick = onPin)
            row(Icons.Filled.Edit, "Rename & Edit Details", onClick = onEdit)
            row(Icons.Filled.Share, "Export Playlist (.m3u8)", onClick = onExport)
        }
        Spacer(Modifier.height(Echo.spacing.s4))
        EchoGroupSection {
            row(Icons.Filled.DeleteOutline, "Delete Playlist", danger = true, onClick = onDelete)
        }
    }
}

@Composable
internal fun ArtistMenuSheet(
    name: String,
    isPinned: Boolean,
    onDismiss: () -> Unit,
    onPin: () -> Unit,
    onRadio: () -> Unit,
    onUnfollow: () -> Unit,
) {
    EchoSheet(onDismiss, title = name, detents = setOf(EchoSheetDetent.Medium)) {
        EchoGroupSection {
            row(Icons.Filled.PushPin, if (isPinned) "Unpin Artist" else "Pin to Top", onClick = onPin)
            row(Icons.Filled.Radio, "Play Artist Radio", onClick = onRadio)
        }
        Spacer(Modifier.height(Echo.spacing.s4))
        EchoGroupSection {
            row(Icons.Filled.DeleteOutline, "Unfollow Artist", danger = true, onClick = onUnfollow)
        }
    }
}

@Composable
internal fun PodcastSheet(
    show: PodcastShow,
    isSubscribed: Boolean,
    progressOf: (PodcastEpisode) -> Float?,
    onDismiss: () -> Unit,
    onToggleSubscribe: () -> Unit,
    onEpisode: (PodcastEpisode) -> Unit,
) {
    EchoSheet(
        onDismiss,
        title = show.title,
        trailingAction = EchoAction(if (isSubscribed) "Subscribed" else "Subscribe", onToggleSubscribe),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("${show.host} · ${show.category}", style = Echo.type.subhead, color = Echo.colors.textSecondary)
            Text(show.description, style = Echo.type.footnote, color = Echo.colors.textSecondary, modifier = Modifier.padding(vertical = Echo.spacing.s3))
            show.episodes.forEachIndexed { i, ep ->
                EchoRow(
                    title = ep.title,
                    subtitle = buildString {
                        append("${ep.releaseDate} · ${(ep.durationMs / 60_000L).coerceAtLeast(1)} min")
                        progressOf(ep)?.let { append(" · ${(it * 100).toInt()}%") }
                    },
                    showSeparator = i < show.episodes.lastIndex,
                    onClick = { onEpisode(ep) },
                    trailing = { Icon(Icons.Filled.PlayArrow, "Play episode", tint = Echo.colors.accent) },
                )
            }
        }
    }
}

@Composable
internal fun TasteBlendCreatorSheet(
    favorites: List<Track>,
    onDismiss: () -> Unit,
    onSaveAndPlay: (TasteMatchResult) -> Unit,
) {
    val context = LocalContext.current
    var partnerCode by remember { mutableStateOf("") }
    var activeResult by remember { mutableStateOf<TasteMatchResult?>(null) }
    val scope = rememberCoroutineScope()
    var blendJob by remember { mutableStateOf<Job?>(null) }
    // The blend runs off the main thread; the newest request wins.
    fun blend(partnerName: String, vector: FloatArray) {
        blendJob?.cancel()
        blendJob = scope.launch {
            activeResult = TasteBlendEngine.computeBlendAsync(
                partnerName = partnerName,
                partnerVector = vector,
                favorites = favorites,
                recentlyPlayed = emptyList(),
                catalogPool = SampleCatalog.sampleTracks,
            )
        }
    }
    LaunchedEffect(Unit) {
        val first = TasteBlendEngine.partnerPresets.first()
        blend(first.name, first.tasteVector)
    }
    val s = Echo.spacing

    EchoSheet(onDismiss, title = "Create Taste Blend", detents = setOf(EchoSheetDetent.Large)) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(s.s3)) {
            Text(
                "Mix your favorites with a friend's taste code or pick a music archetype.",
                style = Echo.type.footnote,
                color = Echo.colors.textSecondary,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(s.s2)) {
                items(TasteBlendEngine.partnerPresets, key = { it.name }) { preset ->
                    EchoChip(preset.name, activeResult?.partnerName == preset.name, { blend(preset.name, preset.tasteVector) })
                }
            }
            OutlinedTextField(
                value = partnerCode,
                onValueChange = { partnerCode = it },
                label = { Text("Friend's echo://blend/... code (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    if (partnerCode.isNotBlank()) {
                        EchoButton("Apply", {
                            val parsed = TasteBlendEngine.parseTasteCode(partnerCode)
                            if (parsed != null) {
                                blend("Friend", parsed)
                            } else {
                                Toast.makeText(context, "Invalid taste code", Toast.LENGTH_SHORT).show()
                            }
                        }, style = EchoButtonStyle.Plain, size = EchoButtonSize.Compact)
                    }
                },
            )
            activeResult?.let { result ->
                Column {
                    Text(
                        "${result.matchPercent}% Taste Match · ${result.tier.label}",
                        style = Echo.type.headline.tabularFigures(),
                        color = Echo.colors.textPrimary,
                    )
                    Text(
                        "${result.blendedPlaylist.tracks.size} songs · Shared: ${result.sharedArtists.take(3).joinToString(", ")}",
                        style = Echo.type.footnote,
                        color = Echo.colors.textSecondary,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(s.s3)) {
                EchoButton(
                    "Share My Code",
                    {
                        val myCode = TasteBlendEngine.exportUserTasteCode(favorites, emptyList())
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "Blend our music taste on ECHO: $myCode")
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share Taste Code"))
                    },
                    style = EchoButtonStyle.Tinted,
                    leadingIcon = Icons.Filled.Share,
                    modifier = Modifier.weight(1f),
                )
                EchoButton(
                    "Save & Play",
                    { activeResult?.let(onSaveAndPlay) },
                    enabled = activeResult != null,
                    leadingIcon = Icons.Filled.PlayArrow,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun AddAlbumSheet(
    detectedPlayedGenre: MusicGenre,
    searchResults: List<Playlist>,
    isSearching: Boolean,
    savedAlbumNames: Set<String>,
    onSearch: (String) -> Unit,
    onCreateAlbum: (String, MusicGenre) -> Unit,
    onSaveCatalogAlbum: (Playlist) -> Unit,
    onDismiss: () -> Unit,
) {
    var albumName by remember { mutableStateOf("") }
    var selectedGenre by remember { mutableStateOf(MusicGenre.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    val quickGenres = remember { listOf(MusicGenre.ALL) + MusicGenre.selectableGenres }
    val s = Echo.spacing

    EchoSheet(onDismiss, title = "Add Album", detents = setOf(EchoSheetDetent.Large)) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(s.s3)) {
            Text(
                "Every album follows the genre and harmonic sync of its songs.",
                style = Echo.type.footnote,
                color = Echo.colors.textSecondary,
            )
            Text("Create max-song genre album", style = Echo.type.headline, color = Echo.colors.textPrimary)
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
            LazyRow(horizontalArrangement = Arrangement.spacedBy(s.s2)) {
                items(quickGenres, key = { it.id }) { genre ->
                    EchoChip(
                        if (genre == MusicGenre.ALL) "Auto (${detectedPlayedGenre.shortLabel})" else genre.shortLabel,
                        selectedGenre == genre,
                        { selectedGenre = genre },
                    )
                }
            }
            EchoButton(
                "Create Album & Pack Max Songs",
                { onCreateAlbum(albumName.trim(), selectedGenre) },
                leadingIcon = Icons.Rounded.Album,
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Or search official albums", style = Echo.type.headline, color = Echo.colors.textPrimary, modifier = Modifier.padding(top = s.s3))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it; onSearch(it) },
                label = { Text("Search album or soundtrack") },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        com.spotify.clone.core.designsystem.EchoIconButton(Icons.Filled.Clear, "Clear", { searchQuery = ""; onSearch("") })
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (isSearching) {
                Box(Modifier.fillMaxWidth().padding(vertical = s.s3), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(s.space20), strokeWidth = s.space2, color = Echo.colors.textSecondary)
                }
            } else {
                searchResults.take(6).forEachIndexed { i, album ->
                    val isSaved = album.name.lowercase().trim() in savedAlbumNames
                    val genre = EchoRecommendationEngine.dominantGenreOf(album.tracks, "${album.name} ${album.ownerName}")
                    EchoRow(
                        leading = {
                            EchoArtworkImage(
                                imageUrl = album.coverArtUrl,
                                contentDescription = null,
                                seedKey = album.name,
                                modifier = Modifier.size(s.artRow),
                                cornerRadius = Echo.radius.r8,
                            )
                        },
                        title = album.name,
                        subtitle = buildString {
                            append(album.ownerName)
                            if (genre != MusicGenre.ALL) append(" · ${genre.shortLabel}")
                        },
                        showSeparator = i < minOf(6, searchResults.size) - 1,
                        trailing = {
                            EchoButton(
                                if (isSaved) "Saved" else "Add",
                                { onSaveCatalogAlbum(album) },
                                style = EchoButtonStyle.Tinted,
                                size = EchoButtonSize.Compact,
                                enabled = !isSaved,
                            )
                        },
                    )
                }
            }
        }
    }
}
