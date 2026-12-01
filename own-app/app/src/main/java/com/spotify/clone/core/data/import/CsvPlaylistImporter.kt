package com.spotify.clone.core.data.import

import android.content.Context
import android.net.Uri
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.UUID

enum class PlaylistImportFormat {
    CSV,
    M3U,
    M3U8
}

data class PlaylistImportResult(
    val playlist: Playlist,
    val format: PlaylistImportFormat,
    val importedCount: Int,
    val skippedCount: Int
)

/**
 * Imports playlists from CSV (Spotify/Apple/Soundiiz/TuneMyMusic/Echo exports)
 * and M3U / M3U8 files.
 */
class CsvPlaylistImporter(
    private val context: Context,
    private val audioRepository: AudioRepository = AudioRepository(context)
) {

    suspend fun importFromUri(
        uri: Uri,
        playlistName: String? = null,
        saveToLibrary: Boolean = true
    ): Result<PlaylistImportResult> = withContext(Dispatchers.IO) {
        try {
            val content = context.contentResolver.openInputStream(uri)?.use { stream ->
                readStream(stream)
            } ?: return@withContext Result.failure(IllegalStateException("Unable to open file"))

            val detectedName = playlistName
                ?: uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                ?: "Imported Playlist"

            val format = detectFormat(uri.toString(), content)
            importFromString(content, detectedName, format, saveToLibrary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importFromStream(
        inputStream: InputStream,
        playlistName: String = "Imported Playlist",
        formatHint: PlaylistImportFormat? = null,
        saveToLibrary: Boolean = true
    ): Result<PlaylistImportResult> = withContext(Dispatchers.IO) {
        try {
            val content = readStream(inputStream)
            val format = formatHint ?: detectFormat(playlistName, content)
            importFromString(content, playlistName, format, saveToLibrary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importFromString(
        content: String,
        playlistName: String = "Imported Playlist",
        format: PlaylistImportFormat = detectFormat(playlistName, content),
        saveToLibrary: Boolean = true
    ): Result<PlaylistImportResult> = withContext(Dispatchers.IO) {
        try {
            val (tracks, skipped, resolvedName) = when (format) {
                PlaylistImportFormat.CSV -> parseCsv(content, playlistName)
                PlaylistImportFormat.M3U, PlaylistImportFormat.M3U8 -> parseM3u(content, playlistName)
            }

            if (tracks.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No valid tracks found in file"))
            }

            val finalPlaylist = if (saveToLibrary) {
                val created = audioRepository.createPlaylist(
                    name = resolvedName,
                    description = "Imported (${format.name})"
                )
                tracks.forEach { audioRepository.addTrackToPlaylist(it, created.id) }
                created.copy(tracks = tracks)
            } else {
                Playlist(
                    id = "import_${UUID.randomUUID()}",
                    name = resolvedName,
                    description = "Imported (${format.name})",
                    coverArtUrl = tracks.firstOrNull()?.coverArtUrl ?: "",
                    ownerName = "You",
                    tracks = tracks
                )
            }

            Result.success(
                PlaylistImportResult(
                    playlist = finalPlaylist,
                    format = format,
                    importedCount = tracks.size,
                    skippedCount = skipped
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun readStream(stream: InputStream): String =
        stream.bufferedReader(StandardCharsets.UTF_8).readText().removePrefix("\uFEFF")

    fun detectFormat(fileNameOrUri: String, content: String): PlaylistImportFormat =
        detectPlaylistFormat(fileNameOrUri, content)

    private fun parseCsv(content: String, defaultName: String): ParsedPlaylistData =
        parseCsvContent(content, defaultName)

    private fun parseM3u(content: String, defaultName: String): ParsedPlaylistData =
        parseM3uContent(content, defaultName)

    companion object {
        data class ParsedPlaylistData(
            val tracks: List<Track>,
            val skipped: Int,
            val playlistName: String
        )

        fun detectPlaylistFormat(fileNameOrUri: String, content: String): PlaylistImportFormat {
            val lowerName = fileNameOrUri.lowercase()
            val trimmed = content.trimStart()
            return when {
                lowerName.endsWith(".m3u8") -> PlaylistImportFormat.M3U8
                lowerName.endsWith(".m3u") -> PlaylistImportFormat.M3U
                trimmed.startsWith("#EXTM3U", ignoreCase = true) || trimmed.startsWith("#EXTINF:", ignoreCase = true) ->
                    PlaylistImportFormat.M3U8
                else -> PlaylistImportFormat.CSV
            }
        }

        fun parseCsvContent(content: String, defaultName: String): ParsedPlaylistData {
            val lines = content.lines().filter { it.isNotBlank() }
            if (lines.isEmpty()) return ParsedPlaylistData(emptyList(), 0, defaultName)

            val headers = parseCsvRow(lines.first()).map { it.trim().lowercase() }
            val titleIdx = findColumnIndex(headers, listOf("track name", "title", "track", "name", "song"))
            val artistIdx = findColumnIndex(headers, listOf("artist name(s)", "artist name", "artist", "artists"))
            val albumIdx = findColumnIndex(headers, listOf("album name", "album"))
            val durationIdx = findColumnIndex(headers, listOf("duration (ms)", "duration_ms", "duration"))
            val uriIdx = findColumnIndex(headers, listOf("track uri", "uri", "url", "mediauri", "path"))

            val hasHeader = titleIdx >= 0 || artistIdx >= 0
            val startRow = if (hasHeader) 1 else 0

            val tracks = mutableListOf<Track>()
            var skipped = 0

            for (i in startRow until lines.size) {
                val cols = parseCsvRow(lines[i])
                if (cols.isEmpty()) {
                    skipped++
                    continue
                }

                val title = if (hasHeader && titleIdx >= 0) cols.getOrNull(titleIdx)?.trim().orEmpty() else cols.getOrNull(0)?.trim().orEmpty()
                if (title.isBlank()) {
                    skipped++
                    continue
                }
                val artist = if (hasHeader && artistIdx >= 0) cols.getOrNull(artistIdx)?.trim().orEmpty() else cols.getOrNull(1)?.trim().orEmpty()
                val album = if (hasHeader && albumIdx >= 0) cols.getOrNull(albumIdx)?.trim().orEmpty() else cols.getOrNull(2)?.trim().orEmpty()
                val rawDuration = if (hasHeader && durationIdx >= 0) cols.getOrNull(durationIdx)?.trim()?.toLongOrNull() ?: 0L else 0L
                val durationMs = if (rawDuration in 1L..3600L) rawDuration * 1000L else rawDuration
                val mediaUri = if (hasHeader && uriIdx >= 0) cols.getOrNull(uriIdx)?.trim().orEmpty() else ""

                val stableId = "csv_${(title + "_" + artist).hashCode().toUInt()}"
                tracks.add(
                    Track(
                        id = stableId,
                        title = title,
                        artistName = artist.ifBlank { "Unknown Artist" },
                        albumName = album.ifBlank { "Imported" },
                        coverArtUrl = "",
                        durationMs = durationMs,
                        mediaUri = mediaUri
                    )
                )
            }
            return ParsedPlaylistData(tracks, skipped, defaultName)
        }

        fun parseM3uContent(content: String, defaultName: String): ParsedPlaylistData {
            val lines = content.lines()
            val tracks = mutableListOf<Track>()
            val skipped = 0
            var resolvedName = defaultName

            var pendingTitle: String? = null
            var pendingArtist: String? = null
            var pendingDurationMs = 0L

            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isBlank()) continue

                if (line.startsWith("#PLAYLIST:", ignoreCase = true)) {
                    val name = line.substringAfter(":").trim()
                    if (name.isNotBlank()) resolvedName = name
                    continue
                }

                if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                    val meta = line.substringAfter(":")
                    val durationSec = meta.substringBefore(",").trim().toLongOrNull() ?: 0L
                    pendingDurationMs = if (durationSec > 0L) durationSec * 1000L else 0L
                    val display = meta.substringAfter(",", "").trim()
                    if (display.contains(" - ")) {
                        pendingArtist = display.substringBefore(" - ").trim()
                        pendingTitle = display.substringAfter(" - ").trim()
                    } else {
                        pendingTitle = display
                        pendingArtist = "Unknown Artist"
                    }
                    continue
                }

                if (line.startsWith("#")) continue

                val fallbackTitle = line.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
                val title = pendingTitle?.takeIf { it.isNotBlank() } ?: fallbackTitle.ifBlank { "Track ${tracks.size + 1}" }
                val artist = pendingArtist?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
                val id = "m3u_${(title + "_" + line).hashCode().toUInt()}"

                tracks.add(
                    Track(
                        id = id,
                        title = title,
                        artistName = artist,
                        albumName = resolvedName,
                        coverArtUrl = "",
                        durationMs = pendingDurationMs,
                        mediaUri = line
                    )
                )

                pendingTitle = null
                pendingArtist = null
                pendingDurationMs = 0L
            }

            return ParsedPlaylistData(tracks, skipped, resolvedName)
        }

        private fun findColumnIndex(headers: List<String>, candidates: List<String>): Int {
            for (candidate in candidates) {
                val idx = headers.indexOfFirst { it == candidate || it.contains(candidate) }
                if (idx >= 0) return idx
            }
            return -1
        }

        private fun parseCsvRow(line: String): List<String> {
            val result = mutableListOf<String>()
            val current = StringBuilder()
            var inQuotes = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                when {
                    ch == '"' -> {
                        if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                            current.append('"')
                            i++
                        } else {
                            inQuotes = !inQuotes
                        }
                    }
                    ch == ',' && !inQuotes -> {
                        result.add(current.toString())
                        current.clear()
                    }
                    else -> current.append(ch)
                }
                i++
            }
            result.add(current.toString())
            return result
        }
    }
}
