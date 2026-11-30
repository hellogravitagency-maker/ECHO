package com.spotify.clone.ui.recognition

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
private const val RING_PERIOD_MS = 2400
private const val RING_START_SCALE = 0.9f
private const val RING_END_SCALE = 1.5f
private const val RING_START_ALPHA = 0.4f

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

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) service.startListening() }

    DisposableEffect(Unit) { onDispose { service.cancel() } }

    val isListening = state is RecognitionState.Listening || state is RecognitionState.Matching
    fun listen() {
        if (service.hasMicrophonePermission()) service.startListening() else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    // One echo ring: expands and fades out every 2.4 s. Static when reduced motion.
    val ring by rememberInfiniteTransition(label = "echo_ring").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(RING_PERIOD_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "echo_ring_t",
    )

    Box(modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.fillMaxSize().padding(horizontal = Echo.spacing.screenMargin).statusBarsPadding().padding(top = Echo.insets.navBarHeight), contentAlignment = Alignment.Center) {
            when (val current = state) {
                is RecognitionState.Matched -> Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
                    Text("Found it", style = Echo.type.title2, color = c.textPrimary)
                    EchoRow(
                        leading = {
                            EchoArtworkImage(
                                imageUrl = current.track.coverArtUrl,
                                contentDescription = null,
                                seedKey = "${current.track.title}_${current.track.artistName}",
                                modifier = Modifier.size(Echo.spacing.artRowLarge).clip(Echo.shapes.art),
                            )
                        },
                        title = current.track.title,
                        subtitle = "${current.track.artistName} · ${(current.confidence * 100).toInt()}% match",
                        showSeparator = false,
                        onClick = { onPlayTrack(current.track) },
                    )
                    EchoActionPair(
                        EchoAction(stringResource(R.string.action_play), { onPlayTrack(current.track) }, Icons.Filled.PlayArrow),
                        EchoAction(stringResource(R.string.recognition_try_again), { listen() }, Icons.Filled.Refresh),
                    )
                }

                else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(CircleSize), contentAlignment = Alignment.Center) {
                        if (isListening) {
                            Box(
                                Modifier
                                    .size(CircleSize)
                                    .graphicsLayer {
                                        val t = if (reduced) 0.5f else ring
                                        val s = RING_START_SCALE + (RING_END_SCALE - RING_START_SCALE) * t
                                        scaleX = s
                                        scaleY = s
                                        alpha = RING_START_ALPHA * (1f - t)
                                    }
                                    .border(RingWidth, c.accent, CircleShape)
                            )
                        }
                        Box(
                            Modifier
                                .size(CircleSize)
                                .echoPress(role = Role.Button) { if (isListening) service.cancel() else listen() }
                                .clip(CircleShape)
                                .background(c.accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (isListening) Icons.Filled.GraphicEq else Icons.Filled.Mic,
                                contentDescription = stringResource(R.string.recognition_title),
                                tint = c.onAccent,
                                modifier = Modifier.size(MicGlyph)
                            )
                        }
                    }

                    Text(
                        when (current) {
                            RecognitionState.Idle -> stringResource(R.string.recognition_tap_to_listen)
                            is RecognitionState.Listening -> stringResource(R.string.recognition_listening_seconds, current.elapsedSeconds)
                            RecognitionState.Matching -> stringResource(R.string.recognition_identifying)
                            RecognitionState.NoMatch -> stringResource(R.string.recognition_no_match)
                            is RecognitionState.Error -> current.message
                            is RecognitionState.Matched -> ""
                        },
                        style = Echo.type.title2,
                        color = c.textPrimary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = Echo.spacing.s7),
                    )
                    Text(
                        when (current) {
                            RecognitionState.Idle -> "Play music aloud near your phone and tap the mic."
                            is RecognitionState.Listening -> "Listening to the music playing nearby..."
                            RecognitionState.Matching -> "Checking for a song match..."
                            RecognitionState.NoMatch -> "Move a bit closer to the speaker and try again."
                            is RecognitionState.Error -> "Check microphone permission in Settings to listen."
                            is RecognitionState.Matched -> ""
                        },
                        style = Echo.type.subhead,
                        color = c.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = Echo.spacing.s1).padding(horizontal = Echo.spacing.s6),
                    )
                }
            }
        }

        EchoNavBar(title = stringResource(R.string.recognition_title), onBack = onBack, progress = { 1f })
    }
}
