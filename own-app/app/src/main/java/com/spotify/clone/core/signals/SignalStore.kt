package com.spotify.clone.core.signals

import androidx.room.withTransaction
import com.spotify.clone.core.database.AppDatabase
import com.spotify.clone.core.database.ArtistStatDao
import com.spotify.clone.core.database.ImpressionDao
import com.spotify.clone.core.database.ImpressionEntity
import com.spotify.clone.core.database.ModelBlobDao
import com.spotify.clone.core.database.ModelBlobEntity
import com.spotify.clone.core.database.PlayEventDao
import com.spotify.clone.core.database.TrackStatDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** The DAOs [RoomSignalStore] needs. Interfaces, so tests can pass in-memory fakes. */
class SignalDaos(
    val events: PlayEventDao,
    val tracks: TrackStatDao,
    val artists: ArtistStatDao,
    val impressions: ImpressionDao,
    val blobs: ModelBlobDao
) {
    companion object {
        fun of(db: AppDatabase) = SignalDaos(
            db.playEventDao(), db.trackStatDao(), db.artistStatDao(), db.impressionDao(), db.modelBlobDao()
        )
    }
}

/** Runs a block atomically. Room-backed in production, pass-through in tests. */
interface SignalTransactor {
    suspend fun <T> inTransaction(block: suspend () -> T): T
}

private class RoomTransactor(private val db: AppDatabase) : SignalTransactor {
    override suspend fun <T> inTransaction(block: suspend () -> T): T = db.withTransaction { block() }
}

/**
 * Room-backed [SignalStore]. Writes are serialised (single consumer + mutex) so session assignment and repeat
 * detection see events in order; reads never take the mutex. Everything runs on `ioDispatcher`.
 */
class RoomSignalStore(
    private val daos: SignalDaos,
    private val transactor: SignalTransactor,
    private val config: SignalConfig = SignalConfig(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher)
) : SignalStore {

    constructor(database: AppDatabase, config: SignalConfig = SignalConfig()) :
        this(SignalDaos.of(database), RoomTransactor(database), config)

    private val writeMutex = Mutex()
    private val queue = Channel<PlayEvent>(Channel.UNLIMITED)
    private val revision = MutableStateFlow(0L)
    override val eventRevision: StateFlow<Long> = revision

    // Session state, guarded by writeMutex.
    private var stateLoaded = false
    private var currentSessionId = ""
    private var currentSessionEnd = 0L
    private var writesSincePrune = 0

    init {
        scope.launch {
            for (event in queue) {
                try {
                    recordPlay(event)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A bad row must never kill the consumer; the event is dropped.
                }
            }
        }
    }

    // --- writes -------------------------------------------------------------------------------------------

    override fun recordPlayAsync(event: PlayEvent) {
        queue.trySend(event)
    }

    override suspend fun recordPlay(event: PlayEvent): PlayOutcome = withContext(ioDispatcher) {
        writeMutex.withLock {
            loadSessionStateLocked()
            val sessionId = resolveSessionLocked(event)
            val last = daos.events.last()
            val autoRepeat = last != null &&
                event.trackKey.isNotBlank() &&
                last.trackKey == event.trackKey &&
                last.sessionId == sessionId &&
                SignalCodec.outcomeOf(last).let { it == PlayOutcome.COMPLETE || it == PlayOutcome.REPEAT }
            val effective = if (autoRepeat && !event.repeat) event.copy(repeat = true) else event
            val outcome = RewardClassifier.classify(effective)
            val now = clock()
            val atMs = maxOf(now, effective.startedAt)

            transactor.inTransaction {
                daos.events.insert(SignalCodec.toEntity(effective, outcome, sessionId, zone))
                if (effective.trackKey.isNotBlank()) {
                    daos.tracks.upsert(
                        SignalAggregator.applyPlay(daos.tracks.get(effective.trackKey), effective.trackKey, effective, outcome, atMs, config)
                    )
                }
                if (effective.artistKey.isNotBlank()) {
                    daos.artists.upsert(
                        SignalAggregator.applyPlay(daos.artists.get(effective.artistKey), effective.artistKey, effective, outcome, atMs, config)
                    )
                }
            }
            currentSessionEnd = maxOf(currentSessionEnd, effective.startedAt + effective.listenedMs.coerceAtLeast(0L))
            afterWriteLocked(now)
            outcome
        }
    }

    override suspend fun recordExplicit(trackKey: String, artistKey: String, signal: ExplicitSignal, atMs: Long) {
        withContext(ioDispatcher) {
            writeMutex.withLock {
                transactor.inTransaction {
                    if (trackKey.isNotBlank()) {
                        val existingTrack = daos.tracks.get(trackKey)
                        val isNoOp = (signal == ExplicitSignal.LIKE && (existingTrack?.likedAt ?: 0L) > 0L) ||
                            (signal == ExplicitSignal.UNLIKE && (existingTrack?.likedAt ?: 0L) <= 0L)
                        if (!isNoOp) {
                            daos.tracks.upsert(SignalAggregator.applyExplicit(existingTrack, trackKey, signal, atMs, config))
                            if (artistKey.isNotBlank()) {
                                daos.artists.upsert(SignalAggregator.applyExplicit(daos.artists.get(artistKey), artistKey, signal, atMs, config))
                            }
                        }
                    } else if (artistKey.isNotBlank()) {
                        daos.artists.upsert(SignalAggregator.applyExplicit(daos.artists.get(artistKey), artistKey, signal, atMs, config))
                    }
                }
                afterWriteLocked(clock())
            }
        }
    }

    override suspend fun setFollowed(artistKey: String, followed: Boolean, atMs: Long) {
        if (artistKey.isBlank()) return
        withContext(ioDispatcher) {
            writeMutex.withLock {
                daos.artists.upsert(SignalAggregator.applyFollow(daos.artists.get(artistKey), artistKey, followed, atMs))
                revision.value = revision.value + 1
            }
        }
    }

    // --- affinity and stats ------------------------------------------------------------------------------

    override suspend fun trackAffinity(trackKey: String, nowMs: Long): Double = withContext(ioDispatcher) {
        SignalAggregator.affinity(daos.tracks.get(trackKey), nowMs, config)
    }

    override suspend fun trackAffinities(trackKeys: Collection<String>, nowMs: Long): Map<String, Double> =
        withContext(ioDispatcher) {
            val out = HashMap<String, Double>()
            trackKeys.distinct().chunked(SQL_CHUNK).forEach { chunk ->
                daos.tracks.getMany(chunk).forEach { out[it.trackKey] = SignalAggregator.affinity(it, nowMs, config) }
            }
            out
        }

    override suspend fun artistAffinity(artistKey: String, nowMs: Long): Double = withContext(ioDispatcher) {
        SignalAggregator.affinity(daos.artists.get(artistKey), nowMs, config)
    }

    override suspend fun artistAffinities(artistKeys: Collection<String>, nowMs: Long): Map<String, Double> =
        withContext(ioDispatcher) {
            val out = HashMap<String, Double>()
            artistKeys.distinct().chunked(SQL_CHUNK).forEach { chunk ->
                daos.artists.getMany(chunk).forEach { out[it.artistKey] = SignalAggregator.affinity(it, nowMs, config) }
            }
            out
        }

    /** Candidate rows are pre-selected by stored (undecayed) score, then re-ranked by decayed affinity. */
    override suspend fun topArtists(limit: Int, nowMs: Long): List<ScoredKey> = withContext(ioDispatcher) {
        daos.artists.topByStoredScore(maxOf(limit * 4, 200))
            .map { ScoredKey(it.artistKey, SignalAggregator.affinity(it, nowMs, config)) }
            .sortedByDescending { it.score }
            .take(limit)
    }

    override suspend fun topTracks(limit: Int, nowMs: Long): List<ScoredKey> = withContext(ioDispatcher) {
        daos.tracks.topByStoredScore(maxOf(limit * 4, 200))
            .map { ScoredKey(it.trackKey, SignalAggregator.affinity(it, nowMs, config)) }
            .sortedByDescending { it.score }
            .take(limit)
    }

    override suspend fun trackStats(trackKey: String, nowMs: Long): SignalStats? = withContext(ioDispatcher) {
        daos.tracks.get(trackKey)?.let { SignalAggregator.toStats(it, nowMs, config) }
    }

    override suspend fun artistStats(artistKey: String, nowMs: Long): SignalStats? = withContext(ioDispatcher) {
        daos.artists.get(artistKey)?.let { SignalAggregator.toStats(it, nowMs, config) }
    }

    override suspend fun skipRate(trackKey: String): Float = trackStats(trackKey, clock())?.skipRate ?: 0f

    override suspend fun artistSkipRate(artistKey: String): Float = artistStats(artistKey, clock())?.skipRate ?: 0f

    override suspend fun likedTrackKeys(limit: Int): List<String> = withContext(ioDispatcher) {
        daos.tracks.liked(limit).map { it.trackKey }
    }

    override suspend fun snoozedTrackKeys(nowMs: Long): Set<String> = withContext(ioDispatcher) {
        daos.tracks.snoozedKeys(nowMs).toSet()
    }

    // --- sessions and co-play ---------------------------------------------------------------------------

    override suspend fun recentEvents(limit: Int): List<PlayEvent> = withContext(ioDispatcher) {
        daos.events.recent(limit).map(SignalCodec::toEvent)
    }

    override suspend fun recentSessions(limit: Int): List<ListeningSession> = withContext(ioDispatcher) {
        SignalAggregator.sessions(daos.events.recent(SESSION_SCAN_EVENTS)).take(limit)
    }

    override suspend fun coPlayPairs(window: Int, maxEvents: Int, minWeight: Float): List<CoPlayPair> =
        withContext(ioDispatcher) {
            SignalAggregator.coPlayPairs(daos.events.recent(maxEvents), window, minWeight)
        }

    // --- bandit / ranker labels --------------------------------------------------------------------------

    override suspend fun recordImpressions(impressions: List<ShelfImpression>) {
        if (impressions.isEmpty()) return
        withContext(ioDispatcher) {
            val rows = impressions.map {
                ImpressionEntity(
                    shelfId = it.shelfId, trackKey = it.trackKey, shownAt = it.shownAt, position = it.position,
                    features = SignalCodec.packFloats(it.features), outcome = 0, outcomeAt = 0L
                )
            }
            daos.impressions.insertAll(rows)
        }
    }

    override suspend fun recordShelfOutcome(shelfId: String, trackKey: String, outcome: ShelfOutcome, atMs: Long) {
        val code = when (outcome) {
            ShelfOutcome.PENDING -> return
            ShelfOutcome.PLAYED -> 1
            ShelfOutcome.IGNORED -> 2
        }
        withContext(ioDispatcher) { daos.impressions.resolveLatestPending(shelfId, trackKey, code, atMs) }
    }

    override suspend fun shelfArmStats(nowMs: Long, dailyDiscount: Double, lookbackDays: Int): Map<String, ArmStats> =
        withContext(ioDispatcher) {
            val since = nowMs - lookbackDays * TimeDecay.DAY_MS
            SignalAggregator.armStats(daos.impressions.armRowsSince(since), nowMs, dailyDiscount)
        }

    override suspend fun labeledImpressions(limit: Int): List<LabeledImpression> = withContext(ioDispatcher) {
        daos.impressions.labeled(limit).mapNotNull { row ->
            val f = SignalCodec.unpackFloats(row.features) ?: return@mapNotNull null
            LabeledImpression(row.shelfId, row.trackKey, f, if (row.outcome == 1) 1f else 0f)
        }
    }

    // --- model blobs -------------------------------------------------------------------------------------

    override suspend fun saveModelBlob(name: String, version: Int, data: ByteArray): Boolean {
        if (name.isBlank() || data.size > config.maxModelBlobBytes) return false
        withContext(ioDispatcher) { daos.blobs.upsert(ModelBlobEntity(name, version, clock(), data)) }
        return true
    }

    override suspend fun loadModelBlob(name: String): ModelBlob? = withContext(ioDispatcher) {
        daos.blobs.get(name)?.let { ModelBlob(it.name, it.version, it.updatedAt, it.data) }
    }

    // --- maintenance ------------------------------------------------------------------------------------

    override suspend fun prune(nowMs: Long) {
        withContext(ioDispatcher) { writeMutex.withLock { pruneLocked(nowMs) } }
    }

    override suspend fun clearAll() {
        withContext(ioDispatcher) {
            writeMutex.withLock {
                transactor.inTransaction {
                    daos.events.clear()
                    daos.tracks.clear()
                    daos.artists.clear()
                    daos.impressions.clear()
                    daos.blobs.clear()
                }
                stateLoaded = true
                currentSessionId = ""
                currentSessionEnd = 0L
                writesSincePrune = 0
                revision.value = revision.value + 1
            }
        }
    }

    // --- internals ---------------------------------------------------------------------------------------

    private suspend fun loadSessionStateLocked() {
        if (stateLoaded) return
        daos.events.last()?.let {
            currentSessionId = it.sessionId
            currentSessionEnd = it.startedAt + it.listenedMs
        }
        stateLoaded = true
    }

    private fun resolveSessionLocked(event: PlayEvent): String {
        val id = when {
            event.sessionId.isNotBlank() -> event.sessionId
            currentSessionId.isNotBlank() && (event.startedAt - currentSessionEnd) in 0L..config.sessionGapMs -> currentSessionId
            else -> "s" + event.startedAt.toString(36)
        }
        if (id != currentSessionId) currentSessionEnd = 0L
        currentSessionId = id
        return id
    }

    private suspend fun afterWriteLocked(now: Long) {
        revision.value = revision.value + 1
        if (++writesSincePrune >= PRUNE_EVERY_WRITES) pruneLocked(now)
    }

    private suspend fun pruneLocked(nowMs: Long) {
        writesSincePrune = 0
        transactor.inTransaction {
            daos.events.deleteBefore(nowMs - config.eventRetentionDays * TimeDecay.DAY_MS)
            daos.events.trimToNewest(config.maxEvents)
            daos.impressions.deleteBefore(nowMs - config.impressionRetentionDays * TimeDecay.DAY_MS)
            daos.impressions.trimToNewest(config.maxImpressions)
            val staleCutoff = nowMs - STALE_STAT_DAYS * TimeDecay.DAY_MS
            daos.tracks.deleteStale(staleCutoff, nowMs)
            daos.artists.deleteStale(staleCutoff)
        }
    }

    private companion object {
        const val SQL_CHUNK = 500
        const val SESSION_SCAN_EVENTS = 2_000
        const val PRUNE_EVERY_WRITES = 200
        const val STALE_STAT_DAYS = 730L
    }
}

/** Process-wide singleton accessor (same pattern as `AppDatabase.getDatabase`). */
object SignalStoreProvider {
    @Volatile
    private var instance: SignalStore? = null

    fun get(context: android.content.Context): SignalStore =
        instance ?: synchronized(this) {
            instance ?: RoomSignalStore(AppDatabase.getDatabase(context)).also { instance = it }
        }

    /** For tests: install a fake or null to reset. */
    fun override(store: SignalStore?) {
        synchronized(this) { instance = store }
    }
}
