package com.spotify.clone.core.lyrics

import android.content.Context
import android.text.Html
import android.util.Log
import com.spotify.clone.core.data.NetworkSecurity
import com.spotify.clone.core.model.LyricLine
import com.spotify.clone.core.model.LyricsResult
import com.spotify.clone.core.model.LyricsSyncType
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Lyrics resolution for ECHO.
 *
 * Provider order (first hit wins): memory LRU, disk cache, LRCLIB (`/api/get`, then `/api/search`),
 * JioSaavn (plain text), embedded track lyrics. Every network candidate must pass [LyricsMatcher].
 *
 * Honesty rules:
 * - Plain lyrics stay [LyricsSyncType.UNSYNCED]; timestamps are never invented.
 * - Provider labels are the real source (no "Verified", no "Synced" suffix).
 * - A miss is negative-cached (24 h) only when every provider answered "not found"; network errors are not.
 *
 * Concurrent requests for one track id share a single fetch, so a duration update or a recomposition
 * never starts a second lookup. Call [init] once at startup to enable the disk cache; without it the
 * repository works from memory only.
 */
object LyricsRepository {

    private const val TAG = "EchoLyricsRepository"

    /** LRCLIB asks clients to identify themselves. Generic app name only. */
    const val USER_AGENT = "ECHO-Music/2.5 (Android)"
    private const val SAAVN_USER_AGENT = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36"
    private const val MAX_MEMORY_ENTRIES = 60
    private const val NEGATIVE_TTL_MS = LyricsDiskCache.DEFAULT_NEGATIVE_TTL_MS

    private val memory: MutableMap<String, LyricsDoc> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, LyricsDoc>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsDoc>?): Boolean =
                size > MAX_MEMORY_ENTRIES
        }
    )
    private val negativeMemory = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap<String, Deferred<LyricsDoc>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var disk: LyricsDiskCache? = null

    private val providers: List<LyricsProvider> = listOf(LrclibProvider, SaavnProvider)

    private val SEARCH_TITLE_NOISE = Regex(
        "(?i)\\s*\\((?:feat|ft|from|with)\\b[^)]*\\)|\\s*[-–—]\\s*from\\s+.*$|\\s*\\[[^\\]]*\\]"
    )

    /** Enables the disk cache (`filesDir/lyrics`) and persistent per-track offsets. Safe to call repeatedly. */
    fun init(context: Context) {
        if (disk == null) disk = LyricsDiskCache(File(context.applicationContext.filesDir, "lyrics"))
        LyricsOffsetStore.init(context)
    }

    // ------------------------------------------------------------------ public API

    /** Instant, main-thread-safe lookup: memory cache and embedded lyrics only. NONE result if unknown. */
    fun getCachedLyrics(track: Track, durationHintMs: Long = track.durationMs): LyricsResult {
        val dur = maxOf(track.durationMs, durationHintMs)
        val key = keyFor(track, dur)
        return (memory[key] ?: memory[keyFor(track)])?.toResult()
            ?: embeddedDoc(track, key)?.also { memory[key] = it }?.toResult()
            ?: LyricsResult(LyricsSyncType.NONE, emptyList(), "")
    }

    /** Memory-cached document for [track], if any. Never blocks. */
    fun cachedDoc(track: Track, durationHintMs: Long = track.durationMs): LyricsDoc? {
        val dur = maxOf(track.durationMs, durationHintMs)
        return memory[keyFor(track, dur)] ?: memory[keyFor(track)]
    }

    /** Resolves lyrics through every tier. Same shape the UI already consumes. */
    suspend fun getOrFetchLyrics(track: Track, durationHintMs: Long = track.durationMs): LyricsResult =
        getLyricsDoc(track, durationHintMs).toResult()

    /** Resolves the immutable [LyricsDoc]. Concurrent calls for the same track share one fetch. */
    suspend fun getLyricsDoc(track: Track, durationHintMs: Long = track.durationMs): LyricsDoc {
        val effectiveDuration = maxOf(track.durationMs, durationHintMs)
        val key = keyFor(track, effectiveDuration)
        cachedDoc(track, effectiveDuration)?.let { return it }
        val inFlightKey = "${track.id}|$key"
        val fresh = scope.async(start = CoroutineStart.LAZY) { resolve(track, effectiveDuration, key) }
        val existing = inFlight.putIfAbsent(inFlightKey, fresh)
        if (existing != null) {
            fresh.cancel()
            return existing.await()
        }
        fresh.invokeOnCompletion { inFlight.remove(inFlightKey, fresh) }
        fresh.start()
        return fresh.await()
    }

    /**
     * Stores user-supplied `.lrc` (or plain text) as the lyrics of [track], replacing any cached result.
     * Returns the document (empty if [content] has no usable lines).
     */
    suspend fun importLrc(track: Track, content: String): LyricsDoc = withContext(Dispatchers.IO) {
        val key = keyFor(track)
        val parsed = LrcParser.parse(content)
        val doc = if (parsed.lines.isNotEmpty()) {
            LyricsDoc.build(key, "Local file", LyricsSyncType.LINE_SYNCED, LyricsConfidence.EXACT, parsed.lines)
        } else {
            LyricsDoc.build(key, "Local file", LyricsSyncType.UNSYNCED, LyricsConfidence.UNSYNCED, parsePlainLyrics(content))
        }
        if (!doc.isEmpty) {
            store(key, doc)
            negativeMemory.remove(key)
        }
        doc
    }

    /** Drops memory, negative and disk caches (used by "reset app" and the cache-clear action). */
    fun clearCaches() {
        memory.clear()
        negativeMemory.clear()
        LyricsTranslationService.clearCache()
        val diskCache = disk ?: return
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            scope.launch { diskCache.clear() }
        } else {
            diskCache.clear()
        }
    }

    /** Translation passthrough kept for the UI. Off-device translation is opt-in, see [LyricsTranslationService]. */
    suspend fun translateLyrics(
        track: Track,
        lines: List<LyricLine>,
        targetLanguage: LyricsTargetLanguage
    ): Map<Int, String> = LyricsTranslationService.translateLines(track.id, lines, targetLanguage)

    // ------------------------------------------------------------------ parsing helpers (legacy API)

    /** Parses LRC into lines. Line durations are filled (stated end, else gap to the next line, capped). */
    fun parseLrc(lrcContent: String): List<LyricLine> = enrichDurations(LrcParser.parse(lrcContent).lines)

    /** Fills unknown line durations from the next timestamp (1.2 to 9.5 s). Display helper only. */
    fun enrichDurations(lines: List<LyricLine>): List<LyricLine> {
        if (lines.isEmpty()) return lines
        return lines.mapIndexed { index, line ->
            if (line.durationMs > 0L) {
                line
            } else {
                val nextTimestamp = if (index < lines.size - 1) lines[index + 1].timestampMs else (line.timestampMs + 4000L)
                line.copy(durationMs = (nextTimestamp - line.timestampMs).coerceIn(1200L, 9500L))
            }
        }
    }

    /** Plain lyrics: one line per text row, section headers like `[Chorus]` dropped, timestamp -1. */
    fun parsePlainLyrics(plainLyrics: String): List<LyricLine> =
        plainLyrics.split("\r\n", "\n", "\r")
            .map { it.trim().trimStart('\uFEFF') }
            .filter { it.isNotBlank() && !it.startsWith("[") }
            .map { LyricLine(-1L, it) }

    /**
     * Instrumental breaks between consecutive lines: map from line index (the line before the break) to the
     * silent gap in ms. Gaps of at least [minGapMs]. The intro is not included; use [LyricsDoc.gapAfter] (-1).
     */
    fun findInstrumentalBreaks(lines: List<LyricLine>, minGapMs: Long = 5000L): Map<Int, Long> {
        if (lines.size < 2 || lines.first().timestampMs < 0L) return emptyMap()
        val breaks = mutableMapOf<Int, Long>()
        for (i in 0 until lines.lastIndex) {
            val start = lines[i].timestampMs
            val next = lines[i + 1].timestampMs
            val end = if (lines[i].durationMs > 0L) start + lines[i].durationMs
            else LyricsTiming.estimateLineEnd(start, next, lines[i].words)
            val gap = next - end
            if (gap >= minGapMs) breaks[i] = gap
        }
        return breaks
    }

    // ------------------------------------------------------------------ resolution

    private fun keyFor(track: Track, durationMs: Long = track.durationMs): String =
        LyricsMatcher.trackKey(track.title, track.artistName, durationMs)

    private suspend fun resolve(track: Track, durationMs: Long, key: String = keyFor(track, durationMs)): LyricsDoc = withContext(Dispatchers.IO) {
        memory[key]?.let { return@withContext it }
        disk?.read(key)?.let { memory[key] = it; return@withContext it }

        var definitiveMiss = true
        if (!isNegative(key)) {
            for (provider in providers) {
                val outcome = try {
                    provider.fetch(track, durationMs)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ProviderOutcome.Failed(e.message ?: e.javaClass.simpleName)
                }
                when (outcome) {
                    is ProviderOutcome.Found -> {
                        val r = outcome.result
                        val doc = LyricsDoc.build(key, r.provider, r.syncType, outcome.confidence, r.lines)
                        if (!doc.isEmpty) {
                            store(key, doc)
                            Log.d(TAG, "Loaded ${doc.size} lines (${doc.syncType}) from ${doc.provider} for '${track.title}'")
                            return@withContext doc
                        }
                    }
                    ProviderOutcome.NotFound -> Unit
                    is ProviderOutcome.Failed -> {
                        definitiveMiss = false
                        Log.d(TAG, "${provider.name} failed for '${track.title}': ${outcome.reason}")
                    }
                }
            }
        }

        embeddedDoc(track, key)?.let { memory[key] = it; return@withContext it }

        if (definitiveMiss) markNegative(key)
        LyricsDoc.EMPTY
    }

    private fun embeddedDoc(track: Track, key: String): LyricsDoc? {
        if (track.lyrics.isEmpty()) return null
        val doc = LyricsDoc.build(key, "Embedded", track.lyricsSyncType, LyricsConfidence.APPROX, track.lyrics)
        return doc.takeIf { !it.isEmpty }
    }

    private fun store(key: String, doc: LyricsDoc) {
        memory[key] = doc
        disk?.write(key, doc)
    }

    private fun isNegative(key: String): Boolean {
        val until = negativeMemory[key]
        if (until != null) {
            if (System.currentTimeMillis() < until) return true
            negativeMemory.remove(key)
        }
        if (disk?.isNegative(key) == true) {
            negativeMemory[key] = System.currentTimeMillis() + NEGATIVE_TTL_MS
            return true
        }
        return false
    }

    private fun markNegative(key: String) {
        negativeMemory[key] = System.currentTimeMillis() + NEGATIVE_TTL_MS
        disk?.writeNegative(key)
    }

    // ------------------------------------------------------------------ providers

    private fun JSONObject.safeOptString(key: String, fallback: String = ""): String {
        if (isNull(key)) return fallback
        val value = optString(key, fallback).trim()
        return if (value.isEmpty() || value.equals("null", ignoreCase = true)) fallback else value
    }

    private fun searchTitle(title: String): String = title.replace(SEARCH_TITLE_NOISE, "").trim().ifEmpty { title.trim() }

    private fun openGet(url: String, connectMs: Int, readMs: Int): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectMs
            readTimeout = readMs
            requestMethod = "GET"
            setRequestProperty("User-Agent", USER_AGENT)
        }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private object LrclibProvider : LyricsProvider {
        override val name = "LRCLIB"

        override suspend fun fetch(track: Track, durationMs: Long): ProviderOutcome {
            val title = searchTitle(track.title)
            val artist = LyricsMatcher.primaryArtist(track.artistName)
            if (title.isBlank()) return ProviderOutcome.NotFound
            var failed = false

            // A: exact lookup.
            var conn: HttpURLConnection? = null
            try {
                val url = buildString {
                    append("https://lrclib.net/api/get?track_name=").append(enc(title))
                    append("&artist_name=").append(enc(artist))
                    if (track.albumName.isNotBlank()) append("&album_name=").append(enc(track.albumName))
                    if (durationMs >= LyricsMatcher.RELIABLE_DURATION_MS) append("&duration=").append(durationMs / 1000L)
                }
                conn = openGet(url, 5000, 6000)
                when (conn.responseCode) {
                    200 -> {
                        val item = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                        toFound(track, durationMs, listOf(item))?.let { return it }
                    }
                    404 -> Unit
                    else -> failed = true
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "LRCLIB /api/get error: ${e.message}")
                failed = true
            } finally {
                conn?.disconnect()
            }

            // B: search, gated by the matcher. No title-only query: it only finds look-alikes.
            val queries = listOf(
                "track_name=${enc(title)}&artist_name=${enc(artist)}",
                "q=${enc("$title $artist".trim())}"
            ).distinct()
            for (q in queries) {
                var c: HttpURLConnection? = null
                try {
                    c = openGet("https://lrclib.net/api/search?$q", 6000, 7000)
                    when (c.responseCode) {
                        200 -> {
                            val array = JSONArray(c.inputStream.use { NetworkSecurity.readBoundedText(it) })
                            val items = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                            toFound(track, durationMs, items)?.let { return it }
                        }
                        404 -> Unit
                        else -> failed = true
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TAG, "LRCLIB /api/search error: ${e.message}")
                    failed = true
                } finally {
                    c?.disconnect()
                }
            }
            return if (failed) ProviderOutcome.Failed("LRCLIB request failed") else ProviderOutcome.NotFound
        }

        /** Picks the best matcher-approved item that actually has lyrics. */
        private fun toFound(track: Track, durationMs: Long, items: List<JSONObject>): ProviderOutcome.Found? {
            val usable = items.filter {
                !it.optBoolean("instrumental", false) &&
                    (it.safeOptString("syncedLyrics").isNotBlank() || it.safeOptString("plainLyrics").isNotBlank())
            }
            if (usable.isEmpty()) return null
            val candidates = usable.map {
                LyricsMatcher.Candidate(
                    title = it.safeOptString("trackName"),
                    artist = it.safeOptString("artistName"),
                    durationSec = if (it.isNull("duration")) null else it.optDouble("duration", 0.0),
                    hasSynced = it.safeOptString("syncedLyrics").isNotBlank(),
                    album = it.safeOptString("albumName")
                )
            }
            val (index, match) = LyricsMatcher.selectBest(track.title, track.artistName, durationMs, candidates) ?: return null
            val item = usable[index]

            val synced = item.safeOptString("syncedLyrics")
            if (synced.isNotBlank()) {
                val parsed = LrcParser.parse(synced)
                if (parsed.lines.isNotEmpty()) {
                    val type = if (parsed.hasWordTimings) LyricsSyncType.SYLLABLE_SYNCED else LyricsSyncType.LINE_SYNCED
                    return ProviderOutcome.Found(LyricsResult(type, parsed.lines, "LRCLIB"), match.confidence)
                }
            }
            val plain = parsePlainLyrics(item.safeOptString("plainLyrics"))
            if (plain.isNotEmpty()) {
                return ProviderOutcome.Found(LyricsResult(LyricsSyncType.UNSYNCED, plain, "LRCLIB"), LyricsConfidence.UNSYNCED)
            }
            return null
        }
    }

    private object SaavnProvider : LyricsProvider {
        override val name = "JioSaavn"

        override suspend fun fetch(track: Track, durationMs: Long): ProviderOutcome {
            if (!track.id.startsWith("saavn_")) return ProviderOutcome.NotFound
            val songId = enc(track.id.removePrefix("saavn_").trim())
            if (songId.isBlank()) return ProviderOutcome.NotFound
            val url = "https://www.jiosaavn.com/api.php?__call=lyrics.getLyrics&ctx=web6dot0&api_version=4&_format=json&_marker=0&lyrics_id=$songId"
            var conn: HttpURLConnection? = null
            return try {
                conn = openGet(url, 5000, 6000).apply {
                    setRequestProperty("Referer", "https://www.jiosaavn.com/")
                    setRequestProperty("User-Agent", SAAVN_USER_AGENT)
                }
                if (conn.responseCode != 200) return ProviderOutcome.Failed("HTTP ${conn.responseCode}")
                val json = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                val raw = json.safeOptString("lyrics")
                if (raw.isBlank()) return ProviderOutcome.NotFound
                val lines = parsePlainLyrics(Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString())
                if (lines.isEmpty()) ProviderOutcome.NotFound
                else ProviderOutcome.Found(LyricsResult(LyricsSyncType.UNSYNCED, lines, "JioSaavn"), LyricsConfidence.UNSYNCED)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ProviderOutcome.Failed(e.message ?: "saavn error")
            } finally {
                conn?.disconnect()
            }
        }
    }
}
