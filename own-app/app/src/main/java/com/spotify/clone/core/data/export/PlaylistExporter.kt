package com.spotify.clone.core.data.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.spotify.clone.core.download.TrackDownloadManager
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Generates clean shareable links for ECHO playlists and optionally exports M3U/M3U8 files.
 */
class PlaylistExporter(private val context: Context) {

    private val downloadManager by lazy { TrackDownloadManager.getInstance(context) }

    fun buildM3uContent(playlist: Playlist, resolveLocalFiles: Boolean = true): String =
        formatM3u(playlist) { track -> resolveExportUri(track, resolveLocalFiles) }

    companion object {
        const val SHARE_BASE_URL = "https://hellogravitagency-maker.github.io/ECHO"
        private val NON_ALNUM_DASH = Regex("[^a-z0-9]+")

        fun slugify(raw: String): String = raw
            .lowercase(Locale.ROOT)
            .replace(NON_ALNUM_DASH, "-")
            .trim('-')
            .take(48)

        fun buildShareLink(playlist: Playlist): String {
            val slug = slugify(playlist.name).ifEmpty {
                slugify(playlist.id).ifEmpty { "mix" }
            }
            return "$SHARE_BASE_URL/playlist/$slug"
        }

        fun buildShareMessage(playlist: Playlist): String {
            val count = playlist.tracks.size
            val suffix = if (count == 1) "1 song" else "$count songs"
            return "Listen to \"${playlist.name}\" ($suffix) on ECHO\n${buildShareLink(playlist)}"
        }

        fun createLinkShareIntent(playlist: Playlist): Intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "${playlist.name} — ECHO Playlist")
            putExtra(Intent.EXTRA_TEXT, buildShareMessage(playlist))
        }

        fun formatM3u(
            playlist: Playlist,
            uriResolver: (Track) -> String = { t -> t.mediaUri.ifBlank { "echo://track/${t.id}" } }
        ): String {
            val sb = StringBuilder()
            sb.appendLine("#EXTM3U")
            sb.appendLine("#PLAYLIST:${playlist.name}")
            for (track in playlist.tracks) {
                val seconds = (track.durationMs / 1000L).coerceAtLeast(0L)
                sb.appendLine("#EXTINF:$seconds,${track.artistName} - ${track.title}")
                sb.appendLine(uriResolver(track))
            }
            return sb.toString()
        }
    }

    private fun resolveExportUri(track: Track, resolveLocalFiles: Boolean): String {
        if (resolveLocalFiles) {
            val localFile = downloadManager.getDownloadedTrackFile(track.id)
            if (localFile != null && localFile.exists()) {
                return localFile.absolutePath
            }
        }
        return track.mediaUri.ifBlank { "echo://track/${track.id}" }
    }

    suspend fun exportToM3uFile(
        playlist: Playlist,
        useM3u8: Boolean = true,
        resolveLocalFiles: Boolean = true
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            // Stored under cacheDir/updates/exports so existing FileProvider path "updates/" covers it
            val exportDir = File(context.cacheDir, "updates/exports").apply {
                if (!exists()) mkdirs()
            }
            val safeName = playlist.name
                .replace(Regex("[^a-zA-Z0-9_\\- ]"), "_")
                .trim()
                .ifBlank { "playlist" }
            val ext = if (useM3u8) "m3u8" else "m3u"
            val outFile = File(exportDir, "$safeName.$ext")
            val content = buildM3uContent(playlist, resolveLocalFiles)
            outFile.writeText(content, StandardCharsets.UTF_8)
            Result.success(outFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun getShareableUri(file: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        return FileProvider.getUriForFile(context, authority, file)
    }

    suspend fun createShareIntent(playlist: Playlist, useM3u8: Boolean = true): Result<Intent> {
        val fileResult = exportToM3uFile(playlist, useM3u8 = useM3u8)
        return fileResult.map { file ->
            val uri = getShareableUri(file)
            Intent(Intent.ACTION_SEND).apply {
                type = if (useM3u8) "application/vnd.apple.mpegurl" else "audio/x-mpegurl"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "${playlist.name} (ECHO Playlist)")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }
}
