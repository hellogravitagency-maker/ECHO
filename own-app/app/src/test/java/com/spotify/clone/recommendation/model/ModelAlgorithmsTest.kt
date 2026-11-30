package com.spotify.clone.recommendation.model

import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.model.AlsParams
import com.spotify.clone.core.recommendation.model.Affinity
import com.spotify.clone.core.recommendation.model.ImplicitAls
import com.spotify.clone.core.recommendation.model.LogisticRanker
import com.spotify.clone.core.recommendation.model.Mmr
import com.spotify.clone.core.recommendation.model.ModelStore
import com.spotify.clone.core.recommendation.model.PersistedModel
import com.spotify.clone.core.recommendation.model.RankFeatures
import com.spotify.clone.core.recommendation.model.SparseRow
import com.spotify.clone.core.recommendation.model.SphericalKMeans
import com.spotify.clone.core.recommendation.model.TrackKey
import com.spotify.clone.core.recommendation.model.VecMath
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Random

internal fun testTrack(
    id: String,
    title: String = "Track $id",
    artist: String = "Artist $id",
    genre: String = "Melodies",
    year: String = ""
) = Track(
    id = id, title = title, artistName = artist, albumName = "Album $id", coverArtUrl = "", durationMs = 200_000L,
    mediaUri = "https://example.com/$id.mp3", genre = genre, releaseYear = year
)

class ModelAlgorithmsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun trackKeyStripsNoise() {
        val base = TrackKey.song("Naatu Naatu", "Rahul Sipligunj")
        assertEquals(base, TrackKey.song("Naatu Naatu (feat. X) - Remastered 2011", "Rahul Sipligunj feat. Y"))
        assertEquals(base, TrackKey.song("Naatu Naatu (From \"RRR\")", "RAHUL SIPLIGUNJ, Z"))
    }

    @Test
    fun alsLossFallsAndLearnsBlocks() {
        val rng = Random(3)
        val rows = (0 until 24).map { s ->
            val p = if (s % 2 == 0) "a" else "b"
            val items = (0 until 8).shuffled(rng).take(5).map { "$p$it" }
            SparseRow(items, FloatArray(items.size) { 1f })
        }
        val losses = ArrayList<Double>()
        val m = ImplicitAls.fit(rows, AlsParams(rank = 4, iterations = 8)) { _, l -> losses.add(l) }!!
        for (i in 1 until losses.size) assertTrue(losses[i] <= losses[i - 1] + 1e-6)
        assertTrue(losses.last() < losses.first() * 0.9)
        assertTrue(m.similarity("a0", "a1") > m.similarity("a0", "b1") + 0.3f)
        assertNull(ImplicitAls.fit(rows.take(2), AlsParams()))
    }

    @Test
    fun mmrMatchesNaiveAndPrefersDiversity() {
        val rng = Random(5)
        val n = 60
        val scores = DoubleArray(n) { rng.nextDouble() }
        val vecs = Array<FloatArray?>(n) { VecMath.normalized(FloatArray(16) { rng.nextGaussian().toFloat() }) }
        val groups = IntArray(n) { rng.nextInt(12) }
        val lo = scores.min(); val span = scores.max() - lo
        val sel = ArrayList<Int>(); val counts = HashMap<Int, Int>()
        while (sel.size < 15) {
            var best = -1; var bv = Double.NEGATIVE_INFINITY
            for (i in 0 until n) {
                if (i in sel) continue
                var ms = 0.0
                for (s in sel) ms = maxOf(ms, VecMath.dot(vecs[s]!!, vecs[i]!!).toDouble())
                val v = 0.7 * (scores[i] - lo) / span - 0.3 * ms - Mmr.artistPenalty(counts[groups[i]] ?: 0)
                if (v > bv) { bv = v; best = i }
            }
            sel.add(best); counts[groups[best]] = (counts[groups[best]] ?: 0) + 1
        }
        assertArrayEquals(sel.toIntArray(), Mmr.rerank(scores, vecs, groups, 15, 0.7))

        val a = floatArrayOf(1f, 0f); val clone = VecMath.normalized(floatArrayOf(1f, 0.02f)); val other = floatArrayOf(0f, 1f)
        val order = Mmr.rerank(doubleArrayOf(1.0, 0.95, 0.8), arrayOf(a, clone, other), intArrayOf(0, 1, 2), 3, 0.5)
        assertEquals(2, order[1])
    }

    @Test
    fun kMeansDeterministicAndSeparates() {
        val rng = Random(9)
        val axes = listOf(floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 0f, 1f))
        val pts = axes.flatMap { c -> List(20) { FloatArray(3) { i -> c[i] + rng.nextGaussian().toFloat() * 0.05f } } }
        val r1 = SphericalKMeans.cluster(pts, null, 3, seed = 42)
        assertArrayEquals(r1.assignments, SphericalKMeans.cluster(pts, null, 3, seed = 42).assignments)
        for (b in 0 until 3) assertEquals(1, (0 until 20).map { r1.assignments[b * 20 + it] }.toSet().size)
        assertEquals(3, r1.assignments.toSet().size)
    }

    @Test
    fun rankerLearnsPlantedPreference() {
        val dim = RankFeatures.DIM
        val r = LogisticRanker(dim, FloatArray(dim), 0f)
        val rng = Random(1)
        fun x() = FloatArray(dim) { rng.nextFloat() }
        repeat(6000) { val v = x(); r.train(v, if (v[2] > 0.55f) 1f else 0f) }
        val w = r.state.weights
        for (i in 0 until dim) if (i != 2) assertTrue(w[2] > Math.abs(w[i]) * 2f)
        var ok = 0
        repeat(500) { val v = x(); if ((r.probability(v) > 0.5f) == (v[2] > 0.55f)) ok++ }
        assertTrue("accuracy $ok", ok >= 440)
    }

    @Test
    fun storeRoundTripsAndRejectsCorruption() {
        val m = PersistedModel(
            5L, 3, mapOf("a" to Affinity(1f, 2f, 9L)), emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyList(),
            FloatArray(RankFeatures.DIM), -1f, 12, emptyList(), emptyList(), emptyList(), emptyList(), setOf("x"), 55L, null
        )
        val store = ModelStore(tmp.newFolder("reco"))
        assertNull(store.load())
        assertTrue(store.save(m))
        val back = store.load()
        assertNotNull(back)
        assertEquals(2f, back!!.artists["a"]!!.like, 0f)
        val bytes = store.file.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2] + 1).toByte()
        assertNull(ModelStore.decode(bytes))
    }
}
