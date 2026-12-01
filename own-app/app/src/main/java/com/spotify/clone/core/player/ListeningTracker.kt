package com.spotify.clone.core.player

import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.model.OutcomeKind
import com.spotify.clone.core.recommendation.model.TrackKey
import com.spotify.clone.core.recommendation.model.TrackOutcome
import com.spotify.clone.core.signals.EndReason
import com.spotify.clone.core.signals.PlayEvent
import com.spotify.clone.core.signals.PlayOutcome
import com.spotify.clone.core.signals.PlaySource
import com.spotify.clone.core.signals.RewardClassifier

/**
 * Counts what was actually heard and emits exactly one [PlayEvent] per track start.
 *
 * Listened time is wall time spent playing (times speed): seeks, pauses and buffering add nothing.
 * Call [start] when a track begins, [setPlaying] on play/pause/buffering, [end] when it stops.
 * Pure Kotlin; the sinks decide the thread (the controller hops off Main).
 */
class ListeningTracker(
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val onPlay: (PlayEvent) -> Unit,
    private val onOutcome: (TrackOutcome) -> Unit
) {
    private var track: Track? = null
    private var durationMs = 0L
    private var startedAt = 0L
    private var listenedMs = 0.0
    private var playingSince = -1L
    private var speed = 1f
    private var source = PlaySource.UNKNOWN
    private var queuePosition = -1
    private var shuffled = false
    private var repeat = false

    fun isTracking(trackId: String): Boolean = track?.id == trackId

    /** Ends any open play as [EndReason.REPLACED] (callers normally [end] first), then starts a new one. */
    fun start(
        track: Track,
        source: PlaySource,
        queuePosition: Int,
        shuffled: Boolean,
        playing: Boolean,
        repeat: Boolean = false
    ) {
        end(EndReason.REPLACED)
        this.track = track
        durationMs = track.durationMs
        startedAt = nowMs()
        listenedMs = 0.0
        playingSince = if (playing) startedAt else -1L
        this.source = source
        this.queuePosition = queuePosition
        this.shuffled = shuffled
        this.repeat = repeat
    }

    fun setPlaying(playing: Boolean) {
        if (track == null) return
        closeSegment()
        if (playing) playingSince = nowMs()
    }

    fun setSpeed(newSpeed: Float) {
        closeSegment(reopen = true)
        speed = newSpeed
    }

    /** Real duration from the player; the catalog value may be a preview length or 0. */
    fun setDuration(ms: Long) {
        if (ms > 0L) durationMs = ms
    }

    /**
     * Finishes the open play. Pass [EndReason.SKIPPED_EARLY] for any user skip: it is refined to
     * early or late from the listened time.
     */
    fun end(reason: EndReason) {
        val t = track ?: return
        closeSegment()
        track = null
        val listened = listenedMs.toLong()
        if (reason == EndReason.ERROR && listened <= 0L) return
        val finalReason = when (reason) {
            EndReason.SKIPPED_EARLY, EndReason.SKIPPED_LATE ->
                if (listened < RewardClassifier.earlySkipThresholdMs(durationMs)) EndReason.SKIPPED_EARLY
                else EndReason.SKIPPED_LATE
            else -> reason
        }
        val event = PlayEvent(
            trackKey = TrackKey.of(t),
            artistKey = TrackKey.artist(t.artistName),
            startedAt = startedAt,
            listenedMs = listened,
            durationMs = durationMs,
            endReason = finalReason,
            trackId = t.id,
            albumKey = t.albumName,
            genre = t.genre,
            source = source,
            queuePosition = queuePosition,
            wasShuffled = shuffled,
            repeat = repeat,
            trackTitle = t.title,
            artistName = t.artistName
        )
        onPlay(event)
        val kind = when (RewardClassifier.classify(event)) {
            PlayOutcome.SKIP_EARLY -> OutcomeKind.SKIP_EARLY
            PlayOutcome.PARTIAL -> OutcomeKind.LISTEN_PARTIAL
            PlayOutcome.GOOD -> OutcomeKind.LISTEN_GOOD
            PlayOutcome.COMPLETE -> OutcomeKind.COMPLETION
            PlayOutcome.REPEAT -> OutcomeKind.REPEAT
            PlayOutcome.IGNORED -> null
        }
        if (kind != null) onOutcome(TrackOutcome(t, kind, nowMs()))
    }

    private fun closeSegment(reopen: Boolean = false) {
        if (playingSince < 0L) return
        val now = nowMs()
        listenedMs += (now - playingSince).coerceAtLeast(0L) * speed
        playingSince = if (reopen) now else -1L
    }
}
