package com.spotify.clone.ui.generate

import com.spotify.clone.core.model.songCount
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoActionPair
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoEmptyState
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoShelfCard
import com.spotify.clone.core.designsystem.EchoShelfHeader
import com.spotify.clone.core.designsystem.EchoTrackRow
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.ui.components.EchoTextField
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance

private val SpinnerSize = 20.dp
private val SpinnerStroke = 2.dp
private val CollapseDistance = 52.dp

/**
 * Auto Mix and genre-synced albums: pick a vibe, optionally refine it, then Generate. Mixes and
 * albums are built from listening history without manual tuners.
 */
@Composable
fun GenerateScreen(
    onBack: () -> Unit,
    onArtistClick: ((String) -> Unit)? = null,
    viewModel: GenerateViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val c = Echo.colors
    val musicController = remember { MusicController.getInstance(context) }
    val state by viewModel.uiState.collectAsState()
    val playbackState by musicController.playbackState.collectAsState()
    var selectedTrackForOptions by remember { mutableStateOf<Track?>(null) }
    val miniPlayerClearance = LocalMiniPlayerScrollClearance.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + Echo.insets.navBarHeight
    val listState = rememberLazyListState()
    val collapsePx = with(LocalDensity.current) { CollapseDistance.toPx() }
    val progress = remember(listState, collapsePx) {
        { if (listState.firstVisibleItemIndex == 0) (listState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f) else 1f }
    }
    val hasMix = state.generatedTracks.isNotEmpty() && !state.isGenerating

    LaunchedEffect(Unit) {
        viewModel.effect.collect { eff ->
            when (eff) {
                is GenerateEffect.ShowMessage -> Toast.makeText(context, eff.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Box(modifier.fillMaxSize().background(c.bg)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(top = topInset, bottom = miniPlayerClearance + navBottom + Echo.insets.contentTailPadding),
            verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)
        ) {
            item(key = "gen_title") {
                Column(Modifier.padding(horizontal = Echo.spacing.screenMargin)) {
                    Text("Auto Mix & Albums", style = Echo.type.largeTitle, color = c.textPrimary)
                    Text("Synced automatically to your taste & song genres", style = Echo.type.callout, color = c.textSecondary)
                }
            }

            // Step 1: vibe
            item(key = "auto_vibe_chips") {
                Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s1)) {
                    EchoShelfHeader("Choose a vibe")
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Echo.spacing.screenMargin),
                        horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)
                    ) {
                        AutoVibePreset.entries.forEach { preset ->
                            EchoChip(
                                preset.label,
                                state.selectedPreset == preset && state.quickVibeInput.isBlank(),
                                { viewModel.dispatch(GenerateEvent.SelectPreset(preset)) },
                            )
                        }
                    }
                }
            }

            // Step 2: refine, then generate
            item(key = "gen_refine") {
                Column(
                    Modifier.padding(horizontal = Echo.spacing.screenMargin),
                    verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
                ) {
                    EchoTextField(
                        value = state.quickVibeInput,
                        onValueChange = { viewModel.dispatch(GenerateEvent.QuickVibeChanged(it)) },
                        placeholder = "Optional: type any vibe or mood",
                        imeAction = androidx.compose.ui.text.input.ImeAction.Search,
                        onImeAction = { viewModel.dispatch(GenerateEvent.RefreshAutoMix) },
                    )
                    EchoButton(
                        "Generate",
                        { viewModel.dispatch(GenerateEvent.RefreshAutoMix) },
                        leadingIcon = Icons.Rounded.AutoAwesome,
                        enabled = !state.isGenerating,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Step 3: result
            if (state.isGenerating) {
                item(key = "gen_loading") {
                    Box(Modifier.fillMaxWidth().padding(vertical = Echo.spacing.s7), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(SpinnerSize), color = c.textSecondary, strokeWidth = SpinnerStroke)
                    }
                }
            } else if (state.generatedTracks.isEmpty()) {
                item(key = "gen_empty") {
                    EchoEmptyState(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "No matching tracks yet",
                        message = "Tap Generate or choose another vibe to build an auto mix.",
                        action = EchoAction("Refresh", { viewModel.dispatch(GenerateEvent.RefreshAutoMix) }),
                    )
                }
            }

            if (hasMix) {
                item(key = "auto_hero_card") {
                    Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                        EchoRow(
                            leading = {
                                EchoArtworkImage(
                                    imageUrl = state.generatedTracks.firstOrNull()?.coverArtUrl,
                                    contentDescription = null,
                                    seedKey = state.generatedTitle,
                                    modifier = Modifier.size(Echo.spacing.artRowLarge).clip(Echo.shapes.art),
                                )
                            },
                            title = state.generatedTitle,
                            subtitle = state.generatedSubtitle,
                            showSeparator = false,
                        )
                        EchoActionPair(
                            EchoAction("Play", { viewModel.dispatch(GenerateEvent.PlayAutoMix) }, Icons.Rounded.PlayArrow),
                            EchoAction("Add Album", { viewModel.dispatch(GenerateEvent.SaveAsAlbum) }, Icons.Rounded.Album),
                            modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin),
                        )
                        EchoButton(
                            "Save as Playlist",
                            { viewModel.dispatch(GenerateEvent.SaveAsPlaylist) },
                            style = EchoButtonStyle.Plain,
                            size = EchoButtonSize.Compact,
                            modifier = Modifier.padding(horizontal = Echo.spacing.s2),
                        )
                    }
                }
            }

            if (state.autoAlbums.isNotEmpty()) {
                item(key = "auto_albums") {
                    Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                        EchoShelfHeader("Auto Albums")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = Echo.spacing.screenMargin),
                            horizontalArrangement = Arrangement.spacedBy(Echo.spacing.shelfCardGap)
                        ) {
                            items(state.autoAlbums, key = { it.id }) { album ->
                                val isAdded = album.id in state.addedAlbumIds
                                val genre = EchoRecommendationEngine.dominantGenreOf(album.tracks, album.name)
                                Column {
                                    EchoShelfCard(
                                        title = album.name,
                                        subtitle = buildString {
                                            if (genre != MusicGenre.ALL) append("${genre.shortLabel} · ")
                                            append("${songCount(album.tracks.size)}")
                                        },
                                        artworkUrl = album.coverArtUrl,
                                        onClick = { viewModel.dispatch(GenerateEvent.PlayAutoAlbum(album)) },
                                    )
                                    EchoButton(
                                        if (isAdded) "Added" else "Add Album",
                                        { viewModel.dispatch(GenerateEvent.AddAutoAlbumToLibrary(album)) },
                                        style = EchoButtonStyle.Plain,
                                        size = EchoButtonSize.Compact,
                                        leadingIcon = if (isAdded) Icons.Rounded.Check else Icons.Rounded.Album,
                                        enabled = !isAdded,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (hasMix) {
                item(key = "gen_results_header") { EchoShelfHeader(state.generatedTitle) }
                items(items = state.generatedTracks, key = { "gen_track_${it.id}" }) { track ->
                    EchoTrackRow(
                        track = track,
                        isPlaying = playbackState.currentTrack?.id == track.id && playbackState.isPlaying,
                        onClick = { viewModel.dispatch(GenerateEvent.PlayTrack(track)) },
                        onMore = { selectedTrackForOptions = track },
                        onSwipeQueue = {
                            musicController.playNext(track)
                            Toast.makeText(context, "Playing next: ${track.title}", Toast.LENGTH_SHORT).show()
                        },
                        onSwipeFavorite = { musicController.toggleFavorite(track) },
                    )
                }
            }
        }

        EchoNavBar(
            title = "Auto Mix & Albums",
            onBack = onBack,
            actions = {
                EchoIconButton(
                    Icons.Rounded.Refresh,
                    "Refresh Auto Mix",
                    { viewModel.dispatch(GenerateEvent.RefreshAutoMix) },
                    EchoIconButtonStyle.Tinted,
                )
            },
            progress = progress,
        )

        selectedTrackForOptions?.let { track ->
            TrackOptionsBottomSheet(
                track = track,
                musicController = musicController,
                onDismiss = { selectedTrackForOptions = null },
                onViewArtist = onArtistClick?.let { cb -> { artist -> selectedTrackForOptions = null; cb(artist) } },
            )
        }
    }
}
