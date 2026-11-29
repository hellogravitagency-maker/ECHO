package com.spotify.clone

import com.spotify.clone.core.data.video.MusicVideoResolver
import com.spotify.clone.core.data.video.MusicVideoResult
import com.spotify.clone.core.data.video.ScoredVideoCandidate
import com.spotify.clone.core.data.video.VideoStreamFormat
import com.spotify.clone.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicVideoResolverUnitTest {

    @Test
    fun cleanTrackTitleStripsParentheticalMovieTagsAndFeatures() {
        assertEquals("Chuttamalle", MusicVideoResolver.cleanTrackTitle("Chuttamalle (From \"Devara Part 1\")"))
        assertEquals("Kesariya", MusicVideoResolver.cleanTrackTitle("Kesariya - From \"Brahmastra\""))
        assertEquals("Starboy", MusicVideoResolver.cleanTrackTitle("Starboy feat. Daft Punk"))
    }

    @Test
    fun extractPrimaryArtistSplitsMultiArtistCredits() {
        assertEquals("Shilpa Rao", MusicVideoResolver.extractPrimaryArtist("Shilpa Rao, Anirudh Ravichander"))
        assertEquals("Arijit Singh", MusicVideoResolver.extractPrimaryArtist("Arijit Singh & Pritam"))
        assertEquals("Ellie Goulding", MusicVideoResolver.extractPrimaryArtist("Ellie Goulding - Finquita y Pop"))
        assertEquals("Mariah Carey", MusicVideoResolver.extractPrimaryArtist("Mariah Carey • Apple Music"))
        assertEquals("", MusicVideoResolver.extractPrimaryArtist("Various Artists"))
    }

    @Test
    fun titleMatchesAcceptsExactAndSubphraseAndRejectsUnrelatedSongs() {
        assertTrue(MusicVideoResolver.titleMatches("Arijit Singh - Tum Hi Ho", "Tum Hi Ho"))
        assertTrue(MusicVideoResolver.titleMatches("Ella Langley - Choosin' Texas (Official Lyric Video)", "Choosin' Texas"))
        assertFalse(MusicVideoResolver.titleMatches("Bulbul Video Song - Hey Bro", "Sooseki"))
        assertFalse(MusicVideoResolver.titleMatches("Santora (Official Video)", "Naatu Naatu"))
    }

    @Test
    fun scoreFullVideoCandidateRejectsReviewsAndPrefersMatchedFullSongs() {
        val track = Track(
            id = "track_chuttamalle",
            title = "Chuttamalle",
            artistName = "Shilpa Rao, Anirudh Ravichander",
            albumName = "Devara: Part 1",
            coverArtUrl = "",
            durationMs = 222_000L,
            mediaUri = ""
        )

        val reviewScore = MusicVideoResolver.scoreFullVideoCandidate(
            itemTitle = "Chuttamalle Song Review | Filmibeat",
            channelName = "Filmibeat",
            durationSec = 180L,
            track = track,
            cleanTitle = "Chuttamalle",
            primaryArtist = "Shilpa Rao",
            albumContext = "Devara"
        )
        val fullSongScore = MusicVideoResolver.scoreFullVideoCandidate(
            itemTitle = "Full Video: Chuttamalle - Devara | NTR | Shilpa Rao",
            channelName = "T-Series Telugu",
            durationSec = 217L,
            track = track,
            cleanTitle = "Chuttamalle",
            primaryArtist = "Shilpa Rao",
            albumContext = "Devara"
        )
        assertTrue(reviewScore < 0)
        assertTrue(fullSongScore >= 30)
    }

    @Test
    fun selectPreferredMp4StreamUrlPrefersAvc480pMp4OverAv1OrWebm() {
        val formats = listOf(
            VideoStreamFormat("397", "video/mp4; codecs=\"av01.0.04M.08\"", "https://example.com/av1.mp4"),
            VideoStreamFormat("244", "video/webm; codecs=\"vp9\"", "https://example.com/vp9.webm"),
            VideoStreamFormat("136", "video/mp4; codecs=\"avc1.64001f\"", "https://example.com/720p.mp4"),
            VideoStreamFormat("135", "video/mp4; codecs=\"avc1.4d401e\"", "https://example.com/480p.mp4")
        )
        assertEquals("https://example.com/480p.mp4", MusicVideoResolver.selectPreferredMp4StreamUrl(formats))
    }

    @Test
    fun mergeAndRankCandidatesPromotesFullVideoWhenItunesIsWeak() {
        val itunesWeak = ScoredVideoCandidate(
            score = 10,
            result = MusicVideoResult(
                trackId = "t1",
                videoUrl = "https://itunes.example/dance.m4v",
                title = "Girls Dance Performance on Chuttamalle",
                durationMs = 30_000L,
                source = "iTunes Music Video"
            )
        )
        val fullStrong = ScoredVideoCandidate(
            score = 32,
            result = MusicVideoResult(
                trackId = "t1",
                videoUrl = "https://video.example/chuttamalle.mp4",
                title = "Full Video: Chuttamalle - Devara",
                durationMs = 217_000L,
                source = "Official Music Video"
            )
        )

        val merged = MusicVideoResolver.mergeAndRankCandidates(listOf(itunesWeak), listOf(fullStrong))
        assertEquals(2, merged.size)
        assertEquals("https://video.example/chuttamalle.mp4", merged.first().videoUrl)
    }
}
