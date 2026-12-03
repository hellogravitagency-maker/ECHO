package com.spotify.clone.core.data

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import javax.net.ssl.SSLException
import kotlin.random.Random

/** Non-2xx HTTP answer. 408, 429 and 5xx are retried by [NetworkSecurity.retryWithBackoff]. */
class HttpStatusException(val code: Int) : IOException("HTTP $code")

/**
 * Like [runCatching] but never swallows [CancellationException], so a cancelled coroutine keeps
 * cancelling instead of turning into a silent empty result. Use it around suspend calls.
 */
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

/**
 * Shared network and integrity validation helpers used across API clients,
 * media stream resolvers, offline downloaders, and the OTA updater.
 */
object NetworkSecurity {

    private const val DEFAULT_MAX_RESPONSE_BYTES = 4 * 1024 * 1024 // 4 MB cap

    private val UPGRADABLE_CDN_HOSTS = listOf(
        "saavncdn.com",
        "jiosaavn.com",
        "googleusercontent.com",
        "mzstatic.com",
        "dzcdn.net",
        "archive.org",
        "audius.co"
    )

    private val TRUSTED_UPDATE_BASE_HOSTS = listOf(
        "github.com",
        "githubusercontent.com",
        "githubassets.com",
        "cdn.jsdelivr.net"
    )

    private val TRUSTED_UPDATE_CDN_HOSTS = listOf(
        "s3.amazonaws.com",
        "blob.core.windows.net",
        "fastly.net",
        "cloudfront.net"
    )

    private fun hostMatches(host: String, suffix: String): Boolean {
        return host.equals(suffix, ignoreCase = true) ||
            host.endsWith(".$suffix", ignoreCase = true)
    }

    /**
     * Enforces HTTPS for network URLs. Upgrades known media CDN URLs from HTTP -> HTTPS
     * and rejects untrusted schemes (e.g., file://, javascript:, content://) or plain HTTP hosts.
     */
    fun enforceHttpsOrUpgradeKnownCdn(urlStr: String?): String? {
        val trimmed = urlStr?.trim().orEmpty()
        if (trimmed.isBlank()) return null

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }

        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return null

        return when (scheme) {
            "https" -> trimmed
            "http" -> {
                if (UPGRADABLE_CDN_HOSTS.any { hostMatches(host, it) }) {
                    "https://" + trimmed.substringAfter("://")
                } else {
                    null
                }
            }
            else -> null
        }
    }

    /**
     * Validates that an OTA update metadata or APK download URL uses HTTPS and points
     * to a trusted release host (optionally allowing official GitHub release CDN redirects).
     */
    fun isTrustedUpdateUrl(urlStr: String?, allowCdnRedirects: Boolean = false): Boolean {
        val trimmed = urlStr?.trim().orEmpty()
        if (trimmed.isBlank()) return false

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return false
        }

        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return false

        if (TRUSTED_UPDATE_BASE_HOSTS.any { hostMatches(host, it) }) return true
        if (allowCdnRedirects && TRUSTED_UPDATE_CDN_HOSTS.any { hostMatches(host, it) }) return true
        return false
    }

    /**
     * Reads UTF-8 text from an HTTP response stream up to [maxBytes] to guard against
     * oversized payloads or memory exhaustion from captive portals / malformed responses.
     */
    @Throws(IOException::class)
    fun readBoundedText(input: InputStream, maxBytes: Int = DEFAULT_MAX_RESPONSE_BYTES): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw IOException("HTTP response exceeded $maxBytes byte safety limit")
            }
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    // --- HTTP with timeouts, retry/backoff + jitter and cancellation -----------------------------

    const val DEFAULT_CONNECT_TIMEOUT_MS = 6_000
    const val DEFAULT_READ_TIMEOUT_MS = 8_000
    private const val NET_TAG = "NetworkSecurity"

    /** Transient failures worth another try: timeouts, resets, 408/429/5xx. Never cancellation. */
    fun isRetryable(t: Throwable): Boolean = when (t) {
        is CancellationException -> false
        is HttpStatusException -> t.code == 408 || t.code == 429 || t.code in 500..599
        is SecurityException -> false
        is UnknownHostException -> false
        is SSLException -> false
        is SocketTimeoutException -> true
        is IOException -> true
        else -> false
    }

    /**
     * Equal-jitter exponential backoff: half of the capped exponential step plus a random share of
     * the other half, so concurrent clients do not retry in lockstep. [attempt] is zero-based.
     */
    fun backoffDelayMs(
        attempt: Int,
        baseDelayMs: Long = 250L,
        maxDelayMs: Long = 2_500L,
        random: Random = Random.Default
    ): Long {
        val exp = baseDelayMs.coerceAtLeast(1L) shl attempt.coerceIn(0, 20)
        val cap = exp.coerceIn(1L, maxDelayMs.coerceAtLeast(1L))
        val half = cap / 2
        return half + if (cap - half > 0) random.nextLong(cap - half + 1) else 0L
    }

    /**
     * Runs [block] up to [maxAttempts] times, sleeping with [backoffDelayMs] between attempts while
     * [shouldRetry] accepts the failure. [CancellationException] is always rethrown immediately.
     */
    suspend fun <T> retryWithBackoff(
        maxAttempts: Int = 3,
        baseDelayMs: Long = 250L,
        maxDelayMs: Long = 2_500L,
        random: Random = Random.Default,
        shouldRetry: (Throwable) -> Boolean = ::isRetryable,
        sleep: suspend (Long) -> Unit = { delay(it) },
        block: suspend (attempt: Int) -> T
    ): T {
        var attempt = 0
        while (true) {
            try {
                return block(attempt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                attempt++
                if (attempt >= maxAttempts || !shouldRetry(e)) throw e
                sleep(backoffDelayMs(attempt - 1, baseDelayMs, maxDelayMs, random))
            }
        }
    }

    /**
     * GET [urlStr] (HTTPS only) and return the bounded response text, or null when the request
     * ultimately fails. Main-safe (runs on IO), retries transient failures, aborts the socket when
     * the calling coroutine is cancelled and rethrows [CancellationException] to the caller.
     */
    suspend fun httpGetText(
        urlStr: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
        maxAttempts: Int = 2,
        maxBytes: Int = DEFAULT_MAX_RESPONSE_BYTES
    ): String? = withContext(Dispatchers.IO) {
        try {
            val safeUrl = enforceHttpsOrUpgradeKnownCdn(urlStr)
                ?: throw SecurityException("Blocked non-HTTPS request")
            retryWithBackoff(maxAttempts = maxAttempts) {
                currentCoroutineContext().ensureActive()
                getOnce(safeUrl, headers, connectTimeoutMs, readTimeoutMs, maxBytes)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(NET_TAG, "GET failed (${e.javaClass.simpleName}: ${e.message})")
            null
        }
    }

    private suspend fun getOnce(
        safeUrl: String,
        headers: Map<String, String>,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        maxBytes: Int
    ): String {
        val conn = URL(safeUrl).openConnection() as HttpURLConnection
        // Blocking socket reads ignore coroutine cancellation, so close the socket on cancel.
        val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { conn.disconnect() }
        }
        try {
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.requestMethod = "GET"
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            val code = conn.responseCode
            if (code !in 200..299) throw HttpStatusException(code)
            return conn.inputStream.use { readBoundedText(it, maxBytes) }
        } finally {
            handle?.dispose()
            runCatching { conn.disconnect() }
        }
    }

    /**
     * Computes the lowercase SHA-256 hex digest of a local file.
     */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32768)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
