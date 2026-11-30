package com.spotify.clone.core.designsystem

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Continuous-corner shape factories (spec 3.4).
 *
 * Policy: squircle for artwork >= 100 dp, cards, grouped containers, mini-player, sheets and
 * tab-bar-adjacent surfaces; plain [RoundedCornerShape] for <= 16 dp clutter (badges, small
 * thumbs, chips) where the difference is invisible and clipping is cheaper. Pill stays
 * `RoundedCornerShape(50)`.
 */
object EchoShapes {
    /** Continuous (G2) corner. */
    fun squircle(radius: Dp): Shape = SquircleShape(radius)

    fun squircleTop(radius: Dp): Shape = SquircleShape(
        CornerSize(radius), CornerSize(radius), CornerSize(0.dp), CornerSize(0.dp),
    )

    /** Plain circular corner (cheap clip). */
    fun rounded(radius: Dp): Shape = RoundedCornerShape(radius)

    /** Picks squircle or plain rounded from the artwork size per policy. */
    fun artwork(size: Dp, radius: Dp): Shape =
        if (size >= 100.dp) SquircleShape(radius) else RoundedCornerShape(radius)

    val pill: Shape = RoundedCornerShape(50)

    /** Badges (r4). */
    val badge: Shape = RoundedCornerShape(EchoRadius.r4)
    /** Thumbs up to 56 dp (r8). */
    val thumb: Shape = RoundedCornerShape(EchoRadius.r8)
    /** Art up to 180 dp, fields, tiles, secondary buttons (r12). */
    val art: Shape = RoundedCornerShape(EchoRadius.r12)
    /** Shelf art 140-180 dp (r12, continuous). */
    val shelfArt: Shape = SquircleShape(EchoRadius.r12)
    /** Grouped containers, mini-player, cards (r16). */
    val card: Shape = SquircleShape(EchoRadius.r16)
    /** Feature cards, detail hero art (r20). */
    val feature: Shape = SquircleShape(EchoRadius.r20)
    /** Now Playing art, dialogs (r24). */
    val nowPlayingArt: Shape = SquircleShape(EchoRadius.r24)
    /** Sheet top corners (r28). */
    val sheetTop: Shape = squircleTop(EchoRadius.r28)
}

/**
 * Continuous-curvature squircle (G2 superellipse) implementing [CornerBasedShape].
 */
class SquircleShape(
    topStart: CornerSize,
    topEnd: CornerSize,
    bottomEnd: CornerSize,
    bottomStart: CornerSize,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {

    constructor(radius: Dp) : this(
        CornerSize(radius),
        CornerSize(radius),
        CornerSize(radius),
        CornerSize(radius),
    )

    constructor(percent: Int = 50) : this(
        CornerSize(percent),
        CornerSize(percent),
        CornerSize(percent),
        CornerSize(percent),
    )

    override fun copy(
        topStart: CornerSize,
        topEnd: CornerSize,
        bottomEnd: CornerSize,
        bottomStart: CornerSize,
    ): CornerBasedShape = SquircleShape(topStart, topEnd, bottomEnd, bottomStart)

    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection,
    ): Outline {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return Outline.Rectangle(Rect.Zero)

        val isLtr = layoutDirection == LayoutDirection.Ltr
        val tl = if (isLtr) topStart else topEnd
        val tr = if (isLtr) topEnd else topStart
        val br = if (isLtr) bottomEnd else bottomStart
        val bl = if (isLtr) bottomStart else bottomEnd

        if (tl <= 0f && tr <= 0f && br <= 0f && bl <= 0f) {
            return Outline.Rectangle(Rect(0f, 0f, w, h))
        }

        return Outline.Generic(createSquirclePath(w, h, tl, tr, br, bl))
    }
}

private fun createSquirclePath(
    w: Float,
    h: Float,
    tlRadius: Float,
    trRadius: Float,
    brRadius: Float,
    blRadius: Float,
): Path {
    val path = Path()
    val maxRadius = minOf(w, h) / 2f
    val tl = tlRadius.coerceIn(0f, maxRadius)
    val tr = trRadius.coerceIn(0f, maxRadius)
    val br = brRadius.coerceIn(0f, maxRadius)
    val bl = blRadius.coerceIn(0f, maxRadius)

    val k = 1.528665f
    var lTl = tl * k
    var lTr = tr * k
    var lBr = br * k
    var lBl = bl * k

    val maxWTop = lTl + lTr
    if (maxWTop > w && maxWTop > 0f) {
        val s = w / maxWTop; lTl *= s; lTr *= s
    }
    val maxWBottom = lBl + lBr
    if (maxWBottom > w && maxWBottom > 0f) {
        val s = w / maxWBottom; lBl *= s; lBr *= s
    }
    val maxHLeft = lTl + lBl
    if (maxHLeft > h && maxHLeft > 0f) {
        val s = h / maxHLeft; lTl *= s; lBl *= s
    }
    val maxHRight = lTr + lBr
    if (maxHRight > h && maxHRight > 0f) {
        val s = h / maxHRight; lTr *= s; lBr *= s
    }

    // ponytail: one cubic per corner, control points on the edges (tangent-continuous).
    // C = 0.18 puts the curve midpoint where a circular arc of radius r would be
    // (L(1+3C)/8 == r(1 - 1/sqrt2) with L = 1.528665 r). Old 3-cubic version walked
    // backwards along the edge and drew spikes.
    val c = 0.18f
    path.moveTo(lTl, 0f)
    path.lineTo(w - lTr, 0f)
    path.cubicTo(w - lTr * c, 0f, w, lTr * c, w, lTr)
    path.lineTo(w, h - lBr)
    path.cubicTo(w, h - lBr * c, w - lBr * c, h, w - lBr, h)
    path.lineTo(lBl, h)
    path.cubicTo(lBl * c, h, 0f, h - lBl * c, 0f, h - lBl)
    path.lineTo(0f, lTl)
    path.cubicTo(0f, lTl * c, lTl * c, 0f, lTl, 0f)
    path.close()
    return path
}
