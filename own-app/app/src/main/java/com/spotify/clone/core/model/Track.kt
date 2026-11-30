package com.spotify.clone.core.model

data class Track(
    val id: String,
    val title: String,
    val artistName: String,
    val albumName: String,
    val coverArtUrl: String,
    val durationMs: Long,
    val mediaUri: String,
    val isExplicit: Boolean = false,
    val isFavorite: Boolean = false,
    val lyrics: List<LyricLine> = emptyList(),
    val lyricsSyncType: LyricsSyncType = LyricsSyncType.LINE_SYNCED,
    val genre: String = "All",
    val releaseYear: String = "",
    val playCountHint: Long = 0L,
    val badgeLabel: String? = null
)

/**
 * [SYLLABLE_SYNCED] is the "rich" (word/syllable level) sync type: lines carry [LyricLine.wordTimings].
 * Plain lyrics are always [UNSYNCED]; timings are never fabricated.
 */
enum class LyricsSyncType {
    NONE,
    UNSYNCED,
    LINE_SYNCED,
    SYLLABLE_SYNCED
}

/**
 * One word or syllable span inside a [LyricLine]. Spans partition the line text left to right:
 * [numChars] is the number of UTF-16 units the span consumes (trailing whitespace belongs to the span).
 */
data class WordTiming(
    val startMs: Long,
    val endMs: Long,
    val numChars: Int
)

/**
 * [durationMs] > 0 means an explicit line end (start + duration) known from the source; 0 means unknown.
 * [wordTimings] is empty unless the source carried word/syllable times (Enhanced LRC).
 */
data class LyricLine(
    val timestampMs: Long,
    val words: String,
    val romanized: String? = null,
    val durationMs: Long = 0L,
    val wordTimings: List<WordTiming> = emptyList()
) {
    val startTimeMs: Long get() = timestampMs
    val subScript: String? get() = romanized
    val hasWordTimings: Boolean get() = wordTimings.isNotEmpty()
}

data class LyricsResult(
    val syncType: LyricsSyncType,
    val lines: List<LyricLine>,
    val provider: String = "Spotify / LRCLIB"
) {
    val hasRomanized: Boolean
        get() = lines.any { !it.romanized.isNullOrBlank() && it.romanized != it.words }
}
