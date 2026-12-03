package com.spotify.clone.core.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves and caches authentic artist portrait URLs for any artist name across Search, Home,
 * Library, Stats, and Artist Detail, falling back cleanly to track artwork when no portrait exists.
 */
object ArtistImageResolver {

    private const val MAX_CACHE_ENTRIES = 512
    private const val NEGATIVE_TTL_MS = 10L * 60L * 1000L
    private const val DEEZER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"

    private val resolvedCache: MutableMap<String, String> = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > MAX_CACHE_ENTRIES
        }
    )

    private val negativeUntilMs: MutableMap<String, Long> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Long>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
                size > MAX_CACHE_ENTRIES
        }
    )

    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<String>>()
    private val networkSemaphore = Semaphore(4)

    fun canonicalKey(name: String): String =
        name.trim()
            .lowercase(Locale.ROOT)
            .replace('.', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()

    internal fun compactKey(name: String): String =
        canonicalKey(name).replace(" ", "")

    fun isValidPortraitUrl(url: String?): Boolean {
        val safe = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(url) ?: return false
        val lower = safe.lowercase(Locale.ROOT)
        if (lower.contains("artist-default")) return false
        if (lower.contains("images/artist//")) return false
        if (lower.contains("default_artist") || lower.contains("/default.")) return false
        if (lower.contains("/placeholder")) return false
        return true
    }

    /** Synchronously checks in-memory cache and static artist catalogs. */
    fun peekCached(name: String): String? {
        val key = canonicalKey(name)
        if (key.isBlank()) return null
        val compact = key.replace(" ", "")

        resolvedCache[key]?.takeIf { isValidPortraitUrl(it) }?.let { return it }
        if (compact != key) {
            resolvedCache.entries.firstOrNull { (k, v) ->
                k.replace(" ", "") == compact && isValidPortraitUrl(v)
            }?.value?.let { return it }
        }

        val sampleMatch = SampleCatalog.sampleArtists.firstOrNull {
            canonicalKey(it.name) == key || canonicalKey(it.name).replace(" ", "") == compact
        }?.avatarUrl?.takeIf { isValidPortraitUrl(it) }
        if (sampleMatch != null) return sampleMatch

        val onboardingMatch = WorldOnboardingCatalog.findOnboardingArtist(name)?.avatarUrl
            ?.takeIf { isValidPortraitUrl(it) }
        if (onboardingMatch != null) return onboardingMatch

        return null
    }

    /** Seeds the in-memory portrait cache from an already-fetched artist result. */
    fun primeCache(name: String, imageUrl: String) {
        val key = canonicalKey(name)
        val safe = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(imageUrl) ?: return
        if (key.isBlank() || !isValidPortraitUrl(safe)) return
        resolvedCache[key] = safe
        negativeUntilMs.remove(key)
    }

    /**
     * Resolves an authentic artist portrait URL off the main thread, coalescing concurrent lookups
     * per artist name and returning [fallbackTrackArt] if no dedicated portrait is available.
     */
    suspend fun resolve(name: String, fallbackTrackArt: String = ""): String {
        val cleanName = name.trim()
        val key = canonicalKey(cleanName)
        val safeFallback = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(fallbackTrackArt).orEmpty()
        if (key.isBlank()) return safeFallback

        peekCached(cleanName)?.let { return it }

        val negUntil = negativeUntilMs[key] ?: 0L
        if (System.currentTimeMillis() < negUntil) {
            return safeFallback
        }

        val mine = CompletableDeferred<String>()
        val existing = inFlight.putIfAbsent(key, mine)
        if (existing != null) {
            val shared = existing.await()
            return shared.ifBlank { safeFallback }
        }

        var result = ""
        try {
            result = withContext(Dispatchers.IO) {
                networkSemaphore.withPermit {
                    peekCached(cleanName)?.let { return@withPermit it }
                    val portrait = fetchFromDeezer(cleanName, key)
                        ?: fetchFromJioSaavn(cleanName, key)
                        ?: ""
                    if (portrait.isNotBlank()) {
                        resolvedCache[key] = portrait
                        negativeUntilMs.remove(key)
                    } else {
                        negativeUntilMs[key] = System.currentTimeMillis() + NEGATIVE_TTL_MS
                    }
                    portrait
                }
            }
            return result.ifBlank { safeFallback }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return safeFallback
        } finally {
            inFlight.remove(key, mine)
            mine.complete(result)
        }
    }

    private suspend fun fetchFromDeezer(rawName: String, targetKey: String): String? {
        val encoded = URLEncoder.encode(rawName, "UTF-8")
        val url = "https://api.deezer.com/search/artist?q=$encoded&limit=5"
        val body = NetworkSecurity.httpGetText(
            urlStr = url,
            headers = mapOf("User-Agent" to DEEZER_UA, "Accept" to "application/json"),
            connectTimeoutMs = 3_500,
            readTimeoutMs = 4_500,
            maxAttempts = 1
        ) ?: return null

        val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return null
        val candidates = ArrayList<Pair<String, String>>(data.length())
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val candName = item.optString("name", "").trim()
            val rawPic = item.optString("picture_big", "").ifBlank {
                item.optString("picture_xl", "").ifBlank {
                    item.optString("picture_medium", "")
                }
            }
            val safePic = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(rawPic) ?: continue
            if (!isValidPortraitUrl(safePic) || candName.isBlank()) continue
            candidates.add(candName to safePic)
        }
        return pickBestCandidate(targetKey, candidates)
    }

    private suspend fun fetchFromJioSaavn(rawName: String, targetKey: String): String? {
        val encoded = URLEncoder.encode(rawName, "UTF-8")
        val url = "https://www.jiosaavn.com/api.php?__call=search.getArtistResults&q=$encoded&_format=json&_marker=0&ctx=web6dot0"
        val body = NetworkSecurity.httpGetText(
            urlStr = url,
            headers = mapOf(
                "User-Agent" to DEEZER_UA,
                "Accept" to "application/json",
                "Referer" to "https://www.jiosaavn.com/"
            ),
            connectTimeoutMs = 3_500,
            readTimeoutMs = 4_500,
            maxAttempts = 1
        ) ?: return null

        val results = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return null
        val candidates = ArrayList<Pair<String, String>>(results.length())
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val candName = item.optString("name", "").trim()
            val upgraded = item.optString("image", "")
                .replace("50x50", "500x500")
                .replace("150x150", "500x500")
            val safePic = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(upgraded) ?: continue
            if (!isValidPortraitUrl(safePic) || candName.isBlank()) continue
            candidates.add(candName to safePic)
        }
        return pickBestCandidate(targetKey, candidates)
    }

    private fun pickBestCandidate(targetKey: String, candidates: List<Pair<String, String>>): String? {
        if (candidates.isEmpty()) return null
        candidates.firstOrNull { (candName, _) -> canonicalKey(candName) == targetKey }?.let {
            return it.second
        }
        if (targetKey.length >= 3) {
            candidates.firstOrNull { (candName, _) ->
                val ck = canonicalKey(candName)
                ck.contains(targetKey) || targetKey.contains(ck)
            }?.let { return it.second }
        }
        return null
    }
}
