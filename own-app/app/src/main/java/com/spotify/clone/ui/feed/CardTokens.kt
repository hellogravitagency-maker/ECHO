package com.spotify.clone.ui.feed

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotify.clone.core.designsystem.EchoArtworkImage

data class CardDimensions(
    val screenWidth: Dp,
    val coverHeight: Dp,
    val squareWidth: Dp,
    val wideWidth: Dp,
    val totalHeight: Dp,
)

/**
 * Central LastWave-style card proportions: uniform coverHeight (~42% screen width clamped 132..200dp),
 * crisp 4dp corners, 12dp card & section gaps, and fixed 42dp 2-line text block.
 */
object CardTokens {
    const val COVER_HEIGHT_RATIO = 0.42f
    val MIN_COVER_HEIGHT: Dp = 132.dp
    val MAX_COVER_HEIGHT: Dp = 200.dp

    val coverCornerRadius: Dp = 14.dp
    val cardGap: Dp = 12.dp
    val sectionGap: Dp = 12.dp
    val coverToTextGap: Dp = 8.dp
    val textAreaHeight: Dp = 42.dp
    val titleToInfoGap: Dp = 2.dp

    val titleFontSize: TextUnit = 14.sp
    val titleLineHeight: TextUnit = 20.sp
    val infoFontSize: TextUnit = 12.sp
    val infoLineHeight: TextUnit = 16.sp
}

fun calculateCardDimensions(screenWidth: Dp): CardDimensions {
    val coverHeight = (screenWidth * CardTokens.COVER_HEIGHT_RATIO)
        .coerceIn(CardTokens.MIN_COVER_HEIGHT, CardTokens.MAX_COVER_HEIGHT)
    val wideWidth = (coverHeight.value * (16f / 9f)).dp
    val totalHeight = coverHeight + CardTokens.coverToTextGap + CardTokens.textAreaHeight
    return CardDimensions(
        screenWidth = screenWidth,
        coverHeight = coverHeight,
        squareWidth = coverHeight,
        wideWidth = wideWidth,
        totalHeight = totalHeight,
    )
}

@Composable
fun rememberCardDimensions(): CardDimensions {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    return remember(screenWidthDp) { calculateCardDimensions(screenWidthDp) }
}

@Composable
fun rememberSquareCardWidth(): Dp = rememberCardDimensions().squareWidth

@Composable
fun rememberWideCardWidth(): Dp = rememberCardDimensions().wideWidth

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.cardPressable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessHigh),
        label = "cardPressScale",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            role = Role.Button,
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
            onLongClick = onLongClick?.let {
                {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    it()
                }
            },
        )
}

@Composable
fun CardTextArea(
    title: String,
    infoLine: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(CardTokens.textAreaHeight),
        verticalArrangement = Arrangement.spacedBy(CardTokens.titleToInfoGap),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = CardTokens.titleFontSize,
                lineHeight = CardTokens.titleLineHeight,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = infoLine,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = CardTokens.infoFontSize,
                lineHeight = CardTokens.infoLineHeight,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ShelfSquareCard(
    title: String,
    infoLine: String,
    artworkUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    badgeText: String? = null,
    cardWidth: Dp = rememberSquareCardWidth(),
) {
    Column(
        modifier = modifier
            .width(cardWidth)
            .cardPressable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Surface(
            shape = RoundedCornerShape(CardTokens.coverCornerRadius),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f)),
            tonalElevation = 0.dp,
            modifier = Modifier.size(cardWidth),
        ) {
            Box(Modifier.fillMaxSize()) {
                EchoArtworkImage(
                    imageUrl = artworkUrl,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = CardTokens.coverCornerRadius,
                )
                if (!badgeText.isNullOrBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(CardTokens.coverToTextGap))
        CardTextArea(title = title, infoLine = infoLine)
    }
}

/**
 * Uncluttered Apple-style borderless section container: lets shelves breathe directly on the canvas
 * without stacked nested boxes.
 */
@Composable
fun HomeContainerSection(
    shape: RoundedCornerShape = RoundedCornerShape(0.dp),
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        content()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FeedSectionHeader(
    title: String,
    subtitle: String? = null,
    onActionClick: (() -> Unit)? = null,
    onShuffleClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    actionLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(onClick = {}, onLongClick = onLongClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.35).sp,
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onShuffleClick != null) {
            Surface(
                onClick = onShuffleClick,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Shuffle,
                        contentDescription = "Shuffle $title",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
        if (onActionClick != null) {
            Spacer(Modifier.width(8.dp))
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .cardPressable(onClick = onActionClick)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!actionLabel.isNullOrBlank()) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(2.dp))
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = actionLabel ?: "See more",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
