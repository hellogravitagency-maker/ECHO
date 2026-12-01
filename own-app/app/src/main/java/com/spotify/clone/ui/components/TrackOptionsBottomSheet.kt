package com.spotify.clone.ui.components

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAlert
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.download.TrackDownloadManager
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun TrackOptionsBottomSheet(
    track: Track,
    musicController: MusicController,
    onDismiss: () -> Unit,
    onSleepTimerClick: (() -> Unit)? = null,
    onEqualizerClick: (() -> Unit)? = null,
    onSpeedClick: (() -> Unit)? = null,
    onGenreRadioClick: (() -> Unit)? = null,
    onSongCreditsClick: (() -> Unit)? = null,
    onViewArtist: ((String) -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onDismissRecommendation: ((Track) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { AudioRepository(context.applicationContext) }
    val playbackSpeed by musicController.playbackSpeed.collectAsState()
    val sleepTimerRemaining by musicController.sleepTimerRemainingSeconds.collectAsState()
    val downloadManager = remember { TrackDownloadManager.getInstance(context) }
    val downloadedTrackIds by downloadManager.downloadedTrackIds.collectAsState()
    val isDownloaded = track.id in downloadedTrackIds
    val c = Echo.colors

    var showPlaylistPicker by remember { mutableStateOf(false) }
    var userPlaylists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showCreditsSheet by remember { mutableStateOf(false) }
    var showSoundCode by remember { mutableStateOf(false) }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    EchoSheet(onDismiss = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
            TrackHeader(track)

            EchoGroupSection {
                row(Icons.AutoMirrored.Filled.QueueMusic, "Play Next", onClick = {
                    musicController.playNext(track)
                    toast("Playing next: \"${track.title}\"")
                    onDismiss()
                })
                row(Icons.AutoMirrored.Filled.QueueMusic, "Add to Queue", onClick = {
                    musicController.addToQueue(track)
                    toast("Added to Queue")
                    onDismiss()
                })
                row(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to Playlist", onClick = {
                    scope.launch {
                        userPlaylists = repository.getUserPlaylists().first()
                        showPlaylistPicker = true
                    }
                })
                row(
                    if (track.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    if (track.isFavorite) "Remove from Liked Songs" else "Like Song",
                    onClick = {
                        musicController.toggleFavorite(track)
                        toast(if (track.isFavorite) "Removed from Liked Songs" else "Added to Liked Songs")
                        onDismiss()
                    },
                )
                row(
                    if (isDownloaded) Icons.Filled.DownloadDone else Icons.Filled.Download,
                    if (isDownloaded) "Remove Download" else "Download for Offline",
                    onClick = {
                        if (isDownloaded) {
                            downloadManager.removeTrackDownload(track.id)
                            toast("Removed download")
                        } else {
                            val appCtx = context.applicationContext
                            toast("Downloading \"${track.title}\"…")
                            downloadManager.downloadTrack(track) { ok ->
                                Toast.makeText(appCtx, if (ok) "Downloaded \"${track.title}\"" else "Download failed", Toast.LENGTH_SHORT).show()
                            }
                        }
                        onDismiss()
                    },
                )
            }

            val trackGenre = com.spotify.clone.core.model.MusicGenre.inferGenre(track)
            EchoGroupSection {
                row(
                    Icons.Filled.Radio,
                    if (onGenreRadioClick != null) "Song & Genre Radio" else "Go to Song Radio",
                    onClick = {
                        onDismiss()
                        if (onGenreRadioClick != null) {
                            onGenreRadioClick()
                        } else {
                            musicController.playSameGenreRadio(track)
                            toast("Starting Song Radio")
                        }
                    },
                )
                row(Icons.Outlined.Album, "Create ${trackGenre.shortLabel} Album (Max Songs)", onClick = {
                    val appContext = context.applicationContext
                    Toast.makeText(appContext, "Creating max-song ${trackGenre.shortLabel} album...", Toast.LENGTH_SHORT).show()
                    // Detach from sheet-scoped coroutine so dismissing the sheet does not cancel creation.
                    kotlinx.coroutines.CoroutineScope(
                        kotlinx.coroutines.Dispatchers.Main + kotlinx.coroutines.SupervisorJob()
                    ).launch {
                        runCatching {
                            val res = repository.createGenreAlbum(targetGenre = trackGenre, seedTrack = track)
                            Toast.makeText(
                                appContext,
                                "Saved \"${res.album.name}\" (${res.addedCount} songs) to Library Albums",
                                Toast.LENGTH_LONG
                            ).show()
                        }.onFailure {
                            Toast.makeText(appContext, "Could not create ${trackGenre.shortLabel} album", Toast.LENGTH_SHORT).show()
                        }
                    }
                    onDismiss()
                })
                if (onEqualizerClick != null) {
                    row(Icons.Filled.GraphicEq, "Sound & Audio", onClick = { onDismiss(); onEqualizerClick() })
                }
                if (onSpeedClick != null) {
                    row(
                        Icons.Filled.Speed,
                        "Playback Speed",
                        value = if (playbackSpeed != 1.0f) "${playbackSpeed}x" else null,
                        onClick = { onDismiss(); onSpeedClick() },
                    )
                }
                if (onSleepTimerClick != null) {
                    row(
                        Icons.Outlined.Bedtime,
                        "Sleep Timer",
                        value = sleepTimerRemaining?.let { String.format(Locale.US, "%d:%02d", it / 60L, it % 60L) },
                        onClick = { onDismiss(); onSleepTimerClick() },
                    )
                }
            }

            EchoGroupSection {
                if (onViewArtist != null) {
                    row(Icons.Outlined.Person, "Go to Artist", onClick = { onDismiss(); onViewArtist(track.artistName) })
                }
                row(Icons.Filled.Info, "View Song Credits", onClick = {
                    if (onSongCreditsClick != null) {
                        onDismiss()
                        onSongCreditsClick()
                    } else {
                        showCreditsSheet = true
                    }
                })
                row(Icons.Filled.QrCode2, "Show Sound Code", onClick = { showSoundCode = true })
                row(Icons.Filled.Share, "Share Song", onClick = { shareTrack(context, track); onDismiss() })
            }

            EchoGroupSection {
                row(Icons.Filled.VisibilityOff, "Hide this song", danger = true, onClick = {
                    EchoRecommendationEngine.dismissRecommendation(track)
                    onDismissRecommendation?.invoke(track)
                    toast("Hidden \"${track.title}\"")
                    onDismiss()
                })
                if (onRemoveFromPlaylist != null) {
                    row(Icons.Filled.DeleteOutline, "Remove from this Playlist", danger = true, onClick = {
                        onDismiss()
                        onRemoveFromPlaylist()
                    })
                }
            }
        }
    }

    if (showPlaylistPicker) {
        EchoSheet(onDismiss = { showPlaylistPicker = false }, title = "Add to Playlist") {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                EchoGroupSection(footer = if (userPlaylists.isEmpty()) "No playlists yet. Create one above." else null) {
                    row(Icons.Filled.Add, "New Playlist", onClick = {
                        showPlaylistPicker = false
                        showCreatePlaylist = true
                    })
                    userPlaylists.forEach { pl ->
                        row(title = pl.name, onClick = {
                            scope.launch {
                                repository.addTrackToPlaylist(track, pl.id)
                                toast("Added to ${pl.name}")
                                showPlaylistPicker = false
                                onDismiss()
                            }
                        })
                    }
                }
            }
        }
    }

    if (showCreatePlaylist) {
        val create = {
            val name = newPlaylistName.trim().ifBlank { "My Playlist" }
            scope.launch {
                val newPl = repository.createPlaylist(name)
                repository.addTrackToPlaylist(track, newPl.id)
                toast("Added to \"$name\"")
                newPlaylistName = ""
                showCreatePlaylist = false
                onDismiss()
            }
            Unit
        }
        EchoAlert(
            onDismiss = { showCreatePlaylist = false },
            title = "New Playlist",
            confirmLabel = "Create",
            onConfirm = create,
        ) {
            EchoTextField(newPlaylistName, { newPlaylistName = it }, "Playlist name", Modifier.padding(top = Echo.spacing.s3))
        }
    }

    if (showCreditsSheet) {
        SongCreditsSheet(track = track, onDismiss = { showCreditsSheet = false })
    }

    if (showSoundCode) {
        EchoSheet(onDismiss = { showSoundCode = false }, title = "Sound Code") {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
                TrackHeader(track)
                EchoScannableBarcode(trackId = track.id, trackTitle = track.title, modifier = Modifier.fillMaxWidth())
                Text(
                    "Scan or share this code in ECHO Search to jump straight to this song.",
                    style = Echo.type.footnote,
                    color = c.textSecondary,
                )
                EchoButton("Share", { shareTrack(context, track); showSoundCode = false }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun TrackHeader(track: Track) {
    val c = Echo.colors
    Row(Modifier.fillMaxWidth().padding(top = Echo.spacing.s1), verticalAlignment = Alignment.CenterVertically) {
        EchoArtworkImage(
            imageUrl = track.coverArtUrl,
            contentDescription = null,
            seedKey = "${track.title}_${track.artistName}",
            iconSize = Echo.spacing.iconDefault,
            modifier = Modifier
                .size(Echo.spacing.artRowLarge)
                .clip(Echo.shapes.art)
                .border(Echo.spacing.hairline, c.separator, Echo.shapes.art),
        )
        Spacer(Modifier.width(Echo.spacing.s3))
        Column(Modifier.weight(1f)) {
            Text(track.title, style = Echo.type.headline, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(track.artistName, track.albumName).filter { it.isNotBlank() }.joinToString(" · "),
                style = Echo.type.subhead,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun shareTrack(context: Context, track: Track) {
    val link = "${com.spotify.clone.core.data.export.PlaylistExporter.SHARE_BASE_URL}/track/${android.net.Uri.encode(track.id)}"
    val sendIntent = Intent().apply {
        action = Intent.ACTION_SEND
        putExtra(Intent.EXTRA_TEXT, "Listen to \"${track.title}\" by ${track.artistName} on ECHO\n$link")
        type = "text/plain"
    }
    context.startActivity(Intent.createChooser(sendIntent, "Share Song"))
}
