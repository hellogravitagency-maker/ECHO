package com.spotify.clone.core.signals

import kotlinx.coroutines.flow.StateFlow

/*
 * Public contract of the listening-signal layer (WP1).
 *
 * Callers (player, feed builders, taste model) code against THIS file only. Implementation lives in
 * [RoomSignalStore]. Keep this file small and source/binary stable.
 *
 * Conventions
 *  - `trackKey` / `artistKey` are opaque normalised keys. The caller derives them (director's TrackKey utility);
 *    the store never recomputes them.
 *  - All time values are epoch milliseconds, all durations are milliseconds.
 *  - Every `suspend` function is main-safe (the store hops to Dispatchers.IO). `recordPlayAsync` is
 *    fire-and-forget and safe to call from the main thread.
 *  - Affinities are decayed lazily at read time: `v * 0.5^((now - scoreAt) / halfLife)`. Raw values are
 *    unbounded; use [TimeDecay.squash] when a bounded (-1..1) value is needed.
 */

/** Why a play ended. Produced by the player's listening tracker. */
enum class EndReason {
    /** Track played to its natural end. */
    COMPLETED,

    /** User skipped (Next/Prev/tap another track) before the early-skip threshold. */
    SKIPPED_EARLY,

    /** User skipped after the early-skip threshold. */
    SKIPPED_LATE,

    /** User paused and left (app closed, service stopped, queue ended by user). Not a negative signal. */
    USER_PAUSED_EXIT,

    /** Playback error. Never produces a signal. */
    ERROR,

    /** System/context replaced the queue (new radio batch, restore, cast handoff). Never a negative signal. */
    REPLACED
}

/** How the play was started. */
enum class PlaySource { USER, AUTO_ADVANCE, QUEUE, RADIO, SMART_SHUFFLE, RESTORE, UNKNOWN }

/** Classified result of one play. See [RewardClassifier]. */
enum class PlayOutcome(val reward: Float) {
    SKIP_EARLY(-1.0f),
    IGNORED(0.0f),
    PARTIAL(0.1f),
    GOOD(0.6f),
    COMPLETE(1.0f),
    REPEAT(1.5f)
}

/** Explicit user actions. `longTerm` signals decay with the long half-life (default 120 d), others with the play half-life (21 d). */
enum class ExplicitSignal(val reward: Float, val longTerm: Boolean) {
    LIKE(3.0f, true),
    UNLIKE(-3.0f, true),
    ADD_TO_PLAYLIST(2.0f, true),
    ADD_TO_QUEUE(0.8f, false),
    DISMISS(-3.0f, true),
    LYRICS_DWELL(0.3f, false)
}

/**
 * One finished play of a track. Written once per started play (exactly one per start).
 *
 * @param listenedMs real listened time (accumulated position deltas, seeks excluded).
 * @param durationMs track duration, 0 when unknown.
 * @param contextType free-form: "playlist", "album", "artist", "radio", "search", "home:<shelf>", ...
 * @param queuePosition 0-based index in the queue when started, -1 unknown.
 * @param sessionId optional; blank = the store assigns one (new session after [SignalConfig.sessionGapMs] of silence).
 * @param repeat true if this start repeats the previous completed play of the same track (store also auto-detects).
 */
data class PlayEvent(
    val trackKey: String,
    val artistKey: String,
    val startedAt: Long,
    val listenedMs: Long,
    val durationMs: Long,
    val endReason: EndReason,
    val trackId: String = "",
    val albumKey: String = "",
    val genre: String = "",
    val language: String = "",
    val contextType: String = "",
    val contextId: String = "",
    val source: PlaySource = PlaySource.UNKNOWN,
    val queuePosition: Int = -1,
    val wasShuffled: Boolean = false,
    val sessionId: String = "",
    val repeat: Boolean = false,
    val trackTitle: String = "",
    val artistName: String = ""
)

/** Reward classification (audit 6.3). Pure, no I/O. */
object RewardClassifier {
    const val EARLY_SKIP_MS = 30_000L
    const val SHORT_TRACK_MS = 60_000L
    const val SHORT_TRACK_EARLY_RATIO = 0.10
    const val GOOD_RATIO = 0.50
    const val COMPLETE_RATIO = 0.85
    const val COMPLETE_TAIL_MS = 15_000L

    /** Listened time below which a user skip counts as an early skip. */
    fun earlySkipThresholdMs(durationMs: Long): Long =
        if (durationMs in 1 until SHORT_TRACK_MS) maxOf(1L, (durationMs * SHORT_TRACK_EARLY_RATIO).toLong())
        else EARLY_SKIP_MS

    fun classify(
        listenedMs: Long,
        durationMs: Long,
        endReason: EndReason,
        isRepeat: Boolean = false
    ): PlayOutcome {
        if (endReason == EndReason.ERROR) return PlayOutcome.IGNORED
        val listened = listenedMs.coerceAtLeast(0L)
        val early = earlySkipThresholdMs(durationMs)
        val userSkip = endReason == EndReason.SKIPPED_EARLY || endReason == EndReason.SKIPPED_LATE

        if (listened < early) {
            return if (userSkip) PlayOutcome.SKIP_EARLY else PlayOutcome.IGNORED
        }

        val base = when {
            isCompletion(listened, durationMs, endReason) -> PlayOutcome.COMPLETE
            durationMs > 0 && listened.toDouble() / durationMs >= GOOD_RATIO -> PlayOutcome.GOOD
            else -> PlayOutcome.PARTIAL
        }
        return if (isRepeat && (base == PlayOutcome.GOOD || base == PlayOutcome.COMPLETE)) PlayOutcome.REPEAT else base
    }

    /**
     * True when the play reached the end: at least 85% of the duration, or at least half of it and within the
     * last 15 s. With an unknown duration only the player's own COMPLETED reason counts (and never below 30 s).
     */
    fun isCompletion(listenedMs: Long, durationMs: Long, endReason: EndReason): Boolean {
        if (endReason == EndReason.ERROR) return false
        val listened = listenedMs.coerceAtLeast(0L)
        if (durationMs <= 0L) return endReason == EndReason.COMPLETED && listened >= EARLY_SKIP_MS
        val ratio = listened.toDouble() / durationMs.toDouble()
        return ratio >= COMPLETE_RATIO || (ratio >= GOOD_RATIO && durationMs - listened <= COMPLETE_TAIL_MS)
    }

    fun classify(event: PlayEvent): PlayOutcome =
        classify(event.listenedMs, event.durationMs, event.endReason, event.repeat)

    fun reward(event: PlayEvent): Float = classify(event).reward
}

/** Tunables with audit defaults. */
data class SignalConfig(
    val playHalfLifeDays: Double = TimeDecay.DEFAULT_PLAY_HALF_LIFE_DAYS,
    val explicitHalfLifeDays: Double = TimeDecay.DEFAULT_EXPLICIT_HALF_LIFE_DAYS,
    val sessionGapMs: Long = 30L * 60_000L,
    val eventRetentionDays: Int = 400,
    val maxEvents: Int = 30_000,
    val impressionRetentionDays: Int = 30,
    val maxImpressions: Int = 20_000,
    val dismissSnoozeDays: Int = 30,
    val maxModelBlobBytes: Int = 1_000_000
)

data class ScoredKey(val key: String, val score: Double)

/** Aggregated counters for a track or artist. `skips` = early-skip outcomes. */
data class SignalStats(
    val key: String,
    val plays: Int,
    val completes: Int,
    val skips: Int,
    val repeats: Int,
    val totalListenedMs: Long,
    val firstPlayedAt: Long,
    val lastPlayedAt: Long,
    val likedAt: Long,
    val affinity: Double
) {
    /** Early-skip rate in 0..1, Laplace-smoothed so one skip of one play is not 100%. */
    val skipRate: Float get() = ((skips + 0.0) / (plays + 2.0)).toFloat()
}

data class ListeningSession(
    val sessionId: String,
    val startedAt: Long,
    val endedAt: Long,
    /** Played track keys in play order (only plays with a non-negative outcome are guaranteed; skips are included with [skippedKeys]). */
    val trackKeys: List<String>,
    val skippedKeys: Set<String>
)

/** Symmetric co-play weight between two tracks inside listening sessions (window based, 1/distance). */
data class CoPlayPair(val a: String, val b: String, val weight: Float)

/** A shelf shown to the user. `shelfId` is the bandit arm id (e.g. "daily_mix:evening"). */
data class ShelfImpression(
    val shelfId: String,
    val trackKey: String,
    val shownAt: Long,
    val position: Int = -1,
    /** Ranker feature vector at impression time, for training with correct labels. */
    val features: FloatArray? = null

)

enum class ShelfOutcome { PENDING, PLAYED, IGNORED }

/** Discounted bandit stats for one arm: `plays` / `impressions` with per-day discount. */
data class ArmStats(val shelfId: String, val impressions: Double, val plays: Double) {
    val failures: Double get() = (impressions - plays).coerceAtLeast(0.0)
}

/** An impression with a resolved outcome, for ranker training. `label` 1 = played >= 30 s, 0 = ignored. */
class LabeledImpression(val shelfId: String, val trackKey: String, val features: FloatArray, val label: Float)

class ModelBlob(val name: String, val version: Int, val updatedAt: Long, val data: ByteArray)

interface SignalStore {
    /** Increments after every persisted play event or explicit signal. Use to trigger recompute every N events. */
    val eventRevision: StateFlow<Long>

    // --- writes -------------------------------------------------------------------------------------------

    /** Fire-and-forget; safe from the main thread. */
    fun recordPlayAsync(event: PlayEvent)

    /** Persists the event, updates aggregates, returns the classified outcome. */
    suspend fun recordPlay(event: PlayEvent): PlayOutcome

    suspend fun recordExplicit(trackKey: String, artistKey: String, signal: ExplicitSignal, atMs: Long = System.currentTimeMillis())

    suspend fun setFollowed(artistKey: String, followed: Boolean, atMs: Long = System.currentTimeMillis())

    // --- affinity and stats ------------------------------------------------------------------------------

    suspend fun trackAffinity(trackKey: String, nowMs: Long = System.currentTimeMillis()): Double
    suspend fun trackAffinities(trackKeys: Collection<String>, nowMs: Long = System.currentTimeMillis()): Map<String, Double>
    suspend fun artistAffinity(artistKey: String, nowMs: Long = System.currentTimeMillis()): Double
    suspend fun artistAffinities(artistKeys: Collection<String>, nowMs: Long = System.currentTimeMillis()): Map<String, Double>
    suspend fun topArtists(limit: Int, nowMs: Long = System.currentTimeMillis()): List<ScoredKey>
    suspend fun topTracks(limit: Int, nowMs: Long = System.currentTimeMillis()): List<ScoredKey>
    suspend fun trackStats(trackKey: String, nowMs: Long = System.currentTimeMillis()): SignalStats?
    suspend fun artistStats(artistKey: String, nowMs: Long = System.currentTimeMillis()): SignalStats?
    suspend fun skipRate(trackKey: String): Float
    suspend fun artistSkipRate(artistKey: String): Float

    /** Track keys liked, newest like first. */
    suspend fun likedTrackKeys(limit: Int): List<String>

    /** Track keys dismissed ("not interested") and still snoozed. */
    suspend fun snoozedTrackKeys(nowMs: Long = System.currentTimeMillis()): Set<String>

    // --- sessions and co-play ---------------------------------------------------------------------------

    suspend fun recentEvents(limit: Int): List<PlayEvent>

    /** Newest session first. */
    suspend fun recentSessions(limit: Int): List<ListeningSession>

    /** Pairs from sessions: positive plays within `window` positions, weight sum of 1/distance. */
    suspend fun coPlayPairs(window: Int = 3, maxEvents: Int = 3_000, minWeight: Float = 1f): List<CoPlayPair>

    // --- bandit / ranker labels --------------------------------------------------------------------------

    suspend fun recordImpressions(impressions: List<ShelfImpression>)

    /** Resolves the newest still-pending impression of (shelfId, trackKey). No-op if none. */
    suspend fun recordShelfOutcome(shelfId: String, trackKey: String, outcome: ShelfOutcome, atMs: Long = System.currentTimeMillis())

    /** Per-arm discounted counts (default discount 0.97 per day). Pending impressions older than 10 min count as ignored. */
    suspend fun shelfArmStats(nowMs: Long = System.currentTimeMillis(), dailyDiscount: Double = 0.97, lookbackDays: Int = 30): Map<String, ArmStats>

    suspend fun labeledImpressions(limit: Int): List<LabeledImpression>

    // --- model blobs (small, <= SignalConfig.maxModelBlobBytes) ----------------------------------------

    suspend fun saveModelBlob(name: String, version: Int, data: ByteArray): Boolean
    suspend fun loadModelBlob(name: String): ModelBlob?

    // --- maintenance ------------------------------------------------------------------------------------

    /** Drops raw events and impressions beyond retention, keeps aggregates. */
    suspend fun prune(nowMs: Long = System.currentTimeMillis())

    /** Deletes every signal row (events, aggregates, impressions, blobs). Used by Reset App. */
    suspend fun clearAll()
}
