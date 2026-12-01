package com.spotify.clone.core.designsystem

import android.app.ActivityManager
import android.content.Context
import android.content.ContextWrapper
import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/*
 * ECHO materials (spec 3.5).
 *
 * Translucent chrome ONLY ships with a real backdrop blur. Everything else uses the opaque
 * fallback. This fixes the "list text bleeds through the tab bar / mini-player" defect.
 *
 * Wiring (done once by the shell, WP2):
 *   val backdrop = rememberEchoBackdrop()
 *   CompositionLocalProvider(LocalEchoBackdrop provides backdrop) {
 *       Box {
 *           Box(Modifier.echoBackdropSource(backdrop)) { NavHost(...) }      // screens
 *           MiniPlayer(Modifier.echoMaterial(EchoMaterialKind.Chrome, EchoShapes.card))
 *           TabBar(Modifier.echoMaterial(EchoMaterialKind.Chrome, RectangleShape, edge = Top))
 *       }
 *   }
 *
 * Blur is used when: API >= 31, not a low-RAM device, reduceTransparency is off, a backdrop host
 * exists and the frame-time governor has not tripped. SurfaceView/PlayerView video is NOT captured
 * by the layer (chrome over video must use EchoMaterialKind.OnArt or accept the fallback).
 */

enum class EchoMaterialKind(
    val blur: Dp,
    val lightTint: Color,
    val darkTint: Color,
) {
    /** Tab bar, mini-player. */
    Chrome(28.dp, Color(0xB8FFFFFF), Color(0xB31C1C1E)),
    /** Collapsed nav bar, pinned search bar. */
    Bar(20.dp, Color(0xC7FFFFFF), Color(0xA8000000)),
    /** Sheets over artwork, popovers. */
    Thick(40.dp, Color(0xE0FFFFFF), Color(0xD12C2C2E)),
    /** Circular controls over artwork/video. */
    OnArt(16.dp, Color(0x38FFFFFF), Color(0x2EFFFFFF));
}

/** Which edge gets the 0.5 dp hairline. */
enum class EchoMaterialEdge { None, Full, Top, Bottom }

/** All materials use their opaque fallback while true. Provided by [EchoTheme]. */
val LocalEchoReduceTransparency = compositionLocalOf { false }

/** The screen-content backdrop provided by the shell. Null = every material falls back. */
val LocalEchoBackdrop = staticCompositionLocalOf<EchoBackdropState?> { null }

/** Debug switch used by the token gallery to compare blur vs fallback. */
object EchoMaterialDebug {
    var forceFallback by mutableStateOf(false)
}

/**
 * Holds the recorded copy of the screen content that chrome blurs.
 * Create with [rememberEchoBackdrop], mark the content with [echoBackdropSource].
 */
@Stable
class EchoBackdropState internal constructor(internal val layer: GraphicsLayer) {
    /** Window position of the source host's top-left. */
    internal var hostOrigin by mutableStateOf(Offset.Zero)

    /** Number of visible consumers; the source only records while > 0. */
    internal var consumers by mutableIntStateOf(0)

    /** Cleared by the frame-time governor (p95 > 12 ms twice in a row). Sticky for the session. */
    var blurAllowed by mutableStateOf(true)
        internal set
}

@Composable
fun rememberEchoBackdrop(): EchoBackdropState {
    val layer = rememberGraphicsLayer()
    val state = remember(layer) { EchoBackdropState(layer) }
    EchoBlurGovernor(state)
    return state
}

/** Marks the content that chrome blurs. Place on the Box hosting NavHost / Pager only. */
fun Modifier.echoBackdropSource(state: EchoBackdropState): Modifier =
    this
        .onGloballyPositioned { state.hostOrigin = it.positionInWindow() }
        .drawWithContent {
            if (state.consumers > 0 && state.blurAllowed && !EchoMaterialDebug.forceFallback && size.width >= 1f && size.height >= 1f) {
                val scope = this
                state.layer.record(this, layoutDirection, IntSize(size.width.toInt(), size.height.toInt())) {
                    scope.drawContent()
                }
                drawLayer(state.layer)
            } else {
                drawContent()
            }
        }

@Composable
fun rememberEchoBlurCapable(): Boolean {
    val view = LocalView.current
    val context = LocalContext.current
    return remember(view, context) {
        !view.isInEditMode &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            view.isHardwareAccelerated &&
            runCatching {
                (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice != true
            }.getOrDefault(true)
    }
}

/**
 * Applies a material to a chrome surface: clip, backdrop blur + tint when available, otherwise
 * the opaque fallback, plus a hairline [edge]. Content is drawn on top by the caller.
 */
@Composable
fun Modifier.echoMaterial(
    kind: EchoMaterialKind,
    shape: Shape,
    backdrop: EchoBackdropState? = LocalEchoBackdrop.current,
    edge: EchoMaterialEdge = if (kind == EchoMaterialKind.Bar) EchoMaterialEdge.Bottom else EchoMaterialEdge.Full,
): Modifier {
    val colors = Echo.colors
    val reduce = LocalEchoReduceTransparency.current
    val capable = rememberEchoBlurCapable()
    val blurOk = capable && !reduce && backdrop != null && backdrop.blurAllowed && !EchoMaterialDebug.forceFallback

    val density = LocalDensity.current
    val radiusPx = with(density) { kind.blur.toPx() }
    val blurLayer = rememberGraphicsLayer()
    val origin = remember { OffsetHolder() }

    DisposableEffect(blurOk, backdrop) {
        val b = backdrop
        if (blurOk) b!!.consumers++
        onDispose { if (blurOk) b!!.consumers-- }
    }
    SideEffect {
        if (blurOk) blurLayer.renderEffect = BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
    }

    val tint = if (colors.isDark) kind.darkTint else kind.lightTint
    val fallback = when (kind) {
        EchoMaterialKind.Chrome -> colors.surfaceRaised
        EchoMaterialKind.Bar -> colors.bg
        EchoMaterialKind.Thick -> colors.surface
        EchoMaterialKind.OnArt -> Color.Black.copy(alpha = 0.40f)
    }
    val edgeColor = if (colors.isDark) Color.White.copy(alpha = 0.10f) else colors.separator
    val hairlinePx = with(density) { 0.5.dp.toPx() }

    return this
        .clip(shape)
        .then(if (edge == EchoMaterialEdge.Full) Modifier.border(0.5.dp, edgeColor, shape) else Modifier)
        .onGloballyPositioned { origin.value = it.positionInWindow() }
        .drawBehind {
            if (blurOk && size.width >= 1f && size.height >= 1f) {
                val activeBackdrop = backdrop!!
                val margin = (radiusPx * 2f).toInt()
                val rel = origin.value - activeBackdrop.hostOrigin
                blurLayer.topLeft = IntOffset(-margin, -margin)
                blurLayer.record(
                    this,
                    layoutDirection,
                    IntSize(size.width.toInt() + margin * 2, size.height.toInt() + margin * 2),
                ) {
                    translate(left = margin - rel.x, top = margin - rel.y) { drawLayer(activeBackdrop.layer) }
                }
                drawLayer(blurLayer)
                drawRect(tint)
            } else {
                drawRect(fallback)
            }
            when (edge) {
                EchoMaterialEdge.Top ->
                    drawRect(edgeColor, topLeft = Offset.Zero, size = androidx.compose.ui.geometry.Size(size.width, hairlinePx))
                EchoMaterialEdge.Bottom ->
                    drawRect(edgeColor, topLeft = Offset(0f, size.height - hairlinePx), size = androidx.compose.ui.geometry.Size(size.width, hairlinePx))
                else -> Unit
            }
        }
}

/** Light-theme only floating shadow for the mini-player (spec 3.5); none in dark. */
@Composable
fun Modifier.echoChromeShadow(shape: Shape, elevation: Dp = 16.dp): Modifier {
    val colors = Echo.colors
    if (colors.isDark) return this
    return this.shadow(
        elevation = elevation,
        shape = shape,
        ambientColor = Color(0x10000000),
        spotColor = Color(0x1F000000),
    )
}

// --------------------------------------------------------------------------------------------
// Frame-time governor: if p95 frame time stays above 12 ms while blur is in use (two windows in
// a row), blur is switched off for the session and every material uses its fallback.
// --------------------------------------------------------------------------------------------

private const val GOVERNOR_WINDOW = 90
private const val GOVERNOR_P95_LIMIT_NS = 12_000_000L

@Composable
private fun EchoBlurGovernor(state: EchoBackdropState) {
    val view = LocalView.current
    DisposableEffect(view, state) {
        val window: Window? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !view.isInEditMode) {
            view.context.findWindow()
        } else {
            null
        }
        if (window == null) return@DisposableEffect onDispose { }

        val samples = LongArray(GOVERNOR_WINDOW)
        var count = 0
        var badWindows = 0
        var warm = false
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            if (!state.blurAllowed) return@OnFrameMetricsAvailableListener
            if (state.consumers <= 0) {
                count = 0; badWindows = 0; warm = false
                return@OnFrameMetricsAvailableListener
            }
            samples[count++] = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (count < GOVERNOR_WINDOW) return@OnFrameMetricsAvailableListener
            count = 0
            if (!warm) { warm = true; return@OnFrameMetricsAvailableListener }
            val sorted = samples.copyOf().also { it.sort() }
            val p95 = sorted[(GOVERNOR_WINDOW * 0.95f).toInt() - 1]
            badWindows = if (p95 > GOVERNOR_P95_LIMIT_NS) badWindows + 1 else 0
            if (badWindows >= 2) {
                Handler(Looper.getMainLooper()).post { state.blurAllowed = false }
            }
        }
        val handler = Handler(Looper.getMainLooper())
        window.addOnFrameMetricsAvailableListener(listener, handler)
        onDispose { runCatching { window.removeOnFrameMetricsAvailableListener(listener) } }
    }
}

private class OffsetHolder(var value: Offset = Offset.Zero)

private tailrec fun Context.findWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.findWindow()
    else -> null
}
