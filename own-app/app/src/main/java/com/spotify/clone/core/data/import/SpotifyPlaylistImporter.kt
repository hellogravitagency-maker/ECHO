package com.spotify.clone.core.data.import

import android.content.Context
import android.util.Log
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.NetworkSecurity
import com.spotify.clone.core.data.runCatchingCancellable
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class SpotifyImportResult(
    val playlist: Playlist,
    val totalFetched: Int,
    val matchedCount: Int
)

/**
 * Imports playlists from Spotify URLs/URIs (https://open.spotify.com/playlist/{id} or spotify:playlist:{id}).
 * Uses the public Spotify embed JSON (no API credentials are shipped in the app).
 */
class SpotifyPlaylistImporter(
    private val context: Context,
    private val audioRepository: AudioRepository = AudioRepository(context)
) {

    fun extractPlaylistId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.startsWith("spotify:playlist:", ignoreCase = true)) {
            return trimmed.substringAfter("spotify:playlist:").substringBefore("?").takeIf { it.isNotBlank() }
        }
        val urlRegex = Regex("""open\.spotify\.com/(?:intl-[a-z]{2}/)?playlist/([a-zA-Z0-9]+)""")
        urlRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        if (trimmed.matches(Regex("""[a-zA-Z0-9]{16,32}"""))) return trimmed
        return null
    }

    suspend fun importFromUrl(
        urlOrUri: String,
        saveToLibrary: Boolean = true,
        resolveStreams: Boolean = false
    ): Result<SpotifyImportResult> = withContext(Dispatchers.IO) {
        val playlistId = extractPlaylistId(urlOrUri)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid Spotify playlist URL or URI"))

        try {
            val (name, description, coverUrl, rawTracks) = fetchViaPublicEmbed(playlistId)

            if (rawTracks.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No tracks found in Spotify playlist"))
            }

            val resolvedTracks = if (resolveStreams) {
                rawTracks.map { t ->
                    val match = runCatchingCancellable {
                        audioRepository.search("${t.title} ${t.artistName}").firstOrNull()
                    }.getOrNull()
                    match ?: t
                }
            } else {
                rawTracks
            }

            val finalPlaylist = if (saveToLibrary) {
                val created = audioRepository.createPlaylist(
                    name = name.ifBlank { "Imported Spotify Playlist" },
                    description = description.ifBlank { "Imported from Spotify" }
                )
                resolvedTracks.forEach { track ->
                    audioRepository.addTrackToPlaylist(track, created.id)
                }
                created.copy(coverArtUrl = coverUrl, tracks = resolvedTracks)
            } else {
                Playlist(
                    id = "spotify_import_$playlistId",
                    name = name.ifBlank { "Imported Spotify Playlist" },
                    description = description.ifBlank { "Imported from Spotify" },
                    coverArtUrl = coverUrl,
                    ownerName = "Spotify Import",
                    tracks = resolvedTracks
                )
            }

            Result.success(
                SpotifyImportResult(
                    playlist = finalPlaylist,
                    totalFetched = rawTracks.size,
                    matchedCount = resolvedTracks.count { !it.mediaUri.startsWith("spotify:") }
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Spotify playlist import failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    private data class FetchedSpotifyPlaylist(
        val name: String,
        val description: String,
        val coverUrl: String,
        val tracks: List<Track>
    )

    private suspend fun fetchViaPublicEmbed(playlistId: String): FetchedSpotifyPlaylist {
        val embedUrl = "https://open.spotify.com/embed/playlist/$playlistId"
        val html = NetworkSecurity.httpGetText(
            urlStr = embedUrl,
            headers = mapOf(
                "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
            ),
            connectTimeoutMs = 15_000,
            readTimeoutMs = 15_000,
            maxAttempts = 1
        ) ?: return FetchedSpotifyPlaylist("Imported Playlist", "", "", emptyList())

        val nextDataMatch = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.getOrNull(1)
            ?: return FetchedSpotifyPlaylist("Imported Playlist", "", "", emptyList())

        val root = JSONObject(nextDataMatch)
        val entity = root.optJSONObject("props")
            ?.optJSONObject("pageProps")
            ?.optJSONObject("state")
            ?.optJSONObject("data")
            ?.optJSONObject("entity")
            ?: return FetchedSpotifyPlaylist("Imported Playlist", "", "", emptyList())

        val name = entity.optString("name", entity.optString("title", "Spotify Playlist"))
        val coverUrl = entity.optJSONObject("coverArt")
            ?.optJSONArray("sources")
            ?.optJSONObject(0)
            ?.optString("url", "") ?: ""

        val trackList = entity.optJSONArray("trackList")
            ?: return FetchedSpotifyPlaylist(name, "", coverUrl, emptyList())

        val tracks = mutableListOf<Track>()
        for (i in 0 until trackList.length()) {
            val item = trackList.optJSONObject(i) ?: continue
            val uri = item.optString("uri", "")
            val id = uri.substringAfterLast(":").ifBlank { "${playlistId}_$i" }
            val title = item.optString("title", "").takeIf { it.isNotBlank() } ?: continue
            val subtitle = item.optString("subtitle", "Unknown Artist")
            val durationMs = item.optLong("duration", 0L)
            val isExplicit = item.optBoolean("isExplicit", false)

            tracks.add(
                Track(
                    id = "spotify_$id",
                    title = title,
                    artistName = subtitle,
                    albumName = name,
                    coverArtUrl = coverUrl,
                    durationMs = durationMs,
                    mediaUri = uri.ifBlank { "spotify:track:$id" },
                    isExplicit = isExplicit
                )
            )
        }
        return FetchedSpotifyPlaylist(name, "Imported from Spotify", coverUrl, tracks)
    }

    companion object {
        private const val TAG = "SpotifyPlaylistImporter"
    }
}
