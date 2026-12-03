package com.spotify.clone.core.data

import android.util.Log
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URLEncoder
import java.util.regex.Pattern

data class StreamResolution(
    val streamUrl: String,
    val coverArtUrl: String? = null,
    val albumName: String? = null,
    val durationMs: Long? = null
)

/**
 * Resolves full-length audio streams for catalog tracks that only carry a preview, an encrypted
 * token or nothing at all.
 *
 * Matching: every search hit is scored on normalised title + artist + duration by
 * [StreamMatchScorer]; hits below the minimum score and unrequested karaoke/cover/remix/slowed/8D
 * variants are rejected, so an unresolved track fails (and the caller falls back) instead of
 * playing unrelated audio. The Audius fallback goes through the same scorer.
 *
 * Legal/stability note: the JioSaavn endpoints are private and unofficial; this is inherent to the
 * current catalog design and not addressed here.
 */
object FullTrackStreamResolver {

    private const val TAG = "StreamResolver"
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
    private const val SAAVN_REFERER = "https://www.jiosaavn.com/"

    private const val STREAM_CACHE_TTL_MS = 20L * 60L * 1000L // 20 minutes
    private const val MAX_STREAM_CACHE_ENTRIES = 200
    private const val MAX_DETAILS_CACHE_ENTRIES = 200
    /** Whole-resolution budget; callers sit on the playback start path. */
    private const val RESOLVE_DEADLINE_MS = 25_000L
    private const val MAX_TOKEN_ATTEMPTS_PER_TRACK = 3
    /** Audius uploads are user-generated, so they must match more tightly than studio catalogue hits. */
    private const val AUDIUS_MIN_SCORE = 72.0

    private val MOVIE_FROM_PATTERN = Pattern.compile("[\\[(]From [\"']?([^\"'()\\]]+)", Pattern.CASE_INSENSITIVE)
    private val PREVIEW_URI_REGEX = Regex("(^|[/_.\\-?=&])preview([/_.\\-?=&]|$)", RegexOption.IGNORE_CASE)

    /** Bounds concurrent catalog lookups so a queue fill cannot hammer the endpoint. */
    private val networkPermits = Semaphore(permits = 3)

    private data class CachedStreamEntry(
        val url: String,
        val cachedAtMs: Long
    )

    // Bounded in-memory LRU+TTL caches mapping normalized request key -> full stream URL / details
    private val streamCache: MutableMap<String, CachedStreamEntry> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, CachedStreamEntry>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedStreamEntry>?): Boolean =
                size > MAX_STREAM_CACHE_ENTRIES
        }
    )
    private val detailsCache: MutableMap<String, Pair<StreamResolution, Long>> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Pair<StreamResolution, Long>>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<StreamResolution, Long>>?): Boolean =
                size > MAX_DETAILS_CACHE_ENTRIES
        }
    )

    private val LOW_BITRATE_SAAVN_REGEX = Regex("_(12|48|96|160)\\.(mp4|m4a)(?:[?#]|$)", RegexOption.IGNORE_CASE)
    private val EXPIRES_PARAM_REGEX = Regex("[?&]Expires=(\\d+)", RegexOption.IGNORE_CASE)

    fun needsResolution(track: Track): Boolean = needsResolution(track.mediaUri)

    fun isPreviewOrExpiredUrl(mediaUri: String): Boolean {
        val uri = mediaUri.trim()
        if (uri.isBlank() ||
            uri.equals("null", ignoreCase = true) ||
            PREVIEW_URI_REGEX.containsMatchIn(uri) ||
            uri.contains("apple.com") ||
            uri.contains("mzstatic") ||
            uri.contains("codeskulptor") ||
            uri.contains("googleapis.com") ||
            uri.startsWith("saavn_enc:") ||
            uri.startsWith("spotify:")
        ) {
            return true
        }
        if (uri.contains("saavncdn.com", ignoreCase = true)) {
            val expSec = EXPIRES_PARAM_REGEX.find(uri)?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (expSec != null && (expSec - 60L) <= (System.currentTimeMillis() / 1000L)) {
                return true
            }
        }
        return false
    }

    internal fun needsResolution(mediaUri: String): Boolean {
        if (isPreviewOrExpiredUrl(mediaUri)) return true
        val uri = mediaUri.trim()
        if (uri.contains("saavncdn.com", ignoreCase = true)) {
            val preferredBitrate = com.spotify.clone.core.settings.SettingsManager.preferredSaavnBitrate
            if (preferredBitrate == "320" && LOW_BITRATE_SAAVN_REGEX.containsMatchIn(uri)) {
                return true
            }
        }
        return false
    }

    internal fun getCachedStreamIfFresh(key: String, nowMs: Long = System.currentTimeMillis()): String? {
        val entry = streamCache[key] ?: return null
        if (nowMs - entry.cachedAtMs > STREAM_CACHE_TTL_MS) {
            synchronized(streamCache) {
                if (streamCache[key] == entry) streamCache.remove(key)
            }
            return null
        }
        return entry.url
    }

    internal fun putCachedStream(key: String, url: String, nowMs: Long = System.currentTimeMillis()) {
        if (url.isNotBlank() && !url.equals("null", ignoreCase = true)) {
            streamCache[key] = CachedStreamEntry(url = url, cachedAtMs = nowMs)
        }
    }

    internal fun clearStreamCache() {
        streamCache.clear()
        detailsCache.clear()
    }

    private fun JSONObject.safeOptString(key: String, fallback: String = ""): String {
        if (isNull(key)) return fallback
        val value = optString(key, fallback).trim()
        return if (value.isEmpty() || value.equals("null", ignoreCase = true)) fallback else value
    }

    private fun cacheKey(
        title: String,
        artistName: String,
        albumName: String,
        durationMs: Long?,
        languageHint: String = "",
        trackIdHint: String = ""
    ): String {
        val lang = StreamMatchScorer.inferLanguageFromMetadata(languageHint, title, albumName)
        val saavnId = trackIdHint.takeIf { it.startsWith("saavn_") }.orEmpty()
        val base = "${cleanTitle(title).lowercase()}_${cleanArtist(artistName).lowercase()}_${cleanAlbum(albumName).lowercase()}_${lang}_$saavnId"
        val bitrate = com.spotify.clone.core.settings.SettingsManager.preferredSaavnBitrate
        val bucket = durationMs?.takeIf { it >= StreamMatchScorer.MIN_TRUSTED_DURATION_MS }?.let { it / 10_000L }
        return if (bucket != null) "${base}_b${bitrate}_d$bucket" else "${base}_b$bitrate"
    }

    fun invalidateTrackCache(
        title: String,
        artistName: String,
        albumName: String = "",
        durationMs: Long? = null,
        languageHint: String = "",
        trackIdHint: String = ""
    ) {
        val exactKey = cacheKey(title, artistName, albumName, durationMs, languageHint, trackIdHint)
        detailsCache.remove(exactKey)
        streamCache.remove(exactKey)
        if (durationMs != null) {
            val untimedKey = cacheKey(title, artistName, albumName, null, languageHint, trackIdHint)
            detailsCache.remove(untimedKey)
            streamCache.remove(untimedKey)
        }
    }

    /**
     * Resolves a full-length un-truncated stream URL for a given track. Pass [durationMs] when the
     * caller knows the real track length: it is the strongest guard against wrong-version audio.
     */
    @JvmOverloads
    suspend fun resolveStreamUrl(
        title: String,
        artistName: String,
        albumName: String = "",
        durationMs: Long? = null,
        languageHint: String = "",
        trackIdHint: String = ""
    ): String? = withContext(Dispatchers.IO) {
        val key = cacheKey(title, artistName, albumName, durationMs, languageHint, trackIdHint)
        getCachedStreamIfFresh(key)?.let { return@withContext it }

        val details = resolveTrackDetails(title, artistName, albumName, durationMs, languageHint, trackIdHint)
        if (details != null && details.streamUrl.isNotBlank()) {
            putCachedStream(key, details.streamUrl)
            return@withContext details.streamUrl
        }

        Log.w(TAG, "Could not resolve external full stream for '$title', fallback will be used")
        null
    }

    /**
     * Resolves a full studio stream URL along with album art and album metadata. Returns null when no
     * candidate reaches [StreamMatchScorer.MIN_SCORE].
     */
    @JvmOverloads
    suspend fun resolveTrackDetails(
        title: String,
        artistName: String,
        albumName: String = "",
        durationMs: Long? = null,
        languageHint: String = "",
        trackIdHint: String = ""
    ): StreamResolution? = withContext(Dispatchers.IO) {
        val key = cacheKey(title, artistName, albumName, durationMs, languageHint, trackIdHint)
        val now = System.currentTimeMillis()
        detailsCache[key]?.let { (cachedDetails, cachedAt) ->
            if (now - cachedAt <= STREAM_CACHE_TTL_MS) {
                return@withContext cachedDetails
            } else {
                detailsCache.remove(key)
            }
        }

        val resolvedLang = StreamMatchScorer.inferLanguageFromMetadata(languageHint, title, albumName)
        val request = StreamRequest(
            title = MatchText.decodeHtml(title),
            artist = MatchText.decodeHtml(artistName),
            album = MatchText.decodeHtml(albumName),
            durationMs = durationMs,
            language = resolvedLang
        )
        if (request.title.isBlank()) return@withContext null

        val resolved = withTimeoutOrNull(RESOLVE_DEADLINE_MS) {
            networkPermits.withPermit {
                resolveBySaavnSongId(trackIdHint)
                    ?: resolveFromSaavn(request, title, artistName, albumName)
                    ?: resolveFromAudius(request)
            }
        }
        if (resolved != null) {
            detailsCache[key] = resolved to System.currentTimeMillis()
            putCachedStream(key, resolved.streamUrl)
        }
        resolved
    }

    private suspend fun resolveBySaavnSongId(trackIdHint: String): StreamResolution? {
        if (!trackIdHint.startsWith("saavn_")) return null
        val pid = trackIdHint.removePrefix("saavn_").trim()
        if (pid.isBlank()) return null
        val encodedPid = URLEncoder.encode(pid, "UTF-8")
        val url = "https://www.jiosaavn.com/api.php?__call=song.getDetails&_format=json&_marker=0&api_version=4&ctx=web6dot0&pids=$encodedPid"
        val body = NetworkSecurity.httpGetText(url, saavnHeaders()) ?: return null
        return try {
            val root = JSONObject(body)
            val songs = root.optJSONArray("songs") ?: root.optJSONObject(pid)?.let { org.json.JSONArray().put(it) }
                ?: return null
            val item = songs.optJSONObject(0) ?: return null
            val moreInfo = item.optJSONObject("more_info") ?: item
            val enc = moreInfo.safeOptString("encrypted_media_url").ifBlank { item.safeOptString("encrypted_media_url") }
            if (enc.isBlank()) return null
            val targetBitrate = com.spotify.clone.core.settings.SettingsManager.preferredSaavnBitrate
            val fullUrl = resolveAuthToken(enc, bitrate = targetBitrate)
                ?: (if (targetBitrate != "160") resolveAuthToken(enc, bitrate = "160") else null)
                ?: return null
            val rawCover = item.safeOptString("image").replace("150x150", "500x500")
            val durationSec = moreInfo.safeOptString("duration").toLongOrNull()?.takeIf { it > 0L }
            val albumName = MatchText.decodeHtml(moreInfo.safeOptString("album")).ifBlank { null }
            StreamResolution(
                streamUrl = fullUrl,
                coverArtUrl = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(rawCover),
                albumName = albumName,
                durationMs = durationSec?.times(1000L)
            )
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "Direct song.getDetails lookup failed for $pid: ${e.message}")
            null
        }
    }

    /** One scored JioSaavn search hit plus the fields needed to build a [StreamResolution]. */
    private class SaavnHit(
        val candidate: StreamCandidate,
        val encryptedUrl: String,
        val coverArtUrl: String?
    )

    private suspend fun resolveFromSaavn(
        request: StreamRequest,
        rawTitle: String,
        rawArtist: String,
        rawAlbum: String
    ): StreamResolution? {
        val queries = generateCandidates(rawTitle, rawArtist, rawAlbum, request.language)
        Log.d(TAG, "Resolving '${request.title}' across ${queries.size} queries")

        // Score every hit from every query variant, then take the global best (not first-wins).
        val ranked = ArrayList<Pair<StreamCandidate, StreamMatch>>()
        val hitsByCandidate = HashMap<StreamCandidate, SaavnHit>()
        val seenEncrypted = HashSet<String>()
        var offset = 0
        for (query in queries) {
            currentCoroutineContext().ensureActive()
            val hits = searchSaavn(query, offset)
            offset += hits.size
            for (hit in hits) {
                if (!seenEncrypted.add(hit.encryptedUrl)) continue // same song surfaced by another query
                val match = StreamMatchScorer.score(request, hit.candidate) ?: continue
                if (match.total < StreamMatchScorer.MIN_SCORE) continue
                hitsByCandidate[hit.candidate] = hit
                ranked += hit.candidate to match
            }
            if (ranked.any { it.second.total >= StreamMatchScorer.CONFIDENT_SCORE }) break
        }
        if (ranked.isEmpty()) return null
        ranked.sortWith { a, b -> StreamMatchScorer.compareRanked(a, b) }

        // The best hit might have a dead token; fall through to the next-best acceptable hit.
        val targetBitrate = com.spotify.clone.core.settings.SettingsManager.preferredSaavnBitrate
        for ((candidate, _) in ranked.take(MAX_TOKEN_ATTEMPTS_PER_TRACK)) {
            val hit = hitsByCandidate[candidate] ?: continue
            val fullUrl = resolveAuthToken(hit.encryptedUrl, bitrate = targetBitrate)
                ?: if (targetBitrate != "160") resolveAuthToken(hit.encryptedUrl, bitrate = "160") else null
            if (!fullUrl.isNullOrBlank()) {
                return StreamResolution(
                    streamUrl = fullUrl,
                    coverArtUrl = hit.coverArtUrl,
                    albumName = candidate.album.ifBlank { null },
                    durationMs = candidate.durationSec?.takeIf { it > 0L }?.times(1000L)
                )
            }
        }
        return null
    }

    private suspend fun searchSaavn(query: String, indexOffset: Int): List<SaavnHit> {
        val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
        val searchUrl = "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=10&p=1&q=$encodedQuery"
        val body = NetworkSecurity.httpGetText(searchUrl, saavnHeaders()) ?: return emptyList()
        return try {
            parseSaavnSearch(body, indexOffset)
        } catch (e: org.json.JSONException) {
            Log.w(TAG, "Unparseable search response for '$query'")
            emptyList()
        }
    }

    private fun parseSaavnSearch(body: String, indexOffset: Int): List<SaavnHit> {
        val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
        val hits = ArrayList<SaavnHit>(results.length())
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val moreInfo = item.optJSONObject("more_info") ?: continue
            val enc = moreInfo.safeOptString("encrypted_media_url")
            if (enc.isBlank()) continue

            val itemTitle = MatchText.decodeHtml(item.safeOptString("title"))
            val itemAlbum = MatchText.decodeHtml(moreInfo.safeOptString("album"))
            // Duration is only trusted when the provider actually sent it (no invented default).
            val durationSec = moreInfo.safeOptString("duration").toLongOrNull()?.takeIf { it > 0L }

            val rawCover = item.safeOptString("image").replace("150x150", "500x500")
            val itemLang = item.safeOptString("language").ifBlank { moreInfo.safeOptString("language") }
            hits += SaavnHit(
                candidate = StreamCandidate(
                    title = itemTitle,
                    artists = collectSaavnArtists(item, moreInfo),
                    album = itemAlbum,
                    durationSec = durationSec,
                    index = indexOffset + i,
                    language = itemLang
                ),
                encryptedUrl = enc,
                coverArtUrl = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(rawCover)
            )
        }
        return hits
    }

    /** Joins every artist-like field into one `, `-separated blob for overlap matching. */
    private fun collectSaavnArtists(item: JSONObject, moreInfo: JSONObject): String {
        val names = LinkedHashSet<String>()
        val map = moreInfo.optJSONObject("artistMap")
        for (group in listOf("primary_artists", "artists", "featured_artists")) {
            val arr = map?.optJSONArray(group) ?: continue
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.safeOptString("name")?.takeIf { it.isNotBlank() }?.let(names::add)
            }
        }
        moreInfo.safeOptString("music").takeIf { it.isNotBlank() }?.let(names::add)
        // subtitle is "Artist1, Artist2 - Album": keep only the artist part.
        item.safeOptString("subtitle").substringBefore(" - ").takeIf { it.isNotBlank() }?.let(names::add)
        return MatchText.decodeHtml(names.joinToString(", "))
    }

    /**
     * Audius fallback for indie/unsigned tracks. Every hit is scored against the request like a
     * studio hit (stricter minimum); an unverified "first search result" is never streamed.
     */
    private suspend fun resolveFromAudius(request: StreamRequest): StreamResolution? {
        val query = "${MatchText.coreTitle(request.title)} ${cleanArtist(request.artist)}".trim()
        val url = "https://api.audius.co/v1/tracks/search?query=${URLEncoder.encode(query, "UTF-8")}&app_name=Echo&limit=8"
        val body = NetworkSecurity.httpGetText(url, mapOf("Accept" to "application/json"), maxAttempts = 2) ?: return null
        return try {
            val data = JSONObject(body).optJSONArray("data") ?: return null
            val hits = HashMap<StreamCandidate, JSONObject>()
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                if (obj.optBoolean("is_delete", false) || obj.optBoolean("is_unlisted", false)) continue
                if (!obj.optBoolean("is_streamable", true)) continue
                val id = obj.safeOptString("id")
                if (id.isBlank()) continue
                val candidate = StreamCandidate(
                    title = MatchText.decodeHtml(obj.safeOptString("title")),
                    artists = MatchText.decodeHtml(obj.optJSONObject("user")?.safeOptString("name").orEmpty()),
                    album = "",
                    durationSec = obj.optLong("duration", 0L).takeIf { it > 0L },
                    index = i
                )
                hits[candidate] = obj
            }
            val best = StreamMatchScorer.pickBest(request, hits.keys.toList(), AUDIUS_MIN_SCORE) ?: return null
            val obj = hits[best.first] ?: return null
            val id = obj.safeOptString("id")
            val art = obj.optJSONObject("artwork")?.safeOptString("480x480").orEmpty()
            StreamResolution(
                streamUrl = "https://api.audius.co/v1/tracks/${URLEncoder.encode(id, "UTF-8")}/stream?app_name=Echo",
                coverArtUrl = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(art),
                durationMs = best.first.durationSec?.times(1000L)
            )
        } catch (e: org.json.JSONException) {
            null
        }
    }

    /**
     * Resolves an auth_url directly from an encrypted_media_url string.
     */
    suspend fun resolveAuthToken(
        encryptedMediaUrl: String,
        bitrate: String = com.spotify.clone.core.settings.SettingsManager.preferredSaavnBitrate
    ): String? {
        val encEncoded = URLEncoder.encode(encryptedMediaUrl, "UTF-8")
        val tokenUrl = "https://www.jiosaavn.com/api.php?__call=song.generateAuthToken&url=$encEncoded&bitrate=$bitrate&api_version=4&_format=json&ctx=web6dot0&_marker=0"
        val body = NetworkSecurity.httpGetText(tokenUrl, saavnHeaders()) ?: return null
        return try {
            val authUrl = JSONObject(body).safeOptString("auth_url")
            if (authUrl.isNotBlank() && authUrl != "false") {
                NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(authUrl)?.takeIf { it.isNotBlank() }
            } else null
        } catch (e: org.json.JSONException) {
            Log.w(TAG, "Unparseable auth token response")
            null
        }
    }

    private fun saavnHeaders(): Map<String, String> = mapOf(
        "User-Agent" to USER_AGENT,
        "Referer" to SAAVN_REFERER,
        "Accept" to "application/json"
    )

    internal fun generateCandidates(
        title: String,
        artistName: String,
        albumName: String,
        languageHint: String = ""
    ): List<String> {
        val candidates = mutableListOf<String>()
        val cTitle = cleanTitle(title)
        val cArtist = cleanArtist(artistName)
        val cAlbum = cleanAlbum(albumName)
        val movie = extractMovie(title)
        val lang = languageHint.trim()

        if (cArtist.isNotBlank() && !cArtist.lowercase().contains("various") && !cArtist.lowercase().contains("unknown")) {
            candidates.add("$cTitle $cArtist".trim())
            if (lang.isNotBlank()) candidates.add("$cTitle $cArtist $lang".trim())
        }
        if (movie.isNotBlank()) {
            candidates.add("$cTitle $movie".trim())
        }
        if (cAlbum.isNotBlank() && !cAlbum.equals(cTitle, ignoreCase = true) && !cAlbum.lowercase().contains("single") && !cAlbum.lowercase().contains("unknown")) {
            candidates.add("$cTitle $cAlbum".trim())
        }
        if (lang.isNotBlank() && cTitle.isNotBlank()) {
            candidates.add("$cTitle $lang".trim())
        }
        if (cTitle.isNotBlank()) {
            candidates.add(cTitle)
        }
        candidates.add("${MatchText.decodeHtml(title)} ${MatchText.decodeHtml(artistName)}".trim())

        return candidates.distinctBy { it.lowercase() }.filter { it.length > 1 }
    }

    private fun extractMovie(title: String): String {
        val matcher = MOVIE_FROM_PATTERN.matcher(MatchText.decodeHtml(title))
        if (matcher.find()) {
            val group = matcher.group(1) ?: return ""
            return group.split("-")[0].split(":")[0].trim()
        }
        return ""
    }

    private fun cleanTitle(title: String): String = MatchText.coreTitle(title)

    private fun cleanArtist(artist: String): String {
        val clean = MatchText.decodeHtml(artist)
        return clean.split(",")[0].split("&")[0].split("ft.")[0].split("feat.")[0].trim()
    }

    private fun cleanAlbum(album: String): String = MatchText.coreAlbum(album)
}
