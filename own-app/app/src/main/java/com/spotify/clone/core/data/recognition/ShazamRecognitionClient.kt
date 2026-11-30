package com.spotify.clone.core.data.recognition

import com.spotify.clone.core.data.NetworkSecurity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.TimeZone
import java.util.UUID
import kotlin.math.min

enum class RecognitionAudioSource(val wireName: String, val label: String) {
    MICROPHONE("MICROPHONE", "Mic"),
    HEADPHONES("HEADPHONES", "Mic (Headphones)"),
    INTERNAL("INTERNAL", "Device Audio")
}

data class RecognizedSong(
    val title: String,
    val artist: String,
    val album: String? = null,
    val coverUrl: String? = null,
    val shazamUrl: String? = null,
    val trackKey: String? = null,
    val tagId: String? = null,
    val releaseYear: String? = null,
    val genre: String? = null,
    val confidence: Float = 0.96f
)

sealed class TagMatchOutcome {
    data class Match(val song: RecognizedSong) : TagMatchOutcome()
    data class Retry(val retryInMs: Long) : TagMatchOutcome()
    data object NoMatch : TagMatchOutcome()
}

sealed class RecognitionFailure(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class NoMatch : RecognitionFailure("No match")
    class RateLimited : RecognitionFailure("Too many recognition requests")
    class Network(cause: Throwable? = null) : RecognitionFailure("Network error", cause)
    class Server(val code: Int) : RecognitionFailure("Recognition server error $code")
}

/**
 * Recognition HTTP client for Shazam's tag discovery endpoint (`amp.shazam.com`).
 *
 * Implements lessons from Shazam APK reverse engineering:
 * - Supports progressive multi-attempt recognition using server-requested `retryInMilliseconds`.
 * - Parses both legacy v3 `track` payloads and modern `results.matches` / `resources.shazamSongs`,
 *   filtering out `ConfidenceLevel.UNKNOWN` matches (`defpackage.h8`).
 * - Enforces HTTPS via [NetworkSecurity], serializes concurrent requests via [Mutex], spaces calls,
 *   applies exponential backoff on 429, and caches recent signature answers.
 */
class ShazamRecognitionClient(
    private val transport: suspend (url: String, bodyJson: String) -> Pair<Int, String> = ::defaultHttpPost
) {
    private val gate = Mutex()
    private var lastSentAtMs = 0L

    private val cache = object : LinkedHashMap<String, Pair<Long, RecognizedSong>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, RecognizedSong>>?): Boolean =
            size > CACHE_SIZE
    }

    /**
     * Submits one progressive recognition attempt for [signatureUri] and returns [TagMatchOutcome].
     * Uses [tagSessionId] consistently across progressive retries of the same listening session,
     * matching Shazam's rolling tag ID pattern (`v83` case 20).
     */
    suspend fun recognizeStep(
        signatureUri: String,
        sampleMs: Long,
        audioSource: RecognitionAudioSource = RecognitionAudioSource.MICROPHONE,
        tagSessionId: String = UUID.randomUUID().toString().uppercase()
    ): TagMatchOutcome {
        synchronized(cache) { cache[signatureUri] }?.let { (at, song) ->
            if (System.currentTimeMillis() - at < CACHE_TTL_MS) {
                return TagMatchOutcome.Match(song)
            }
        }

        return gate.withLock {
            var backoffMs = INITIAL_BACKOFF_MS
            var attempt = 1
            while (true) {
                currentCoroutineContext().ensureActive()
                val elapsedSinceLast = System.currentTimeMillis() - lastSentAtMs
                val wait = MIN_INTERVAL_MS - elapsedSinceLast
                if (wait > 0L) delay(wait)
                lastSentAtMs = System.currentTimeMillis()

                try {
                    val outcome = send(signatureUri, sampleMs, audioSource, tagSessionId)
                    if (outcome is TagMatchOutcome.Match) {
                        synchronized(cache) {
                            cache[signatureUri] = System.currentTimeMillis() to outcome.song
                        }
                    }
                    return@withLock outcome
                } catch (e: RecognitionFailure.RateLimited) {
                    if (attempt++ >= MAX_RATE_LIMIT_ATTEMPTS) throw e
                    delay(backoffMs)
                    backoffMs = min(backoffMs * 2L, 8_000L)
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        }
    }

    private suspend fun send(
        signatureUri: String,
        sampleMs: Long,
        audioSource: RecognitionAudioSource,
        tagSessionId: String
    ): TagMatchOutcome {
        val nowMs = System.currentTimeMillis()
        val payload = buildRecognitionRequestJson(
            signatureUri = signatureUri,
            sampleMs = sampleMs,
            timestampMs = nowMs,
            timeZoneId = TimeZone.getDefault().id,
            audioSource = audioSource
        )
        val requestUuid = UUID.randomUUID().toString()
        val url = "$ENDPOINT/$tagSessionId/$requestUuid" +
            "?sync=true&webv3=true&sampling=true&connected=&shazamapiversion=v3&sharehub=true&video=v3"

        val (code, responseText) = transport(url, payload)
        return when {
            code == 429 -> throw RecognitionFailure.RateLimited()
            code == 404 -> TagMatchOutcome.NoMatch
            code !in 200..299 -> throw RecognitionFailure.Server(code)
            else -> parseTagResponse(responseText, tagSessionId)
        }
    }

    companion object {
        const val ENDPOINT = "https://amp.shazam.com/discovery/v5/en/US/android/-/tag"
        private const val MIN_INTERVAL_MS = 450L
        private const val INITIAL_BACKOFF_MS = 1_600L
        private const val MAX_RATE_LIMIT_ATTEMPTS = 3
        private const val CACHE_TTL_MS = 5 * 60_000L
        private const val CACHE_SIZE = 24
        private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
        private const val USER_AGENT = "Dalvik/2.1.0 (Linux; U; Android 14; Pixel 8 Build/AP2A.240805.005)"

        internal fun buildRecognitionRequestJson(
            signatureUri: String,
            sampleMs: Long,
            timestampMs: Long,
            timeZoneId: String,
            audioSource: RecognitionAudioSource
        ): String {
            val geo = JSONObject().apply {
                put("altitude", 300.0)
                put("latitude", 45.0)
                put("longitude", 2.0)
            }
            val sig = JSONObject().apply {
                put("samplems", sampleMs)
                put("timestamp", timestampMs)
                put("uri", signatureUri)
                put("audiosource", audioSource.wireName)
            }
            return JSONObject().apply {
                put("geolocation", geo)
                put("signature", sig)
                put("timestamp", timestampMs)
                put("timezone", timeZoneId)
            }.toString()
        }

        /**
         * Parses Shazam's JSON response across both legacy `track` and v17 `results` / `resources` formats.
         */
        internal fun parseTagResponse(responseText: String, tagSessionId: String? = null): TagMatchOutcome {
            if (responseText.isBlank()) return TagMatchOutcome.NoMatch
            val root = try {
                JSONObject(responseText)
            } catch (_: Exception) {
                return TagMatchOutcome.NoMatch
            }

            // 1. Check server progressive retry directive (`results.retry.retryInMilliseconds` or top-level `retryms`)
            val topRetryMs = root.optLong("retryms", 0L)
            if (topRetryMs > 0L && root.optJSONObject("track") == null) {
                return TagMatchOutcome.Retry(topRetryMs)
            }
            val resultsObj = root.optJSONObject("results")
            val retryObj = resultsObj?.optJSONObject("retry")
            if (retryObj != null && !retryObj.isNull("retryInMilliseconds")) {
                val retryMs = retryObj.optLong("retryInMilliseconds", 0L)
                if (retryMs > 0L) {
                    return TagMatchOutcome.Retry(retryMs)
                }
            }

            // 2. Parse primary `track` object (Shazam discovery/v5 response)
            root.optJSONObject("track")?.let { track ->
                val title = track.safeOptString("title")
                if (title.isNotBlank()) {
                    val artist = track.safeOptString("subtitle", "Unknown Artist")
                    val key = track.safeOptString("key").ifBlank { null }
                    val url = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(track.safeOptString("url"))
                    val images = track.optJSONObject("images")
                    val coverRaw = images?.safeOptString("coverarthq")?.ifBlank { images.safeOptString("coverart") }
                    val coverUrl = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(coverRaw)

                    var album: String? = null
                    var releaseYear: String? = null
                    val sections: JSONArray? = track.optJSONArray("sections")
                    if (sections != null) {
                        for (i in 0 until sections.length()) {
                            val sec = sections.optJSONObject(i) ?: continue
                            if (sec.optString("type").equals("SONG", ignoreCase = true)) {
                                val metadata = sec.optJSONArray("metadata") ?: continue
                                for (j in 0 until metadata.length()) {
                                    val m = metadata.optJSONObject(j) ?: continue
                                    when (m.optString("title")) {
                                        "Album" -> album = m.safeOptString("text").ifBlank { album }
                                        "Released" -> releaseYear = m.safeOptString("text").ifBlank { releaseYear }
                                    }
                                }
                            }
                        }
                    }
                    val genre = track.optJSONObject("genres")?.safeOptString("primary")?.ifBlank { null }
                    val matchesArr = root.optJSONArray("matches")
                    val confidence = if (matchesArr != null && matchesArr.length() > 0) 0.97f else 0.94f

                    return TagMatchOutcome.Match(
                        RecognizedSong(
                            title = title,
                            artist = artist,
                            album = album,
                            coverUrl = coverUrl,
                            shazamUrl = url,
                            trackKey = key,
                            tagId = tagSessionId,
                            releaseYear = releaseYear,
                            genre = genre,
                            confidence = confidence
                        )
                    )
                }
            }

            // 3. Parse v17 resource-style response (`results.matches` + `resources.shazamSongs`),
            // excluding `ConfidenceLevel.UNKNOWN` entries as observed in `Shazam.apk` `defpackage.h8`.
            val matches = resultsObj?.optJSONArray("matches")
            val shazamSongs = root.optJSONObject("resources")?.optJSONObject("shazamSongs")
            if (matches != null && shazamSongs != null) {
                for (i in 0 until matches.length()) {
                    val matchObj = matches.optJSONObject(i) ?: continue
                    val id = matchObj.safeOptString("id")
                    if (id.isBlank()) continue
                    val songRes = shazamSongs.optJSONObject(id) ?: continue
                    val meta = songRes.optJSONObject("meta")
                    val confLevel = meta?.safeOptString("confidenceLevel").orEmpty()
                    if (confLevel.equals("UNKNOWN", ignoreCase = true)) continue

                    val attrs = songRes.optJSONObject("attributes") ?: continue
                    val title = attrs.safeOptString("title")
                    if (title.isBlank()) continue
                    val artist = attrs.safeOptString("artist", "Unknown Artist")
                    val album = attrs.safeOptString("album").ifBlank { null }
                    val artUrl = attrs.optJSONObject("artwork")?.safeOptString("url")
                        ?.replace("{w}", "600")?.replace("{h}", "600")
                        ?.let { NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(it) }
                    val webUrl = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(attrs.safeOptString("webUrl"))

                    return TagMatchOutcome.Match(
                        RecognizedSong(
                            title = title,
                            artist = artist,
                            album = album,
                            coverUrl = artUrl,
                            shazamUrl = webUrl,
                            trackKey = id,
                            tagId = root.optJSONObject("meta")?.safeOptString("tagId")?.ifBlank { tagSessionId } ?: tagSessionId,
                            confidence = if (confLevel.equals("HIGH", ignoreCase = true)) 0.98f else 0.92f
                        )
                    )
                }
            }

            return TagMatchOutcome.NoMatch
        }

        private suspend fun defaultHttpPost(urlStr: String, bodyJson: String): Pair<Int, String> =
            withContext(Dispatchers.IO) {
                val safeUrl = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(urlStr)
                    ?: throw SecurityException("Blocked non-HTTPS recognition request")

                val conn = URL(safeUrl).openConnection() as HttpURLConnection
                val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                    if (cause != null) runCatching { conn.disconnect() }
                }
                try {
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 15_000
                    conn.requestMethod = "POST"
                    conn.doOutput = true
                    conn.setRequestProperty("User-Agent", USER_AGENT)
                    conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    conn.setRequestProperty("Accept", "application/json")
                    conn.setRequestProperty("Content-Language", "en_US")

                    val payloadBytes = bodyJson.toByteArray(Charsets.UTF_8)
                    conn.setFixedLengthStreamingMode(payloadBytes.size)
                    conn.outputStream.use { it.write(payloadBytes) }

                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val bodyText = stream?.use { input ->
                        val buffer = ByteArray(8192)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            total += n
                            if (total > MAX_RESPONSE_BYTES) break
                            out.write(buffer, 0, n)
                        }
                        out.toString(Charsets.UTF_8.name())
                    }.orEmpty()
                    code to bodyText
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: IOException) {
                    throw RecognitionFailure.Network(e)
                } finally {
                    cancelHandle?.dispose()
                    runCatching { conn.disconnect() }
                }
            }

        private fun JSONObject.safeOptString(key: String, fallback: String = ""): String {
            if (isNull(key)) return fallback
            val value = optString(key, fallback).trim()
            return if (value.isEmpty() || value.equals("null", ignoreCase = true)) fallback else value
        }
    }
}
