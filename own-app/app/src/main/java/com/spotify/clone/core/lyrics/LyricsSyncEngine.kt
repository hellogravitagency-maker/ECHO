package com.spotify.clone.core.lyrics

import com.spotify.clone.core.model.LyricLine
import com.spotify.clone.core.model.LyricsResult
import com.spotify.clone.core.model.LyricsSyncType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Lyrics timing core.
 *
 * - Active line: binary search for the last line whose start <= position + lookahead.
 * - [LyricsPlayhead]: per-document cursor driven by a [PositionClock]; publishes the active line as a
 *   `StateFlow<Int>` that only changes when the line changes, plus cheap per-frame word progress.
 * - Plain lyrics stay unsynced. Nothing in this object invents timestamps.
 */
object LyricsSyncEngine {

    /** Show a line slightly early to cover render latency (design value; tunable per device). */
    const val DEFAULT_LOOKAHEAD_MS = 150L

    private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\s]")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val VOWEL_GROUP_REGEX = Regex("[aeiouy]+")

    // ---------------------------------------------------------------- active line

    /** First index whose start is strictly greater than [t]. [startMs] must be ascending. */
    fun upperBound(startMs: LongArray, t: Long): Int {
        var lo = 0
        var hi = startMs.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (startMs[mid] > t) hi = mid else lo = mid + 1
        }
        return lo
    }

    /**
     * Index of the last line with `start <= positionMs + lookaheadMs`.
     * Before the first line: 0 when [clampToFirst], else -1 (pre-roll). After the last line: the last line.
     * Duplicate start times resolve to the last of the duplicates. Returns -1 for an empty array.
     */
    fun activeLineIndex(
        startMs: LongArray,
        positionMs: Long,
        lookaheadMs: Long = DEFAULT_LOOKAHEAD_MS,
        clampToFirst: Boolean = true
    ): Int {
        if (startMs.isEmpty()) return -1
        val idx = upperBound(startMs, positionMs + lookaheadMs) - 1
        return if (clampToFirst) idx.coerceAtLeast(0) else idx
    }

    /** List overload for UI code that still holds `List<LyricLine>`. -1 when the lines carry no timestamps. */
    fun activeLineIndex(
        lines: List<LyricLine>,
        positionMs: Long,
        lookaheadMs: Long = DEFAULT_LOOKAHEAD_MS,
        clampToFirst: Boolean = true
    ): Int {
        if (lines.isEmpty() || lines.first().timestampMs < 0L) return -1
        var lo = 0
        var hi = lines.size
        val t = positionMs + lookaheadMs
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timestampMs > t) hi = mid else lo = mid + 1
        }
        val idx = lo - 1
        return if (clampToFirst) idx.coerceAtLeast(0) else idx
    }

    // ---------------------------------------------------------------- preparation

    /**
     * Fills in Latin transliteration for every line. Never alters timestamps, never rescales and never
     * fabricates sync: plain lyrics come back as [LyricsSyncType.UNSYNCED] with timestamp -1.
     */
    fun prepareEnglishSyncedLyrics(
        result: LyricsResult,
        @Suppress("UNUSED_PARAMETER") trackDurationMs: Long = 0L
    ): LyricsResult {
        if (result.lines.isEmpty()) return result
        val withRoman = result.lines.map { line ->
            val english = toEnglishText(line)
            if (line.romanized == english) line else line.copy(romanized = english)
        }
        val hasTimestamps = result.syncType != LyricsSyncType.UNSYNCED &&
            result.syncType != LyricsSyncType.NONE &&
            withRoman.any { it.timestampMs >= 0L }
        return if (hasTimestamps) {
            result.copy(lines = withRoman.sortedBy { it.timestampMs.coerceAtLeast(0L) })
        } else {
            result.copy(
                syncType = if (result.syncType == LyricsSyncType.NONE) LyricsSyncType.NONE else LyricsSyncType.UNSYNCED,
                lines = withRoman.map { if (it.timestampMs == -1L) it else it.copy(timestampMs = -1L, durationMs = 0L) }
            )
        }
    }

    /**
     * Latin representation of a line: existing romanised text, else on-device transliteration for Indic
     * scripts, else the original text.
     */
    fun toEnglishText(line: LyricLine): String {
        val existingRoman = line.romanized?.trim()
        if (!existingRoman.isNullOrBlank() && !Romanizer.containsIndic(existingRoman)) {
            return existingRoman
        }
        val raw = line.words.trim()
        if (raw.isEmpty()) return ""
        return if (Romanizer.containsIndic(raw)) {
            IndicRomanizer.transliterate(raw).ifBlank { raw }
        } else {
            raw
        }
    }

    /**
     * Compatibility score for old callers. Backed by [LyricsMatcher]: returns a score in roughly 0..103 for
     * an accepted candidate and -1.0 for a rejected one.
     */
    fun scoreCandidateMatch(
        queryTitle: String,
        queryArtist: String,
        targetDurationMs: Long,
        candTitle: String,
        candArtist: String,
        candDurationSec: Double,
        hasSynced: Boolean
    ): Double = LyricsMatcher.evaluate(
        queryTitle, queryArtist, targetDurationMs,
        LyricsMatcher.Candidate(candTitle, candArtist, candDurationSec, hasSynced)
    ).score

    /**
     * Enforces monotonic timestamps, corrects gross track-duration drift (e.g. radio edit vs album),
     * and computes syllable-proportional sweep durations for each synced line.
     */
    @Deprecated("Rescales and force-spaces timestamps (can warp a correct LRC). Not used by the lyrics pipeline; kept for old callers only.")
    fun normalizeSyncedLines(
        lines: List<LyricLine>,
        trackDurationMs: Long
    ): List<LyricLine> {
        val sorted = lines
            .filter { (it.romanized ?: it.words).isNotBlank() }
            .sortedBy { it.timestampMs.coerceAtLeast(0L) }
        if (sorted.isEmpty()) return emptyList()

        // Scale timestamps if LRC span diverges substantially from actual stream duration
        val lastTs = sorted.last().timestampMs
        val firstTs = sorted.first().timestampMs
        val scaledTimestamps: List<Long> = if (
            trackDurationMs > 15_000L &&
            sorted.size >= 5 &&
            lastTs > firstTs &&
            (lastTs > (trackDurationMs * 1.06).toLong() || lastTs < (trackDurationMs * 0.56).toLong())
        ) {
            val targetStart = firstTs.coerceIn(0L, (trackDurationMs * 0.22).toLong())
            val targetEnd = (trackDurationMs * 0.93).toLong().coerceAtLeast(targetStart + 5_000L)
            val sourceSpan = (lastTs - firstTs).coerceAtLeast(1L).toDouble()
            val targetSpan = (targetEnd - targetStart).toDouble()
            sorted.map { line ->
                val frac = (line.timestampMs - firstTs).toDouble() / sourceSpan
                (targetStart + (frac * targetSpan)).roundToLong().coerceIn(0L, trackDurationMs - 800L)
            }
        } else {
            sorted.map { it.timestampMs.coerceAtLeast(0L) }
        }

        // Enforce strictly monotonic increasing timestamps (min 350ms apart)
        val monotonic = LongArray(sorted.size)
        for (i in sorted.indices) {
            val raw = scaledTimestamps[i]
            monotonic[i] = if (i == 0) raw else max(raw, monotonic[i - 1] + 350L)
        }

        // Compute vocal-envelope durations based on syllable count & next entry
        return sorted.mapIndexed { idx, line ->
            val ts = monotonic[idx]
            val text = line.romanized?.takeIf { it.isNotBlank() } ?: line.words
            val estSingMs = (estimateSyllables(text) * 285L).coerceIn(1350L, 7800L)
            val gapToNext = if (idx < sorted.lastIndex) {
                (monotonic[idx + 1] - ts).coerceAtLeast(450L)
            } else if (trackDurationMs > ts + 1200L) {
                (trackDurationMs - ts).coerceIn(1800L, 6500L)
            } else {
                4000L
            }
            val duration = minOf(estSingMs.coerceAtLeast((gapToNext * 0.85f).roundToLong()), gapToNext)
                .coerceIn(900L, 9000L)
            line.copy(timestampMs = ts, durationMs = duration)
        }
    }

    /**
     * Aligns plain (UNSYNCED) lyrics across the track's vocal window using
     * syllable-count and punctuation-cadence weights.
     */
    @Deprecated("Fabricates timestamps. Never used by the lyrics pipeline; kept for old callers only.")
    fun alignUnsyncedLines(
        lines: List<LyricLine>,
        trackDurationMs: Long
    ): List<LyricLine> {
        val cleanLines = lines.filter { (it.romanized ?: it.words).isNotBlank() }
        if (cleanLines.isEmpty()) return emptyList()

        val effectiveDuration = if (trackDurationMs > 20_000L) {
            trackDurationMs
        } else {
            // Sensible fallback duration when player metadata hasn't reported duration yet
            (cleanLines.size * 3400L + 16_000L).coerceIn(90_000L, 260_000L)
        }

        val introMs = (effectiveDuration * 0.075).roundToLong().coerceIn(5_000L, 17_000L)
        val outroMs = (effectiveDuration * 0.065).roundToLong().coerceIn(4_000L, 14_000L)
        val vocalWindowMs = (effectiveDuration - introMs - outroMs).coerceAtLeast(cleanLines.size * 450L)
        val minSliceMs = (vocalWindowMs.toDouble() / cleanLines.size.coerceAtLeast(1)).coerceAtMost(1_050.0)

        val weights = cleanLines.map { line ->
            val text = line.romanized?.takeIf { it.isNotBlank() } ?: line.words
            val syllables = estimateSyllables(text).toDouble()
            val punctuationPause = when {
                text.endsWith("...") || text.endsWith("…") -> 1.8
                text.endsWith("!") || text.endsWith("?") -> 1.2
                text.endsWith(",") -> 0.6
                else -> 0.25
            }
            (syllables + punctuationPause).coerceAtLeast(2.5)
        }

        val totalWeight = weights.sum().coerceAtLeast(1.0)
        var cursorMs = introMs.toDouble()

        return cleanLines.mapIndexed { idx, line ->
            val ts = cursorMs.roundToLong().coerceIn(0L, (effectiveDuration - 1_000L).coerceAtLeast(0L))
            val sliceMs = ((weights[idx] / totalWeight) * vocalWindowMs).coerceAtLeast(minSliceMs)
            cursorMs += sliceMs
            val activeSingMs = (sliceMs * 0.88).roundToLong().coerceIn(400L, 8_500L)
            line.copy(timestampMs = ts, durationMs = activeSingMs)
        }
    }

    private fun estimateSyllables(text: String): Int {
        val cleaned = text.lowercase(java.util.Locale.ROOT).replace(NON_ALNUM_REGEX, " ")
        val words = cleaned.split(WHITESPACE_REGEX).filter { it.isNotBlank() }
        if (words.isEmpty()) return 4
        var total = 0
        for (word in words) {
            val vowelGroups = VOWEL_GROUP_REGEX.findAll(word).count()
            total += max(1, vowelGroups)
        }
        return total.coerceAtLeast(2)
    }
}

/**
 * Cursor over one [LyricsDoc], driven by a [PositionClock]. Not thread-safe: use from one thread
 * (normally main). The flows are safe to collect from anywhere.
 *
 * Usage from Compose:
 * ```
 * val playhead = remember(doc, clock) { LyricsPlayhead(doc, clock, offsetMs = savedOffset) }
 * LaunchedEffect(playhead) { playhead.run() }                 // ticks about 30 times a second, no recomposition
 * val active by playhead.activeIndex.collectAsState()         // changes only when the line changes
 * // inside draw/layout lambdas only:
 * val progress = playhead.charProgress(index)                 // per-frame, allocation free
 * ```
 *
 * Shifted position = clock position + [offsetMs] + [lookaheadMs]. Seeks, pauses and speed changes need no
 * special handling: they change the clock's anchor, the pointer notices and falls back to binary search.
 */
class LyricsPlayhead(
    val doc: LyricsDoc,
    private val clock: PositionClock,
    @Volatile var lookaheadMs: Long = LyricsSyncEngine.DEFAULT_LOOKAHEAD_MS,
    @Volatile var offsetMs: Long = 0L,
    private val clampToFirst: Boolean = true
) {
    private var pointer = UNSET
    private val _activeIndex = MutableStateFlow(if (doc.isSynced) startIndex() else -1)

    /** Active line index. Emits only when it changes. -1 when the document is not synced. */
    val activeIndex: StateFlow<Int> = _activeIndex.asStateFlow()

    private val _gap = MutableStateFlow<InstrumentalGap?>(null)

    /** The instrumental gap currently playing (intro or between lines), or null. Emits on enter/leave. */
    val activeGap: StateFlow<InstrumentalGap?> = _gap.asStateFlow()

    /** Clock position plus user offset plus lookahead. */
    fun shiftedPositionMs(): Long = clock.positionMs() + offsetMs + lookaheadMs

    /** Reads the clock, advances the cursor and publishes changes. O(1) in steady playback. */
    fun tick(): Int {
        if (!doc.isSynced) return -1
        val t = shiftedPositionMs()
        val raw = locate(t)
        pointer = raw
        val shown = if (clampToFirst) raw.coerceAtLeast(0) else raw
        if (_activeIndex.value != shown) _activeIndex.value = shown

        val gap = doc.gapAfter(raw)
        val inGap = gap != null && t >= gap.startMs && t < gap.endMs
        val newGap = if (inGap) gap else null
        if (_gap.value != newGap) _gap.value = newGap
        return shown
    }

    /** Pure lookup at an arbitrary raw clock position; does not touch the cursor or the flows. */
    fun indexAt(rawPositionMs: Long): Int {
        if (!doc.isSynced) return -1
        return LyricsSyncEngine.activeLineIndex(doc.startMs, rawPositionMs + offsetMs, lookaheadMs, clampToFirst)
    }

    /** Char-level progress 0..1 of line [index] (default: the active line) at the current shifted position. */
    fun charProgress(index: Int = _activeIndex.value): Float = doc.charProgress(index, shiftedPositionMs())

    /** Index of the active word within line [index] at the current shifted position. */
    fun wordIndex(index: Int = _activeIndex.value): Int = doc.wordIndexAt(index, shiftedPositionMs())

    /** 0..1 progress through the current instrumental gap, or null when not in one. */
    fun gapProgress(): Float? = _gap.value?.progressAt(shiftedPositionMs())

    /** Suspends forever, calling [tick] every [intervalMs]. Cancel to stop. */
    suspend fun run(intervalMs: Long = 33L) {
        while (true) {
            tick()
            delay(intervalMs)
        }
    }

    private fun startIndex(): Int = if (clampToFirst) 0 else -1

    /** Tests lines `p` and `p + 1` first (steady playback), binary search after a seek. */
    private fun locate(t: Long): Int {
        val s = doc.startMs
        val n = s.size
        val p = pointer
        if (p != UNSET && p >= -1 && p < n) {
            val currentFits = (p < 0 || s[p] <= t) && (p + 1 >= n || s[p + 1] > t)
            if (currentFits) return p
            if (p + 1 < n && s[p + 1] <= t && (p + 2 >= n || s[p + 2] > t)) return p + 1
        }
        return LyricsSyncEngine.upperBound(s, t) - 1
    }

    private companion object {
        const val UNSET = Int.MIN_VALUE
    }
}

