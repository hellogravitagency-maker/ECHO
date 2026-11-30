package com.spotify.clone.core.recommendation.model

import java.util.Random
import kotlin.math.sqrt

/** One pseudo-user of the factorisation: a listening session, a playlist or a like batch. */
class SparseRow(val keys: List<String>, val rewards: FloatArray)

data class AlsParams(
    val rank: Int = 16,
    val iterations: Int = 6,
    val lambda: Float = 0.1f,
    /** Confidence `c = 1 + alpha * r` for observed (positive reward) cells (Hu, Koren, Volinsky 2008). */
    val alpha: Float = 12f,
    val seed: Long = 11L,
    val minRows: Int = 5,
    val minItems: Int = 8
)

/** Immutable trained model: unit-agnostic item factors, flat `n * rank`. */
class AlsModel(
    val rank: Int,
    val keys: Array<String>,
    val factors: FloatArray,
    val lambda: Float,
    val alpha: Float,
    /** `Y^T Y` (rank x rank), used by fold-in. */
    internal val yty: DoubleArray
) {
    private val index: Map<String, Int> = HashMap<String, Int>(keys.size * 2).also { m -> keys.forEachIndexed { i, k -> m[k] = i } }

    val itemCount: Int get() = keys.size

    companion object {
        /** Re-creates a model from persisted factors (recomputes the Gram matrix). */
        fun rebuild(rank: Int, keys: Array<String>, factors: FloatArray, lambda: Float, alpha: Float): AlsModel {
            val g = DoubleArray(rank * rank)
            for (i in keys.indices) for (p in 0 until rank) {
                val yp = factors[i * rank + p].toDouble()
                for (q in 0 until rank) g[p * rank + q] += yp * factors[i * rank + q]
            }
            return AlsModel(rank, keys, factors, lambda, alpha, g)
        }
    }

    fun indexOf(key: String): Int = index[key] ?: -1

    fun contains(key: String): Boolean = index.containsKey(key)

    /** Cosine between two item factors, 0 when unknown. */
    fun similarity(a: String, b: String): Float {
        val ia = indexOf(a)
        val ib = indexOf(b)
        if (ia < 0 || ib < 0) return 0f
        var d = 0f
        var na = 0f
        var nb = 0f
        for (f in 0 until rank) {
            val x = factors[ia * rank + f]
            val y = factors[ib * rank + f]
            d += x * y; na += x * x; nb += y * y
        }
        if (na <= 1e-12f || nb <= 1e-12f) return 0f
        return d / (sqrt(na) * sqrt(nb))
    }

    /** Predicted preference of [userVec] for item [key] (the model's `x . y`, target 1 for liked). */
    fun predict(userVec: FloatArray, key: String): Float {
        val i = indexOf(key)
        if (i < 0) return 0f
        var d = 0f
        for (f in 0 until rank) d += userVec[f] * factors[i * rank + f]
        return d
    }

    /**
     * Folds a new pseudo-user into the model without retraining: solves the user half-step of ALS with the
     * fixed item factors. Unknown items are ignored; returns null when none is known.
     */
    fun foldIn(items: List<Pair<String, Float>>): FloatArray? {
        val k = rank
        val a = DoubleArray(k * k)
        val b = DoubleArray(k)
        System.arraycopy(yty, 0, a, 0, a.size)
        for (d in 0 until k) a[d * k + d] += lambda.toDouble()
        var used = 0
        for ((key, r) in items) {
            val i = indexOf(key)
            if (i < 0 || r <= 0f) continue
            used++
            val c = 1.0 + alpha * r
            for (p in 0 until k) {
                val yp = factors[i * k + p].toDouble()
                b[p] += c * yp
                val cm1yp = (c - 1.0) * yp
                for (q in 0 until k) a[p * k + q] += cm1yp * factors[i * k + q]
            }
        }
        if (used == 0) return null
        val x = ImplicitAls.solveSpd(a, b, k) ?: return null
        return FloatArray(k) { x[it].toFloat() }
    }
}

/**
 * Lightweight implicit-feedback ALS (Hu, Koren, Volinsky 2008) over session-as-user rows. With a single
 * listener a user-by-item factorisation is meaningless, so sessions and playlists play the role of users
 * and the item factors become an Item2Vec-style embedding (Levy and Goldberg 2014 relate this family to
 * PMI factorisation).
 *
 * Each half-step solves one `rank x rank` normal equation per row via Cholesky; with rank 16, 300 rows and
 * 3,000 items a full run is well under a second. Warm start from a previous model makes retrains cheap
 * (2-3 iterations are enough). Pure and deterministic for a fixed seed; run it on Dispatchers.Default.
 */
object ImplicitAls {

    /**
     * @param onIteration called after every full iteration with the objective value (monotonically
     *        non-increasing for exact ALS), used by tests and diagnostics.
     * @return null when there is too little data (see [AlsParams.minRows], [AlsParams.minItems]).
     */
    fun fit(
        rows: List<SparseRow>,
        params: AlsParams = AlsParams(),
        previous: AlsModel? = null,
        onIteration: ((iteration: Int, loss: Double) -> Unit)? = null
    ): AlsModel? {
        val k = params.rank
        // index items
        val itemIndex = LinkedHashMap<String, Int>()
        val usable = ArrayList<SparseRow>()
        for (r in rows) {
            var n = 0
            for (i in r.keys.indices) if ((r.rewards.getOrNull(i) ?: 1f) > 0f) n++
            if (n >= 2) usable.add(r)
        }
        for (r in usable) for (i in r.keys.indices) {
            if ((r.rewards.getOrNull(i) ?: 1f) > 0f) itemIndex.getOrPut(r.keys[i]) { itemIndex.size }
        }
        if (usable.size < params.minRows || itemIndex.size < params.minItems) return null

        val nU = usable.size
        val nI = itemIndex.size
        // CSR both ways (merge duplicate cells by summing reward)
        val userItems = Array(nU) { IntArray(0) }
        val userConf = Array(nU) { FloatArray(0) }
        val itemUsersTmp = Array(nI) { ArrayList<Int>() }
        val itemConfTmp = Array(nI) { ArrayList<Float>() }
        for (u in 0 until nU) {
            val cell = LinkedHashMap<Int, Float>()
            val row = usable[u]
            for (i in row.keys.indices) {
                val r = row.rewards.getOrNull(i) ?: 1f
                if (r <= 0f) continue
                val idx = itemIndex[row.keys[i]] ?: continue
                cell[idx] = (cell[idx] ?: 0f) + r
            }
            userItems[u] = cell.keys.toIntArray()
            userConf[u] = FloatArray(cell.size)
            var j = 0
            for ((idx, r) in cell) {
                val c = 1f + params.alpha * r
                userConf[u][j++] = c
                itemUsersTmp[idx].add(u)
                itemConfTmp[idx].add(c)
            }
        }
        val itemUsers = Array(nI) { itemUsersTmp[it].toIntArray() }
        val itemConf = Array(nI) { i -> FloatArray(itemConfTmp[i].size) { itemConfTmp[i][it] } }

        val keys = Array(nI) { "" }
        for ((key, i) in itemIndex) keys[i] = key

        // init item factors: warm start where possible, deterministic noise otherwise
        val y = Array(nI) { DoubleArray(k) }
        for (i in 0 until nI) {
            val prevIdx = previous?.takeIf { it.rank == k }?.indexOf(keys[i]) ?: -1
            if (prevIdx >= 0) {
                for (f in 0 until k) y[i][f] = previous!!.factors[prevIdx * k + f].toDouble()
            } else {
                val rng = Random(params.seed xor (keys[i].hashCode().toLong() * 0x9E3779B97F4A7C15uL.toLong()))
                for (f in 0 until k) y[i][f] = rng.nextGaussian() * 0.1
            }
        }
        val x = Array(nU) { DoubleArray(k) }

        for (it in 1..params.iterations) {
            solveSide(x, y, userItems, userConf, k, params.lambda.toDouble())
            solveSide(y, x, itemUsers, itemConf, k, params.lambda.toDouble())
            onIteration?.invoke(it, loss(x, y, userItems, userConf, params.lambda.toDouble()))
        }

        val flat = FloatArray(nI * k)
        for (i in 0 until nI) for (f in 0 until k) flat[i * k + f] = y[i][f].toFloat()
        return AlsModel(k, keys, flat, params.lambda, params.alpha, gram(y, k))
    }

    /** Objective: sum over all cells `c (p - x.y)^2` + lambda (|X|^2 + |Y|^2), unobserved cells have p=0, c=1. */
    fun loss(
        x: Array<DoubleArray>,
        y: Array<DoubleArray>,
        userItems: Array<IntArray>,
        userConf: Array<FloatArray>,
        lambda: Double
    ): Double {
        val k = if (x.isNotEmpty()) x[0].size else 0
        // sum over all cells (x.y)^2 = trace((X^T X)(Y^T Y))
        val xtx = gram(x, k)
        val yty = gram(y, k)
        var all = 0.0
        for (i in 0 until k * k) all += xtx[i] * yty[i]
        // correct observed cells: c(1-s)^2 - s^2
        var corr = 0.0
        for (u in x.indices) {
            val items = userItems[u]
            for (j in items.indices) {
                var s = 0.0
                val yi = y[items[j]]
                for (f in 0 until k) s += x[u][f] * yi[f]
                val c = userConf[u][j].toDouble()
                corr += c * (1 - s) * (1 - s) - s * s
            }
        }
        var reg = 0.0
        for (r in x) for (v in r) reg += v * v
        for (r in y) for (v in r) reg += v * v
        return all + corr + lambda * reg
    }

    private fun gram(m: Array<DoubleArray>, k: Int): DoubleArray {
        val g = DoubleArray(k * k)
        for (row in m) for (p in 0 until k) {
            val rp = row[p]
            for (q in 0 until k) g[p * k + q] += rp * row[q]
        }
        return g
    }

    /** Solves every row of [target] given fixed [fixed] factors and the sparse adjacency of [target] rows. */
    private fun solveSide(
        target: Array<DoubleArray>,
        fixed: Array<DoubleArray>,
        adj: Array<IntArray>,
        conf: Array<FloatArray>,
        k: Int,
        lambda: Double
    ) {
        val base = gram(fixed, k)
        val a = DoubleArray(k * k)
        val b = DoubleArray(k)
        for (r in target.indices) {
            System.arraycopy(base, 0, a, 0, a.size)
            java.util.Arrays.fill(b, 0.0)
            for (d in 0 until k) a[d * k + d] += lambda
            val items = adj[r]
            for (j in items.indices) {
                val f = fixed[items[j]]
                val c = conf[r][j].toDouble()
                for (p in 0 until k) {
                    b[p] += c * f[p]
                    val cm = (c - 1.0) * f[p]
                    for (q in 0 until k) a[p * k + q] += cm * f[q]
                }
            }
            val sol = solveSpd(a.copyOf(), b.copyOf(), k)
            if (sol != null) System.arraycopy(sol, 0, target[r], 0, k)
        }
    }

    /** Cholesky solve of `A x = b` for symmetric positive definite [a] (row-major, destroyed). */
    internal fun solveSpd(a: DoubleArray, b: DoubleArray, k: Int): DoubleArray? {
        // in-place lower Cholesky
        for (i in 0 until k) {
            for (j in 0..i) {
                var sum = a[i * k + j]
                for (p in 0 until j) sum -= a[i * k + p] * a[j * k + p]
                if (i == j) {
                    if (sum <= 1e-12) return null
                    a[i * k + i] = sqrt(sum)
                } else {
                    a[i * k + j] = sum / a[j * k + j]
                }
            }
        }
        val z = DoubleArray(k)
        for (i in 0 until k) {
            var s = b[i]
            for (p in 0 until i) s -= a[i * k + p] * z[p]
            z[i] = s / a[i * k + i]
        }
        val x = DoubleArray(k)
        for (i in k - 1 downTo 0) {
            var s = z[i]
            for (p in i + 1 until k) s -= a[p * k + i] * x[p]
            x[i] = s / a[i * k + i]
        }
        return x
    }
}
