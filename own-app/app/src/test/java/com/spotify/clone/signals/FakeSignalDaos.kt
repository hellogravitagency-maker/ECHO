package com.spotify.clone.signals

import com.spotify.clone.core.database.ArtistStatDao
import com.spotify.clone.core.database.ArtistStatEntity
import com.spotify.clone.core.database.ImpressionArmRow
import com.spotify.clone.core.database.ImpressionDao
import com.spotify.clone.core.database.ImpressionEntity
import com.spotify.clone.core.database.ModelBlobDao
import com.spotify.clone.core.database.ModelBlobEntity
import com.spotify.clone.core.database.PlayEventDao
import com.spotify.clone.core.database.PlayEventEntity
import com.spotify.clone.core.database.TrackStatDao
import com.spotify.clone.core.database.TrackStatEntity
import com.spotify.clone.core.signals.SignalDaos
import com.spotify.clone.core.signals.SignalTransactor

/** In-memory DAOs mirroring the SQL semantics of the Room DAOs, for JVM tests. */
class FakePlayEventDao : PlayEventDao {
    val rows = ArrayList<PlayEventEntity>()
    private var nextId = 1L

    private fun sorted() = rows.sortedWith(compareByDescending<PlayEventEntity> { it.startedAt }.thenByDescending { it.id })

    override suspend fun insert(event: PlayEventEntity): Long {
        val id = nextId++
        rows += event.copy(id = id)
        return id
    }

    override suspend fun insertAll(events: List<PlayEventEntity>) { events.forEach { insert(it) } }
    override suspend fun recent(limit: Int) = sorted().take(limit)
    override suspend fun since(sinceMs: Long) = sorted().filter { it.startedAt >= sinceMs }
    override suspend fun last() = sorted().firstOrNull()
    override suspend fun lastForTrack(trackKey: String) = sorted().firstOrNull { it.trackKey == trackKey }
    override suspend fun count() = rows.size
    override suspend fun deleteBefore(cutoffMs: Long) { rows.removeAll { it.startedAt < cutoffMs } }
    override suspend fun trimToNewest(keep: Int) {
        val keepIds = sorted().take(keep).map { it.id }.toSet()
        rows.removeAll { it.id !in keepIds }
    }
    override suspend fun clear() { rows.clear() }
}

class FakeTrackStatDao : TrackStatDao {
    val rows = LinkedHashMap<String, TrackStatEntity>()
    override suspend fun get(trackKey: String) = rows[trackKey]
    override suspend fun getMany(trackKeys: List<String>) = trackKeys.mapNotNull { rows[it] }
    override suspend fun upsert(stat: TrackStatEntity) { rows[stat.trackKey] = stat }
    override suspend fun upsertAll(stats: List<TrackStatEntity>) { stats.forEach { upsert(it) } }
    override suspend fun topByStoredScore(limit: Int) =
        rows.values.sortedByDescending { it.score + it.explicitScore }.take(limit)
    override suspend fun liked(limit: Int) = rows.values.filter { it.likedAt > 0 }.sortedByDescending { it.likedAt }.take(limit)
    override suspend fun snoozedKeys(nowMs: Long) = rows.values.filter { it.snoozedUntil > nowMs }.map { it.trackKey }
    override suspend fun newest(limit: Int) = rows.values.sortedByDescending { it.scoreAt }.take(limit)
    override suspend fun count() = rows.size
    override suspend fun getAll() = rows.values.toList()
    override suspend fun deleteStale(cutoffMs: Long, nowMs: Long) {
        rows.values.removeAll { it.scoreAt < cutoffMs && it.likedAt == 0L && it.snoozedUntil < nowMs }
    }
    override suspend fun clear() { rows.clear() }
}

class FakeArtistStatDao : ArtistStatDao {
    val rows = LinkedHashMap<String, ArtistStatEntity>()
    override suspend fun get(artistKey: String) = rows[artistKey]
    override suspend fun getMany(artistKeys: List<String>) = artistKeys.mapNotNull { rows[it] }
    override suspend fun upsert(stat: ArtistStatEntity) { rows[stat.artistKey] = stat }
    override suspend fun upsertAll(stats: List<ArtistStatEntity>) { stats.forEach { upsert(it) } }
    override suspend fun topByStoredScore(limit: Int) =
        rows.values.sortedByDescending { it.score + it.explicitScore }.take(limit)
    override suspend fun newest(limit: Int) = rows.values.sortedByDescending { it.scoreAt }.take(limit)
    override suspend fun deleteStale(cutoffMs: Long) { rows.values.removeAll { it.scoreAt < cutoffMs && it.followedAt == 0L } }
    override suspend fun clear() { rows.clear() }
}

class FakeImpressionDao : ImpressionDao {
    val rows = ArrayList<ImpressionEntity>()
    private var nextId = 1L

    override suspend fun insertAll(impressions: List<ImpressionEntity>) {
        impressions.forEach { rows += it.copy(id = nextId++) }
    }

    override suspend fun resolveLatestPending(shelfId: String, trackKey: String, outcome: Int, atMs: Long): Int {
        val target = rows.filter { it.shelfId == shelfId && it.trackKey == trackKey && it.outcome == 0 }
            .maxWithOrNull(compareBy<ImpressionEntity> { it.shownAt }.thenBy { it.id }) ?: return 0
        rows[rows.indexOf(target)] = target.copy(outcome = outcome, outcomeAt = atMs)
        return 1
    }

    override suspend fun armRowsSince(sinceMs: Long) =
        rows.filter { it.shownAt >= sinceMs }.map { ImpressionArmRow(it.shelfId, it.shownAt, it.outcome) }

    override suspend fun labeled(limit: Int) =
        rows.filter { it.outcome != 0 && it.features != null }
            .sortedWith(compareByDescending<ImpressionEntity> { it.shownAt }.thenByDescending { it.id }).take(limit)

    override suspend fun deleteBefore(cutoffMs: Long) { rows.removeAll { it.shownAt < cutoffMs } }
    override suspend fun trimToNewest(keep: Int) {
        val keepIds = rows.sortedWith(compareByDescending<ImpressionEntity> { it.shownAt }.thenByDescending { it.id })
            .take(keep).map { it.id }.toSet()
        rows.removeAll { it.id !in keepIds }
    }
    override suspend fun clear() { rows.clear() }
}

class FakeModelBlobDao : ModelBlobDao {
    val rows = LinkedHashMap<String, ModelBlobEntity>()
    override suspend fun get(name: String) = rows[name]
    override suspend fun getAll() = rows.values.toList()
    override suspend fun upsert(blob: ModelBlobEntity) { rows[blob.name] = blob }
    override suspend fun delete(name: String) { rows.remove(name) }
    override suspend fun clear() { rows.clear() }
}

class FakeSignalDb {
    val events = FakePlayEventDao()
    val tracks = FakeTrackStatDao()
    val artists = FakeArtistStatDao()
    val impressions = FakeImpressionDao()
    val blobs = FakeModelBlobDao()

    val daos = SignalDaos(events, tracks, artists, impressions, blobs)

    val transactor = object : SignalTransactor {
        override suspend fun <T> inTransaction(block: suspend () -> T): T = block()
    }
}
