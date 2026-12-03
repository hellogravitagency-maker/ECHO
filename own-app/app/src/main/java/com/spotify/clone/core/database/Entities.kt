package com.spotify.clone.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.spotify.clone.core.model.Track

@Entity(
    tableName = "tracks",
    indices = [
        Index("isFavorite"),
        Index("lastPlayedTimestamp")
    ]
)
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artistName: String,
    val albumName: String,
    val coverArtUrl: String,
    val durationMs: Long,
    val mediaUri: String,
    val isExplicit: Boolean = false,
    val isFavorite: Boolean = false,
    val lastPlayedTimestamp: Long = 0L,
    /** Epoch ms the track was liked; 0 = not liked, 1 = liked at an unknown time (migrated rows). */
    @ColumnInfo(defaultValue = "0") val likedAt: Long = 0L,
    /** Persisted catalog genre; blank = unknown (domain model maps blank to "All"). */
    @ColumnInfo(defaultValue = "''") val genre: String = "",
    @ColumnInfo(defaultValue = "''") val releaseYear: String = "",
    @ColumnInfo(defaultValue = "''") val language: String = ""
) {
    /**
     * Resolves the row that must be written when [this] replaces [existing] (REPLACE would otherwise drop
     * [likedAt] and any genre/year/language the caller did not have at hand).
     */
    fun mergedWith(existing: TrackEntity?, nowMs: Long = System.currentTimeMillis()): TrackEntity = copy(
        albumName = albumName.ifBlank { existing?.albumName.orEmpty() },
        coverArtUrl = coverArtUrl.ifBlank { existing?.coverArtUrl.orEmpty() },
        durationMs = if (durationMs > 0L) durationMs else (existing?.durationMs ?: 0L),
        mediaUri = mediaUri.ifBlank { existing?.mediaUri.orEmpty() },
        likedAt = when {
            !isFavorite -> 0L
            likedAt > 0L -> likedAt
            (existing?.likedAt ?: 0L) > 0L -> existing!!.likedAt
            else -> nowMs
        },
        genre = genre.ifBlank { existing?.genre.orEmpty() },
        releaseYear = releaseYear.ifBlank { existing?.releaseYear.orEmpty() },
        language = language.ifBlank { existing?.language.orEmpty() }
    )

    fun toDomainModel(): Track = Track(
        id = id,
        title = title,
        artistName = artistName,
        albumName = albumName,
        coverArtUrl = coverArtUrl,
        durationMs = durationMs,
        mediaUri = mediaUri,
        isExplicit = isExplicit,
        isFavorite = isFavorite,
        lyrics = com.spotify.clone.core.data.SampleCatalog.sampleTracksById[id]?.lyrics ?: emptyList(),
        genre = genre.ifBlank { "All" },
        releaseYear = releaseYear
    )

    companion object {
        fun fromDomainModel(track: Track, lastPlayed: Long = 0L, language: String = ""): TrackEntity = TrackEntity(
            id = track.id,
            title = track.title,
            artistName = track.artistName,
            albumName = track.albumName,
            coverArtUrl = track.coverArtUrl,
            durationMs = track.durationMs,
            mediaUri = track.mediaUri,
            isExplicit = track.isExplicit,
            isFavorite = track.isFavorite,
            lastPlayedTimestamp = lastPlayed,
            genre = track.genre.takeUnless { it.equals("All", ignoreCase = true) }.orEmpty(),
            releaseYear = track.releaseYear,
            language = language
        )
    }
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val coverArtUrl: String,
    val ownerName: String = "You",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    indices = [
        Index("playlistId"),
        Index("trackId")
    ]
)
data class PlaylistTrackCrossRef(
    val playlistId: String,
    val trackId: String,
    val position: Int
)

// ---------------------------------------------------------------------------------------------------
// Signals (schema v3). Raw events are pruned; aggregates are kept. See core/signals.
// ---------------------------------------------------------------------------------------------------

@Entity(
    tableName = "play_event",
    indices = [
        Index("trackKey"),
        Index("artistKey"),
        Index("startedAt"),
        Index("sessionId")
    ]
)
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackKey: String,
    val trackId: String,
    val artistKey: String,
    val albumKey: String,
    val genre: String,
    val language: String,
    val startedAt: Long,
    val listenedMs: Long,
    val durationMs: Long,
    /** `PlaySource` name. */
    val startReason: String,
    /** `EndReason` name. */
    val endReason: String,
    /** `PlayOutcome` name. */
    val outcome: String,
    val reward: Float,
    val contextType: String,
    val contextId: String,
    val hourBucket: Int,
    val dow: Int,
    val sessionId: String,
    val queuePosition: Int,
    val wasShuffled: Boolean
)

@Entity(tableName = "track_stat")
data class TrackStatEntity(
    @PrimaryKey val trackKey: String,
    val plays: Int,
    val completes: Int,
    val skips: Int,
    val repeats: Int,
    val totalListenedMs: Long,
    val firstPlayedAt: Long,
    val lastPlayedAt: Long,
    val likedAt: Long,
    /** Implicit (play) score, decayed with the play half-life from [scoreAt]. */
    val score: Double,
    /** Explicit (like/dismiss/playlist) score, decayed with the long half-life from [scoreAt]. */
    val explicitScore: Double,
    val scoreAt: Long,
    val snoozedUntil: Long
)

@Entity(tableName = "artist_stat")
data class ArtistStatEntity(
    @PrimaryKey val artistKey: String,
    val plays: Int,
    val completes: Int,
    val skips: Int,
    val repeats: Int,
    val totalListenedMs: Long,
    val firstPlayedAt: Long,
    val lastPlayedAt: Long,
    val followedAt: Long,
    val score: Double,
    val explicitScore: Double,
    val scoreAt: Long
)

@Entity(
    tableName = "impression",
    indices = [
        Index("shelfId"),
        Index("trackKey"),
        Index("shownAt")
    ]
)
data class ImpressionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val shelfId: String,
    val trackKey: String,
    val shownAt: Long,
    val position: Int,
    /** Packed little-endian floats, null when the caller did not log features. */
    val features: ByteArray?,
    /** 0 = pending, 1 = played, 2 = ignored. */
    val outcome: Int,
    val outcomeAt: Long
)

@Entity(tableName = "model_blob")
data class ModelBlobEntity(
    @PrimaryKey val name: String,
    val version: Int,
    val updatedAt: Long,
    val data: ByteArray
)
