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

    @Volatile
    private var currentTrackId: String? = null

    @Volatile
    private var currentTrackStartedSec: Long = 0L

    @Volatile
    private var scrobbledCurrentTrack: Boolean = false

    fun onTrackStarted(track: Track) {
        currentTrackId = track.id
        currentTrackStartedSec = System.currentTimeMillis() / 1000L
        scrobbledCurrentTrack = false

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
     * Call periodically with playback progress; scrobbles once when the track passes
     * min(50% of duration, 240s) and duration >= 30s.
     */
    fun onPlaybackProgress(track: Track, positionMs: Long) {
        if (currentTrackId != track.id) {
            onTrackStarted(track)
            return
        }
        if (scrobbledCurrentTrack) return

        val effectiveDurationMs = track.durationMs.takeIf { it >= MIN_SCROBBLE_DURATION_MS } ?: return
        val thresholdMs = minOf(effectiveDurationMs / 2L, MAX_THRESHOLD_MS)
        if (positionMs >= thresholdMs) {
            scrobbledCurrentTrack = true
            val ts = currentTrackStartedSec.takeIf { it > 0L } ?: (System.currentTimeMillis() / 1000L)
            scrobbleTrack(track, ts)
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
        val pending = offlineQueue.getPendingBatch(50)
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
                Log.d(TAG, "Offline scrobble retry failed for ${item.title}: ${result.exceptionOrNull()?.message}")
                offlineQueue.markFailed(item.id)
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

        @Volatile
        private var instance: ScrobbleManager? = null

        fun getInstance(context: Context): ScrobbleManager {
            return instance ?: synchronized(this) {
                instance ?: ScrobbleManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
