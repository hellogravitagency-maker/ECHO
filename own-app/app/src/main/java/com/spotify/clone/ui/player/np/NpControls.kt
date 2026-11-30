package com.spotify.clone.ui.player.np

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.ShuffleOn
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoHeartButton
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoMarqueeText
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.model.RepeatMode
import com.spotify.clone.core.model.ShuffleMode
import com.spotify.clone.core.model.Track

private const val INACTIVE_ALPHA = 0.55f
private const val PRESSED_SCALE = 0.92f

/** Title, tappable artist, favourite and more (spec 4.6 item 3). */
@Composable
internal fun NpTitleBlock(
    track: Track,
    isPlaying: Boolean,
    isDownloaded: Boolean,
    compact: Boolean,
    onViewArtist: (() -> Unit)?,
    onToggleFavorite: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            EchoMarqueeText(
                text = track.title,
                color = c.textPrimary,
                style = if (compact) Echo.type.headline else Echo.type.nowPlayingTitle,
                enabled = isPlaying,
            )
            Row(
                Modifier
                    .then(
                        if (onViewArtist != null && track.artistName.isNotBlank()) {
                            Modifier.echoPress(pressedScale = PRESSED_SCALE, onClickLabel = "Go to artist", onClick = onViewArtist)
                        } else Modifier
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isDownloaded) {
                    Icon(
                        Icons.Rounded.DownloadDone, contentDescription = "Downloaded", tint = c.accent,
                        modifier = Modifier.padding(end = Echo.spacing.s1).size(Echo.spacing.iconInline),
                    )
                }
                EchoMarqueeText(
                    text = track.artistName,
                    color = c.textSecondary,
                    style = if (compact) Echo.type.subhead else Echo.type.title3,
                    enabled = isPlaying,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
        EchoHeartButton(
            isFavorite = track.isFavorite,
            onToggle = onToggleFavorite,
            iconSize = Echo.spacing.iconTransportSecondary,
        )
        EchoIconButton(Icons.Rounded.MoreHoriz, "More options", onMore, style = EchoIconButtonStyle.Tinted)
    }
}

/** Shuffle, previous, play/pause, next, repeat: bare glyphs, no containers (spec 4.6 item 5). */
@Composable
internal fun NpTransport(
    isPlaying: Boolean,
    isLoading: Boolean,
    shuffleMode: ShuffleMode,
    repeatMode: RepeatMode,
    onCycleShuffle: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onRepeat: () -> Unit,
    controlsEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    val controlAlpha = if (controlsEnabled) 1f else 0.38f
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        ToggleGlyph(
            icon = when (shuffleMode) {
                ShuffleMode.OFF -> Icons.Rounded.Shuffle
                ShuffleMode.SHUFFLE -> Icons.Rounded.ShuffleOn
                ShuffleMode.SMART_SHUFFLE -> Icons.Rounded.AutoAwesome
            },
            description = when (shuffleMode) {
                ShuffleMode.OFF -> "Shuffle off"
                ShuffleMode.SHUFFLE -> "Shuffle on"
                ShuffleMode.SMART_SHUFFLE -> "Smart shuffle on"
            },
            active = shuffleMode != ShuffleMode.OFF,
            enabled = controlsEnabled,
            onClick = onCycleShuffle,
        )
        TransportGlyph(Icons.Rounded.SkipPrevious, "Previous", Echo.spacing.iconTransportSkip, enabled = controlsEnabled, onClick = onPrevious)
        Box(
            Modifier
                .size(Echo.spacing.s10 + Echo.spacing.s2)
                .echoPress(enabled = controlsEnabled, pressedScale = PRESSED_SCALE, haptic = EchoHapticType.Light, onClick = onTogglePlay),
            contentAlignment = Alignment.Center,
        ) {
            if (isLoading && !isPlaying) {
                CircularProgressIndicator(
                    modifier = Modifier.size(Echo.spacing.iconPlayPause),
                    color = c.textPrimary.copy(alpha = controlAlpha),
                    strokeWidth = Echo.spacing.space2,
                )
            } else {
                val reduced = LocalReducedMotion.current
                AnimatedContent(
                    targetState = isPlaying,
                    transitionSpec = {
                        if (reduced) fadeIn(tween(EchoMotion.ReducedMotionFade)) togetherWith fadeOut(tween(EchoMotion.ReducedMotionFade))
                        else (fadeIn(tween(PLAY_MORPH_MS)) + scaleIn(EchoMotion.Snappy, initialScale = PLAY_MORPH_SCALE)) togetherWith
                            (fadeOut(tween(PLAY_MORPH_EXIT_MS)) + scaleOut(tween(PLAY_MORPH_EXIT_MS), targetScale = PLAY_MORPH_SCALE))
                    },
                    label = "np_play_pause",
                ) { playing ->
                    Icon(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Play",
                        tint = c.textPrimary.copy(alpha = controlAlpha),
                        modifier = Modifier.size(Echo.spacing.iconPlayPause),
                    )
                }
            }
        }
        TransportGlyph(Icons.Rounded.SkipNext, "Next", Echo.spacing.iconTransportSkip, enabled = controlsEnabled, onClick = onNext)
        ToggleGlyph(
            icon = if (repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
            description = when (repeatMode) {
                RepeatMode.OFF -> "Repeat off"
                RepeatMode.ALL -> "Repeat all"
                RepeatMode.ONE -> "Repeat one"
            },
            active = repeatMode != RepeatMode.OFF,
            enabled = controlsEnabled,
            onClick = onRepeat,
        )
    }
}

private const val PLAY_MORPH_MS = 180
private const val PLAY_MORPH_EXIT_MS = 110
private const val PLAY_MORPH_SCALE = 0.8f

@Composable
private fun TransportGlyph(icon: ImageVector, description: String, size: Dp, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(Echo.spacing.s10).echoPress(enabled = enabled, pressedScale = PRESSED_SCALE, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = Echo.colors.textPrimary.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(size),
        )
    }
}

/** Shuffle / repeat: white at 55% when off, full white with a 4 dp accent dot when on. */
@Composable
private fun ToggleGlyph(icon: ImageVector, description: String, active: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Echo.colors
    val reduced = LocalReducedMotion.current
    val tint = androidx.compose.runtime.remember(active, enabled, c) {
        val alpha = when {
            !enabled -> 0.32f
            active -> 1f
            else -> INACTIVE_ALPHA
        }
        c.textPrimary.copy(alpha = alpha)
    }
    val animatedTint = animateColorAsState(tint, EchoMotion.effectsFast(), label = "toggle_tint").value
    Box(
        Modifier
            .size(Echo.spacing.minHitArea)
            .echoPress(enabled = enabled, pressedScale = PRESSED_SCALE, haptic = EchoHapticType.Selection, onClick = onClick)
            .semantics { contentDescription = description; selected = active },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = null,
            tint = animatedTint,
            modifier = Modifier.size(Echo.spacing.iconDefault),
        )
        AnimatedVisibility(
            visible = active,
            enter = if (reduced) fadeIn(tween(EchoMotion.ReducedMotionFade)) else fadeIn(EchoMotion.effectsFast()) + scaleIn(EchoMotion.Pop),
            exit = fadeOut(tween(EchoMotion.DurationPress)) + if (reduced) androidx.compose.animation.ExitTransition.None else scaleOut(tween(EchoMotion.DurationPress)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Box(
                Modifier
                    .size(Echo.spacing.s1)
                    .clip(CircleShape)
                    .background(c.accent),
            )
        }
    }
}

/** Four icon-only buttons (spec 4.6 item 6). Lyrics is accent when lyrics mode is on. */
@Composable
internal fun NpDock(
    lyricsOn: Boolean,
    casting: Boolean,
    onLyrics: () -> Unit,
    onDevices: () -> Unit,
    onQueue: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        EchoIconButton(
            Icons.Rounded.Lyrics, if (lyricsOn) "Hide lyrics" else "Show lyrics", onLyrics,
            tint = if (lyricsOn) c.accent else c.textPrimary,
        )
        EchoIconButton(
            Icons.Rounded.SpeakerGroup, if (casting) "Devices, casting" else "Devices", onDevices,
            tint = if (casting) c.accent else c.textPrimary,
        )
        EchoIconButton(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", onQueue)
        EchoIconButton(Icons.Rounded.MoreHoriz, "Player options", onMore)
    }
}
