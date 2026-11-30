package com.spotify.clone.core.recommendation.feed

import com.spotify.clone.core.signals.ArmStats
import java.util.Random
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Thompson sampling over Home shelf order (BaRT style, McInerney et al. 2018).
 *
 * Each shelf is an arm with a Beta(1 + plays, 1 + ignored) posterior built from discounted impression and
 * outcome counts ([ArmStats]). One sample per arm gives the order. The result is a pure function of
 * (shelves, stats, seed): pass the daily seed to keep the page stable while the user watches it.
 */
object ShelfBandit {
    /** Share of refreshes in which an arm gets a guaranteed top slot, so no shelf starves. */
    const val MIN_EXPOSURE = 0.05

    /**
     * @param pinned shelves kept first, in the given order (Quick Picks, Recents).
     * @return [shelfIds] reordered, pinned first, then by sampled theta, highest first.
     */
    fun order(
        shelfIds: List<String>,
        stats: Map<String, ArmStats>,
        seed: Long,
        pinned: List<String> = emptyList()
    ): List<String> {
        val rnd = Random(seed)
        val head = pinned.filter { it in shelfIds }
        val theta = HashMap<String, Double>()
        for (id in shelfIds.sorted()) { // sorted: sample order must not depend on the caller's order
            val s = stats[id]
            val sampled = beta(1.0 + (s?.plays ?: 0.0), 1.0 + (s?.failures ?: 0.0), rnd)
            theta[id] = if (rnd.nextDouble() < MIN_EXPOSURE) 1.0 + rnd.nextDouble() else sampled
        }
        return head + shelfIds.filter { it !in head }.sortedByDescending { theta.getValue(it) }
    }

    private fun beta(a: Double, b: Double, rnd: Random): Double {
        val x = gamma(a, rnd)
        val y = gamma(b, rnd)
        return if (x + y <= 0.0) 0.5 else x / (x + y)
    }

    /** Marsaglia and Tsang (2000), shape >= 1 (our shapes always are). */
    private fun gamma(shape: Double, rnd: Random): Double {
        val d = shape - 1.0 / 3.0
        val c = 1.0 / sqrt(9.0 * d)
        while (true) {
            var x: Double
            var v: Double
            do {
                x = rnd.nextGaussian()
                v = 1.0 + c * x
            } while (v <= 0.0)
            v = v * v * v
            val u = rnd.nextDouble()
            if (u < 1.0 - 0.0331 * x.pow(4) || ln(u) < 0.5 * x * x + d * (1.0 - v + ln(v))) return d * v
        }
    }
}
