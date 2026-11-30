package com.spotify.clone.ui.recognition

import android.Manifest
import android.app.Activity
import android.content.Context
import android.media.projection.MediaProjectionManager
import android.os.Build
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spotify.clone.R
import com.spotify.clone.core.data.recognition.MusicRecognitionService
import com.spotify.clone.core.data.recognition.RecognitionAudioSource
import com.spotify.clone.core.data.recognition.RecognitionState
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoActionPair
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.model.Track

private val CircleSize = 160.dp
private val RingWidth = 2.dp
private val MicGlyph = 56.dp
private const val RING_PERIOD_MS = 2200
private const val RING_START_SCALE = 0.92f
private const val RING_END_SCALE = 1.62f
private const val RING_START_ALPHA = 0.45f

@Composable
fun RecognitionScreen(
    onBack: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val c = Echo.colors
    val reduced = LocalReducedMotion.current
    val service = remember { MusicRecognitionService(context) }
    val state by service.state.collectAsState()
    val pendingCount by service.pendingCount.collectAsState()
    val history by service.history.collectAsState()
    var headphonesConnected by remember { mutableStateOf(service.isHeadphoneConnected()) }
    var externalAudioActive by remember { mutableStateOf(service.isExternalMusicPlaying()) }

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
            service.startInternalPlaybackCapture(result.resultCode, data)
        } else if (service.hasMicrophonePermission()) {
            service.startListening()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Start listening automatically when opened with permission already granted, matching Shazam UX.
    LaunchedEffect(Unit) {
        if (service.hasMicrophonePermission() && state is RecognitionState.Idle) {
            service.startListening()
        }
    }

    DisposableEffect(Unit) { onDispose { service.cancel() } }

    val isListening = state is RecognitionState.Listening || state is RecognitionState.Matching
    fun listenMic() {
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

    val ring by rememberInfiniteTransition(label = "echo_ring").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(RING_PERIOD_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "echo_ring_t"
    )
    val liveAmp = (state as? RecognitionState.Listening)?.amplitude ?: 0f
    val buttonPulse by animateFloatAsState(
        targetValue = if (isListening && !reduced) 1f + liveAmp * 0.10f else 1f,
        animationSpec = tween(durationMillis = 90),
        label = "button_amp_pulse"
    )

    Box(modifier.fillMaxSize().background(c.bg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(top = Echo.insets.navBarHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Echo.spacing.screenMargin, vertical = Echo.spacing.s5),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (history.isNotEmpty() && state !is RecognitionState.Matched) {
                Arrangement.Top
            } else {
                Arrangement.Center
            }
        ) {
            if (history.isNotEmpty() && state !is RecognitionState.Matched) {
                Spacer(Modifier.height(Echo.spacing.s4))
            }

            when (val current = state) {
                is RecognitionState.Matched -> Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)
                ) {
                    Text("Found it", style = Echo.type.title2, color = c.textPrimary)
                    val subtitleParts = buildList {
                        add(current.track.artistName.ifBlank { "Unknown Artist" })
                        current.album?.takeIf { it.isNotBlank() }?.let { add(it) }
                        current.track.releaseYear.takeIf { it.isNotBlank() }?.let { add(it) }
                        add("${(current.confidence * 100).toInt()}% match")
                    }.joinToString(" · ")
                    EchoRow(
                        leading = {
                            EchoArtworkImage(
                                imageUrl = current.track.coverArtUrl,
                                contentDescription = null,
                                seedKey = "${current.track.title}_${current.track.artistName}",
                                modifier = Modifier.size(Echo.spacing.artRowLarge).clip(Echo.shapes.art)
                            )
                        },
                        title = current.track.title,
                        subtitle = subtitleParts,
                        showSeparator = false,
                        onClick = { onPlayTrack(current.track) }
                    )
                    Text(
                        text = if (current.isPlayableStreamReady) {
                            current.source
                        } else {
                            "${current.source} · Fetching stream…"
                        },
                        style = Echo.type.caption1,
                        color = c.textTertiary
                    )
                    EchoActionPair(
                        EchoAction(stringResource(R.string.action_play), { onPlayTrack(current.track) }, Icons.Filled.PlayArrow),
                        EchoAction(stringResource(R.string.recognition_try_again), { listenMic() }, Icons.Filled.Refresh)
                    )
                }

                else -> {
                    Box(Modifier.size(CircleSize), contentAlignment = Alignment.Center) {
                        if (isListening) {
                            for (phaseOffset in listOf(0f, 0.5f)) {
                                Box(
                                    Modifier
                                        .size(CircleSize)
                                        .graphicsLayer {
                                            val t = if (reduced) 0.5f else (ring + phaseOffset) % 1f
                                            val ampBoost = if (reduced) 0f else liveAmp * 0.14f
                                            val s = RING_START_SCALE + ampBoost + (RING_END_SCALE - RING_START_SCALE) * t
                                            scaleX = s
                                            scaleY = s
                                            alpha = RING_START_ALPHA * (1f - t)
                                        }
                                        .border(RingWidth, c.accent, CircleShape)
                                )
                            }
                        }
                        Box(
                            Modifier
                                .size(CircleSize)
                                .graphicsLayer {
                                    scaleX = buttonPulse
                                    scaleY = buttonPulse
                                }
                                .echoPress(role = Role.Button) { if (isListening) service.cancel() else listenMic() }
                                .clip(CircleShape)
                                .background(c.accent),
                            contentAlignment = Alignment.Center
                        ) {
                            if (current is RecognitionState.Listening) {
                                SpectrumVisualizer(bands = current.spectrum, barColor = c.onAccent)
                            } else {
                                Icon(
                                    Icons.Filled.Mic,
                                    contentDescription = stringResource(R.string.recognition_title),
                                    tint = c.onAccent,
                                    modifier = Modifier.size(MicGlyph)
                                )
                            }
                        }
                    }

                    Text(
                        when (current) {
                            RecognitionState.Idle -> stringResource(R.string.recognition_tap_to_listen)
                            is RecognitionState.Listening -> {
                                if (current.attemptCount > 0) {
                                    "Listening… ${current.elapsedSeconds}s · Pass ${current.attemptCount}"
                                } else {
                                    stringResource(R.string.recognition_listening_seconds, current.elapsedSeconds)
                                }
                            }
                            is RecognitionState.Matching -> "Identifying track (pass ${current.attemptCount})…"
                            RecognitionState.NoMatch -> stringResource(R.string.recognition_no_match)
                            is RecognitionState.Error -> current.message
                            is RecognitionState.Matched -> ""
                        },
                        style = Echo.type.title2,
                        color = c.textPrimary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = Echo.spacing.s7)
                    )
                    Text(
                        when (current) {
                            RecognitionState.Idle -> "Fast progressive Shazam fingerprinting with noise & silence filtering."
                            is RecognitionState.Listening -> current.stageHint ?: when (current.audioSource) {
                                RecognitionAudioSource.INTERNAL -> "Capturing internal device playback audio..."
                                RecognitionAudioSource.HEADPHONES -> "Listening via mic — or switch to Device Audio below."
                                RecognitionAudioSource.MICROPHONE -> "Listening closely and matching progressively..."
                            }
                            is RecognitionState.Matching -> "Refining acoustic fingerprint match..."
                            RecognitionState.NoMatch -> "Move closer to the speaker, or tap Listen to Device Audio for in-phone playback."
                            is RecognitionState.Error -> if (current.isPermissionError) {
                                "Grant microphone permission in Settings to listen."
                            } else if (current.savedOffline) {
                                "Your captured audio signature is saved locally."
                            } else {
                                "Check connection and try listening again."
                            }
                            is RecognitionState.Matched -> ""
                        },
                        style = Echo.type.subhead,
                        color = c.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = Echo.spacing.s1).padding(horizontal = Echo.spacing.s6)
                    )

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        (current !is RecognitionState.Listening || current.audioSource != RecognitionAudioSource.INTERNAL)
                    ) {
                        Spacer(Modifier.height(Echo.spacing.s5))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(c.surfaceRaised)
                                .echoPress(role = Role.Button) { listenInternalAudio() }
                                .padding(horizontal = Echo.spacing.s4, vertical = Echo.spacing.s2),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Filled.Headphones,
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(Echo.spacing.s2))
                            Text(
                                text = if (headphonesConnected || externalAudioActive) {
                                    "Switch to Device Audio"
                                } else {
                                    "Listen to Device Audio"
                                },
                                style = Echo.type.caption1,
                                color = c.textPrimary
                            )
                        }
                    }

                    if (!isListening && pendingCount > 0) {
                        Spacer(Modifier.height(Echo.spacing.s3))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(c.surfaceRaised)
                                .echoPress(role = Role.Button) { service.retryPendingTags() }
                                .padding(horizontal = Echo.spacing.s4, vertical = Echo.spacing.s2),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Filled.CloudUpload,
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(Echo.spacing.s2))
                            Text(
                                text = "Retry offline clip ($pendingCount)",
                                style = Echo.type.caption1,
                                color = c.textPrimary
                            )
                        }
                    }

                    if (!isListening && history.isNotEmpty()) {
                        Spacer(Modifier.height(Echo.spacing.s7))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Recent matches", style = Echo.type.headline, color = c.textPrimary)
                            Text(
                                text = "Clear",
                                style = Echo.type.caption1,
                                color = c.textTertiary,
                                modifier = Modifier.echoPress(role = Role.Button) { service.clearHistory() }
                            )
                        }
                        Spacer(Modifier.height(Echo.spacing.s2))
                        history.take(8).forEachIndexed { idx, item ->
                            val track = item.toTrack()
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
                                    if (item.album.isNotBlank()) add(item.album)
                                }.joinToString(" · "),
                                showSeparator = idx < minOf(history.size, 8) - 1,
                                onClick = { onPlayTrack(track) }
                            )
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
    barColor: androidx.compose.ui.graphics.Color
) {
    val safeBands = if (bands.size >= 4) bands.take(4) else listOf(0.25f, 0.5f, 0.4f, 0.25f)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 42.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        safeBands.forEachIndexed { idx, level ->
            val heightDp by animateFloatAsState(
                targetValue = 14f + level.coerceIn(0f, 1f) * 38f,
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
