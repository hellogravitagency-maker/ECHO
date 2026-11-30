package com.spotify.clone.core.lyrics

import com.spotify.clone.core.model.LyricsResult
import com.spotify.clone.core.model.Track

/**
 * How far a lyrics document can be trusted to line up with the playing audio.
 *
 * - [EXACT]: synced, provider duration within 2 s of the track.
 * - [APPROX]: synced, duration within 5 s, or duration could not be verified.
 * - [UNSYNCED]: plain text only. Never given timestamps.
 * - [ESTIMATED]: reserved for an explicit, user-enabled auto-scroll mode. Never produced by the repository.
 * - [NONE]: nothing found.
 */
enum class LyricsConfidence { EXACT, APPROX, UNSYNCED, ESTIMATED, NONE }

/** Outcome of asking one [LyricsProvider] for a track. */
sealed class ProviderOutcome {
    /** [result] has already passed the [LyricsMatcher] gate. */
    data class Found(val result: LyricsResult, val confidence: LyricsConfidence) : ProviderOutcome()

    /** The provider answered and has no acceptable lyrics. Safe to negative-cache. */
    object NotFound : ProviderOutcome()

    /** Network or parse failure. Must not be negative-cached. */
    data class Failed(val reason: String) : ProviderOutcome()
}

/** A source of lyrics. Providers do network or disk work and must be called off the main thread. */
interface LyricsProvider {
    val name: String
    /** [durationMs] is the best known full-track duration (may be unreliable when below 45 s). */
    suspend fun fetch(track: Track, durationMs: Long): ProviderOutcome
}

/**
 * Immutable snapshot of "where playback is": a position taken at a monotonic instant plus the
 * state needed to extrapolate forward without polling the player.
 *
 * `position = positionMs + (now - uptimeNanos) * speed` while [isPlaying], else `positionMs`.
 * Pause, seek, buffering, speed change and track change only produce a new anchor.
 */
data class PositionAnchor(
    val positionMs: Long,
    val uptimeNanos: Long,
    val isPlaying: Boolean,
    val speed: Float = 1f
) {
    fun positionAt(nowNanos: Long): Long {
        if (!isPlaying || speed <= 0f) return positionMs
        val elapsedMs = ((nowNanos - uptimeNanos).coerceAtLeast(0L) / 1_000_000.0) * speed
        return positionMs + elapsedMs.toLong()
    }
}

/**
 * Playback position source for lyrics. The UI reads [positionMs] inside draw/layout lambdas or a
 * frame loop; it never needs the player to tick.
 */
interface PositionClock {
    /** Latest anchor (position, isPlaying, speed, monotonic timestamp). */
    val anchor: PositionAnchor

    /** Monotonic clock in nanoseconds, same time base as [PositionAnchor.uptimeNanos]. */
    fun nowNanos(): Long

    /** Extrapolated playback position right now. O(1). */
    fun positionMs(): Long = anchor.positionAt(nowNanos())

    val isPlaying: Boolean get() = anchor.isPlaying
    val playbackSpeed: Float get() = anchor.speed
}

/**
 * Mutable [PositionClock] fed by the player wrapper.
 *
 * - Call [setAnchor] on every discrete event (seek/discontinuity, play/pause, buffering, speed change,
 *   media item change).
 * - Call [resync] from a slow (about 1 Hz) timer with the real player position; it only re-anchors when
 *   the prediction drifted by more than [DRIFT_THRESHOLD_MS], so ordinary playback is never disturbed.
 */
class ExtrapolatingPositionClock(
    private val nanoSource: () -> Long = System::nanoTime
) : PositionClock {

    @Volatile
    override var anchor: PositionAnchor = PositionAnchor(0L, nanoSource(), isPlaying = false, speed = 1f)
        private set

    override fun nowNanos(): Long = nanoSource()

    /** Hard re-anchor. Buffering is treated like pause: position is frozen. */
    fun setAnchor(
        positionMs: Long,
        isPlaying: Boolean,
        speed: Float = anchor.speed,
        isBuffering: Boolean = false
    ) {
        anchor = PositionAnchor(
            positionMs = positionMs.coerceAtLeast(0L),
            uptimeNanos = nanoSource(),
            isPlaying = isPlaying && !isBuffering,
            speed = if (speed > 0f) speed else 1f
        )
    }

    /** Soft correction: re-anchors only on state change or when drift exceeds [DRIFT_THRESHOLD_MS]. */
    fun resync(
        actualPositionMs: Long,
        isPlaying: Boolean,
        speed: Float = anchor.speed,
        isBuffering: Boolean = false
    ) {
        val current = anchor
        val effectivePlaying = isPlaying && !isBuffering
        val stateChanged = current.isPlaying != effectivePlaying || current.speed != speed
        val predicted = current.positionAt(nanoSource())
        if (stateChanged || kotlin.math.abs(predicted - actualPositionMs) > DRIFT_THRESHOLD_MS) {
            setAnchor(actualPositionMs, isPlaying, speed, isBuffering)
        }
    }

    companion object {
        const val DRIFT_THRESHOLD_MS = 80L
    }
}

/** Constant-position clock, handy for previews and tests. */
class FixedPositionClock(positionMs: Long, isPlaying: Boolean = false) : PositionClock {
    override val anchor: PositionAnchor = PositionAnchor(positionMs, 0L, isPlaying, 1f)
    override fun nowNanos(): Long = 0L
}
