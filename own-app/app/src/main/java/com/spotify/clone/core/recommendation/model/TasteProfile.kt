package com.spotify.clone.core.recommendation.model

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.exp
import kotlin.math.pow

/** Exponential half-life decay shared by the profile. `v' = v * 0.5^(dt / H)`. */
object TasteDecay {
    const val MS_PER_DAY = 86_400_000.0
    const val PLAY_HALF_LIFE_DAYS = 21.0
    const val LIKE_HALF_LIFE_DAYS = 120.0
    const val CENTROID_HALF_LIFE_DAYS = 45.0
    const val ARM_DAILY_DISCOUNT = 0.97

    fun factor(dtMs: Long, halfLifeDays: Double): Float =
        if (dtMs <= 0L) 1f else 0.5.pow(dtMs / (MS_PER_DAY * halfLifeDays)).toFloat()

    /** Maps a raw (unbounded, >= 0) affinity to [0, 1) smoothly, no hard clamp: one like ~0.45, a heavy favourite ~0.9. */
    fun squash(raw: Float): Float = if (raw <= 0f) 0f else (1.0 - exp(-raw / 5.0)).toFloat()
}

/**
 * Immutable decayed score of one entity. Two accumulators: `play` (implicit signals, half-life 21 d, may go
 * negative after skips) and `like` (explicit positives, half-life 120 d). Replaced atomically, so readers
 * never lock.
 */
data class Affinity(val play: Float, val like: Float, val atMs: Long) {
    /** Decayed non-negative score at [nowMs]. Reads in the past of [atMs] are not decayed. */
    fun value(nowMs: Long): Float {
        val dt = nowMs - atMs
        val p = play * TasteDecay.factor(dt, TasteDecay.PLAY_HALF_LIFE_DAYS)
        val l = like * TasteDecay.factor(dt, TasteDecay.LIKE_HALF_LIFE_DAYS)
        return (p + l).coerceAtLeast(0f)
    }

    /** Decayed skip penalty in raw units (>= 0): how far the implicit accumulator is below zero. */
    fun negativity(nowMs: Long): Float =
        (-(play * TasteDecay.factor(nowMs - atMs, TasteDecay.PLAY_HALF_LIFE_DAYS))).coerceAtLeast(0f)

    /** Applies reward [r] at [nowMs]. Explicit positives go to the long accumulator, everything else to `play`. */
    fun plus(r: Float, explicitPositive: Boolean, undoLike: Boolean, nowMs: Long): Affinity {
        val dt = nowMs - atMs
        var p = play * TasteDecay.factor(dt, TasteDecay.PLAY_HALF_LIFE_DAYS)
        var l = like * TasteDecay.factor(dt, TasteDecay.LIKE_HALF_LIFE_DAYS)
        when {
            undoLike -> l = (l + r).coerceAtLeast(0f)
            explicitPositive && r > 0f -> l += r
            else -> p += r
        }
        return Affinity(p.coerceIn(-6f, 14f), l.coerceIn(0f, 24f), maxOf(atMs, nowMs))
    }

    companion object {
        val ZERO = Affinity(0f, 0f, 0L)
    }
}

/** Discounted Beta posterior over "a play from this arm is good". Replaced atomically. */
data class BetaArm(val successes: Float, val failures: Float, val atMs: Long) {
    fun decayed(nowMs: Long): BetaArm {
        val days = ((nowMs - atMs).coerceAtLeast(0L) / TasteDecay.MS_PER_DAY)
        val f = TasteDecay.ARM_DAILY_DISCOUNT.pow(days).toFloat()
        return BetaArm(successes * f, failures * f, maxOf(atMs, nowMs))
    }

    val alpha: Float get() = 1f + successes
    val beta: Float get() = 1f + failures
    val mean: Float get() = alpha / (alpha + beta)
    val pulls: Float get() = successes + failures
}

/** One unit-length taste centroid with its decayed mass (half-life 45 d). */
class Centroid(val vec: FloatArray, val mass: Float, val atMs: Long) {
    fun massAt(nowMs: Long): Float = mass * TasteDecay.factor(nowMs - atMs, TasteDecay.CENTROID_HALF_LIFE_DAYS)
}

/**
 * Mutable listener profile. Readers use the concurrent maps / volatile fields without any lock; every
 * mutator must be called under the engine's single write lock.
 */
class TasteProfile {
    val artists = ConcurrentHashMap<String, Affinity>()
    val genres = ConcurrentHashMap<String, Affinity>()
    val genreDaypart = ConcurrentHashMap<String, Affinity>()
    val tracks = ConcurrentHashMap<String, Affinity>()
    val arms = ConcurrentHashMap<String, BetaArm>()

    @Volatile
    var centroids: List<Centroid> = emptyList()

    @Volatile
    var events: Int = 0

    // -- reads -------------------------------------------------------------------------------------------

    fun artistRaw(key: String, nowMs: Long): Float = artists[key]?.value(nowMs) ?: 0f
    fun genreRaw(id: String, nowMs: Long): Float = genres[id]?.value(nowMs) ?: 0f
    fun trackRaw(key: String, nowMs: Long): Float = tracks[key]?.value(nowMs) ?: 0f
    fun contextRaw(genreId: String, part: DayPart, nowMs: Long): Float =
        genreDaypart[ctxKey(genreId, part)]?.value(nowMs) ?: 0f

    /** Best cosine of [vec] to any centroid, 0 when none, weighted down for centroids that have almost no mass left. */
    fun contentSimilarity(vec: FloatArray, nowMs: Long): Float {
        val cs = centroids
        var best = -1f
        for (c in cs) {
            if (c.massAt(nowMs) < 0.05f) continue
            val s = VecMath.dot(c.vec, vec)
            if (s > best) best = s
        }
        return if (best < 0f) 0f else best.coerceAtMost(1f)
    }

    // -- writes (caller holds the engine write lock) -----------------------------------------------------

    fun bumpArtist(key: String, r: Float, explicitPositive: Boolean, undoLike: Boolean, nowMs: Long) {
        if (key.isBlank()) return
        artists[key] = (artists[key] ?: Affinity.ZERO).plus(r, explicitPositive, undoLike, nowMs)
        if (artists.size > MAX_ARTISTS) evict(artists, (MAX_ARTISTS * 0.9).toInt(), nowMs)
    }

    fun bumpGenre(id: String, r: Float, explicitPositive: Boolean, undoLike: Boolean, nowMs: Long) {
        genres[id] = (genres[id] ?: Affinity.ZERO).plus(r, explicitPositive, undoLike, nowMs)
    }

    fun bumpContext(genreId: String, part: DayPart, r: Float, nowMs: Long) {
        val k = ctxKey(genreId, part)
        genreDaypart[k] = (genreDaypart[k] ?: Affinity.ZERO).plus(r, false, false, nowMs)
    }

    fun bumpTrack(key: String, r: Float, explicitPositive: Boolean, undoLike: Boolean, nowMs: Long) {
        tracks[key] = (tracks[key] ?: Affinity.ZERO).plus(r, explicitPositive, undoLike, nowMs)
        if (tracks.size > MAX_TRACKS) evict(tracks, (MAX_TRACKS * 0.85).toInt(), nowMs)
    }

    /** Seeds are priors on the long accumulator that decay like any other like. */
    fun seedArtist(key: String, value: Float, nowMs: Long) {
        if (key.isBlank()) return
        val cur = artists[key] ?: Affinity.ZERO
        artists[key] = Affinity(cur.play, maxOf(cur.like, value), maxOf(cur.atMs, nowMs))
    }

    fun seedGenre(id: String, value: Float, nowMs: Long) {
        val cur = genres[id] ?: Affinity.ZERO
        genres[id] = Affinity(cur.play, maxOf(cur.like, value), maxOf(cur.atMs, nowMs))
    }

    /** Online spherical leader/k-means step on the multi-centroid profile. Only positive rewards move centroids. */
    fun updateCentroids(vec: FloatArray, r: Float, nowMs: Long) {
        if (r <= 0f) return
        val cur = centroids
        var bestIdx = -1
        var bestSim = -1f
        for (i in cur.indices) {
            val s = VecMath.dot(cur[i].vec, vec)
            if (s > bestSim) { bestSim = s; bestIdx = i }
        }
        val next = ArrayList<Centroid>(cur)
        val join = bestIdx >= 0 && bestSim >= CENTROID_JOIN
        when {
            join -> next[bestIdx] = merge(cur[bestIdx], vec, r, nowMs)
            cur.size < MAX_CENTROIDS -> next.add(Centroid(vec.copyOf(), r, nowMs))
            else -> {
                // all slots taken and nothing close: replace the weakest slot if it has faded, else absorb into the nearest
                var weakest = 0
                for (i in cur.indices) if (cur[i].massAt(nowMs) < cur[weakest].massAt(nowMs)) weakest = i
                if (cur[weakest].massAt(nowMs) < 1.5f) next[weakest] = Centroid(vec.copyOf(), r, nowMs)
                else next[bestIdx] = merge(cur[bestIdx], vec, r, nowMs)
            }
        }
        centroids = next
    }

    private fun merge(c: Centroid, vec: FloatArray, r: Float, nowMs: Long): Centroid {
        val m = c.massAt(nowMs)
        val sum = FloatArray(vec.size)
        for (i in sum.indices) sum[i] = c.vec[i] * m + vec[i] * r
        return Centroid(VecMath.normalized(sum), (m + r).coerceAtMost(60f), maxOf(c.atMs, nowMs))
    }

    fun armSuccess(armKey: String, success: Boolean, nowMs: Long) {
        val cur = (arms[armKey] ?: BetaArm(0f, 0f, nowMs)).decayed(nowMs)
        arms[armKey] = if (success) cur.copy(successes = cur.successes + 1f) else cur.copy(failures = cur.failures + 1f)
    }

    fun clear() {
        artists.clear(); genres.clear(); genreDaypart.clear(); tracks.clear(); arms.clear()
        centroids = emptyList()
        events = 0
    }

    private fun evict(map: ConcurrentHashMap<String, Affinity>, target: Int, nowMs: Long) {
        if (map.size <= target) return
        val sorted = map.entries.sortedBy { it.value.value(nowMs) }
        var drop = map.size - target
        for (e in sorted) {
            if (drop-- <= 0) break
            map.remove(e.key)
        }
    }

    companion object {
        const val MAX_ARTISTS = 400
        const val MAX_TRACKS = 2_000
        const val MAX_CENTROIDS = 4
        const val CENTROID_JOIN = 0.55f

        fun ctxKey(genreId: String, part: DayPart): String = genreId + '#' + part.ordinal
    }
}
