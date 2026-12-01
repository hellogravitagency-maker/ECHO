package com.spotify.clone.core.auto

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.flow.first
import java.util.concurrent.ConcurrentHashMap

/**
 * Hierarchical media browse tree for Android Auto (Media3 [MediaItem] tree).
 * Maps Echo's home mixes, liked songs, playlists, and search results into
 * browsable/playable [MediaItem] nodes and resolves media IDs back to [Track] queues.
 */
class EchoAutoMediaLibrary(private val context: Context) {

    private val repository = AudioRepository(context.applicationContext)
    private val trackCache = ConcurrentHashMap<String, Track>()
    private val playlistTrackCache = ConcurrentHashMap<String, List<Track>>()
    @Volatile
    private var lastSearchTracks: List<Track> = emptyList()

    fun getRootItem(): MediaItem = browsableItem(
        mediaId = ROOT_ID,
        title = "echo",
        subtitle = "Feel the sound",
        mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
    )

    suspend fun getChildren(parentId: String): List<MediaItem> {
        return when {
            parentId == ROOT_ID -> buildRootItems()
            parentId == HOME_ID -> {
                val playlists = runCatching { repository.getHomePlaylists() }.getOrDefault(emptyList())
                    .ifEmpty { SampleCatalog.samplePlaylists }
                playlists.map { playlist ->
                    playlistTrackCache[playlist.id] = playlist.tracks
                    playlist.tracks.forEach { trackCache[it.id] = it }
                    playlistToMediaItem(playlist)
                }
            }
            parentId == LIKED_ID -> {
                val liked = runCatching { repository.getFavoriteTracks().first() }.getOrDefault(emptyList())
                    .ifEmpty { SampleCatalog.sampleTracks.take(10) }
                liked.forEach { trackCache[it.id] = it }
                liked.map { trackToMediaItem(it, LIKED_ID) }
            }
            parentId == PLAYLISTS_ID -> {
                val playlists = runCatching { repository.getUserPlaylists().first() }.getOrDefault(emptyList())
                    .ifEmpty { SampleCatalog.samplePlaylists }
                playlists.map { playlist ->
                    playlistTrackCache[playlist.id] = playlist.tracks
                    playlist.tracks.forEach { trackCache[it.id] = it }
                    playlistToMediaItem(playlist)
                }
            }
            parentId.startsWith(PLAYLIST_PREFIX) -> {
                val playlistId = parentId.removePrefix(PLAYLIST_PREFIX)
                val cached = playlistTrackCache[playlistId]
                val tracks = cached
                    ?: runCatching { repository.getPlaylistById(playlistId)?.tracks }.getOrNull()
                    ?: SampleCatalog.samplePlaylists.find { it.id == playlistId }?.tracks
                    ?: emptyList()
                tracks.forEach { trackCache[it.id] = it }
                tracks.map { trackToMediaItem(it, parentId) }
            }
            else -> emptyList()
        }
    }

    suspend fun search(query: String): List<MediaItem> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val results = runCatching { repository.search(trimmed) }.getOrDefault(emptyList())
            .ifEmpty {
                SampleCatalog.sampleTracks.filter {
                    it.title.contains(trimmed, ignoreCase = true) ||
                        it.artistName.contains(trimmed, ignoreCase = true) ||
                        it.albumName.contains(trimmed, ignoreCase = true)
                }
            }
        val capped = results.take(25)
        lastSearchTracks = capped
        capped.forEach { trackCache[it.id] = it }
        return capped.map { trackToMediaItem(it, SEARCH_ID) }
    }

    suspend fun resolveItem(mediaId: String): MediaItem? {
        if (mediaId == ROOT_ID) return getRootItem()
        if (mediaId == HOME_ID || mediaId == LIKED_ID || mediaId == PLAYLISTS_ID) {
            return buildRootItems().find { it.mediaId == mediaId }
        }
        val resolved = resolveTrackAndQueue(mediaId) ?: return null
        return trackToMediaItem(resolved.first, mediaId.substringBefore("|", ROOT_ID))
    }

    suspend fun resolveTrackAndQueue(mediaId: String): Pair<Track, List<Track>>? {
        val parts = mediaId.split("|", limit = 2)
        val rawTrackId = if (parts.size == 2) parts[1] else mediaId
        val contextId = if (parts.size == 2) parts[0] else ""

        val track = trackCache[rawTrackId]
            ?: SampleCatalog.sampleTracks.find { it.id == rawTrackId }
            ?: runCatching { repository.getTrackById(rawTrackId) }.getOrNull()
            ?: return null

        val queue = when {
            contextId.startsWith(PLAYLIST_PREFIX) -> {
                val playlistId = contextId.removePrefix(PLAYLIST_PREFIX)
                playlistTrackCache[playlistId] ?: listOf(track)
            }
            contextId == LIKED_ID -> {
                runCatching { repository.getFavoriteTracks().first() }.getOrDefault(listOf(track))
            }
            contextId == SEARCH_ID -> {
                val searchQueue = lastSearchTracks
                if (searchQueue.any { it.id == track.id }) searchQueue else listOf(track)
            }
            else -> listOf(track)
        }
        return track to queue
    }

    private fun buildRootItems(): List<MediaItem> = listOf(
        browsableItem(
            mediaId = HOME_ID,
            title = "Home Mixes",
            subtitle = "Curated playlists for your drive",
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
        ),
        browsableItem(
            mediaId = LIKED_ID,
            title = "Liked Songs",
            subtitle = "Your favorite tracks",
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
        ),
        browsableItem(
            mediaId = PLAYLISTS_ID,
            title = "Playlists",
            subtitle = "Your saved collections",
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
        )
    )

    private fun browsableItem(
        mediaId: String,
        title: String,
        subtitle: String,
        mediaType: Int,
        artUri: String? = null
    ): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
            .apply {
                if (!artUri.isNullOrBlank()) {
                    setArtworkUri(Uri.parse(artUri))
                }
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun playlistToMediaItem(playlist: Playlist): MediaItem {
        return browsableItem(
            mediaId = "$PLAYLIST_PREFIX${playlist.id}",
            title = playlist.name,
            subtitle = "${playlist.tracks.size} tracks",
            mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
            artUri = playlist.coverArtUrl
        )
    }

    private fun trackToMediaItem(track: Track, parentContext: String): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artistName)
            .setAlbumTitle(track.albumName)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .apply {
                if (track.coverArtUrl.isNotBlank()) {
                    setArtworkUri(Uri.parse(track.coverArtUrl))
                }
            }
            .build()
        return MediaItem.Builder()
            .setMediaId("$parentContext|${track.id}")
            .setMediaMetadata(metadata)
            .build()
    }

    companion object {
        const val ROOT_ID = "echo_root"
        const val HOME_ID = "echo_home"
        const val LIKED_ID = "echo_liked"
        const val PLAYLISTS_ID = "echo_playlists"
        const val SEARCH_ID = "echo_search"
        const val PLAYLIST_PREFIX = "echo_playlist_"
    }
}
