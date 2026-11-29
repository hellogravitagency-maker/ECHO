package com.spotify.clone.core.social.scrobble

import android.content.Context
import android.content.SharedPreferences
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Libre.fm Scrobbler (GNU FM / Audioscrobbler 2.0 compatible endpoint).
 */
class LibreFmScrobbler(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, DEFAULT_KEY) ?: DEFAULT_KEY
        set(value) = prefs.edit().putString(KEY_API_KEY, value.trim()).apply()

    var apiSecret: String
        get() = prefs.getString(KEY_API_SECRET, DEFAULT_SECRET) ?: DEFAULT_SECRET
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
        get() = !sessionKey.isNullOrBlank()

    suspend fun authenticate(user: String, password: String): Result<String> = withContext(Dispatchers.IO) {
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
        if (!isEnabled) return@withContext Result.failure(IllegalStateException("Libre.fm disabled"))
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
        if (!isEnabled) return@withContext Result.failure(IllegalStateException("Libre.fm disabled"))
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
        private const val ENDPOINT = "https://libre.fm/2.0/"
        private const val PREFS_NAME = "echo_scrobble_prefs"
        private const val DEFAULT_KEY = "echo_librefm_client"
        private const val DEFAULT_SECRET = "echo_librefm_secret"
        private const val KEY_API_KEY = "librefm_api_key"
        private const val KEY_API_SECRET = "librefm_api_secret"
        private const val KEY_SESSION_KEY = "librefm_session_key"
        private const val KEY_USERNAME = "librefm_username"
        private const val KEY_ENABLED = "librefm_enabled"
    }
}
