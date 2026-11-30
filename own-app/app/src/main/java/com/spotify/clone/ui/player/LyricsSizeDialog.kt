package com.spotify.clone.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoSheetDetent

enum class LyricsSizeTier(val label: String, val fontSizeSp: Float, val subtitle: String) {
    COMPACT("Compact", 17f, "Fits more lines on screen"),
    STANDARD("Standard", 22f, "Balanced default"),
    LARGE("Large", 27f, "Easier to read"),
    EXTRA_LARGE("Extra Large", 33f, "Big, for singing along")
}

/** Text size sheet with a live preview line (invented text, not a real lyric). */
@Composable
fun LyricsSizeDialog(
    currentSizeTier: LyricsSizeTier,
    onSizeSelected: (LyricsSizeTier) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Echo.colors
    val base = Echo.type.lyric
    val factor = currentSizeTier.fontSizeSp / LyricsSizeTier.STANDARD.fontSizeSp
    EchoSheet(
        onDismiss = onDismiss,
        title = "Lyrics text size",
        trailingAction = EchoAction("Done", onDismiss),
        detents = setOf(EchoSheetDetent.Medium, EchoSheetDetent.Large),
        modifier = modifier,
    ) {
        Column {
            EchoGroupSection {
                LyricsSizeTier.entries.forEach { tier ->
                    row(
                        title = tier.label,
                        subtitle = tier.subtitle,
                        onClick = { onSizeSelected(tier) },
                        trailing = if (tier == currentSizeTier) {
                            { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = c.accent) }
                        } else null,
                    )
                }
            }
            Spacer(Modifier.height(Echo.spacing.s4))
            Text(
                "A quiet line to preview the size",
                style = base.copy(fontSize = base.fontSize * factor, lineHeight = base.lineHeight * factor),
                color = c.textPrimary,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Echo.spacing.s1),
            )
        }
    }
}
