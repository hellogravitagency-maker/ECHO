package com.spotify.clone.core.recommendation.model

import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.MusicMood
import com.spotify.clone.core.model.Track
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/*
 * Public contract of the on-device taste model (WP2).
 *
 * Feed builders, the player and the signal layer code against THIS file only. The implementation is
 * [OnDeviceTasteModel]; `EchoTasteMlModel` is the legacy facade that delegates to it.
 *
 * Threading: every read (`rank`, `snapshot`, affinity getters) is lock-free and safe on any thread. `rank`
 * is CPU-bound (about 1 ms per 10 candidates warm), so call the suspend variant, which hops to
 * Dispatchers.Default. Writes (`recordOutcome`) are cheap (well under 1 ms) and safe from any thread.
 */

/** Coarse time of day. Mirrors `TimeOfDayBucket` of the engine without depending on it. */
enum class DayPart(val label: String) {
    MORNING("Morning Flow"), AFTERNOON("Afternoon Focus"), EVENING("Evening Energy"), NIGHT("Late Night");

    companion object {
        fun ofHour(hour: Int): DayPart = when (hour) {
            in 5..11 -> MORNING
            in 12..16 -> AFTERNOON
            in 17..21 -> EVENING
            else -> NIGHT
        }

        fun now(): DayPart = ofHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
    }
}

/**
 * What happened to a track. Default rewards equal the audit table (6.3) and the rewards of
 * `core.signals.PlayOutcome` / `core.signals.ExplicitSignal`, see [SignalAdapters].
 */
enum class OutcomeKind(val defaultReward: Float, val explicit: Boolean = false) {
    /** A play started. Weak engagement signal, never trains the ranker on its own. */
    PLAY_START(0.3f),
    LISTEN_PARTIAL(0.1f),
    LISTEN_GOOD(0.6f),
    COMPLETION(1.0f),
    REPEAT(1.5f),
    SKIP_EARLY(-1.0f),
    LIKE(3.0f, explicit = true),
    UNLIKE(-3.0f, explicit = true),
    ADD_TO_PLAYLIST(2.0f, explicit = true),
    ADD_TO_QUEUE(0.8f),
    DISMISS(-3.0f, explicit = true),
    LYRICS_DWELL(0.3f)
}

/**
 * Result of one play or explicit action.
 *
 * @param reward overrides [OutcomeKind.defaultReward] when the signal layer already computed one.
 * @param sessionId optional session label. Sessions are also split automatically after 30 minutes of silence.
 */
data class TrackOutcome(
    val track: Track,
    val kind: OutcomeKind,
    val atMs: Long = System.currentTimeMillis(),
    val reward: Float = kind.defaultReward,
    val daypart: DayPart? = null,
    val sessionId: String? = null,
    val contextId: String? = null
)

/** Ranking context. `seed` makes exploration reproducible (pass the daily seed to keep a feed stable all day). */
data class RankContext(
    val favorites: List<Track> = emptyList(),
    val recentlyPlayed: List<Track> = emptyList(),
    val daypart: DayPart = DayPart.now(),
    val nowMs: Long = System.currentTimeMillis(),
    val seed: Long = 0L,
    val preferredLanguages: Set<String> = emptySet(),
    val preferredGenres: Set<MusicGenre> = emptySet(),
    val preferredArtists: Set<String> = emptySet(),
    val preferredMoods: Set<MusicMood> = emptySet()
)

/**
 * Exploration policy. Thompson sampling over per-genre Beta posteriors plus `epsilon` of the slots filled
 * with high-novelty candidates. `strength` 0 disables the bonus, `enabled = false` disables everything.
 */
data class ExploreConfig(
    val enabled: Boolean = true,
    val strength: Float = 0.28f,
    val epsilon: Float = 0.1f
)

/**
 * @param candidates deduplicated by [TrackKey] inside the model; callers filter junk beforehand.
 * @param diversity MMR lambda, 1.0 = pure relevance. Artist cap 2 is applied as a soft penalty.
 * @param shelfId when non-null the returned (shown) items are logged as impressions with their feature
 *        vectors, so the ranker later trains on real outcomes and ignored impressions (negatives).
 */
data class RankRequest(
    val candidates: List<Track>,
    val context: RankContext = RankContext(),
    val limit: Int = 12,
    val explore: ExploreConfig = ExploreConfig(),
    val diversity: Float = 0.74f,
    val shelfId: String? = null
)

/**
 * @param score ranking score: calibrated probability plus exploration bonus plus penalties.
 * @param reasons human readable, most important first; never contains a fake percentage.
 * @param probability calibrated P(enjoy) from the logistic ranker, 0..1.
 * @param similarity content similarity to the closest taste centroid, 0..1.
 * @param graphBoost item/artist graph association with the anchors, 0..1.
 * @param exploration Thompson exploration bonus that was added to [score].
 */
data class ScoredTrack(
    val track: Track,
    val score: Double,
    val reasons: List<String>,
    val probability: Float = 0f,
    val similarity: Float = 0f,
    val graphBoost: Float = 0f,
    val exploration: Float = 0f
)

/** Immutable read-only summary of the model, for diagnostics and the stats screen. */
data class TasteSnapshot(
    val schemaVersion: Int,
    val events: Int,
    val topArtists: List<Pair<String, Float>>,
    val topGenres: List<Pair<String, Float>>,
    val centroids: Int,
    val graphItems: Int,
    val sessions: Int,
    val alsItems: Int,
    val rankerSteps: Int,
    val rankerWeights: Map<String, Float>
)

interface TasteModel {
    /** Ranks off the main thread. Result size is `min(limit, distinct candidates)`. */
    suspend fun rank(request: RankRequest): List<ScoredTrack>

    /** Learns from one outcome. Cheap, thread-safe, never blocks readers. */
    fun recordOutcome(outcome: TrackOutcome)

    /**
     * Records a user playlist, album or liked batch as one pseudo-session for the item graph and ALS
     * (items in the given order, equal weight).
     */
    fun recordCollection(tracks: List<Track>, nowMs: Long = System.currentTimeMillis())

    fun snapshot(): TasteSnapshot
}

/**
 * Normalised identity keys, memoised, regex free, locale independent. The single replacement for the four
 * incompatible normalisers of the old code.
 *
 * `of("Song (feat. X) - Remastered 2011", "Artist feat. Y")` == `of("Song", "Artist")`.
 */
object TrackKey {
    private const val MAX_CACHE = 20_000
    private val titleCache = ConcurrentHashMap<String, String>()
    private val artistCache = ConcurrentHashMap<String, String>()

    fun of(track: Track): String = song(track.title, track.artistName)

    fun song(title: String, artist: String): String = title(title) + "|" + artist(artist)

    /** Primary artist of a credit line, normalised. Blank input gives "". */
    fun artist(name: String): String {
        if (name.isEmpty()) return ""
        artistCache[name]?.let { return it }
        val v = computeArtist(name)
        if (artistCache.size > MAX_CACHE) artistCache.clear()
        artistCache[name] = v
        return v
    }

    fun title(title: String): String {
        if (title.isEmpty()) return ""
        titleCache[title]?.let { return it }
        val v = computeTitle(title)
        if (titleCache.size > MAX_CACHE) titleCache.clear()
        titleCache[title] = v
        return v
    }

    private val ARTIST_CUT_WORDS = setOf("feat", "ft", "featuring")
    private val NOISE_WORDS = arrayOf(
        "feat", "ft.", "ft ", "featuring", "remaster", "deluxe", "bonus", "from ", "mono", "stereo",
        "radio edit", "album version", "single version", "original", "explicit", "official", "with "
    )
    private val DASH_NOISE = arrayOf(
        "remaster", "single", "deluxe", "from", "version", "mono", "stereo", "radio edit", "feat", "bonus", "edit"
    )

    private fun computeArtist(raw: String): String {
        val lower = raw.lowercase(Locale.ROOT)
        var end = lower.length
        for (i in lower.indices) {
            val c = lower[i]
            if (c == ',' || c == '&' || c == '•' || c == '/' || c == ';') {
                end = i
                break
            }
        }
        var head = lower.substring(0, end)
        // cut at a standalone "feat"/"ft"/"featuring" word
        var idx = 0
        while (idx < head.length) {
            while (idx < head.length && !head[idx].isLetter()) idx++
            val start = idx
            while (idx < head.length && head[idx].isLetter()) idx++
            if (idx > start && head.substring(start, idx) in ARTIST_CUT_WORDS && start > 0) {
                head = head.substring(0, start)
                break
            }
        }
        val out = foldText(head)
        return if (out.isNotEmpty()) out else foldText(lower)
    }

    private fun computeTitle(raw: String): String {
        var s = raw.lowercase(Locale.ROOT)
        val dash = s.lastIndexOf(" - ")
        if (dash > 0) {
            val tail = s.substring(dash + 3)
            if (DASH_NOISE.any { tail.contains(it) }) s = s.substring(0, dash)
        }
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '(' || c == '[') {
                val close = s.indexOf(if (c == '(') ')' else ']', i + 1)
                if (close > i) {
                    val inner = s.substring(i + 1, close)
                    if (NOISE_WORDS.any { inner.contains(it) }) {
                        i = close + 1
                        continue
                    }
                    sb.append(' ').append(inner).append(' ')
                    i = close + 1
                    continue
                }
            }
            sb.append(c)
            i++
        }
        val out = foldText(sb.toString())
        return if (out.isNotEmpty()) out else foldText(s)
    }

    /** Keeps letters, digits and combining marks of any script, drops '.', "'" and collapses the rest to one space. */
    private fun foldText(s: String): String {
        val sb = StringBuilder(s.length)
        var pendingSpace = false
        for (ch in s) {
            if (ch == '.' || ch == '\'' || ch == '’') continue
            val keep = Character.isLetterOrDigit(ch) || when (Character.getType(ch)) {
                Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(),
                Character.ENCLOSING_MARK.toInt() -> true
                else -> false
            }
            if (keep) {
                if (pendingSpace && sb.isNotEmpty()) sb.append(' ')
                pendingSpace = false
                sb.append(ch)
            } else {
                pendingSpace = true
            }
        }
        return sb.toString()
    }
}
