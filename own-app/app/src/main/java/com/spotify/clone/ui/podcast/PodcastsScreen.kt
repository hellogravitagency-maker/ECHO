package com.spotify.clone.ui.podcast

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.designsystem.AppleEmptyState
import com.spotify.clone.core.designsystem.AppleSectionHeader
import com.spotify.clone.core.designsystem.EchoFilterChip
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.LocalAppTheme
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.resolvedBackground
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.Track
import com.spotify.clone.ui.common.AppleGlassHeader
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance

data class PodcastEpisode(
    val id: String,
    val showId: String,
    val title: String,
    val summary: String,
    val durationMs: Long,
    val releaseDate: String,
    val mediaUri: String = ""
)

data class PodcastShow(
    val id: String,
    val title: String,
    val host: String,
    val category: String,
    val description: String,
    val coverUrl: String,
    val episodes: List<PodcastEpisode>
)

object PodcastCatalog {
    val shows: List<PodcastShow> = listOf(
        PodcastShow(
            id = "echo_sound_design",
            title = "Sound & Signal",
            host = "Maya Lin",
            category = "Music Tech",
            description = "Deep dives into spatial audio, analog synths, and modern studio craft.",
            coverUrl = "https://images.unsplash.com/photo-1598488035139-bdbb2231ce04?w=400&q=80",
            episodes = listOf(
                PodcastEpisode("ep_ss_1", "echo_sound_design", "Why Lossless Actually Matters", "Bit-depth, dynamic range, and how our ears hear detail.", 38 * 60_000L, "Nov 22"),
                PodcastEpisode("ep_ss_2", "echo_sound_design", "Inside Analog Tape Warmth", "How warm saturation shapes modern pop records.", 44 * 60_000L, "Nov 15")
            )
        ),
        PodcastShow(
            id = "echo_midnight_liner",
            title = "Midnight Liner Notes",
            host = "Arjun Rao",
            category = "Culture",
            description = "Stories behind iconic film scores, indie records, and late-night sessions.",
            coverUrl = "https://images.unsplash.com/photo-1511671782779-c97d3d27a1d4?w=400&q=80",
            episodes = listOf(
                PodcastEpisode("ep_ml_1", "echo_midnight_liner", "Scoring the Rain", "How minimal strings carry emotional cinema.", 31 * 60_000L, "Nov 24"),
                PodcastEpisode("ep_ml_2", "echo_midnight_liner", "The Golden Era of Vinyl", "Album sequencing as an art form.", 49 * 60_000L, "Nov 10")
            )
        ),
        PodcastShow(
            id = "echo_code_freq",
            title = "Code & Frequency",
            host = "Elena Vance",
            category = "Technology",
            description = "Stories from engineers building modern music players and studio apps.",
            coverUrl = "https://images.unsplash.com/photo-1518770660439-4636190af475?w=400&q=80",
            episodes = listOf(
                PodcastEpisode("ep_cf_1", "echo_code_freq", "Designing Mobile Sound", "How live audio effects stay smooth and responsive.", 42 * 60_000L, "Nov 26"),
                PodcastEpisode("ep_cf_2", "echo_code_freq", "Offline-First Listening", "Building reliable downloads for flights and subways.", 35 * 60_000L, "Nov 18")
            )
        ),
        PodcastShow(
            id = "echo_focus_hours",
            title = "Deep Work Sessions",
            host = "Samira Patel",
            category = "Wellness",
            description = "Guided ambient soundscapes and science-backed focus habits.",
            coverUrl = "https://images.unsplash.com/photo-1508700115892-45ecd05ae2ad?w=400&q=80",
            episodes = listOf(
                PodcastEpisode("ep_dw_1", "echo_focus_hours", "90-Minute Focus Sprints", "Structuring creative blocks without burnout.", 27 * 60_000L, "Nov 25"),
                PodcastEpisode("ep_dw_2", "echo_focus_hours", "Brown Noise vs Pink Noise", "Calming soundscapes for deep concentration.", 22 * 60_000L, "Nov 12")
            )
        )
    )

    fun findShow(showId: String): PodcastShow? = shows.firstOrNull { it.id == showId }

    fun search(query: String): List<PodcastShow> {
        val q = query.trim().lowercase()
        if (q.isBlank()) return emptyList()
        return shows.filter { show ->
            show.title.lowercase().contains(q) ||
                show.host.lowercase().contains(q) ||
                show.category.lowercase().contains(q) ||
                show.episodes.any { it.title.lowercase().contains(q) || it.summary.lowercase().contains(q) }
        }
    }

    fun episodeToTrack(show: PodcastShow, episode: PodcastEpisode): Track {
        val fallbackPool = SampleCatalog.sampleTracks
        val fallbackIdx = kotlin.math.abs(episode.id.hashCode()) % fallbackPool.size.coerceAtLeast(1)
        val resolvedUri = episode.mediaUri.ifBlank {
            fallbackPool.getOrNull(fallbackIdx)?.mediaUri.orEmpty()
        }
        return Track(
            id = episode.id,
            title = episode.title,
            artistName = "${show.title} • ${show.host}",
            albumName = show.title,
            coverArtUrl = show.coverUrl,
            durationMs = episode.durationMs,
            mediaUri = resolvedUri,
            genre = "Podcast",
            badgeLabel = "PODCAST"
        )
    }
}

@Composable
fun PodcastsScreen(
    onBack: () -> Unit,
    onShowClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        PodcastProgressStore.init(context)
    }

    val progressMap by PodcastProgressStore.progressMap.collectAsState()
    val subscribedIds by PodcastProgressStore.subscribedShowIds.collectAsState()
    val activeTheme = LocalAppTheme.current
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val bgColor = activeTheme.resolvedBackground(isDarkMode)
    val navBottomPadding = safeDrawingBottomPadding()
    val miniPlayerClearance = LocalMiniPlayerScrollClearance.current

    val categories = remember { listOf("All") + PodcastCatalog.shows.map { it.category }.distinct() }
    var selectedCategory by remember { mutableStateOf("All") }

    val filteredShows = remember(selectedCategory) {
        if (selectedCategory == "All") PodcastCatalog.shows
        else PodcastCatalog.shows.filter { it.category == selectedCategory }
    }

    val inProgressEpisodes = remember(progressMap) {
        PodcastCatalog.shows.flatMap { show ->
            show.episodes.mapNotNull { ep ->
                val prog = progressMap[ep.id]
                if (prog != null && prog.positionMs > 0L && !prog.isCompleted) {
                    Triple(show, ep, prog)
                } else null
            }
        }.sortedByDescending { it.third.updatedAtMs }
    }

    GlassHeaderLayout(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
        header = { headerModifier ->
            AppleGlassHeader(
                title = "Podcasts",
                subtitle = "Shows & in-progress episodes",
                onBack = onBack,
                modifier = headerModifier,
            )
        },
    ) { topInset ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = topInset + 10.dp,
                bottom = miniPlayerClearance + navBottomPadding + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item(key = "pod_cats") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = EchoSpacing.screenHorizontalMargin),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    categories.forEach { cat ->
                        EchoFilterChip(
                            text = cat,
                            isSelected = selectedCategory == cat,
                            onClick = { selectedCategory = cat }
                        )
                    }
                }
            }

            if (inProgressEpisodes.isNotEmpty()) {
                item(key = "pod_continue") {
                    Column {
                        AppleSectionHeader(title = "Continue Listening")
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = EchoSpacing.screenHorizontalMargin),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(inProgressEpisodes, key = { it.second.id }) { (show, ep, prog) ->
                                val minsLeft = (((ep.durationMs - prog.positionMs).coerceAtLeast(0L)) / 60_000L).coerceAtLeast(1L)
                                Surface(
                                    modifier = Modifier
                                        .width(248.dp)
                                        .clip(RoundedCornerShape(EchoRadius.lg))
                                        .clickable { onShowClick(show.id) },
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(EchoRadius.lg)
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(
                                            text = show.title,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = ep.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "${minsLeft}m left",
                                            style = MaterialTheme.typography.labelSmall.tabularFigures(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        LinearProgressIndicator(
                                            progress = { prog.fraction },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "pod_shows_header") {
                AppleSectionHeader(title = "Featured Shows")
            }

            if (filteredShows.isEmpty()) {
                item(key = "pod_empty") {
                    AppleEmptyState(
                        icon = Icons.Rounded.Podcasts,
                        title = "No shows in this category",
                        subtitle = "Try selecting All to browse every podcast show.",
                        actionLabel = "Show All",
                        onAction = { selectedCategory = "All" },
                    )
                }
            } else {
                items(filteredShows, key = { it.id }) { show ->
                    val isSubscribed = show.id in subscribedIds
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EchoSpacing.screenHorizontalMargin)
                            .clip(RoundedCornerShape(EchoRadius.lg))
                            .clickable { onShowClick(show.id) },
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(EchoRadius.lg)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = show.coverUrl,
                                contentDescription = show.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(14.dp))
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = show.category.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (isSubscribed) {
                                        Text(
                                            text = "• Following",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = show.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${show.host} • ${show.episodes.size} episodes",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
