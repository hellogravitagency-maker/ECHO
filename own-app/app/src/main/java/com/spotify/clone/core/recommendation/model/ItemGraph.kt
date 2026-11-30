package com.spotify.clone.core.recommendation.model

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow
import kotlin.math.sqrt

/** Serialisable form of one graph row (neighbours sorted by weight, strongest first). */
class GraphRowDump(val key: String, val degree: Float, val neighborKeys: List<String>, val neighborWeights: FloatArray)

/**
 * Sparse item-item co-occurrence graph (works for tracks and for artists).
 *
 * Edges come from sessions, playlists and like batches: every positive event is paired with the previous
 * positive events of its session inside a small window, weight `sqrt(r_a * r_b) / distance`. Association
 * is the shrunk cosine `w_ab / sqrt(deg_a * deg_b) * w_ab / (w_ab + K)`, so a single co-play is a weak
 * hint and repeated evidence grows towards 1. At most [maxNeighbors] neighbours per item are kept, at most
 * [maxItems] items. A global forgetting factor is applied once per day by [decayAll].
 *
 * Concurrency: rows are immutable and held in a [ConcurrentHashMap], so reads never lock. Writers are
 * serialised by [writeLock].
 */
class ItemGraph(
    private val maxItems: Int = 2_500,
    private val maxNeighbors: Int = 40,
    private val shrinkK: Float = 1.5f
) {
    /** Immutable row: neighbour weights and the item's total degree (all weight ever added, decayed). */
    class Row(val neighbors: Map<String, Float>, val degree: Float)

    private val rows = ConcurrentHashMap<String, Row>()
    private val writeLock = Any()

    val size: Int get() = rows.size

    fun row(key: String): Row? = rows[key]

    /** Raw edge weight between [a] and [b] (0 when absent). */
    fun weight(a: String, b: String): Float = rows[a]?.neighbors?.get(b) ?: 0f

    /** Shrunk cosine association in 0..1. */
    fun score(a: String, b: String): Float {
        if (a == b) return 0f
        val ra = rows[a] ?: return 0f
        val w = ra.neighbors[b] ?: return 0f
        val rb = rows[b] ?: return 0f
        return association(w, ra.degree, rb.degree)
    }

    /** Same as [score] when both rows are already at hand (rank hot path). */
    fun association(w: Float, degA: Float, degB: Float): Float {
        if (w <= 0f || degA <= 0f || degB <= 0f) return 0f
        val cos = (w / sqrt(degA * degB)).coerceAtMost(1f)
        return (cos * (w / (w + shrinkK))).coerceIn(0f, 1f)
    }

    /** Top [k] neighbours of [key] by association, strongest first. */
    fun neighbors(key: String, k: Int): List<Pair<String, Float>> {
        val r = rows[key] ?: return emptyList()
        return r.neighbors.entries
            .map { it.key to score(key, it.key) }
            .sortedByDescending { it.second }
            .take(k)
    }

    fun addEdge(a: String, b: String, w: Float) {
        if (a == b || w <= 0f || a.isEmpty() || b.isEmpty()) return
        synchronized(writeLock) {
            bump(a, b, w)
            bump(b, a, w)
            if (rows.size > maxItems) trimItems()
        }
    }

    /** Adds window edges for the ordered [keys] with per-item rewards. */
    fun addSequence(keys: List<String>, rewards: FloatArray?, window: Int = 4, scale: Float = 1f) {
        synchronized(writeLock) {
            for (i in keys.indices) {
                val ri = rewards?.getOrNull(i) ?: 1f
                for (d in 1..window) {
                    val j = i - d
                    if (j < 0) break
                    val a = keys[i]
                    val b = keys[j]
                    if (a == b) continue
                    val rj = rewards?.getOrNull(j) ?: 1f
                    val w = sqrt((ri.coerceAtLeast(0f) * rj.coerceAtLeast(0f))) * scale / d
                    if (w > 0f) { bump(a, b, w); bump(b, a, w) }
                }
            }
            if (rows.size > maxItems) trimItems()
        }
    }

    /** Multiplies every weight by [factor] (0..1) and drops edges that fell below a small floor. */
    fun decayAll(factor: Float) {
        if (factor >= 0.9999f) return
        synchronized(writeLock) {
            for ((k, r) in rows.entries.toList()) {
                val nm = HashMap<String, Float>(r.neighbors.size)
                for ((nk, w) in r.neighbors) {
                    val nw = w * factor
                    if (nw >= 0.02f) nm[nk] = nw
                }
                if (nm.isEmpty()) rows.remove(k) else rows[k] = Row(nm, r.degree * factor)
            }
        }
    }

    fun clear() = synchronized(writeLock) { rows.clear() }

    fun export(): List<GraphRowDump> = rows.entries.map { (k, r) ->
        val sorted = r.neighbors.entries.sortedByDescending { it.value }
        GraphRowDump(k, r.degree, sorted.map { it.key }, FloatArray(sorted.size) { sorted[it].value })
    }

    fun import(dump: List<GraphRowDump>) = synchronized(writeLock) {
        rows.clear()
        for (d in dump) {
            val m = HashMap<String, Float>(d.neighborKeys.size)
            for (i in d.neighborKeys.indices) m[d.neighborKeys[i]] = d.neighborWeights[i]
            rows[d.key] = Row(m, d.degree)
        }
    }

    private fun bump(a: String, b: String, w: Float) {
        val old = rows[a]
        val nm = HashMap<String, Float>((old?.neighbors?.size ?: 0) + 1)
        if (old != null) nm.putAll(old.neighbors)
        nm[b] = (nm[b] ?: 0f) + w
        if (nm.size > maxNeighbors) {
            var minK: String? = null
            var minW = Float.MAX_VALUE
            for ((k, v) in nm) if (k != b && v < minW) { minW = v; minK = k }
            if (minK != null) nm.remove(minK)
        }
        rows[a] = Row(nm, (old?.degree ?: 0f) + w)
    }

    private fun trimItems() {
        val target = (maxItems * 0.9).toInt()
        val sorted = rows.entries.sortedBy { it.value.degree }
        var drop = rows.size - target
        for (e in sorted) {
            if (drop-- <= 0) break
            rows.remove(e.key)
        }
        // neighbour references to removed items are harmless: lookups of a missing row score 0
    }

    companion object {
        /** Per-day forgetting with a 90 day half-life. */
        fun dailyFactor(days: Double): Float = 0.5.pow(days / 90.0).toFloat()
    }
}
