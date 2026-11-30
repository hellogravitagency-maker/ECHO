package com.spotify.clone.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.player.MusicController
import java.util.Locale

private val TIMER_MINUTES = listOf(5, 10, 15, 30, 45, 60)

@Composable
fun SleepTimerBottomSheet(
    musicController: MusicController,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val remainingSeconds by musicController.sleepTimerRemainingSeconds.collectAsState()

    fun set(message: String, apply: () -> Unit) {
        apply()
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        onDismiss()
    }

    EchoSheet(onDismiss = onDismiss, title = "Sleep Timer") {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
            EchoGroupSection(
                footer = remainingSeconds?.let {
                    "Music pauses in ${String.format(Locale.US, "%02d:%02d", it / 60, it % 60)}"
                } ?: "Automatically pause playback"
            ) {
                row(title = "End of current song", onClick = {
                    set("Sleep timer set for end of song") { musicController.setSleepTimerEndOfTrack() }
                })
                TIMER_MINUTES.forEach { minutes ->
                    row(title = "$minutes minutes", onClick = {
                        set("Sleep timer set for $minutes minutes") { musicController.setSleepTimer(minutes) }
                    })
                }
            }

            if (remainingSeconds != null) {
                EchoGroupSection {
                    row(title = "Turn Off Timer", danger = true, onClick = {
                        set("Sleep timer turned off") { musicController.cancelSleepTimer() }
                    })
                }
            }
        }
    }
}
