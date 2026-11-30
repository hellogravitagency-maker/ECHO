package com.spotify.clone.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle

private class LayoutHolder {
    var layout: TextLayoutResult? = null
}

/**
 * Syllable karaoke line (spec 4.7). The text is laid out twice at the same size: dim underneath, and on top
 * in [activeColor] clipped to the sung part. [progress] returns 0..1 of the line and is read in the draw
 * phase only, so the line never recomposes while it plays. Wrapped lines fill top to bottom, each line left
 * to right (right to left when [rtl]). Only use it for lines that carry real word times.
 */
@Composable
fun ModernLyricsKaraokeCanvas(
    text: String,
    progress: () -> Float,
    style: TextStyle,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
    rtl: Boolean = false,
) {
    val holder = remember { LayoutHolder() }
    Box(modifier) {
        Text(text = text, style = style, color = inactiveColor)
        Text(
            text = text,
            style = style,
            color = activeColor,
            onTextLayout = { holder.layout = it },
            modifier = Modifier.drawWithContent {
                val layout = holder.layout
                val frac = progress().coerceIn(0f, 1f)
                when {
                    layout == null || text.isEmpty() || frac <= 0f -> Unit
                    frac >= 1f -> drawContent()
                    else -> {
                        val pos = frac * text.length
                        val ci = pos.toInt().coerceIn(0, text.length - 1)
                        val line = layout.getLineForOffset(ci)
                        val top = layout.getLineTop(line)
                        val bottom = layout.getLineBottom(line)
                        val left = layout.getLineLeft(line)
                        val right = layout.getLineRight(line)
                        val x0 = layout.getHorizontalPosition(ci, true)
                        val x1 = if (ci + 1 < layout.getLineEnd(line)) layout.getHorizontalPosition(ci + 1, true) else if (rtl) left else right
                        val x = x0 + (x1 - x0) * (pos - ci)
                        if (line > 0) clipRect(0f, 0f, size.width, top) { this@drawWithContent.drawContent() }
                        if (rtl) clipRect(x, top, right, bottom) { this@drawWithContent.drawContent() }
                        else clipRect(left, top, x, bottom) { this@drawWithContent.drawContent() }
                    }
                }
            },
        )
    }
}
