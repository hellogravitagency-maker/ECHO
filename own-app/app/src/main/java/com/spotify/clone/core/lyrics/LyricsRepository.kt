package com.spotify.clone.core.lyrics

import android.text.Html
import android.util.Log
import com.spotify.clone.core.model.LyricLine
import com.spotify.clone.core.model.LyricsResult
import com.spotify.clone.core.model.LyricsSyncType
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * Spotify-Grade Synchronized Lyrics Engine for ECHO.
 *
 * Implements real-time synchronized line tracking based on Spotify's reverse-engineered
 * ColorLyrics architecture (ColorLyricsResponse / LyricsResponse):
 * 1. LINE_SYNCED: True millisecond-level vocal timestamps matching the audio recording.
 * 2. UNSYNCED: Clean static typography for plain lyrics without fabricated timings.
 * 3. NONE: Honest, respectful "Lyrics Unavailable" state without synthetic commentary.
 */
object LyricsRepository {

    private const val TAG = "EchoLyricsRepository"
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private const val MAX_LYRICS_CACHE_ENTRIES = 60

    private val rawMemoryCache: MutableMap<String, LyricsResult> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, LyricsResult>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsResult>?): Boolean =
                size > MAX_LYRICS_CACHE_ENTRIES
        }
    )
    private val lrcTagPattern = Pattern.compile("\\[(\\d{1,3}):(\\d{2}(?:\\.\\d{1,3})?)]")
    private val CLEAN_PARENS_REGEX = Regex("(?i)\\(.*?\\)|\\[.*?\\]")
    private val CLEAN_FROM_REGEX = Regex("(?i)\\s*-\\s*from\\s+\"?.*$")
    private val CLEAN_NOISE_REGEX = Regex("(?i)\\b(official\\s*video|official\\s*audio|lyric\\s*video|full\\s*video|lyrical|video|audio|lyrics|4k|hd|remastered|remaster)\\b")
    private val ID3_HEADER_REGEX = Regex("^\\[[a-zA-Z]+:.*?\\]$")

    private fun JSONObject.safeOptString(key: String, fallback: String = ""): String {
        if (isNull(key)) return fallback
        val value = optString(key, fallback).trim()
        return if (value.isEmpty() || value.equals("null", ignoreCase = true)) fallback else value
    }

    /**
     * Instantly retrieves cached or curated English-normalized synced lyrics if available (synchronous).
     */
    fun getCachedLyrics(track: Track, durationHintMs: Long = track.durationMs): LyricsResult {
        val effectiveDuration = maxOf(track.durationMs, durationHintMs)
        val cacheKey = getCacheKey(track)
        rawMemoryCache[cacheKey]?.let { raw ->
            return LyricsSyncEngine.prepareEnglishSyncedLyrics(raw, effectiveDuration)
        }

        // Check curated catalog
        LyricsCatalog.findCuratedLyrics(track.id, track.title)?.let { lines ->
            val rawResult = LyricsResult(LyricsSyncType.LINE_SYNCED, enrichDurations(lines), "Echo Verified Studio Sync")
            rawMemoryCache[cacheKey] = rawResult
            return LyricsSyncEngine.prepareEnglishSyncedLyrics(rawResult, effectiveDuration)
        }

        // Check if track object already has rich lyrics
        if (track.lyrics.isNotEmpty()) {
            val enriched = if (track.lyricsSyncType == LyricsSyncType.LINE_SYNCED) enrichDurations(track.lyrics) else track.lyrics
            val rawResult = LyricsResult(track.lyricsSyncType, enriched, "Embedded Metadata")
            rawMemoryCache[cacheKey] = rawResult
            return LyricsSyncEngine.prepareEnglishSyncedLyrics(rawResult, effectiveDuration)
        }

        return LyricsResult(LyricsSyncType.NONE, emptyList(), "")
    }

    /**
     * Resolves full lyrics asynchronously across authoritative tiers, normalizes every line
     * to English, and applies algorithmic vocal synchronization when timestamps are missing or drifted.
     */
    suspend fun getOrFetchLyrics(track: Track, durationHintMs: Long = track.durationMs): LyricsResult = withContext(Dispatchers.IO) {
        val effectiveDuration = maxOf(track.durationMs, durationHintMs)
        val cacheKey = getCacheKey(track)
        rawMemoryCache[cacheKey]?.let { raw ->
            return@withContext LyricsSyncEngine.prepareEnglishSyncedLyrics(raw, effectiveDuration)
        }

        // Tier 1: Curated Studio Catalog
        LyricsCatalog.findCuratedLyrics(track.id, track.title)?.let { lines ->
            val rawResult = LyricsResult(LyricsSyncType.LINE_SYNCED, enrichDurations(lines), "Echo Verified Studio Sync")
            rawMemoryCache[cacheKey] = rawResult
            return@withContext LyricsSyncEngine.prepareEnglishSyncedLyrics(rawResult, effectiveDuration)
        }

        // Tier 2: LRCLIB API (Global Synced Lyrics Engine)
        try {
            val lrclibResult = fetchFromLrclib(track)
            if (lrclibResult != null && lrclibResult.lines.isNotEmpty()) {
                rawMemoryCache[cacheKey] = lrclibResult
                val syncedEnglish = LyricsSyncEngine.prepareEnglishSyncedLyrics(lrclibResult, effectiveDuration)
                Log.d(TAG, "Loaded ${syncedEnglish.lines.size} lines (${syncedEnglish.syncType}) from LRCLIB for '${track.title}'")
                return@withContext syncedEnglish
            }
        } catch (e: Exception) {
            Log.d(TAG, "LRCLIB lookup failed for '${track.title}': ${e.message}")
        }

        // Tier 3: JioSaavn Lyrics API + Algorithmic Sync & Romanization
        if (track.id.startsWith("saavn_")) {
            try {
                val saavnLines = fetchFromSaavn(track)
                if (saavnLines.isNotEmpty()) {
                    Log.d(TAG, "Loaded ${saavnLines.size} lines from Saavn for '${track.title}'")
                    val rawResult = LyricsResult(LyricsSyncType.UNSYNCED, saavnLines, "JioSaavn")
                    rawMemoryCache[cacheKey] = rawResult
                    return@withContext LyricsSyncEngine.prepareEnglishSyncedLyrics(rawResult, effectiveDuration)
                }
            } catch (e: Exception) {
                Log.d(TAG, "Saavn lyrics lookup failed for '${track.title}': ${e.message}")
            }
        }

        // Tier 4: Existing track embedded lyrics if present
        if (track.lyrics.isNotEmpty()) {
            val rawResult = LyricsResult(track.lyricsSyncType, track.lyrics, "Embedded Metadata")
            rawMemoryCache[cacheKey] = rawResult
            return@withContext LyricsSyncEngine.prepareEnglishSyncedLyrics(rawResult, effectiveDuration)
        }

        // Tier 5: Honest Unavailable State (do not cache transient misses in rawMemoryCache)
        return@withContext LyricsResult(LyricsSyncType.NONE, emptyList(), "")
    }

    private fun getCacheKey(track: Track): String {
        return "${cleanQuery(track.title).lowercase()}_${cleanQuery(track.artistName).lowercase()}"
    }

    private fun cleanQuery(input: String): String {
        return input
            .replace(CLEAN_PARENS_REGEX, "")
            .replace(CLEAN_FROM_REGEX, "")
            .replace(CLEAN_NOISE_REGEX, "")
            .trim()
    }

    private fun fetchFromLrclib(track: Track): LyricsResult? {
        val cleanTitle = cleanQuery(track.title)
        val primaryArtist = track.artistName.split(",", "&", "feat", "Feat").firstOrNull()?.trim() ?: track.artistName

        // Strategy A: Exact metadata match via /api/get
        var getConn: HttpURLConnection? = null
        try {
            val getUrl = buildString {
                append("https://lrclib.net/api/get?")
                append("track_name=").append(URLEncoder.encode(cleanTitle, "UTF-8"))
                append("&artist_name=").append(URLEncoder.encode(primaryArtist, "UTF-8"))
                if (track.durationMs > 10000L) {
                    append("&duration=").append(track.durationMs / 1000L)
                }
            }

            getConn = (URL(getUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6000
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
            }

            if (getConn.responseCode == 200) {
                val respText = com.spotify.clone.core.data.NetworkSecurity.readBoundedText(getConn.inputStream)
                val json = JSONObject(respText)
                val synced = json.safeOptString("syncedLyrics")
                if (synced.isNotBlank()) {
                    val parsed = parseLrc(synced)
                    if (parsed.isNotEmpty()) {
                        return LyricsResult(LyricsSyncType.LINE_SYNCED, parsed, "LRCLIB Synced")
                    }
                }
                val plain = json.safeOptString("plainLyrics")
                if (plain.isNotBlank()) {
                    val plainLines = parsePlainLyrics(plain)
                    if (plainLines.isNotEmpty()) {
                        return LyricsResult(LyricsSyncType.UNSYNCED, plainLines, "LRCLIB Plain")
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "LRCLIB /api/get error: ${e.message}")
        } finally {
            getConn?.disconnect()
        }

        // Strategy B & C: Full text query via /api/search (title + artist, then title-only fallback)
        val queries = listOf("$cleanTitle $primaryArtist".trim(), cleanTitle).distinct().filter { it.isNotBlank() }
        for (query in queries) {
            var searchConn: HttpURLConnection? = null
            try {
                val searchUrl = "https://lrclib.net/api/search?q=" + URLEncoder.encode(query, "UTF-8")
                searchConn = (URL(searchUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 7000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", USER_AGENT)
                }

                if (searchConn.responseCode == 200) {
                    val respText = com.spotify.clone.core.data.NetworkSecurity.readBoundedText(searchConn.inputStream)
                    val array = JSONArray(respText)
                    var bestResult: LyricsResult? = null
                    var bestScore = Double.NEGATIVE_INFINITY

                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        val synced = item.safeOptString("syncedLyrics")
                        val plain = item.safeOptString("plainLyrics")
                        if (synced.isBlank() && plain.isBlank()) continue

                        val score = LyricsSyncEngine.scoreCandidateMatch(
                            queryTitle = cleanTitle,
                            queryArtist = primaryArtist,
                            targetDurationMs = track.durationMs,
                            candTitle = item.safeOptString("trackName"),
                            candArtist = item.safeOptString("artistName"),
                            candDurationSec = item.optDouble("duration", 0.0),
                            hasSynced = synced.isNotBlank()
                        )
                        if (score > bestScore) {
                            val candidate = if (synced.isNotBlank()) {
                                val parsed = parseLrc(synced)
                                if (parsed.isNotEmpty()) LyricsResult(LyricsSyncType.LINE_SYNCED, parsed, "LRCLIB Synced") else null
                            } else {
                                val plainLines = parsePlainLyrics(plain)
                                if (plainLines.isNotEmpty()) LyricsResult(LyricsSyncType.UNSYNCED, plainLines, "LRCLIB") else null
                            }
                            if (candidate != null) {
                                bestScore = score
                                bestResult = candidate
                            }
                        }
                    }
                    if (bestResult != null && bestScore >= 12.0) {
                        return bestResult
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "LRCLIB /api/search error: ${e.message}")
            } finally {
                searchConn?.disconnect()
            }
        }

        return null
    }

    private fun fetchFromSaavn(track: Track): List<LyricLine> {
        val saavnSongId = URLEncoder.encode(track.id.removePrefix("saavn_").trim(), "UTF-8")
        if (saavnSongId.isBlank()) return emptyList()
        val urlStr = "https://www.jiosaavn.com/api.php?__call=lyrics.getLyrics&ctx=web6dot0&api_version=4&_format=json&_marker=0&lyrics_id=$saavnSongId"

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6000
                requestMethod = "GET"
                setRequestProperty("Referer", "https://www.jiosaavn.com/")
                setRequestProperty("User-Agent", USER_AGENT)
            }

            if (conn.responseCode != 200) return emptyList()

            val response = com.spotify.clone.core.data.NetworkSecurity.readBoundedText(conn.inputStream)
            val json = JSONObject(response)
            val rawLyrics = json.safeOptString("lyrics")
            if (rawLyrics.isBlank()) return emptyList()

            val cleanLyrics = Html.fromHtml(rawLyrics, Html.FROM_HTML_MODE_LEGACY).toString()
            parsePlainLyrics(cleanLyrics)
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Parses standard LRC format strings ([mm:ss.xx] words) into timestamped LyricLine objects.
     * Supports multiple timestamp tags per line, millisecond precision, and ignores metadata headers.
     */
    fun parseLrc(lrcContent: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        val rawLines = lrcContent.split("\n", "\r\n")

        for (line in rawLines) {
            val trimmed = line.trim()
            if (trimmed.isBlank()) continue
            // Skip ID3 tags like [ar:...], [ti:...], [al:...]
            if (trimmed.matches(ID3_HEADER_REGEX)) continue

            val timestamps = mutableListOf<Long>()
            val matcher = lrcTagPattern.matcher(trimmed)
            while (matcher.find()) {
                val minStr = matcher.group(1) ?: continue
                val secStr = matcher.group(2) ?: continue
                val minutes = minStr.toLongOrNull() ?: 0L
                val seconds = secStr.toDoubleOrNull() ?: 0.0
                timestamps.add((minutes * 60L * 1000L) + kotlin.math.round(seconds * 1000.0).toLong())
            }

            if (timestamps.isNotEmpty()) {
                val words = lrcTagPattern.matcher(trimmed).replaceAll("").trim()
                if (words.isNotBlank()) {
                    for (ts in timestamps) {
                        lines.add(LyricLine(ts, words))
                    }
                }
            }
        }

        return enrichDurations(lines.sortedBy { it.timestampMs })
    }

    /**
     * Calculates authentic line duration in milliseconds from consecutive line timestamps.
     * Essential for high-fidelity progressive karaoke sweep rendering.
     */
    fun enrichDurations(lines: List<LyricLine>): List<LyricLine> {
        if (lines.isEmpty()) return lines
        return lines.mapIndexed { index, line ->
            if (line.durationMs > 0L) {
                line
            } else {
                val nextTimestamp = if (index < lines.size - 1) lines[index + 1].timestampMs else (line.timestampMs + 4000L)
                val duration = (nextTimestamp - line.timestampMs).coerceIn(1200L, 9500L)
                line.copy(durationMs = duration)
            }
        }
    }

    /**
     * Parses plain un-synchronized lyrics into LyricLine items with -1 timestamp.
     */
    fun parsePlainLyrics(plainLyrics: String): List<LyricLine> {
        return plainLyrics.split("\n", "\r\n")
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("[") }
            .map { LyricLine(-1L, it) }
    }

    /**
     * Translates lyric lines into [targetLanguage] via [LyricsTranslationService].
     */
    suspend fun translateLyrics(
        track: Track,
        lines: List<LyricLine>,
        targetLanguage: LyricsTargetLanguage
    ): Map<Int, String> = LyricsTranslationService.translateLines(track.id, lines, targetLanguage)

    /**
     * Identifies instrumental breaks (gaps >= [minGapMs] between consecutive lyric lines).
     * Returns a map from line index (after which the break occurs) to break duration in ms.
     */
    fun findInstrumentalBreaks(
        lines: List<LyricLine>,
        minGapMs: Long = 5000L
    ): Map<Int, Long> {
        if (lines.size < 2) return emptyMap()
        val breaks = mutableMapOf<Int, Long>()
        for (i in 0 until lines.lastIndex) {
            val currentEnd = lines[i].timestampMs + lines[i].durationMs.coerceAtLeast(1500L)
            val nextStart = lines[i + 1].timestampMs
            val gap = nextStart - currentEnd
            if (gap >= minGapMs) {
                breaks[i] = gap
            }
        }
        return breaks
    }
}
