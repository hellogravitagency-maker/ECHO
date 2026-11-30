package com.spotify.clone.core.recommendation.model

import java.util.Random

/**
 * Spherical k-means (Dhillon and Modha 2001): clusters unit vectors by cosine, centroids are re-normalised
 * weighted sums. Deterministic for a fixed `seed`: the first centre is the heaviest point, the others are
 * picked k-means++ style from a seeded generator, ties break on the lower index.
 */
object SphericalKMeans {
    class Result(
        val centroids: Array<FloatArray>,
        val assignments: IntArray,
        val iterations: Int,
        /** Weighted sum of cosines to assigned centroids (higher is tighter). */
        val objective: Double
    )

    /**
     * @param points any vectors; they are normalised internally (zero vectors stay zero and join cluster 0).
     * @param weights per point importance, null = all 1.
     * @param init optional warm-start centroids (size must equal the effective k), used by Daily Mix so that
     *        "Mix 1" stays near "Mix 1" from one day to the next.
     */
    fun cluster(
        points: List<FloatArray>,
        weights: FloatArray? = null,
        k: Int,
        maxIter: Int = 12,
        seed: Long = 7L,
        init: List<FloatArray>? = null
    ): Result {
        val n = points.size
        val kk = k.coerceIn(1, maxOf(1, n))
        if (n == 0) return Result(emptyArray(), IntArray(0), 0, 0.0)
        val unit = Array(n) { VecMath.normalized(points[it]) }
        val w = FloatArray(n) { weights?.getOrNull(it)?.coerceAtLeast(0f) ?: 1f }
        val dim = unit[0].size

        val centroids: Array<FloatArray> =
            if (init != null && init.size == kk && init.all { it.size == dim }) Array(kk) { VecMath.normalized(init[it]) }
            else seed(unit, w, kk, seed)

        val assign = IntArray(n) { -1 }
        var iters = 0
        for (it in 1..maxIter) {
            iters = it
            var changed = false
            for (i in 0 until n) {
                var best = 0
                var bestSim = -2f
                for (c in 0 until kk) {
                    val s = VecMath.dot(unit[i], centroids[c])
                    if (s > bestSim) { bestSim = s; best = c }
                }
                if (assign[i] != best) { assign[i] = best; changed = true }
            }
            val sums = Array(kk) { FloatArray(dim) }
            val mass = FloatArray(kk)
            for (i in 0 until n) {
                val c = assign[i]
                mass[c] += w[i]
                val u = unit[i]
                val s = sums[c]
                for (d in 0 until dim) s[d] += u[d] * w[i]
            }
            for (c in 0 until kk) {
                if (mass[c] > 0f && VecMath.norm(sums[c]) > 1e-9f) {
                    centroids[c] = VecMath.normalized(sums[c])
                } else {
                    // empty cluster: re-seed on the point that fits its centroid worst
                    var worst = 0
                    var worstVal = Float.NEGATIVE_INFINITY
                    for (i in 0 until n) {
                        val v = (1f - VecMath.dot(unit[i], centroids[assign[i]])) * (w[i] + 1e-6f)
                        if (v > worstVal) { worstVal = v; worst = i }
                    }
                    centroids[c] = unit[worst].copyOf()
                    changed = true
                }
            }
            if (!changed) break
        }
        var obj = 0.0
        for (i in 0 until n) obj += w[i] * VecMath.dot(unit[i], centroids[assign[i]])
        return Result(centroids, assign, iters, obj)
    }

    private fun seed(unit: Array<FloatArray>, w: FloatArray, k: Int, seed: Long): Array<FloatArray> {
        val n = unit.size
        val rng = Random(seed)
        val chosen = ArrayList<Int>(k)
        var first = 0
        for (i in 1 until n) if (w[i] > w[first]) first = i
        chosen.add(first)
        val dist = DoubleArray(n) { 1.0 - VecMath.dot(unit[it], unit[first]).toDouble() }
        while (chosen.size < k) {
            var total = 0.0
            for (i in 0 until n) { if (i !in chosen) total += (dist[i].coerceAtLeast(0.0) * dist[i]) * (w[i] + 1e-6) }
            var pick = -1
            if (total > 1e-12) {
                var r = rng.nextDouble() * total
                for (i in 0 until n) {
                    if (i in chosen) continue
                    r -= (dist[i].coerceAtLeast(0.0) * dist[i]) * (w[i] + 1e-6)
                    if (r <= 0.0) { pick = i; break }
                }
            }
            if (pick < 0) { pick = (0 until n).firstOrNull { it !in chosen } ?: chosen.last() }
            chosen.add(pick)
            for (i in 0 until n) dist[i] = minOf(dist[i], 1.0 - VecMath.dot(unit[i], unit[pick]).toDouble())
        }
        return Array(k) { unit[chosen[it]].copyOf() }
    }
}
