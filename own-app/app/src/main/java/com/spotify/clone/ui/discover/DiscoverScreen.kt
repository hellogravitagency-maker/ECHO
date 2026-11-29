package com.spotify.clone.ui.discover

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.designsystem.AppleSectionHeader
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.LocalAppTheme
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.resolvedBackground
import com.spotify.clone.core.designsystem.resolvedBorder
import com.spotify.clone.core.designsystem.resolvedCard
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.AiDjState
import com.spotify.clone.core.recommendation.EchoAiDjEngine
import com.spotify.clone.core.recommendation.TasteBlendEngine
import com.spotify.clone.core.recommendation.TasteMatchResult
import com.spotify.clone.ui.common.AppleGlassHeader
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.AiDjBottomSheet
import com.spotify.clone.ui.components.TasteBlendBottomSheet
import com.spotify.clone.ui.components.TrackRowItem
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import kotlinx.coroutines.flow.first

private data class DiscoverShortcut(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

@Composable
fun DiscoverScreen(
    onBack: () -> Unit,
    onNavigateToGenerate: () -> Unit,
    onNavigateToGenres: () -> Unit,
    onNavigateToMoods: () -> Unit,
    onNavigateToPodcasts: () -> Unit,
    onNavigateToStats: () -> Unit,
    onNavigateToHomeSections: () -> Unit,
    onNavigateToRecognition: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repository = remember { AudioRepository(context) }
    val musicController = remember { MusicController.getInstance(context) }
    val playbackState by musicController.playbackState.collectAsState()
    val activeTheme = LocalAppTheme.current
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val bgColor = activeTheme.resolvedBackground(isDarkMode)
    val cardColor = activeTheme.resolvedCard(isDarkMode)
    val borderColor = activeTheme.resolvedBorder(isDarkMode)
    val navBottomPadding = safeDrawingBottomPadding()
    val miniPlayerClearance = LocalMiniPlayerScrollClearance.current

    var freshTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var mostPlayedTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var favoriteTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var recentTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var showAiDjSheet by remember { mutableStateOf(false) }
    var showBlendSheet by remember { mutableStateOf(false) }
    var aiDjState by remember { mutableStateOf(AiDjState()) }
    var activeBlend by remember { mutableStateOf<TasteMatchResult?>(null) }

    LaunchedEffect(Unit) {
        EchoAiDjEngine.initTts(context)
        freshTracks = runCatching { repository.getBestNewSongs() }.getOrDefault(emptyList()).take(10)
        mostPlayedTracks = runCatching { repository.getMostPlayedChart(limit = 10) }.getOrDefault(emptyList())
        favoriteTracks = runCatching { repository.getFavoriteTracks().first() }.getOrDefault(emptyList())
        recentTracks = runCatching { repository.getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
        val defaultPreset = TasteBlendEngine.partnerPresets.firstOrNull()
        val combinedPool = (freshTracks + mostPlayedTracks + favoriteTracks + recentTracks).distinctBy { it.id }
        if (defaultPreset != null && combinedPool.isNotEmpty()) {
            activeBlend = TasteBlendEngine.computeBlend(
                partnerName = defaultPreset.name,
                partnerVector = defaultPreset.tasteVector,
                favorites = favoriteTracks,
                recentlyPlayed = recentTracks,
                catalogPool = combinedPool
            )
        }
        aiDjState = aiDjState.copy(
            segments = EchoAiDjEngine.buildDjSession(
                persona = aiDjState.selectedPersona,
                userName = UserProfileManager.userName.value,
                favorites = favoriteTracks,
                recentlyPlayed = recentTracks,
                catalogPool = combinedPool
            )
        )
    }

    val combinedPool = remember(freshTracks, mostPlayedTracks, favoriteTracks, recentTracks) {
        (freshTracks + mostPlayedTracks + favoriteTracks + recentTracks).distinctBy { it.id }
    }

    val shortcuts = remember(
        onNavigateToGenerate,
        onNavigateToGenres,
        onNavigateToMoods,
        onNavigateToPodcasts,
        onNavigateToStats,
        onNavigateToHomeSections,
        onNavigateToRecognition
    ) {
        listOf(
            DiscoverShortcut("AI Playlist Maker", "Describe a mood or mix", Icons.Rounded.AutoAwesome, onNavigateToGenerate),
            DiscoverShortcut("AI DJ", "Your personal radio host", Icons.Rounded.RecordVoiceOver) { showAiDjSheet = true },
            DiscoverShortcut("Taste Blend", "Shared playlist with a friend", Icons.Rounded.Group) { showBlendSheet = true },
            DiscoverShortcut("Identify Song", "Listen to music nearby", Icons.Rounded.GraphicEq, onNavigateToRecognition),
            DiscoverShortcut("Genres", "Explore by sound", Icons.Rounded.Category, onNavigateToGenres),
            DiscoverShortcut("Moods", "Vibes & activities", Icons.Rounded.Mood, onNavigateToMoods),
            DiscoverShortcut("Podcasts", "Shows & episodes", Icons.Rounded.Podcasts, onNavigateToPodcasts),
            DiscoverShortcut("Sound Capsule", "Your top artists & listening time", Icons.Rounded.BarChart, onNavigateToStats),
            DiscoverShortcut("Customize Home", "Reorder home sections", Icons.Rounded.DashboardCustomize, onNavigateToHomeSections)
        )
    }

    GlassHeaderLayout(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
        header = { headerModifier ->
            AppleGlassHeader(
                title = "Discover",
                subtitle = "Explore sounds, podcasts & tools",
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "disc_hub_header") {
                AppleSectionHeader(title = "Explore")
            }

            item(key = "disc_hub_grid") {
                Column(
                    modifier = Modifier.padding(horizontal = EchoSpacing.screenHorizontalMargin),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    shortcuts.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { item ->
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(EchoRadius.lg))
                                        .clickable(onClick = item.onClick),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(EchoRadius.lg)
                                ) {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Icon(
                                            imageVector = item.icon,
                                            contentDescription = item.title,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = item.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            if (rowItems.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            if (mostPlayedTracks.isNotEmpty()) {
                item(key = "disc_most_played_header") {
                    AppleSectionHeader(title = "Most Played Charts")
                }
                items(mostPlayedTracks, key = { "disc_top_${it.id}" }) { track ->
                    TrackRowItem(
                        track = track,
                        isPlaying = playbackState.currentTrack?.id == track.id && playbackState.isPlaying,
                        onClick = { musicController.playTrack(track, mostPlayedTracks) },
                        onMoreClick = { musicController.playNext(track) },
                        onSwipeQueue = { musicController.playNext(track) },
                        onSwipeFavorite = { musicController.toggleFavorite(track) }
                    )
                }
            }

            if (freshTracks.isNotEmpty()) {
                item(key = "disc_fresh_header") {
                    AppleSectionHeader(title = "Fresh Releases")
                }
                items(freshTracks, key = { "disc_${it.id}" }) { track ->
                    TrackRowItem(
                        track = track,
                        isPlaying = playbackState.currentTrack?.id == track.id && playbackState.isPlaying,
                        onClick = { musicController.playTrack(track, freshTracks) },
                        onMoreClick = { musicController.playNext(track) },
                        onSwipeQueue = { musicController.playNext(track) },
                        onSwipeFavorite = { musicController.toggleFavorite(track) }
                    )
                }
            }
        }
    }

    if (showAiDjSheet) {
        AiDjBottomSheet(
            state = aiDjState,
            onSelectPersona = { persona ->
                val segs = EchoAiDjEngine.buildDjSession(
                    persona = persona,
                    userName = UserProfileManager.userName.value,
                    favorites = favoriteTracks,
                    recentlyPlayed = recentTracks,
                    catalogPool = combinedPool,
                    customPrompt = aiDjState.lastPrompt
                )
                aiDjState = aiDjState.copy(selectedPersona = persona, activeSegmentIndex = 0, segments = segs)
            },
            onToggleVoice = {
                val nextVoice = !aiDjState.voiceEnabled
                aiDjState = aiDjState.copy(voiceEnabled = nextVoice)
                if (!nextVoice) {
                    EchoAiDjEngine.stopSpeaking()
                } else {
                    aiDjState.segments.getOrNull(aiDjState.activeSegmentIndex)?.let { seg ->
                        EchoAiDjEngine.speakCommentary(seg.commentary, aiDjState.selectedPersona)
                    }
                }
            },
            onSubmitPrompt = { prompt ->
                val segs = EchoAiDjEngine.buildDjSession(
                    persona = aiDjState.selectedPersona,
                    userName = UserProfileManager.userName.value,
                    favorites = favoriteTracks,
                    recentlyPlayed = recentTracks,
                    catalogPool = combinedPool,
                    customPrompt = prompt
                )
                aiDjState = aiDjState.copy(lastPrompt = prompt, activeSegmentIndex = 0, segments = segs)
                if (aiDjState.voiceEnabled) {
                    segs.firstOrNull()?.let { EchoAiDjEngine.speakCommentary(it.commentary, aiDjState.selectedPersona) }
                }
            },
            onNextSegment = {
                val segs = aiDjState.segments
                if (segs.isNotEmpty()) {
                    val nextIdx = (aiDjState.activeSegmentIndex + 1) % segs.size
                    aiDjState = aiDjState.copy(activeSegmentIndex = nextIdx)
                    if (aiDjState.voiceEnabled) {
                        EchoAiDjEngine.speakCommentary(segs[nextIdx].commentary, aiDjState.selectedPersona)
                    }
                }
            },
            onPlayCurrentSegment = {
                val seg = aiDjState.segments.getOrNull(aiDjState.activeSegmentIndex)
                if (seg != null && seg.tracks.isNotEmpty()) {
                    musicController.playTrack(seg.tracks.first(), seg.tracks)
                    showAiDjSheet = false
                }
            },
            onDismiss = { showAiDjSheet = false }
        )
    }

    if (showBlendSheet) {
        val tasteCode = remember(favoriteTracks, recentTracks) {
            TasteBlendEngine.exportUserTasteCode(favoriteTracks, recentTracks)
        }
        TasteBlendBottomSheet(
            userTasteCode = tasteCode,
            activeResult = activeBlend,
            onSelectPreset = { partnerName, vector ->
                activeBlend = TasteBlendEngine.computeBlend(
                    partnerName = partnerName,
                    partnerVector = vector,
                    favorites = favoriteTracks,
                    recentlyPlayed = recentTracks,
                    catalogPool = combinedPool
                )
            },
            onApplyCustomCode = { rawCode ->
                val parsed = TasteBlendEngine.parseTasteCode(rawCode)
                if (parsed == null) {
                    Toast.makeText(context, "Invalid Echo Blend code format", Toast.LENGTH_SHORT).show()
                } else {
                    activeBlend = TasteBlendEngine.computeBlend(
                        partnerName = "Friend Match",
                        partnerVector = parsed,
                        favorites = favoriteTracks,
                        recentlyPlayed = recentTracks,
                        catalogPool = combinedPool
                    )
                }
            },
            onPlayBlend = { playlist ->
                if (playlist.tracks.isNotEmpty()) {
                    musicController.playTrack(playlist.tracks.first(), playlist.tracks)
                    showBlendSheet = false
                }
            },
            onDismiss = { showBlendSheet = false }
        )
    }
}
