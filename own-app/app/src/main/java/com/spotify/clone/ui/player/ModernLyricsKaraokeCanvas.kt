package com.spotify.clone.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotify.clone.core.lyrics.LyricsSyncEngine
import com.spotify.clone.core.model.LyricLine

data class WordTiming(
    val word: String,
    val startMs: Long,
    val endMs: Long
)

private val KARAOKE_VOWEL_REGEX = Regex("[aeiouy]+", RegexOption.IGNORE_CASE)

private fun estimateWordSyllables(word: String): Int {
    val clean = word.lowercase().replace(Regex("[^a-z]"), "")
    if (clean.isEmpty()) return word.length.coerceAtLeast(1)
    val groups = KARAOKE_VOWEL_REGEX.findAll(clean).count()
    return groups.coerceAtLeast(1)
}

/**
 * Distributes a [LyricLine]'s duration across its words proportionally to syllable weight
 * for smooth word-by-word karaoke highlighting.
 */
fun computeWordTimings(line: LyricLine, useRomanized: Boolean = true): List<WordTiming> {
    val text = if (useRomanized) LyricsSyncEngine.toEnglishText(line) else line.words
    val rawWords = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (rawWords.isEmpty()) return emptyList()

    val totalDuration = line.durationMs.coerceAtLeast(rawWords.size * 220L)
    val weights = rawWords.map { word ->
        estimateWordSyllables(word)
    }
    val totalWeight = weights.sum().coerceAtLeast(1)

    val result = ArrayList<WordTiming>(rawWords.size)
    var cursorMs = line.timestampMs.coerceAtLeast(0L)
    for (i in rawWords.indices) {
        val sliceMs = if (i == rawWords.lastIndex) {
            (line.timestampMs + totalDuration) - cursorMs
        } else {
            (totalDuration * weights[i]) / totalWeight
        }.coerceAtLeast(120L)

        result.add(
            WordTiming(
                word = rawWords[i],
                startMs = cursorMs,
                endMs = cursorMs + sliceMs
            )
        )
        cursorMs += sliceMs
    }
    return result
}

/**
 * Word-by-word syllable-aware karaoke lyric line renderer with optional translation subtitle.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModernLyricsKaraokeCanvas(
    line: LyricLine,
    currentPositionMs: Long,
    isActive: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 24.sp,
    useRomanized: Boolean = true,
    translatedText: String? = null,
    onClick: (() -> Unit)? = null
) {
    val wordTimings = remember(line.timestampMs, line.words, line.romanized, line.durationMs, useRomanized) {
        computeWordTimings(line, useRomanized = useRomanized)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            wordTimings.forEach { wt ->
                val wordProgress = when {
                    !isActive -> if (currentPositionMs >= wt.endMs) 0.5f else 0f
                    currentPositionMs <= wt.startMs -> 0f
                    currentPositionMs >= wt.endMs -> 1f
                    else -> ((currentPositionMs - wt.startMs).toFloat() /
                        (wt.endMs - wt.startMs).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                }

                val isCurrentWord = isActive && currentPositionMs in wt.startMs..wt.endMs
                val color = if (isActive) {
                    lerp(inactiveColor, activeColor, wordProgress)
                } else {
                    inactiveColor
                }

                Text(
                    text = wt.word,
                    color = color,
                    fontSize = fontSize,
                    fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Bold,
                    lineHeight = fontSize * 1.28f,
                    modifier = Modifier.graphicsLayer {
                        if (isCurrentWord) {
                            translationY = -2.5f * (1f - kotlin.math.abs(wordProgress - 0.5f) * 2f)
                            scaleX = 1.04f
                            scaleY = 1.04f
                        }
                    }
                )
            }
        }

        if (!translatedText.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = translatedText,
                color = activeColor.copy(alpha = if (isActive) 0.78f else 0.45f),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            )
        }
    }
}
