package com.spotify.clone.signals

import androidx.sqlite.db.SupportSQLiteDatabase
import com.spotify.clone.core.database.AppDatabase
import com.spotify.clone.core.database.ArtistStatEntity
import com.spotify.clone.core.database.ImpressionEntity
import com.spotify.clone.core.database.ModelBlobEntity
import com.spotify.clone.core.database.PlayEventEntity
import com.spotify.clone.core.database.TrackEntity
import com.spotify.clone.core.database.TrackStatEntity
import com.spotify.clone.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * JVM-level checks of the 2 -> 3 migration. Real SQLite execution cannot run here (no Robolectric / sqlite driver);
 * these tests pin the statement shape and keep entity fields and DDL in sync. The DDL was additionally executed
 * against real SQLite and diffed with Room's generated `createAllTables` (see work log).
 */
class DatabaseMigrationTest {

    private fun recorded(): List<String> {
        val sql = ArrayList<String>()
        val db = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL") sql += args!![0] as String
            null
        } as SupportSQLiteDatabase
        AppDatabase.MIGRATION_2_3.migrate(db)
        return sql
    }

    @Test
    fun migrationRangeIsTwoToThree() {
        assertEquals(2, AppDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, AppDatabase.MIGRATION_2_3.endVersion)
    }

    @Test
    fun migrationIsAdditiveOnly() {
        recorded().forEach { stmt ->
            val s = stmt.trim().uppercase()
            assertFalse("destructive statement: $stmt", s.startsWith("DROP") || s.startsWith("DELETE"))
            assertTrue(
                "unexpected statement: $stmt",
                s.startsWith("ALTER TABLE `TRACKS` ADD COLUMN") || s.startsWith("CREATE TABLE IF NOT EXISTS") ||
                    s.startsWith("CREATE INDEX IF NOT EXISTS") || s.startsWith("UPDATE `TRACKS` SET `LIKEDAT`")
            )
        }
    }

    @Test
    fun newTrackColumnsHaveDefaultsSoOldRowsStayValid() {
        val alters = recorded().filter { it.startsWith("ALTER TABLE") }
        assertEquals(4, alters.size)
        alters.forEach { assertTrue(it, it.contains("NOT NULL DEFAULT")) }
    }

    @Test
    fun everyEntityFieldHasAColumnInItsCreateStatement() {
        val ddl = recorded().filter { it.startsWith("CREATE TABLE") }
        val entities = mapOf(
            "play_event" to PlayEventEntity::class.java,
            "track_stat" to TrackStatEntity::class.java,
            "artist_stat" to ArtistStatEntity::class.java,
            "impression" to ImpressionEntity::class.java,
            "model_blob" to ModelBlobEntity::class.java
        )
        assertEquals(entities.size, ddl.size)
        entities.forEach { (table, cls) ->
            val create = ddl.single { it.contains("`$table`") }
            val fields = cls.declaredFields.filter { !it.isSynthetic && !java.lang.reflect.Modifier.isStatic(it.modifiers) }
            fields.forEach { assertTrue("$table lacks column ${it.name}", create.contains("`${it.name}` ")) }
            val columnCount = Regex("`[A-Za-z]+` (INTEGER|TEXT|REAL|BLOB)").findAll(create).count()
            assertEquals("$table column count", fields.size, columnCount)
        }
    }

    @Test
    fun trackColumnsMatchEntity() {
        val alters = recorded().filter { it.startsWith("ALTER TABLE") }.joinToString("\n")
        listOf("likedAt", "genre", "releaseYear", "language").forEach {
            assertTrue(it, alters.contains("`$it`"))
            TrackEntity::class.java.getDeclaredField(it)
        }
    }

    @Test
    fun legacyFavoritesGetALikeTimeBackfill() {
        assertTrue(recorded().any { it.startsWith("UPDATE `tracks` SET `likedAt`") && it.contains("`isFavorite` = 1") })
    }

    @Test
    fun mergeKeepsLikeTimeAcrossReplace() {
        val base = TrackEntity("1", "t", "a", "al", "", 1L, "", isFavorite = true, likedAt = 500L, genre = "Pop", releaseYear = "2020", language = "hi")
        val incoming = base.copy(likedAt = 0L, genre = "", releaseYear = "", language = "", lastPlayedTimestamp = 99L)
        val merged = incoming.mergedWith(base, nowMs = 9_999L)
        assertEquals(500L, merged.likedAt)
        assertEquals("Pop", merged.genre)
        assertEquals("2020", merged.releaseYear)
        assertEquals("hi", merged.language)
        assertEquals(99L, merged.lastPlayedTimestamp)
    }

    @Test
    fun mergeStampsNewLikeAndClearsOnUnlike() {
        val fresh = TrackEntity("1", "t", "a", "al", "", 1L, "", isFavorite = true)
        assertEquals(1234L, fresh.mergedWith(null, nowMs = 1234L).likedAt)
        val unliked = fresh.copy(isFavorite = false, likedAt = 777L)
        assertEquals(0L, unliked.mergedWith(fresh.copy(likedAt = 777L)).likedAt)
        // Legacy "unknown time" marker is upgraded by an existing real timestamp, never by now.
        assertEquals(42L, fresh.mergedWith(fresh.copy(likedAt = 42L), nowMs = 5L).likedAt)
    }

    @Test
    fun genreAndYearRoundTripThroughDomainModel() {
        val track = Track("1", "t", "a", "al", "", 1L, "", genre = "Hip-Hop", releaseYear = "2019")
        val entity = TrackEntity.fromDomainModel(track, language = "en")
        assertEquals("Hip-Hop", entity.genre)
        assertEquals("2019", entity.releaseYear)
        assertEquals("en", entity.language)
        val back = entity.toDomainModel()
        assertEquals("Hip-Hop", back.genre)
        assertEquals("2019", back.releaseYear)
        // Unknown genre ("All") is stored blank and mapped back to "All".
        assertEquals("", TrackEntity.fromDomainModel(Track("2", "t", "a", "al", "", 1L, "")).genre)
        assertEquals("All", TrackEntity.fromDomainModel(Track("2", "t", "a", "al", "", 1L, "")).toDomainModel().genre)
    }

    @Test
    fun mergePreservesMediaUriArtworkAlbumAndDurationAcrossUpdates() {
        val existing = TrackEntity(
            id = "t_keep",
            title = "Song",
            artistName = "Artist",
            albumName = "Real Album",
            coverArtUrl = "https://c.saavncdn.com/cover.jpg",
            durationMs = 215_000L,
            mediaUri = "https://aac.saavncdn.com/song_320.mp4",
            isFavorite = true,
            likedAt = 888L,
            genre = "Telugu"
        )
        val minimalIncoming = TrackEntity(
            id = "t_keep",
            title = "Song",
            artistName = "Artist",
            albumName = "",
            coverArtUrl = "",
            durationMs = 0L,
            mediaUri = "",
            isFavorite = true,
            likedAt = 0L,
            genre = ""
        )
        val merged = minimalIncoming.mergedWith(existing, nowMs = 5_000L)
        assertEquals("Real Album", merged.albumName)
        assertEquals("https://c.saavncdn.com/cover.jpg", merged.coverArtUrl)
        assertEquals(215_000L, merged.durationMs)
        assertEquals("https://aac.saavncdn.com/song_320.mp4", merged.mediaUri)
        assertEquals(888L, merged.likedAt)
        assertEquals("Telugu", merged.genre)
    }
}
