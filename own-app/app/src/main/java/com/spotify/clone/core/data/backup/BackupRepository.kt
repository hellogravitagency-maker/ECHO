package com.spotify.clone.core.data.backup

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.PinnedLibraryStore
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.data.SearchHistoryRepository
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.data.recognition.PendingTagStore
import com.spotify.clone.core.data.recognition.RecognitionHistoryStore
import com.spotify.clone.core.database.AppDatabase
import com.spotify.clone.core.database.ArtistStatEntity
import com.spotify.clone.core.database.ModelBlobEntity
import com.spotify.clone.core.database.PlayEventEntity
import com.spotify.clone.core.database.PlaylistEntity
import com.spotify.clone.core.database.PlaylistTrackCrossRef
import com.spotify.clone.core.database.TrackEntity
import com.spotify.clone.core.database.TrackStatEntity
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.DailyFeedCoordinator
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.core.signals.SignalStore
import com.spotify.clone.core.signals.SignalStoreProvider
import com.spotify.clone.core.telemetry.EchoTelemetryManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64

data class BackupSummary(
    val playlistCount: Int,
    val trackCount: Int,
    val settingsCount: Int,
    val hasTasteModel: Boolean,
    val exportedAtMs: Long,
    val signalEventCount: Int = 0
)

/**
 * Full JSON backup, restore, and Reset App repository for ECHO.
 * Covers user playlists, tracks/favorites (with like time, genre, year, language), app settings, the on-device
 * ML taste model, and the listening signals (play events, track/artist aggregates, small model blobs).
 *
 * Schema 2 adds `signals`, `tasteSignals` and `dailyFeed`; schema 1 files still restore.
 */
class BackupRepository(
    private val context: Context,
    private val database: AppDatabase = AppDatabase.getDatabase(context),
    private val signalStore: SignalStore = SignalStoreProvider.get(context)
) {

    private val appContext = context.applicationContext

    suspend fun createBackupJson(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val trackDao = database.trackDao()
            val playlistDao = database.playlistDao()

            val allTracks = trackDao.getEveryTrack().distinctBy { it.id }
            val playlists = playlistDao.getAllPlaylists().first()
            val crossRefs = playlistDao.getAllPlaylistTrackCrossRefs().first()

            val root = JSONObject().apply {
                put("schemaVersion", SCHEMA_VERSION)
                put("app", "ECHO")
                put("exportedAtMs", System.currentTimeMillis())

                put("tracks", JSONArray().apply {
                    allTracks.forEach { t ->
                        put(JSONObject().apply {
                            put("id", t.id)
                            put("title", t.title)
                            put("artistName", t.artistName)
                            put("albumName", t.albumName)
                            put("coverArtUrl", t.coverArtUrl)
                            put("durationMs", t.durationMs)
                            put("mediaUri", t.mediaUri)
                            put("isExplicit", t.isExplicit)
                            put("isFavorite", t.isFavorite)
                            put("lastPlayedTimestamp", t.lastPlayedTimestamp)
                            put("likedAt", t.likedAt)
                            put("genre", t.genre)
                            put("releaseYear", t.releaseYear)
                            put("language", t.language)
                        })
                    }
                })

                put("playlists", JSONArray().apply {
                    playlists.forEach { p ->
                        put(JSONObject().apply {
                            put("id", p.id)
                            put("name", p.name)
                            put("description", p.description)
                            put("coverArtUrl", p.coverArtUrl)
                            put("ownerName", p.ownerName)
                            put("createdAt", p.createdAt)
                        })
                    }
                })

                put("playlistTracks", JSONArray().apply {
                    crossRefs.forEach { ref ->
                        put(JSONObject().apply {
                            put("playlistId", ref.playlistId)
                            put("trackId", ref.trackId)
                            put("position", ref.position)
                        })
                    }
                })

                put("signals", BackupSignalsCodec.encode(
                    events = database.playEventDao().recent(BACKUP_MAX_EVENTS),
                    trackStats = database.trackStatDao().newest(BACKUP_MAX_STATS),
                    artistStats = database.artistStatDao().newest(BACKUP_MAX_STATS),
                    blobs = database.modelBlobDao().getAll()
                ))

                put("settings", serializeSharedPrefs(PREFS_APP_SETTINGS))
                put("downloadSettings", serializeSharedPrefs(PREFS_DOWNLOADS))
                EchoTasteMlModel.exportState()?.let { put("tasteModelState", Base64.getEncoder().encodeToString(it)) }
                put("tasteSignals", serializeSharedPrefs(PREFS_TASTE_SIGNALS))
                put("dailyFeed", serializeSharedPrefs(PREFS_DAILY_FEED))
                put("userProfile", serializeSharedPrefs(PREFS_USER_PROFILE))
                put("pinnedLibrary", serializeSharedPrefs(PREFS_PINNED_LIBRARY))
                put("homeSections", serializeSharedPrefs(PREFS_HOME_SECTIONS))
            }

            Result.success(root.toString(2))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Backup creation failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun exportBackupToUri(uri: Uri): Result<BackupSummary> = withContext(Dispatchers.IO) {
        val jsonResult = createBackupJson()
        val jsonStr = jsonResult.getOrElse { return@withContext Result.failure(it) }
        try {
            appContext.contentResolver.openOutputStream(uri, "w")?.use { out ->
                out.write(jsonStr.toByteArray(StandardCharsets.UTF_8))
                out.flush()
            } ?: return@withContext Result.failure(IllegalStateException("Unable to write to URI"))
            Result.success(summarizeBackup(JSONObject(jsonStr)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportBackupToCacheFile(): Result<Pair<File, Uri>> = withContext(Dispatchers.IO) {
        val jsonResult = createBackupJson()
        val jsonStr = jsonResult.getOrElse { return@withContext Result.failure(it) }
        try {
            val dir = File(appContext.cacheDir, "updates/backups").apply {
                if (!exists()) mkdirs()
            }
            val file = File(dir, "echo_backup_${System.currentTimeMillis()}.json")
            file.writeText(jsonStr, StandardCharsets.UTF_8)
            val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
            Result.success(file to uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreFromUri(uri: Uri): Result<BackupSummary> = withContext(Dispatchers.IO) {
        try {
            val jsonStr = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(StandardCharsets.UTF_8).readText()
            } ?: return@withContext Result.failure(IllegalStateException("Unable to read backup file"))
            restoreFromJson(jsonStr)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreFromJson(jsonStr: String): Result<BackupSummary> = withContext(Dispatchers.IO) {
        try {
            val root = JSONObject(jsonStr)
            val version = root.optInt("schemaVersion", 0)
            if (!isSupportedSchemaVersion(version)) {
                return@withContext Result.failure(IllegalArgumentException("Unsupported backup schema version: $version"))
            }

            val tracksJson = root.optJSONArray("tracks") ?: JSONArray()
            val playlistsJson = root.optJSONArray("playlists") ?: JSONArray()
            val refsJson = root.optJSONArray("playlistTracks") ?: JSONArray()

            val tracks = mutableListOf<TrackEntity>()
            for (i in 0 until tracksJson.length()) {
                val obj = tracksJson.optJSONObject(i) ?: continue
                val id = obj.safeOptString("id")
                val title = obj.safeOptString("title")
                if (id.isBlank() || title.isBlank()) continue
                val isFavorite = obj.optBoolean("isFavorite", false)
                val likedAt = obj.optLong("likedAt", 0L)
                tracks.add(
                    TrackEntity(
                        id = id,
                        title = title,
                        artistName = obj.safeOptString("artistName", "Unknown Artist"),
                        albumName = obj.safeOptString("albumName", "Unknown Album"),
                        coverArtUrl = obj.safeOptString("coverArtUrl", ""),
                        durationMs = obj.optLong("durationMs", 0L),
                        mediaUri = obj.safeOptString("mediaUri", ""),
                        isExplicit = obj.optBoolean("isExplicit", false),
                        isFavorite = isFavorite,
                        lastPlayedTimestamp = obj.optLong("lastPlayedTimestamp", 0L),
                        // Schema 1 backups carry no like time: 1 = "liked, time unknown".
                        likedAt = if (!isFavorite) 0L else if (likedAt > 0L) likedAt else 1L,
                        genre = obj.safeOptString("genre", ""),
                        releaseYear = obj.safeOptString("releaseYear", ""),
                        language = obj.safeOptString("language", "")
                    )
                )
            }

            val playlists = mutableListOf<PlaylistEntity>()
            for (i in 0 until playlistsJson.length()) {
                val obj = playlistsJson.optJSONObject(i) ?: continue
                val id = obj.safeOptString("id")
                val name = obj.safeOptString("name")
                if (id.isBlank() || name.isBlank()) continue
                playlists.add(
                    PlaylistEntity(
                        id = id,
                        name = name,
                        description = obj.safeOptString("description", ""),
                        coverArtUrl = obj.safeOptString("coverArtUrl", ""),
                        ownerName = obj.safeOptString("ownerName", "You"),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    )
                )
            }

            val refs = mutableListOf<PlaylistTrackCrossRef>()
            for (i in 0 until refsJson.length()) {
                val obj = refsJson.optJSONObject(i) ?: continue
                val pid = obj.safeOptString("playlistId")
                val tid = obj.safeOptString("trackId")
                if (pid.isBlank() || tid.isBlank()) continue
                refs.add(
                    PlaylistTrackCrossRef(
                        playlistId = pid,
                        trackId = tid,
                        position = obj.optInt("position", i)
                    )
                )
            }

            val signals = root.optJSONObject("signals")?.let { BackupSignalsCodec.decode(it) }
            val decodedTasteBytes = root.safeOptString("tasteModelState").takeIf { it.isNotEmpty() }?.let { encoded ->
                runCatching { Base64.getDecoder().decode(encoded) }.getOrNull()
            }

            // Ensure any catalog/onboarding track referenced by a playlist row exists in `tracks` so SQL INNER JOIN never drops it.
            val trackIdsInPayload = tracks.mapTo(HashSet()) { it.id }
            val recoveredTracks = ArrayList<TrackEntity>()
            refs.forEach { ref ->
                if (ref.trackId !in trackIdsInPayload) {
                    val fallback = SampleCatalog.sampleTracksById[ref.trackId]
                        ?: WorldOnboardingCatalog.findSongById(ref.trackId)?.toTrack()
                    if (fallback != null && trackIdsInPayload.add(fallback.id)) {
                        recoveredTracks.add(TrackEntity.fromDomainModel(fallback))
                    }
                }
            }
            val allRestoreTracks = (tracks + recoveredTracks).distinctBy { it.id }
            val refsByPlaylist = refs.groupBy { it.playlistId }

            database.withTransaction {
                val trackDao = database.trackDao()
                val playlistDao = database.playlistDao()
                if (allRestoreTracks.isNotEmpty()) trackDao.insertTracksPreservingFavorites(allRestoreTracks)
                playlists.forEach { playlist ->
                    playlistDao.insertPlaylist(playlist)
                    val incomingRefs = refsByPlaylist[playlist.id].orEmpty()
                    if (incomingRefs.isNotEmpty() || playlistDao.countTracksInPlaylist(playlist.id) == 0) {
                        playlistDao.clearPlaylistTracks(playlist.id)
                    }
                }
                val validTrackIds = allRestoreTracks.mapTo(HashSet()) { it.id }
                refs.forEach { ref ->
                    if (ref.trackId in validTrackIds || trackDao.getTrackById(ref.trackId) != null) {
                        playlistDao.addTrackToPlaylist(ref)
                    }
                }

                if (signals != null) {
                    // Signals are aggregates of one listening history: replace, never merge two histories.
                    database.playEventDao().clear()
                    database.trackStatDao().clear()
                    database.artistStatDao().clear()
                    database.modelBlobDao().clear()
                    if (signals.events.isNotEmpty()) database.playEventDao().insertAll(signals.events)
                    if (signals.trackStats.isNotEmpty()) database.trackStatDao().upsertAll(signals.trackStats)
                    if (signals.artistStats.isNotEmpty()) database.artistStatDao().upsertAll(signals.artistStats)
                    signals.blobs.forEach { database.modelBlobDao().upsert(it) }
                }
            }

            root.optJSONObject("settings")?.let {
                restoreSharedPrefs(PREFS_APP_SETTINGS, it)
                SettingsManager.reload()
            }
            root.optJSONObject("downloadSettings")?.let { restoreSharedPrefs(PREFS_DOWNLOADS, it) }
            root.optJSONObject("userProfile")?.let {
                restoreSharedPrefs(PREFS_USER_PROFILE, it)
                runCatching { UserProfileManager.reload(appContext) }
            }
            root.optJSONObject("pinnedLibrary")?.let {
                restoreSharedPrefs(PREFS_PINNED_LIBRARY, it)
                runCatching { PinnedLibraryStore.reload(appContext) }
            }
            root.optJSONObject("homeSections")?.let {
                restoreSharedPrefs(PREFS_HOME_SECTIONS, it)
            }
            root.optJSONObject("tasteSignals")?.let {
                restoreSharedPrefs(PREFS_TASTE_SIGNALS, it)
                runCatching { EchoRecommendationEngine.reloadSignalsFromPrefs(appContext) }
            }
            root.optJSONObject("dailyFeed")?.let {
                restoreSharedPrefs(PREFS_DAILY_FEED, it)
                runCatching { DailyFeedCoordinator.reload(appContext) }
            }
            // The model lives in filesDir/reco, not in prefs; schema 1 "tasteModel" prefs are not restored.
            decodedTasteBytes?.let {
                EchoTasteMlModel.importState(it)
            }
            AudioRepository.clearAllCaches()

            Result.success(summarizeBackup(root))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Backup restore failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Resets all user playlists, tracks, settings, listening signals, caches and the ML taste model to factory defaults.
     */
    suspend fun resetApp(clearDownloads: Boolean = false): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            // Covers every Room table, including play events, aggregates, impressions and model blobs.
            database.clearAllTables()
            signalStore.clearAll()

            // Engine singletons first (they hold in-memory copies), then the prefs files themselves.
            runCatching { EchoRecommendationEngine.clearTasteSignals() }
            runCatching { DailyFeedCoordinator.resetForTests() }
            runCatching { SettingsManager.resetDefaults() }
            runCatching { UserProfileManager.resetForAppReset() }
            runCatching { PinnedLibraryStore.clear() }
            runCatching { SearchHistoryRepository.getInstance(appContext).clear() }
            runCatching { RecognitionHistoryStore(appContext).clear() }
            runCatching { PendingTagStore(appContext).clear() }
            runCatching { EchoTelemetryManager.getInstanceIfInitialized()?.resetIdentity() }
            runCatching {
                com.spotify.clone.core.social.scrobble.OfflineScrobbleQueue(appContext).clear()
            }
            AudioRepository.clearAllCaches()

            listOf(
                PREFS_APP_SETTINGS, // includes the global lyrics offset
                PREFS_TASTE_MODEL,
                PREFS_TASTE_SIGNALS,
                PREFS_DAILY_FEED,
                "echo_scrobble_prefs",
                "echo_jam_prefs",
                "echo_discord_prefs",
                "echo_telemetry_prefs",
                "echo_theme_prefs",
                "echo_dsp_prefs",
                "echo_automix_prefs"
            ).forEach { name ->
                appContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().apply()
            }

            clearDerivedFiles()
            clearRollingSnapshot()

            if (clearDownloads) {
                appContext.getSharedPreferences(PREFS_DOWNLOADS, Context.MODE_PRIVATE).edit().clear().apply()
                val musicDir = appContext.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                musicDir?.deleteRecursively()
                File(appContext.filesDir, "offline_tracks").deleteRecursively()
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Reset app failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /** Model files and lyric caches are derived data: safe to delete, rebuilt on demand. */
    private fun clearDerivedFiles() {
        FILES_DIRS_TO_CLEAR.forEach { File(appContext.filesDir, it).deleteRecursively() }
        CACHE_DIRS_TO_CLEAR.forEach { File(appContext.cacheDir, it).deleteRecursively() }
    }

    private fun summarizeBackup(root: JSONObject): BackupSummary {
        val playlists = root.optJSONArray("playlists")?.length() ?: 0
        val tracks = root.optJSONArray("tracks")?.length() ?: 0
        val settings = root.optJSONObject("settings")?.length() ?: 0
        val hasTaste = root.optString("tasteModelState").isNotEmpty()
        val exportedAt = root.optLong("exportedAtMs", System.currentTimeMillis())
        val events = root.optJSONObject("signals")?.optJSONArray("events")?.length() ?: 0
        return BackupSummary(playlists, tracks, settings, hasTaste, exportedAt, events)
    }

    private fun serializeSharedPrefs(prefsName: String): JSONObject {
        val prefs = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val out = JSONObject()
        for ((key, value) in prefs.all) {
            val entry = JSONObject()
            when (value) {
                is Boolean -> {
                    entry.put("type", "boolean")
                    entry.put("value", value)
                }
                is Int -> {
                    entry.put("type", "int")
                    entry.put("value", value)
                }
                is Long -> {
                    entry.put("type", "long")
                    entry.put("value", value)
                }
                is Float -> {
                    entry.put("type", "float")
                    entry.put("value", value.toDouble())
                }
                is String -> {
                    entry.put("type", "string")
                    entry.put("value", value)
                }
                is Set<*> -> {
                    entry.put("type", "string_set")
                    entry.put("value", JSONArray(value.filterIsInstance<String>()))
                }
                else -> continue
            }
            out.put(key, entry)
        }
        return out
    }

    private fun JSONObject.safeOptString(key: String, fallback: String = ""): String {
        if (isNull(key)) return fallback
        val v = optString(key, fallback)
        return if (v.equals("null", ignoreCase = true)) fallback else v
    }

    private fun restoreSharedPrefs(prefsName: String, json: JSONObject) {
        val prefs: SharedPreferences = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val editor = prefs.edit().clear()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = json.optJSONObject(key) ?: continue
            when (entry.optString("type")) {
                "boolean" -> editor.putBoolean(key, entry.optBoolean("value"))
                "int" -> editor.putInt(key, entry.optInt("value"))
                "long" -> editor.putLong(key, entry.optLong("value"))
                "float" -> {
                    val f = entry.optDouble("value", 0.0).toFloat()
                    if (f.isFinite()) editor.putFloat(key, f)
                }
                "string" -> if (!entry.isNull("value")) editor.putString(key, entry.optString("value"))
                "string_set" -> {
                    val arr = entry.optJSONArray("value") ?: JSONArray()
                    val set = mutableSetOf<String>()
                    for (i in 0 until arr.length()) {
                        if (!arr.isNull(i)) set.add(arr.optString(i))
                    }
                    editor.putStringSet(key, set)
                }
            }
        }
        editor.apply()
    }

    /** Saves a rolling on-device snapshot of all playlists, saved songs, and preferences for update recovery. */
    suspend fun saveRollingSnapshot(): Result<Unit> = snapshotMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val trackCount = database.trackDao().countTracks()
                val playlistCount = database.playlistDao().countPlaylists()
                if (trackCount == 0 && playlistCount == 0) return@withContext Result.success(Unit)
                val jsonStr = createBackupJson().getOrElse { return@withContext Result.failure(it) }
                snapshotTargets().forEach { target ->
                    runCatching {
                        target.parentFile?.mkdirs()
                        val tmp = File(target.parentFile, "${target.name}.tmp")
                        tmp.writeText(jsonStr, StandardCharsets.UTF_8)
                        if (!tmp.renameTo(target)) {
                            target.writeText(jsonStr, StandardCharsets.UTF_8)
                            tmp.delete()
                        }
                    }
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    /** Restores saved playlists and songs automatically if Room is unexpectedly empty after an update. */
    suspend fun restoreRollingSnapshotIfEmpty(): Boolean = snapshotMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val hasTracks = database.trackDao().countTracks() > 0
                val hasPlaylists = database.playlistDao().countPlaylists() > 0
                if (hasTracks || hasPlaylists) return@withContext false
                val source = snapshotTargets().firstOrNull { it.exists() && it.length() > 16L }
                    ?: return@withContext false
                val payload = source.readText(StandardCharsets.UTF_8)
                restoreFromJson(payload).isSuccess
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Auto-restore snapshot skipped: ${e.message}")
                false
            }
        }
    }

    fun clearRollingSnapshot() {
        snapshotTargets().forEach { runCatching { it.delete() } }
    }

    private fun snapshotTargets(): List<File> = buildList {
        add(File(appContext.filesDir, ROLLING_SNAPSHOT_NAME))
        appContext.getExternalFilesDir(null)?.let { add(File(it, ROLLING_SNAPSHOT_NAME)) }
    }

    companion object {
        private const val TAG = "BackupRepository"
        const val SCHEMA_VERSION = 2
        private const val ROLLING_SNAPSHOT_NAME = "echo_library_snapshot_v1.json"
        private const val PREFS_APP_SETTINGS = "echo_app_settings"
        private const val PREFS_DOWNLOADS = "echo_offline_downloads"
        private const val PREFS_TASTE_MODEL = "echo_ml_taste_model_v1"
        private const val PREFS_TASTE_SIGNALS = "echo_taste_signals"
        private const val PREFS_DAILY_FEED = "echo_daily_feed_prefs"
        private const val PREFS_USER_PROFILE = "echo_user_profile"
        private const val PREFS_PINNED_LIBRARY = "echo_pinned_library"
        private const val PREFS_HOME_SECTIONS = "echo_home_sections"

        private val snapshotMutex = Mutex()
        private val snapshotScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        @Volatile
        private var lastSnapshotScheduledMs = 0L

        fun scheduleRollingSnapshot(context: Context) {
            val now = System.currentTimeMillis()
            if (now - lastSnapshotScheduledMs < 1_500L) return
            lastSnapshotScheduledMs = now
            val appCtx = context.applicationContext
            snapshotScope.launch {
                runCatching { BackupRepository(appCtx).saveRollingSnapshot() }
            }
        }

        /** Newest raw events kept in a backup; aggregates carry the long-term history. */
        const val BACKUP_MAX_EVENTS = 5_000
        const val BACKUP_MAX_STATS = 20_000

        private val FILES_DIRS_TO_CLEAR = listOf("reco", "lyrics", "lyrics_cache")
        private val CACHE_DIRS_TO_CLEAR = listOf("lyrics", "lyrics_cache", "reco")

        fun isSupportedSchemaVersion(version: Int): Boolean =
            version in 1..SCHEMA_VERSION
    }
}

/** Rows of the signal tables as restored from a backup. */
internal class DecodedSignals(
    val events: List<PlayEventEntity>,
    val trackStats: List<TrackStatEntity>,
    val artistStats: List<ArtistStatEntity>,
    val blobs: List<ModelBlobEntity>
)

/** JSON <-> signal rows. Kept apart from the repository so it needs no Context. */
internal object BackupSignalsCodec {

    fun encode(
        events: List<PlayEventEntity>,
        trackStats: List<TrackStatEntity>,
        artistStats: List<ArtistStatEntity>,
        blobs: List<ModelBlobEntity>
    ): JSONObject = JSONObject().apply {
        put("events", JSONArray().apply {
            events.forEach { e ->
                put(JSONObject().apply {
                    put("trackKey", e.trackKey); put("trackId", e.trackId); put("artistKey", e.artistKey)
                    put("albumKey", e.albumKey); put("genre", e.genre); put("language", e.language)
                    put("startedAt", e.startedAt); put("listenedMs", e.listenedMs); put("durationMs", e.durationMs)
                    put("startReason", e.startReason); put("endReason", e.endReason); put("outcome", e.outcome)
                    put("reward", e.reward.toDouble()); put("contextType", e.contextType); put("contextId", e.contextId)
                    put("hourBucket", e.hourBucket); put("dow", e.dow); put("sessionId", e.sessionId)
                    put("queuePosition", e.queuePosition); put("wasShuffled", e.wasShuffled)
                })
            }
        })
        put("trackStats", JSONArray().apply {
            trackStats.forEach { s ->
                put(JSONObject().apply {
                    put("trackKey", s.trackKey); put("plays", s.plays); put("completes", s.completes)
                    put("skips", s.skips); put("repeats", s.repeats); put("totalListenedMs", s.totalListenedMs)
                    put("firstPlayedAt", s.firstPlayedAt); put("lastPlayedAt", s.lastPlayedAt)
                    put("likedAt", s.likedAt); put("score", s.score); put("explicitScore", s.explicitScore)
                    put("scoreAt", s.scoreAt); put("snoozedUntil", s.snoozedUntil)
                })
            }
        })
        put("artistStats", JSONArray().apply {
            artistStats.forEach { s ->
                put(JSONObject().apply {
                    put("artistKey", s.artistKey); put("plays", s.plays); put("completes", s.completes)
                    put("skips", s.skips); put("repeats", s.repeats); put("totalListenedMs", s.totalListenedMs)
                    put("firstPlayedAt", s.firstPlayedAt); put("lastPlayedAt", s.lastPlayedAt)
                    put("followedAt", s.followedAt); put("score", s.score); put("explicitScore", s.explicitScore)
                    put("scoreAt", s.scoreAt)
                })
            }
        })
        put("modelBlobs", JSONArray().apply {
            blobs.forEach { b ->
                put(JSONObject().apply {
                    put("name", b.name); put("version", b.version); put("updatedAt", b.updatedAt)
                    put("data", Base64.getEncoder().encodeToString(b.data))
                })
            }
        })
    }

    fun decode(json: JSONObject): DecodedSignals {
        val events = mapObjects(json.optJSONArray("events")) { o ->
            PlayEventEntity(
                trackKey = o.getString("trackKey"), trackId = o.optString("trackId", ""),
                artistKey = o.optString("artistKey", ""), albumKey = o.optString("albumKey", ""),
                genre = o.optString("genre", ""), language = o.optString("language", ""),
                startedAt = o.getLong("startedAt"), listenedMs = o.optLong("listenedMs", 0L),
                durationMs = o.optLong("durationMs", 0L), startReason = o.optString("startReason", "UNKNOWN"),
                endReason = o.optString("endReason", "REPLACED"), outcome = o.optString("outcome", "IGNORED"),
                reward = o.optDouble("reward", 0.0).toFloat(), contextType = o.optString("contextType", ""),
                contextId = o.optString("contextId", ""), hourBucket = o.optInt("hourBucket", 0),
                dow = o.optInt("dow", 1), sessionId = o.optString("sessionId", ""),
                queuePosition = o.optInt("queuePosition", -1), wasShuffled = o.optBoolean("wasShuffled", false)
            )
        }
        val trackStats = mapObjects(json.optJSONArray("trackStats")) { o ->
            TrackStatEntity(
                trackKey = o.getString("trackKey"), plays = o.optInt("plays"), completes = o.optInt("completes"),
                skips = o.optInt("skips"), repeats = o.optInt("repeats"), totalListenedMs = o.optLong("totalListenedMs"),
                firstPlayedAt = o.optLong("firstPlayedAt"), lastPlayedAt = o.optLong("lastPlayedAt"),
                likedAt = o.optLong("likedAt"), score = o.optDouble("score", 0.0),
                explicitScore = o.optDouble("explicitScore", 0.0), scoreAt = o.optLong("scoreAt"),
                snoozedUntil = o.optLong("snoozedUntil")
            )
        }
        val artistStats = mapObjects(json.optJSONArray("artistStats")) { o ->
            ArtistStatEntity(
                artistKey = o.getString("artistKey"), plays = o.optInt("plays"), completes = o.optInt("completes"),
                skips = o.optInt("skips"), repeats = o.optInt("repeats"), totalListenedMs = o.optLong("totalListenedMs"),
                firstPlayedAt = o.optLong("firstPlayedAt"), lastPlayedAt = o.optLong("lastPlayedAt"),
                followedAt = o.optLong("followedAt"), score = o.optDouble("score", 0.0),
                explicitScore = o.optDouble("explicitScore", 0.0), scoreAt = o.optLong("scoreAt")
            )
        }
        val blobs = mapObjects(json.optJSONArray("modelBlobs")) { o ->
            ModelBlobEntity(
                name = o.getString("name"), version = o.optInt("version"), updatedAt = o.optLong("updatedAt"),
                data = Base64.getDecoder().decode(o.getString("data"))
            )
        }
        return DecodedSignals(events, trackStats, artistStats, blobs)
    }

    /** Skips malformed rows instead of failing the whole restore. */
    private inline fun <T> mapObjects(array: JSONArray?, build: (JSONObject) -> T): List<T> {
        if (array == null) return emptyList()
        val out = ArrayList<T>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            try {
                out.add(build(o))
            } catch (_: Exception) {
                // org.json throws JSONException for missing required keys; drop that row.
            }
        }
        return out
    }
}
