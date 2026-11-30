package com.spotify.clone.core.lyrics

import com.spotify.clone.core.model.LyricLine
import com.spotify.clone.core.model.LyricsResult
import com.spotify.clone.core.model.LyricsSyncType
import com.spotify.clone.core.model.WordTiming

/** A stretch with no vocals. [afterIndex] is the line before the gap, or -1 for the intro. */
data class InstrumentalGap(val afterIndex: Int, val startMs: Long, val endMs: Long) {
    val durationMs: Long get() = endMs - startMs

    /** 0..1 position inside the gap for [positionMs]. */
    fun progressAt(positionMs: Long): Float =
        if (durationMs <= 0L) 1f else ((positionMs - startMs).toFloat() / durationMs).coerceIn(0f, 1f)
}

/** Timing estimation shared by the parser and [LyricsDoc]. Nothing here is written back as "synced". */
internal object LyricsTiming {
    const val PER_CHAR_MS = 90L
    const val MIN_LINE_MS = 1_800L
    const val MAX_LINE_MS = 5_000L
    const val CONTIGUOUS_SNAP_MS = 1_500L
    const val GAP_THRESHOLD_MS = 5_000L

    /**
     * Estimated end of a line whose end is not stated by the source.
     * If the next line starts before the estimate (or soon after it) the line ends where the next begins.
     */
    fun estimateLineEnd(startMs: Long, nextStartMs: Long, text: String): Long {
        val est = startMs + (text.length * PER_CHAR_MS).coerceIn(MIN_LINE_MS, MAX_LINE_MS)
        if (nextStartMs >= 0L) {
            if (nextStartMs <= est) return maxOf(nextStartMs, startMs)
            if (nextStartMs - est < CONTIGUOUS_SNAP_MS) return nextStartMs
        }
        return est
    }

    /**
     * Even split of [startMs]..[endMs] across the words of [text], weighted by character count with a small
     * bonus for trailing punctuation pauses. Used only when the source has no word times.
     */
    fun estimateWords(text: String, startMs: Long, endMs: Long): List<WordTiming> {
        if (text.isEmpty()) return emptyList()
        val spans = ArrayList<IntArray>() // [from, toExclusive] including trailing whitespace
        var i = 0
        while (i < text.length) {
            val from = i
            while (i < text.length && !text[i].isWhitespace()) i++
            while (i < text.length && text[i].isWhitespace()) i++
            spans += intArrayOf(from, i)
        }
        val weights = DoubleArray(spans.size)
        for ((k, s) in spans.withIndex()) {
            val word = text.substring(s[0], s[1]).trimEnd()
            var w = word.count { it.isLetterOrDigit() }.coerceAtLeast(1).toDouble()
            if (k < spans.lastIndex) {
                w += when (word.lastOrNull()) {
                    ',', ';', ':' -> 0.5
                    '.', '!', '?', '…' -> 1.0
                    else -> 0.0
                }
            }
            weights[k] = w
        }
        val total = weights.sum()
        val span = (endMs - startMs).coerceAtLeast(0L).toDouble()
        var acc = 0.0
        return spans.mapIndexed { k, s ->
            val from = startMs + (acc / total * span).toLong()
            acc += weights[k]
            val to = if (k == spans.lastIndex) endMs.coerceAtLeast(from) else startMs + (acc / total * span).toLong()
            WordTiming(from, to, s[1] - s[0])
        }
    }
}

/**
 * Immutable lyrics document, built once off the main thread and shared by every lyrics surface.
 *
 * Parallel arrays (index = line number). For [LyricsSyncType.UNSYNCED] documents [startMs] is all -1 and
 * the document never drives a highlight.
 *
 * [words] always has an entry per line: real word/syllable times for rich-synced lines, otherwise an
 * estimate (see [wordTimingsEstimated]). [endMs] is the effective line end (stated, derived from word
 * tags, or estimated; see [LyricsTiming.estimateLineEnd]).
 */
class LyricsDoc private constructor(
    val trackKey: String,
    val provider: String,
    val syncType: LyricsSyncType,
    val confidence: LyricsConfidence,
    val isRtl: Boolean,
    val startMs: LongArray,
    val endMs: LongArray,
    val text: Array<String>,
    val roman: Array<String?>,
    val words: Array<List<WordTiming>>,
    val wordTimingsEstimated: BooleanArray,
    private val gaps: Array<InstrumentalGap?>,
    val translationLanguage: String? = null,
    val translation: Array<String?>? = null
) {
    val size: Int get() = text.size
    val isEmpty: Boolean get() = text.isEmpty()
    val isSynced: Boolean get() = syncType == LyricsSyncType.LINE_SYNCED || syncType == LyricsSyncType.SYLLABLE_SYNCED
    val hasRealWordTimings: Boolean get() = syncType == LyricsSyncType.SYLLABLE_SYNCED

    /** All gaps in order (intro first when present). */
    val instrumentalGaps: List<InstrumentalGap> get() = gaps.filterNotNull()

    /** The gap that follows line [index] (-1 for the intro), or null. */
    fun gapAfter(index: Int): InstrumentalGap? = gaps.getOrNull(index + 1)

    fun displayText(index: Int): String = roman[index] ?: text[index]

    /** Returns a copy carrying [translation] (aligned by line index). */
    fun withTranslation(language: String, lines: Map<Int, String>): LyricsDoc =
        LyricsDoc(
            trackKey, provider, syncType, confidence, isRtl, startMs, endMs, text, roman, words,
            wordTimingsEstimated, gaps, language, Array(size) { lines[it] }
        )

    /**
     * Char-level progress (0..1) of line [index] at [positionMs] (already offset/lookahead shifted).
     * Cheap: no allocation, linear in the number of words of that one line.
     */
    fun charProgress(index: Int, positionMs: Long): Float {
        if (index !in 0 until size || !isSynced) return 0f
        val w = words[index]
        if (w.isEmpty()) return 0f
        var total = 0
        for (x in w) total += x.numChars
        if (total <= 0) return 0f
        var chars = 0f
        for (x in w) {
            when {
                positionMs >= x.endMs -> chars += x.numChars
                positionMs > x.startMs -> {
                    val span = (x.endMs - x.startMs).coerceAtLeast(1L)
                    chars += x.numChars * ((positionMs - x.startMs).toFloat() / span)
                    break
                }
                else -> break
            }
        }
        return (chars / total).coerceIn(0f, 1f)
    }

    /** Index of the word active at [positionMs] in line [index], or -1 before the first word. */
    fun wordIndexAt(index: Int, positionMs: Long): Int {
        val w = words.getOrNull(index) ?: return -1
        var active = -1
        for ((k, x) in w.withIndex()) {
            if (positionMs >= x.startMs) active = k else break
        }
        return active
    }

    /** Legacy view for UI code that still consumes [LyricsResult]. */
    fun toResult(): LyricsResult {
        if (isEmpty) return LyricsResult(LyricsSyncType.NONE, emptyList(), provider)
        val lines = List(size) { i ->
            LyricLine(
                timestampMs = startMs[i],
                words = text[i],
                romanized = roman[i],
                durationMs = if (isSynced) (endMs[i] - startMs[i]).coerceAtLeast(0L) else 0L,
                wordTimings = if (hasRealWordTimings && !wordTimingsEstimated[i]) words[i] else emptyList()
            )
        }
        return LyricsResult(syncType, lines, provider)
    }

    companion object {
        val EMPTY = LyricsDoc(
            trackKey = "", provider = "", syncType = LyricsSyncType.NONE, confidence = LyricsConfidence.NONE,
            isRtl = false, startMs = LongArray(0), endMs = LongArray(0), text = emptyArray(), roman = emptyArray(),
            words = emptyArray(), wordTimingsEstimated = BooleanArray(0), gaps = arrayOf(null)
        )

        /**
         * Builds a document. Synced lines are stably sorted by start time; plain lines keep their order.
         * Blank lines are dropped. Romanisation is filled in for Indic scripts.
         *
         * A line's `durationMs > 0` is read as an explicit end. Lines never get fabricated start times.
         */
        fun build(
            trackKey: String,
            provider: String,
            syncType: LyricsSyncType,
            confidence: LyricsConfidence,
            lines: List<LyricLine>
        ): LyricsDoc {
            val clean = lines.filter { it.words.isNotBlank() }
            if (clean.isEmpty() || syncType == LyricsSyncType.NONE) return EMPTY

            val anyTimestamp = clean.any { it.timestampMs >= 0L }
            val synced = anyTimestamp && syncType != LyricsSyncType.UNSYNCED
            val ordered = if (synced) clean.sortedBy { it.timestampMs.coerceAtLeast(0L) } else clean
            val n = ordered.size

            val starts = LongArray(n) { if (synced) ordered[it].timestampMs.coerceAtLeast(0L) else -1L }
            val texts = Array(n) { ordered[it].words.trim() }
            val roman = Array(n) { i ->
                val given = ordered[i].romanized?.trim()?.takeIf { it.isNotEmpty() && it != texts[i] }
                given ?: Romanizer.romanizeOrNull(texts[i])
            }

            val ends = LongArray(n)
            val words = Array<List<WordTiming>>(n) { emptyList() }
            val estimated = BooleanArray(n)
            var anyRich = false
            if (synced) {
                for (i in 0 until n) {
                    val line = ordered[i]
                    val nextStart = if (i + 1 < n) starts[i + 1] else -1L
                    val realWords = line.wordTimings
                    val end = when {
                        line.durationMs > 0L -> starts[i] + line.durationMs
                        realWords.isNotEmpty() -> realWords.last().endMs
                        else -> LyricsTiming.estimateLineEnd(starts[i], nextStart, texts[i])
                    }.coerceAtLeast(starts[i])
                    ends[i] = end
                    if (realWords.isNotEmpty()) {
                        anyRich = true
                        words[i] = realWords
                    } else {
                        words[i] = LyricsTiming.estimateWords(texts[i], starts[i], end)
                        estimated[i] = true
                    }
                }
            }

            val gaps = arrayOfNulls<InstrumentalGap>(n + 1)
            if (synced) {
                if (starts[0] > LyricsTiming.GAP_THRESHOLD_MS) gaps[0] = InstrumentalGap(-1, 0L, starts[0])
                for (i in 0 until n - 1) {
                    if (starts[i + 1] - ends[i] > LyricsTiming.GAP_THRESHOLD_MS) {
                        gaps[i + 1] = InstrumentalGap(i, ends[i], starts[i + 1])
                    }
                }
            }

            val effectiveType = when {
                !synced -> LyricsSyncType.UNSYNCED
                anyRich -> LyricsSyncType.SYLLABLE_SYNCED
                else -> LyricsSyncType.LINE_SYNCED
            }
            val effectiveConfidence = if (!synced) LyricsConfidence.UNSYNCED else confidence
            return LyricsDoc(
                trackKey = trackKey,
                provider = provider,
                syncType = effectiveType,
                confidence = effectiveConfidence,
                isRtl = detectRtl(texts),
                startMs = starts,
                endMs = ends,
                text = texts,
                roman = roman,
                words = words,
                wordTimingsEstimated = estimated,
                gaps = gaps
            )
        }

        fun fromResult(
            result: LyricsResult,
            trackKey: String,
            confidence: LyricsConfidence = LyricsConfidence.APPROX
        ): LyricsDoc = build(trackKey, result.provider, result.syncType, confidence, result.lines)

        private fun detectRtl(texts: Array<String>): Boolean {
            var rtl = 0
            var letters = 0
            for (t in texts) for (ch in t) {
                if (!ch.isLetter()) continue
                letters++
                val dir = Character.getDirectionality(ch)
                if (dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT || dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC) rtl++
            }
            return letters > 0 && rtl * 2 > letters
        }
    }
}
