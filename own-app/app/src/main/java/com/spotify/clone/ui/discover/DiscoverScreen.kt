package com.spotify.clone.ui.discover

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoShelfHeader
import com.spotify.clone.core.designsystem.EchoTrackRow
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.AiDjState
import com.spotify.clone.core.recommendation.DjPersona
import com.spotify.clone.core.recommendation.EchoAiDjEngine
import com.spotify.clone.core.recommendation.TasteBlendEngine
import com.spotify.clone.core.recommendation.TasteMatchResult
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.AiDjBottomSheet
import com.spotify.clone.ui.components.TasteBlendBottomSheet
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private suspend fun <T> orDefault(default: T, block: suspend () -> T): T =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        default
    }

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
    val scope = rememberCoroutineScope()
    val repository = remember { AudioRepository(context) }
    val musicController = remember { MusicController.getInstance(context) }
    val playbackState by musicController.playbackState.collectAsState()
    val s = Echo.spacing

    var freshTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var mostPlayedTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var favoriteTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var recentTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var showAiDjSheet by remember { mutableStateOf(false) }
    var showBlendSheet by remember { mutableStateOf(false) }
    var aiDjState by remember { mutableStateOf(AiDjState()) }
    var activeBlend by remember { mutableStateOf<TasteMatchResult?>(null) }
    var djJob by remember { mutableStateOf<Job?>(null) }
    var blendJob by remember { mutableStateOf<Job?>(null) }
    var optionsTrack by remember { mutableStateOf<Track?>(null) }

    LaunchedEffect(Unit) {
        EchoAiDjEngine.initTts(context)
        launch {
            repository.getFavoriteTracks().collect { favoriteTracks = it }
        }
        coroutineScope {
            val freshDef = async { orDefault(emptyList()) { repository.getBestNewSongs() }.take(10) }
            val topDef = async { orDefault(emptyList()) { repository.getMostPlayedChart(limit = 10) } }
            val recentDef = async { orDefault(emptyList()) { repository.getRecentlyPlayedTracks().first() } }
            freshTracks = freshDef.await()
            mostPlayedTracks = topDef.await()
            recentTracks = recentDef.await()
        }
    }

    val favIds = remember(favoriteTracks) { favoriteTracks.mapTo(HashSet()) { it.id } }
    val syncedMostPlayed = remember(mostPlayedTracks, favIds) {
        mostPlayedTracks.map { t -> val f = t.id in favIds; if (t.isFavorite == f) t else t.copy(isFavorite = f) }
    }
    val syncedFresh = remember(freshTracks, favIds) {
        freshTracks.map { t -> val f = t.id in favIds; if (t.isFavorite == f) t else t.copy(isFavorite = f) }
    }

    val combinedPool = remember(syncedFresh, syncedMostPlayed, favoriteTracks, recentTracks) {
        (syncedFresh + syncedMostPlayed + favoriteTracks + recentTracks).distinctBy { it.id }
    }

    // The engines run only when their sheet asks for a result, off the main thread, newest request wins.
    fun rebuildDj(persona: DjPersona, prompt: String, speakFirst: Boolean = false) {
        djJob?.cancel()
        djJob = scope.launch {
            val segments = EchoAiDjEngine.buildDjSessionAsync(
                persona = persona,
                userName = UserProfileManager.userName.value,
                favorites = favoriteTracks,
                recentlyPlayed = recentTracks,
                catalogPool = combinedPool,
                customPrompt = prompt
            )
            aiDjState = aiDjState.copy(selectedPersona = persona, lastPrompt = prompt, activeSegmentIndex = 0, segments = segments)
            if (speakFirst && aiDjState.voiceEnabled) {
                segments.firstOrNull()?.let { EchoAiDjEngine.speakCommentary(it.commentary, persona) }
            }
        }
    }

    fun computeBlend(partnerName: String, vector: FloatArray) {
        blendJob?.cancel()
        blendJob = scope.launch {
            activeBlend = TasteBlendEngine.computeBlendAsync(
                partnerName = partnerName,
                partnerVector = vector,
                favorites = favoriteTracks,
                recentlyPlayed = recentTracks,
                catalogPool = combinedPool
            )
        }
    }

    val listState = rememberLazyListState()
    val collapsePx = with(LocalDensity.current) { Echo.insets.navBarHeight.toPx() }
    val navProgress = remember(listState, collapsePx) {
        { if (listState.firstVisibleItemIndex == 0) (listState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f) else 1f }
    }

    GlassHeaderLayout(
        modifier = modifier
            .fillMaxSize()
            .background(Echo.colors.bgGrouped),
        header = { headerModifier ->
            EchoNavBar(title = "Discover", onBack = onBack, progress = navProgress, modifier = headerModifier)
        },
    ) { topInset ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = topInset,
                bottom = LocalMiniPlayerScrollClearance.current + safeDrawingBottomPadding() + s.s6,
            ),
        ) {
            item(key = "disc_title") {
                androidx.compose.foundation.layout.Column {
                    Text(
                        text = "Discover",
                        style = Echo.type.largeTitle,
                        color = Echo.colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = s.screenMargin)
                            .semantics { heading() },
                    )
                    Spacer(Modifier.height(s.sectionGap))
                }
            }

            item(key = "disc_hub") {
                EchoGroupSection(header = "Explore") {
                    row(Icons.Rounded.AutoAwesome, "AI Playlist Maker", subtitle = "Describe a mood or mix", onClick = onNavigateToGenerate)
                    row(Icons.Rounded.RecordVoiceOver, "AI DJ", subtitle = "Your personal radio host", onClick = {
                        showAiDjSheet = true
                        if (aiDjState.segments.isEmpty()) rebuildDj(aiDjState.selectedPersona, aiDjState.lastPrompt)
                    })
                    row(Icons.Rounded.Group, "Taste Blend", subtitle = "Shared playlist with a friend", onClick = {
                        showBlendSheet = true
                        val preset = TasteBlendEngine.partnerPresets.firstOrNull()
                        if (activeBlend == null && preset != null) computeBlend(preset.name, preset.tasteVector)
                    })
                    row(Icons.Rounded.GraphicEq, "Identify Song", subtitle = "Listen to music nearby", onClick = onNavigateToRecognition)
                    row(Icons.Rounded.Category, "Genres", subtitle = "Explore by sound", onClick = onNavigateToGenres)
                    row(Icons.Rounded.Mood, "Moods", subtitle = "Vibes and activities", onClick = onNavigateToMoods)
                    row(Icons.Rounded.Podcasts, "Podcasts", subtitle = "Shows and episodes", onClick = onNavigateToPodcasts)
                    row(Icons.Rounded.BarChart, "Sound Capsule", subtitle = "Your top artists and listening time", onClick = onNavigateToStats)
                    row(Icons.Rounded.DashboardCustomize, "Customize Home", subtitle = "Reorder home sections", onClick = onNavigateToHomeSections)
                }
            }

            if (syncedMostPlayed.isNotEmpty()) {
                item(key = "disc_most_played") {
                    androidx.compose.foundation.layout.Column {
                        Spacer(Modifier.height(s.sectionGap))
                        EchoShelfHeader(title = "Most Played")
                        Spacer(Modifier.height(s.sectionHeaderGap))
                    }
                }
                items(syncedMostPlayed, key = { "disc_top_${it.id}" }) { track ->
                    EchoTrackRow(
                        track = track,
                        isPlaying = playbackState.currentTrack?.id == track.id && playbackState.isPlaying,
                        onClick = { musicController.playTrack(track, syncedMostPlayed) },
                        onMore = { optionsTrack = track },
                        onSwipeQueue = { musicController.playNext(track) },
                        onSwipeFavorite = { musicController.toggleFavorite(track) }
                    )
                }
            }

            if (syncedFresh.isNotEmpty()) {
                item(key = "disc_fresh") {
                    androidx.compose.foundation.layout.Column {
                        Spacer(Modifier.height(s.sectionGap))
                        EchoShelfHeader(title = "Fresh Releases")
                        Spacer(Modifier.height(s.sectionHeaderGap))
                    }
                }
                items(syncedFresh, key = { "disc_${it.id}" }) { track ->
                    EchoTrackRow(
                        track = track,
                        isPlaying = playbackState.currentTrack?.id == track.id && playbackState.isPlaying,
                        onClick = { musicController.playTrack(track, syncedFresh) },
                        onMore = { optionsTrack = track },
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
            onSelectPersona = { persona -> rebuildDj(persona, aiDjState.lastPrompt) },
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
            onSubmitPrompt = { prompt -> rebuildDj(aiDjState.selectedPersona, prompt, speakFirst = true) },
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
            onSelectPreset = { partnerName, vector -> computeBlend(partnerName, vector) },
            onApplyCustomCode = { rawCode ->
                val parsed = TasteBlendEngine.parseTasteCode(rawCode)
                if (parsed == null) {
                    Toast.makeText(context, "Invalid Echo Blend code format", Toast.LENGTH_SHORT).show()
                } else {
                    computeBlend("Friend Match", parsed)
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

    optionsTrack?.let { selected ->
        TrackOptionsBottomSheet(
            track = selected,
            musicController = musicController,
            onDismiss = { optionsTrack = null },
        )
    }
}
