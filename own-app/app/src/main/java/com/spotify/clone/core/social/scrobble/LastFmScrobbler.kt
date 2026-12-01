package com.spotify.clone.core.social.scrobble

import android.content.Context
import android.content.SharedPreferences
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.TreeMap

/**
 * Shared Audioscrobbler 2.0 protocol client used by Last.fm and Libre.fm.
 */
internal object Audioscrobbler2Client {

    fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun signParams(params: Map<String, String>, apiSecret: String): String {
        val sorted = TreeMap(params)
        val sb = StringBuilder()
        for ((k, v) in sorted) {
            if (k == "format" || k == "callback") continue
            sb.append(k).append(v)
        }
        sb.append(apiSecret)
        return md5Hex(sb.toString())
    }

    fun postSigned(
        endpointUrl: String,
        params: Map<String, String>,
        apiSecret: String
    ): Result<JSONObject> {
        var conn: HttpURLConnection? = null
        return try {
            val allParams = params.toMutableMap()
            allParams["api_sig"] = signParams(allParams, apiSecret)
            allParams["format"] = "json"

            val formBody = allParams.entries.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }

            conn = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                setRequestProperty("User-Agent", "ECHO/2.4.1 (Android)")
            }

            conn.outputStream.use { it.write(formBody.toByteArray(StandardCharsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                return Result.failure(IllegalStateException("HTTP $code: $body"))
            }

            val json = if (body.isNotBlank()) JSONObject(body) else JSONObject()
            if (json.has("error")) {
                val errCode = json.optInt("error", -1)
                val msg = json.optString("message", "Audioscrobbler error $errCode")
                return Result.failure(IllegalStateException("Error $errCode: $msg"))
            }
            Result.success(json)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }
}

/**
 * Last.fm Scrobbler (API 2.0: auth.getMobileSession, track.updateNowPlaying, track.scrobble).
 */
class LastFmScrobbler(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_API_KEY, value.trim()).apply()

    var apiSecret: String
        get() = prefs.getString(KEY_API_SECRET, "") ?: ""
        set(value) = prefs.edit().putString(KEY_API_SECRET, value.trim()).apply()

    var sessionKey: String?
        get() = prefs.getString(KEY_SESSION_KEY, null)
        private set(value) {
            if (value.isNullOrBlank()) prefs.edit().remove(KEY_SESSION_KEY).apply()
            else prefs.edit().putString(KEY_SESSION_KEY, value).apply()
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
        get() = !sessionKey.isNullOrBlank() && apiKey.isNotBlank() && apiSecret.isNotBlank()

    suspend fun authenticate(user: String, password: String): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || apiSecret.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Last.fm API key/secret not configured"))
        }
        val params = mapOf(
            "method" to "auth.getMobileSession",
            "username" to user,
            "password" to password,
            "api_key" to apiKey
        )
        Audioscrobbler2Client.postSigned(ENDPOINT, params, apiSecret).mapCatching { json ->
            val session = json.getJSONObject("session")
            val key = session.getString("key")
            val name = session.optString("name", user)
            sessionKey = key
            username = name
            isEnabled = true
            name
        }
    }

    fun disconnect() {
        sessionKey = null
        username = null
        isEnabled = false
    }

    suspend fun updateNowPlaying(track: Track): Result<Unit> = withContext(Dispatchers.IO) {
        val sk = sessionKey ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        if (!isEnabled || apiKey.isBlank() || apiSecret.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Last.fm disabled"))
        }
        val params = buildMap {
            put("method", "track.updateNowPlaying")
            put("artist", track.artistName)
            put("track", track.title)
            if (track.albumName.isNotBlank()) put("album", track.albumName)
            if (track.durationMs > 0L) put("duration", (track.durationMs / 1000L).toString())
            put("api_key", apiKey)
            put("sk", sk)
        }
        Audioscrobbler2Client.postSigned(ENDPOINT, params, apiSecret).map { }
    }

    suspend fun scrobble(
        title: String,
        artistName: String,
        albumName: String,
        durationMs: Long,
        timestampSec: Long
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val sk = sessionKey ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        if (!isEnabled || apiKey.isBlank() || apiSecret.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Last.fm disabled"))
        }
        val params = buildMap {
            put("method", "track.scrobble")
            put("artist", artistName)
            put("track", title)
            put("timestamp", timestampSec.toString())
            if (albumName.isNotBlank()) put("album", albumName)
            if (durationMs > 0L) put("duration", (durationMs / 1000L).toString())
            put("api_key", apiKey)
            put("sk", sk)
        }
        Audioscrobbler2Client.postSigned(ENDPOINT, params, apiSecret).map { }
    }

    companion object {
        private const val ENDPOINT = "https://ws.audioscrobbler.com/2.0/"
        private const val PREFS_NAME = "echo_scrobble_prefs"
        private const val KEY_API_KEY = "lastfm_api_key"
        private const val KEY_API_SECRET = "lastfm_api_secret"
        private const val KEY_SESSION_KEY = "lastfm_session_key"
        private const val KEY_USERNAME = "lastfm_username"
        private const val KEY_ENABLED = "lastfm_enabled"
    }
}
