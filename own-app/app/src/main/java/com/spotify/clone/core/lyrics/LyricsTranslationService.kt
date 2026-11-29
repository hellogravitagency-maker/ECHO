package com.spotify.clone.core.lyrics

import android.util.Log
import com.spotify.clone.core.model.LyricLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Collections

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
 * Translates lyric lines into a user-selected target language with in-memory LRU caching
 * and graceful fallback to English transliteration when offline.
 */
object LyricsTranslationService {

    private const val TAG = "EchoLyricsTranslate"
    private const val MAX_CACHE_ENTRIES = 48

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

        val cacheKey = "${trackId}_${targetLanguage.code}"
        cache[cacheKey]?.let { return@withContext it }

        val translated = mutableMapOf<Int, String>()
        val batchSize = 15
        for (start in lines.indices step batchSize) {
            val end = minOf(start + batchSize, lines.size)
            val slice = lines.subList(start, end)
            val joined = slice.joinToString("\n") { it.words.replace("\n", " ").trim() }
            val resultBlock = requestTranslation(joined, targetLanguage.code)
            if (resultBlock != null) {
                val split = resultBlock.split("\n")
                for (offset in slice.indices) {
                    val text = split.getOrNull(offset)?.trim()
                    if (!text.isNullOrBlank()) {
                        translated[start + offset] = text
                    }
                }
            } else {
                // Offline / rate-limit fallback
                for (offset in slice.indices) {
                    val fallback = if (targetLanguage == LyricsTargetLanguage.ENGLISH) {
                        LyricsSyncEngine.toEnglishText(slice[offset])
                    } else {
                        slice[offset].words
                    }
                    translated[start + offset] = fallback
                }
            }
        }

        if (translated.isNotEmpty()) {
            cache[cacheKey] = translated
        }
        translated
    }

    fun clearCache() {
        cache.clear()
    }

    private fun requestTranslation(text: String, targetCode: String): String? {
        if (text.isBlank()) return null
        return try {
            val encoded = URLEncoder.encode(text, "UTF-8")
            val endpoint =
                "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetCode&dt=t&q=$encoded"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                conn.disconnect()
                return null
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val root = JSONArray(body)
            val segments = root.optJSONArray(0) ?: return null
            val builder = StringBuilder()
            for (i in 0 until segments.length()) {
                val seg = segments.optJSONArray(i) ?: continue
                val chunk = seg.optString(0, "")
                builder.append(chunk)
            }
            builder.toString().takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.d(TAG, "Translation request failed: ${e.message}")
            null
        }
    }
}
