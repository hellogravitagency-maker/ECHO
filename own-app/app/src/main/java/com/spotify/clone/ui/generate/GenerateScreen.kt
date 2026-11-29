package com.spotify.clone.ui.generate

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.spotify.clone.core.designsystem.AppleEmptyState
import com.spotify.clone.core.designsystem.AppleSectionHeader
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoFilterChip
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.ExpressiveLoadingIndicator
import com.spotify.clone.core.designsystem.LocalAppTheme
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.resolvedBackground
import com.spotify.clone.core.designsystem.resolvedCard
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.ui.common.AppleGlassHeader
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.TrackRowItem
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance

/**
 * Automatic Mix & Genre-Synced Album Studio.
 * Automatically generates mixes and genre-aligned albums from listening history without
 * requiring manual tuners or sliders.
 */
@Composable
fun GenerateScreen(
    onBack: () -> Unit,
    viewModel: GenerateViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val musicController = remember { MusicController.getInstance(context) }
    val state by viewModel.uiState.collectAsState()
    val playbackState by musicController.playbackState.collectAsState()
    val activeTheme = LocalAppTheme.current
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val bgColor = activeTheme.resolvedBackground(isDarkMode)
    val cardColor = activeTheme.resolvedCard(isDarkMode)
    val navBottomPadding = safeDrawingBottomPadding()
    val miniPlayerClearance = LocalMiniPlayerScrollClearance.current

    LaunchedEffect(Unit) {
        viewModel.effect.collect { eff ->
            when (eff) {
                is GenerateEffect.ShowMessage -> {
                    Toast.makeText(context, eff.message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    GlassHeaderLayout(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
        header = { headerModifier ->
            AppleGlassHeader(
                title = "Auto Mix & Albums",
                subtitle = "Synced automatically to your taste & song genres",
                onBack = onBack,
                actions = {
                    IconButton(onClick = { viewModel.dispatch(GenerateEvent.RefreshAutoMix) }) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh Auto Mix",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                modifier = headerModifier,
            )
        },
    ) { topInset ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = topInset + 8.dp,
                bottom = miniPlayerClearance + navBottomPadding + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. Instant 1-tap Auto Vibe Chips (no manual sliders/tuners)
            item(key = "auto_vibe_chips") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = EchoSpacing.screenHorizontalMargin),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AutoVibePreset.entries.forEach { preset ->
                        EchoFilterChip(
                            text = preset.label,
                            isSelected = state.selectedPreset == preset && state.quickVibeInput.isBlank(),
                            onClick = { viewModel.dispatch(GenerateEvent.SelectPreset(preset)) }
                        )
                    }
                }
            }

            // 2. Hero Auto Mix Card + Quick Vibe Refinement + Save / Add Album CTAs
            item(key = "auto_hero_card") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EchoSpacing.screenHorizontalMargin),
                    color = cardColor,
                    shape = RoundedCornerShape(EchoRadius.xl)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            EchoArtworkImage(
                                imageUrl = state.generatedTracks.firstOrNull()?.coverArtUrl,
                                contentDescription = state.generatedTitle,
                                seedKey = state.generatedTitle,
                                modifier = Modifier.size(64.dp),
                                cornerRadius = 16.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.generatedTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = state.generatedSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        OutlinedTextField(
                            value = state.quickVibeInput,
                            onValueChange = { viewModel.dispatch(GenerateEvent.QuickVibeChanged(it)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = {
                                Text(
                                    text = "Optional: type any vibe or mood to auto-sync...",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { viewModel.dispatch(GenerateEvent.RefreshAutoMix) },
                                    enabled = !state.isGenerating
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = "Auto-generate",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = { viewModel.dispatch(GenerateEvent.RefreshAutoMix) }
                            ),
                            shape = RoundedCornerShape(EchoRadius.pill)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { viewModel.dispatch(GenerateEvent.PlayAutoMix) },
                                enabled = state.generatedTracks.isNotEmpty() && !state.isGenerating,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(EchoRadius.pill),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Play", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { viewModel.dispatch(GenerateEvent.SaveAsAlbum) },
                                enabled = state.generatedTracks.isNotEmpty() && !state.isGenerating,
                                shape = RoundedCornerShape(EchoRadius.pill),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.Album, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Add Album", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { viewModel.dispatch(GenerateEvent.SaveAsPlaylist) },
                                enabled = state.generatedTracks.isNotEmpty() && !state.isGenerating,
                                shape = RoundedCornerShape(EchoRadius.pill),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = "Save Playlist", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            // 3. Genre-Synced Auto Albums Shelf
            if (state.autoAlbums.isNotEmpty()) {
                item(key = "auto_albums_header") {
                    AppleSectionHeader(
                        title = "Auto Albums",
                        subtitle = "Grouped & synced by the genre of the songs"
                    )
                }
                item(key = "auto_albums_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = EchoSpacing.screenHorizontalMargin),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.autoAlbums, key = { it.id }) { album ->
                            val isAdded = album.id in state.addedAlbumIds
                            val genre = EchoRecommendationEngine.dominantGenreOf(album.tracks, album.name)
                            Surface(
                                shape = RoundedCornerShape(EchoRadius.lg),
                                color = cardColor,
                                onClick = { viewModel.dispatch(GenerateEvent.PlayAutoAlbum(album)) },
                                modifier = Modifier.width(176.dp)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    EchoArtworkImage(
                                        imageUrl = album.coverArtUrl,
                                        contentDescription = album.name,
                                        seedKey = album.name,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(148.dp)
                                            .clip(RoundedCornerShape(14.dp)),
                                        cornerRadius = 14.dp
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = album.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            if (genre != MusicGenre.ALL) append("${genre.shortLabel} • ")
                                            append("${album.tracks.size} songs")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { viewModel.dispatch(GenerateEvent.AddAutoAlbumToLibrary(album)) },
                                        enabled = !isAdded,
                                        shape = RoundedCornerShape(EchoRadius.pill),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isAdded) Icons.Rounded.Check else Icons.Rounded.Album,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = if (isAdded) "Added" else "Add Album",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Auto-Synced Tracklist
            if (state.isGenerating) {
                item(key = "gen_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ExpressiveLoadingIndicator(size = 44.dp)
                    }
                }
            } else if (state.generatedTracks.isEmpty()) {
                item(key = "gen_empty") {
                    AppleEmptyState(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "No matching tracks yet",
                        subtitle = "Tap Refresh or choose another vibe to build an auto mix.",
                        actionLabel = "Refresh",
                        onAction = { viewModel.dispatch(GenerateEvent.RefreshAutoMix) }
                    )
                }
            } else {
                item(key = "gen_results_header") {
                    AppleSectionHeader(
                        title = state.generatedTitle,
                        subtitle = "${state.generatedTracks.size} genre-synced tracks • Smooth flow"
                    )
                }
                items(
                    items = state.generatedTracks,
                    key = { "gen_track_${it.id}" }
                ) { track ->
                    TrackRowItem(
                        track = track,
                        isPlaying = playbackState.currentTrack?.id == track.id && playbackState.isPlaying,
                        onClick = { viewModel.dispatch(GenerateEvent.PlayTrack(track)) },
                        onMoreClick = {
                            musicController.playNext(track)
                            Toast.makeText(context, "Added to queue: ${track.title}", Toast.LENGTH_SHORT).show()
                        },
                        onSwipeQueue = {
                            musicController.playNext(track)
                            Toast.makeText(context, "Playing next: ${track.title}", Toast.LENGTH_SHORT).show()
                        },
                        onSwipeFavorite = {
                            musicController.toggleFavorite(track)
                        }
                    )
                }
            }
        }
    }
}
