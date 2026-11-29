package com.spotify.clone.core.data.backup

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import com.spotify.clone.core.database.AppDatabase
import com.spotify.clone.core.database.PlaylistEntity
import com.spotify.clone.core.database.PlaylistTrackCrossRef
import com.spotify.clone.core.database.TrackEntity
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

data class BackupSummary(
    val playlistCount: Int,
    val trackCount: Int,
    val settingsCount: Int,
    val hasTasteModel: Boolean,
    val exportedAtMs: Long
)

/**
 * Full JSON backup, restore, and Reset App repository for ECHO.
 * Covers user playlists, tracks/favorites, app settings, and on-device ML taste model.
 */
class BackupRepository(
    private val context: Context,
    private val database: AppDatabase = AppDatabase.getDatabase(context)
) {

    private val appContext = context.applicationContext

    suspend fun createBackupJson(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val trackDao = database.trackDao()
            val playlistDao = database.playlistDao()

            val tracks = trackDao.getAllTracks()
            val favorites = trackDao.getFavoriteTracks().first()
            val allTracks = (tracks + favorites).distinctBy { it.id }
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

                put("settings", serializeSharedPrefs(PREFS_APP_SETTINGS))
                put("downloadSettings", serializeSharedPrefs(PREFS_DOWNLOADS))
                put("tasteModel", serializeSharedPrefs(PREFS_TASTE_MODEL))
            }

            Result.success(root.toString(2))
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
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreFromJson(jsonStr: String): Result<BackupSummary> = withContext(Dispatchers.IO) {
        try {
            val root = JSONObject(jsonStr)
            val version = root.optInt("schemaVersion", 0)
            if (version <= 0 || version > SCHEMA_VERSION) {
                return@withContext Result.failure(IllegalArgumentException("Unsupported backup schema version: $version"))
            }

            val tracksJson = root.optJSONArray("tracks") ?: JSONArray()
            val playlistsJson = root.optJSONArray("playlists") ?: JSONArray()
            val refsJson = root.optJSONArray("playlistTracks") ?: JSONArray()

            val tracks = mutableListOf<TrackEntity>()
            for (i in 0 until tracksJson.length()) {
                val obj = tracksJson.optJSONObject(i) ?: continue
                tracks.add(
                    TrackEntity(
                        id = obj.getString("id"),
                        title = obj.getString("title"),
                        artistName = obj.optString("artistName", "Unknown Artist"),
                        albumName = obj.optString("albumName", "Unknown Album"),
                        coverArtUrl = obj.optString("coverArtUrl", ""),
                        durationMs = obj.optLong("durationMs", 0L),
                        mediaUri = obj.optString("mediaUri", ""),
                        isExplicit = obj.optBoolean("isExplicit", false),
                        isFavorite = obj.optBoolean("isFavorite", false),
                        lastPlayedTimestamp = obj.optLong("lastPlayedTimestamp", 0L)
                    )
                )
            }

            val playlists = mutableListOf<PlaylistEntity>()
            for (i in 0 until playlistsJson.length()) {
                val obj = playlistsJson.optJSONObject(i) ?: continue
                playlists.add(
                    PlaylistEntity(
                        id = obj.getString("id"),
                        name = obj.getString("name"),
                        description = obj.optString("description", ""),
                        coverArtUrl = obj.optString("coverArtUrl", ""),
                        ownerName = obj.optString("ownerName", "You"),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    )
                )
            }

            val refs = mutableListOf<PlaylistTrackCrossRef>()
            for (i in 0 until refsJson.length()) {
                val obj = refsJson.optJSONObject(i) ?: continue
                refs.add(
                    PlaylistTrackCrossRef(
                        playlistId = obj.getString("playlistId"),
                        trackId = obj.getString("trackId"),
                        position = obj.optInt("position", i)
                    )
                )
            }

            database.withTransaction {
                val trackDao = database.trackDao()
                val playlistDao = database.playlistDao()
                if (tracks.isNotEmpty()) trackDao.insertTracks(tracks)
                playlists.forEach { playlistDao.insertPlaylist(it) }
                refs.forEach { playlistDao.addTrackToPlaylist(it) }
            }

            root.optJSONObject("settings")?.let { restoreSharedPrefs(PREFS_APP_SETTINGS, it) }
            root.optJSONObject("downloadSettings")?.let { restoreSharedPrefs(PREFS_DOWNLOADS, it) }
            root.optJSONObject("tasteModel")?.let {
                restoreSharedPrefs(PREFS_TASTE_MODEL, it)
                EchoTasteMlModel.init(appContext)
            }

            Result.success(summarizeBackup(root))
        } catch (e: Exception) {
            Log.e(TAG, "Backup restore failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Resets all user playlists, tracks, settings, and ML taste model to factory defaults.
     */
    suspend fun resetApp(clearDownloads: Boolean = false): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            database.clearAllTables()

            listOf(
                PREFS_APP_SETTINGS,
                PREFS_TASTE_MODEL,
                "echo_scrobble_prefs",
                "echo_jam_prefs",
                "echo_discord_prefs"
            ).forEach { name ->
                appContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().apply()
            }

            EchoTasteMlModel.resetForTests()

            if (clearDownloads) {
                appContext.getSharedPreferences(PREFS_DOWNLOADS, Context.MODE_PRIVATE).edit().clear().apply()
                val musicDir = appContext.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                musicDir?.deleteRecursively()
                File(appContext.filesDir, "offline_tracks").deleteRecursively()
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Reset app failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    private fun summarizeBackup(root: JSONObject): BackupSummary {
        val playlists = root.optJSONArray("playlists")?.length() ?: 0
        val tracks = root.optJSONArray("tracks")?.length() ?: 0
        val settings = root.optJSONObject("settings")?.length() ?: 0
        val hasTaste = (root.optJSONObject("tasteModel")?.length() ?: 0) > 0
        val exportedAt = root.optLong("exportedAtMs", System.currentTimeMillis())
        return BackupSummary(playlists, tracks, settings, hasTaste, exportedAt)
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

    private fun restoreSharedPrefs(prefsName: String, json: JSONObject) {
        val prefs: SharedPreferences = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = json.optJSONObject(key) ?: continue
            when (entry.optString("type")) {
                "boolean" -> editor.putBoolean(key, entry.optBoolean("value"))
                "int" -> editor.putInt(key, entry.optInt("value"))
                "long" -> editor.putLong(key, entry.optLong("value"))
                "float" -> editor.putFloat(key, entry.optDouble("value").toFloat())
                "string" -> editor.putString(key, entry.optString("value"))
                "string_set" -> {
                    val arr = entry.optJSONArray("value") ?: JSONArray()
                    val set = mutableSetOf<String>()
                    for (i in 0 until arr.length()) {
                        set.add(arr.optString(i))
                    }
                    editor.putStringSet(key, set)
                }
            }
        }
        editor.apply()
    }

    companion object {
        private const val TAG = "BackupRepository"
        const val SCHEMA_VERSION = 1
        private const val PREFS_APP_SETTINGS = "echo_app_settings"
        private const val PREFS_DOWNLOADS = "echo_offline_downloads"
        private const val PREFS_TASTE_MODEL = "echo_ml_taste_model_v1"

        fun isSupportedSchemaVersion(version: Int): Boolean =
            version in 1..SCHEMA_VERSION
    }
}
