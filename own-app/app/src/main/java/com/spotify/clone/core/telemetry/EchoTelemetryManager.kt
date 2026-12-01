package com.spotify.clone.core.telemetry

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import com.spotify.clone.BuildConfig
import com.spotify.clone.core.database.AppDatabase
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.model.TrackKey
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.core.signals.PlayEvent
import com.spotify.clone.core.signals.RewardClassifier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID

data class TelemetryUserSnapshot(
    val installId: String,
    val displayName: String,
    val avatarId: String,
    val deviceModel: String,
    val osVersion: String,
    val appVersion: String,
    val appBuild: Int
)

data class TelemetryPlayRecord(
    val eventUid: String,
    val trackKey: String,
    val trackId: String,
    val trackTitle: String,
    val artistName: String,
    val albumName: String,
    val genre: String,
    val language: String,
    val startedAt: Long,
    val listenedMs: Long,
    val durationMs: Long,
    val endReason: String,
    val outcome: String,
    val source: String,
    val wasShuffled: Boolean,
    val sessionId: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("eventUid", eventUid)
        put("trackKey", trackKey)
        put("trackId", trackId)
        put("trackTitle", trackTitle)
        put("artistName", artistName)
        put("albumName", albumName)
        put("genre", genre)
        put("language", language)
        put("startedAt", startedAt)
        put("listenedMs", listenedMs)
        put("durationMs", durationMs)
        put("endReason", endReason)
        put("outcome", outcome)
        put("source", source)
        put("wasShuffled", wasShuffled)
        put("sessionId", sessionId)
    }

    companion object {
        fun fromPlayEvent(event: PlayEvent, eventUid: String = UUID.randomUUID().toString()): TelemetryPlayRecord {
            val outcome = RewardClassifier.classify(event).name
            return TelemetryPlayRecord(
                eventUid = eventUid,
                trackKey = event.trackKey,
                trackId = event.trackId,
                trackTitle = event.trackTitle,
                artistName = event.artistName,
                albumName = event.albumKey,
                genre = event.genre,
                language = event.language,
                startedAt = event.startedAt,
                listenedMs = event.listenedMs.coerceAtLeast(0L),
                durationMs = event.durationMs.coerceAtLeast(0L),
                endReason = event.endReason.name,
                outcome = outcome,
                source = event.source.name,
                wasShuffled = event.wasShuffled,
                sessionId = event.sessionId
            )
        }

        fun fromJsonLine(line: String): TelemetryPlayRecord? = runCatching {
            val obj = JSONObject(line)
            val eventUid = obj.optString("eventUid", "").trim()
            val trackKey = obj.optString("trackKey", "").trim()
            if (eventUid.isEmpty() || trackKey.isEmpty()) return null
            TelemetryPlayRecord(
                eventUid = eventUid,
                trackKey = trackKey,
                trackId = obj.optString("trackId", ""),
                trackTitle = obj.optString("trackTitle", ""),
                artistName = obj.optString("artistName", ""),
                albumName = obj.optString("albumName", ""),
                genre = obj.optString("genre", ""),
                language = obj.optString("language", ""),
                startedAt = obj.optLong("startedAt", 0L),
                listenedMs = obj.optLong("listenedMs", 0L),
                durationMs = obj.optLong("durationMs", 0L),
                endReason = obj.optString("endReason", "REPLACED"),
                outcome = obj.optString("outcome", "PARTIAL"),
                source = obj.optString("source", "UNKNOWN"),
                wasShuffled = obj.optBoolean("wasShuffled", false),
                sessionId = obj.optString("sessionId", "")
            )
        }.getOrNull()
    }
}

object TelemetryPayloadBuilder {
    fun userJson(user: TelemetryUserSnapshot): JSONObject = JSONObject().apply {
        put("installId", user.installId)
        put("displayName", user.displayName)
        put("avatarId", user.avatarId)
        put("deviceModel", user.deviceModel)
        put("osVersion", user.osVersion)
        put("appVersion", user.appVersion)
        put("appBuild", user.appBuild)
    }

    fun eventsBatchBody(user: TelemetryUserSnapshot, events: List<TelemetryPlayRecord>): String =
        JSONObject().apply {
            put("installId", user.installId)
            put("user", userJson(user))
            put("events", JSONArray().apply { events.forEach { put(it.toJson()) } })
        }.toString()

    fun heartbeatBody(
        user: TelemetryUserSnapshot,
        isPlaying: Boolean,
        trackTitle: String,
        trackArtist: String
    ): String = userJson(user).apply {
        put("isPlaying", isPlaying)
        put("currentTrackTitle", if (isPlaying) trackTitle else "")
        put("currentTrackArtist", if (isPlaying) trackArtist else "")
    }.toString()

    fun optOutBody(installId: String): String =
        JSONObject().apply { put("installId", installId) }.toString()

    fun normalizeEndpoint(rawUrl: String): String? {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val isLocal = host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2"
        if (scheme == "https" || (scheme == "http" && isLocal)) return trimmed
        return null
    }
}

sealed interface TelemetryPostResult {
    data object Success : TelemetryPostResult
    data object DropPayload : TelemetryPostResult
    data object RetryLater : TelemetryPostResult
}

interface TelemetryTransport {
    fun postJson(url: String, appKey: String, jsonBody: String): TelemetryPostResult
}

private object HttpUrlConnectionTelemetryTransport : TelemetryTransport {
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000

    override fun postJson(url: String, appKey: String, jsonBody: String): TelemetryPostResult {
        var conn: HttpURLConnection? = null
        return try {
            val bytes = jsonBody.toByteArray(StandardCharsets.UTF_8)
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setFixedLengthStreamingMode(bytes.size)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                if (appKey.isNotBlank()) {
                    setRequestProperty("X-Echo-App-Key", appKey)
                }
            }
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            when {
                code in 200..299 -> TelemetryPostResult.Success
                code == 400 || code == 404 || code == 413 || code == 422 -> TelemetryPostResult.DropPayload
                else -> TelemetryPostResult.RetryLater
            }
        } catch (_: Exception) {
            TelemetryPostResult.RetryLater
        } finally {
            conn?.disconnect()
        }
    }
}

/**
 * Lightweight, privacy-respecting telemetry uploader for Echo.
 *
 * Queues [PlayEvent]s locally in JSONL so offline listening is never lost, uploads in batches with
 * idempotent `eventUid` keys, and emits throttled live heartbeats while listening.
 */
class EchoTelemetryManager internal constructor(
    private val queueFile: File,
    private val prefs: SharedPreferences,
    private val baseUrlProvider: () -> String? = { TelemetryPayloadBuilder.normalizeEndpoint(BuildConfig.TELEMETRY_BASE_URL) },
    private val appKeyProvider: () -> String = { BuildConfig.TELEMETRY_APP_KEY.trim() },
    private val enabledProvider: () -> Boolean = { SettingsManager.telemetryEnabled.value },
    private val userProvider: () -> TelemetryUserSnapshot,
    private val transport: TelemetryTransport = HttpUrlConnectionTelemetryTransport,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val queueMutex = Mutex()
    private val heartbeatMutex = Mutex()

    @Volatile private var flushJob: Job? = null
    @Volatile private var heartbeatJob: Job? = null
    @Volatile private var lastHeartbeatSentMs: Long = 0L
    @Volatile private var lastPlayingState: Boolean = false
    @Volatile private var lastTrackTitle: String = ""
    @Volatile private var lastTrackArtist: String = ""

    fun getOrCreateInstallId(): String {
        val existing = prefs.getString(KEY_INSTALL_ID, "")?.trim().orEmpty()
        if (existing.isNotEmpty()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_INSTALL_ID, created).apply()
        return created
    }

    fun onPlayEvent(event: PlayEvent) {
        if (!enabledProvider() || baseUrlProvider() == null) return
        if (event.listenedMs <= 0L && event.endReason.name == "ERROR") return
        val record = TelemetryPlayRecord.fromPlayEvent(event)
        scope.launch {
            val count = enqueueRecord(record)
            scheduleFlush(immediate = count >= IMMEDIATE_BATCH_THRESHOLD)
        }
    }

    fun onPlaybackStateChanged(track: Track?, isPlaying: Boolean) {
        val title = track?.title.orEmpty()
        val artist = track?.artistName.orEmpty()
        val playingChanged = isPlaying != lastPlayingState
        val trackChanged = isPlaying && (title != lastTrackTitle || artist != lastTrackArtist)
        lastPlayingState = isPlaying
        lastTrackTitle = title
        lastTrackArtist = artist

        if (!enabledProvider() || baseUrlProvider() == null) return
        val elapsed = nowMs() - lastHeartbeatSentMs
        if (playingChanged || trackChanged || elapsed >= HEARTBEAT_INTERVAL_MS) {
            scheduleHeartbeat(delayMs = if (playingChanged) 1_500L else 0L)
        }
        if (!isPlaying) {
            scheduleFlush(immediate = true)
        }
    }

    fun onAppForegrounded() {
        if (!enabledProvider() || baseUrlProvider() == null) return
        if (nowMs() - lastHeartbeatSentMs >= HEARTBEAT_INTERVAL_MS) {
            scheduleHeartbeat(delayMs = 500L)
        }
        scheduleFlush(immediate = false)
    }

    fun onProfileUpdated() {
        if (!enabledProvider() || baseUrlProvider() == null) return
        scheduleHeartbeat(delayMs = 250L)
    }

    fun onOptOutToggled(enabled: Boolean) {
        if (!enabled) {
            flushJob?.cancel()
            heartbeatJob?.cancel()
            lastPlayingState = false
            lastTrackTitle = ""
            lastTrackArtist = ""
            scope.launch {
                queueMutex.withLock {
                    runCatching { if (queueFile.exists()) queueFile.delete() }
                }
                val base = baseUrlProvider() ?: return@launch
                transport.postJson(
                    "$base/api/v1/telemetry/opt-out",
                    appKeyProvider(),
                    TelemetryPayloadBuilder.optOutBody(getOrCreateInstallId())
                )
            }
        } else if (baseUrlProvider() != null) {
            scheduleHeartbeat(delayMs = 0L)
        }
    }

    suspend fun resetIdentity() {
        flushJob?.cancel()
        heartbeatJob?.cancel()
        queueMutex.withLock {
            runCatching { if (queueFile.exists()) queueFile.delete() }
        }
        prefs.edit().clear().apply()
    }

    /**
     * One-time idempotent backfill for users upgrading from older Echo builds that lacked telemetry.
     * Imports existing local Room `play_event` rows plus any pruned `track_stat` listening delta.
     */
    suspend fun backfillLocalHistoryIfNeeded(db: AppDatabase) {
        if (!enabledProvider() || baseUrlProvider() == null) return
        if (prefs.getBoolean(KEY_BACKFILL_DONE, false)) return

        val installId = getOrCreateInstallId()
        val tracks = runCatching { db.trackDao().getEveryTrack() }.getOrElse { emptyList() }
        val byId = tracks.associateBy { it.id }
        val byKey = tracks.associateBy { TrackKey.song(it.title, it.artistName) }

        val rawEvents = runCatching { db.playEventDao().recent(MAX_QUEUE_SIZE) }.getOrElse { emptyList() }
        val trackStats = runCatching { db.trackStatDao().getAll() }.getOrElse { emptyList() }

        val records = ArrayList<TelemetryPlayRecord>(rawEvents.size + trackStats.size)
        val coveredMsByKey = HashMap<String, Long>()

        for (ev in rawEvents) {
            val matchedTrack = byId[ev.trackId] ?: byKey[ev.trackKey]
            val title = matchedTrack?.title?.takeIf { it.isNotBlank() }
                ?: ev.trackKey.substringBefore('|').ifBlank { "Unknown Track" }
            val artist = matchedTrack?.artistName?.takeIf { it.isNotBlank() }
                ?: ev.artistKey.ifBlank { "Unknown Artist" }
            coveredMsByKey[ev.trackKey] = (coveredMsByKey[ev.trackKey] ?: 0L) + ev.listenedMs.coerceAtLeast(0L)
            records.add(
                TelemetryPlayRecord(
                    eventUid = "hist-$installId-${ev.id}",
                    trackKey = ev.trackKey,
                    trackId = ev.trackId,
                    trackTitle = title,
                    artistName = artist,
                    albumName = ev.albumKey,
                    genre = ev.genre,
                    language = ev.language,
                    startedAt = ev.startedAt,
                    listenedMs = ev.listenedMs.coerceAtLeast(0L),
                    durationMs = ev.durationMs.coerceAtLeast(0L),
                    endReason = ev.endReason,
                    outcome = ev.outcome,
                    source = "HISTORY_BACKFILL",
                    wasShuffled = ev.wasShuffled,
                    sessionId = ev.sessionId
                )
            )
        }

        // Capture any historical play time whose raw play_event rows were already pruned.
        for (stat in trackStats) {
            val remainingMs = stat.totalListenedMs - (coveredMsByKey[stat.trackKey] ?: 0L)
            if (remainingMs <= 0L) continue
            val matchedTrack = byKey[stat.trackKey]
            val title = matchedTrack?.title?.takeIf { it.isNotBlank() }
                ?: stat.trackKey.substringBefore('|').ifBlank { "Unknown Track" }
            val artist = matchedTrack?.artistName?.takeIf { it.isNotBlank() }
                ?: stat.trackKey.substringAfter('|', "").ifBlank { "Unknown Artist" }
            records.add(
                TelemetryPlayRecord(
                    eventUid = "hist-stat-$installId-${stat.trackKey}",
                    trackKey = stat.trackKey,
                    trackId = matchedTrack?.id.orEmpty(),
                    trackTitle = title,
                    artistName = artist,
                    albumName = matchedTrack?.albumName.orEmpty(),
                    genre = matchedTrack?.genre.orEmpty(),
                    language = matchedTrack?.language.orEmpty(),
                    startedAt = stat.lastPlayedAt.takeIf { it > 0L } ?: stat.firstPlayedAt.takeIf { it > 0L } ?: nowMs(),
                    listenedMs = remainingMs,
                    durationMs = matchedTrack?.durationMs ?: 0L,
                    endReason = "COMPLETED",
                    outcome = "COMPLETE",
                    source = "HISTORY_BACKFILL",
                    wasShuffled = false,
                    sessionId = "legacy-stat"
                )
            )
        }

        if (records.isNotEmpty()) {
            queueMutex.withLock {
                val existing = readQueueLocked()
                val existingIds = existing.mapTo(HashSet()) { it.eventUid }
                val merged = (existing + records.filterNot { it.eventUid in existingIds }).takeLast(MAX_QUEUE_SIZE)
                writeQueueLocked(merged)
            }
            flushPendingEvents()
            val remaining = queueMutex.withLock { readQueueLocked().size }
            if (remaining == 0) {
                prefs.edit().putBoolean(KEY_BACKFILL_DONE, true).apply()
            }
        } else {
            prefs.edit().putBoolean(KEY_BACKFILL_DONE, true).apply()
        }
    }

    private fun scheduleFlush(immediate: Boolean) {
        flushJob?.cancel()
        flushJob = scope.launch {
            if (!immediate) delay(FLUSH_DEBOUNCE_MS)
            flushPendingEvents()
        }
    }

    private fun scheduleHeartbeat(delayMs: Long) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            sendHeartbeatNow()
        }
    }

    internal suspend fun enqueueRecord(record: TelemetryPlayRecord): Int = queueMutex.withLock {
        val existing = readQueueLocked()
        val combined = (existing + record).takeLast(MAX_QUEUE_SIZE)
        writeQueueLocked(combined)
        combined.size
    }

    internal suspend fun flushPendingEvents() {
        if (!enabledProvider()) return
        val base = baseUrlProvider() ?: return

        while (true) {
            val batch = queueMutex.withLock {
                readQueueLocked().take(MAX_UPLOAD_BATCH)
            }
            if (batch.isEmpty()) return

            val body = TelemetryPayloadBuilder.eventsBatchBody(userProvider(), batch)
            when (transport.postJson("$base/api/v1/telemetry/events", appKeyProvider(), body)) {
                TelemetryPostResult.Success, TelemetryPostResult.DropPayload -> {
                    queueMutex.withLock {
                        val current = readQueueLocked()
                        val sentIds = batch.mapTo(HashSet()) { it.eventUid }
                        writeQueueLocked(current.filterNot { it.eventUid in sentIds })
                    }
                }
                TelemetryPostResult.RetryLater -> {
                    return
                }
            }
        }
    }

    internal suspend fun sendHeartbeatNow() {
        if (!enabledProvider()) return
        val base = baseUrlProvider() ?: return
        heartbeatMutex.withLock {
            val body = TelemetryPayloadBuilder.heartbeatBody(
                user = userProvider(),
                isPlaying = lastPlayingState,
                trackTitle = lastTrackTitle,
                trackArtist = lastTrackArtist
            )
            val result = transport.postJson("$base/api/v1/telemetry/heartbeat", appKeyProvider(), body)
            if (result == TelemetryPostResult.Success) {
                lastHeartbeatSentMs = nowMs()
            } else {
                Log.d(TAG, "Heartbeat deferred: $result")
            }
        }
    }

    private fun readQueueLocked(): List<TelemetryPlayRecord> {
        if (!queueFile.exists()) return emptyList()
        return runCatching {
            queueFile.readLines(StandardCharsets.UTF_8)
                .mapNotNull { line -> line.takeIf { it.isNotBlank() }?.let(TelemetryPlayRecord::fromJsonLine) }
        }.getOrElse { emptyList() }
    }

    private fun writeQueueLocked(records: List<TelemetryPlayRecord>) {
        runCatching {
            queueFile.parentFile?.mkdirs()
            if (records.isEmpty()) {
                if (queueFile.exists()) queueFile.delete()
            } else {
                queueFile.writeText(
                    records.joinToString("\n") { it.toJson().toString() },
                    StandardCharsets.UTF_8
                )
            }
        }
    }

    companion object {
        private const val TAG = "EchoTelemetry"
        private const val PREFS_NAME = "echo_telemetry_prefs"
        private const val KEY_INSTALL_ID = "install_id"
        private const val KEY_BACKFILL_DONE = "legacy_backfill_done_v1"
        private const val QUEUE_FILE_NAME = "echo_telemetry_queue.jsonl"
        private const val MAX_QUEUE_SIZE = 400
        private const val MAX_UPLOAD_BATCH = 25
        private const val IMMEDIATE_BATCH_THRESHOLD = 5
        private const val FLUSH_DEBOUNCE_MS = 15_000L
        private const val HEARTBEAT_INTERVAL_MS = 30_000L

        @Volatile
        private var instance: EchoTelemetryManager? = null

        fun getInstanceIfInitialized(): EchoTelemetryManager? = instance

        fun getInstance(context: Context): EchoTelemetryManager =
            instance ?: synchronized(this) {
                instance ?: buildDefault(context.applicationContext).also { instance = it }
            }

        private fun buildDefault(appContext: Context): EchoTelemetryManager {
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val queueFile = File(appContext.filesDir, QUEUE_FILE_NAME)
            lateinit var manager: EchoTelemetryManager
            manager = EchoTelemetryManager(
                queueFile = queueFile,
                prefs = prefs,
                userProvider = {
                    UserProfileManager.init(appContext)
                    val deviceName = listOf(Build.MANUFACTURER.orEmpty(), Build.MODEL.orEmpty())
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" ")
                        .ifBlank { "Android" }
                    TelemetryUserSnapshot(
                        installId = manager.getOrCreateInstallId(),
                        displayName = UserProfileManager.userName.value,
                        avatarId = UserProfileManager.avatarId.value,
                        deviceModel = deviceName,
                        osVersion = Build.VERSION.RELEASE.orEmpty(),
                        appVersion = BuildConfig.VERSION_NAME,
                        appBuild = BuildConfig.VERSION_CODE
                    )
                }
            )
            return manager
        }
    }
}
