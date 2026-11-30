package com.spotify.clone.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackEntity::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        PlayEventEntity::class,
        TrackStatEntity::class,
        ArtistStatEntity::class,
        ImpressionEntity::class,
        ModelBlobEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun playEventDao(): PlayEventDao
    abstract fun trackStatDao(): TrackStatDao
    abstract fun artistStatDao(): ArtistStatDao
    abstract fun impressionDao(): ImpressionDao
    abstract fun modelBlobDao(): ModelBlobDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_isFavorite ON tracks(isFavorite)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_lastPlayedTimestamp ON tracks(lastPlayedTimestamp)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_playlist_tracks_playlistId ON playlist_tracks(playlistId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_playlist_tracks_trackId ON playlist_tracks(trackId)")
            }
        }

        /**
         * Additive only: new columns on `tracks` (with defaults), five new tables, their indices.
         * Existing favorites get `likedAt` = last-played time, or 1 ("liked, time unknown") when never played,
         * so `ORDER BY likedAt DESC` puts them behind every genuinely new like.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_2_3_STATEMENTS.forEach { db.execSQL(it) }
            }
        }

        /** Exposed for the JVM migration test (statement shape) and the Python/SQLite verification script. */
        val MIGRATION_2_3_STATEMENTS: List<String> = listOf(
            "ALTER TABLE `tracks` ADD COLUMN `likedAt` INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE `tracks` ADD COLUMN `genre` TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE `tracks` ADD COLUMN `releaseYear` TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE `tracks` ADD COLUMN `language` TEXT NOT NULL DEFAULT ''",
            "UPDATE `tracks` SET `likedAt` = CASE WHEN `lastPlayedTimestamp` > 0 THEN `lastPlayedTimestamp` ELSE 1 END WHERE `isFavorite` = 1",

            "CREATE TABLE IF NOT EXISTS `play_event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `trackKey` TEXT NOT NULL, `trackId` TEXT NOT NULL, `artistKey` TEXT NOT NULL, `albumKey` TEXT NOT NULL, `genre` TEXT NOT NULL, `language` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `startReason` TEXT NOT NULL, `endReason` TEXT NOT NULL, `outcome` TEXT NOT NULL, `reward` REAL NOT NULL, `contextType` TEXT NOT NULL, `contextId` TEXT NOT NULL, `hourBucket` INTEGER NOT NULL, `dow` INTEGER NOT NULL, `sessionId` TEXT NOT NULL, `queuePosition` INTEGER NOT NULL, `wasShuffled` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_play_event_trackKey` ON `play_event` (`trackKey`)",
            "CREATE INDEX IF NOT EXISTS `index_play_event_artistKey` ON `play_event` (`artistKey`)",
            "CREATE INDEX IF NOT EXISTS `index_play_event_startedAt` ON `play_event` (`startedAt`)",
            "CREATE INDEX IF NOT EXISTS `index_play_event_sessionId` ON `play_event` (`sessionId`)",

            "CREATE TABLE IF NOT EXISTS `track_stat` (`trackKey` TEXT NOT NULL, `plays` INTEGER NOT NULL, `completes` INTEGER NOT NULL, `skips` INTEGER NOT NULL, `repeats` INTEGER NOT NULL, `totalListenedMs` INTEGER NOT NULL, `firstPlayedAt` INTEGER NOT NULL, `lastPlayedAt` INTEGER NOT NULL, `likedAt` INTEGER NOT NULL, `score` REAL NOT NULL, `explicitScore` REAL NOT NULL, `scoreAt` INTEGER NOT NULL, `snoozedUntil` INTEGER NOT NULL, PRIMARY KEY(`trackKey`))",

            "CREATE TABLE IF NOT EXISTS `artist_stat` (`artistKey` TEXT NOT NULL, `plays` INTEGER NOT NULL, `completes` INTEGER NOT NULL, `skips` INTEGER NOT NULL, `repeats` INTEGER NOT NULL, `totalListenedMs` INTEGER NOT NULL, `firstPlayedAt` INTEGER NOT NULL, `lastPlayedAt` INTEGER NOT NULL, `followedAt` INTEGER NOT NULL, `score` REAL NOT NULL, `explicitScore` REAL NOT NULL, `scoreAt` INTEGER NOT NULL, PRIMARY KEY(`artistKey`))",

            "CREATE TABLE IF NOT EXISTS `impression` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `shelfId` TEXT NOT NULL, `trackKey` TEXT NOT NULL, `shownAt` INTEGER NOT NULL, `position` INTEGER NOT NULL, `features` BLOB, `outcome` INTEGER NOT NULL, `outcomeAt` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_impression_shelfId` ON `impression` (`shelfId`)",
            "CREATE INDEX IF NOT EXISTS `index_impression_trackKey` ON `impression` (`trackKey`)",
            "CREATE INDEX IF NOT EXISTS `index_impression_shownAt` ON `impression` (`shownAt`)",

            "CREATE TABLE IF NOT EXISTS `model_blob` (`name` TEXT NOT NULL, `version` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `data` BLOB NOT NULL, PRIMARY KEY(`name`))"
        )

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "spotify_clone.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
