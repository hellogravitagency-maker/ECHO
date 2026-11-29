package com.spotify.clone.ui.genres

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.LocalAppTheme
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.resolvedBackground
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.recommendation.GenreAlbumCreator
import com.spotify.clone.ui.common.AppleGlassHeader
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val genreGradients = listOf(
    listOf(Color(0xFF8E2DE2), Color(0xFF4A00E0)),
    listOf(Color(0xFFE1306C), Color(0xFF833AB4)),
    listOf(Color(0xFF1DB954), Color(0xFF0E7490)),
    listOf(Color(0xFFFF512F), Color(0xFFDD2476)),
    listOf(Color(0xFF2193B0), Color(0xFF6DD5ED)),
    listOf(Color(0xFFCC2B5E), Color(0xFF753A88)),
    listOf(Color(0xFF42275A), Color(0xFF734B6D)),
    listOf(Color(0xFF134E5E), Color(0xFF71B280))
)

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

    val activeTheme = LocalAppTheme.current
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val bgColor = activeTheme.resolvedBackground(isDarkMode)
    val navBottomPadding = safeDrawingBottomPadding()
    val miniPlayerClearance = LocalMiniPlayerScrollClearance.current

    GlassHeaderLayout(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
        header = { headerModifier ->
            AppleGlassHeader(
                title = "Genre Player & Albums",
                subtitle = "Play same-genre songs or build max-song albums",
                onBack = onBack,
                modifier = headerModifier,
            )
        },
    ) { topInset ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = EchoSpacing.screenHorizontalMargin,
                end = EchoSpacing.screenHorizontalMargin,
                top = topInset + 8.dp,
                bottom = miniPlayerClearance + navBottomPadding + 24.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "played_genre_studio", span = { GridItemSpan(2) }) {
                Surface(
                    shape = RoundedCornerShape(EchoRadius.lg),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Detected from Played Songs: ${detectedGenre.displayName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "Plays endless tracks in the same genre or builds a full Library Album packed with max ${detectedGenre.shortLabel} songs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    val playedGenre = musicController.playPlayedSongsSameGenre()
                                    Toast.makeText(
                                        context,
                                        "Playing ${playedGenre.displayName} Queue",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                shape = RoundedCornerShape(EchoRadius.pill),
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Play Genre", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = {
                                    if (creatingGenreId == null) {
                                        creatingGenreId = detectedGenre.id
                                        scope.launch {
                                            val result = repository.createGenreAlbum(
                                                targetGenre = detectedGenre,
                                                seedTrack = playbackState.currentTrack
                                            )
                                            creatingGenreId = null
                                            if (result.album.tracks.isNotEmpty()) {
                                                musicController.playTrack(result.album.tracks.first(), result.album.tracks)
                                            }
                                            Toast.makeText(
                                                context,
                                                "Created \"${result.album.name}\" (${result.addedCount} songs)",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                },
                                enabled = creatingGenreId == null,
                                shape = RoundedCornerShape(EchoRadius.pill),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (creatingGenreId == detectedGenre.id) "Building..." else "Max Album",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            itemsIndexed(genres, key = { _, g -> g.id }) { index, genre ->
                val colors = genreGradients[index % genreGradients.size]
                val isBuildingThis = creatingGenreId == genre.id
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(114.dp)
                        .clip(RoundedCornerShape(EchoRadius.md))
                        .background(Brush.linearGradient(colors))
                        .clickable {
                            musicController.playGenreRadio(genre)
                            Toast.makeText(
                                context,
                                "Starting ${genre.displayName} Player",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        .padding(14.dp)
                ) {
                    Surface(
                        onClick = {
                            if (creatingGenreId == null) {
                                creatingGenreId = genre.id
                                scope.launch {
                                    val result = repository.createGenreAlbum(
                                        targetGenre = genre,
                                        seedTrack = playbackState.currentTrack
                                    )
                                    creatingGenreId = null
                                    Toast.makeText(
                                        context,
                                        "Saved \"${result.album.name}\" (${result.addedCount} songs) to Library Albums",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        },
                        shape = RoundedCornerShape(EchoRadius.pill),
                        color = Color.Black.copy(alpha = 0.38f),
                        modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        Text(
                            text = if (isBuildingThis) "Building..." else "+ Album",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }

                    Column(modifier = Modifier.align(Alignment.BottomStart)) {
                        Text(
                            text = genre.shortLabel,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = genre.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
