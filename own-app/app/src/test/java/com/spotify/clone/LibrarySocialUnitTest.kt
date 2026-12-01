package com.spotify.clone

import com.spotify.clone.core.data.backup.BackupRepository
import com.spotify.clone.core.data.backup.BackupSummary
import com.spotify.clone.core.data.export.PlaylistExporter
import com.spotify.clone.core.data.import.CsvPlaylistImporter
import com.spotify.clone.core.data.import.PlaylistImportFormat
import com.spotify.clone.core.download.DownloadFolderStructure
import com.spotify.clone.core.download.DownloadQuality
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySocialUnitTest {

    @Test
    fun csvImporter_parsesQuotedSpotifyCsv() {
        val csv = """
            Track Name,Artist Name(s),Album Name,Duration (ms),Track URI
            "Midnight, City","M83",Hurry Up Were Dreaming,243000,spotify:track:abc123
            "Blinding Lights","The Weeknd","After Hours",200,spotify:track:xyz789
        """.trimIndent()

        val parsed = CsvPlaylistImporter.parseCsvContent(csv, "My Mix")
        assertEquals(2, parsed.tracks.size)
        assertEquals(0, parsed.skipped)
        assertEquals("Midnight, City", parsed.tracks[0].title)
        assertEquals("M83", parsed.tracks[0].artistName)
        assertEquals(243_000L, parsed.tracks[0].durationMs)
        // Seconds-valued duration (200) normalized to ms (200_000)
        assertEquals(200_000L, parsed.tracks[1].durationMs)
    }

    @Test
    fun csvImporter_parsesM3u8AndDetectsFormat() {
        val m3u8 = """
            #EXTM3U
            #PLAYLIST:Late Night Drive
            #EXTINF:215,Kavinsky - Nightcall
            https://example.com/nightcall.m4a
            #EXTINF:180,Daft Punk - Voyager
            /music/voyager.mp3
        """.trimIndent()

        assertEquals(
            PlaylistImportFormat.M3U8,
            CsvPlaylistImporter.detectPlaylistFormat("drive.m3u8", m3u8)
        )
        assertEquals(
            PlaylistImportFormat.M3U,
            CsvPlaylistImporter.detectPlaylistFormat("drive.m3u", m3u8)
        )

        val parsed = CsvPlaylistImporter.parseM3uContent(m3u8, "Fallback")
        assertEquals("Late Night Drive", parsed.playlistName)
        assertEquals(2, parsed.tracks.size)
        assertEquals("Kavinsky", parsed.tracks[0].artistName)
        assertEquals("Nightcall", parsed.tracks[0].title)
        assertEquals(215_000L, parsed.tracks[0].durationMs)
        assertEquals("/music/voyager.mp3", parsed.tracks[1].mediaUri)
    }

    @Test
    fun playlistExporter_formatsM3uRoundTrip() {
        val playlist = Playlist(
            id = "pl_1",
            name = "Echo Favorites",
            description = "Test",
            coverArtUrl = "",
            ownerName = "You",
            tracks = listOf(
                Track(
                    id = "t1",
                    title = "Starboy",
                    artistName = "The Weeknd",
                    albumName = "Starboy",
                    coverArtUrl = "",
                    durationMs = 230_000L,
                    mediaUri = "https://cdn.example.com/starboy.m4a"
                ),
                Track(
                    id = "t2",
                    title = "Resonance",
                    artistName = "HOME",
                    albumName = "Odyssey",
                    coverArtUrl = "",
                    durationMs = 212_000L,
                    mediaUri = ""
                )
            )
        )

        val m3u = PlaylistExporter.formatM3u(playlist)
        assertTrue(m3u.startsWith("#EXTM3U"))
        assertTrue(m3u.contains("#PLAYLIST:Echo Favorites"))
        assertTrue(m3u.contains("#EXTINF:230,The Weeknd - Starboy"))
        assertTrue(m3u.contains("https://cdn.example.com/starboy.m4a"))
        assertTrue(m3u.contains("echo://track/t2"))

        val reimported = CsvPlaylistImporter.parseM3uContent(m3u, "Ignored")
        assertEquals("Echo Favorites", reimported.playlistName)
        assertEquals(2, reimported.tracks.size)
        assertEquals("Starboy", reimported.tracks[0].title)
        assertEquals("The Weeknd", reimported.tracks[0].artistName)

        val shareLink = PlaylistExporter.buildShareLink(playlist)
        assertEquals("${PlaylistExporter.SHARE_BASE_URL}/playlist/echo-favorites", shareLink)
        val shareMessage = PlaylistExporter.buildShareMessage(playlist)
        assertTrue(shareMessage.contains(shareLink))
        assertTrue(shareMessage.contains("2 songs"))
    }

    @Test
    fun backupRepository_validatesSchemaAndSummary() {
        assertTrue(BackupRepository.isSupportedSchemaVersion(1))
        assertFalse(BackupRepository.isSupportedSchemaVersion(0))
        assertFalse(BackupRepository.isSupportedSchemaVersion(99))

        val summary = BackupSummary(
            playlistCount = 4,
            trackCount = 42,
            settingsCount = 12,
            hasTasteModel = true,
            exportedAtMs = 1_700_000_000_000L
        )
        assertEquals(4, summary.playlistCount)
        assertTrue(summary.hasTasteModel)
    }

    @Test
    fun downloadEnums_resolveIdsSafely() {
        assertEquals(DownloadQuality.HI_RES_24_192, DownloadQuality.fromId("hi_res_24_192"))
        assertEquals(DownloadQuality.PROMPT, DownloadQuality.fromId("prompt"))
        assertEquals(DownloadQuality.HIGH_320K, DownloadQuality.fromId("unknown"))

        assertEquals(
            DownloadFolderStructure.ARTIST_YEAR_ALBUM,
            DownloadFolderStructure.fromId("artist_year_album")
        )
        assertEquals(DownloadFolderStructure.FLAT, DownloadFolderStructure.fromId(null))
    }
}
