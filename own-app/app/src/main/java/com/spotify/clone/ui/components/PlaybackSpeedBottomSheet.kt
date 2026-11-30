package com.spotify.clone.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.player.MusicController
import kotlin.math.abs

private val SPEEDS = listOf(0.5f, 0.8f, 1.0f, 1.2f, 1.5f, 1.8f, 2.0f)

@Composable
fun PlaybackSpeedBottomSheet(
    musicController: MusicController,
    onDismiss: () -> Unit
) {
    val currentSpeed by musicController.playbackSpeed.collectAsState()

    EchoSheet(onDismiss = onDismiss, title = "Playback Speed") {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            EchoGroupSection(footer = "Adjust tempo for podcasts or music") {
                SPEEDS.forEach { speed ->
                    val isSelected = abs(currentSpeed - speed) < 0.05f
                    row(
                        title = if (speed == 1.0f) "1.0x (Normal)" else "${speed}x",
                        onClick = {
                            musicController.setPlaybackSpeed(speed)
                            onDismiss()
                        },
                        trailing = if (isSelected) {
                            { Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Echo.colors.accent) }
                        } else null,
                    )
                }
            }
        }
    }
}
