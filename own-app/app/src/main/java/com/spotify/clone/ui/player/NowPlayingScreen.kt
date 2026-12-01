package com.spotify.clone.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.designsystem.ArtworkColors
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAmbientBackground
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoHeartButton
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoMarqueeText
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.LocalIsDarkTheme
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.rememberAnimatedArtworkColors
import com.spotify.clone.core.designsystem.rememberEchoHaptics
import com.spotify.clone.core.designsystem.updateSystemBarsAppearance
import com.spotify.clone.core.download.TrackDownloadManager
import com.spotify.clone.core.lyrics.LyricsDoc
import com.spotify.clone.core.lyrics.LyricsOffsetStore
import com.spotify.clone.core.lyrics.LyricsRepository
import com.spotify.clone.core.model.LyricsResult
import com.spotify.clone.core.model.LyricsSyncType
import com.spotify.clone.core.model.PlaybackState
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.player.automix.AutoMixPreferences
import com.spotify.clone.core.player.dsp.DspPreferences
import com.spotify.clone.core.player.dsp.SignalPathInspector
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.core.social.jam.JamConnectionStatus
import com.spotify.clone.core.social.jam.JamRepository
import com.spotify.clone.ui.components.EqualizerBottomSheet
import com.spotify.clone.ui.components.PlaybackSpeedBottomSheet
import com.spotify.clone.ui.components.SleepTimerBottomSheet
import com.spotify.clone.ui.components.SongCreditsSheet
import com.spotify.clone.ui.components.TrackOptionsBottomSheet
import com.spotify.clone.ui.player.np.NpArtwork
import com.spotify.clone.ui.player.np.NpConnectSheet
import com.spotify.clone.ui.player.np.NpDock
import com.spotify.clone.ui.player.np.NpLyricsMenuSheet
import com.spotify.clone.ui.player.np.NpMoreSheet
import com.spotify.clone.ui.player.np.NpScrubber
import com.spotify.clone.ui.player.np.NpTitleBlock
import com.spotify.clone.ui.player.np.NpTransport
import kotlinx.coroutines.launch

private val MaxContentWidth = 540.dp
private val GrabberWidth = 36.dp
private val GrabberHeight = 5.dp
private const val GRABBER_ALPHA = 0.3f
private const val FADE_MS = 180
private const val DISMISS_FRICTION = 0.994f
private val NoLyrics = LyricsResult(LyricsSyncType.NONE, emptyList(), "")

private enum class NpSheet {
    Queue, Connect, More, TrackOptions, Sleep, Sound, Speed, Genre, Credits, SignalPath, LyricsMenu, Offset, Size
}

/**
 * Now Playing (spec 4.6). Always dark and tinted from the artwork. Lyrics fold into this screen: the
 * lyrics button swaps the artwork region for the lyrics list and compacts the header, while the scrubber,
 * transport and dock stay. Position is never read here: the scrubber and the lyrics read the extrapolating
 * clock in draw lambdas, so this tree recomposes only on discrete playback changes.
 */
@Composable
fun NowPlayingScreen(
    musicController: MusicController,
    onCollapse: () -> Unit,
    onViewArtist: ((String) -> Unit)? = null,
    onOpenJam: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val state by musicController.playbackState.collectAsState()
    val track = state.currentTrack ?: return
    val artColors = rememberAnimatedArtworkColors(track)
    val view = LocalView.current
    val hostIsDark = LocalIsDarkTheme.current
    DisposableEffect(view, hostIsDark) {
        updateSystemBarsAppearance(view, lightBars = !hostIsDark)
        onDispose { updateSystemBarsAppearance(view, lightBars = !hostIsDark) }
    }
    NowPlayingBody(musicController, state, track, artColors, onCollapse, onViewArtist, onOpenJam, modifier)
}

@Composable
private fun NowPlayingBody(
    controller: MusicController,
    state: PlaybackState,
    track: Track,
    artColors: ArtworkColors,
    onCollapse: () -> Unit,
    onViewArtist: ((String) -> Unit)?,
    onOpenJam: (() -> Unit)?,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val c = Echo.colors
    val haptics = rememberEchoHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    LaunchedEffect(Unit) {
        PlayerChromePreferences.init(context)
        AutoMixPreferences.init(context)
        DspPreferences.init(context)
    }
    val speed by controller.playbackSpeed.collectAsState()
    val canvasEnabled by PlayerChromePreferences.canvasEnabled.collectAsState()
    val canvasCellular by PlayerChromePreferences.canvasAllowCellular.collectAsState()
    val seekbarStyle by PlayerChromePreferences.seekbarStyle.collectAsState()
    val living by PlayerChromePreferences.livingBackground.collectAsState()
    val signal by SignalPathInspector.signalPath.collectAsState()
    val cast by controller.castPlayback.sessionState.collectAsState()
    val jamState by remember { JamRepository.getInstance(context) }.roomState.collectAsState()
    val jamActive = jamState.status == JamConnectionStatus.CONNECTED && jamState.roomCode.isNotBlank()
    val playbackControlsEnabled = !jamActive || jamState.canControlPlayback
    val globalOffset by SettingsManager.lyricsOffsetMs.collectAsState()
    val sizeTierName by SettingsManager.lyricsSizeTier.collectAsState()
    val downloaded by TrackDownloadManager.getInstance(context).downloadedTrackIds.collectAsState()
    val isDownloaded = track.id in downloaded

    var sheet by remember { mutableStateOf<NpSheet?>(null) }
    var shareIndex by remember { mutableStateOf<Int?>(null) }
    var lyricsOn by remember { mutableStateOf(false) }
    var showVideo by remember { mutableStateOf(false) }
    var videoAspect by remember(track.id) { mutableFloatStateOf(16f / 9f) }

    // Lyrics are resolved once per track id; retry if duration was 0ms initially.
    var doc by remember(track.id) { mutableStateOf(LyricsRepository.cachedDoc(track) ?: LyricsDoc.EMPTY) }
    LaunchedEffect(track.id, state.durationMs > 0L) {
        if (doc.isEmpty) {
            doc = LyricsRepository.getLyricsDoc(track, state.durationMs)
        }
    }
    val offsets = LyricsOffsetStore.shared()
    var lyricsOffset by remember(track.id) { mutableLongStateOf(offsets.offsetFor(track.id, globalOffset)) }

    val sheetOffsetY = remember { Animatable(0f) }
    val dismissPx = with(density) { (Echo.spacing.s10 * 2).toPx() }
    suspend fun settle(velocity: Float) {
        val projected = sheetOffsetY.value + EchoMotion.projectMomentum(velocity, DISMISS_FRICTION)
        if (projected > dismissPx) {
            haptics.perform(EchoHapticType.Light)
            onCollapse()
        } else {
            sheetOffsetY.animateTo(0f, EchoMotion.Momentum, initialVelocity = velocity)
        }
    }
    val dragState = rememberDraggableState { delta ->
        scope.launch { sheetOffsetY.snapTo((sheetOffsetY.value + delta).coerceAtLeast(0f)) }
    }
    val nested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (sheetOffsetY.value > 0f && available.y < 0f) {
                    val next = (sheetOffsetY.value + available.y).coerceAtLeast(0f)
                    val used = next - sheetOffsetY.value
                    scope.launch { sheetOffsetY.snapTo(next) }
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0f && source == NestedScrollSource.UserInput) {
                    scope.launch { sheetOffsetY.snapTo(sheetOffsetY.value + available.y) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (sheetOffsetY.value > 0f) {
                    settle(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer { translationY = sheetOffsetY.value }
            .nestedScroll(nested)
    ) {
        EchoAmbientBackground(
            artworkColors = artColors,
            isPlaying = state.isPlaying,
            artworkUrl = track.coverArtUrl,
            animated = living,
            modifier = Modifier.fillMaxSize(),
        )
        if (canvasEnabled && !lyricsOn && !showVideo) {
            CanvasVideoPlayer(
                track = track,
                isPlaying = state.isPlaying,
                dominantColor = artColors.dominant,
                allowOnCellular = canvasCellular,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Column(
            Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = MaxContentWidth)
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = Echo.spacing.space28),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .draggable(dragState, Orientation.Vertical, onDragStopped = { v -> scope.launch { settle(v) } })
                    .padding(vertical = Echo.spacing.s2),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(GrabberWidth, GrabberHeight)
                        .clip(Echo.shapes.pill)
                        .background(c.textPrimary.copy(alpha = GRABBER_ALPHA))
                )
            }

            if (jamActive && onOpenJam != null) {
                Row(
                    Modifier
                        .clip(Echo.shapes.pill)
                        .background(c.fill)
                        .echoPress(onClick = { onCollapse(); onOpenJam() })
                        .padding(horizontal = Echo.spacing.s3, vertical = Echo.spacing.s1),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s1),
                ) {
                    Icon(
                        Icons.Rounded.Group,
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(Echo.spacing.iconInline),
                    )
                    Text(
                        if (playbackControlsEnabled) {
                            "Live Jam · ${jamState.roomCode} · ${jamState.participants.size}"
                        } else {
                            "Live Jam · ${jamState.roomCode} · Host controls"
                        },
                        style = Echo.type.caption1,
                        color = c.textPrimary,
                        maxLines = 1,
                    )
                }
            }

            val reduced = com.spotify.clone.core.designsystem.LocalReducedMotion.current
            AnimatedContent(
                targetState = lyricsOn,
                transitionSpec = {
                    if (reduced) {
                        fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS))
                    } else {
                        val enterDir = if (targetState) 1 else -1
                        (fadeIn(tween(220)) + slideInVertically(EchoMotion.smooth()) { enterDir * it / 18 }) togetherWith
                            (fadeOut(tween(FADE_MS)) + slideOutVertically(tween(FADE_MS)) { -enterDir * it / 18 })
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "np_mode",
            ) { lyrics ->
                if (lyrics) {
                    Column(Modifier.fillMaxSize()) {
                        LyricsHeader(
                            track = track,
                            isPlaying = state.isPlaying,
                            onToggleFavorite = { controller.toggleFavorite(track) },
                            onMore = { sheet = NpSheet.LyricsMenu },
                        )
                        Spacer(Modifier.height(Echo.spacing.s3))
                        ModernLyricsView(
                            lyricsResult = NoLyrics,
                            currentPositionMs = 0L,
                            artworkColors = artColors,
                            track = track,
                            isPlaying = state.isPlaying,
                            positionStateFlow = controller.positionState,
                            onSeekTo = controller::seekTo,
                            doc = doc,
                            clock = controller.positionClock,
                            offsetMs = lyricsOffset,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        NpArtwork(
                            track = track,
                            controller = controller,
                            isPlaying = state.isPlaying,
                            playbackSpeed = speed,
                            showVideo = showVideo,
                            videoAspect = videoAspect,
                            onVideoAspect = { videoAspect = it },
                            onShowVideo = { showVideo = it },
                            ambientGlow = artColors.ambientGlow,
                            controlsEnabled = playbackControlsEnabled,
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = Echo.spacing.s2),
                        )
                        NpTitleBlock(
                            track = track,
                            isPlaying = state.isPlaying,
                            isDownloaded = isDownloaded,
                            compact = false,
                            onViewArtist = onViewArtist?.let { open -> { open(track.artistName) } },
                            onToggleFavorite = { controller.toggleFavorite(track) },
                            onMore = { sheet = NpSheet.TrackOptions },
                        )
                    }
                }
            }

            state.errorMessage?.let { message ->
                Row(
                    Modifier.fillMaxWidth().padding(top = Echo.spacing.s2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = c.danger, modifier = Modifier.size(Echo.spacing.iconInline))
                    Text(
                        message,
                        style = Echo.type.footnote,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = Echo.spacing.s2),
                    )
                    EchoButton("Retry", onClick = { controller.playTrack(track, state.queue) }, style = EchoButtonStyle.Plain, size = EchoButtonSize.Compact)
                }
            }

            NpScrubber(
                controller = controller,
                fallbackDurationMs = state.durationMs,
                isPlaying = state.isPlaying,
                style = seekbarStyle,
                seedKey = "${track.id}_${track.title}",
                qualityLabel = qualityLabel(signal.isLosslessPath, signal.sourceCodec, signal.sourceBitrateKbps),
                onQualityClick = { sheet = NpSheet.SignalPath },
                controlsEnabled = playbackControlsEnabled,
                modifier = Modifier.padding(top = Echo.spacing.s2),
            )
            NpTransport(
                isPlaying = state.isPlaying,
                isLoading = state.isLoading,
                shuffleMode = state.smartShuffleMode,
                repeatMode = state.repeatMode,
                onCycleShuffle = controller::cycleShuffleMode,
                onPrevious = controller::skipPrevious,
                onTogglePlay = controller::togglePlayPause,
                onNext = controller::skipNext,
                onRepeat = controller::toggleRepeat,
                controlsEnabled = playbackControlsEnabled,
            )
            NpDock(
                lyricsOn = lyricsOn,
                casting = cast.isConnected || jamActive,
                onLyrics = { lyricsOn = !lyricsOn; if (lyricsOn) showVideo = false },
                onDevices = { sheet = NpSheet.Connect },
                onQueue = { sheet = NpSheet.Queue },
                onMore = { sheet = NpSheet.More },
                modifier = Modifier.padding(bottom = Echo.spacing.s2),
            )
        }
    }

    val close = { sheet = null }
    when (sheet) {
        NpSheet.Queue -> EchoSheet(onDismiss = close, title = "Queue") {
            QueueSheetContent(playbackState = state, musicController = controller, onTrackClick = {}, modifier = Modifier.weight(1f, fill = false))
        }
        NpSheet.Connect -> NpConnectSheet(controller, onOpenJam = onOpenJam?.let { open -> { close(); open() } }, onDismiss = close)
        NpSheet.More -> NpMoreSheet(
            track = track,
            controller = controller,
            onSound = { sheet = NpSheet.Sound },
            onSleep = { sheet = NpSheet.Sleep },
            onSpeed = { sheet = NpSheet.Speed },
            onGenre = { sheet = NpSheet.Genre },
            onCredits = { sheet = NpSheet.Credits },
            onViewArtist = onViewArtist,
            onDismiss = close,
        )
        NpSheet.TrackOptions -> TrackOptionsBottomSheet(
            track = track,
            musicController = controller,
            onDismiss = close,
            onSleepTimerClick = { sheet = NpSheet.Sleep },
            onEqualizerClick = { sheet = NpSheet.Sound },
            onSpeedClick = { sheet = NpSheet.Speed },
            onGenreRadioClick = { sheet = NpSheet.Genre },
            onSongCreditsClick = { sheet = NpSheet.Credits },
            onViewArtist = onViewArtist,
        )
        NpSheet.Sleep -> SleepTimerBottomSheet(musicController = controller, onDismiss = close)
        NpSheet.Sound -> EqualizerBottomSheet(onDismiss = close)
        NpSheet.Speed -> PlaybackSpeedBottomSheet(musicController = controller, onDismiss = close)
        NpSheet.Genre -> GenrePickerBottomSheet(musicController = controller, onDismiss = close)
        NpSheet.Credits -> SongCreditsSheet(track = track, onDismiss = close)
        NpSheet.SignalPath -> SignalPathDialog(onDismiss = close)
        NpSheet.LyricsMenu -> NpLyricsMenuSheet(
            synced = doc.isSynced,
            onSize = { sheet = NpSheet.Size },
            onOffset = { sheet = NpSheet.Offset },
            onShare = {
                shareIndex = com.spotify.clone.core.lyrics.LyricsSyncEngine
                    .activeLineIndex(doc.startMs, controller.positionClock.positionMs() + lyricsOffset)
                    .coerceAtLeast(0)
            },
            onDismiss = close,
        )
        NpSheet.Offset -> LyricsOffsetDialog(
            currentOffsetMs = lyricsOffset,
            onOffsetChanged = { lyricsOffset = it; offsets.setOffset(track.id, it) },
            onDismiss = close,
            onUseDefault = if (offsets.hasOffset(track.id)) {
                {
                    offsets.clearOffset(track.id)
                    lyricsOffset = offsets.offsetFor(track.id, globalOffset)
                }
            } else null,
        )
        NpSheet.Size -> LyricsSizeDialog(
            currentSizeTier = LyricsSizeTier.entries.find { it.name == sizeTierName } ?: LyricsSizeTier.STANDARD,
            onSizeSelected = { SettingsManager.setLyricsSizeTier(it.name) },
            onDismiss = close,
        )
        null -> Unit
    }

    shareIndex?.let { start ->
        ShareLyricsDialog(
            track = track,
            lines = doc.text.asList(),
            activeLineIndex = start,
            artworkColors = artColors,
            onDismiss = { shareIndex = null },
        )
    }
}

private fun qualityLabel(lossless: Boolean, codec: String, kbps: Int): String = when {
    lossless -> "Lossless"
    codec.contains("MP4A", ignoreCase = true) -> if (kbps > 0) "AAC ${kbps}k" else "AAC"
    kbps > 0 -> "$codec ${kbps}k"
    else -> codec
}

/** Compact header of lyrics mode: small art, title and artist, favourite, lyrics options. */
@Composable
private fun LyricsHeader(
    track: Track,
    isPlaying: Boolean,
    onToggleFavorite: () -> Unit,
    onMore: () -> Unit,
) {
    val c = Echo.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        EchoArtworkImage(
            imageUrl = track.coverArtUrl,
            contentDescription = track.albumName,
            seedKey = "${track.title}_${track.artistName}",
            iconSize = Echo.spacing.iconDefault,
            modifier = Modifier.size(Echo.spacing.artRowLarge).clip(Echo.shapes.thumb),
        )
        Column(Modifier.weight(1f).padding(horizontal = Echo.spacing.s3)) {
            EchoMarqueeText(track.title, c.textPrimary, style = Echo.type.headline, enabled = isPlaying, modifier = Modifier.semantics { heading() })
            EchoMarqueeText(track.artistName, c.textSecondary, style = Echo.type.subhead, enabled = isPlaying)
        }
        EchoHeartButton(isFavorite = track.isFavorite, onToggle = onToggleFavorite, iconSize = Echo.spacing.iconTransportSecondary)
        EchoIconButton(Icons.Rounded.MoreHoriz, "Lyrics options", onMore, style = EchoIconButtonStyle.Tinted)
    }
}
