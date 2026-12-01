package com.spotify.clone.core.data.canvas

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.spotify.clone.core.data.NetworkSecurity
import com.spotify.clone.core.data.video.MusicVideoResolver
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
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
    private const val NEGATIVE_CACHE_TTL_MS = 3L * 60L * 1000L

    private data class CacheEntry(
        val info: CanvasVideoInfo?,
        val cachedAtMs: Long
    )

    private val cache: MutableMap<String, CacheEntry> = Collections.synchronizedMap(
        object : LinkedHashMap<String, CacheEntry>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean =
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
        val now = System.currentTimeMillis()
        cache[key]?.let { entry ->
            if (entry.info != null || (now - entry.cachedAtMs) < NEGATIVE_CACHE_TTL_MS) {
                return@withContext entry.info
            }
            cache.remove(key)
        }

        val resolved = fetchFromItunesMotionPreview(track)
        cache[key] = CacheEntry(resolved, System.currentTimeMillis())
        resolved
    }

    fun clearCache() {
        cache.clear()
    }

    private suspend fun fetchFromItunesMotionPreview(track: Track): CanvasVideoInfo? {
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
            currentCoroutineContext().ensureActive()
            queryCanvasEndpoint(endpoint, track, cleanTitle)?.let { return it }
        }
        return null
    }

    private fun buildItunesEndpoint(query: String, country: String): String {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return "https://itunes.apple.com/search?term=$encoded&country=$country&entity=musicVideo&limit=10"
    }

    private suspend fun queryCanvasEndpoint(endpoint: String, track: Track, cleanTitle: String): CanvasVideoInfo? {
        return try {
            val body = NetworkSecurity.httpGetText(
                urlStr = endpoint,
                headers = mapOf("Accept" to "application/json"),
                connectTimeoutMs = 4500,
                readTimeoutMs = 4500,
                maxAttempts = 1
            ) ?: return null

            val results = JSONObject(body).optJSONArray("results") ?: return null
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val itemTitle = if (item.isNull("trackName")) "" else item.optString("trackName", "")
                if (!MusicVideoResolver.titleMatches(itemTitle, cleanTitle)) continue
                val previewUrl = if (item.isNull("previewUrl")) "" else item.optString("previewUrl", "").trim()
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
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Canvas lookup failed for '${track.title}': ${e.message}")
            null
        }
    }
}
