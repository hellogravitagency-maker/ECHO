package com.spotify.clone.core.data

import android.util.Log
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import org.json.JSONException
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Service integrating with open cloud music streaming infrastructure (Audius decentralized music network).
 * Provides access to millions of full-length tracks, trending playlists, artist catalogs,
 * and high-bitrate streaming audio with zero DRM restrictions.
 */
class OpenMusicApiService(
    private val appName: String = "Echo"
) {
    private val baseUrl = "https://api.audius.co"
    private val encodedAppName = URLEncoder.encode(appName, "UTF-8")

    private fun JSONObject.safeOptString(key: String, fallback: String = ""): String {
        if (isNull(key)) return fallback
        val value = optString(key, fallback).trim()
        return if (value.isEmpty() || value.equals("null", ignoreCase = true)) fallback else value
    }

    /** GET [endpoint] (relative to [baseUrl]) and parse the `data` array; empty on any failure. */
    private suspend fun fetchDataArray(endpoint: String): org.json.JSONArray? {
        val body = NetworkSecurity.httpGetText(
            urlStr = "$baseUrl$endpoint",
            headers = mapOf("User-Agent" to USER_AGENT, "Accept" to "application/json"),
            connectTimeoutMs = 8_000,
            readTimeoutMs = 12_000,
            maxAttempts = 2
        ) ?: return null
        return try {
            JSONObject(body).optJSONArray("data")
        } catch (e: JSONException) {
            Log.w(TAG, "Unparseable response for $endpoint")
            null
        }
    }

    private fun parseTracks(data: org.json.JSONArray?): List<Track> {
        if (data == null) return emptyList()
        val tracks = ArrayList<Track>(data.length())
        for (i in 0 until data.length()) {
            val obj = data.optJSONObject(i) ?: continue
            parseTrack(obj)?.let { tracks.add(it) }
        }
        return tracks
    }

    /**
     * Fetches globally trending tracks for the Home screen.
     */
    suspend fun getTrendingTracks(limit: Int = 25): List<Track> =
        parseTracks(fetchDataArray("/v1/tracks/trending?app_name=$encodedAppName&limit=$limit"))

    /**
     * Searches the live global music catalog by query string.
     */
    suspend fun searchTracks(query: String, limit: Int = 20): List<Track> {
        if (query.isBlank()) return emptyList()
        val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
        return parseTracks(fetchDataArray("/v1/tracks/search?query=$encodedQuery&app_name=$encodedAppName&limit=$limit"))
    }

    /**
     * Fetches trending playlists with their tracks and artwork.
     */
    suspend fun getTrendingPlaylists(limit: Int = 10): List<Playlist> {
        val data = fetchDataArray("/v1/playlists/trending?app_name=$encodedAppName&limit=$limit") ?: return emptyList()
        val playlists = ArrayList<Playlist>(data.length())
        for (i in 0 until data.length()) {
            val obj = data.optJSONObject(i) ?: continue
            val id = obj.safeOptString("id")
            if (id.isBlank()) continue
            val artwork = obj.optJSONObject("artwork")
            val rawCover = artwork?.safeOptString("480x480")?.ifEmpty { artwork.safeOptString("150x150") }
            playlists.add(
                Playlist(
                    id = "audius_pl_$id",
                    name = obj.safeOptString("playlist_name", "Featured Playlist"),
                    description = obj.safeOptString("description"),
                    coverArtUrl = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(rawCover).orEmpty(),
                    ownerName = obj.optJSONObject("user")?.safeOptString("name", "Curator") ?: "Curator",
                    tracks = parseTracks(obj.optJSONArray("tracks"))
                )
            )
        }
        return playlists
    }

    /**
     * Fetches tracks for a specific playlist ID.
     */
    suspend fun getPlaylistTracks(playlistId: String): List<Track> {
        val cleanId = playlistId.removePrefix("audius_pl_").trim()
        if (cleanId.isBlank()) return emptyList()
        val encodedId = URLEncoder.encode(cleanId, "UTF-8")
        return parseTracks(fetchDataArray("/v1/playlists/$encodedId/tracks?app_name=$encodedAppName"))
    }

    private fun parseTrack(obj: JSONObject): Track? {
        val id = obj.safeOptString("id")
        if (id.isBlank()) return null
        if (obj.optBoolean("is_delete", false) || obj.optBoolean("is_unlisted", false)) return null
        if (!obj.optBoolean("is_streamable", true)) return null

        val title = obj.safeOptString("title", "Untitled")
        val artist = obj.optJSONObject("user")?.safeOptString("name", "Unknown Artist") ?: "Unknown Artist"
        val genre = obj.safeOptString("genre", "Music")

        val artwork = obj.optJSONObject("artwork")
        val rawArt = artwork?.safeOptString("480x480")?.ifEmpty { artwork.safeOptString("150x150") }
        // No borrowed artwork: an unknown cover stays blank so the UI draws its own placeholder.
        val artUrl = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(rawArt).orEmpty()

        // Duration is only what the API says; a missing value stays 0 instead of an invented 180 s.
        val durationSec = obj.optLong("duration", 0L).coerceAtLeast(0L)
        val encodedTrackId = URLEncoder.encode(id, "UTF-8")
        val streamUrl = "$baseUrl/v1/tracks/$encodedTrackId/stream?app_name=$encodedAppName"

        return Track(
            id = "audius_$id",
            title = title,
            artistName = artist,
            albumName = genre,
            coverArtUrl = artUrl,
            durationMs = durationSec * 1000L,
            mediaUri = streamUrl,
            isFavorite = false,
            isExplicit = false
        )
    }

    companion object {
        private const val TAG = "OpenMusicApiService"
        private const val USER_AGENT = "Echo/1.0 (Android)"
    }
}
