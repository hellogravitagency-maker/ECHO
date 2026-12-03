package com.spotify.clone

import com.spotify.clone.core.data.FullTrackStreamResolver
import com.spotify.clone.core.data.StreamCandidate
import com.spotify.clone.core.data.StreamMatchScorer
import com.spotify.clone.core.data.StreamRequest
import com.spotify.clone.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamResolverUnitTest {

    @Test
    fun testNeedsResolutionWithBlankUri() {
        val track = Track(
            id = "t1",
            title = "Test Song",
            artistName = "Artist",
            albumName = "Album",
            coverArtUrl = "",
            durationMs = 120000L,
            mediaUri = ""
        )
        assertTrue(FullTrackStreamResolver.needsResolution(track))
    }

    @Test
    fun testNeedsResolutionWithPreviewUri() {
        val track = Track(
            id = "t2",
            title = "Preview Song",
            artistName = "Artist",
            albumName = "Album",
            coverArtUrl = "",
            durationMs = 120000L,
            mediaUri = "https://audio-ssl.itunes.apple.com/apple-assets-us-std-000001/Music125/v4/preview.m4a"
        )
        assertTrue(FullTrackStreamResolver.needsResolution(track))
    }

    @Test
    fun testNeedsResolutionWithEncryptedSaavnUri() {
        val track = Track(
            id = "t3",
            title = "Saavn Encrypted",
            artistName = "Artist",
            albumName = "Album",
            coverArtUrl = "",
            durationMs = 120000L,
            mediaUri = "saavn_enc:kKJH89234jhdfskjfs="
        )
        assertTrue(FullTrackStreamResolver.needsResolution(track))
    }

    @Test
    fun testNeedsResolutionFalseForDirectStream() {
        val track = Track(
            id = "t4",
            title = "Full Studio Stream",
            artistName = "Artist",
            albumName = "Album",
            coverArtUrl = "",
            durationMs = 120000L,
            mediaUri = "https://aac.saavncdn.com/123/full_audio_320kbps.mp4"
        )
        assertFalse(FullTrackStreamResolver.needsResolution(track))
    }

    // --- needsResolution -----------------------------------------------------------------------

    @Test
    fun needsResolution_onlyTreatsPreviewAsAWholeUrlWord() {
        assertTrue(FullTrackStreamResolver.needsResolution("https://preview.saavncdn.com/x/clip.mp4"))
        assertTrue(FullTrackStreamResolver.needsResolution("https://cdn.example.com/audio/preview/123.mp3"))
        assertFalse(FullTrackStreamResolver.needsResolution("https://aac.saavncdn.com/123/Previews_Of_Tomorrow_320.mp4"))
        assertFalse(FullTrackStreamResolver.needsResolution("https://cdn.example.com/album/unpreviewed-song.mp3"))
    }

    // --- scoring -------------------------------------------------------------------------------

    private val request = StreamRequest(
        title = "Chuttamalle (From \"Devara Part 1\")",
        artist = "Anirudh Ravichander, Shilpa Rao",
        album = "Devara Part 1",
        durationMs = 224_000L
    )

    private fun cand(
        title: String,
        artists: String = "Shilpa Rao, Anirudh Ravichander",
        album: String = "Devara Part 1",
        sec: Long? = 224L,
        index: Int = 0
    ) = StreamCandidate(title, artists, album, sec, index)

    @Test
    fun scorer_acceptsMatchingTitleArtistDuration() {
        val m = StreamMatchScorer.score(request, cand("Chuttamalle"))
        assertNotNull(m)
        assertTrue(m!!.total >= StreamMatchScorer.CONFIDENT_SCORE)
        assertEquals(0L, m.durationDiffSec)
    }

    @Test
    fun scorer_rejectsLooseWordOverlapThatOldMatcherAccepted() {
        val req = StreamRequest("Love You Zindagi", "Amit Trivedi", "Dear Zindagi", 240_000L)
        assertNull(StreamMatchScorer.pickBest(req, listOf(cand("You Are My Sunshine", "Jimmie Davis", "Hits", 190L))))
        assertNull(StreamMatchScorer.score(req, cand("Zindagi Kitni Haseen Hai", "Kishore Kumar", "Anand", 240L)))
    }

    @Test
    fun scorer_rejectsSameTitleByWrongArtistEvenWithMatchingDuration() {
        val req = StreamRequest("Perfect", "Ed Sheeran", "Divide", 263_000L)
        val other = StreamCandidate("Perfect", "One Direction", "Four", 230L, 0)
        val same = StreamCandidate("Perfect", "Ed Sheeran", "Divide", 263L, 1)
        val best = StreamMatchScorer.pickBest(req, listOf(other, same))
        assertEquals(same, best?.first)
        assertNull(StreamMatchScorer.pickBest(req, listOf(StreamCandidate("Perfect", "One Direction", "Four", 263L, 0))))
    }

    @Test
    fun scorer_rejectsUnrequestedVariants() {
        for (variant in listOf(
            "Chuttamalle (Karaoke Version)", "Chuttamalle - Slowed + Reverb", "Chuttamalle (8D Audio)",
            "Chuttamalle (Remix)", "Chuttamalle Cover", "Chuttamalle (Sped Up)", "Chuttamalle Instrumental"
        )) {
            assertNull(variant, StreamMatchScorer.score(request, cand(variant)))
        }
        assertNull(StreamMatchScorer.score(request, cand("Chuttamalle", album = "Karaoke Hits Vol 2")))
    }

    @Test
    fun scorer_allowsVariantWhenRequestAsksForIt() {
        val req = StreamRequest("Blinding Lights (Remix)", "The Weeknd", "", 200_000L)
        assertNotNull(StreamMatchScorer.score(req, cand("Blinding Lights (Remix)", "The Weeknd", "", 200L)))
        // Plain original is acceptable but must rank below the requested remix.
        val ranked = StreamMatchScorer.rank(
            req,
            listOf(cand("Blinding Lights", "The Weeknd", "", 200L, 0), cand("Blinding Lights - Remix", "The Weeknd", "", 200L, 1)),
            minScore = 0.0
        )
        assertEquals(1, ranked.first().first.index)
    }

    @Test
    fun scorer_prefersCloserDurationThenOriginalAlbum() {
        val near = cand("Chuttamalle", album = "Devara Part 1", sec = 225L, index = 3)
        val far = cand("Chuttamalle", album = "Devara Part 1", sec = 236L, index = 0)
        assertEquals(near, StreamMatchScorer.pickBest(request, listOf(far, near))?.first)

        val original = cand("Chuttamalle", album = "Devara Part 1", index = 5)
        val compilation = cand("Chuttamalle", album = "Telugu Superhits Collection", index = 0)
        assertEquals(original, StreamMatchScorer.pickBest(request, listOf(compilation, original))?.first)
    }

    @Test
    fun scorer_isDeterministicOnExactTies() {
        val a = cand("Chuttamalle", index = 2)
        val b = cand("Chuttamalle", index = 1)
        val first = StreamMatchScorer.pickBest(request, listOf(a, b))?.first
        val second = StreamMatchScorer.pickBest(request, listOf(b, a))?.first
        assertEquals(b, first)
        assertEquals(first, second)
    }

    @Test
    fun scorer_toleratesRomanisationAndHtmlEntities() {
        val req = StreamRequest("Zindagi Ek Safar", "Kishore Kumar", "", null)
        assertNotNull(StreamMatchScorer.score(req, StreamCandidate("Jindagi Ek Safar", "Kishore Kumar", "", null, 0)))
    }

    @Test
    fun scorer_ignoresUntrustedPreviewDurationAndMissingDuration() {
        val previewReq = request.copy(durationMs = 30_000L)
        val m = StreamMatchScorer.score(previewReq, cand("Chuttamalle", sec = 224L))
        assertNotNull(m)
        assertNull(m!!.durationDiffSec)
        // Missing candidate duration is neutral, not invented.
        assertNull(StreamMatchScorer.score(request, cand("Chuttamalle", sec = null))!!.durationDiffSec)
    }

    @Test
    fun scorer_rejectsHugeDurationMismatch() {
        assertNull(StreamMatchScorer.pickBest(request, listOf(cand("Chuttamalle", artists = "Someone Else", sec = 400L))))
    }

    @Test
    fun generateCandidates_isStableAndDecodesEntities() {
        val q = FullTrackStreamResolver.generateCandidates("Tum &amp; Hum (From \"Film X\")", "A &amp; B", "Film X")
        assertTrue(q.isNotEmpty())
        assertEquals(q.map { it.lowercase() }.distinct(), q.map { it.lowercase() })
        assertTrue(q.none { it.contains("&amp;") })
    }

    @Test
    fun needsResolution_upgradesLowBitrateAndExpiredSaavnUrlsInMaxQualityMode() {
        val sm = com.spotify.clone.core.settings.SettingsManager
        val previous = sm.audioStreamQuality.value
        try {
            sm.setAudioStreamQuality(com.spotify.clone.core.settings.SettingsManager.AudioStreamQuality.MAX_STUDIO)
            assertEquals("320", sm.preferredSaavnBitrate)
            assertTrue(FullTrackStreamResolver.needsResolution("https://aac.saavncdn.com/396/track_96.mp4"))
            assertTrue(FullTrackStreamResolver.needsResolution("https://aac.saavncdn.com/396/track_160.mp4?Expires=1999999999"))
            assertTrue(FullTrackStreamResolver.needsResolution("https://web.saavncdn.com/396/track_320.mp4?Expires=1000"))
            assertFalse(FullTrackStreamResolver.needsResolution("https://web.saavncdn.com/396/track_320.mp4?Expires=1999999999"))

            sm.setAudioStreamQuality(com.spotify.clone.core.settings.SettingsManager.AudioStreamQuality.BALANCED)
            assertFalse(FullTrackStreamResolver.needsResolution("https://aac.saavncdn.com/396/track_160.mp4"))
        } finally {
            sm.setAudioStreamQuality(previous)
        }
    }

    @Test
    fun scorer_prefersMatchingLanguageAndRejectsDubbedDifferentLanguage() {
        val req = StreamRequest(
            title = "Chuttamalle",
            artist = "Shilpa Rao, Anirudh Ravichander",
            album = "Devara Part 1",
            durationMs = 222_000L,
            language = "Telugu"
        )
        val hindiDub = StreamCandidate(
            title = "Chuttamalle",
            artists = "Shilpa Rao, Anirudh Ravichander",
            album = "Devara Part 1",
            durationSec = 222L,
            index = 0,
            language = "hindi"
        )
        val teluguOrig = StreamCandidate(
            title = "Chuttamalle",
            artists = "Shilpa Rao, Anirudh Ravichander",
            album = "Devara Part 1",
            durationSec = 222L,
            index = 1,
            language = "telugu"
        )

        val best = StreamMatchScorer.pickBest(req, listOf(hindiDub, teluguOrig))
        assertNotNull(best)
        assertEquals("telugu", best!!.first.language)
        assertNull(StreamMatchScorer.pickBest(req, listOf(hindiDub)))

        // Host's unexpired 160kbps HTTPS URL stays valid for Jam guest playback without re-searching
        assertFalse(FullTrackStreamResolver.isPreviewOrExpiredUrl("https://aac.saavncdn.com/396/track_160.mp4?Expires=1999999999"))
        assertTrue(FullTrackStreamResolver.isPreviewOrExpiredUrl("https://web.saavncdn.com/396/track_320.mp4?Expires=1000"))
    }
}
