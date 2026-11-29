package com.spotify.clone.ui.stats

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.designsystem.AppleEmptyState
import com.spotify.clone.core.designsystem.AppleSectionHeader
import com.spotify.clone.core.designsystem.EchoArtistAvatar
import com.spotify.clone.core.designsystem.EchoFilterChip
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.ExpressiveLoadingIndicator
import com.spotify.clone.core.designsystem.LocalAppTheme
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.resolvedBackground
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.common.AppleGlassHeader
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.TrackRowItem
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance

@Composable
fun ListeningStatsScreen(
    onBack: () -> Unit,
    onArtistClick: (String) -> Unit = {},
    viewModel: ListeningStatsViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val musicController = remember { MusicController.getInstance(context) }
    val state by viewModel.uiState.collectAsState()
    val playbackState by musicController.playbackState.collectAsState()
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
                title = "Your Sound Capsule",
                subtitle = "Listening time, top artists & favorites",
                onBack = onBack,
                modifier = headerModifier,
            )
        },
    ) { topInset ->
        if (state.isLoading) {
            Box(modifier = Modifier.fillMaxSize().padding(top = topInset), contentAlignment = Alignment.Center) {
                ExpressiveLoadingIndicator(size = 48.dp)
            }
            return@GlassHeaderLayout
        }

        if (state.recentTracks.isEmpty() && state.totalTracksPlayed == 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topInset),
                contentAlignment = Alignment.Center
            ) {
                AppleEmptyState(
                    icon = Icons.Rounded.BarChart,
                    title = "Your Sound Capsule is waiting",
                    subtitle = "Play a few songs to see your minutes listened, favorite artists, and top sounds."
                )
            }
            return@GlassHeaderLayout
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = topInset + 10.dp, bottom = miniPlayerClearance + navBottomPadding + 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item(key = "stats_period") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EchoSpacing.screenHorizontalMargin),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatsPeriod.entries.forEach { period ->
                        EchoFilterChip(
                            text = period.label,
                            isSelected = state.period == period,
                            onClick = { viewModel.dispatch(ListeningStatsEvent.SelectPeriod(period)) }
                        )
                    }
                }
            }

            item(key = "stats_summary") {
                Column(
                    modifier = Modifier.padding(horizontal = EchoSpacing.screenHorizontalMargin),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatMetricCard(
                            label = "Minutes Listened",
                            value = "${state.estimatedMinutes}",
                            modifier = Modifier.weight(1f)
                        )
                        StatMetricCard(
                            label = "Songs Played",
                            value = "${state.totalTracksPlayed}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatMetricCard(
                            label = "Liked Songs",
                            value = "${state.likedSongsCount}",
                            modifier = Modifier.weight(1f)
                        )
                        StatMetricCard(
                            label = "Playlists",
                            value = "${state.playlistsCount}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (state.topGenres.isNotEmpty()) {
                item(key = "stats_genres") {
                    Column(
                        modifier = Modifier.padding(horizontal = EchoSpacing.screenHorizontalMargin),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppleSectionHeader(title = "Top Genres")
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(EchoRadius.lg)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                state.topGenres.forEach { stat ->
                                    Column {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = stat.genre.displayName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "${(stat.shareFraction * 100).toInt()}%",
                                                style = MaterialTheme.typography.labelMedium.tabularFigures(),
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        LinearProgressIndicator(
                                            progress = { stat.shareFraction },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.topArtists.isNotEmpty()) {
                item(key = "stats_artists_header") {
                    AppleSectionHeader(title = "Top Artists")
                }
                items(state.topArtists, key = { "stat_artist_${it.name}" }) { artist ->
                    val avatarUrl = remember(artist.name) {
                        WorldOnboardingCatalog.findOnboardingArtist(artist.name)?.avatarUrl.orEmpty()
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EchoSpacing.screenHorizontalMargin)
                            .clip(RoundedCornerShape(EchoRadius.lg))
                            .clickable { onArtistClick(artist.name) },
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(EchoRadius.lg)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            EchoArtistAvatar(
                                name = artist.name,
                                avatarUrl = avatarUrl,
                                size = 40.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = artist.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (artist.playCount == 1) "1 play" else "${artist.playCount} plays",
                                style = MaterialTheme.typography.labelMedium.tabularFigures(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (state.recentTracks.isNotEmpty()) {
                item(key = "stats_recent_header") {
                    AppleSectionHeader(title = "Recently Played")
                }
                items(state.recentTracks.take(10), key = { "stat_track_${it.id}" }) { track ->
                    TrackRowItem(
                        track = track,
                        isPlaying = playbackState.currentTrack?.id == track.id && playbackState.isPlaying,
                        onClick = { viewModel.dispatch(ListeningStatsEvent.PlayTrack(track)) },
                        onMoreClick = {
                            musicController.playNext(track)
                            Toast.makeText(context, "Playing next: ${track.title}", Toast.LENGTH_SHORT).show()
                        },
                        onSwipeQueue = { musicController.playNext(track) },
                        onSwipeFavorite = { musicController.toggleFavorite(track) }
                    )
                }
            }
        }
    }
}

@Composable
private fun StatMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(EchoRadius.lg)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium.tabularFigures(),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
