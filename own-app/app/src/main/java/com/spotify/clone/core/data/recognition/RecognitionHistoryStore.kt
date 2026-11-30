package com.spotify.clone.core.data.recognition

import android.content.Context
import android.content.SharedPreferences
import com.spotify.clone.core.model.Track
import org.json.JSONArray
import org.json.JSONObject

data class RecognizedHistoryItem(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val coverUrl: String = "",
    val shazamUrl: String? = null,
    val releaseYear: String = "",
    val genre: String = "",
    val sourceLabel: String = "",
    val confidence: Float = 0.96f,
    val identifiedAtMs: Long = System.currentTimeMillis()
) {
    fun toTrack(): Track = Track(
        id = id,
        title = title,
        artistName = artist,
        albumName = album,
        coverArtUrl = coverUrl,
        durationMs = 0L,
        mediaUri = "",
        genre = genre.ifBlank { "Music" },
        releaseYear = releaseYear,
        badgeLabel = "Shazam"
    )
}

/**
 * Persists recently identified tracks in SharedPreferences (mirroring Shazam's local tag history)
 * so users can revisit and play previously identified songs.
 */
class RecognitionHistoryStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun add(item: RecognizedHistoryItem): List<RecognizedHistoryItem> {
        val current = getAllInternal()
            .filterNot {
                it.title.equals(item.title, ignoreCase = true) &&
                    it.artist.equals(item.artist, ignoreCase = true)
            }
            .toMutableList()
        current.add(0, item)
        val trimmed = current.take(MAX_ITEMS)
        saveInternal(trimmed)
        return trimmed
    }

    @Synchronized
    fun getAll(): List<RecognizedHistoryItem> = getAllInternal()

    @Synchronized
    fun clear(): List<RecognizedHistoryItem> {
        prefs.edit().remove(KEY_ITEMS).apply()
        return emptyList()
    }

    private fun getAllInternal(): List<RecognizedHistoryItem> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        return deserialize(raw)
    }

    private fun saveInternal(items: List<RecognizedHistoryItem>) {
        prefs.edit().putString(KEY_ITEMS, serialize(items)).apply()
    }

    companion object {
        private const val PREFS_NAME = "echo_recognition_history"
        private const val KEY_ITEMS = "history_v1"
        private const val MAX_ITEMS = 25

        internal fun serialize(items: List<RecognizedHistoryItem>): String {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("title", item.title)
                        put("artist", item.artist)
                        put("album", item.album)
                        put("coverUrl", item.coverUrl)
                        put("shazamUrl", item.shazamUrl ?: "")
                        put("releaseYear", item.releaseYear)
                        put("genre", item.genre)
                        put("sourceLabel", item.sourceLabel)
                        put("confidence", item.confidence.toDouble())
                        put("identifiedAtMs", item.identifiedAtMs)
                    }
                )
            }
            return arr.toString()
        }

        internal fun deserialize(raw: String): List<RecognizedHistoryItem> {
            if (raw.isBlank()) return emptyList()
            val arr = try {
                JSONArray(raw)
            } catch (_: Exception) {
                return emptyList()
            }
            val result = ArrayList<RecognizedHistoryItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val title = obj.optString("title").trim()
                val artist = obj.optString("artist").trim()
                if (id.isNotBlank() && title.isNotBlank()) {
                    result.add(
                        RecognizedHistoryItem(
                            id = id,
                            title = title,
                            artist = artist.ifBlank { "Unknown Artist" },
                            album = obj.optString("album"),
                            coverUrl = obj.optString("coverUrl"),
                            shazamUrl = obj.optString("shazamUrl").takeIf { it.isNotBlank() },
                            releaseYear = obj.optString("releaseYear"),
                            genre = obj.optString("genre"),
                            sourceLabel = obj.optString("sourceLabel"),
                            confidence = obj.optDouble("confidence", 0.96).toFloat().coerceIn(0f, 1f),
                            identifiedAtMs = obj.optLong("identifiedAtMs", 0L)
                        )
                    )
                }
            }
            return result
        }
    }
}
