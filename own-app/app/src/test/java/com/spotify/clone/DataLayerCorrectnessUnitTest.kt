package com.spotify.clone

import com.spotify.clone.core.data.HttpStatusException
import com.spotify.clone.core.data.MatchText
import com.spotify.clone.core.data.NetworkSecurity
import com.spotify.clone.core.data.SearchRankingEngine
import com.spotify.clone.core.data.SingletonHolder
import com.spotify.clone.core.data.runCatchingCancellable
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

class DataLayerCorrectnessUnitTest {

    // --- cancellation ---------------------------------------------------------------------------

    @Test
    fun runCatchingCancellable_rethrowsCancellationButCapturesOtherFailures() {
        val failure = runCatchingCancellable { throw IllegalStateException("boom") }
        assertTrue(failure.isFailure)
        try {
            runCatchingCancellable { throw CancellationException("cancelled") }
            fail("CancellationException must propagate")
        } catch (_: CancellationException) {
        }
    }

    @Test
    fun retryWithBackoff_neverRetriesCancellation() = runBlocking {
        val calls = AtomicInteger()
        try {
            NetworkSecurity.retryWithBackoff(maxAttempts = 5, sleep = {}) {
                calls.incrementAndGet()
                throw CancellationException("cancelled")
            }
            fail("expected cancellation")
        } catch (_: CancellationException) {
        }
        assertEquals(1, calls.get())
    }

    @Test
    fun retryWithBackoff_retriesTransientFailuresThenSucceeds() = runBlocking {
        val slept = mutableListOf<Long>()
        val calls = AtomicInteger()
        val result = NetworkSecurity.retryWithBackoff(maxAttempts = 4, sleep = { slept += it }) { attempt ->
            calls.incrementAndGet()
            if (attempt < 2) throw HttpStatusException(503) else "ok"
        }
        assertEquals("ok", result)
        assertEquals(3, calls.get())
        assertEquals(2, slept.size)
    }

    @Test
    fun retryWithBackoff_doesNotRetryPermanentErrorsAndGivesUp() = runBlocking {
        val calls = AtomicInteger()
        try {
            NetworkSecurity.retryWithBackoff(maxAttempts = 4, sleep = {}) {
                calls.incrementAndGet()
                throw HttpStatusException(404)
            }
            fail()
        } catch (e: HttpStatusException) {
            assertEquals(404, e.code)
        }
        assertEquals(1, calls.get())

        val ioCalls = AtomicInteger()
        try {
            NetworkSecurity.retryWithBackoff(maxAttempts = 3, sleep = {}) {
                ioCalls.incrementAndGet()
                throw IOException("reset")
            }
            fail()
        } catch (_: IOException) {
        }
        assertEquals(3, ioCalls.get())
    }

    @Test
    fun retryWithBackoff_cancelDuringBackoffStopsFurtherAttempts() = runBlocking {
        val calls = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val job = launch {
            NetworkSecurity.retryWithBackoff(maxAttempts = 5, baseDelayMs = 5_000, maxDelayMs = 5_000) {
                calls.incrementAndGet()
                started.complete(Unit)
                throw IOException("down")
            }
        }
        started.await()
        delay(50)
        job.cancel()
        job.join()
        assertEquals(1, calls.get())
        assertTrue(job.isCancelled)
    }

    @Test
    fun backoffDelay_growsIsCappedAndJittered() {
        val rnd = Random(42)
        val d0 = NetworkSecurity.backoffDelayMs(0, 200, 2_000, rnd)
        val d3 = NetworkSecurity.backoffDelayMs(3, 200, 2_000, rnd)
        val d20 = NetworkSecurity.backoffDelayMs(20, 200, 2_000, rnd)
        assertTrue(d0 in 100..200)
        assertTrue(d3 in 800..1_600)
        assertTrue(d20 in 1_000..2_000)
        val samples = (1..50).map { NetworkSecurity.backoffDelayMs(4, 200, 2_000, rnd) }.toSet()
        assertTrue("jitter must vary the delay", samples.size > 1)
    }

    @Test
    fun isRetryable_classifiesFailures() {
        assertTrue(NetworkSecurity.isRetryable(HttpStatusException(429)))
        assertTrue(NetworkSecurity.isRetryable(HttpStatusException(500)))
        assertFalse(NetworkSecurity.isRetryable(HttpStatusException(404)))
        assertFalse(NetworkSecurity.isRetryable(CancellationException()))
        assertFalse(NetworkSecurity.isRetryable(SecurityException()))
        assertTrue(NetworkSecurity.isRetryable(java.net.SocketTimeoutException()))
    }

    // --- singleton / scrobble queue + search history construction race --------------------------

    @Test
    fun singletonHolder_buildsExactlyOneInstanceUnderContention() {
        val threads = 24
        val holder = SingletonHolder<Any>()
        val created = AtomicInteger()
        val ready = CountDownLatch(threads)
        val go = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val futures = (1..threads).map {
                pool.submit<Any> {
                    ready.countDown()
                    go.await()
                    holder.get {
                        created.incrementAndGet()
                        Thread.sleep(20) // widen the race window
                        Any()
                    }
                }
            }
            ready.await(5, TimeUnit.SECONDS)
            go.countDown()
            val instances = futures.map { it.get(10, TimeUnit.SECONDS) }
            assertEquals(1, created.get())
            instances.forEach { assertSame(instances.first(), it) }
        } finally {
            pool.shutdownNow()
        }
    }

    // --- text normalisation / search ranking ------------------------------------------------------

    @Test
    fun matchText_foldsAccentsCaseAndHtmlButKeepsIndicScripts() {
        assertEquals("beyonce halo", MatchText.fold("BEYONCÉ - Halo"))
        assertEquals("Tom & \"Jerry\" it's", MatchText.decodeHtml("Tom &amp; &quot;Jerry&quot; it&#039;s"))
        assertEquals("कितना", MatchText.fold("कितना"))
        assertEquals(MatchText.phoneticKey("chuttamalle"), MatchText.phoneticKey("chutamalle"))
        assertEquals(MatchText.phoneticKey("zindagi"), MatchText.phoneticKey("jindagi"))
        assertEquals(1, MatchText.osaDistance("echo", "ecoh"))
    }

    private fun t(id: String, title: String, artist: String, album: String = "Single", year: String = "", plays: Long = 0L) =
        Track(id, title, artist, album, "", 200_000L, "https://x/$id.mp3", releaseYear = year, playCountHint = plays)

    private val noAffinity: (Track) -> Float = { 0f }

    @Test
    fun searchRanking_accentCaseAndTransliterationTolerant() {
        val target = t("a", "Jindagi Ek Safar", "Kishore Kumar")
        val other = t("b", "Heavy Thunder", "Random")
        val ranked = SearchRankingEngine.rankTracks("ZINDAGI ek safar", listOf(other, target), noAffinity, 2026)
        assertEquals("a", ranked.first().id)
        val accent = SearchRankingEngine.rankTracks("beyonce", listOf(other, t("c", "Halo", "Beyoncé")), noAffinity, 2026)
        assertEquals("c", accent.first().id)
    }

    @Test
    fun searchRanking_popularityCannotOutrankARealTextMatch() {
        val exact = t("exact", "Midnight Rain", "Taylor Swift", plays = 10)
        val popularUnrelated = t("pop", "Totally Different", "Some Band", plays = 900_000_000L, year = "2026")
        val ranked = SearchRankingEngine.rankTracks("midnight rain", listOf(popularUnrelated, exact), noAffinity, 2026)
        assertEquals("exact", ranked.first().id)
    }

    @Test
    fun searchRanking_popularityAndAffinityBreakTiesBetweenEquallyRelevantTracks() {
        val a = t("a", "Moonlight", "Artist A", plays = 100)
        val b = t("b", "Moonlight", "Artist B", plays = 5_000_000)
        val byPlays = SearchRankingEngine.rankTracks("moonlight", listOf(a, b), noAffinity, 2026)
        assertEquals("b", byPlays.first().id)
        val byAffinity = SearchRankingEngine.rankTracks("moonlight", listOf(b, a), { if (it.id == "a") 1f else 0f }, 2026)
        assertEquals("a", byAffinity.first().id)
    }

    @Test
    fun searchRanking_usesInjectedYearNotAHardCodedOne() {
        val fresh = t("f", "Sunrise Song", "Band", year = "2031")
        val old = t("o", "Sunrise Song", "Band X", year = "2026")
        val ranked = SearchRankingEngine.rankTracks("sunrise song", listOf(old, fresh), noAffinity, 2031)
        assertEquals("f", ranked.first().id)
    }

    @Test
    fun searchRanking_tokenMatchDoesNotFireOnMeaninglessSubstrings() {
        val moment = t("m", "Moment In Time", "Classic Act")
        val om = t("o", "Om Namo", "Anirudh")
        val ranked = SearchRankingEngine.rankTracks("om", listOf(moment, om), noAffinity, 2026)
        assertEquals("o", ranked.first().id)
        assertTrue(SearchRankingEngine.scoreTrackMatch("om", moment, noAffinity, 2026) < 10.0)
    }
}
