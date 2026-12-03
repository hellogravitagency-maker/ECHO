package com.spotify.clone.core.database

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class PlaylistTrackWithEntity(
    val playlistId: String,
    @Embedded val track: TrackEntity
)

/**
 * Abstract class (not interface) so [insertTrack] can merge with the stored row inside a transaction:
 * a plain REPLACE would drop `likedAt` and persisted genre/year/language on every re-insert.
 */
@Dao
abstract class TrackDao {
    @Query("SELECT * FROM tracks WHERE isFavorite = 1 ORDER BY likedAt DESC, title ASC")
    abstract fun getFavoriteTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE lastPlayedTimestamp > 0 ORDER BY lastPlayedTimestamp DESC LIMIT 20")
    abstract fun getRecentlyPlayedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    abstract suspend fun getTrackById(id: String): TrackEntity?

    @Query("SELECT * FROM tracks ORDER BY lastPlayedTimestamp DESC LIMIT 120")
    abstract suspend fun getAllTracks(): List<TrackEntity>

    /** Unbounded variant for backup/export. */
    @Query("SELECT * FROM tracks ORDER BY lastPlayedTimestamp DESC")
    abstract suspend fun getEveryTrack(): List<TrackEntity>

    /** Raw REPLACE. Prefer [insertTrack]; use this only when the entity is already fully resolved (restore). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertRaw(track: TrackEntity)

    /** Inserts or replaces, keeping `likedAt` and any genre/year/language the new row lacks. */
    @Transaction
    open suspend fun insertTrack(track: TrackEntity) {
        upsertRaw(track.mergedWith(getTrackById(track.id)))
    }

    @Transaction
    open suspend fun insertTracks(tracks: List<TrackEntity>) {
        for (t in tracks) {
            upsertRaw(t.mergedWith(getTrackById(t.id)))
        }
    }

    /** Inserts restored/imported tracks without ever un-liking an already favorited track. */
    @Transaction
    open suspend fun insertTracksPreservingFavorites(tracks: List<TrackEntity>) {
        for (t in tracks) {
            val existing = getTrackById(t.id)
            val preserved = if (existing?.isFavorite == true && !t.isFavorite) {
                t.copy(isFavorite = true, likedAt = existing.likedAt)
            } else {
                t
            }
            upsertRaw(preserved.mergedWith(existing))
        }
    }

    @Query("SELECT COUNT(*) FROM tracks WHERE isFavorite = 1")
    abstract suspend fun countFavoriteTracks(): Int

    @Query("SELECT COUNT(*) FROM tracks")
    abstract suspend fun countTracks(): Int

    /** Sets favorite and keeps `likedAt` consistent (0 when unliked, first-like time otherwise). */
    @Query(
        """
        UPDATE tracks SET isFavorite = :isFavorite,
            likedAt = CASE
                WHEN :isFavorite = 0 THEN 0
                WHEN likedAt > 0 THEN likedAt
                ELSE CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)
            END
        WHERE id = :trackId
        """
    )
    abstract suspend fun setFavorite(trackId: String, isFavorite: Boolean)

    @Query("UPDATE tracks SET lastPlayedTimestamp = :timestamp WHERE id = :trackId")
    abstract suspend fun updateLastPlayed(trackId: String, timestamp: Long)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun getAllPlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: String): PlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity)

    @Query("UPDATE playlists SET name = :name, description = :description WHERE id = :playlistId")
    suspend fun updatePlaylistDetails(playlistId: String, name: String, description: String)

    @Query("UPDATE playlists SET coverArtUrl = :coverArtUrl WHERE id = :playlistId")
    suspend fun updatePlaylistCover(playlistId: String, coverArtUrl: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addTrackToPlaylist(crossRef: PlaylistTrackCrossRef)

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun countTrackInPlaylist(playlistId: String, trackId: String): Int

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun countTracksInPlaylist(playlistId: String): Int

    @Query("SELECT COUNT(*) FROM playlists")
    suspend fun countPlaylists(): Int

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String)

    @Query("UPDATE playlist_tracks SET position = :position WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun updateTrackPosition(playlistId: String, trackId: String, position: Int)

    @Query("SELECT * FROM playlist_tracks ORDER BY position ASC")
    fun getAllPlaylistTrackCrossRefs(): Flow<List<PlaylistTrackCrossRef>>

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getMaxPositionForPlaylist(playlistId: String): Int

    @Query("""
        SELECT pt.playlistId AS playlistId, t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.trackId
        ORDER BY pt.position ASC
    """)
    fun getAllPlaylistTracksWithEntities(): Flow<List<PlaylistTrackWithEntity>>

    @Query("""
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC
    """)
    fun getTracksForPlaylist(playlistId: String): Flow<List<TrackEntity>>
}

// ---------------------------------------------------------------------------------------------------
// Signals (schema v3)
// ---------------------------------------------------------------------------------------------------

data class ImpressionArmRow(val shelfId: String, val shownAt: Long, val outcome: Int)

@Dao
interface PlayEventDao {
    @Insert
    suspend fun insert(event: PlayEventEntity): Long

    @Insert
    suspend fun insertAll(events: List<PlayEventEntity>)

    @Query("SELECT * FROM play_event ORDER BY startedAt DESC, id DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<PlayEventEntity>

    @Query("SELECT * FROM play_event WHERE startedAt >= :sinceMs ORDER BY startedAt DESC, id DESC")
    suspend fun since(sinceMs: Long): List<PlayEventEntity>

    @Query("SELECT * FROM play_event ORDER BY startedAt DESC, id DESC LIMIT 1")
    suspend fun last(): PlayEventEntity?

    @Query("SELECT * FROM play_event WHERE trackKey = :trackKey ORDER BY startedAt DESC, id DESC LIMIT 1")
    suspend fun lastForTrack(trackKey: String): PlayEventEntity?

    @Query("SELECT COUNT(*) FROM play_event")
    suspend fun count(): Int

    @Query("DELETE FROM play_event WHERE startedAt < :cutoffMs")
    suspend fun deleteBefore(cutoffMs: Long)

    @Query(
        "DELETE FROM play_event WHERE id NOT IN " +
            "(SELECT id FROM play_event ORDER BY startedAt DESC, id DESC LIMIT :keep)"
    )
    suspend fun trimToNewest(keep: Int)

    @Query("DELETE FROM play_event")
    suspend fun clear()
}

@Dao
interface TrackStatDao {
    @Query("SELECT * FROM track_stat WHERE trackKey = :trackKey LIMIT 1")
    suspend fun get(trackKey: String): TrackStatEntity?

    @Query("SELECT * FROM track_stat WHERE trackKey IN (:trackKeys)")
    suspend fun getMany(trackKeys: List<String>): List<TrackStatEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(stat: TrackStatEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(stats: List<TrackStatEntity>)

    @Query("SELECT * FROM track_stat ORDER BY (score + explicitScore) DESC LIMIT :limit")
    suspend fun topByStoredScore(limit: Int): List<TrackStatEntity>

    @Query("SELECT * FROM track_stat WHERE likedAt > 0 ORDER BY likedAt DESC LIMIT :limit")
    suspend fun liked(limit: Int): List<TrackStatEntity>

    @Query("SELECT trackKey FROM track_stat WHERE snoozedUntil > :nowMs")
    suspend fun snoozedKeys(nowMs: Long): List<String>

    @Query("SELECT * FROM track_stat ORDER BY scoreAt DESC LIMIT :limit")
    suspend fun newest(limit: Int): List<TrackStatEntity>

    @Query("SELECT COUNT(*) FROM track_stat")
    suspend fun count(): Int

    @Query("SELECT * FROM track_stat")
    suspend fun getAll(): List<TrackStatEntity>

    @Query("DELETE FROM track_stat WHERE scoreAt < :cutoffMs AND likedAt = 0 AND snoozedUntil < :nowMs")
    suspend fun deleteStale(cutoffMs: Long, nowMs: Long)

    @Query("DELETE FROM track_stat")
    suspend fun clear()
}

@Dao
interface ArtistStatDao {
    @Query("SELECT * FROM artist_stat WHERE artistKey = :artistKey LIMIT 1")
    suspend fun get(artistKey: String): ArtistStatEntity?

    @Query("SELECT * FROM artist_stat WHERE artistKey IN (:artistKeys)")
    suspend fun getMany(artistKeys: List<String>): List<ArtistStatEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(stat: ArtistStatEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(stats: List<ArtistStatEntity>)

    @Query("SELECT * FROM artist_stat ORDER BY (score + explicitScore) DESC LIMIT :limit")
    suspend fun topByStoredScore(limit: Int): List<ArtistStatEntity>

    @Query("SELECT * FROM artist_stat ORDER BY scoreAt DESC LIMIT :limit")
    suspend fun newest(limit: Int): List<ArtistStatEntity>

    @Query("DELETE FROM artist_stat WHERE scoreAt < :cutoffMs AND followedAt = 0")
    suspend fun deleteStale(cutoffMs: Long)

    @Query("DELETE FROM artist_stat")
    suspend fun clear()
}

@Dao
interface ImpressionDao {
    @Insert
    suspend fun insertAll(impressions: List<ImpressionEntity>)

    @Query(
        """
        UPDATE impression SET outcome = :outcome, outcomeAt = :atMs
        WHERE id = (
            SELECT id FROM impression
            WHERE shelfId = :shelfId AND trackKey = :trackKey AND outcome = 0
            ORDER BY shownAt DESC, id DESC LIMIT 1
        )
        """
    )
    suspend fun resolveLatestPending(shelfId: String, trackKey: String, outcome: Int, atMs: Long): Int

    @Query("SELECT shelfId AS shelfId, shownAt AS shownAt, outcome AS outcome FROM impression WHERE shownAt >= :sinceMs")
    suspend fun armRowsSince(sinceMs: Long): List<ImpressionArmRow>

    @Query("SELECT * FROM impression WHERE outcome != 0 AND features IS NOT NULL ORDER BY shownAt DESC, id DESC LIMIT :limit")
    suspend fun labeled(limit: Int): List<ImpressionEntity>

    @Query("DELETE FROM impression WHERE shownAt < :cutoffMs")
    suspend fun deleteBefore(cutoffMs: Long)

    @Query(
        "DELETE FROM impression WHERE id NOT IN " +
            "(SELECT id FROM impression ORDER BY shownAt DESC, id DESC LIMIT :keep)"
    )
    suspend fun trimToNewest(keep: Int)

    @Query("DELETE FROM impression")
    suspend fun clear()
}

@Dao
interface ModelBlobDao {
    @Query("SELECT * FROM model_blob WHERE name = :name LIMIT 1")
    suspend fun get(name: String): ModelBlobEntity?

    @Query("SELECT * FROM model_blob")
    suspend fun getAll(): List<ModelBlobEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(blob: ModelBlobEntity)

    @Query("DELETE FROM model_blob WHERE name = :name")
    suspend fun delete(name: String)

    @Query("DELETE FROM model_blob")
    suspend fun clear()
}
