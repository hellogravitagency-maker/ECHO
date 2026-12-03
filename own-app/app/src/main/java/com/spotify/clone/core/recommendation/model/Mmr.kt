package com.spotify.clone.core.recommendation.model

/**
 * Maximal Marginal Relevance re-ranking (Carbonell and Goldstein 1998), incremental form.
 *
 * Naive MMR recomputes `max sim(candidate, selected)` over all selected items at every step, O(n^2 k).
 * Here a `maxSim[]` array is updated once per pick against the newly selected item only, so the cost is
 * O(n k) similarity evaluations. Only the best [maxPool] candidates by base score take part (the rest are
 * appended in score order), which bounds the cost for callers that ask for the whole pool.
 *
 * Objective for candidate i: `lambda * s_i - (1 - lambda) * maxSim_i - artistPenalty(count of its artist)`,
 * with base scores min-max normalised to 0..1 over the pool so `lambda` keeps its meaning whatever the
 * score scale is.
 */
object Mmr {
    const val DEFAULT_MAX_POOL = 250

    /** Soft artist cap used by the old model: 0 / 0.08 / 0.35 for the first / second / third+ pick of one artist. */
    fun artistPenalty(alreadySelected: Int): Double = when {
        alreadySelected >= 2 -> 0.35
        alreadySelected == 1 -> 0.08
        else -> 0.0
    }

    /**
     * @param scores base relevance per item (any scale).
     * @param vecs unit vectors per item, `null` = unknown (similarity 0).
     * @param groups artist (or album) group id per item, ids need not be dense.
     * @return indices of the chosen items in rank order, size `min(k, n)`.
     */
    fun rerank(
        scores: DoubleArray,
        vecs: Array<FloatArray?>,
        groups: IntArray,
        k: Int,
        lambda: Double,
        maxPool: Int = DEFAULT_MAX_POOL
    ): IntArray {
        val n = scores.size
        if (k <= 0 || n == 0) return IntArray(0)
        val safeScores = DoubleArray(n) { i -> scores[i].let { if (it.isFinite()) it else 0.0 } }
        val order = (0 until n).sortedWith(compareByDescending<Int> { safeScores[it] }.thenBy { it })
        val m = minOf(n, maxPool.coerceAtLeast(1))
        val pool = IntArray(m) { order[it] }
        val want = minOf(k, n)
        val head = minOf(want, m)

        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        for (i in pool) { lo = minOf(lo, safeScores[i]); hi = maxOf(hi, safeScores[i]) }
        val span = hi - lo
        val norm = DoubleArray(m) { if (span < 1e-12) 1.0 else (safeScores[pool[it]] - lo) / span }

        val maxSim = DoubleArray(m)
        val taken = BooleanArray(m)
        val groupCount = HashMap<Int, Int>()
        val out = IntArray(want)
        val lam = lambda.coerceIn(0.0, 1.0)

        for (step in 0 until head) {
            var best = -1
            var bestVal = Double.NEGATIVE_INFINITY
            for (p in 0 until m) {
                if (taken[p]) continue
                val pen = artistPenalty(groupCount[groups[pool[p]]] ?: 0)
                val v = lam * norm[p] - (1.0 - lam) * maxSim[p] - pen
                if (v.isFinite() && (best < 0 || v > bestVal)) { bestVal = v; best = p }
            }
            if (best < 0) break
            taken[best] = true
            val chosen = pool[best]
            out[step] = chosen
            groupCount[groups[chosen]] = (groupCount[groups[chosen]] ?: 0) + 1
            val cv = vecs[chosen]
            if (cv != null) {
                for (p in 0 until m) {
                    if (taken[p]) continue
                    val ov = vecs[pool[p]] ?: continue
                    val s = VecMath.dot(cv, ov).toDouble()
                    if (s > maxSim[p]) maxSim[p] = s
                }
            }
        }
        if (want > head) {
            var w = head
            val inPool = BooleanArray(n)
            for (i in pool) inPool[i] = true
            for (idx in order) {
                if (w >= want) break
                if (!inPool[idx]) out[w++] = idx
            }
        }
        return out
    }
}

/** Greedy artist spreading for display lists: keeps relative order but avoids adjacent same-artist items when possible. */
object ArtistSpread {
    fun <T> spread(items: List<T>, groupOf: (T) -> Int): List<T> {
        if (items.size <= 2) return items
        val remaining = ArrayList(items)
        val out = ArrayList<T>(items.size)
        var last = Int.MIN_VALUE
        while (remaining.isNotEmpty()) {
            var pick = remaining.indexOfFirst { groupOf(it) != last }
            if (pick < 0) pick = 0
            val it = remaining.removeAt(pick)
            out.add(it)
            last = groupOf(it)
        }
        return out
    }
}
