package com.spotify.clone.core.designsystem

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.spotify.clone.core.data.ArtistImageResolver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.spotify.clone.ui.common.rememberAmbientAnimationsAllowed
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
// ---- Deprecated wrappers (WP13 deletes these). New code uses the Echo* primitives. ----

@Deprecated("Use CircularProgressIndicator(strokeWidth = 2.dp) (spec 4.13)")
@Composable
fun ExpressiveLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    color: Color = Color.Unspecified,
    containerColor: Color = Color.Unspecified,
) {
    CircularProgressIndicator(
        modifier = modifier.size(size),
        color = if (color.isSpecified) color else Echo.colors.textSecondary,
        strokeWidth = 2.dp,
        trackColor = Color.Transparent,
    )
}

@Deprecated("Use LinearProgressIndicator (4 dp, r2)")
@Composable
fun ExpressiveWavyProgressIndicator(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    trackColor: Color = Color.Unspecified,
    strokeWidth: Dp = 4.dp,
    waveAmplitude: Dp = 2.6.dp,
    wavelength: Dp = 22.dp,
    animateWave: Boolean = true,
) {
    LinearProgressIndicator(
        progress = { progress },
        modifier = modifier.height(4.dp),
        color = if (color.isSpecified) color else Echo.colors.accent,
        trackColor = if (trackColor.isSpecified) trackColor else Echo.colors.fill,
        strokeCap = StrokeCap.Round,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

@Deprecated("Use EchoIconButton")
@Composable
fun EchoIconCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    floatingGlass: Boolean = false,
    size: Dp = 44.dp,
    containerColor: Color? = null,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .size(maxOf(size, Echo.spacing.minHitArea))
            .echoPress(onClick = onClick)
            .clip(CircleShape)
            .background(containerColor ?: Echo.colors.fill),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Deprecated("Use EchoChip", ReplaceWith("EchoChip(text, isSelected, onClick, modifier)"))
@Composable
fun EchoFilterChip(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = EchoChip(text, isSelected, onClick, modifier)

@Deprecated("Use EchoShelfHeader")
@Composable
fun EchoSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
) = EchoShelfHeader(title, onClick = onActionClick, modifier = modifier)

@Deprecated("Use EchoGroupSection")
@Composable
fun EchoInsetCard(
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Unspecified,
    shape: Shape = Echo.shapes.card,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().clip(shape).background(if (containerColor.isSpecified) containerColor else Echo.colors.surface),
        content = content,
    )
}

@Deprecated("Use EchoActionPair")
@Composable
fun EchoConnectedButtonGroup(
    primaryLabel: String,
    primaryIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String,
    secondaryIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onSecondaryClick: () -> Unit,
    modifier: Modifier = Modifier,
    primaryContainer: Color = Color.Unspecified,
    onPrimaryContainer: Color = Color.Unspecified,
    secondaryContainer: Color = Color.Unspecified,
    onSecondaryContainer: Color = Color.Unspecified,
) = EchoActionPair(
    EchoAction(primaryLabel, onPrimaryClick, primaryIcon),
    EchoAction(secondaryLabel, onSecondaryClick, secondaryIcon),
    modifier,
)

@Deprecated("Use EchoAvatar")
@Composable
fun EchoProfileButton(
    initial: String,
    gradientColors: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    visualSize: Dp = 40.dp,
) = EchoAvatar(initial, gradientColors, visualSize, onClick, modifier)

@Deprecated("Use the icon tile of EchoGroupSection rows")
@Composable
fun EchoTonalIconBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Unspecified,
    iconTint: Color = Color.Unspecified,
    size: Dp = 38.dp,
    iconSize: Dp = 20.dp,
) = EchoIconTile(icon, modifier, size = size)

@Deprecated("Use EchoSegmented")
@Composable
fun <T> EchoSegmentedControl(
    options: List<T>,
    selectedOption: T,
    labelFor: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) = EchoSegmented(options, selectedOption, labelFor, onSelect, modifier)

@Deprecated("Use EchoShelfHeader")
@Composable
fun AppleSectionHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) = EchoShelfHeader(title, onClick = onActionClick, modifier = modifier)

@Deprecated("Use EchoEmptyState")
@Composable
fun AppleEmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) = EchoEmptyState(
    icon, title, subtitle,
    action = if (actionLabel != null && onAction != null) EchoAction(actionLabel, onAction) else null,
    modifier = modifier,
)

/**
 * GPU-accelerated live equalizer bars using scaleY on graphicsLayer.
 */
@Composable
fun LivingEqualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barCount: Int = 3,
    barColor: Color = MaterialTheme.colorScheme.primary,
    barWidth: Dp = 3.dp,
    barSpacing: Dp = 2.dp,
    maxHeight: Dp = 15.dp,
    minHeight: Dp = 3.dp
) {
    val isReducedMotion = LocalReducedMotion.current
    val allowAmbient = rememberAmbientAnimationsAllowed()
    val pausedFraction = (minHeight / maxHeight).coerceIn(0.18f, 0.35f)
    val playMixState = animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = EchoMotion.tweenMicro(),
        label = "eq_play_mix"
    )
    val staticFracs = remember {
        listOf(
            mutableFloatStateOf(0.55f),
            mutableFloatStateOf(0.75f),
            mutableFloatStateOf(0.45f)
        )
    }
    val fractionStates: List<State<Float>> = if (allowAmbient && isPlaying) {
        val infiniteTransition = rememberInfiniteTransition(label = "living_eq")
        val p0 = infiniteTransition.animateFloat(
            initialValue = 0.28f,
            targetValue = 0.96f,
            animationSpec = infiniteRepeatable(
                animation = tween(380, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_0"
        )
        val p1 = infiniteTransition.animateFloat(
            initialValue = 0.88f,
            targetValue = 0.24f,
            animationSpec = infiniteRepeatable(
                animation = tween(450, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_1"
        )
        val p2 = infiniteTransition.animateFloat(
            initialValue = 0.36f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(320, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_2"
        )
        listOf(p0, p1, p2)
    } else {
        staticFracs
    }

    Row(
        modifier = modifier.height(maxHeight),
        horizontalArrangement = Arrangement.spacedBy(barSpacing),
        verticalAlignment = Alignment.Bottom
    ) {
        repeat(barCount) { idx ->
            val fracState = fractionStates[idx % fractionStates.size]
            Box(
                modifier = Modifier
                    .width(barWidth)
                    .height(maxHeight)
                    .graphicsLayer {
                        val liveFrac = if (isReducedMotion) 0.65f else fracState.value
                        val targetFrac = pausedFraction + (liveFrac - pausedFraction) * playMixState.value
                        scaleY = targetFrac.coerceIn(0.15f, 1f)
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
                    .clip(RoundedCornerShape(50))
                    .background(barColor)
            )
        }
    }
}

/**
 * Legacy helper retained for compatibility; maps to a Material 3 Expressive tonal highlight stroke.
 */
@Composable
fun Modifier.echoSpecularBorder(
    isDarkMode: Boolean,
    shape: Shape,
    fallbackBorder: Color
): Modifier {
    val strokeColor = if (isDarkMode) Color.White.copy(alpha = 0.08f) else fallbackBorder.copy(alpha = 0.32f)
    return this.border(0.75.dp, strokeColor, shape)
}

/**
 * Material 3 Expressive elevated tonal container surface for floating chrome (dock, mini-player, pills).
 */
@Composable
fun Modifier.echoGlassSurface(
    isDarkMode: Boolean,
    shape: Shape,
    fallbackBorder: Color,
    tintColor: Color? = null,
    elevation: Dp = 10.dp
): Modifier {
    val containerBase = MaterialTheme.colorScheme.surfaceContainerHighest
    val tinted = tintColor?.copy(alpha = if (isDarkMode) 0.12f else 0.06f)
    return this
        .shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = if (isDarkMode) 0.25f else 0.10f),
            spotColor = Color.Black.copy(alpha = if (isDarkMode) 0.42f else 0.16f)
        )
        .clip(shape)
        .background(containerBase)
        .then(if (tinted != null) Modifier.background(tinted) else Modifier)
        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), shape)
}

/**
 * Material 3 Expressive shape-morphing Play/Pause FAB:
 * Morphs smoothly between a bold rounded-squircle (18.dp) when paused and a full circle when playing,
 * paired with a soft ambient aura.
 */
@Composable
fun EchoPlayFab(
    isPlaying: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary
) {
    val isReducedMotion = LocalReducedMotion.current
    val allowAmbient = rememberAmbientAnimationsAllowed()
    val cornerRadius by animateDpAsState(
        targetValue = if (isPlaying) size / 2 else 18.dp,
        animationSpec = if (isReducedMotion) tween(120) else EchoMotion.spatialDefault(),
        label = "m3_fab_morph"
    )
    val shape = RoundedCornerShape(cornerRadius)

    val staticOne = remember { mutableFloatStateOf(1.0f) }
    val pulseScaleState: State<Float> = if (isPlaying && allowAmbient) {
        val infiniteTransition = rememberInfiniteTransition(label = "fab_pulse")
        infiniteTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.15f,
            animationSpec = infiniteRepeatable(
                animation = tween(1400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "fab_aura_scale"
        )
    } else {
        staticOne
    }
    val auraAlphaState = animateFloatAsState(
        targetValue = if (isPlaying && !isReducedMotion) 0.24f else 0f,
        animationSpec = EchoMotion.tweenStandard(),
        label = "fab_aura_alpha"
    )

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        if (!isReducedMotion) {
            Box(
                modifier = Modifier
                    .size(size)
                    .graphicsLayer {
                        val s = pulseScaleState.value
                        scaleX = s
                        scaleY = s
                        alpha = auraAlphaState.value
                    }
                    .clip(shape)
                    .background(containerColor)
            )
        }
        Box(
            modifier = Modifier
                .size(size)
                .shadow(
                    elevation = if (isPlaying) 14.dp else 8.dp,
                    shape = shape,
                    ambientColor = containerColor.copy(alpha = 0.28f),
                    spotColor = containerColor.copy(alpha = 0.36f)
                )
                .clip(shape)
                .background(containerColor)
                .echoPress(pressedScale = 0.91f, haptic = EchoHapticType.Light, onClick = onToggle),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = isPlaying,
                transitionSpec = {
                    (fadeIn(tween(150, easing = EchoMotion.EaseOutStrong)) +
                        scaleIn(initialScale = 0.80f, animationSpec = EchoMotion.spatialFast())) togetherWith
                        (fadeOut(tween(100)) + scaleOut(targetScale = 0.80f, animationSpec = tween(100)))
                },
                label = "play_fab_icon"
            ) { playing ->
                Icon(
                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playing) "Pause" else "Play",
                    tint = contentColor,
                    modifier = Modifier.size(size * 0.48f)
                )
            }
        }
    }
}

@Composable
fun EchoHeartButton(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp
) {
    val c = Echo.colors
    val isReducedMotion = LocalReducedMotion.current
    val haptics = rememberEchoHaptics()
    var showPulse by remember { mutableStateOf(false) }
    var wasFavorite by remember { mutableStateOf(isFavorite) }

    LaunchedEffect(isFavorite) {
        if (!wasFavorite && isFavorite && !isReducedMotion) {
            showPulse = true
            delay(280)
            showPulse = false
        } else {
            showPulse = false
        }
        wasFavorite = isFavorite
    }

    val activeHeartColor = c.love
    val tint by animateColorAsState(
        targetValue = if (isFavorite) activeHeartColor else c.textSecondary,
        animationSpec = EchoMotion.effectsFast(),
        label = "heart_tint"
    )
    val bgColor by animateColorAsState(
        targetValue = if (isFavorite) activeHeartColor.copy(alpha = 0.16f) else c.fill,
        animationSpec = EchoMotion.effectsFast(),
        label = "heart_bg"
    )
    val scale by animateFloatAsState(
        targetValue = when {
            isReducedMotion -> 1.0f
            showPulse -> 1.28f
            isFavorite -> 1.05f
            else -> 1.0f
        },
        animationSpec = EchoMotion.Pop,
        label = "heart_scale"
    )
    val ringScale by animateFloatAsState(
        targetValue = if (showPulse) 1.56f else 0.88f,
        animationSpec = tween(280, easing = EchoMotion.PressEase),
        label = "heart_ring_scale"
    )
    val ringAlpha by animateFloatAsState(
        targetValue = if (showPulse) 0.48f else 0f,
        animationSpec = tween(260),
        label = "heart_ring_alpha"
    )

    Box(
        modifier = modifier
            .size(Echo.spacing.minHitArea)
            .clip(CircleShape)
            .background(bgColor)
            .echoPress(pressedScale = 0.88f, haptic = EchoHapticType.Confirm) {
                onToggle()
            },
        contentAlignment = Alignment.Center
    ) {
        if (ringAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .size(iconSize)
                    .graphicsLayer {
                        scaleX = ringScale
                        scaleY = ringScale
                        alpha = ringAlpha
                    }
                    .border(2.dp, activeHeartColor, CircleShape)
            )
        }
        Icon(
            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = if (isFavorite) "Remove from Liked Songs" else "Like",
            tint = tint,
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
        )
    }
}

private val FALLBACK_AVATAR_TONES = listOf(
    Color(0xFF1C1C1E),
    Color(0xFF2C2C2E),
    Color(0xFF3A3A3C),
    Color(0xFF48484A),
)

/**
 * Circular artist portrait with deterministic monochrome monogram fallback whenever [avatarUrl] is blank
 * or fails to load, resolving real portraits via [ArtistImageResolver] when missing.
 */
@Composable
fun EchoArtistAvatar(
    name: String,
    avatarUrl: String,
    modifier: Modifier = Modifier,
    size: Dp = 92.dp,
    borderColor: Color = Color.Transparent,
    borderWidth: Dp = 0.dp,
    fallbackUrl: String = ""
) {
    val c = Echo.colors
    val initialUrl = remember(name, avatarUrl) {
        avatarUrl.takeIf { ArtistImageResolver.isValidPortraitUrl(it) }
            ?: ArtistImageResolver.peekCached(name).orEmpty()
    }
    var resolvedUrl by remember(name, initialUrl) { mutableStateOf(initialUrl) }
    var imageFailed by remember(resolvedUrl) { mutableStateOf(false) }

    LaunchedEffect(name, initialUrl, fallbackUrl) {
        if (resolvedUrl.isBlank() && name.isNotBlank()) {
            val fetched = ArtistImageResolver.resolve(name, fallbackTrackArt = fallbackUrl)
            if (fetched.isNotBlank()) {
                resolvedUrl = fetched
            }
        }
    }

    val fallbackBg = remember(name, c.isDark) {
        if (c.isDark) {
            val idx = kotlin.math.abs(name.lowercase().hashCode()) % FALLBACK_AVATAR_TONES.size
            FALLBACK_AVATAR_TONES[idx]
        } else {
            c.surfaceHigh
        }
    }
    val initials = remember(name) {
        name.split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .mapNotNull { it.firstOrNull()?.uppercaseChar() }
            .joinToString("")
            .ifBlank { "A" }
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(fallbackBg)
            .then(
                if (borderWidth > 0.dp && borderColor != Color.Transparent) {
                    Modifier.border(borderWidth, borderColor, CircleShape)
                } else Modifier.border(Echo.spacing.hairline, c.separator, CircleShape)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            color = if (c.isDark) Color.White else c.textPrimary,
            fontSize = (size.value * 0.28f).sp,
            fontWeight = FontWeight.Bold
        )
        val displayUrl = if (!imageFailed) resolvedUrl else ""
        if (displayUrl.isNotBlank()) {
            val context = LocalContext.current
            val req = remember(displayUrl, context) {
                ImageRequest.Builder(context)
                    .data(displayUrl)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = req,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                onError = {
                    val safeFallback = fallbackUrl.takeIf { it.isNotBlank() && it != displayUrl }.orEmpty()
                    if (safeFallback.isNotBlank()) {
                        resolvedUrl = safeFallback
                    } else {
                        imageFailed = true
                    }
                },
                modifier = Modifier
                    .matchParentSize()
                    .clip(CircleShape)
            )
        }
    }
}

/**
 * Square/rounded artwork container with monochrome surface + MusicNote fallback when [imageUrl] is blank.
 */
@Composable
fun EchoArtworkImage(
    imageUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    seedKey: String = contentDescription.orEmpty(),
    iconSize: Dp = 28.dp,
    cornerRadius: Dp = 0.dp
) {
    val c = Echo.colors
    val resolvedUrl = imageUrl.orEmpty()
    var loadFailed by remember(resolvedUrl) { mutableStateOf(false) }
    val showFallbackArtwork = resolvedUrl.isBlank() || loadFailed
    Box(
        modifier = modifier
            .then(if (cornerRadius > 0.dp) Modifier.clip(RoundedCornerShape(cornerRadius)) else Modifier)
            .background(if (showFallbackArtwork) c.surfaceContainer else c.surfaceHigh),
        contentAlignment = Alignment.Center
    ) {
        if (showFallbackArtwork) {
            Icon(
                imageVector = Icons.Filled.MusicNote,
                contentDescription = null,
                tint = c.textTertiary,
                modifier = Modifier.size(iconSize)
            )
        }
        if (resolvedUrl.isNotBlank()) {
            val context = LocalContext.current
            val req = remember(resolvedUrl, context) {
                ImageRequest.Builder(context)
                    .data(resolvedUrl)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = req,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onSuccess = { loadFailed = false },
                onError = { loadFailed = true },
                modifier = Modifier.matchParentSize()
            )
        }
    }
}
