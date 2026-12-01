package com.spotify.clone.ui.recognition

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.spotify.clone.R
import com.spotify.clone.core.data.recognition.IdentifiedSongPopupManager
import com.spotify.clone.core.data.recognition.MusicRecognitionService
import com.spotify.clone.core.data.recognition.RecognitionAudioSource
import com.spotify.clone.core.data.recognition.RecognitionState
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.eyebrow
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance

private val CircleSize = 168.dp
private val RingWidth = 2.dp
private val MicGlyph = 56.dp
private const val RING_PERIOD_MS = 2200
private const val RING_START_SCALE = 0.92f
private const val RING_END_SCALE = 1.66f
private const val RING_START_ALPHA = 0.45f

private enum class CaptureInputMode(val label: String) {
    MICROPHONE("Microphone"),
    DEVICE_AUDIO("Device Audio")
}

@Composable
fun RecognitionScreen(
    onBack: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val c = Echo.colors
    val reduced = LocalReducedMotion.current
    val service = remember { MusicRecognitionService.getInstance(context) }
    val musicController = remember { MusicController.getInstance(context) }
    val state by service.state.collectAsState()
    val pendingCount by service.pendingCount.collectAsState()
    val history by service.history.collectAsState()

    var headphonesConnected by remember { mutableStateOf(service.isHeadphoneConnected()) }
    var externalAudioActive by remember { mutableStateOf(service.isExternalMusicPlaying()) }
    var canOverlay by remember { mutableStateOf(IdentifiedSongPopupManager.canDrawOverlays(context)) }
    var selectedMode by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                (service.state.value as? RecognitionState.Listening)?.audioSource == RecognitionAudioSource.INTERNAL
            ) {
                CaptureInputMode.DEVICE_AUDIO
            } else {
                CaptureInputMode.MICROPHONE
            }
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowCanOverlay = IdentifiedSongPopupManager.canDrawOverlays(context)
                if (!canOverlay && nowCanOverlay) {
                    IdentifiedSongPopupManager.setPopupOverAppsEnabled(context, true)
                }
                canOverlay = nowCanOverlay
                headphonesConnected = service.isHeadphoneConnected()
                externalAudioActive = service.isExternalMusicPlaying()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) service.startListening()
    }

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            selectedMode = CaptureInputMode.DEVICE_AUDIO
            service.startInternalPlaybackCapture(result.resultCode, data)
        } else {
            selectedMode = CaptureInputMode.MICROPHONE
            Toast.makeText(context, "Device audio capture cancelled", Toast.LENGTH_SHORT).show()
        }
    }

    // Auto-start listening on open when idle and permitted, matching Shazam UX.
    LaunchedEffect(Unit) {
        if (service.hasMicrophonePermission() && state is RecognitionState.Idle) {
            service.startListening()
        }
    }

    // Keep internal device audio capture alive if user switches to another app for cross-app identification.
    DisposableEffect(Unit) {
        onDispose {
            val cur = service.state.value
            val isInternalActive = (cur as? RecognitionState.Listening)?.audioSource == RecognitionAudioSource.INTERNAL ||
                (cur as? RecognitionState.Matching)?.audioSource == RecognitionAudioSource.INTERNAL
            if (!isInternalActive) {
                service.cancel()
            }
        }
    }

    val isListening = state is RecognitionState.Listening || state is RecognitionState.Matching

    fun listenMic() {
        selectedMode = CaptureInputMode.MICROPHONE
        headphonesConnected = service.isHeadphoneConnected()
        externalAudioActive = service.isExternalMusicPlaying()
        if (service.hasMicrophonePermission()) {
            service.startListening()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun listenInternalAudio() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            if (mgr != null) {
                projectionLauncher.launch(mgr.createScreenCaptureIntent())
                return
            }
        }
        listenMic()
    }

    val ring = if (isListening && !reduced) {
        val animated by rememberInfiniteTransition(label = "echo_ring").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(RING_PERIOD_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "echo_ring_t"
        )
        animated
    } else {
        0f
    }
    val liveAmp = (state as? RecognitionState.Listening)?.amplitude ?: 0f
    val buttonPulse by animateFloatAsState(
        targetValue = if (isListening && !reduced) 1f + liveAmp * 0.11f else 1f,
        animationSpec = tween(durationMillis = 90),
        label = "button_amp_pulse"
    )

    val miniPlayerClearance = LocalMiniPlayerScrollClearance.current
    Box(modifier.fillMaxSize().background(c.bg)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(top = Echo.insets.navBarHeight)
        ) {
            val minBodyHeight = (maxHeight - Echo.spacing.s4 * 2 - miniPlayerClearance).coerceAtLeast(0.dp)
            val centerVertically = isListening || history.isEmpty()

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = Echo.spacing.screenMargin,
                        end = Echo.spacing.screenMargin,
                        top = Echo.spacing.s4,
                        bottom = Echo.spacing.s4 + miniPlayerClearance
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxWidth()
                        .heightIn(min = minBodyHeight),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = if (centerVertically) {
                        Arrangement.spacedBy(Echo.spacing.s6, Alignment.CenterVertically)
                    } else {
                        Arrangement.spacedBy(Echo.spacing.s5)
                    }
                ) {
                    // Main centered recognition stage
                    when (val current = state) {
                        is RecognitionState.Matched -> Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(Echo.shapes.card)
                                .background(c.surface)
                                .border(Echo.spacing.hairline, c.separator, Echo.shapes.card)
                                .padding(Echo.spacing.s5),
                            verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "MATCHED · ${(current.confidence * 100).toInt()}%",
                                style = Echo.type.caption1.eyebrow(),
                                color = c.textSecondary,
                            )

                            EchoArtworkImage(
                                imageUrl = current.track.coverArtUrl,
                                contentDescription = current.track.title,
                                seedKey = "${current.track.title}_${current.track.artistName}",
                                iconSize = Echo.spacing.s10,
                                modifier = Modifier
                                    .size(180.dp)
                                    .shadow(16.dp, Echo.shapes.art, clip = false, ambientColor = Color.Black.copy(alpha = 0.22f))
                                    .clip(Echo.shapes.art)
                            )

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = current.track.title,
                                    style = Echo.type.title2,
                                    color = c.textPrimary,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildList {
                                        add(current.track.artistName.ifBlank { "Unknown Artist" })
                                        current.album?.takeIf { it.isNotBlank() }?.let { add(it) }
                                        current.track.releaseYear.takeIf { it.isNotBlank() }?.let { add(it) }
                                    }.joinToString(" · "),
                                    style = Echo.type.subhead,
                                    color = c.textSecondary,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            EchoButton(
                                text = stringResource(R.string.action_play),
                                onClick = { onPlayTrack(current.track) },
                                leadingIcon = Icons.Filled.PlayArrow,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s4, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                EchoIconButton(
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    contentDescription = "Add to queue",
                                    onClick = {
                                        musicController.addToQueue(current.track)
                                        Toast.makeText(context, "Added ${current.track.title} to queue", Toast.LENGTH_SHORT).show()
                                    },
                                    style = EchoIconButtonStyle.Tinted,
                                )
                                EchoIconButton(
                                    icon = Icons.Rounded.Share,
                                    contentDescription = "Share song",
                                    onClick = {
                                        val text = "${current.track.title} by ${current.track.artistName}" +
                                            (current.shazamUrl?.let { "\n$it" } ?: "")
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, text)
                                        }
                                        runCatching {
                                            context.startActivity(Intent.createChooser(share, "Share Song"))
                                        }
                                    },
                                    style = EchoIconButtonStyle.Tinted,
                                )
                                EchoIconButton(
                                    icon = Icons.Filled.Refresh,
                                    contentDescription = stringResource(R.string.recognition_try_again),
                                    onClick = {
                                        if (selectedMode == CaptureInputMode.DEVICE_AUDIO) listenInternalAudio() else listenMic()
                                    },
                                    style = EchoIconButtonStyle.Tinted,
                                )
                            }
                        }

                        else -> Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Echo.spacing.s3),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
                        ) {
                            Box(Modifier.size(CircleSize + 24.dp), contentAlignment = Alignment.Center) {
                                if (isListening) {
                                    for (phaseOffset in listOf(0f, 0.33f, 0.66f)) {
                                        Box(
                                            Modifier
                                                .size(CircleSize)
                                                .graphicsLayer {
                                                    val t = if (reduced) 0.5f else (ring + phaseOffset) % 1f
                                                    val ampBoost = if (reduced) 0f else liveAmp * 0.16f
                                                    val s = RING_START_SCALE + ampBoost + (RING_END_SCALE - RING_START_SCALE) * t
                                                    scaleX = s
                                                    scaleY = s
                                                    alpha = RING_START_ALPHA * (1f - t)
                                                }
                                                .border(RingWidth, c.accent, CircleShape)
                                        )
                                    }
                                } else {
                                    Box(
                                        Modifier
                                            .size(CircleSize + 20.dp)
                                            .border(Echo.spacing.hairline, c.separator, CircleShape)
                                    )
                                }
                                Box(
                                    Modifier
                                        .size(CircleSize)
                                        .graphicsLayer {
                                            scaleX = buttonPulse
                                            scaleY = buttonPulse
                                        }
                                        .echoPress(haptic = EchoHapticType.Light, role = Role.Button) {
                                            if (isListening) service.cancel()
                                            else if (selectedMode == CaptureInputMode.DEVICE_AUDIO) listenInternalAudio()
                                            else listenMic()
                                        }
                                        .clip(CircleShape)
                                        .background(c.accent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (current is RecognitionState.Listening) {
                                        SpectrumVisualizer(bands = current.spectrum, barColor = c.onAccent)
                                    } else {
                                        Icon(
                                            if (selectedMode == CaptureInputMode.DEVICE_AUDIO) Icons.Filled.Headphones else Icons.Filled.Mic,
                                            contentDescription = stringResource(R.string.recognition_title),
                                            tint = c.onAccent,
                                            modifier = Modifier.size(MicGlyph)
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(Echo.spacing.s2))

                            Text(
                                when (current) {
                                    RecognitionState.Idle -> stringResource(R.string.recognition_tap_to_listen)
                                    is RecognitionState.Listening -> stringResource(R.string.recognition_listening_seconds, current.elapsedSeconds)
                                    is RecognitionState.Matching -> "Identifying song…"
                                    RecognitionState.NoMatch -> stringResource(R.string.recognition_no_match)
                                    is RecognitionState.Error -> current.message
                                    is RecognitionState.Matched -> ""
                                },
                                style = Echo.type.title2,
                                color = c.textPrimary,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                when (current) {
                                    RecognitionState.Idle -> if ((headphonesConnected || externalAudioActive) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        "Tap Device Audio to identify songs playing in your phone."
                                    } else {
                                        "Listen for music nearby or inside any app."
                                    }
                                    is RecognitionState.Listening -> current.stageHint ?: when (current.audioSource) {
                                        RecognitionAudioSource.INTERNAL -> "Capturing device audio — you can switch apps."
                                        RecognitionAudioSource.HEADPHONES -> "Headphones detected — switch to Device Audio."
                                        RecognitionAudioSource.MICROPHONE -> "Listening for music…"
                                    }
                                    is RecognitionState.Matching -> "Matching track details…"
                                    RecognitionState.NoMatch -> "Move closer or switch to Device Audio."
                                    is RecognitionState.Error -> if (current.isPermissionError) {
                                        "Grant microphone access in Settings to listen."
                                    } else if (current.savedOffline) {
                                        "Saved locally for offline retry."
                                    } else {
                                        "Check connection and try again."
                                    }
                                    is RecognitionState.Matched -> ""
                                },
                                style = Echo.type.subhead,
                                color = c.textSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = Echo.spacing.s3)
                            )

                            Spacer(Modifier.height(Echo.spacing.s1))

                            // Centered control icons right below status
                            if (isListening) {
                                EchoButton(
                                    text = "Stop",
                                    onClick = { service.cancel() },
                                    leadingIcon = Icons.Rounded.Stop,
                                    style = EchoButtonStyle.Tinted,
                                    size = EchoButtonSize.Compact,
                                )
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s3, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    EchoButton(
                                        text = CaptureInputMode.MICROPHONE.label,
                                        onClick = { listenMic() },
                                        leadingIcon = Icons.Filled.Mic,
                                        style = if (selectedMode == CaptureInputMode.MICROPHONE) EchoButtonStyle.Filled else EchoButtonStyle.Tinted,
                                        size = EchoButtonSize.Compact,
                                    )
                                    EchoButton(
                                        text = CaptureInputMode.DEVICE_AUDIO.label,
                                        onClick = { listenInternalAudio() },
                                        leadingIcon = Icons.Filled.Headphones,
                                        style = if (selectedMode == CaptureInputMode.DEVICE_AUDIO) EchoButtonStyle.Filled else EchoButtonStyle.Tinted,
                                        size = EchoButtonSize.Compact,
                                    )
                                }
                            }
                        }
                    }

                    // Conditional overlay permission prompt (removed completely once granted)
                    if (!canOverlay) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(Echo.shapes.card)
                                .background(c.surface)
                                .border(Echo.spacing.hairline, c.separator, Echo.shapes.card)
                                .padding(horizontal = Echo.spacing.s4, vertical = Echo.spacing.s3),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(c.fill),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = null,
                                    tint = c.textPrimary,
                                    modifier = Modifier.size(Echo.spacing.iconInline)
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Floating song popup",
                                    style = Echo.type.subhead,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Show matches over other apps",
                                    style = Echo.type.caption1,
                                    color = c.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            EchoButton(
                                text = "Allow",
                                onClick = {
                                    runCatching {
                                        context.startActivity(IdentifiedSongPopupManager.buildOverlayPermissionIntent(context))
                                    }
                                },
                                style = EchoButtonStyle.Tinted,
                                size = EchoButtonSize.Compact,
                            )
                        }
                    }

                    if (!isListening && pendingCount > 0) {
                        EchoButton(
                            text = "Retry offline clip ($pendingCount)",
                            onClick = { service.retryPendingTags() },
                            leadingIcon = Icons.Filled.CloudUpload,
                            style = EchoButtonStyle.Tinted,
                            size = EchoButtonSize.Compact,
                        )
                    }

                    // Recent matches history
                    if (!isListening && history.isNotEmpty()) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("RECENT", style = Echo.type.footnote.eyebrow(), color = c.textSecondary)
                                Text(
                                    text = "Clear",
                                    style = Echo.type.footnote,
                                    color = c.textSecondary,
                                    modifier = Modifier.echoPress(role = Role.Button) { service.clearHistory() }
                                )
                            }
                            EchoGroupSection {
                                val recent = history.take(8)
                                recent.forEachIndexed { idx, item ->
                                    val track = item.toTrack()
                                    custom {
                                        EchoRow(
                                            leading = {
                                                EchoArtworkImage(
                                                    imageUrl = item.coverUrl,
                                                    contentDescription = null,
                                                    seedKey = "${item.title}_${item.artist}",
                                                    modifier = Modifier.size(Echo.spacing.artRow).clip(Echo.shapes.art)
                                                )
                                            },
                                            title = item.title,
                                            subtitle = buildList {
                                                add(item.artist)
                                                add("${(item.confidence * 100).toInt()}%")
                                            }.joinToString(" · "),
                                            trailing = {
                                                EchoIconButton(
                                                    icon = Icons.Filled.PlayArrow,
                                                    contentDescription = "Play ${item.title}",
                                                    onClick = { onPlayTrack(track) },
                                                    style = EchoIconButtonStyle.Tinted,
                                                )
                                            },
                                            showSeparator = idx < recent.lastIndex,
                                            onClick = { onPlayTrack(track) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        EchoNavBar(title = stringResource(R.string.recognition_title), onBack = onBack, progress = { 1f })
    }
}

@Composable
private fun SpectrumVisualizer(
    bands: List<Float>,
    barColor: Color
) {
    val safeBands = if (bands.size >= 4) bands.take(4) else listOf(0.25f, 0.5f, 0.4f, 0.25f)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 42.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        safeBands.forEachIndexed { idx, level ->
            val heightDp by animateFloatAsState(
                targetValue = 14f + level.coerceIn(0f, 1f) * 40f,
                animationSpec = tween(durationMillis = 70),
                label = "spec_bar_$idx"
            )
            Box(
                Modifier
                    .width(9.dp)
                    .height(heightDp.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(barColor.copy(alpha = 0.94f))
            )
        }
    }
}
