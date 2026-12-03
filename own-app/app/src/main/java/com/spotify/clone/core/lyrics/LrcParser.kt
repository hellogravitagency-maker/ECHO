package com.spotify.clone.core.lyrics

import com.spotify.clone.core.model.LyricLine
import com.spotify.clone.core.model.WordTiming

/**
 * Pure-Kotlin LRC parser. No Android dependencies.
 *
 * Supports:
 * - `[mm:ss.xx]`, `[mm:ss.xxx]`, `[mm:ss]`, `[mm:ss:xx]`; several timestamps before one text.
 * - `[offset:+/-ms]` (positive makes lyrics appear sooner, per the LRC convention). Applied by default.
 * - Enhanced LRC word tags `<mm:ss.xx>` inside the text, giving [WordTiming]s.
 * - Metadata tags (`[ti:]`, `[ar:]`, `[al:]`, `[by:]`, `[length:]` ...), returned in [Result.metadata].
 * - A timestamp with no text is an end marker for the previous line (it becomes that line's `durationMs`).
 * - BOM, CRLF / CR / LF, blank lines and malformed lines (skipped, never thrown on).
 *
 * `LyricLine.durationMs` is non-zero ONLY when the source states a line end. Everything else is estimated
 * later by [LyricsDoc], never invented here.
 */
object LrcParser {

    data class Result(
        val lines: List<LyricLine>,
        val offsetMs: Long,
        val metadata: Map<String, String>,
        val hasWordTimings: Boolean
    ) {
        val isEmpty: Boolean get() = lines.isEmpty()
    }

    private val LINE_BREAK = Regex("\r\n|\r|\n")
    private val LEADING_TIME_TAG = Regex("^\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val META_TAG = Regex("^\\[([A-Za-z#][A-Za-z0-9_# -]{0,30}):(.*)]$")
    private val WORD_TAG = Regex("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>")

    private class Piece(val startMs: Long, val text: String)

    private class RawLine(
        val startMs: Long,
        val text: String,
        val pieces: List<Piece>,
        val explicitEndMs: Long
    )

    fun parse(content: String, applyOffset: Boolean = true): Result {
        val rawLines = mutableListOf<RawLine>()
        val endMarkers = mutableListOf<Long>()
        val metadata = linkedMapOf<String, String>()
        var offsetMs = 0L

        for (rawLine in content.split(LINE_BREAK)) {
            val line = rawLine.trim().trimStart('\uFEFF').trim()
            if (line.isEmpty()) continue

            val stamps = ArrayList<Long>(2)
            var rest = line
            while (true) {
                val m = LEADING_TIME_TAG.find(rest) ?: break
                stamps += toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                rest = rest.substring(m.range.last + 1).trimStart()
            }

            if (stamps.isEmpty()) {
                val meta = META_TAG.find(line) ?: continue
                val key = meta.groupValues[1].trim().lowercase()
                val value = meta.groupValues[2].trim()
                if (key == "offset") {
                    value.removePrefix("+").trim().toLongOrNull()?.let { offsetMs = it }
                } else if (key.isNotEmpty()) {
                    metadata[key] = value
                }
                continue
            }

            val parsed = parseText(rest, stamps.first())
            if (parsed.text.isEmpty()) {
                // Only tags, no words: an end marker for whatever line precedes it.
                endMarkers += stamps
                continue
            }
            for (ts in stamps) {
                val delta = ts - stamps.first()
                rawLines += RawLine(
                    startMs = ts,
                    text = parsed.text,
                    pieces = if (delta == 0L) parsed.pieces else parsed.pieces.map { Piece(it.startMs + delta, it.text) },
                    explicitEndMs = if (parsed.explicitEndMs >= 0L) parsed.explicitEndMs + delta else -1L
                )
            }
        }

        val shift = if (applyOffset) offsetMs else 0L
        val sorted = rawLines.sortedBy { it.startMs } // stable: duets sharing a timestamp keep file order
        val markers = endMarkers.map { it - shift }.sorted()

        var anyWords = false
        val out = ArrayList<LyricLine>(sorted.size)
        for ((i, raw) in sorted.withIndex()) {
            val start = (raw.startMs - shift).coerceAtLeast(0L)
            val nextStart = if (i + 1 < sorted.size) (sorted[i + 1].startMs - shift).coerceAtLeast(0L) else Long.MAX_VALUE

            var end = if (raw.explicitEndMs >= 0L) (raw.explicitEndMs - shift).coerceAtLeast(0L) else -1L
            if (end < 0L) {
                val marker = firstGreaterThan(markers, start)
                if (marker != null && marker < nextStart) end = marker
            }
            if (end in 0..start) end = -1L

            val words = buildWordTimings(raw, shift, end, nextStart)
            if (words.isNotEmpty()) anyWords = true
            out += LyricLine(
                timestampMs = start,
                words = raw.text,
                durationMs = if (end > start) end - start else 0L,
                wordTimings = words
            )
        }
        return Result(out, offsetMs, metadata, anyWords)
    }

    private class ParsedText(val text: String, val pieces: List<Piece>, val explicitEndMs: Long)

    /** Splits Enhanced LRC `<time>word` markup. Returns trimmed text; [pieces] empty when no word tags. */
    private fun parseText(rest: String, lineStartMs: Long): ParsedText {
        val tags = WORD_TAG.findAll(rest).toList()
        if (tags.isEmpty()) return ParsedText(rest.trim(), emptyList(), -1L)

        val pieces = ArrayList<Piece>(tags.size + 1)
        var explicitEnd = -1L
        val lead = rest.substring(0, tags.first().range.first)
        if (lead.isNotBlank()) pieces += Piece(lineStartMs, lead)
        for ((i, t) in tags.withIndex()) {
            val startMs = toMs(t.groupValues[1], t.groupValues[2], t.groupValues[3])
            val textEnd = if (i + 1 < tags.size) tags[i + 1].range.first else rest.length
            val chunk = rest.substring(t.range.last + 1, textEnd)
            if (chunk.isBlank()) {
                // A tag with no text after it is a word end marker. If it is the last one it ends the line.
                if (i == tags.lastIndex) explicitEnd = startMs
                else if (pieces.isNotEmpty()) pieces += Piece(startMs, chunk) // keeps the space with the previous word
            } else {
                pieces += Piece(startMs, chunk)
            }
        }
        val joined = pieces.joinToString("") { it.text }
        return ParsedText(joined.trim(), pieces, explicitEnd)
    }

    private fun buildWordTimings(raw: RawLine, shift: Long, lineEnd: Long, nextStart: Long): List<WordTiming> {
        if (raw.pieces.isEmpty()) return emptyList()
        // Trim the combined text across piece boundaries so blank leading/trailing pieces are stripped cleanly.
        val texts = raw.pieces.map { it.text }.toMutableList()
        for (i in texts.indices) {
            texts[i] = texts[i].trimStart()
            if (texts[i].isNotEmpty()) break
        }
        for (i in texts.indices.reversed()) {
            texts[i] = texts[i].trimEnd()
            if (texts[i].isNotEmpty()) break
        }
        val spans = ArrayList<Pair<Long, Int>>() // start, numChars
        for ((i, p) in raw.pieces.withIndex()) {
            val len = texts[i].length
            if (len == 0) continue
            spans += (p.startMs - shift).coerceAtLeast(0L) to len
        }
        if (spans.isEmpty()) return emptyList()

        val lastStart = spans.last().first
        val lastWordEstimate = lastStart + (spans.last().second * LyricsTiming.PER_CHAR_MS).coerceAtLeast(400L)
        val finalEnd = when {
            lineEnd > lastStart -> lineEnd
            nextStart != Long.MAX_VALUE && nextStart > lastStart -> minOf(lastWordEstimate, nextStart)
            else -> lastWordEstimate
        }

        val result = ArrayList<WordTiming>(spans.size)
        for ((i, s) in spans.withIndex()) {
            val start = s.first.coerceAtLeast(0L)
            val end = if (i + 1 < spans.size) spans[i + 1].first.coerceAtLeast(start) else finalEnd.coerceAtLeast(start)
            result += WordTiming(start, end, s.second)
        }
        return result
    }

    private fun firstGreaterThan(sorted: List<Long>, value: Long): Long? {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] > value) hi = mid else lo = mid + 1
        }
        return sorted.getOrNull(lo)
    }

    /** `frac`: 1 digit = tenths, 2 = hundredths, 3 = milliseconds. */
    private fun toMs(min: String, sec: String, frac: String): Long {
        val m = min.toLongOrNull() ?: 0L
        val s = sec.toLongOrNull() ?: 0L
        val f = when (frac.length) {
            0 -> 0L
            1 -> (frac.toLongOrNull() ?: 0L) * 100L
            2 -> (frac.toLongOrNull() ?: 0L) * 10L
            else -> frac.take(3).toLongOrNull() ?: 0L
        }
        return m * 60_000L + s * 1_000L + f
    }
}
