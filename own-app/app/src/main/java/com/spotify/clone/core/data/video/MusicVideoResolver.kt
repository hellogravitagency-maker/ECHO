package com.spotify.clone.core.data.video

import android.util.Log
import com.spotify.clone.core.data.NetworkSecurity
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Collections
import kotlin.math.abs

data class MusicVideoResult(
    val trackId: String,
    val videoUrl: String,
    val title: String,
    val artistName: String = "",
    val durationMs: Long,
    val audioOffsetMs: Long = 0L,
    val source: String = "Music Video",
    val httpHeaders: Map<String, String> = emptyMap()
)

internal data class ScoredVideoCandidate(
    val score: Int,
    val result: MusicVideoResult
)

internal data class VideoStreamFormat(
    val itag: String,
    val type: String,
    val url: String
)

/**
 * Resolves synced music video streams across multi-storefront iTunes Music Video search
 * and Invidious full-length H.264 MP4 streams so nearly every track across global Pop
 * and regional soundtracks has a playable synced music video.
 */
object MusicVideoResolver {

    private const val TAG = "EchoMusicVideoResolver"
    private const val MAX_CACHE_ENTRIES = 60
    private const val STREAM_USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36"

    private val INVIDIOUS_BASE_URLS = listOf(
        "https://yt.chocolatemoo53.com"
    )
    private const val MIRROR_CACHE_TTL_MS = 15L * 60L * 1000L

    @Volatile
    private var cachedDynamicMirrors: List<String> = emptyList()

    @Volatile
    private var dynamicMirrorsFetchedAtMs: Long = 0L

    private val BRACKET_REGEX = Regex("\\(.*?\\)|\\[.*?\\]")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
    private val TRAILER_OR_NOISE_REGEX = Regex(
        "\\b(review|reaction|interview|news|golden globe|making of|behind the scenes|chipmunks|nightcore|8d audio|slowed|reverb|karaoke|instrumental cover|piano cover|guitar cover|tutorial|teaser|trailer)\\b",
        RegexOption.IGNORE_CASE
    )
    private val OFFICIAL_VIDEO_BOOST_REGEX = Regex(
        "\\b(official video|official music video|music video|full video|video song|full song|film version|lyrical)\\b",
        RegexOption.IGNORE_CASE
    )
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "from", "song", "video", "official", "audio", "feat", "ft"
    )

    private val cache: MutableMap<String, List<MusicVideoResult>> = Collections.synchronizedMap(
        object : LinkedHashMap<String, List<MusicVideoResult>>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MusicVideoResult>>?): Boolean =
                size > MAX_CACHE_ENTRIES
        }
    )

    suspend fun resolveMusicVideo(track: Track): MusicVideoResult? =
        resolveMusicVideoCandidates(track).firstOrNull()

    suspend fun resolveMusicVideoCandidates(track: Track): List<MusicVideoResult> = withContext(Dispatchers.IO) {
        val key = "${track.id}_${track.title.lowercase()}_${track.artistName.lowercase()}"
        cache[key]?.let { return@withContext it }

        val candidates = coroutineScope {
            val itunesDeferred = async { fetchItunesMusicVideos(track) }
            val invidiousDeferred = async { fetchInvidiousMusicVideos(track) }
            mergeAndRankCandidates(
                itunes = itunesDeferred.await(),
                fullVideoMatches = invidiousDeferred.await()
            )
        }

        if (candidates.isNotEmpty()) {
            cache[key] = candidates
        }
        candidates
    }

    /**
     * Computes the millisecond offset to align the video stream with the audio track's
     * vocal/beat envelope, accounting for intro slates or duration differences.
     */
    fun computeAudioEnvelopeOffsetMs(
        audioDurationMs: Long,
        videoDurationMs: Long,
        audioPeakMs: Long = 0L,
        videoPeakMs: Long = 0L
    ): Long {
        if (audioPeakMs > 0L && videoPeakMs > 0L) {
            return (videoPeakMs - audioPeakMs).coerceIn(-15_000L, 15_000L)
        }
        if (audioDurationMs > 0L && videoDurationMs > audioDurationMs) {
            val diff = videoDurationMs - audioDurationMs
            if (diff in 500L..25_000L) {
                return (diff / 2L).coerceAtMost(12_000L)
            }
        }
        return 0L
    }

    fun clearCache() {
        cache.clear()
    }

    internal fun cleanTrackTitle(rawTitle: String): String {
        var clean = rawTitle.replace(BRACKET_REGEX, " ")
        clean = clean.substringBefore(" - ").substringBefore(" | ")
        clean = clean.replace(Regex("\\b(feat\\.|ft\\.).*$", RegexOption.IGNORE_CASE), "")
        return clean.replace(Regex("\\s+"), " ").trim().ifBlank { rawTitle.trim() }
    }

    internal fun extractPrimaryArtist(rawArtist: String): String {
        val clean = rawArtist
            .split(",", "&", "/", " - ", " • ", " feat.", " ft.", " x ", ignoreCase = true)
            .firstOrNull()
            .orEmpty()
            .trim()
        if (clean.equals("Various Artists", ignoreCase = true) ||
            clean.equals("Unknown Artist", ignoreCase = true)
        ) {
            return ""
        }
        return clean
    }

    internal fun cleanAlbumContext(rawAlbum: String, cleanTitle: String): String {
        val clean = rawAlbum
            .replace(BRACKET_REGEX, " ")
            .substringBefore(" - ")
            .substringBefore(":")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isBlank() ||
            clean.equals(cleanTitle, ignoreCase = true) ||
            clean.contains("single", ignoreCase = true) ||
            clean.contains("unknown", ignoreCase = true) ||
            clean.contains("apple music", ignoreCase = true) ||
            clean.contains("new releases", ignoreCase = true)
        ) {
            return ""
        }
        return clean
    }

    internal fun normalizeForMatch(text: String): String =
        text.lowercase()
            .replace("'", "")
            .replace("\u2019", "")
            .replace(NON_ALNUM_REGEX, " ")
            .trim()

    internal fun titleMatches(candidateTitle: String, cleanTrackTitle: String): Boolean {
        val normTrack = normalizeForMatch(cleanTrackTitle)
        val normCand = normalizeForMatch(candidateTitle)
        if (normTrack.isBlank() || normCand.isBlank()) return false
        if (normCand.contains(normTrack) || normTrack.contains(normCand)) return true

        val trackTokens = normTrack.split(" ").filter { it.length >= 3 && it !in STOP_WORDS }
        if (trackTokens.isEmpty()) {
            return normTrack.split(" ").all { token -> token.isNotBlank() && normCand.contains(token) }
        }
        val candTokens = normCand.split(" ").toSet()
        val matched = trackTokens.count { token ->
            token in candTokens || candTokens.any { it.contains(token) && token.length >= 4 }
        }
        return matched == trackTokens.size || (trackTokens.size >= 3 && matched * 2 >= trackTokens.size + 1)
    }

    internal fun scoreItunesCandidate(
        itemTitle: String,
        itemArtist: String,
        itemDurationMs: Long,
        track: Track,
        cleanTitle: String,
        primaryArtist: String
    ): Int {
        if (!titleMatches(itemTitle, cleanTitle)) return -100

        val normTrack = normalizeForMatch(cleanTitle)
        val normItemTitle = normalizeForMatch(cleanTrackTitle(itemTitle))
        val normArtist = normalizeForMatch(primaryArtist)
        val normItemArtist = normalizeForMatch(itemArtist)

        var score = 10
        if (normItemTitle == normTrack) score += 8 else score += 4
        if (normArtist.isNotBlank() && (normItemArtist.contains(normArtist) || normArtist.contains(normItemArtist))) {
            score += 6
        }
        if (itemTitle.contains("Dance Performance", ignoreCase = true) ||
            itemTitle.contains("Karaoke", ignoreCase = true) ||
            itemTitle.contains("Cover", ignoreCase = true)
        ) {
            score -= 10
        }
        if (track.durationMs > 0L && itemDurationMs > 0L && abs(track.durationMs - itemDurationMs) < 35_000L) {
            score += 3
        }
        return score
    }

    internal fun scoreFullVideoCandidate(
        itemTitle: String,
        channelName: String,
        durationSec: Long,
        track: Track,
        cleanTitle: String,
        primaryArtist: String,
        albumContext: String
    ): Int {
        if (!titleMatches(itemTitle, cleanTitle)) return -100
        if (TRAILER_OR_NOISE_REGEX.containsMatchIn(itemTitle)) return -50
        if (durationSec in 1L..29L) return -40

        val combinedMeta = "$itemTitle $channelName"
        val normCombined = normalizeForMatch(combinedMeta)
        val normTrack = normalizeForMatch(cleanTitle)
        val normArtist = normalizeForMatch(primaryArtist)
        val normAlbum = normalizeForMatch(albumContext)

        var score = 12
        if (normalizeForMatch(itemTitle) == normTrack) score += 6
        if (normArtist.isNotBlank() && normCombined.contains(normArtist)) score += 6
        if (normAlbum.isNotBlank() && normCombined.contains(normAlbum)) score += 4
        if (OFFICIAL_VIDEO_BOOST_REGEX.containsMatchIn(itemTitle)) score += 5
        if (channelName.contains("T-Series", ignoreCase = true) ||
            channelName.contains("Sony Music", ignoreCase = true) ||
            channelName.contains("VEVO", ignoreCase = true) ||
            channelName.contains("Aditya Music", ignoreCase = true) ||
            channelName.contains("YRF", ignoreCase = true) ||
            channelName.contains("Zee Music", ignoreCase = true) ||
            channelName.contains("Saregama", ignoreCase = true)
        ) {
            score += 4
        }

        val durationMs = durationSec * 1000L
        if (durationSec in 55L..480L) {
            score += 5
            if (track.durationMs > 0L && abs(durationMs - track.durationMs) <= 45_000L) {
                score += 4
            } else if (track.durationMs > 0L && durationMs > track.durationMs * 2L) {
                score -= 5
            }
        }
        return score
    }

    internal fun selectPreferredMp4StreamUrl(adaptiveFormats: JSONArray?): String? {
        if (adaptiveFormats == null || adaptiveFormats.length() == 0) return null
        val formats = buildList(adaptiveFormats.length()) {
            for (i in 0 until adaptiveFormats.length()) {
                val fmt = adaptiveFormats.optJSONObject(i) ?: continue
                add(
                    VideoStreamFormat(
                        itag = fmt.optString("itag", ""),
                        type = fmt.optString("type", ""),
                        url = fmt.optString("url", "").trim()
                    )
                )
            }
        }
        return selectPreferredMp4StreamUrl(formats)
    }

    internal fun selectPreferredMp4StreamUrl(formats: List<VideoStreamFormat>): String? {
        val candidates = mutableListOf<Pair<Int, String>>()
        for (fmt in formats) {
            if (!fmt.url.startsWith("https://")) continue
            if (!fmt.type.startsWith("video/mp4", ignoreCase = true) ||
                !fmt.type.contains("avc1", ignoreCase = true)
            ) {
                continue
            }
            // Prefer 480p (itag 135) -> 360p (itag 134) -> 720p (itag 136) -> muxed 720p/360p (22/18) -> 240p (133) -> 1080p (137)
            val priority = when (fmt.itag) {
                "135" -> 50
                "134" -> 45
                "136" -> 40
                "22" -> 35
                "18" -> 30
                "133" -> 25
                "137" -> 20
                else -> 10
            }
            candidates += priority to fmt.url
        }
        return candidates.maxByOrNull { it.first }?.second
    }

    internal fun mergeAndRankCandidates(
        itunes: List<ScoredVideoCandidate>,
        fullVideoMatches: List<ScoredVideoCandidate>
    ): List<MusicVideoResult> {
        // High-confidence iTunes HD clips start reliably (~300ms); keep strong iTunes first,
        // and promote full-length videos whenever iTunes returned nothing or weak matches.
        val combined = buildList {
            itunes.forEach { entry ->
                val adjusted = if (entry.score >= 24) entry.score + 8 else entry.score
                add(adjusted to entry.result)
            }
            fullVideoMatches.forEach { entry ->
                add(entry.score to entry.result)
            }
        }
        val seenUrls = HashSet<String>()
        return combined
            .sortedByDescending { it.first }
            .map { it.second }
            .filter { seenUrls.add(it.videoUrl) }
    }

    private suspend fun fetchItunesMusicVideos(track: Track): List<ScoredVideoCandidate> {
        val cleanTitle = cleanTrackTitle(track.title)
        val primaryArtist = extractPrimaryArtist(track.artistName)
        if (cleanTitle.isBlank()) return emptyList()

        val primaryQuery = listOf(cleanTitle, primaryArtist).filter { it.isNotBlank() }.joinToString(" ")
        val candidates = mutableListOf<ScoredVideoCandidate>()
        val seenUrls = HashSet<String>()

        val endpoints = listOf(
            buildItunesEndpoint(primaryQuery, country = "US"),
            buildItunesEndpoint(primaryQuery, country = "IN")
        )
        for (endpoint in endpoints) {
            currentCoroutineContext().ensureActive()
            queryItunesEndpoint(endpoint, track, cleanTitle, primaryArtist, seenUrls, candidates)
        }

        if (candidates.isEmpty() && primaryArtist.isNotBlank()) {
            currentCoroutineContext().ensureActive()
            queryItunesEndpoint(
                buildItunesEndpoint(cleanTitle, country = "IN"),
                track,
                cleanTitle,
                primaryArtist,
                seenUrls,
                candidates
            )
            currentCoroutineContext().ensureActive()
            queryItunesEndpoint(
                buildItunesEndpoint(cleanTitle, country = "US"),
                track,
                cleanTitle,
                primaryArtist,
                seenUrls,
                candidates
            )
        }
        return candidates.sortedByDescending { it.score }
    }

    private fun buildItunesEndpoint(query: String, country: String): String {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return "https://itunes.apple.com/search?term=$encoded&country=$country&entity=musicVideo&limit=15"
    }

    private suspend fun queryItunesEndpoint(
        endpoint: String,
        track: Track,
        cleanTitle: String,
        primaryArtist: String,
        seenUrls: MutableSet<String>,
        out: MutableList<ScoredVideoCandidate>
    ) {
        try {
            val body = NetworkSecurity.httpGetText(
                urlStr = endpoint,
                headers = mapOf("Accept" to "application/json"),
                connectTimeoutMs = 4500,
                readTimeoutMs = 4500,
                maxAttempts = 1
            ) ?: return
            val results = JSONObject(body).optJSONArray("results") ?: return

            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val videoUrl = if (item.isNull("previewUrl")) "" else item.optString("previewUrl", "").trim()
                if (!videoUrl.startsWith("https://") || !seenUrls.add(videoUrl)) continue

                val itemTitle = if (item.isNull("trackName")) "" else item.optString("trackName", "")
                val itemArtist = if (item.isNull("artistName")) "" else item.optString("artistName", "")
                val durationMs = item.optLong("trackTimeMillis", 0L)
                val score = scoreItunesCandidate(
                    itemTitle = itemTitle,
                    itemArtist = itemArtist,
                    itemDurationMs = durationMs,
                    track = track,
                    cleanTitle = cleanTitle,
                    primaryArtist = primaryArtist
                )
                if (score <= 0) continue

                out += ScoredVideoCandidate(
                    score = score,
                    result = MusicVideoResult(
                        trackId = track.id,
                        videoUrl = videoUrl,
                        title = itemTitle.ifBlank { track.title },
                        artistName = itemArtist.ifBlank { track.artistName },
                        durationMs = durationMs,
                        audioOffsetMs = computeAudioEnvelopeOffsetMs(track.durationMs, durationMs),
                        source = "iTunes Music Video"
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "iTunes video lookup failed for '${track.title}': ${e.message}")
        }
    }

    private suspend fun fetchInvidiousMusicVideos(track: Track): List<ScoredVideoCandidate> {
        val cleanTitle = cleanTrackTitle(track.title)
        val primaryArtist = extractPrimaryArtist(track.artistName)
        val albumContext = cleanAlbumContext(track.albumName, cleanTitle)
        if (cleanTitle.isBlank()) return emptyList()

        val searchQueries = buildList {
            val contextPart = listOf(primaryArtist, albumContext).filter { it.isNotBlank() }.joinToString(" ")
            if (contextPart.isNotBlank()) {
                add("$cleanTitle $contextPart official video song")
            }
            add("$cleanTitle ${primaryArtist.ifBlank { albumContext }} official video".trim())
            add("$cleanTitle video song")
        }.distinct()

        data class VideoSearchHit(
            val baseUrl: String,
            val videoId: String,
            val title: String,
            val author: String,
            val lengthSec: Long,
            val score: Int
        )

        val matchedById = LinkedHashMap<String, VideoSearchHit>()
        suspend fun searchMirrors(mirrors: List<String>) {
            for (baseUrl in mirrors) {
                for (query in searchQueries) {
                    currentCoroutineContext().ensureActive()
                    val items = queryInvidiousSearch(baseUrl, query)
                    for (i in 0 until items.length()) {
                        val item = items.optJSONObject(i) ?: continue
                        val videoId = if (item.isNull("videoId")) "" else item.optString("videoId", "").trim()
                        if (videoId.isBlank() || matchedById.containsKey(videoId)) continue
                        val title = if (item.isNull("title")) "" else item.optString("title", "").trim()
                        val author = if (item.isNull("author")) "" else item.optString("author", "").trim()
                        val lengthSec = item.optLong("lengthSeconds", 0L)
                        val score = scoreFullVideoCandidate(
                            itemTitle = title,
                            channelName = author,
                            durationSec = lengthSec,
                            track = track,
                            cleanTitle = cleanTitle,
                            primaryArtist = primaryArtist,
                            albumContext = albumContext
                        )
                        if (score > 0) {
                            matchedById[videoId] = VideoSearchHit(
                                baseUrl = baseUrl,
                                videoId = videoId,
                                title = title,
                                author = author,
                                lengthSec = lengthSec,
                                score = score
                            )
                        }
                    }
                    if (matchedById.values.any { it.score >= 25 } && matchedById.size >= 2) break
                }
                if (matchedById.isNotEmpty()) break
            }
        }

        searchMirrors(INVIDIOUS_BASE_URLS)
        if (matchedById.isEmpty()) {
            val backupMirrors = fetchBackupInvidiousMirrors()
                .filterNot { it in INVIDIOUS_BASE_URLS }
            if (backupMirrors.isNotEmpty()) {
                searchMirrors(backupMirrors)
            }
        }

        if (matchedById.isEmpty()) return emptyList()

        val topHits = matchedById.values.sortedByDescending { it.score }.take(2)
        return topHits.mapNotNull { hit ->
            currentCoroutineContext().ensureActive()
            val streamUrl = fetchInvidiousMp4StreamUrl(hit.baseUrl, hit.videoId) ?: return@mapNotNull null
            val durMs = hit.lengthSec * 1000L
            val headers = mapOf(
                "User-Agent" to STREAM_USER_AGENT,
                "Referer" to "${hit.baseUrl}/",
                "Origin" to hit.baseUrl
            )
            ScoredVideoCandidate(
                score = hit.score,
                result = MusicVideoResult(
                    trackId = track.id,
                    videoUrl = streamUrl,
                    title = hit.title.ifBlank { track.title },
                    artistName = hit.author.ifBlank { primaryArtist.ifBlank { track.artistName } },
                    durationMs = durMs,
                    audioOffsetMs = computeAudioEnvelopeOffsetMs(track.durationMs, durMs),
                    source = "Official Music Video",
                    httpHeaders = headers
                )
            )
        }
    }

    private suspend fun queryInvidiousSearch(baseUrl: String, query: String): JSONArray {
        return try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val endpoint = "$baseUrl/api/v1/search?q=$encoded&type=video"
            val body = NetworkSecurity.httpGetText(
                urlStr = endpoint,
                headers = mapOf(
                    "User-Agent" to STREAM_USER_AGENT,
                    "Accept" to "application/json"
                ),
                connectTimeoutMs = 5000,
                readTimeoutMs = 5000,
                maxAttempts = 1
            ) ?: return JSONArray()
            JSONArray(body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Video search failed for '$query': ${e.message}")
            JSONArray()
        }
    }

    private suspend fun fetchInvidiousMp4StreamUrl(baseUrl: String, videoId: String): String? {
        return try {
            val endpoint = "$baseUrl/api/v1/videos/$videoId?local=true"
            val body = NetworkSecurity.httpGetText(
                urlStr = endpoint,
                headers = mapOf(
                    "User-Agent" to STREAM_USER_AGENT,
                    "Accept" to "application/json"
                ),
                connectTimeoutMs = 5500,
                readTimeoutMs = 5500,
                maxAttempts = 1
            ) ?: return null
            val json = JSONObject(body)
            selectPreferredMp4StreamUrl(json.optJSONArray("adaptiveFormats"))
                ?: selectPreferredMp4StreamUrl(json.optJSONArray("formatStreams"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Video stream metadata failed for '$videoId': ${e.message}")
            null
        }
    }

    private suspend fun fetchBackupInvidiousMirrors(): List<String> {
        val now = System.currentTimeMillis()
        if (cachedDynamicMirrors.isNotEmpty() && now - dynamicMirrorsFetchedAtMs < MIRROR_CACHE_TTL_MS) {
            return cachedDynamicMirrors
        }
        return try {
            val body = NetworkSecurity.httpGetText(
                urlStr = "https://api.invidious.io/instances.json",
                headers = mapOf("Accept" to "application/json"),
                connectTimeoutMs = 4000,
                readTimeoutMs = 4000,
                maxAttempts = 1
            ) ?: return emptyList()
            val arr = JSONArray(body)
            val mirrors = buildList {
                for (i in 0 until arr.length()) {
                    val pair = arr.optJSONArray(i) ?: continue
                    val meta = pair.optJSONObject(1) ?: continue
                    val uri = meta.optString("uri", "").trim().trimEnd('/')
                    val isApi = meta.optBoolean("api", false)
                    val isHttps = meta.optString("type", "").equals("https", ignoreCase = true)
                    if (isApi && isHttps && uri.startsWith("https://")) {
                        add(uri)
                    }
                }
            }.take(4)
            cachedDynamicMirrors = mirrors
            dynamicMirrorsFetchedAtMs = now
            mirrors
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Backup video mirror discovery failed: ${e.message}")
            emptyList()
        }
    }
}
