package com.spotify.clone.ui.recognition

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.data.recognition.IdentifiedSongPopupManager
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoMaterialKind
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.echoMaterial
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.model.Track

/**
 * Floating instant popup shown inside Echo whenever a song is identified,
 * allowing one-tap playback or dismissal from any screen.
 */
@Composable
fun IdentifiedSongInAppBanner(
    onPlayTrack: (Track) -> Unit,
    onOpenRecognition: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val popup by IdentifiedSongPopupManager.inAppPopup.collectAsState()
    val reduced = LocalReducedMotion.current
    val c = Echo.colors

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = Echo.spacing.s3, vertical = Echo.spacing.s2),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = popup != null,
            enter = if (reduced) {
                fadeIn(tween(EchoMotion.ReducedMotionFade))
            } else {
                slideInVertically(EchoMotion.smooth()) { -it } + fadeIn(tween(EchoMotion.Fade))
            },
            exit = if (reduced) {
                fadeOut(tween(EchoMotion.DurationPress))
            } else {
                slideOutVertically(tween(EchoMotion.DurationPress)) { -it } + fadeOut(tween(EchoMotion.DurationPress))
            },
        ) {
            val current = popup ?: return@AnimatedVisibility
            Row(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .shadow(
                        elevation = 16.dp,
                        shape = Echo.shapes.card,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.25f),
                        spotColor = Color.Black.copy(alpha = 0.35f),
                    )
                    .clip(Echo.shapes.card)
                    .echoMaterial(EchoMaterialKind.Chrome, Echo.shapes.card)
                    .border(Echo.spacing.hairline, c.separator, Echo.shapes.card)
                    .echoPress(haptic = EchoHapticType.Selection, onClick = {
                        IdentifiedSongPopupManager.dismiss()
                        onOpenRecognition()
                    })
                    .padding(horizontal = Echo.spacing.s3, vertical = Echo.spacing.s2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EchoArtworkImage(
                    imageUrl = current.track.coverArtUrl,
                    contentDescription = null,
                    seedKey = "${current.track.title}_${current.track.artistName}",
                    iconSize = Echo.spacing.iconDefault,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(Echo.shapes.thumb),
                )
                Spacer(Modifier.width(Echo.spacing.s3))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = c.accent,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "SONG IDENTIFIED · ${(current.confidence * 100).toInt()}%",
                            style = Echo.type.caption2.copy(fontWeight = FontWeight.SemiBold),
                            color = c.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = current.track.title,
                        style = Echo.type.headline,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = current.track.artistName.ifBlank { "Unknown Artist" },
                        style = Echo.type.footnote,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(Echo.spacing.s2))
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(c.accent)
                        .echoPress(haptic = EchoHapticType.Confirm) {
                            val t = current.track
                            IdentifiedSongPopupManager.dismiss()
                            onPlayTrack(t)
                        }
                        .padding(horizontal = Echo.spacing.s3, vertical = Echo.spacing.s2),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = "Play",
                        tint = c.onAccent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Play",
                        style = Echo.type.caption1.copy(fontWeight = FontWeight.SemiBold),
                        color = c.onAccent,
                    )
                }
                EchoIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Dismiss identified song popup",
                    onClick = { IdentifiedSongPopupManager.dismiss() },
                )
            }
        }
    }
}
