package com.spotify.clone.core.social.scrobble

import android.content.Context
import android.content.SharedPreferences
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * ListenBrainz API v1 Scrobbler (https://api.listenbrainz.org/1/submit-listens).
 */
class ListenBrainzScrobbler(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var userToken: String?
        get() = prefs.getString(KEY_TOKEN, null)
        private set(value) {
            if (value.isNullOrBlank()) prefs.edit().remove(KEY_TOKEN).apply()
            else prefs.edit().putString(KEY_TOKEN, value.trim()).apply()
        }

    var username: String?
        get() = prefs.getString(KEY_USERNAME, null)
        private set(value) {
            if (value.isNullOrBlank()) prefs.edit().remove(KEY_USERNAME).apply()
            else prefs.edit().putString(KEY_USERNAME, value).apply()
        }

    var isEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    val isAuthenticated: Boolean
        get() = !userToken.isNullOrBlank()

    suspend fun validateAndSaveToken(token: String): Result<String> = withContext(Dispatchers.IO) {
        val clean = token.trim()
        if (clean.isBlank()) return@withContext Result.failure(IllegalArgumentException("Token cannot be empty"))
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("https://api.listenbrainz.org/1/validate-token").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Authorization", "Token $clean")
                setRequestProperty("User-Agent", "ECHO/2.4.1 (Android)")
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                return@withContext Result.failure(IllegalStateException("HTTP $code: $body"))
            }
            val json = JSONObject(body)
            if (!json.optBoolean("valid", false)) {
                return@withContext Result.failure(IllegalStateException("Invalid ListenBrainz token"))
            }
            val name = json.optString("user_name", "ListenBrainz User")
            userToken = clean
            username = name
            isEnabled = true
            Result.success(name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    fun disconnect() {
        userToken = null
        username = null
        isEnabled = false
    }

    suspend fun updateNowPlaying(track: Track): Result<Unit> = submitListen(
        listenType = "playing_now",
        title = track.title,
        artistName = track.artistName,
        albumName = track.albumName,
        durationMs = track.durationMs,
        timestampSec = null
    )

    suspend fun scrobble(
        title: String,
        artistName: String,
        albumName: String,
        durationMs: Long,
        timestampSec: Long
    ): Result<Unit> = submitListen(
        listenType = "single",
        title = title,
        artistName = artistName,
        albumName = albumName,
        durationMs = durationMs,
        timestampSec = timestampSec
    )

    private suspend fun submitListen(
        listenType: String,
        title: String,
        artistName: String,
        albumName: String,
        durationMs: Long,
        timestampSec: Long?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val token = userToken ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        if (!isEnabled) return@withContext Result.failure(IllegalStateException("ListenBrainz disabled"))

        var conn: HttpURLConnection? = null
        try {
            val additionalInfo = JSONObject().apply {
                put("media_player", "ECHO")
                put("submission_client", "ECHO")
                if (durationMs > 0L) put("duration_ms", durationMs)
            }
            val trackMeta = JSONObject().apply {
                put("artist_name", artistName)
                put("track_name", title)
                if (albumName.isNotBlank()) put("release_name", albumName)
                put("additional_info", additionalInfo)
            }
            val listenItem = JSONObject().apply {
                put("track_metadata", trackMeta)
                if (timestampSec != null) put("listened_at", timestampSec)
            }
            val root = JSONObject().apply {
                put("listen_type", listenType)
                put("payload", JSONArray().put(listenItem))
            }

            conn = (URL("https://api.listenbrainz.org/1/submit-listens").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Authorization", "Token $token")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("User-Agent", "ECHO/2.4.1 (Android)")
            }
            conn.outputStream.use { it.write(root.toString().toByteArray(StandardCharsets.UTF_8)) }

            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (code in 200..299) {
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException("HTTP $code: $body"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val PREFS_NAME = "echo_scrobble_prefs"
        private const val KEY_TOKEN = "listenbrainz_token"
        private const val KEY_USERNAME = "listenbrainz_username"
        private const val KEY_ENABLED = "listenbrainz_enabled"
    }
}
