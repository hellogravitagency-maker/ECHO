package com.spotify.clone.core.social.scrobble

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.spotify.clone.core.data.SingletonHolder
import kotlinx.coroutines.flow.Flow

enum class ScrobbleServiceType(val id: String) {
    LAST_FM("lastfm"),
    LIBRE_FM("librefm"),
    LISTEN_BRAINZ("listenbrainz");

    companion object {
        fun fromId(id: String): ScrobbleServiceType =
            entries.firstOrNull { it.id == id } ?: LAST_FM
    }
}

@Entity(tableName = "offline_scrobbles")
data class OfflineScrobbleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val service: String,
    val trackId: String,
    val title: String,
    val artistName: String,
    val albumName: String,
    val durationMs: Long,
    val timestampSec: Long,
    val attemptCount: Int = 0,
    val lastAttemptMs: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Dao
interface OfflineScrobbleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(entity: OfflineScrobbleEntity): Long

    @Query("SELECT * FROM offline_scrobbles ORDER BY timestampSec ASC LIMIT :limit")
    suspend fun getPendingBatch(limit: Int = 50): List<OfflineScrobbleEntity>

    @Query("SELECT COUNT(*) FROM offline_scrobbles")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM offline_scrobbles")
    suspend fun getPendingCount(): Int

    @Query("DELETE FROM offline_scrobbles WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE offline_scrobbles SET attemptCount = attemptCount + 1, lastAttemptMs = :nowMs WHERE id = :id")
    suspend fun markAttemptFailed(id: Long, nowMs: Long = System.currentTimeMillis())

    @Query("DELETE FROM offline_scrobbles WHERE attemptCount >= :maxAttempts")
    suspend fun purgeExhausted(maxAttempts: Int): Int

    @Query("DELETE FROM offline_scrobbles")
    suspend fun clearAll()
}

@Database(
    entities = [OfflineScrobbleEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ScrobbleDatabase : RoomDatabase() {
    abstract fun offlineScrobbleDao(): OfflineScrobbleDao

    companion object {
        private val holder = SingletonHolder<ScrobbleDatabase>()

        fun getDatabase(context: Context): ScrobbleDatabase {
            val appContext = context.applicationContext
            return holder.get {
                Room.databaseBuilder(
                    appContext,
                    ScrobbleDatabase::class.java,
                    "echo_scrobble_queue.db"
                ).build()
            }
        }
    }
}

/**
 * Facade over the Room-backed offline scrobble queue.
 */
class OfflineScrobbleQueue(context: Context) {
    private val dao = ScrobbleDatabase.getDatabase(context).offlineScrobbleDao()

    val pendingCount: Flow<Int> = dao.observePendingCount()

    suspend fun enqueue(
        service: ScrobbleServiceType,
        trackId: String,
        title: String,
        artistName: String,
        albumName: String,
        durationMs: Long,
        timestampSec: Long
    ): Long = dao.enqueue(
        OfflineScrobbleEntity(
            service = service.id,
            trackId = trackId,
            title = title,
            artistName = artistName,
            albumName = albumName,
            durationMs = durationMs,
            timestampSec = timestampSec
        )
    )

    suspend fun getPendingBatch(limit: Int = 50): List<OfflineScrobbleEntity> =
        dao.getPendingBatch(limit)

    suspend fun remove(id: Long) = dao.deleteById(id)

    /**
     * Records a failed delivery. Rows that keep failing are dropped after [MAX_ATTEMPTS] so a poison
     * scrobble cannot occupy the head of the oldest-first batch forever.
     */
    suspend fun markFailed(id: Long) {
        dao.markAttemptFailed(id)
        dao.purgeExhausted(MAX_ATTEMPTS)
    }

    suspend fun count(): Int = dao.getPendingCount()

    suspend fun clear() = dao.clearAll()

    companion object {
        const val MAX_ATTEMPTS = 25
    }
}
