package com.spotify.clone.ui.player

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicVideo
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.spotify.clone.core.designsystem.EchoAccentCoral
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoHeartButton
import com.spotify.clone.core.designsystem.EchoMarqueeText
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.ExpressiveLoadingIndicator
import com.spotify.clone.core.designsystem.LivingEqualizer
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.SpotifyJellyfishAura
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.WavyAudioScrubber
import com.spotify.clone.core.designsystem.echoPressable
import com.spotify.clone.core.designsystem.rememberAnimatedArtworkColors
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.download.TrackDownloadManager
import com.spotify.clone.core.lyrics.LyricsRepository
import com.spotify.clone.core.model.PositionState
import com.spotify.clone.core.model.RepeatMode
import com.spotify.clone.core.model.ShuffleMode
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.player.automix.AutoMixPreferences
import com.spotify.clone.core.player.dsp.DspPreferences
import com.spotify.clone.core.player.dsp.SignalPathInspector
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.ui.components.EqualizerBottomSheet
import com.spotify.clone.ui.components.PlaybackSpeedBottomSheet
import com.spotify.clone.ui.components.SleepTimerBottomSheet
import com.spotify.clone.ui.components.SongCreditsSheet
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Apple Music + Spotify Now Playing Experience:
 * - Page 0: Luminous ambient artwork backdrop (contrast-safe in Light & Dark Mode),
 *   crisp hero artwork with Art/Video toggle, Title + tappable Artist + Heart,
 *   tabular scrubber, 3-state Shuffle / Prev / Play-Pause / Next / Repeat,
 *   inline Live Lyrics preview card, and clean 4-button bottom dock (Lyrics, Connect, Queue, More).
 * - Page 1: Full-height synchronized lyrics view seamlessly sharing the ambient canvas.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    musicController: MusicController,
    onCollapse: () -> Unit,
    onViewArtist: ((String) -> Unit)? = null,
    onOpenJam: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val isReducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val state by musicController.playbackState.collectAsState()
    val playbackSpeed by musicController.playbackSpeed.collectAsState()
    val sleepTimerRemaining by musicController.sleepTimerRemainingSeconds.collectAsState()
    val lyricsOffsetMs by SettingsManager.lyricsOffsetMs.collectAsState()
    val lyricsUseRomanized by SettingsManager.lyricsUseRomanized.collectAsState()
    val sizeTierName by SettingsManager.lyricsSizeTier.collectAsState()
    val sizeTier = remember(sizeTierName) {
        LyricsSizeTier.entries.find { it.name == sizeTierName } ?: LyricsSizeTier.STANDARD
    }
    val track = state.currentTrack ?: return

    val downloadManager = remember { TrackDownloadManager.getInstance(context) }
    val downloadedTrackIds by downloadManager.downloadedTrackIds.collectAsState()
    val isDownloaded = remember(track.id, downloadedTrackIds) { track.id in downloadedTrackIds }

    // Consolidated clean sheet states (down from 18!)
    var showQueueSheet by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showConnectSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showSoundAudioSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showSongCreditsSheet by remember { mutableStateOf(false) }
    var showGenreSheet by remember { mutableStateOf(false) }
    var showFullscreenLyrics by remember { mutableStateOf(false) }
    var showSignalPathDialog by remember { mutableStateOf(false) }

    // Lyrics-page dialogs
    var showOffsetDialog by remember { mutableStateOf(false) }
    var showSizeDialog by remember { mutableStateOf(false) }
    var shareLyricsIndex by remember { mutableStateOf<Int?>(null) }

    var showSyncedVideo by remember { mutableStateOf(false) }
    var videoAspectRatio by remember(track.id) { mutableFloatStateOf(16f / 9f) }
    var isCanvasVideoActive by remember { mutableStateOf(false) }
    val signalPathInfo by SignalPathInspector.signalPath.collectAsState()

    LaunchedEffect(Unit) {
        PlayerChromePreferences.init(context)
        AutoMixPreferences.init(context)
        DspPreferences.init(context)
    }

    val canvasEnabled by PlayerChromePreferences.canvasEnabled.collectAsState()
    val canvasAllowCellular by PlayerChromePreferences.canvasAllowCellular.collectAsState()
    val seekbarStyle by PlayerChromePreferences.seekbarStyle.collectAsState()
    val karaokeVocalVolume by DspPreferences.karaokeVocalVolume.collectAsState()

    // Reuse MusicController's shared instances (so Cast & Haptics actually attach to live playback!)
    val hapticsController = musicController.hapticsController
    val hapticsEnabled by hapticsController.enabled.collectAsState()
    val castPlayback = musicController.castPlayback
    val castSessionState by castPlayback.sessionState.collectAsState()

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubProgress by remember { mutableFloatStateOf(0f) }

    var lyricsResult by remember(track.id) {
        mutableStateOf(LyricsRepository.getCachedLyrics(track, state.durationMs))
    }
    LaunchedEffect(track.id, state.durationMs) {
        val fetched = LyricsRepository.getOrFetchLyrics(track, state.durationMs)
        if (fetched.lines.isNotEmpty() || lyricsResult.lines.isEmpty()) {
            lyricsResult = fetched
        }
    }

    val positionState by musicController.positionState.collectAsState()
    val activeLyricIndex = remember(positionState.currentPositionMs, lyricsOffsetMs, lyricsResult.lines) {
        val lines = lyricsResult.lines
        if (lines.isEmpty() || lines.first().startTimeMs < 0L) -1
        else {
            val eff = (positionState.currentPositionMs + lyricsOffsetMs).coerceAtLeast(0L)
            lines.indexOfLast { it.startTimeMs <= eff }
        }
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val isAtLyrics = pagerState.currentPage == 1

    val sheetOffsetY = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 140.dp.toPx() }
    val maxSheetRadiusPx = with(density) { 180.dp.toPx() }

    val dismissNestedScroll = remember(pagerState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (sheetOffsetY.value > 0f && available.y < 0f) {
                    val next = (sheetOffsetY.value + available.y).coerceAtLeast(0f)
                    val consumedY = next - sheetOffsetY.value
                    scope.launch { sheetOffsetY.snapTo(next) }
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (pagerState.currentPage == 0 &&
                    pagerState.currentPageOffsetFraction <= 0.001f &&
                    available.y > 0f &&
                    source == NestedScrollSource.UserInput
                ) {
                    val next = sheetOffsetY.value + available.y
                    scope.launch { sheetOffsetY.snapTo(next) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (sheetOffsetY.value > 0f) {
                    val projectedY = sheetOffsetY.value + EchoMotion.projectMomentum(available.y, 0.994f)
                    if (projectedY > dismissThresholdPx || sheetOffsetY.value > dismissThresholdPx) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCollapse()
                    } else {
                        sheetOffsetY.animateTo(
                            targetValue = 0f,
                            animationSpec = EchoMotion.SpringMomentum,
                            initialVelocity = available.y
                        )
                    }
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val artOffsetX = remember(track.id) { Animatable(0f) }
    val artSwipeThresholdPx = with(density) { 92.dp.toPx() }

    val artworkColors = rememberAnimatedArtworkColors(track)
    val effectiveDarkCanvas = isDarkMode || isCanvasVideoActive

    val screenBg = MaterialTheme.colorScheme.background
    val cardBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val primaryColor = MaterialTheme.colorScheme.primary
    val contentPrimary = artworkColors.contentOnBackground(effectiveDarkCanvas)
    val contentSecondary = artworkColors.secondaryContentOnBackground(effectiveDarkCanvas)
    val subtleControlBg = if (effectiveDarkCanvas) {
        Color.White.copy(alpha = 0.12f)
    } else {
        Color.Black.copy(alpha = 0.06f)
    }

    val artworkScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1.0f else 0.94f,
        animationSpec = if (isReducedMotion) tween(160) else EchoMotion.SpatialDefault,
        label = "np_artwork_scale"
    )

    val staticOne = remember { mutableFloatStateOf(1.0f) }
    val auraBreathScaleState: State<Float> = if (state.isPlaying && !isReducedMotion) {
        val infiniteTransition = rememberInfiniteTransition(label = "np_ambient_aura")
        infiniteTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
                repeatMode = AnimRepeatMode.Reverse
            ),
            label = "np_aura_scale"
        )
    } else {
        staticOne
    }

    // P0 Contrast-safe ambient gradient: luminous pastel wash in Light Mode, deep rich tones in Dark Mode
    val ambientGradient = remember(
        effectiveDarkCanvas,
        artworkColors.backgroundTop,
        artworkColors.backgroundMid,
        artworkColors.vibrantAccent,
        screenBg
    ) {
        if (effectiveDarkCanvas) {
            Brush.verticalGradient(
                listOf(
                    artworkColors.backgroundTop.copy(alpha = 0.72f),
                    artworkColors.backgroundMid.copy(alpha = 0.45f),
                    Color(0xFF09090E)
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    artworkColors.safeLightBackdropTop(screenBg),
                    artworkColors.safeLightBackdropMid(screenBg),
                    screenBg
                )
            )
        }
    }

    val dragFraction = (sheetOffsetY.value / maxSheetRadiusPx).coerceIn(0f, 1f)
    val sheetCornerRadius = (dragFraction * 28f).dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = (1f - dragFraction * 0.5f) * 0.45f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = sheetOffsetY.value
                    val dragScale = 1f - dragFraction * 0.055f
                    scaleX = dragScale
                    scaleY = dragScale
                }
                .clip(RoundedCornerShape(topStart = sheetCornerRadius, topEnd = sheetCornerRadius))
                .background(if (effectiveDarkCanvas) Color(0xFF09090E) else screenBg)
                .background(ambientGradient)
                .nestedScroll(dismissNestedScroll),
            contentAlignment = Alignment.TopCenter
        ) {
            LaunchedEffect(canvasEnabled, isAtLyrics, showSyncedVideo) {
                if (!canvasEnabled || isAtLyrics || showSyncedVideo) {
                    isCanvasVideoActive = false
                }
            }
            if (canvasEnabled && !isAtLyrics && !showSyncedVideo) {
                CanvasVideoPlayer(
                    track = track,
                    isPlaying = state.isPlaying,
                    dominantColor = artworkColors.dominant,
                    isDarkMode = isDarkMode,
                    allowOnCellular = canvasAllowCellular,
                    onCellularToggle = { PlayerChromePreferences.setCanvasAllowCellular(it) },
                    onVideoActiveChange = { isCanvasVideoActive = it },
                    modifier = Modifier.fillMaxSize()
                )
            }

            SpotifyJellyfishAura(
                artworkColors = artworkColors,
                isPlaying = state.isPlaying,
                isDarkMode = effectiveDarkCanvas,
                intensity = if (effectiveDarkCanvas) 1.05f else 0.32f,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .graphicsLayer {
                        val s = auraBreathScaleState.value
                        scaleX = s
                        scaleY = s
                    }
            )

            BoxWithConstraints(
                modifier = Modifier
                    .widthIn(max = 540.dp)
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    if (page == 0) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Spacer(modifier = Modifier.height(8.dp))

                            // Pill Drag Handle
                            Box(
                                modifier = Modifier
                                    .size(width = 36.dp, height = 4.dp)
                                    .clip(CircleShape)
                                    .background(contentSecondary.copy(alpha = 0.36f))
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            // Symmetrical Top Header (Collapse, Context, More)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PlayerCircleButton(
                                    icon = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Minimize",
                                    tint = contentPrimary,
                                    containerColor = subtleControlBg,
                                    borderColor = contentPrimary.copy(alpha = 0.10f),
                                    onClick = onCollapse
                                )

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = "PLAYING FROM",
                                        color = contentSecondary.copy(alpha = 0.72f),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            letterSpacing = 1.0.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        if (state.isPlaying) {
                                            LivingEqualizer(
                                                isPlaying = true,
                                                barCount = 3,
                                                barColor = primaryColor,
                                                barWidth = 2.dp,
                                                barSpacing = 1.5.dp,
                                                maxHeight = 9.dp,
                                                minHeight = 2.dp
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                        }
                                        Text(
                                            text = track.albumName.ifBlank { "Now Playing" },
                                            color = contentPrimary,
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                PlayerCircleButton(
                                    icon = Icons.Rounded.MoreHoriz,
                                    contentDescription = "More Options",
                                    tint = contentPrimary,
                                    containerColor = subtleControlBg,
                                    borderColor = contentPrimary.copy(alpha = 0.10f),
                                    onClick = { showMoreSheet = true }
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            // Tactile Art | Video Segmented Mode Switcher
                            ArtVideoSegmentedPill(
                                isVideoSelected = showSyncedVideo,
                                isDarkCanvas = effectiveDarkCanvas,
                                primaryColor = primaryColor,
                                contentPrimary = contentPrimary,
                                subtleControlBg = subtleControlBg,
                                onSelectVideo = { showSyncedVideo = it }
                            )

                            // Hero Artwork / Widescreen Video Stage
                            BoxWithConstraints(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                val artSize = min(min(maxWidth * 0.88f, maxHeight * 0.94f), 336.dp)
                                val videoStageMaxHeight = maxHeight * 0.96f
                                val swipeModifier = if (!showSyncedVideo) {
                                    Modifier.pointerInput(track.id) {
                                        val velocityTracker = VelocityTracker()
                                        detectHorizontalDragGestures(
                                            onDragStart = { velocityTracker.resetTracking() },
                                            onDragCancel = {
                                                scope.launch { artOffsetX.animateTo(0f, EchoMotion.SpringMomentum) }
                                            },
                                            onDragEnd = {
                                                val velX = velocityTracker.calculateVelocity().x
                                                val projected = artOffsetX.value + EchoMotion.projectMomentum(velX, 0.992f)
                                                when {
                                                    projected < -artSwipeThresholdPx || artOffsetX.value < -artSwipeThresholdPx -> {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        musicController.skipNext()
                                                        scope.launch { artOffsetX.animateTo(0f, EchoMotion.SpringMomentum) }
                                                    }
                                                    projected > artSwipeThresholdPx || artOffsetX.value > artSwipeThresholdPx -> {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        musicController.skipPrevious()
                                                        scope.launch { artOffsetX.animateTo(0f, EchoMotion.SpringMomentum) }
                                                    }
                                                    else -> {
                                                        scope.launch {
                                                            artOffsetX.animateTo(0f, EchoMotion.SpringMomentum, initialVelocity = velX)
                                                        }
                                                    }
                                                }
                                            },
                                            onHorizontalDrag = { change, dragAmount ->
                                                change.consume()
                                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                                scope.launch {
                                                    val damped = EchoMotion.rubberBand(artOffsetX.value + dragAmount, 240f, 0.7f)
                                                    artOffsetX.snapTo(damped)
                                                }
                                            }
                                        )
                                    }
                                } else {
                                    Modifier
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .then(swipeModifier),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AnimatedContent(
                                        targetState = track,
                                        contentKey = { it.id },
                                        transitionSpec = {
                                            if (isReducedMotion) {
                                                fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                                            } else {
                                                (slideInHorizontally(tween(300, easing = EchoMotion.EaseOutStrong)) { it / 4 } +
                                                    fadeIn(tween(240, easing = EchoMotion.EaseOutStrong)) +
                                                    scaleIn(initialScale = 0.94f, animationSpec = tween(280, easing = EchoMotion.EaseOutStrong))) togetherWith
                                                    (slideOutHorizontally(tween(220)) { -it / 5 } +
                                                        fadeOut(tween(180)) +
                                                        scaleOut(targetScale = 0.94f, animationSpec = tween(200)))
                                            }
                                        },
                                        label = "np_artwork_swap"
                                    ) { current ->
                                        val stageShape = RoundedCornerShape(22.dp)
                                        val frameModifier = if (showSyncedVideo) {
                                            Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = videoStageMaxHeight)
                                                .aspectRatio(videoAspectRatio.coerceIn(1.0f, 2.45f), matchHeightConstraintsFirst = false)
                                        } else {
                                            Modifier.size(artSize)
                                        }
                                        Box(
                                            modifier = frameModifier
                                                .animateContentSize(
                                                    animationSpec = tween(
                                                        durationMillis = if (isReducedMotion) 140 else 280,
                                                        easing = EchoMotion.EaseOutStrong
                                                    )
                                                )
                                                .graphicsLayer {
                                                    val activeScale = if (showSyncedVideo) 1f else artworkScale
                                                    val activeOffsetX = if (showSyncedVideo) 0f else artOffsetX.value
                                                    scaleX = activeScale
                                                    scaleY = activeScale
                                                    translationX = activeOffsetX
                                                    rotationZ = if (isReducedMotion || showSyncedVideo) 0f else (activeOffsetX / 240f) * 2.5f
                                                }
                                                .shadow(
                                                    elevation = if (state.isPlaying) 24.dp else 10.dp,
                                                    shape = stageShape,
                                                    ambientColor = artworkColors.dominant.copy(alpha = 0.30f),
                                                    spotColor = artworkColors.dominant.copy(alpha = 0.45f)
                                                )
                                                .clip(stageShape)
                                                .background(if (showSyncedVideo) Color.Black else cardBg)
                                                .border(
                                                    width = 1.dp,
                                                    color = if (effectiveDarkCanvas || showSyncedVideo) {
                                                        Color.White.copy(alpha = 0.14f)
                                                    } else {
                                                        Color.Black.copy(alpha = 0.08f)
                                                    },
                                                    shape = stageShape
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (showSyncedVideo) {
                                                val posState by musicController.positionState.collectAsState()
                                                SyncedVideoPlayer(
                                                    track = current,
                                                    currentPositionMs = posState.currentPositionMs,
                                                    durationMs = if (posState.durationMs > 0L) posState.durationMs else state.durationMs,
                                                    isPlaying = state.isPlaying,
                                                    playbackSpeed = playbackSpeed,
                                                    onTogglePlayPause = { musicController.togglePlayPause() },
                                                    onSeekTo = { posMs -> musicController.seekTo(posMs) },
                                                    onSkipPrevious = { musicController.skipPrevious() },
                                                    onSkipNext = { musicController.skipNext() },
                                                    onVideoAspectRatioChange = { ratio -> videoAspectRatio = ratio },
                                                    onCloseVideo = { showSyncedVideo = false },
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            } else {
                                                EchoArtworkImage(
                                                    imageUrl = current.coverArtUrl,
                                                    contentDescription = current.albumName,
                                                    seedKey = "${current.title}_${current.artistName}",
                                                    iconSize = 72.dp,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Track Title, Tappable Artist, Audio Signal Badge & Heart
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AnimatedContent(
                                    targetState = track,
                                    contentKey = { it.id },
                                    transitionSpec = {
                                        if (isReducedMotion) {
                                            fadeIn(tween(140)) togetherWith fadeOut(tween(120))
                                        } else {
                                            (slideInVertically(tween(220, easing = EchoMotion.EaseOutStrong)) { it / 4 } +
                                                fadeIn(tween(200, easing = EchoMotion.EaseOutStrong))) togetherWith
                                                (slideOutVertically(tween(160)) { -it / 5 } + fadeOut(tween(140)))
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    label = "np_title_swap"
                                ) { current ->
                                    Column {
                                        EchoMarqueeText(
                                            text = current.title,
                                            color = contentPrimary,
                                            style = MaterialTheme.typography.headlineSmall.copy(
                                                fontSize = 23.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                letterSpacing = (-0.4).sp
                                            ),
                                            enabled = state.isPlaying
                                        )
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .weight(1f, fill = false)
                                                    .echoPressable(scaleOnPress = 0.97f) {
                                                        if (current.artistName.isNotBlank()) {
                                                            onViewArtist?.invoke(current.artistName)
                                                        }
                                                    }
                                            ) {
                                                if (isDownloaded) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.DownloadDone,
                                                        contentDescription = "Downloaded",
                                                        tint = primaryColor,
                                                        modifier = Modifier
                                                            .padding(end = 5.dp)
                                                            .size(15.dp)
                                                    )
                                                }
                                                EchoMarqueeText(
                                                    text = current.artistName,
                                                    color = contentSecondary,
                                                    style = MaterialTheme.typography.bodyLarge.copy(
                                                        fontSize = 15.5.sp,
                                                        fontWeight = FontWeight.Medium
                                                    ),
                                                    enabled = state.isPlaying,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (onViewArtist != null && current.artistName.isNotBlank()) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.ChevronRight,
                                                        contentDescription = "Go to Artist",
                                                        tint = contentSecondary.copy(alpha = 0.72f),
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }

                                            // Tappable Audiophile Signal Badge
                                            val displayCodec = when {
                                                signalPathInfo.sourceCodec.contains("MP4A", ignoreCase = true) -> "AAC"
                                                else -> signalPathInfo.sourceCodec
                                            }
                                            val signalLabel = if (signalPathInfo.isLosslessPath) {
                                                "LOSSLESS"
                                            } else {
                                                "$displayCodec • ${signalPathInfo.sourceBitrateKbps}k"
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(subtleControlBg)
                                                    .border(0.8.dp, contentPrimary.copy(alpha = 0.12f), CircleShape)
                                                    .echoPressable(scaleOnPress = 0.94f, hapticOnClick = true) {
                                                        showSignalPathDialog = true
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.GraphicEq,
                                                    contentDescription = "Audio Signal Path",
                                                    tint = primaryColor,
                                                    modifier = Modifier.size(11.dp)
                                                )
                                                Text(
                                                    text = signalLabel,
                                                    color = contentSecondary,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        letterSpacing = 0.3.sp
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(10.dp))

                                EchoHeartButton(
                                    isFavorite = track.isFavorite,
                                    onToggle = { musicController.toggleFavorite(track) },
                                    iconSize = 26.dp
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            // Clean Scrubber & Tabular Timestamps
                            NowPlayingScrubberSection(
                                positionStateFlow = musicController.positionState,
                                fallbackDurationMs = state.durationMs,
                                isPlaying = state.isPlaying,
                                isScrubbing = isScrubbing,
                                scrubProgress = scrubProgress,
                                seekbarStyle = seekbarStyle,
                                seedKey = "${track.id}_${track.title}",
                                activeColor = if (effectiveDarkCanvas) Color.White else primaryColor,
                                inactiveColor = contentPrimary.copy(alpha = 0.18f),
                                contentSecondary = contentSecondary,
                                onScrubStart = { p ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    isScrubbing = true
                                    scrubProgress = p
                                },
                                onScrubMove = { p -> scrubProgress = p },
                                onScrubEnd = { p, totalDuration ->
                                    if (totalDuration > 0L) {
                                        musicController.seekTo((p * totalDuration).toLong())
                                    }
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    isScrubbing = false
                                }
                            )

                            state.errorMessage?.let { errMsg ->
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(EchoRadius.sm))
                                        .background(EchoAccentCoral.copy(alpha = if (effectiveDarkCanvas) 0.20f else 0.12f))
                                        .echoPressable(scaleOnPress = 0.985f, hapticOnClick = true) {
                                            musicController.playTrack(track, state.queue)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = "Playback Error",
                                        tint = EchoAccentCoral,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = errMsg,
                                        color = contentPrimary,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Retry",
                                        color = primaryColor,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            // Unmistakable Apple-clean Transport Controls
                            val playFabCorner by animateDpAsState(
                                targetValue = if (state.isPlaying) 36.dp else 24.dp,
                                animationSpec = if (isReducedMotion) tween(100) else EchoMotion.spatialDefault(),
                                label = "np_fab_morph"
                            )
                            val playFabShape = RoundedCornerShape(playFabCorner)
                            val playFabContainer = if (effectiveDarkCanvas) Color.White else primaryColor
                            val playFabContent = if (effectiveDarkCanvas) Color(0xFF101014) else MaterialTheme.colorScheme.onPrimary

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TransportToggleIcon(
                                    icon = if (state.smartShuffleMode == ShuffleMode.SMART_SHUFFLE) {
                                        Icons.Rounded.AutoAwesome
                                    } else {
                                        Icons.Rounded.Shuffle
                                    },
                                    contentDescription = when (state.smartShuffleMode) {
                                        ShuffleMode.OFF -> "Shuffle Off"
                                        ShuffleMode.SHUFFLE -> "Shuffle On"
                                        ShuffleMode.SMART_SHUFFLE -> "Smart Shuffle"
                                    },
                                    isActive = state.shuffleMode,
                                    inactiveTint = contentSecondary,
                                    onClick = { musicController.cycleShuffleMode() }
                                )

                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .echoPressable(scaleOnPress = 0.88f, hapticOnClick = true) {
                                            musicController.skipPrevious()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SkipPrevious,
                                        contentDescription = "Previous",
                                        tint = contentPrimary,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(EchoSpacing.playFabHero)
                                        .shadow(
                                            elevation = if (state.isPlaying) 14.dp else 6.dp,
                                            shape = playFabShape,
                                            ambientColor = primaryColor.copy(alpha = 0.24f),
                                            spotColor = primaryColor.copy(alpha = 0.34f)
                                        )
                                        .clip(playFabShape)
                                        .background(playFabContainer)
                                        .echoPressable(scaleOnPress = 0.92f, hapticOnClick = true) {
                                            musicController.togglePlayPause()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (state.isLoading && !state.isPlaying) {
                                        ExpressiveLoadingIndicator(
                                            size = 38.dp,
                                            color = playFabContent,
                                            containerColor = Color.Transparent
                                        )
                                    } else {
                                        AnimatedContent(
                                            targetState = state.isPlaying,
                                            transitionSpec = {
                                                (fadeIn(tween(140, easing = EchoMotion.EaseOutStrong)) +
                                                    scaleIn(initialScale = 0.82f, animationSpec = EchoMotion.spatialFast())) togetherWith
                                                    (fadeOut(tween(110)) + scaleOut(targetScale = 0.82f, animationSpec = tween(110)))
                                            },
                                            label = "np_play_pause_icon"
                                        ) { playing ->
                                            Icon(
                                                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                contentDescription = if (playing) "Pause" else "Play",
                                                tint = playFabContent,
                                                modifier = Modifier.size(36.dp)
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .echoPressable(scaleOnPress = 0.88f, hapticOnClick = true) {
                                            musicController.skipNext()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SkipNext,
                                        contentDescription = "Next",
                                        tint = contentPrimary,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }

                                TransportToggleIcon(
                                    icon = if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                    contentDescription = "Repeat",
                                    isActive = state.repeatMode != RepeatMode.OFF,
                                    inactiveTint = contentSecondary,
                                    onClick = { musicController.toggleRepeat() }
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            // Inline Live Lyrics Preview Card (1 tap expands Lyrics / Karaoke)
                            val previewLine = if (lyricsResult.lines.isNotEmpty()) {
                                val idx = activeLyricIndex.coerceIn(0, lyricsResult.lines.lastIndex)
                                val line = lyricsResult.lines[idx]
                                if (lyricsUseRomanized) {
                                    com.spotify.clone.core.lyrics.LyricsSyncEngine.toEnglishText(line)
                                } else {
                                    line.words
                                }
                            } else null

                            if (!previewLine.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(subtleControlBg)
                                        .border(
                                            width = 0.8.dp,
                                            color = contentPrimary.copy(alpha = 0.10f),
                                            shape = RoundedCornerShape(16.dp)
                                        )
                                        .echoPressable(scaleOnPress = 0.98f, hapticOnClick = true) {
                                            scope.launch { pagerState.animateScrollToPage(1) }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lyrics,
                                        contentDescription = null,
                                        tint = primaryColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    AnimatedContent(
                                        targetState = previewLine,
                                        transitionSpec = {
                                            if (isReducedMotion) {
                                                fadeIn(tween(140)) togetherWith fadeOut(tween(120))
                                            } else {
                                                (slideInVertically(tween(200, easing = EchoMotion.EaseOutStrong)) { it / 3 } +
                                                    fadeIn(tween(180, easing = EchoMotion.EaseOutStrong))) togetherWith
                                                    (slideOutVertically(tween(140)) { -it / 3 } + fadeOut(tween(120)))
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        label = "np_inline_lyric"
                                    ) { currentLine ->
                                        Text(
                                            text = currentLine,
                                            color = contentPrimary,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.OpenInFull,
                                        contentDescription = "Open Lyrics",
                                        tint = contentSecondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                            } else {
                                Spacer(modifier = Modifier.height(4.dp))
                            }

                            // Clean 4-Button Bottom Utility Dock (Lyrics, Connect/Cast, Queue, More)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PlayerDockActionButton(
                                    icon = Icons.Rounded.Lyrics,
                                    label = "Lyrics",
                                    isActive = isAtLyrics,
                                    contentPrimary = contentPrimary,
                                    contentSecondary = contentSecondary,
                                    onClick = { scope.launch { pagerState.animateScrollToPage(1) } }
                                )

                                PlayerDockActionButton(
                                    icon = Icons.Rounded.SpeakerGroup,
                                    label = if (castSessionState.isConnected) "Casting" else "Connect",
                                    isActive = castSessionState.isConnected,
                                    contentPrimary = contentPrimary,
                                    contentSecondary = contentSecondary,
                                    onClick = { showConnectSheet = true }
                                )

                                PlayerDockActionButton(
                                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                    label = "Queue",
                                    isActive = false,
                                    contentPrimary = contentPrimary,
                                    contentSecondary = contentSecondary,
                                    onClick = { showQueueSheet = true }
                                )

                                PlayerDockActionButton(
                                    icon = Icons.Rounded.MoreHoriz,
                                    label = "More",
                                    isActive = sleepTimerRemaining != null || playbackSpeed != 1.0f,
                                    contentPrimary = contentPrimary,
                                    contentSecondary = contentSecondary,
                                    onClick = { showMoreSheet = true }
                                )
                            }
                        }
                    } else {
                        // ==========================================
                        // PAGE 1: Seamless Scrollable Lyrics Page
                        // ==========================================
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 20.dp)
                        ) {
                            Spacer(modifier = Modifier.height(8.dp))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(subtleControlBg)
                                        .echoPressable(scaleOnPress = 0.94f, hapticOnClick = true) {
                                            scope.launch { pagerState.animateScrollToPage(0) }
                                        }
                                        .padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Back to Player",
                                        tint = contentPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Player",
                                        color = contentPrimary,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }

                                val isKaraokeActive = karaokeVocalVolume < 0.85f
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(
                                            if (isKaraokeActive) MaterialTheme.colorScheme.primaryContainer
                                            else subtleControlBg
                                        )
                                        .echoPressable(scaleOnPress = 0.94f, hapticOnClick = true) {
                                            DspPreferences.setKaraokeVocalVolume(if (isKaraokeActive) 1.0f else 0.15f)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isKaraokeActive) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                        contentDescription = if (isKaraokeActive) "Restore Vocals" else "Sing Mode",
                                        tint = if (isKaraokeActive) MaterialTheme.colorScheme.onPrimaryContainer else contentPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (isKaraokeActive) "Vocals Lowered" else "Sing",
                                        color = if (isKaraokeActive) MaterialTheme.colorScheme.onPrimaryContainer else contentPrimary,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            ModernLyricsView(
                                lyricsResult = lyricsResult,
                                currentPositionMs = positionState.currentPositionMs,
                                artworkColors = artworkColors,
                                track = track,
                                isPlaying = state.isPlaying,
                                playbackSpeed = playbackSpeed,
                                isDarkMode = effectiveDarkCanvas,
                                positionStateFlow = musicController.positionState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(bottom = 14.dp),
                                onSeekTo = { posMs -> musicController.seekTo(posMs) },
                                onFullscreenClick = { showFullscreenLyrics = true },
                                onOffsetClick = { showOffsetDialog = true },
                                onSizeClick = { showSizeDialog = true },
                                onShareClick = { idx -> shareLyricsIndex = idx }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showQueueSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            QueueSheetContent(
                playbackState = state,
                musicController = musicController,
                onTrackClick = { selected -> musicController.playTrack(selected, state.queue) }
            )
        }
    }

    if (showConnectSheet) {
        LaunchedEffect(Unit) { castPlayback.startDiscovery() }
        ModalBottomSheet(
            onDismissRequest = {
                castPlayback.stopDiscovery()
                showConnectSheet = false
            },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Connect & Listen Together",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )

                // Listen Together (Jam) prominent card
                ListItem(
                    headlineContent = { Text("Start or Join a Jam", fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text("Listen in real time with friends") },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Rounded.Group,
                            contentDescription = null,
                            tint = primaryColor
                        )
                    },
                    trailingContent = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                        .echoPressable {
                            showConnectSheet = false
                            if (onOpenJam != null) {
                                onOpenJam()
                            } else {
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("echo://jam")).apply {
                                        setPackage(context.packageName)
                                    }
                                    context.startActivity(intent)
                                }
                            }
                        }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                Text(
                    text = "AVAILABLE SPEAKERS & TVs",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                if (castSessionState.availableDevices.isEmpty()) {
                    Text(
                        text = if (castSessionState.isDiscovering) {
                            "Searching for speakers and TVs on Wi-Fi…"
                        } else {
                            "No nearby Cast devices found. Check that both devices share the same Wi-Fi."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                    )
                } else {
                    castSessionState.availableDevices.forEach { device ->
                        val isSelected = castSessionState.connectedDevice?.id == device.id
                        ListItem(
                            headlineContent = { Text(device.name) },
                            supportingContent = { Text("${device.host}:${device.port}") },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.Cast,
                                    contentDescription = null,
                                    tint = if (isSelected) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            trailingContent = if (isSelected) {
                                { Text("Connected", color = primaryColor, style = MaterialTheme.typography.labelMedium) }
                            } else null,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .echoPressable {
                                    if (isSelected) castPlayback.disconnect()
                                    else castPlayback.connect(device)
                                }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showMoreSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoreSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EchoArtworkImage(
                        imageUrl = track.coverArtUrl,
                        contentDescription = track.title,
                        seedKey = "${track.title}_${track.artistName}",
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.artistName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )

                val timerBadge = sleepTimerRemaining?.let { secs ->
                    String.format(Locale.US, "%d:%02d", secs / 60L, secs % 60L)
                }

                MoreActionRow(
                    icon = Icons.Rounded.GraphicEq,
                    title = "Sound & Audio",
                    subtitle = "Presets, tone balance, crossfade, and pro EQ",
                    onClick = {
                        showMoreSheet = false
                        showSoundAudioSheet = true
                    }
                )
                MoreActionRow(
                    icon = Icons.Rounded.Bedtime,
                    title = "Sleep Timer",
                    subtitle = timerBadge ?: "Pause playback automatically",
                    onClick = {
                        showMoreSheet = false
                        showSleepTimerSheet = true
                    }
                )
                MoreActionRow(
                    icon = Icons.Rounded.Speed,
                    title = "Playback Speed",
                    subtitle = if (playbackSpeed == 1.0f) "1.0x (Normal)" else "${playbackSpeed}x",
                    onClick = {
                        showMoreSheet = false
                        showSpeedSheet = true
                    }
                )
                MoreActionRow(
                    icon = Icons.Rounded.Radio,
                    title = "Song & Genre Radio",
                    subtitle = "Play similar songs in this style",
                    onClick = {
                        showMoreSheet = false
                        showGenreSheet = true
                    }
                )
                if (onViewArtist != null && track.artistName.isNotBlank()) {
                    MoreActionRow(
                        icon = Icons.Rounded.Person,
                        title = "Go to Artist",
                        subtitle = track.artistName,
                        onClick = {
                            showMoreSheet = false
                            onViewArtist(track.artistName)
                        }
                    )
                }
                MoreActionRow(
                    icon = Icons.Rounded.Info,
                    title = "Song Credits & Sound Code",
                    subtitle = "View details and scannable Sound Code",
                    onClick = {
                        showMoreSheet = false
                        showSongCreditsSheet = true
                    }
                )
                MoreActionRow(
                    icon = Icons.Rounded.Share,
                    title = "Share Song",
                    onClick = {
                        showMoreSheet = false
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "Listen to \"${track.title}\" by ${track.artistName} on ECHO")
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(intent, "Share Song"))
                        }
                    }
                )

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )

                ListItem(
                    headlineContent = { Text("Motion Cover (Canvas)") },
                    leadingContent = { Icon(Icons.Rounded.MusicVideo, contentDescription = null) },
                    trailingContent = {
                        Switch(
                            checked = canvasEnabled,
                            onCheckedChange = { PlayerChromePreferences.setCanvasEnabled(it) }
                        )
                    }
                )
                ListItem(
                    headlineContent = { Text("Beat Haptics") },
                    supportingContent = { Text("Feel subtle vibrations with the beat") },
                    leadingContent = { Icon(Icons.Rounded.Vibration, contentDescription = null) },
                    trailingContent = {
                        Switch(
                            checked = hapticsEnabled,
                            onCheckedChange = { hapticsController.setEnabled(it) }
                        )
                    }
                )
                ListItem(
                    headlineContent = { Text("Progress Bar Style: ${seekbarStyle.displayName}") },
                    supportingContent = { Text("Tap to switch Default, Wavy, or Waveform") },
                    leadingContent = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .echoPressable { PlayerChromePreferences.cycleSeekbarStyle() }
                )
            }
        }
    }

    if (showSongCreditsSheet) {
        SongCreditsSheet(track = track, onDismiss = { showSongCreditsSheet = false })
    }

    if (showSleepTimerSheet) {
        SleepTimerBottomSheet(
            musicController = musicController,
            onDismiss = { showSleepTimerSheet = false }
        )
    }

    if (showSoundAudioSheet) {
        EqualizerBottomSheet(onDismiss = { showSoundAudioSheet = false })
    }

    if (showSpeedSheet) {
        PlaybackSpeedBottomSheet(
            musicController = musicController,
            onDismiss = { showSpeedSheet = false }
        )
    }

    if (showGenreSheet) {
        GenrePickerBottomSheet(
            musicController = musicController,
            onDismiss = { showGenreSheet = false }
        )
    }

    if (showOffsetDialog) {
        LyricsOffsetDialog(
            currentOffsetMs = lyricsOffsetMs,
            onOffsetChanged = { SettingsManager.setLyricsOffsetMs(it) },
            onDismiss = { showOffsetDialog = false }
        )
    }

    if (showSizeDialog) {
        LyricsSizeDialog(
            currentSizeTier = sizeTier,
            onSizeSelected = { SettingsManager.setLyricsSizeTier(it.name) },
            onDismiss = { showSizeDialog = false }
        )
    }

    shareLyricsIndex?.let { lineIdx ->
        ShareLyricsDialog(
            track = track,
            lines = lyricsResult.lines,
            activeLineIndex = lineIdx,
            artworkColors = artworkColors,
            onDismiss = { shareLyricsIndex = null }
        )
    }

    if (showFullscreenLyrics) {
        FullscreenLyricsSheet(
            track = track,
            musicController = musicController,
            onClose = { showFullscreenLyrics = false },
            artworkColors = artworkColors
        )
    }

    if (showSignalPathDialog) {
        SignalPathDialog(onDismiss = { showSignalPathDialog = false })
    }
}

@Composable
private fun ArtVideoSegmentedPill(
    isVideoSelected: Boolean,
    isDarkCanvas: Boolean,
    primaryColor: Color,
    contentPrimary: Color,
    subtleControlBg: Color,
    onSelectVideo: (Boolean) -> Unit
) {
    val activeChipBg = if (isDarkCanvas) Color.White.copy(alpha = 0.22f) else primaryColor
    val activeChipContent = if (isDarkCanvas) Color.White else MaterialTheme.colorScheme.onPrimary
    val inactiveTint = contentPrimary.copy(alpha = 0.68f)

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(subtleControlBg)
            .border(0.8.dp, contentPrimary.copy(alpha = 0.12f), CircleShape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        SegmentModeOption(
            icon = Icons.Rounded.Album,
            label = "Art",
            selected = !isVideoSelected,
            selectedBg = activeChipBg,
            selectedContent = activeChipContent,
            unselectedContent = inactiveTint,
            onClick = { onSelectVideo(false) }
        )
        SegmentModeOption(
            icon = Icons.Rounded.MusicVideo,
            label = "Video",
            selected = isVideoSelected,
            selectedBg = activeChipBg,
            selectedContent = activeChipContent,
            unselectedContent = inactiveTint,
            onClick = { onSelectVideo(true) }
        )
    }
}

@Composable
private fun SegmentModeOption(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    selectedBg: Color,
    selectedContent: Color,
    unselectedContent: Color,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = if (selected) selectedBg else Color.Transparent,
        animationSpec = tween(180, easing = EchoMotion.EaseOutStrong),
        label = "seg_bg"
    )
    val contentTint by animateColorAsState(
        targetValue = if (selected) selectedContent else unselectedContent,
        animationSpec = tween(180),
        label = "seg_tint"
    )
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .echoPressable(scaleOnPress = 0.94f, hapticOnClick = true, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentTint,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            color = contentTint,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun MoreActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = subtitle?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .echoPressable(onClick = onClick)
    )
}

@Composable
private fun PlayerCircleButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    containerColor: Color,
    borderColor: Color = Color.Transparent,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(containerColor)
            .border(0.8.dp, borderColor, CircleShape)
            .echoPressable(scaleOnPress = 0.90f, hapticOnClick = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
private fun PlayerDockActionButton(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    contentPrimary: Color,
    contentSecondary: Color,
    onClick: () -> Unit
) {
    val activeTint = MaterialTheme.colorScheme.primary
    val tint by animateColorAsState(
        targetValue = if (isActive) activeTint else contentSecondary,
        animationSpec = tween(180),
        label = "dock_btn_tint"
    )
    val pillBg by animateColorAsState(
        targetValue = if (isActive) activeTint.copy(alpha = 0.14f) else Color.Transparent,
        animationSpec = tween(180),
        label = "dock_btn_bg"
    )
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(pillBg)
            .echoPressable(scaleOnPress = 0.92f, hapticOnClick = true, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (isActive) activeTint else contentPrimary.copy(alpha = 0.85f),
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
private fun TransportToggleIcon(
    icon: ImageVector,
    contentDescription: String,
    isActive: Boolean,
    inactiveTint: Color,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = if (isActive) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        animationSpec = tween(EchoMotion.DurationMicro, easing = EchoMotion.EaseOutStrong),
        label = "transport_toggle_bg"
    )
    val tint by animateColorAsState(
        targetValue = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else inactiveTint.copy(alpha = 0.78f),
        animationSpec = tween(EchoMotion.DurationMicro, easing = EchoMotion.EaseOutStrong),
        label = "transport_toggle_tint"
    )

    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(bg)
            .echoPressable(scaleOnPress = 0.88f, hapticOnClick = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun NowPlayingScrubberSection(
    positionStateFlow: StateFlow<PositionState>,
    fallbackDurationMs: Long,
    isPlaying: Boolean,
    isScrubbing: Boolean,
    scrubProgress: Float,
    seekbarStyle: SeekbarStyle,
    seedKey: String,
    activeColor: Color,
    inactiveColor: Color,
    contentSecondary: Color,
    onScrubStart: (Float) -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: (Float, Long) -> Unit
) {
    val posState by positionStateFlow.collectAsState()
    val totalDuration = if (posState.durationMs > 0L) posState.durationMs else fallbackDurationMs
    val rawProgress = if (totalDuration > 0L) {
        (posState.currentPositionMs.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val displayProgress = (if (isScrubbing) scrubProgress else rawProgress).coerceIn(0f, 1f)

    when (seekbarStyle) {
        SeekbarStyle.WAVEFORM -> {
            WaveformSlider(
                progress = displayProgress,
                isPlaying = isPlaying,
                isScrubbing = isScrubbing,
                activeColor = activeColor,
                inactiveColor = inactiveColor,
                seedKey = seedKey,
                onScrubStart = onScrubStart,
                onScrubMove = onScrubMove,
                onScrubEnd = { p -> onScrubEnd(p, totalDuration) }
            )
        }
        SeekbarStyle.DEFAULT -> {
            Slider(
                value = displayProgress,
                onValueChange = { p ->
                    if (!isScrubbing) onScrubStart(p) else onScrubMove(p)
                },
                onValueChangeFinished = {
                    onScrubEnd(displayProgress, totalDuration)
                },
                colors = SliderDefaults.colors(
                    thumbColor = activeColor,
                    activeTrackColor = activeColor,
                    inactiveTrackColor = inactiveColor
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
        SeekbarStyle.WAVY -> {
            WavyAudioScrubber(
                progress = displayProgress,
                isPlaying = isPlaying,
                isScrubbing = isScrubbing,
                activeColor = activeColor,
                trackBgColor = inactiveColor,
                onScrubStart = onScrubStart,
                onScrubMove = onScrubMove,
                onScrubEnd = { p -> onScrubEnd(p, totalDuration) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    val currentDisplayMs = (displayProgress * totalDuration).toLong()
    val remainingMs = (totalDuration - currentDisplayMs).coerceAtLeast(0L)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = formatDuration(currentDisplayMs),
            color = contentSecondary,
            style = MaterialTheme.typography.labelMedium.tabularFigures()
        )
        Text(
            text = if (totalDuration > 0L) "-${formatDuration(remainingMs)}" else "0:00",
            color = contentSecondary,
            style = MaterialTheme.typography.labelMedium.tabularFigures()
        )
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", totalSec / 60L, totalSec % 60L)
}
