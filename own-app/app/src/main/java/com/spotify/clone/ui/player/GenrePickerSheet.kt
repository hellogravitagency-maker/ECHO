package com.spotify.clone.ui.player

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.player.MusicController
import kotlinx.coroutines.launch

/** Same-genre radio: auto-match the current song's genre, or lock playback to any genre station. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GenrePickerBottomSheet(
    musicController: MusicController,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val c = Echo.colors
    val repository = remember { AudioRepository(context) }
    val scope = rememberCoroutineScope()
    var isCreatingAlbum by remember { mutableStateOf(false) }
    val activeLock by musicController.activeGenreLock.collectAsState()
    val autoMatch by musicController.autoMatchGenre.collectAsState()
    val playbackState by musicController.playbackState.collectAsState()
    val currentTrack = playbackState.currentTrack
    val inferredGenre = currentTrack?.let { MusicGenre.inferGenre(it) }

    EchoSheet(onDismiss = onDismiss, title = "Same-Genre Radio") {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
            EchoGroupSection(footer = "Keeps the queue in one genre with balanced order") {
                switchRow(
                    Icons.Filled.AutoAwesome,
                    "Auto-Match Song Genre",
                    checked = autoMatch && activeLock == MusicGenre.ALL,
                    onCheckedChange = { musicController.setAutoMatchGenre(it) },
                    subtitle = if (inferredGenre != null) "Detected: ${inferredGenre.displayName}" else "Automatically match the current track's genre",
                )
                if (inferredGenre != null && currentTrack != null) {
                    row(
                        Icons.Filled.Radio,
                        "Start ${inferredGenre.shortLabel} Radio from \"${currentTrack.title}\"",
                        onClick = {
                            musicController.playSameGenreRadio(currentTrack, inferredGenre)
                            onDismiss()
                        },
                    )
                    row(
                        Icons.Filled.AddCircleOutline,
                        if (isCreatingAlbum) "Creating ${inferredGenre.shortLabel} Album..." else "Create ${inferredGenre.shortLabel} Album (Max Songs)",
                        onClick = if (isCreatingAlbum) null else ({
                            isCreatingAlbum = true
                            Toast.makeText(context, "Building max-song ${inferredGenre.shortLabel} album...", Toast.LENGTH_SHORT).show()
                            scope.launch {
                                val result = repository.createGenreAlbum(targetGenre = inferredGenre, seedTrack = currentTrack)
                                isCreatingAlbum = false
                                Toast.makeText(context, "Created \"${result.album.name}\" (${result.addedCount} songs)", Toast.LENGTH_LONG).show()
                                onDismiss()
                            }
                        }),
                    )
                }
            }

            Text("Lock & play genre station".uppercase(), style = Echo.type.footnote, color = c.textSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                MusicGenre.entries.forEach { genre ->
                    EchoChip(genre.displayName, activeLock == genre, {
                        if (genre == MusicGenre.ALL) musicController.setAutoMatchGenre(true) else musicController.playGenreRadio(genre)
                        onDismiss()
                    })
                }
            }
        }
    }
}
