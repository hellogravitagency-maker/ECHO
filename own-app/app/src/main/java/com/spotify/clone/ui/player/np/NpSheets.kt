package com.spotify.clone.ui.player.np

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Abc
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicVideo
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.lyrics.LyricsTargetLanguage
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.player.dsp.DspPreferences
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.core.social.jam.JamConnectionStatus
import com.spotify.clone.core.social.jam.JamRepository
import com.spotify.clone.ui.player.PlayerChromePreferences
import com.spotify.clone.ui.player.SeekbarStyle
import java.util.Locale

/** Devices sheet: Jam entry plus nearby Cast targets. */
@Composable
internal fun NpConnectSheet(
    controller: MusicController,
    onOpenJam: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val cast = controller.castPlayback
    val session by cast.sessionState.collectAsState()
    val jamState by remember { JamRepository.getInstance(context) }.roomState.collectAsState()
    LaunchedEffect(Unit) { cast.startDiscovery() }
    EchoSheet(
        onDismiss = {
            cast.stopDiscovery()
            onDismiss()
        },
        title = "Devices",
        trailingAction = EchoAction("Done", onClick = { cast.stopDiscovery(); onDismiss() }),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val jamActive = jamState.status == JamConnectionStatus.CONNECTED && jamState.roomCode.isNotBlank()
            EchoGroupSection(footer = "Listen in real time with friends.") {
                row(
                    icon = Icons.Rounded.Group,
                    title = if (jamActive) "Live Jam · ${jamState.roomCode}" else "Start or join a Jam",
                    subtitle = if (jamActive) "${jamState.participants.size} listening" else null,
                    value = if (jamActive) "Open" else null,
                    onClick = {
                        onDismiss()
                        if (onOpenJam != null) onOpenJam() else runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("echo://jam")).setPackage(context.packageName))
                        }
                    },
                )
            }
            Spacer(Modifier.height(Echo.spacing.s4))
            if (session.availableDevices.isEmpty()) {
                Text(
                    if (session.isDiscovering) "Searching for speakers and TVs on Wi-Fi..."
                    else "No nearby Cast devices found. Check that both devices share the same Wi-Fi.",
                    style = Echo.type.subhead,
                    color = Echo.colors.textSecondary,
                    modifier = Modifier.padding(horizontal = Echo.spacing.s1),
                )
            } else {
                EchoGroupSection(header = "Speakers and TVs") {
                    session.availableDevices.forEach { device ->
                        val connected = session.connectedDevice?.id == device.id
                        row(
                            icon = Icons.Rounded.Cast,
                            title = device.name,
                            value = if (connected) "Connected" else null,
                            onClick = { if (connected) cast.disconnect() else cast.connect(device) },
                        )
                    }
                }
            }
        }
    }
}

/** Player options sheet behind the dock's More button. */
@Composable
internal fun NpMoreSheet(
    track: Track,
    controller: MusicController,
    onSound: () -> Unit,
    onSleep: () -> Unit,
    onSpeed: () -> Unit,
    onGenre: () -> Unit,
    onCredits: () -> Unit,
    onViewArtist: ((String) -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val speed by controller.playbackSpeed.collectAsState()
    val sleepRemaining by controller.sleepTimerRemainingSeconds.collectAsState()
    val canvasEnabled by PlayerChromePreferences.canvasEnabled.collectAsState()
    val living by PlayerChromePreferences.livingBackground.collectAsState()
    val seekbar by PlayerChromePreferences.seekbarStyle.collectAsState()
    val haptics = controller.hapticsController
    val hapticsOn by haptics.enabled.collectAsState()
    val timer = sleepRemaining?.let { String.format(Locale.US, "%d:%02d", it / 60L, it % 60L) }

    fun then(action: () -> Unit): () -> Unit = { onDismiss(); action() }

    EchoSheet(onDismiss = onDismiss, title = track.title, trailingAction = EchoAction("Done", onDismiss)) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            EchoGroupSection {
                row(Icons.Rounded.GraphicEq, "Sound and audio", onClick = then(onSound))
                row(Icons.Rounded.Bedtime, "Sleep timer", value = timer, onClick = then(onSleep))
                row(Icons.Rounded.Speed, "Playback speed", value = if (speed == 1.0f) "Normal" else "${speed}x", onClick = then(onSpeed))
                row(Icons.Rounded.Radio, "Song and genre radio", onClick = then(onGenre))
                if (onViewArtist != null && track.artistName.isNotBlank()) {
                    row(Icons.Rounded.Person, "Go to artist", value = track.artistName, onClick = then { onViewArtist(track.artistName) })
                }
                row(Icons.Rounded.Info, "Song credits", onClick = then(onCredits))
                row(Icons.Rounded.Share, "Share song", onClick = then {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "Listen to \"${track.title}\" by ${track.artistName} on ECHO")
                    }
                    runCatching { context.startActivity(Intent.createChooser(send, "Share song")) }
                })
            }
            Spacer(Modifier.height(Echo.spacing.s4))
            EchoGroupSection(header = "Appearance") {
                switchRow(Icons.Rounded.MusicVideo, "Motion cover", checked = canvasEnabled, onCheckedChange = PlayerChromePreferences::setCanvasEnabled)
                switchRow(Icons.Rounded.Waves, "Living background", checked = living, onCheckedChange = PlayerChromePreferences::setLivingBackground)
                switchRow(Icons.Rounded.Vibration, "Beat haptics", checked = hapticsOn, onCheckedChange = haptics::setEnabled)
                row(
                    Icons.Rounded.GraphicEq, "Progress bar", value = seekbar.displayName,
                    onClick = { PlayerChromePreferences.setSeekbarStyle(SeekbarStyle.entries[(seekbar.ordinal + 1) % SeekbarStyle.entries.size]) },
                )
            }
        }
    }
}

/** Lyrics options (the More button of the lyrics header): text, timing, translation, sharing. */
@Composable
internal fun NpLyricsMenuSheet(
    synced: Boolean,
    onSize: () -> Unit,
    onOffset: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    val translation by PlayerChromePreferences.translationLanguage.collectAsState()
    val karaoke by PlayerChromePreferences.karaokeEnabled.collectAsState()
    val roman by SettingsManager.lyricsUseRomanized.collectAsState()
    val vocals by DspPreferences.karaokeVocalVolume.collectAsState()
    var picking by remember { mutableStateOf(false) }
    val singing = vocals < SING_THRESHOLD

    if (picking) {
        EchoSheet(onDismiss = { picking = false }, title = "Translate lyrics") {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                EchoGroupSection(footer = "Translations are fetched from an online service. The song title and lyric lines are sent to it.") {
                    row(title = "Off", onClick = { PlayerChromePreferences.setTranslationLanguage(null); picking = false },
                        trailing = if (translation == null) { { Icon(Icons.Rounded.Check, "Selected", tint = Echo.colors.accent) } } else null)
                    LyricsTargetLanguage.entries.forEach { lang ->
                        row(
                            title = lang.displayName,
                            onClick = {
                                SettingsManager.setLyricsOnlineTranslation(true)
                                PlayerChromePreferences.setTranslationLanguage(lang)
                                picking = false
                            },
                            trailing = if (translation == lang) { { Icon(Icons.Rounded.Check, "Selected", tint = Echo.colors.accent) } } else null,
                        )
                    }
                }
            }
        }
    } else {
        EchoSheet(onDismiss = onDismiss, title = "Lyrics", trailingAction = EchoAction("Done", onDismiss)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                EchoGroupSection {
                    row(Icons.Rounded.Translate, "Translate", value = translation?.displayName ?: "Off", onClick = { picking = true })
                    row(Icons.Rounded.FormatSize, "Text size", onClick = { onDismiss(); onSize() })
                    if (synced) row(Icons.Rounded.Timer, "Sync timing", onClick = { onDismiss(); onOffset() })
                    row(Icons.Rounded.Share, "Share a quote", onClick = { onDismiss(); onShare() })
                }
                Spacer(Modifier.height(Echo.spacing.s4))
                EchoGroupSection {
                    switchRow(Icons.Rounded.Abc, "Show romanised text", checked = roman, onCheckedChange = SettingsManager::setLyricsUseRomanized)
                    if (synced) {
                        switchRow(Icons.Rounded.AutoAwesome, "Highlight words", checked = karaoke, onCheckedChange = PlayerChromePreferences::setKaraokeEnabled)
                    }
                    switchRow(
                        Icons.Rounded.Mic, "Sing mode", subtitle = "Lowers the vocals",
                        checked = singing,
                        onCheckedChange = { DspPreferences.setKaraokeVocalVolume(if (it) SING_VOLUME else 1.0f) },
                    )
                }
            }
        }
    }
}

private const val SING_THRESHOLD = 0.85f
private const val SING_VOLUME = 0.15f
