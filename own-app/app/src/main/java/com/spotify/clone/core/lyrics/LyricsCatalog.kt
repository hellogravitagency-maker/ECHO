package com.spotify.clone.core.lyrics

import com.spotify.clone.core.model.LyricLine

/**
 * Empty stub. The hard-coded lyric text that used to live here was removed (likely copyrighted, partly
 * invented timestamps). Lyrics now come only from runtime providers (LRCLIB ...) or user `.lrc` files.
 *
 * The five `lyrics*` properties exist solely so `SearchRankingEngine.searchLyricsMatches` still compiles;
 * delete them together with that lookup table.
 */
@Deprecated("No embedded lyrics. Remove together with SearchRankingEngine's catalogByKey table.")
object LyricsCatalog {
    val lyricsChuttamalle: List<LyricLine> = emptyList()
    val lyricsFearSong: List<LyricLine> = emptyList()
    val lyricsDaavudi: List<LyricLine> = emptyList()
    val lyricsAyudhaPooja: List<LyricLine> = emptyList()
    val lyricsPushpaPushpa: List<LyricLine> = emptyList()

    fun findCuratedLyrics(@Suppress("UNUSED_PARAMETER") trackId: String, @Suppress("UNUSED_PARAMETER") title: String): List<LyricLine>? = null
}
