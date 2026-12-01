package com.spotify.clone.ui.genres

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoActionPair
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoTints
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.recommendation.GenreAlbumCreator
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.CategoryCard
import com.spotify.clone.ui.components.CategoryItem
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun GenresScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repository = remember { AudioRepository(context) }
    val musicController = remember { MusicController.getInstance(context) }
    val playbackState by musicController.playbackState.collectAsState()
    val scope = rememberCoroutineScope()
    val genres = remember { MusicGenre.entries.filter { it != MusicGenre.ALL } }
    var recentTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var favoriteTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var creatingGenreId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        recentTracks = runCatching { repository.getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
        favoriteTracks = runCatching { repository.getFavoriteTracks().first() }.getOrDefault(emptyList())
    }

    val detectedGenre = remember(playbackState.currentTrack, recentTracks, favoriteTracks) {
        GenreAlbumCreator.detectPlayedSongsGenre(
            currentTrack = playbackState.currentTrack,
            recentlyPlayed = recentTracks,
            favorites = favoriteTracks
        )
    }

    val s = Echo.spacing
    val gridState = rememberLazyGridState()
    val collapsePx = with(LocalDensity.current) { s.s9.toPx() }
    val progress = remember(gridState, collapsePx) {
        { if (gridState.firstVisibleItemIndex == 0) (gridState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f) else 1f }
    }
    val bottom = LocalMiniPlayerScrollClearance.current + safeDrawingBottomPadding() + s.s6

    GlassHeaderLayout(
        modifier = modifier.fillMaxSize().background(Echo.colors.bg),
        header = { EchoNavBar(title = "Genres", onBack = onBack, progress = progress, modifier = it) },
    ) { topInset ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = s.screenMargin, end = s.screenMargin, top = topInset, bottom = bottom),
            horizontalArrangement = Arrangement.spacedBy(s.s3),
            verticalArrangement = Arrangement.spacedBy(s.s3),
        ) {
            item(key = "title", span = { GridItemSpan(2) }) {
                Text(
                    "Genres",
                    style = Echo.type.largeTitle,
                    color = Echo.colors.textPrimary,
                    modifier = Modifier.padding(bottom = s.s2).semantics { heading() },
                )
            }
            item(key = "played_genre_studio", span = { GridItemSpan(2) }) {
                Column(verticalArrangement = Arrangement.spacedBy(s.s3), modifier = Modifier.padding(bottom = s.s2)) {
                    Text(
                        "Detected from played songs: ${detectedGenre.displayName}",
                        style = Echo.type.headline,
                        color = Echo.colors.textPrimary,
                    )
                    Text(
                        "Plays endless tracks in the same genre or builds a full Library Album packed with max ${detectedGenre.shortLabel} songs.",
                        style = Echo.type.footnote,
                        color = Echo.colors.textSecondary,
                    )
                    EchoActionPair(
                        primary = EchoAction("Play Genre", {
                            val playedGenre = musicController.playPlayedSongsSameGenre()
                            Toast.makeText(context, "Playing ${playedGenre.displayName} Queue", Toast.LENGTH_SHORT).show()
                        }, Icons.Rounded.PlayArrow),
                        secondary = EchoAction(if (creatingGenreId == detectedGenre.id) "Building..." else "Max Album", {
                            if (creatingGenreId == null) {
                                creatingGenreId = detectedGenre.id
                                scope.launch {
                                    try {
                                        val result = repository.createGenreAlbum(
                                            targetGenre = detectedGenre,
                                            seedTrack = playbackState.currentTrack
                                        )
                                        if (result.album.tracks.isNotEmpty()) {
                                            musicController.playTrack(result.album.tracks.first(), result.album.tracks)
                                        }
                                        Toast.makeText(
                                            context,
                                            "Created \"${result.album.name}\" (${result.addedCount} songs)",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    } finally {
                                        creatingGenreId = null
                                    }
                                }
                            }
                        }, Icons.Rounded.Add),
                    )
                }
            }

            items(genres, key = { it.id }) { genre ->
                CategoryCard(
                    category = CategoryItem(genre.id, genre.shortLabel, EchoTints.forKey(genre.id)),
                    subtitle = genre.displayName,
                    onClick = {
                        musicController.playGenreRadio(genre)
                        Toast.makeText(context, "Starting ${genre.displayName} Player", Toast.LENGTH_SHORT).show()
                    },
                    action = {
                        EchoIconButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = "Save ${genre.displayName} as album",
                            style = EchoIconButtonStyle.Tinted,
                            enabled = creatingGenreId == null,
                            modifier = Modifier.align(Alignment.TopEnd),
                            onClick = {
                                if (creatingGenreId != null) return@EchoIconButton
                                creatingGenreId = genre.id
                                scope.launch {
                                    try {
                                        val result = repository.createGenreAlbum(
                                            targetGenre = genre,
                                            seedTrack = playbackState.currentTrack
                                        )
                                        Toast.makeText(
                                            context,
                                            "Saved \"${result.album.name}\" (${result.addedCount} songs) to Library Albums",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    } finally {
                                        creatingGenreId = null
                                    }
                                }
                            },
                        )
                    },
                )
            }
        }
    }
}
