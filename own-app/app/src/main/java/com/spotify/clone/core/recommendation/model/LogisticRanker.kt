package com.spotify.clone.core.recommendation.model

import java.util.Random
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** Immutable ranker parameters; replaced atomically on every SGD step so readers never lock. */
class RankerState(val weights: FloatArray, val bias: Float, val steps: Int)

/**
 * Feature-based logistic ranker trained by online SGD with a decaying learning rate and L2.
 *
 * Training/serving consistency: callers must pass the feature vector that was computed when the track was
 * *shown* (or, for plays without an impression, computed before applying the outcome to the profile).
 * Labels: 1 = good listen / like / completion, 0 = early skip, dismissal or ignored impression.
 */
class LogisticRanker(
    val dim: Int,
    initialWeights: FloatArray,
    initialBias: Float,
    private val lr0: Float = 0.12f,
    private val l2: Float = 0.001f,
    private val clip: Float = 6f
) {
    @Volatile
    var state: RankerState = RankerState(initialWeights.copyOf(dim), initialBias, 0)
        private set

    fun probability(x: FloatArray): Float = sigmoid(logit(state, x))

    fun probability(s: RankerState, x: FloatArray): Float = sigmoid(logit(s, x))

    fun logit(s: RankerState, x: FloatArray): Float {
        var z = s.bias
        val w = s.weights
        for (i in 0 until dim) z += w[i] * x[i]
        return z
    }

    /** Per-feature additive contribution `w_i * x_i` to the logit (for explanations). */
    fun contributions(s: RankerState, x: FloatArray, out: FloatArray = FloatArray(dim)): FloatArray {
        for (i in 0 until dim) out[i] = s.weights[i] * x[i]
        return out
    }

    /** One SGD step on cross-entropy. Single-writer; returns the post-update state. */
    @Synchronized
    fun train(x: FloatArray, label: Float, sampleWeight: Float = 1f): RankerState {
        val s = state
        val lr = (lr0 / (1f + s.steps / 1_500f)).coerceAtLeast(0.015f) * sampleWeight
        val err = label - sigmoid(logit(s, x))
        val w = FloatArray(dim)
        for (i in 0 until dim) {
            w[i] = (s.weights[i] + lr * (err * x[i] - l2 * s.weights[i])).coerceIn(-clip, clip)
        }
        val next = RankerState(w, (s.bias + lr * err).coerceIn(-clip, clip), s.steps + 1)
        state = next
        return next
    }

    @Synchronized
    fun restore(weights: FloatArray, bias: Float, steps: Int) {
        state = RankerState(weights.copyOf(dim), bias, steps)
    }

    companion object {
        fun sigmoid(z: Float): Float = (1.0 / (1.0 + exp(-z.coerceIn(-14f, 14f).toDouble()))).toFloat()
    }
}

/** Fixed feature layout of the ranker. Index order is part of the persisted format (schema version). */
object RankFeatures {
    const val ARTIST_AFFINITY = 0
    const val GENRE_AFFINITY = 1
    const val ITEM_GRAPH = 2
    const val ALS_AFFINITY = 3
    const val SESSION_SIMILARITY = 4
    const val CONTENT_SIMILARITY = 5
    const val NOVELTY = 6
    const val FRESHNESS = 7
    const val CONTEXT_AFFINITY = 8
    const val POPULARITY = 9
    const val SKIP_PENALTY = 10
    const val LIKED = 11
    const val DIM = 12

    val NAMES = arrayOf(
        "artist_affinity", "genre_affinity", "item_graph", "als_affinity", "session_similarity",
        "content_similarity", "novelty", "freshness", "context_affinity", "popularity", "skip_penalty", "liked"
    )

    /** Hand-set priors so the cold model behaves sensibly; SGD moves them from real outcomes. */
    val INITIAL_WEIGHTS = floatArrayOf(1.5f, 0.9f, 1.3f, 1.0f, 0.8f, 1.6f, 0.35f, 0.45f, 0.6f, 0.35f, -2.2f, 1.1f)
    const val INITIAL_BIAS = -2.4f
}

/** One logged "shown" event with the serve-time feature vector. */
class Impression(val trackKey: String, val shelfId: String, val features: FloatArray, val shownAtMs: Long) {
    /** Set when the track started playing; such an impression is never turned into an "ignored" negative. */
    @Volatile var engaged: Boolean = false
}

/**
 * Bounded FIFO of pending impressions with the latest-per-track lookup. Single-writer (engine write lock).
 * An impression that gets no outcome within [ignoreAfterMs] becomes a low-weight negative.
 */
class ImpressionLog(private val capacity: Int = 800, val ignoreAfterMs: Long = 6L * 3_600_000L) {
    private val fifo = ArrayDeque<Impression>()
    private val byTrack = HashMap<String, Impression>()

    val size: Int get() = fifo.size

    /** A newer impression of the same track replaces the old one silently; capacity evictions are reported. */
    fun add(imp: Impression, onEvicted: (Impression) -> Unit) {
        byTrack[imp.trackKey]?.let { old -> fifo.remove(old) }
        fifo.addLast(imp)
        byTrack[imp.trackKey] = imp
        while (fifo.size > capacity) {
            val e = fifo.removeFirst()
            if (byTrack[e.trackKey] === e) byTrack.remove(e.trackKey)
            onEvicted(e)
        }
    }

    fun peek(trackKey: String): Impression? = byTrack[trackKey]

    /** Removes and returns the pending impression for [trackKey]. */
    fun resolve(trackKey: String): Impression? {
        val imp = byTrack.remove(trackKey) ?: return null
        fifo.remove(imp)
        return imp
    }

    /** Pops every impression older than [ignoreAfterMs] relative to [nowMs]. */
    fun drainExpired(nowMs: Long, sink: (Impression) -> Unit) {
        while (fifo.isNotEmpty() && nowMs - fifo.first().shownAtMs > ignoreAfterMs) {
            val e = fifo.removeFirst()
            if (byTrack[e.trackKey] === e) byTrack.remove(e.trackKey)
            sink(e)
        }
    }

    fun clear() { fifo.clear(); byTrack.clear() }
}

/** Exploration helpers: Thompson sampling over Beta arms and the classic UCB1 bonus (kept for the legacy API). */
object Exploration {
    /** UCB1-style count bonus, `alpha * sqrt(ln(N + 2) / (n + 1))`, clamped to 0..1. */
    fun ucbBonus(totalPulls: Int, armPulls: Int, alpha: Float = 0.28f): Float {
        val n = (totalPulls + 1).toDouble()
        val k = (armPulls + 1).toDouble()
        return (alpha * sqrt(ln(n + 1.0) / k)).toFloat().coerceIn(0f, 1f)
    }

    /** Draw from Beta(a, b), a, b >= 1, via two Gamma draws (Marsaglia and Tsang 2000). Deterministic per [rng]. */
    fun sampleBeta(rng: Random, a: Float, b: Float): Float {
        val x = sampleGamma(rng, a.toDouble())
        val y = sampleGamma(rng, b.toDouble())
        val s = x + y
        return if (s <= 0.0) 0.5f else (x / s).toFloat()
    }

    private fun sampleGamma(rng: Random, shape: Double): Double {
        val d = shape - 1.0 / 3.0
        val c = 1.0 / sqrt(9.0 * d)
        while (true) {
            var x: Double
            var v: Double
            do {
                x = rng.nextGaussian()
                v = 1.0 + c * x
            } while (v <= 0.0)
            v = v * v * v
            val u = rng.nextDouble()
            if (u < 1.0 - 0.0331 * x * x * x * x) return d * v
            if (ln(u) < 0.5 * x * x + d * (1.0 - v + ln(v))) return d * v
        }
    }

    /** Stable per-(seed, arm) generator so a draw does not depend on candidate order. */
    fun rngFor(seed: Long, armKey: String): Random {
        var h = seed xor (armKey.hashCode().toLong() * -7046029254386353131L)
        h = h xor (h ushr 33)
        h *= -49064778989728563L
        h = h xor (h ushr 29)
        return Random(h)
    }

    /** Beta posterior sample minus its mean, scaled to roughly 0..1, never negative. */
    fun thompsonBonus(seed: Long, armKey: String, successes: Float, failures: Float): Float {
        val a = 1f + successes
        val b = 1f + failures
        val theta = sampleBeta(rngFor(seed, armKey), a, b)
        val mean = a / (a + b)
        return ((theta - mean) * 2f).coerceIn(0f, 1f)
    }
}
