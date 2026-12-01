package com.spotify.clone.core.social.scrobble

import android.content.Context
import android.util.Log
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.notifications.EchoNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coordinates scrobbling across Last.fm, Libre.fm, and ListenBrainz,
 * enforces standard scrobble thresholds (50% or 4 minutes, min 30s),
 * and queues failed/offline scrobbles in Room for later retry.
 */
class ScrobbleManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val flushMutex = Mutex()

    val lastFm = LastFmScrobbler(appContext)
    val libreFm = LibreFmScrobbler(appContext)
    val listenBrainz = ListenBrainzScrobbler(appContext)
    val offlineQueue = OfflineScrobbleQueue(appContext)

    val pendingOfflineCount: Flow<Int> = offlineQueue.pendingCount

    private val stateLock = Any()

    private var currentTrackId: String? = null
    private var currentTrackStartedSec: Long = 0L
    private var scrobbledCurrentTrack: Boolean = false
    private var lastProgressPositionMs: Long = -1L
    private var accumulatedListenedMs: Long = 0L

    fun onTrackStarted(track: Track) {
        synchronized(stateLock) {
            currentTrackId = track.id
            currentTrackStartedSec = System.currentTimeMillis() / 1000L
            scrobbledCurrentTrack = false
            lastProgressPositionMs = 0L
            accumulatedListenedMs = 0L
        }

        scope.launch {
            if (lastFm.isEnabled && lastFm.isAuthenticated) {
                lastFm.updateNowPlaying(track)
            }
            if (libreFm.isEnabled && libreFm.isAuthenticated) {
                libreFm.updateNowPlaying(track)
            }
            if (listenBrainz.isEnabled && listenBrainz.isAuthenticated) {
                listenBrainz.updateNowPlaying(track)
            }
            flushOfflineQueue()
        }
    }

    /**
     * Call periodically with playback progress; scrobbles once when actual listened time passes
     * min(50% of duration, 240s) and duration >= 30s (ignoring forward seeks).
     */
    fun onPlaybackProgress(track: Track, positionMs: Long) {
        val scrobbleTimestampSec: Long? = synchronized(stateLock) {
            if (currentTrackId != track.id) {
                return@synchronized -1L
            }
            if (scrobbledCurrentTrack) return@synchronized null

            val clampedPos = positionMs.coerceAtLeast(0L)
            if (lastProgressPositionMs in 0L until clampedPos) {
                val delta = clampedPos - lastProgressPositionMs
                if (delta <= MAX_PROGRESS_TICK_MS) {
                    accumulatedListenedMs += delta
                }
            }
            lastProgressPositionMs = clampedPos

            val effectiveDurationMs = track.durationMs.takeIf { it >= MIN_SCROBBLE_DURATION_MS } ?: return@synchronized null
            val thresholdMs = minOf(effectiveDurationMs / 2L, MAX_THRESHOLD_MS)
            if (accumulatedListenedMs >= thresholdMs) {
                scrobbledCurrentTrack = true
                currentTrackStartedSec.takeIf { it > 0L } ?: (System.currentTimeMillis() / 1000L)
            } else {
                null
            }
        }
        if (scrobbleTimestampSec == -1L) {
            onTrackStarted(track)
        } else if (scrobbleTimestampSec != null) {
            scrobbleTrack(track, scrobbleTimestampSec)
        }
    }

    fun scrobbleTrack(track: Track, timestampSec: Long = System.currentTimeMillis() / 1000L) {
        scope.launch {
            if (lastFm.isEnabled && lastFm.isAuthenticated) {
                val res = lastFm.scrobble(track.title, track.artistName, track.albumName, track.durationMs, timestampSec)
                if (res.isFailure) {
                    offlineQueue.enqueue(
                        ScrobbleServiceType.LAST_FM,
                        track.id, track.title, track.artistName, track.albumName, track.durationMs, timestampSec
                    )
                }
            }
            if (libreFm.isEnabled && libreFm.isAuthenticated) {
                val res = libreFm.scrobble(track.title, track.artistName, track.albumName, track.durationMs, timestampSec)
                if (res.isFailure) {
                    offlineQueue.enqueue(
                        ScrobbleServiceType.LIBRE_FM,
                        track.id, track.title, track.artistName, track.albumName, track.durationMs, timestampSec
                    )
                }
            }
            if (listenBrainz.isEnabled && listenBrainz.isAuthenticated) {
                val res = listenBrainz.scrobble(track.title, track.artistName, track.albumName, track.durationMs, timestampSec)
                if (res.isFailure) {
                    offlineQueue.enqueue(
                        ScrobbleServiceType.LISTEN_BRAINZ,
                        track.id, track.title, track.artistName, track.albumName, track.durationMs, timestampSec
                    )
                }
            }
        }
    }

    suspend fun flushOfflineQueue(): Int = flushMutex.withLock {
        val enabledServices = buildList {
            if (lastFm.isEnabled && lastFm.isAuthenticated) add(ScrobbleServiceType.LAST_FM)
            if (libreFm.isEnabled && libreFm.isAuthenticated) add(ScrobbleServiceType.LIBRE_FM)
            if (listenBrainz.isEnabled && listenBrainz.isAuthenticated) add(ScrobbleServiceType.LISTEN_BRAINZ)
        }
        val pending = offlineQueue.getEligiblePendingBatch(enabledServices, 50)
        if (pending.isEmpty()) return 0

        var flushed = 0
        for (item in pending) {
            val result = when (ScrobbleServiceType.fromId(item.service)) {
                ScrobbleServiceType.LAST_FM -> {
                    if (!lastFm.isEnabled || !lastFm.isAuthenticated) continue
                    lastFm.scrobble(item.title, item.artistName, item.albumName, item.durationMs, item.timestampSec)
                }
                ScrobbleServiceType.LIBRE_FM -> {
                    if (!libreFm.isEnabled || !libreFm.isAuthenticated) continue
                    libreFm.scrobble(item.title, item.artistName, item.albumName, item.durationMs, item.timestampSec)
                }
                ScrobbleServiceType.LISTEN_BRAINZ -> {
                    if (!listenBrainz.isEnabled || !listenBrainz.isAuthenticated) continue
                    listenBrainz.scrobble(item.title, item.artistName, item.albumName, item.durationMs, item.timestampSec)
                }
            }

            if (result.isSuccess) {
                offlineQueue.remove(item.id)
                flushed++
            } else {
                val msg = result.exceptionOrNull()?.message.orEmpty()
                Log.d(TAG, "Offline scrobble retry failed for ${item.title}: $msg")
                val isPermanent4xx = msg.startsWith("HTTP 400") || msg.startsWith("HTTP 404") || msg.startsWith("HTTP 422")
                offlineQueue.markFailed(item.id, permanentError = isPermanent4xx)
            }
        }
        if (flushed > 0) {
            EchoNotificationManager.showSocialEvent(
                appContext,
                title = "Scrobbles Synced",
                body = "Synced $flushed queued play${if (flushed == 1) "" else "s"} to your scrobble profile.",
                deepLink = "settings"
            )
        }
        flushed
    }

    companion object {
        private const val TAG = "ScrobbleManager"
        private const val MIN_SCROBBLE_DURATION_MS = 30_000L
        private const val MAX_THRESHOLD_MS = 240_000L
        private const val MAX_PROGRESS_TICK_MS = 5_000L

        @Volatile
        private var instance: ScrobbleManager? = null

        fun getInstance(context: Context): ScrobbleManager {
            return instance ?: synchronized(this) {
                instance ?: ScrobbleManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
