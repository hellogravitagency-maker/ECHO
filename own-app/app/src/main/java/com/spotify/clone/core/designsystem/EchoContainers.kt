@file:OptIn(ExperimentalMaterial3Api::class)

package com.spotify.clone.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Component metrics (spec 4.3, 4.8, 4.9, 4.13).
private val ShelfChevron = 16.dp
private val FeatureAspect = 1.72f
private val SearchIcon = 18.dp
private val HandleWidth = 36.dp
private val HandleHeight = 5.dp
private val AlertMinWidth = 280.dp
private val EmptyGlyph = 28.dp
private val EmptyMaxWidth = 280.dp

enum class EchoShelfShape { Square, Circle }
enum class EchoSheetDetent { Medium, Large }

/** Section title row; whole row is the tap target when [onClick] is set (spec 4.3). */
@Composable
fun EchoShelfHeader(
    title: String,
    eyebrow: String? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = Echo.spacing.minHitArea)
            .then(if (onClick != null) Modifier.echoRowPress(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = Echo.spacing.screenMargin)
            .semantics { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f, fill = false)) {
            if (eyebrow != null) Text(eyebrow.uppercase(), style = Echo.type.caption1.eyebrow(), color = c.accent, maxLines = 1)
            Text(title, style = Echo.type.title2, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onClick != null) {
            Spacer(Modifier.width(Echo.spacing.s1))
            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(ShelfChevron))
        }
    }
}

/** Horizontal-shelf card: square art r12 or 96 dp circle for artists (spec 4.3). */
@Composable
fun EchoShelfCard(
    title: String,
    subtitle: String?,
    artworkUrl: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    shape: EchoShelfShape = EchoShelfShape.Square,
    width: Dp? = null,
    modifier: Modifier = Modifier,
    fallbackArtworkUrl: String = "",
) {
    val c = Echo.colors
    val circle = shape == EchoShelfShape.Circle
    val w = width ?: if (circle) Echo.spacing.avatarLarge else Echo.spacing.shelfCardWidth(LocalConfiguration.current.screenWidthDp.dp)
    Column(
        modifier.width(w).echoPress(pressedScale = 0.96f, haptic = EchoHapticType.Selection, onLongClick = onLongClick, onClick = onClick),
        horizontalAlignment = if (circle) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        if (circle) {
            EchoArtistAvatar(
                name = title,
                avatarUrl = artworkUrl.orEmpty(),
                size = w,
                fallbackUrl = fallbackArtworkUrl,
            )
        } else {
            EchoArtworkImage(
                imageUrl = artworkUrl,
                contentDescription = null,
                seedKey = title,
                modifier = Modifier.size(w).clip(Echo.shapes.shelfArt).border(Echo.spacing.hairline, c.separator, Echo.shapes.shelfArt),
            )
        }
        Spacer(Modifier.height(Echo.spacing.s2))
        Text(
            title,
            style = Echo.type.subhead.emphasized(),
            color = c.textPrimary,
            textAlign = if (circle) TextAlign.Center else TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!circle && subtitle != null) {
            Text(subtitle, style = Echo.type.footnote, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** First-shelf hero: framed editorial card with 1.5:1 artwork, bottom scrim, floating play badge, and clean metadata. */
@Composable
fun EchoFeatureCard(
    eyebrow: String? = null,
    title: String,
    subtitle: String? = null,
    artworkUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    val s = Echo.spacing
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = s.screenMargin)
            .echoChromeShadow(Echo.shapes.feature, elevation = 10.dp)
            .clip(Echo.shapes.feature)
            .background(if (c.isDark) c.surfaceContainer else c.surface)
            .border(s.hairline, c.separator, Echo.shapes.feature)
            .echoPress(pressedScale = 0.98f, haptic = EchoHapticType.Selection, onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(FeatureAspect)
                .clip(Echo.shapes.squircleTop(Echo.radius.r20)),
        ) {
            EchoArtworkImage(
                imageUrl = artworkUrl,
                contentDescription = null,
                seedKey = title,
                modifier = Modifier.matchParentSize(),
            )
            if (eyebrow != null) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(s.s3)
                        .clip(Echo.shapes.pill)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = s.s3, vertical = s.s1),
                ) {
                    Text(eyebrow.uppercase(), style = Echo.type.caption1.eyebrow(), color = c.onArt, maxLines = 1)
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(s.s3)
                    .size(s.minHitArea)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(c.accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(s.iconDefault))
            }
        }
        Column(
            Modifier.padding(horizontal = s.s4, vertical = s.s3),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(s.s1),
        ) {
            Text(title, style = Echo.type.title2, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = Echo.type.subhead, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * 44 dp search field (spec 4.9). "Cancel" slides in while focused. Drive focus from outside with
 * [focused]; observe it with [onFocusChange].
 */
@Composable
fun EchoSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "Artists, songs, podcasts",
    onSearch: (() -> Unit)? = null,
    onVoiceSearch: (() -> Unit)? = null,
    focused: Boolean = false,
    onFocusChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
) {
    val c = Echo.colors
    val reduced = LocalReducedMotion.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val requester = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        if (focused) requester.requestFocus() else if (hasFocus) focusManager.clearFocus()
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .height(Echo.spacing.minHitArea)
                .clip(Echo.shapes.squircle(Echo.radius.r12))
                .background(c.fill)
                .padding(start = Echo.spacing.s3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(SearchIcon))
            Spacer(Modifier.width(Echo.spacing.s2))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(placeholder, style = Echo.type.body, color = c.textSecondary, maxLines = 1)
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(requester)
                        .onFocusChanged { hasFocus = it.isFocused; onFocusChange(it.isFocused) }
                        .semantics { contentDescription = placeholder },
                    singleLine = true,
                    textStyle = Echo.type.body.copy(color = c.textPrimary),
                    cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke(); keyboard?.hide() }),
                )
            }
            if (value.isNotEmpty()) {
                EchoIconButton(Icons.Filled.Close, "Clear", { onValueChange("") }, tint = c.textSecondary)
            } else if (onVoiceSearch != null) {
                EchoIconButton(Icons.Filled.Mic, "Voice search", onVoiceSearch, tint = c.textSecondary)
            } else {
                Spacer(Modifier.width(Echo.spacing.s3))
            }
        }
        AnimatedVisibility(
            visible = hasFocus,
            enter = if (reduced) fadeIn(tween(EchoMotion.ReducedMotionFade)) else fadeIn(EchoMotion.effectsFast()) + expandHorizontally(EchoMotion.snappy()),
            exit = fadeOut(tween(EchoMotion.DurationPress)) + if (reduced) androidx.compose.animation.ExitTransition.None else shrinkHorizontally(tween(EchoMotion.DurationPress)),
        ) {
            EchoButton(
                "Cancel",
                { onValueChange(""); focusManager.clearFocus(); keyboard?.hide(); onCancel?.invoke() },
                style = EchoButtonStyle.Plain,
                size = EchoButtonSize.Compact,
                modifier = Modifier.padding(start = Echo.spacing.s1),
            )
        }
    }
}

val LocalEchoInSheet = compositionLocalOf { false }

/**
 * Bottom sheet over M3 [ModalBottomSheet] (spec 4.8): drag, velocity hand-off and interruption come
 * from the platform. Include [EchoSheetDetent.Medium] for a half-height stop.
 */
@Composable
fun EchoSheet(
    onDismiss: () -> Unit,
    title: String? = null,
    trailingAction: EchoAction? = null,
    detents: Set<EchoSheetDetent> = setOf(EchoSheetDetent.Medium, EchoSheetDetent.Large),
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Echo.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = EchoSheetDetent.Medium !in detents),
        shape = Echo.shapes.sheetTop,
        containerColor = if (c.isDark) c.surface else c.bgGrouped,
        contentColor = c.textPrimary,
        scrimColor = c.scrim,
        dragHandle = {
            Box(
                Modifier
                    .padding(vertical = Echo.spacing.s2)
                    .size(HandleWidth, HandleHeight)
                    .clip(Echo.shapes.pill)
                    .background(c.separatorOpaque),
            )
        },
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        CompositionLocalProvider(LocalEchoInSheet provides true) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = Echo.spacing.screenMargin)
                    .padding(bottom = Echo.spacing.s4),
            ) {
                if (title != null || trailingAction != null) {
                    Box(Modifier.fillMaxWidth().heightIn(min = Echo.spacing.minHitArea), contentAlignment = Alignment.Center) {
                        if (title != null) {
                            Text(
                                title,
                                style = Echo.type.headline,
                                color = c.textPrimary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = Echo.spacing.s9).semantics { heading() },
                            )
                        }
                        if (trailingAction != null) {
                            EchoButton(
                                trailingAction.label,
                                trailingAction.onClick,
                                style = EchoButtonStyle.Plain,
                                size = EchoButtonSize.Compact,
                                modifier = Modifier.align(Alignment.CenterEnd),
                            )
                        }
                    }
                }
                content()
            }
        }
    }
}

/**
 * Confirmation / text-input dialog over M3 [AlertDialog] (spec 4.8). Irreversible confirmations and
 * rename only; everything else is a sheet. [content] sits under the message (text fields).
 */
@Composable
fun EchoAlert(
    onDismiss: () -> Unit,
    title: String,
    message: String? = null,
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String? = "Cancel",
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    content: (@Composable () -> Unit)? = null,
) {
    val c = Echo.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            EchoButton(
                confirmLabel,
                onConfirm,
                style = if (destructive) EchoButtonStyle.Destructive else EchoButtonStyle.Plain,
                size = EchoButtonSize.Compact,
                enabled = confirmEnabled,
            )
        },
        dismissButton = dismissLabel?.let { label ->
            { EchoButton(label, onDismiss, style = EchoButtonStyle.Plain, size = EchoButtonSize.Compact) }
        },
        title = {
            Text(title, style = Echo.type.headline, color = c.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        },
        text = if (message != null || content != null) {
            {
                Column(Modifier.widthIn(min = AlertMinWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (message != null) {
                        Text(message, style = Echo.type.footnote, color = c.textSecondary, textAlign = TextAlign.Center)
                    }
                    content?.invoke()
                }
            }
        } else null,
        shape = Echo.shapes.squircle(Echo.radius.r24),
        containerColor = c.surface,
    )
}

/** Centered glyph + title + message + optional tinted action (spec 4.13). */
@Composable
fun EchoEmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    action: EchoAction? = null,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    Column(
        modifier.fillMaxWidth().padding(horizontal = Echo.spacing.s7, vertical = Echo.spacing.s7),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(EmptyGlyph))
        Spacer(Modifier.height(Echo.spacing.s3))
        Text(title, style = Echo.type.title3, color = c.textPrimary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Echo.spacing.s1))
        Text(
            message,
            style = Echo.type.subhead,
            color = c.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = EmptyMaxWidth),
        )
        if (action != null) {
            Spacer(Modifier.height(Echo.spacing.s4))
            EchoButton(action.label, action.onClick, style = EchoButtonStyle.Tinted, size = EchoButtonSize.Compact, leadingIcon = action.icon)
        }
    }
}
