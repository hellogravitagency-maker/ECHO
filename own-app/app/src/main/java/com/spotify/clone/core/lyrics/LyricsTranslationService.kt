package com.spotify.clone.core.lyrics

import android.util.Log
import com.spotify.clone.core.model.LyricLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Collections
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

enum class LyricsTargetLanguage(val code: String, val displayName: String) {
    ENGLISH("en", "English"),
    SPANISH("es", "Spanish"),
    FRENCH("fr", "French"),
    GERMAN("de", "German"),
    HINDI("hi", "Hindi"),
    JAPANESE("ja", "Japanese"),
    KOREAN("ko", "Korean"),
    ARABIC("ar", "Arabic"),
    PORTUGUESE("pt", "Portuguese"),
    TURKISH("tr", "Turkish"),
    RUSSIAN("ru", "Russian"),
    CHINESE("zh-CN", "Chinese")
}

/**
 * Lyric translation.
 *
 * ECHO is on-device first, so online translation is OFF by default ([onlineTranslationEnabled]). The UI
 * must show a disclosure ("lyric text is sent to an online translation service") and set the flag only
 * after the user opts in. With the flag off:
 * - target English: lines in Indic scripts get the local romanisation, everything else is left out;
 * - any other language: an empty map (no network, nothing sent anywhere).
 *
 * Fallback text is never cached as if it were a translation, and a failed batch leaves its lines out.
 */
object LyricsTranslationService {

    private const val TAG = "EchoLyricsTranslate"
    private const val MAX_CACHE_ENTRIES = 48
    private const val BATCH_LINES = 8
    private const val BATCH_CHARS = 1_200

    /** Explicit user opt-in for sending lyric text to an online translator. Default off. */
    @Volatile
    var onlineTranslationEnabled: Boolean = false

    private val cache: MutableMap<String, Map<Int, String>> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Map<Int, String>>(24, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<Int, String>>?): Boolean =
                size > MAX_CACHE_ENTRIES
        }
    )

    suspend fun translateLines(
        trackId: String,
        lines: List<LyricLine>,
        targetLanguage: LyricsTargetLanguage
    ): Map<Int, String> = withContext(Dispatchers.IO) {
        if (lines.isEmpty()) return@withContext emptyMap()

        if (!onlineTranslationEnabled) {
            if (targetLanguage != LyricsTargetLanguage.ENGLISH) return@withContext emptyMap()
            val local = mutableMapOf<Int, String>()
            for ((i, line) in lines.withIndex()) {
                val english = LyricsSyncEngine.toEnglishText(line)
                if (english.isNotBlank() && english != line.words.trim()) local[i] = english
            }
            return@withContext local
        }

        val contentHash = lines.fold(0) { acc, line -> 31 * acc + line.words.hashCode() }
        val cacheKey = "${trackId}_${targetLanguage.code}_${lines.size}_$contentHash"
        cache[cacheKey]?.let { return@withContext it }

        val translated = mutableMapOf<Int, String>()
        var complete = true
        var start = 0
        while (start < lines.size) {
            coroutineContext.ensureActive()
            var end = start
            var chars = 0
            while (end < lines.size && end - start < BATCH_LINES && (end == start || chars + lines[end].words.length < BATCH_CHARS)) {
                chars += lines[end].words.length
                end++
            }
            val slice = (start until end).map { lines[it].words.replace('\n', ' ').trim() }
            val block = requestTranslation(slice.joinToString("\n"), targetLanguage.code)
            val parts = block?.split("\n")
            val aligned = parts != null &&
                parts.size == slice.size &&
                slice.indices.all { slice[it].isBlank() == parts[it].isBlank() }
            if (aligned) {
                for (k in slice.indices) parts!![k].trim().takeIf { it.isNotBlank() }?.let { translated[start + k] = it }
            } else {
                // Line count changed (merged or split by the service): ask line by line so nothing shifts.
                for (k in slice.indices) {
                    coroutineContext.ensureActive()
                    val one = if (slice[k].isBlank()) null else requestTranslation(slice[k], targetLanguage.code)?.replace('\n', ' ')?.trim()
                    if (!one.isNullOrBlank()) translated[start + k] = one else if (slice[k].isNotBlank()) complete = false
                }
            }
            start = end
        }

        if (complete && translated.isNotEmpty()) cache[cacheKey] = translated
        translated
    }

    fun clearCache() {
        cache.clear()
    }

    private fun requestTranslation(text: String, targetCode: String): String? {
        if (text.isBlank()) return null
        var conn: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(text, "UTF-8")
            if (encoded.length > MAX_ENCODED_QUERY_LEN) return null
            val endpoint =
                "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetCode&dt=t&q=$encoded"
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", LyricsRepository.USER_AGENT)
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.use { com.spotify.clone.core.data.NetworkSecurity.readBoundedText(it) }

            val root = JSONArray(body)
            val segments = root.optJSONArray(0) ?: return null
            val builder = StringBuilder()
            for (i in 0 until segments.length()) {
                val seg = segments.optJSONArray(i) ?: continue
                builder.append(seg.optString(0, ""))
            }
            builder.toString().takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Translation request failed: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private const val MAX_ENCODED_QUERY_LEN = 1_800
}
