package com.spotify.clone.core.signals

import com.spotify.clone.core.database.ArtistStatEntity
import com.spotify.clone.core.database.ImpressionArmRow
import com.spotify.clone.core.database.PlayEventEntity
import com.spotify.clone.core.database.TrackStatEntity
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Pure aggregation math over signal rows. No I/O, no clock, no Android: unit-testable on the JVM.
 * Scores are decayed lazily: on every update the stored value is decayed from `scoreAt` to `atMs`, then the reward is added.
 */
object SignalAggregator {

    /** Share of an explicit track reward that also flows to the artist. */
    const val ARTIST_EXPLICIT_SHARE = 0.5

    /** Pending impressions younger than this are not counted for bandit arms. */
    const val PENDING_GRACE_MS = 10L * 60_000L

    // --- track / artist stats -------------------------------------------------------------------------

    fun applyPlay(
        stat: TrackStatEntity?,
        trackKey: String,
        event: PlayEvent,
        outcome: PlayOutcome,
        atMs: Long,
        config: SignalConfig = SignalConfig()
    ): TrackStatEntity {
        val s = stat ?: emptyTrack(trackKey)
        val (score, explicit) = decayBoth(s.score, s.explicitScore, s.scoreAt, atMs, config)
        val counted = outcome != PlayOutcome.IGNORED
        return s.copy(
            plays = s.plays + if (counted) 1 else 0,
            completes = s.completes + if (completed(event)) 1 else 0,
            skips = s.skips + if (outcome == PlayOutcome.SKIP_EARLY) 1 else 0,
            repeats = s.repeats + if (outcome == PlayOutcome.REPEAT) 1 else 0,
            totalListenedMs = s.totalListenedMs + event.listenedMs.coerceAtLeast(0L),
            firstPlayedAt = if (s.firstPlayedAt == 0L) event.startedAt else minOf(s.firstPlayedAt, event.startedAt),
            lastPlayedAt = maxOf(s.lastPlayedAt, event.startedAt),
            score = score + outcome.reward,
            explicitScore = explicit,
            scoreAt = maxOf(s.scoreAt, atMs)
        )
    }

    fun applyPlay(
        stat: ArtistStatEntity?,
        artistKey: String,
        event: PlayEvent,
        outcome: PlayOutcome,
        atMs: Long,
        config: SignalConfig = SignalConfig()
    ): ArtistStatEntity {
        val s = stat ?: emptyArtist(artistKey)
        val (score, explicit) = decayBoth(s.score, s.explicitScore, s.scoreAt, atMs, config)
        val counted = outcome != PlayOutcome.IGNORED
        return s.copy(
            plays = s.plays + if (counted) 1 else 0,
            completes = s.completes + if (completed(event)) 1 else 0,
            skips = s.skips + if (outcome == PlayOutcome.SKIP_EARLY) 1 else 0,
            repeats = s.repeats + if (outcome == PlayOutcome.REPEAT) 1 else 0,
            totalListenedMs = s.totalListenedMs + event.listenedMs.coerceAtLeast(0L),
            firstPlayedAt = if (s.firstPlayedAt == 0L) event.startedAt else minOf(s.firstPlayedAt, event.startedAt),
            lastPlayedAt = maxOf(s.lastPlayedAt, event.startedAt),
            score = score + outcome.reward,
            explicitScore = explicit,
            scoreAt = maxOf(s.scoreAt, atMs)
        )
    }

    fun applyExplicit(
        stat: TrackStatEntity?,
        trackKey: String,
        signal: ExplicitSignal,
        atMs: Long,
        config: SignalConfig = SignalConfig()
    ): TrackStatEntity {
        val s = stat ?: emptyTrack(trackKey)
        if (signal == ExplicitSignal.LIKE && s.likedAt > 0L) return s
        if (signal == ExplicitSignal.UNLIKE && s.likedAt <= 0L) return s
        val (score0, explicit0) = decayBoth(s.score, s.explicitScore, s.scoreAt, atMs, config)
        val score = if (signal.longTerm) score0 else score0 + signal.reward
        val rawExplicit = if (signal.longTerm) explicit0 + signal.reward else explicit0
        val explicit = if (signal == ExplicitSignal.UNLIKE && explicit0 >= 0.0) rawExplicit.coerceAtLeast(0.0) else rawExplicit
        return s.copy(
            likedAt = when (signal) {
                ExplicitSignal.LIKE -> atMs.coerceAtLeast(1L)
                ExplicitSignal.UNLIKE -> 0L
                else -> s.likedAt
            },
            snoozedUntil = if (signal == ExplicitSignal.DISMISS) atMs + config.dismissSnoozeDays * TimeDecay.DAY_MS else s.snoozedUntil,
            score = score,
            explicitScore = explicit,
            scoreAt = maxOf(s.scoreAt, atMs)
        )
    }

    fun applyExplicit(
        stat: ArtistStatEntity?,
        artistKey: String,
        signal: ExplicitSignal,
        atMs: Long,
        config: SignalConfig = SignalConfig()
    ): ArtistStatEntity {
        val s = stat ?: emptyArtist(artistKey)
        val (score0, explicit0) = decayBoth(s.score, s.explicitScore, s.scoreAt, atMs, config)
        val reward = signal.reward * ARTIST_EXPLICIT_SHARE
        val rawExplicit = if (signal.longTerm) explicit0 + reward else explicit0
        val explicit = if (signal == ExplicitSignal.UNLIKE && explicit0 >= 0.0) rawExplicit.coerceAtLeast(0.0) else rawExplicit
        return s.copy(
            score = if (signal.longTerm) score0 else score0 + reward,
            explicitScore = explicit,
            scoreAt = maxOf(s.scoreAt, atMs)
        )
    }

    fun applyFollow(stat: ArtistStatEntity?, artistKey: String, followed: Boolean, atMs: Long): ArtistStatEntity {
        val s = stat ?: emptyArtist(artistKey)
        return s.copy(followedAt = if (followed) (if (s.followedAt > 0L) s.followedAt else atMs) else 0L)
    }

    fun affinity(stat: TrackStatEntity?, nowMs: Long, config: SignalConfig = SignalConfig()): Double =
        if (stat == null) 0.0 else affinity(stat.score, stat.explicitScore, stat.scoreAt, nowMs, config)

    fun affinity(stat: ArtistStatEntity?, nowMs: Long, config: SignalConfig = SignalConfig()): Double =
        if (stat == null) 0.0 else affinity(stat.score, stat.explicitScore, stat.scoreAt, nowMs, config)

    fun affinity(score: Double, explicitScore: Double, scoreAt: Long, nowMs: Long, config: SignalConfig = SignalConfig()): Double {
        val (s, e) = decayBoth(score, explicitScore, scoreAt, nowMs, config)
        return s + e
    }

    fun toStats(stat: TrackStatEntity, nowMs: Long, config: SignalConfig = SignalConfig()) = SignalStats(
        key = stat.trackKey, plays = stat.plays, completes = stat.completes, skips = stat.skips,
        repeats = stat.repeats, totalListenedMs = stat.totalListenedMs, firstPlayedAt = stat.firstPlayedAt,
        lastPlayedAt = stat.lastPlayedAt, likedAt = stat.likedAt, affinity = affinity(stat, nowMs, config)
    )

    fun toStats(stat: ArtistStatEntity, nowMs: Long, config: SignalConfig = SignalConfig()) = SignalStats(
        key = stat.artistKey, plays = stat.plays, completes = stat.completes, skips = stat.skips,
        repeats = stat.repeats, totalListenedMs = stat.totalListenedMs, firstPlayedAt = stat.firstPlayedAt,
        lastPlayedAt = stat.lastPlayedAt, likedAt = 0L, affinity = affinity(stat, nowMs, config)
    )

    // --- sessions and co-play ---------------------------------------------------------------------------

    /**
     * Groups rows into sessions. `eventsNewestFirst` as returned by `PlayEventDao.recent`. Output newest session
     * first, tracks inside a session in play order.
     */
    fun sessions(eventsNewestFirst: List<PlayEventEntity>): List<ListeningSession> {
        if (eventsNewestFirst.isEmpty()) return emptyList()
        val out = ArrayList<ListeningSession>()
        var bucket = ArrayList<PlayEventEntity>()
        fun flush() {
            if (bucket.isEmpty()) return
            val chronological = bucket.asReversed()
            val skipped = chronological.filter { SignalCodec.outcomeOf(it) == PlayOutcome.SKIP_EARLY }.map { it.trackKey }.toSet()
            out += ListeningSession(
                sessionId = chronological.first().sessionId,
                startedAt = chronological.first().startedAt,
                endedAt = chronological.maxOf { it.startedAt + it.listenedMs },
                trackKeys = chronological.map { it.trackKey },
                skippedKeys = skipped
            )
            bucket = ArrayList()
        }
        for (row in eventsNewestFirst) {
            if (bucket.isNotEmpty() && bucket.first().sessionId != row.sessionId) flush()
            bucket.add(row)
        }
        flush()
        return out
    }

    /**
     * Item-item co-play weights from sessions. Only plays with reward >= 0.5 (GOOD, COMPLETE, REPEAT) count.
     * Within a session, positives at positions i < j with j - i <= `window` add `1 / (j - i)` to the pair.
     */
    fun coPlayPairs(eventsNewestFirst: List<PlayEventEntity>, window: Int, minWeight: Float): List<CoPlayPair> {
        if (window < 1) return emptyList()
        val weights = HashMap<Pair<String, String>, Float>()
        for (session in groupBySession(eventsNewestFirst)) {
            val positives = session.filter { it.reward >= 0.5f }.map { it.trackKey }
            for (j in positives.indices) {
                for (i in maxOf(0, j - window) until j) {
                    val a = positives[i]
                    val b = positives[j]
                    if (a == b) continue
                    val key = if (a < b) a to b else b to a
                    weights[key] = (weights[key] ?: 0f) + 1f / (j - i)
                }
            }
        }
        return weights.entries
            .filter { it.value >= minWeight }
            .map { CoPlayPair(it.key.first, it.key.second, it.value) }
            .sortedWith(compareByDescending<CoPlayPair> { it.weight }.thenBy { it.a }.thenBy { it.b })
    }

    private fun groupBySession(eventsNewestFirst: List<PlayEventEntity>): List<List<PlayEventEntity>> {
        val out = ArrayList<List<PlayEventEntity>>()
        var bucket = ArrayList<PlayEventEntity>()
        for (row in eventsNewestFirst) {
            if (bucket.isNotEmpty() && bucket.first().sessionId != row.sessionId) {
                out += bucket.asReversed().toList()
                bucket = ArrayList()
            }
            bucket.add(row)
        }
        if (bucket.isNotEmpty()) out += bucket.asReversed().toList()
        return out
    }

    // --- bandit arms -------------------------------------------------------------------------------------

    /**
     * Discounted impression/play counts per arm. A row is weighted `dailyDiscount^ageDays`. Pending rows younger
     * than [PENDING_GRACE_MS] are skipped, older pending rows count as ignored.
     */
    fun armStats(rows: List<ImpressionArmRow>, nowMs: Long, dailyDiscount: Double): Map<String, ArmStats> {
        val imp = HashMap<String, Double>()
        val plays = HashMap<String, Double>()
        for (row in rows) {
            val pending = row.outcome == 0
            if (pending && nowMs - row.shownAt < PENDING_GRACE_MS) continue
            val ageDays = ((nowMs - row.shownAt).coerceAtLeast(0L)).toDouble() / TimeDecay.DAY_MS
            val w = dailyDiscount.pow(ageDays)
            imp[row.shelfId] = (imp[row.shelfId] ?: 0.0) + w
            if (row.outcome == 1) plays[row.shelfId] = (plays[row.shelfId] ?: 0.0) + w
        }
        return imp.mapValues { (id, n) -> ArmStats(id, n, plays[id] ?: 0.0) }
    }

    // --- internals ---------------------------------------------------------------------------------------

    private fun completed(event: PlayEvent): Boolean =
        RewardClassifier.isCompletion(event.listenedMs, event.durationMs, event.endReason)

    private fun decayBoth(score: Double, explicit: Double, at: Long, nowMs: Long, config: SignalConfig): Pair<Double, Double> =
        TimeDecay.decayed(score, at, nowMs, config.playHalfLifeDays) to
            TimeDecay.decayed(explicit, at, nowMs, config.explicitHalfLifeDays)

    private fun emptyTrack(key: String) = TrackStatEntity(key, 0, 0, 0, 0, 0L, 0L, 0L, 0L, 0.0, 0.0, 0L, 0L)
    private fun emptyArtist(key: String) = ArtistStatEntity(key, 0, 0, 0, 0, 0L, 0L, 0L, 0L, 0.0, 0.0, 0L)
}

/** Lazy exponential decay: `v' = v * 0.5^((now - at) / halfLife)`. Pure functions, no clock access. */
object TimeDecay {
    const val DAY_MS: Long = 86_400_000L
    const val DEFAULT_PLAY_HALF_LIFE_DAYS = 21.0
    const val DEFAULT_EXPLICIT_HALF_LIFE_DAYS = 120.0

    /** Multiplier in (0, 1]. Non-positive elapsed time (clock skew) yields 1.0. */
    fun factor(elapsedMs: Long, halfLifeDays: Double): Double {
        if (elapsedMs <= 0L || halfLifeDays <= 0.0) return 1.0
        return 0.5.pow(elapsedMs.toDouble() / (halfLifeDays * DAY_MS))
    }

    fun decayed(value: Double, atMs: Long, nowMs: Long, halfLifeDays: Double): Double =
        if (value == 0.0 || atMs <= 0L) value else value * factor(nowMs - atMs, halfLifeDays)

    /** Decay `value` to `nowMs`, then add `reward`. */
    fun update(value: Double, atMs: Long, nowMs: Long, halfLifeDays: Double, reward: Double): Double =
        decayed(value, atMs, nowMs, halfLifeDays) + reward

    /** Implicit-feedback confidence (Hu, Koren, Volinsky 2008): `1 + alpha * max(r, 0)`. */
    fun confidence(reward: Double, alpha: Double = 20.0): Double = 1.0 + alpha * max(reward, 0.0)

    /** Bounded squash into (-1, 1); `scale` is the raw value that maps to about 0.76. */
    fun squash(raw: Double, scale: Double = 3.0): Double = tanh(raw / scale)
}

/** Mapping between the public [PlayEvent] and its Room row, plus the float-blob codec used by impressions. */
internal object SignalCodec {

    fun toEntity(
        event: PlayEvent,
        outcome: PlayOutcome,
        sessionId: String,
        zone: ZoneId = ZoneId.systemDefault()
    ): PlayEventEntity {
        val local = Instant.ofEpochMilli(event.startedAt).atZone(zone)
        return PlayEventEntity(
            trackKey = event.trackKey,
            trackId = event.trackId,
            artistKey = event.artistKey,
            albumKey = event.albumKey,
            genre = event.genre,
            language = event.language,
            startedAt = event.startedAt,
            listenedMs = event.listenedMs.coerceAtLeast(0L),
            durationMs = event.durationMs.coerceAtLeast(0L),
            startReason = event.source.name,
            endReason = event.endReason.name,
            outcome = outcome.name,
            reward = outcome.reward,
            contextType = event.contextType,
            contextId = event.contextId,
            hourBucket = local.hour,
            dow = local.dayOfWeek.value,
            sessionId = sessionId,
            queuePosition = event.queuePosition,
            wasShuffled = event.wasShuffled
        )
    }

    fun toEvent(row: PlayEventEntity): PlayEvent = PlayEvent(
        trackKey = row.trackKey,
        artistKey = row.artistKey,
        startedAt = row.startedAt,
        listenedMs = row.listenedMs,
        durationMs = row.durationMs,
        endReason = enumOrDefault(row.endReason, EndReason.REPLACED),
        trackId = row.trackId,
        albumKey = row.albumKey,
        genre = row.genre,
        language = row.language,
        contextType = row.contextType,
        contextId = row.contextId,
        source = enumOrDefault(row.startReason, PlaySource.UNKNOWN),
        queuePosition = row.queuePosition,
        wasShuffled = row.wasShuffled,
        sessionId = row.sessionId,
        repeat = row.outcome == PlayOutcome.REPEAT.name
    )

    fun outcomeOf(row: PlayEventEntity): PlayOutcome = enumOrDefault(row.outcome, PlayOutcome.IGNORED)

    inline fun <reified E : Enum<E>> enumOrDefault(name: String, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    fun packFloats(values: FloatArray?): ByteArray? {
        if (values == null) return null
        val buf = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { buf.putFloat(it) }
        return buf.array()
    }

    fun unpackFloats(bytes: ByteArray?): FloatArray? {
        if (bytes == null || bytes.size % 4 != 0) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { buf.getFloat() }
    }
}
