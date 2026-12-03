package com.spotify.clone.core.download

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log
import com.spotify.clone.core.data.FullTrackStreamResolver
import com.spotify.clone.core.data.NetworkSecurity
import com.spotify.clone.core.lyrics.LyricsRepository
import com.spotify.clone.core.model.LyricLine
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import com.spotify.clone.core.notifications.EchoNotificationManager

enum class DownloadQuality(
    val id: String,
    val label: String,
    val bitDepth: Int,
    val sampleRateHz: Int,
    val preferredBitrateKbps: Int,
    val badge: String
) {
    HI_RES_24_192("hi_res_24_192", "Hi-Res 24-bit / 192 kHz", 24, 192_000, 9216, "24/192"),
    HI_RES_24_96("hi_res_24_96", "Hi-Res 24-bit / 96 kHz", 24, 96_000, 4608, "24/96"),
    CD_16_44("cd_16_44", "CD Lossless 16-bit / 44.1 kHz", 16, 44_100, 1411, "16/44.1"),
    HIGH_320K("high_320k", "High 320 kbps", 16, 44_100, 320, "320k"),
    PROMPT("prompt", "Always Ask", 16, 44_100, 320, "Ask");

    companion object {
        fun fromId(id: String?): DownloadQuality =
            entries.firstOrNull { it.id == id } ?: HIGH_320K
    }
}

enum class DownloadFolderStructure(val id: String, val label: String, val example: String) {
    FLAT("flat", "Flat (All in one folder)", "Music/Track.m4a"),
    ARTIST_ALBUM("artist_album", "Artist / Album", "Artist/Album/Track.m4a"),
    ARTIST_YEAR_ALBUM("artist_year_album", "Artist / (Year) Album", "Artist/(2024) Album/Track.m4a"),
    ALBUM_ONLY("album_only", "Album Only", "Album/Track.m4a");

    companion object {
        fun fromId(id: String?): DownloadFolderStructure =
            entries.firstOrNull { it.id == id } ?: FLAT
    }
}

/**
 * High-performance, offline audio download manager for ECHO.
 * Handles background streaming downloads, quality selection, folder layouts,
 * SAF SD card storage, ID3/metadata embedding, .lrc companion files,
 * and offline playback resolution.
 */
class TrackDownloadManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val stateLock = Any()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val inFlightDownloads = ConcurrentHashMap<String, Deferred<Boolean>>()
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _downloadedTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadedTrackIds: StateFlow<Set<String>> = _downloadedTrackIds.asStateFlow()

    private val _standaloneTrackIds = MutableStateFlow<Set<String>>(emptySet())

    private val _downloadedPlaylistIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadedPlaylistIds: StateFlow<Set<String>> = _downloadedPlaylistIds.asStateFlow()

    private val _activeDownloads = MutableStateFlow<Map<String, Float>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, Float>> = _activeDownloads.asStateFlow()

    private val _downloadQuality = MutableStateFlow(
        DownloadQuality.fromId(prefs.getString(KEY_DOWNLOAD_QUALITY, DownloadQuality.HIGH_320K.id))
    )
    val downloadQuality: StateFlow<DownloadQuality> = _downloadQuality.asStateFlow()

    private val _folderStructure = MutableStateFlow(
        DownloadFolderStructure.fromId(prefs.getString(KEY_FOLDER_STRUCTURE, DownloadFolderStructure.FLAT.id))
    )
    val folderStructure: StateFlow<DownloadFolderStructure> = _folderStructure.asStateFlow()

    private val _safTreeUri = MutableStateFlow(
        prefs.getString(KEY_SAF_TREE_URI, null)?.let { runCatching { Uri.parse(it) }.getOrNull() }
    )
    val safTreeUri: StateFlow<Uri?> = _safTreeUri.asStateFlow()

    private val _generateLrcCompanion = MutableStateFlow(
        prefs.getBoolean(KEY_GENERATE_LRC, true)
    )
    val generateLrcCompanion: StateFlow<Boolean> = _generateLrcCompanion.asStateFlow()

    private val downloadDir: File
        get() {
            val dir = appContext.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: File(appContext.filesDir, "offline_tracks")
            if (!dir.exists()) dir.mkdirs()
            return dir
        }

    init {
        loadPersistedState()
    }

    fun setDownloadQuality(quality: DownloadQuality) {
        _downloadQuality.value = quality
        prefs.edit().putString(KEY_DOWNLOAD_QUALITY, quality.id).apply()
    }

    fun setFolderStructure(structure: DownloadFolderStructure) {
        _folderStructure.value = structure
        prefs.edit().putString(KEY_FOLDER_STRUCTURE, structure.id).apply()
    }

    fun setGenerateLrcCompanion(enabled: Boolean) {
        _generateLrcCompanion.value = enabled
        prefs.edit().putBoolean(KEY_GENERATE_LRC, enabled).apply()
    }

    fun setSafTreeUri(uri: Uri?) {
        if (uri != null) {
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                appContext.contentResolver.takePersistableUriPermission(uri, flags)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to persist SAF URI permission: ${e.message}")
            }
            prefs.edit().putString(KEY_SAF_TREE_URI, uri.toString()).apply()
        } else {
            prefs.edit().remove(KEY_SAF_TREE_URI).apply()
        }
        _safTreeUri.value = uri
    }

    private fun sanitizedBaseName(name: String): String =
        name.replace(Regex("[^a-zA-Z0-9_\\- ]"), "_").trim().ifBlank { "track" }

    private fun sanitizedId(trackId: String): String =
        trackId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")

    private fun getTrackFileName(trackId: String, extension: String = "mp3"): String =
        "${sanitizedId(trackId)}.$extension"

    private fun resolveSubfolderSegments(
        track: Track,
        structure: DownloadFolderStructure = _folderStructure.value,
        releaseYear: Int? = null
    ): List<String> {
        val artist = sanitizedBaseName(track.artistName.ifBlank { "Unknown Artist" })
        val album = sanitizedBaseName(track.albumName.ifBlank { "Unknown Album" })
        return when (structure) {
            DownloadFolderStructure.FLAT -> emptyList()
            DownloadFolderStructure.ARTIST_ALBUM -> listOf(artist, album)
            DownloadFolderStructure.ARTIST_YEAR_ALBUM -> {
                val albumPart = if (releaseYear != null && releaseYear > 0) "($releaseYear) $album" else album
                listOf(artist, albumPart)
            }
            DownloadFolderStructure.ALBUM_ONLY -> listOf(album)
        }
    }

    private fun getTargetDirectoryForTrack(track: Track): File {
        val segments = resolveSubfolderSegments(track)
        var current = downloadDir
        for (segment in segments) {
            current = File(current, segment)
        }
        if (!current.exists()) current.mkdirs()
        return current
    }

    private fun findTrackFileOnDisk(trackId: String): File? {
        val savedPath = prefs.getString("track_path_$trackId", null)
        if (!savedPath.isNullOrBlank()) {
            val f = File(savedPath)
            if (f.exists() && f.length() > 50_000L) return f
        }
        val base = sanitizedId(trackId)
        val candidates = listOf("flac", "wav", "m4a", "mp4", "mp3", "aac")
        for (ext in candidates) {
            val f = File(downloadDir, "$base.$ext")
            if (f.exists() && f.length() > 50_000L) return f
        }
        return null
    }

    private fun findSafUriForTrack(trackId: String): Uri? {
        val saved = prefs.getString("track_saf_uri_$trackId", null) ?: return null
        return runCatching {
            val uri = Uri.parse(saved)
            appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { fd ->
                if (fd.length > 50_000L || fd.length == -1L) uri else null
            }
        }.getOrNull()
    }

    private fun loadPersistedState() {
        val tracksSet = prefs.getStringSet(KEY_DOWNLOADED_TRACK_IDS, emptySet())?.toSet() ?: emptySet()
        _downloadedTrackIds.value = tracksSet

        val playlistSet = prefs.getStringSet(KEY_DOWNLOADED_PLAYLIST_IDS, emptySet())?.toSet() ?: emptySet()
        _downloadedPlaylistIds.value = playlistSet

        val persistedStandalone = prefs.getStringSet(KEY_STANDALONE_TRACK_IDS, null)?.toSet()
        if (persistedStandalone != null) {
            _standaloneTrackIds.value = persistedStandalone.intersect(tracksSet)
        }

        // Verify files actually exist on disk or SAF off the caller thread
        scope.launch {
            val invalidTrackIds = tracksSet.filter { trackId ->
                findTrackFileOnDisk(trackId) == null && findSafUriForTrack(trackId) == null
            }.toSet()
            val playlistTrackIds = if (persistedStandalone == null) {
                _downloadedPlaylistIds.value.flatMap { pid ->
                    getDownloadedPlaylist(pid)?.tracks?.map { it.id }.orEmpty()
                }.toSet()
            } else {
                emptySet()
            }

            synchronized(stateLock) {
                val current = _downloadedTrackIds.value
                val validTrackIds = current - invalidTrackIds
                if (validTrackIds.size != current.size) {
                    prefs.edit().putStringSet(KEY_DOWNLOADED_TRACK_IDS, validTrackIds).apply()
                    _downloadedTrackIds.value = validTrackIds
                }

                if (persistedStandalone != null) {
                    _standaloneTrackIds.value = _standaloneTrackIds.value.intersect(validTrackIds)
                } else {
                    val inferredStandalone = validTrackIds - playlistTrackIds
                    _standaloneTrackIds.value = inferredStandalone
                    prefs.edit().putStringSet(KEY_STANDALONE_TRACK_IDS, inferredStandalone).apply()
                }
            }
        }
    }

    fun isTrackDownloaded(trackId: String): Boolean {
        return _downloadedTrackIds.value.contains(trackId)
    }

    fun isPlaylistDownloaded(playlistId: String): Boolean {
        return _downloadedPlaylistIds.value.contains(playlistId)
    }

    fun isTrackDownloading(trackId: String): Boolean {
        return _activeDownloads.value.containsKey(trackId)
    }

    fun getDownloadedTrackFile(trackId: String): File? = findTrackFileOnDisk(trackId)

    suspend fun ensureDownloadedTrackFile(track: Track): File? {
        val existing = getDownloadedTrackFile(track.id)
        if (existing != null) return existing
        val success = performTrackDownload(track, _downloadQuality.value)
        return if (success) getDownloadedTrackFile(track.id) else null
    }

    fun resolveTrackForPlayback(track: Track): Track {
        val localFile = getDownloadedTrackFile(track.id)
        if (localFile != null && localFile.exists() && localFile.length() > 50_000L) {
            return track.copy(mediaUri = Uri.fromFile(localFile).toString())
        }
        val safUri = findSafUriForTrack(track.id)
        if (safUri != null) {
            return track.copy(mediaUri = safUri.toString())
        }
        return track
    }

    fun downloadTrack(
        track: Track,
        quality: DownloadQuality = _downloadQuality.value,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        if (isTrackDownloaded(track.id)) {
            synchronized(stateLock) {
                val updatedStandalone = _standaloneTrackIds.value + track.id
                _standaloneTrackIds.value = updatedStandalone
                prefs.edit().putStringSet(KEY_STANDALONE_TRACK_IDS, updatedStandalone.toSet()).apply()
            }
            onComplete?.invoke(true)
            return
        }

        scope.launch {
            val effectiveQuality = if (quality == DownloadQuality.PROMPT) DownloadQuality.HIGH_320K else quality
            val success = performTrackDownloadDeduplicated(track, effectiveQuality)
            if (success) {
                synchronized(stateLock) {
                    val updatedStandalone = _standaloneTrackIds.value + track.id
                    _standaloneTrackIds.value = updatedStandalone
                    prefs.edit().putStringSet(KEY_STANDALONE_TRACK_IDS, updatedStandalone.toSet()).apply()
                }
                // Notify user that the track is ready offline
                EchoNotificationManager.showDownloadComplete(appContext, track)
            } else {
                EchoNotificationManager.showDownloadFailed(appContext, track)
            }
            withContext(Dispatchers.Main) {
                onComplete?.invoke(success)
            }
        }
    }

    private suspend fun performTrackDownloadDeduplicated(
        track: Track,
        quality: DownloadQuality = _downloadQuality.value
    ): Boolean {
        val deferred = synchronized(inFlightDownloads) {
            inFlightDownloads[track.id] ?: scope.async(start = CoroutineStart.LAZY) {
                try {
                    performTrackDownload(track, quality)
                } finally {
                    synchronized(inFlightDownloads) {
                        inFlightDownloads.remove(track.id)
                    }
                }
            }.also { inFlightDownloads[track.id] = it }
        }
        return deferred.await()
    }

    private fun openDownloadConnection(urlStr: String): HttpURLConnection? {
        var currentUrl = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(urlStr) ?: return null
        val maxRedirects = 5
        for (hop in 0..maxRedirects) {
            val url = URL(currentUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = false
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
                )
                if (currentUrl.contains("saavncdn.com") || currentUrl.contains("jiosaavn.com")) {
                    setRequestProperty("Referer", "https://www.jiosaavn.com/")
                }
                setRequestProperty("Accept", "*/*")
            }

            try {
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 || code == 308
                ) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) return null
                    val resolvedNext = if (location.startsWith("http", ignoreCase = true)) {
                        location
                    } else {
                        URL(url, location).toString()
                    }
                    currentUrl = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(resolvedNext) ?: return null
                    continue
                }

                if (code in 200..299) {
                    return conn
                } else {
                    conn.disconnect()
                    return null
                }
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
        }
        return null
    }

    private fun buildCandidateUrls(streamUrl: String, quality: DownloadQuality): List<String> {
        val candidateUrls = mutableListOf<String>()
        if (streamUrl.contains("saavncdn.com")) {
            val cleanBase = streamUrl.substringBefore("?")
            when (quality) {
                DownloadQuality.HI_RES_24_192,
                DownloadQuality.HI_RES_24_96,
                DownloadQuality.CD_16_44,
                DownloadQuality.HIGH_320K,
                DownloadQuality.PROMPT -> {
                    candidateUrls.add(cleanBase.replace(Regex("_(96|160)\\.mp4"), "_320.mp4"))
                    candidateUrls.add(cleanBase.replace(Regex("_(96|320)\\.mp4"), "_160.mp4"))
                }
            }
            candidateUrls.add(cleanBase)
            candidateUrls.add(streamUrl)
        } else {
            candidateUrls.add(streamUrl)
        }
        return candidateUrls.distinct()
    }

    private suspend fun performTrackDownload(
        track: Track,
        quality: DownloadQuality = _downloadQuality.value
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            _activeDownloads.update { it + (track.id to 0.05f) }

            // 1. Resolve raw audio stream URL
            var streamUrl: String? = track.mediaUri
            if (FullTrackStreamResolver.needsResolution(track)) {
                streamUrl = if (track.mediaUri.startsWith("saavn_enc:")) {
                    val encUrl = track.mediaUri.removePrefix("saavn_enc:")
                    FullTrackStreamResolver.resolveAuthToken(encUrl, bitrate = "320")
                        ?: FullTrackStreamResolver.resolveAuthToken(encUrl, bitrate = "160")
                        ?: FullTrackStreamResolver.resolveStreamUrl(
                            title = track.title,
                            artistName = track.artistName,
                            albumName = track.albumName,
                            durationMs = track.durationMs.takeIf { it > 0L },
                            languageHint = track.genre,
                            trackIdHint = track.id
                        )
                } else {
                    FullTrackStreamResolver.resolveStreamUrl(
                        title = track.title,
                        artistName = track.artistName,
                        albumName = track.albumName,
                        durationMs = track.durationMs.takeIf { it > 0L },
                        languageHint = track.genre,
                        trackIdHint = track.id
                    )
                }
            }

            if (streamUrl.isNullOrBlank() || streamUrl == "false" || streamUrl.startsWith("saavn_enc:") || streamUrl.startsWith("spotify:")) {
                streamUrl = FullTrackStreamResolver.resolveStreamUrl(
                    title = track.title,
                    artistName = track.artistName,
                    albumName = track.albumName,
                    durationMs = track.durationMs.takeIf { it > 0L },
                    languageHint = track.genre,
                    trackIdHint = track.id
                )
            }

            if (streamUrl.isNullOrBlank() || streamUrl == "false") {
                Log.e(TAG, "Failed to resolve stream URL for track: ${track.title}")
                _activeDownloads.update { it - track.id }
                return@withContext false
            }

            // 2. Build candidate URLs for requested DownloadQuality
            val candidateUrls = buildCandidateUrls(streamUrl, quality)

            // 3. Connect to working HTTPS URL
            var activeConnection: HttpURLConnection? = null
            var chosenCandidate: String? = null
            for (candidate in candidateUrls) {
                try {
                    val conn = openDownloadConnection(candidate)
                    if (conn != null) {
                        activeConnection = conn
                        chosenCandidate = conn.url?.toString() ?: candidate
                        break
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Download connection attempt failed: ${e.message}")
                }
            }

            if (activeConnection == null) {
                Log.e(TAG, "All download candidate URLs failed for track: ${track.title}")
                _activeDownloads.update { it - track.id }
                return@withContext false
            }

            val connection = activeConnection
            val contentType = connection.contentType?.lowercase() ?: ""
            val resolvedExt = when {
                chosenCandidate?.contains(".flac", ignoreCase = true) == true || contentType.contains("flac") -> "flac"
                chosenCandidate?.contains(".wav", ignoreCase = true) == true || contentType.contains("wav") -> "wav"
                chosenCandidate?.contains(".mp4", ignoreCase = true) == true ||
                    chosenCandidate?.contains(".m4a", ignoreCase = true) == true ||
                    contentType.contains("mp4") || contentType.contains("m4a") || contentType.contains("aac") -> "m4a"
                else -> "mp3"
            }

            val targetDir = getTargetDirectoryForTrack(track)
            val safeFileName = if (_folderStructure.value == DownloadFolderStructure.FLAT) {
                getTrackFileName(track.id, resolvedExt)
            } else {
                "${sanitizedBaseName(track.title)}_${sanitizedId(track.id).take(8)}.$resolvedExt"
            }
            val tempFile = File(targetDir, "$safeFileName.tmp")
            val targetFile = File(targetDir, safeFileName)

            val totalSize = connection.contentLength.toLong()

            try {
                try {
                    connection.inputStream.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buffer = ByteArray(32768)
                            var bytesRead: Int
                            var totalRead = 0L
                            var lastEmittedProgress = 0f
                            var lastEmitTimeMs = 0L

                            while (input.read(buffer).also { bytesRead = it } != -1) {
                                currentCoroutineContext().ensureActive()
                                output.write(buffer, 0, bytesRead)
                                totalRead += bytesRead
                                if (totalSize > 0) {
                                    val progress = (totalRead.toFloat() / totalSize.toFloat()).coerceIn(0f, 1f)
                                    val nowMs = System.currentTimeMillis()
                                    if (kotlin.math.abs(progress - lastEmittedProgress) >= 0.02f ||
                                        nowMs - lastEmitTimeMs >= 200L ||
                                        progress >= 1f
                                    ) {
                                        lastEmittedProgress = progress
                                        lastEmitTimeMs = nowMs
                                        _activeDownloads.update { it + (track.id to progress) }
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                if (tempFile.exists() && tempFile.length() > 50_000L) {
                    if (targetFile.exists()) targetFile.delete()
                    val renamed = tempFile.renameTo(targetFile)
                    if (!renamed) {
                        tempFile.copyTo(targetFile, overwrite = true)
                        tempFile.delete()
                    }

                    // Embed metadata tags (ID3v2.3 for MP3, sidecar + media scan for all)
                    embedMetadata(targetFile, resolvedExt, track)

                    // Generate .lrc companion file if enabled
                    var lrcContent: String? = null
                    if (_generateLrcCompanion.value) {
                        lrcContent = generateAndWriteLrcCompanion(track, targetFile)
                    }

                    // Mirror to SAF SD card if configured
                    val safUri = _safTreeUri.value
                    var savedSafUri: Uri? = null
                    if (safUri != null) {
                        savedSafUri = copyToSafTree(safUri, track, targetFile, safeFileName, resolvedExt, lrcContent)
                    }

                    // Persist track metadata & path
                    saveTrackMetadata(track, quality, targetFile.absolutePath, savedSafUri?.toString())

                    synchronized(stateLock) {
                        val updated = _downloadedTrackIds.value + track.id
                        _downloadedTrackIds.value = updated
                        prefs.edit().putStringSet(KEY_DOWNLOADED_TRACK_IDS, updated.toSet()).apply()
                    }

                    _activeDownloads.update { it - track.id }
                    Log.d(TAG, "Successfully downloaded: ${track.title} (${targetFile.length()} bytes) [${quality.badge}]")
                    true
                } else {
                    val actualLength = tempFile.length()
                    tempFile.delete()
                    _activeDownloads.update { it - track.id }
                    Log.e(TAG, "Downloaded track too small or corrupt: $actualLength bytes")
                    false
                }
            } catch (e: CancellationException) {
                if (tempFile.exists()) tempFile.delete()
                _activeDownloads.update { it - track.id }
                throw e
            } catch (e: Exception) {
                if (tempFile.exists()) tempFile.delete()
                throw e
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error downloading track ${track.title}: ${e.message}", e)
            _activeDownloads.update { it - track.id }
            false
        }
    }

    /**
     * Embeds ID3v2.3 metadata (Title, Artist, Album, Genre, Duration) into MP3 files
     * when not already tagged, and triggers Android MediaScanner indexing.
     */
    private fun embedMetadata(file: File, ext: String, track: Track) {
        try {
            if (ext.equals("mp3", ignoreCase = true)) {
                val hasId3 = FileInputStream(file).use { fis ->
                    val header = ByteArray(3)
                    fis.read(header) == 3 &&
                        header[0] == 'I'.code.toByte() &&
                        header[1] == 'D'.code.toByte() &&
                        header[2] == '3'.code.toByte()
                }
                if (!hasId3) {
                    val id3Tag = buildId3v23Tag(track)
                    val taggedTemp = File(file.parentFile, "${file.name}.tagtmp")
                    FileOutputStream(taggedTemp).use { out ->
                        out.write(id3Tag)
                        FileInputStream(file).use { input ->
                            input.copyTo(out, 32768)
                        }
                        out.flush()
                    }
                    if (taggedTemp.exists() && taggedTemp.length() > file.length()) {
                        val backup = File(file.parentFile, "${file.name}.bak")
                        if (backup.exists()) backup.delete()
                        if (file.renameTo(backup)) {
                            val moved = taggedTemp.renameTo(file)
                            if (moved) {
                                backup.delete()
                            } else {
                                runCatching { taggedTemp.copyTo(file, overwrite = true); backup.delete() }
                                    .onFailure { backup.renameTo(file) }
                                taggedTemp.delete()
                            }
                        } else {
                            runCatching { taggedTemp.copyTo(file, overwrite = true) }
                            taggedTemp.delete()
                        }
                    } else {
                        taggedTemp.delete()
                    }
                }
            }
            MediaScannerConnection.scanFile(
                appContext,
                arrayOf(file.absolutePath),
                null,
                null
            )
        } catch (e: Exception) {
            Log.w(TAG, "Metadata embedding skipped for ${file.name}: ${e.message}")
        }
    }

    private fun buildId3v23Tag(track: Track): ByteArray {
        val frames = ByteArrayOutputStream()
        fun writeTextFrame(frameId: String, value: String) {
            if (value.isBlank()) return
            // ID3v2.3 supports ISO-8859-1 (0x00) or UTF-16 with BOM (0x01), not UTF-8 (0x03).
            val textBytes = value.toByteArray(StandardCharsets.UTF_16LE)
            val payloadSize = 3 + textBytes.size // 1 byte encoding (0x01) + 2-byte LE BOM + UTF-16LE bytes
            frames.write(frameId.toByteArray(StandardCharsets.US_ASCII), 0, 4)
            frames.write((payloadSize ushr 24) and 0xFF)
            frames.write((payloadSize ushr 16) and 0xFF)
            frames.write((payloadSize ushr 8) and 0xFF)
            frames.write(payloadSize and 0xFF)
            frames.write(0) // flags 1
            frames.write(0) // flags 2
            frames.write(0x01) // UTF-16 with BOM
            frames.write(0xFF)
            frames.write(0xFE)
            frames.write(textBytes)
        }

        writeTextFrame("TIT2", track.title)
        writeTextFrame("TPE1", track.artistName)
        writeTextFrame("TALB", track.albumName)
        if (track.genre.isNotBlank() && track.genre != "All") {
            writeTextFrame("TCON", track.genre)
        }
        if (track.durationMs > 0L) {
            writeTextFrame("TLEN", track.durationMs.toString())
        }

        val frameBytes = frames.toByteArray()
        val size = frameBytes.size
        val header = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(),
            3, 0, // ID3v2.3.0
            0, // flags
            ((size ushr 21) and 0x7F).toByte(),
            ((size ushr 14) and 0x7F).toByte(),
            ((size ushr 7) and 0x7F).toByte(),
            (size and 0x7F).toByte()
        )
        return header + frameBytes
    }

    private suspend fun generateAndWriteLrcCompanion(track: Track, audioFile: File): String? {
        return try {
            val lyrics = LyricsRepository.getOrFetchLyrics(track)
            if (lyrics.lines.isEmpty()) return null
            val lrcText = formatLrc(track, lyrics.lines)
            val lrcFile = File(audioFile.parentFile, "${audioFile.nameWithoutExtension}.lrc")
            lrcFile.writeText(lrcText, StandardCharsets.UTF_8)
            lrcText
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "Failed to generate .lrc for ${track.title}: ${e.message}")
            null
        }
    }

    private fun formatLrc(track: Track, lines: List<LyricLine>): String {
        val sb = StringBuilder()
        sb.appendLine("[ti:${track.title}]")
        sb.appendLine("[ar:${track.artistName}]")
        if (track.albumName.isNotBlank()) sb.appendLine("[al:${track.albumName}]")
        sb.appendLine("[by:ECHO]")
        for (line in lines) {
            val ts = line.timestampMs.coerceAtLeast(0L)
            val minutes = (ts / 60_000L)
            val seconds = (ts % 60_000L) / 1000L
            val centis = (ts % 1000L) / 10L
            sb.appendLine(String.format(Locale.US, "[%02d:%02d.%02d]%s", minutes, seconds, centis, line.words))
        }
        return sb.toString()
    }

    private fun copyToSafTree(
        treeUri: Uri,
        track: Track,
        localAudioFile: File,
        fileName: String,
        ext: String,
        lrcContent: String?
    ): Uri? {
        return try {
            val resolver = appContext.contentResolver
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            var currentDirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)

            val segments = resolveSubfolderSegments(track)
            for (segment in segments) {
                currentDirUri = findOrCreateSafDirectory(resolver, treeUri, currentDirUri, segment)
                    ?: return null
            }

            val mimeType = when (ext.lowercase()) {
                "flac" -> "audio/flac"
                "wav" -> "audio/wav"
                "m4a", "mp4" -> "audio/mp4"
                else -> "audio/mpeg"
            }

            val audioDocUri = createOrReplaceSafFile(resolver, currentDirUri, mimeType, fileName)
                ?: return null
            resolver.openOutputStream(audioDocUri, "w")?.use { out ->
                FileInputStream(localAudioFile).use { input ->
                    input.copyTo(out, 32768)
                }
                out.flush()
            }

            if (!lrcContent.isNullOrBlank()) {
                val lrcName = "${fileName.substringBeforeLast('.')}.lrc"
                val lrcDocUri = createOrReplaceSafFile(resolver, currentDirUri, "application/octet-stream", lrcName)
                if (lrcDocUri != null) {
                    resolver.openOutputStream(lrcDocUri, "w")?.use { out ->
                        out.write(lrcContent.toByteArray(StandardCharsets.UTF_8))
                        out.flush()
                    }
                }
            }
            audioDocUri
        } catch (e: Exception) {
            Log.w(TAG, "SAF copy failed for ${track.title}: ${e.message}")
            null
        }
    }

    private fun findOrCreateSafDirectory(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocUri: Uri,
        displayName: String
    ): Uri? {
        val parentDocId = DocumentsContract.getDocumentId(parentDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        resolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ),
            null,
            null,
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1)
                val mime = cursor.getString(2)
                if (name == displayName && mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(0))
                }
            }
        }
        return DocumentsContract.createDocument(
            resolver,
            parentDocUri,
            DocumentsContract.Document.MIME_TYPE_DIR,
            displayName
        )
    }

    private fun createOrReplaceSafFile(
        resolver: ContentResolver,
        parentDocUri: Uri,
        mimeType: String,
        displayName: String
    ): Uri? {
        runCatching {
            val parentId = DocumentsContract.getDocumentId(parentDocUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(parentDocUri, parentId)
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    if (idCol >= 0 && nameCol >= 0 && cursor.getString(nameCol) == displayName) {
                        val existingId = cursor.getString(idCol)
                        val existingUri = DocumentsContract.buildDocumentUriUsingTree(parentDocUri, existingId)
                        DocumentsContract.deleteDocument(resolver, existingUri)
                    }
                }
            }
        }
        return DocumentsContract.createDocument(resolver, parentDocUri, mimeType, displayName)
    }

    fun removeTrackDownload(trackId: String) {
        scope.launch {
            deleteTrackFilesAndState(trackId)
        }
    }

    private fun deleteTrackFilesAndState(trackId: String) {
        prefs.getString("track_path_$trackId", null)?.let { savedPath ->
            val f = File(savedPath)
            if (f.exists()) f.delete()
            val lrc = File(f.parentFile, "${f.nameWithoutExtension}.lrc")
            if (lrc.exists()) lrc.delete()
        }

        prefs.getString("track_saf_uri_$trackId", null)?.let { safStr ->
            runCatching {
                DocumentsContract.deleteDocument(appContext.contentResolver, Uri.parse(safStr))
            }
        }

        val base = sanitizedId(trackId)
        listOf("flac", "wav", "m4a", "mp4", "mp3", "aac", "lrc", "mp3.tmp", "m4a.tmp").forEach { ext ->
            val f = File(downloadDir, "$base.$ext")
            if (f.exists()) f.delete()
        }

        prefs.edit()
            .remove("track_meta_$trackId")
            .remove("track_path_$trackId")
            .remove("track_saf_uri_$trackId")
            .apply()

        synchronized(stateLock) {
            val updated = _downloadedTrackIds.value - trackId
            _downloadedTrackIds.value = updated
            val updatedStandalone = _standaloneTrackIds.value - trackId
            _standaloneTrackIds.value = updatedStandalone
            prefs.edit()
                .putStringSet(KEY_DOWNLOADED_TRACK_IDS, updated.toSet())
                .putStringSet(KEY_STANDALONE_TRACK_IDS, updatedStandalone.toSet())
                .apply()
        }
    }

    fun downloadPlaylist(
        playlist: Playlist,
        quality: DownloadQuality = _downloadQuality.value,
        onProgress: ((completed: Int, total: Int) -> Unit)? = null,
        onComplete: ((successCount: Int) -> Unit)? = null
    ) {
        scope.launch {
            var successCount = 0
            val total = playlist.tracks.size
            val effectiveQuality = if (quality == DownloadQuality.PROMPT) DownloadQuality.HIGH_320K else quality

            playlist.tracks.forEachIndexed { index, track ->
                val ok = if (isTrackDownloaded(track.id)) true else performTrackDownloadDeduplicated(track, effectiveQuality)
                if (ok) successCount++
                withContext(Dispatchers.Main) {
                    onProgress?.invoke(index + 1, total)
                }
            }

            if (successCount > 0) {
                savePlaylistMetadata(playlist, effectiveQuality)
                synchronized(stateLock) {
                    val updatedPlaylists = _downloadedPlaylistIds.value + playlist.id
                    _downloadedPlaylistIds.value = updatedPlaylists
                    prefs.edit().putStringSet(KEY_DOWNLOADED_PLAYLIST_IDS, updatedPlaylists).apply()
                }
                // Notify user that the playlist is ready offline
                EchoNotificationManager.showPlaylistDownloadComplete(appContext, playlist.name, successCount)
            }

            withContext(Dispatchers.Main) {
                onComplete?.invoke(successCount)
            }
        }
    }

    fun removePlaylistDownload(playlistId: String) {
        scope.launch {
            val playlist = getDownloadedPlaylist(playlistId)
            val remainingPlaylistIds = synchronized(stateLock) {
                val updated = _downloadedPlaylistIds.value - playlistId
                _downloadedPlaylistIds.value = updated
                prefs.edit().putStringSet(KEY_DOWNLOADED_PLAYLIST_IDS, updated).apply()
                updated
            }

            val otherPlaylistTrackIds = remainingPlaylistIds.flatMap { pid ->
                getDownloadedPlaylist(pid)?.tracks?.map { it.id }.orEmpty()
            }.toSet()
            val standaloneIds = synchronized(stateLock) { _standaloneTrackIds.value.toSet() }
            val playlistTrackIds = playlist?.tracks?.map { it.id }.orEmpty()
            val deletableIds = computeDeletableTrackIds(
                playlistTrackIds = playlistTrackIds,
                otherPlaylistTrackIds = otherPlaylistTrackIds,
                standaloneTrackIds = standaloneIds
            )
            deletableIds.forEach { tid -> deleteTrackFilesAndState(tid) }

            prefs.edit().remove("playlist_meta_$playlistId").apply()
        }
    }

    private fun saveTrackMetadata(
        track: Track,
        quality: DownloadQuality = _downloadQuality.value,
        localPath: String? = null,
        safUri: String? = null
    ) {
        try {
            val json = JSONObject().apply {
                put("id", track.id)
                put("title", track.title)
                put("artistName", track.artistName)
                put("albumName", track.albumName)
                put("coverArtUrl", track.coverArtUrl)
                put("durationMs", track.durationMs)
                put("isExplicit", track.isExplicit)
                put("isFavorite", track.isFavorite)
                put("genre", track.genre)
                put("quality", quality.id)
            }
            val editor = prefs.edit().putString("track_meta_${track.id}", json.toString())
            if (localPath != null) editor.putString("track_path_${track.id}", localPath)
            if (safUri != null) editor.putString("track_saf_uri_${track.id}", safUri)
            editor.apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save track metadata", e)
        }
    }

    private fun savePlaylistMetadata(playlist: Playlist, quality: DownloadQuality = _downloadQuality.value) {
        try {
            val json = JSONObject().apply {
                put("id", playlist.id)
                put("name", playlist.name)
                put("description", playlist.description)
                put("coverArtUrl", playlist.coverArtUrl)
                put("ownerName", playlist.ownerName)
                val trackIds = JSONArray()
                playlist.tracks.forEach {
                    trackIds.put(it.id)
                    if (!prefs.contains("track_meta_${it.id}")) {
                        saveTrackMetadata(it, quality = quality)
                    }
                }
                put("trackIds", trackIds)
            }
            prefs.edit().putString("playlist_meta_${playlist.id}", json.toString()).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save playlist metadata", e)
        }
    }

    fun getDownloadedPlaylist(playlistId: String): Playlist? {
        val jsonStr = prefs.getString("playlist_meta_$playlistId", null) ?: return null
        return try {
            val json = JSONObject(jsonStr)
            val trackIds = json.optJSONArray("trackIds") ?: JSONArray()
            val tracks = mutableListOf<Track>()
            for (i in 0 until trackIds.length()) {
                val tid = trackIds.getString(i)
                getDownloadedTrack(tid)?.let { tracks.add(it) }
            }
            Playlist(
                id = json.getString("id"),
                name = json.getString("name"),
                description = json.optString("description", ""),
                coverArtUrl = json.optString("coverArtUrl", ""),
                ownerName = json.optString("ownerName", "ECHO"),
                tracks = tracks
            )
        } catch (e: Exception) {
            null
        }
    }

    fun getDownloadedTrack(trackId: String): Track? {
        val jsonStr = prefs.getString("track_meta_$trackId", null) ?: return null
        return try {
            val json = JSONObject(jsonStr)
            val localFile = getDownloadedTrackFile(trackId)
            val mediaUri = localFile?.let { Uri.fromFile(it).toString() }
                ?: findSafUriForTrack(trackId)?.toString()
                ?: ""
            Track(
                id = json.getString("id"),
                title = json.getString("title"),
                artistName = json.optString("artistName", "Unknown Artist"),
                albumName = json.optString("albumName", "Unknown Album"),
                coverArtUrl = json.optString("coverArtUrl", ""),
                durationMs = json.optLong("durationMs", 0L),
                mediaUri = mediaUri,
                isExplicit = json.optBoolean("isExplicit", false),
                isFavorite = json.optBoolean("isFavorite", false),
                lyrics = emptyList(),
                genre = json.optString("genre", "All")
            )
        } catch (e: Exception) {
            null
        }
    }

    fun getAllDownloadedTracks(): List<Track> {
        val ids = _downloadedTrackIds.value
        return ids.mapNotNull { getDownloadedTrack(it) }
    }

    fun getAllDownloadedPlaylists(): List<Playlist> {
        val ids = _downloadedPlaylistIds.value
        return ids.mapNotNull { getDownloadedPlaylist(it) }
    }

    companion object {
        private const val TAG = "TrackDownloadManager"
        private const val PREFS_NAME = "echo_offline_downloads"
        private const val KEY_DOWNLOADED_TRACK_IDS = "downloaded_track_ids"
        private const val KEY_STANDALONE_TRACK_IDS = "standalone_downloaded_track_ids"
        private const val KEY_DOWNLOADED_PLAYLIST_IDS = "downloaded_playlist_ids"
        private const val KEY_DOWNLOAD_QUALITY = "download_quality"
        private const val KEY_FOLDER_STRUCTURE = "download_folder_structure"
        private const val KEY_SAF_TREE_URI = "saf_tree_uri"
        private const val KEY_GENERATE_LRC = "generate_lrc_companion"

        @Volatile
        private var instance: TrackDownloadManager? = null

        fun getInstance(context: Context): TrackDownloadManager {
            return instance ?: synchronized(this) {
                instance ?: TrackDownloadManager(context.applicationContext).also { instance = it }
            }
        }

        /**
         * Computes which track IDs can be safely deleted when removing a playlist download,
         * keeping tracks still referenced by other downloaded playlists or standalone downloads.
         */
        fun computeDeletableTrackIds(
            playlistTrackIds: List<String>,
            otherPlaylistTrackIds: Set<String>,
            standaloneTrackIds: Set<String>
        ): Set<String> {
            val protectedIds = otherPlaylistTrackIds + standaloneTrackIds
            return playlistTrackIds.filter { it !in protectedIds }.toSet()
        }
    }
}
