package com.spotify.clone.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoSheetDetent
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.lyrics.LyricsOffsetStore
import kotlin.math.abs
import kotlin.math.roundToLong

private const val MAX_MS = LyricsOffsetStore.MAX_OFFSET_MS
private val NUDGES = listOf(-1000L, -250L, 250L, 1000L)

/**
 * Per-track lyrics timing sheet. [onOffsetChanged] is called on every change so the lyrics move live;
 * [onUseDefault] (when given) forgets the per-track value so the song follows the global default again.
 * Positive values show lyrics earlier.
 */
@Composable
fun LyricsOffsetDialog(
    currentOffsetMs: Long,
    onOffsetChanged: (Long) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onUseDefault: (() -> Unit)? = null,
) {
    val c = Echo.colors
    var draft by remember(currentOffsetMs) { mutableLongStateOf(currentOffsetMs) }
    fun set(ms: Long) {
        draft = ms.coerceIn(-MAX_MS, MAX_MS)
        onOffsetChanged(draft)
    }

    EchoSheet(
        onDismiss = onDismiss,
        title = "Lyrics timing",
        trailingAction = EchoAction("Done", onDismiss),
        detents = setOf(EchoSheetDetent.Medium, EchoSheetDetent.Large),
        modifier = modifier,
    ) {
        Text(
            "Nudge the lyrics when they run early or late for this song.",
            style = Echo.type.footnote,
            color = c.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = Echo.spacing.s2),
        )
        Text(
            if (draft == 0L) "0 ms" else (if (draft > 0) "+" else "") + "$draft ms",
            style = Echo.type.title1.tabularFigures(),
            color = c.accent,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = Echo.spacing.s3),
        )
        Slider(
            value = draft.toFloat(),
            onValueChange = { set(it.roundToLong()) },
            valueRange = -MAX_MS.toFloat()..MAX_MS.toFloat(),
            colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent, inactiveTrackColor = c.fill),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Lyrics offset in milliseconds" },
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NUDGES.forEach { n ->
                val magnitude = if (abs(n) >= 1000L) "${abs(n) / 1000}.0 s" else "${abs(n)} ms"
                EchoChip((if (n > 0) "+" else "-") + magnitude, selected = false, onClick = { set(draft + n) })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            EchoButton("Reset to 0", onClick = { set(0L) }, style = EchoButtonStyle.Plain)
            if (onUseDefault != null) {
                EchoButton("Use default", onClick = onUseDefault, style = EchoButtonStyle.Plain)
            }
        }
    }
}
