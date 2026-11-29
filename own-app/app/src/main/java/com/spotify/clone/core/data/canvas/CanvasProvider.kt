package com.spotify.clone.core.data.canvas

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.spotify.clone.core.data.video.MusicVideoResolver
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Collections

data class CanvasVideoInfo(
    val trackId: String,
    val videoUrl: String,
    val aspectRatio: Float = 9f / 16f,
    val isLooping: Boolean = true,
    val source: String = "Echo Canvas"
)

/**
 * Resolves looping vertical Canvas background video URLs for tracks
 * and provides cellular-network awareness for data-saver playback.
 */
object CanvasProvider {

    private const val TAG = "EchoCanvasProvider"
    private const val MAX_CACHE_ENTRIES = 64

    private val cache: MutableMap<String, CanvasVideoInfo?> = Collections.synchronizedMap(
        object : LinkedHashMap<String, CanvasVideoInfo?>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CanvasVideoInfo?>?): Boolean =
                size > MAX_CACHE_ENTRIES
        }
    )

    /**
     * Returns true when the active default network is metered/cellular without Wi-Fi or Ethernet.
     */
    fun isCellularConnection(context: Context): Boolean {
        return try {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            val hasCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            val hasUnmetered = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            hasCellular && !hasUnmetered
        } catch (_: Exception) {
            false
        }
    }

    suspend fun getCanvasUrl(track: Track): String? = getCanvasInfo(track)?.videoUrl

    suspend fun getCanvasInfo(track: Track): CanvasVideoInfo? = withContext(Dispatchers.IO) {
        val key = "${track.id}_${track.title.lowercase()}_${track.artistName.lowercase()}"
        if (cache.containsKey(key)) {
            return@withContext cache[key]
        }

        val resolved = fetchFromItunesMotionPreview(track)
        cache[key] = resolved
        resolved
    }

    fun clearCache() {
        cache.clear()
    }

    private fun fetchFromItunesMotionPreview(track: Track): CanvasVideoInfo? {
        val cleanTitle = MusicVideoResolver.cleanTrackTitle(track.title)
        val primaryArtist = MusicVideoResolver.extractPrimaryArtist(track.artistName)
        if (cleanTitle.isBlank()) return null

        val primaryQuery = listOf(cleanTitle, primaryArtist).filter { it.isNotBlank() }.joinToString(" ")
        val endpoints = buildList {
            add(buildItunesEndpoint(primaryQuery, "IN"))
            add(buildItunesEndpoint(primaryQuery, "US"))
            if (primaryArtist.isNotBlank()) {
                add(buildItunesEndpoint(cleanTitle, "IN"))
            }
        }
        for (endpoint in endpoints) {
            queryCanvasEndpoint(endpoint, track, cleanTitle)?.let { return it }
        }
        return null
    }

    private fun buildItunesEndpoint(query: String, country: String): String {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return "https://itunes.apple.com/search?term=$encoded&country=$country&entity=musicVideo&limit=10"
    }

    private fun queryCanvasEndpoint(endpoint: String, track: Track, cleanTitle: String): CanvasVideoInfo? {
        return try {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4500
                readTimeout = 4500
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                conn.disconnect()
                return null
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val results = JSONObject(body).optJSONArray("results") ?: return null
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val itemTitle = item.optString("trackName", "")
                if (!MusicVideoResolver.titleMatches(itemTitle, cleanTitle)) continue
                val previewUrl = item.optString("previewUrl", "").trim()
                if (previewUrl.startsWith("https://") &&
                    (previewUrl.endsWith(".m4v", ignoreCase = true) ||
                        previewUrl.endsWith(".mp4", ignoreCase = true) ||
                        previewUrl.contains("video", ignoreCase = true))
                ) {
                    return CanvasVideoInfo(
                        trackId = track.id,
                        videoUrl = previewUrl,
                        aspectRatio = 9f / 16f,
                        isLooping = true,
                        source = "Apple Music Video Loop"
                    )
                }
            }
            null
        } catch (e: Exception) {
            Log.d(TAG, "Canvas lookup failed for '${track.title}': ${e.message}")
            null
        }
    }
}
