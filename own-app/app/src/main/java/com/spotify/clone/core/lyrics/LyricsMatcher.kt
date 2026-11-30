package com.spotify.clone.core.lyrics

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Decides whether a lyrics candidate is the same recording as the playing track.
 *
 * Gates (all must pass, none can be bought with a bonus):
 * 1. Version tags equal (live / acoustic / remix / instrumental / karaoke ... differ in timing).
 * 2. Normalised title similarity >= [MIN_TITLE_SIMILARITY].
 * 3. Artist: some artist name overlaps (skipped only when the track's artist is unknown).
 * 4. Duration: when both durations are known, |delta| <= [MAX_DURATION_DELTA_MS]. When one is unknown
 *    the title must be a near-exact match ([MIN_TITLE_SIMILARITY_UNVERIFIED]) and confidence is APPROX.
 *
 * Score only ranks candidates that passed the gates.
 */
object LyricsMatcher {

    const val MIN_TITLE_SIMILARITY = 0.7
    const val MIN_TITLE_SIMILARITY_UNVERIFIED = 0.85
    const val MIN_ARTIST_SIMILARITY = 0.7
    const val MAX_DURATION_DELTA_MS = 5_000L
    const val EXACT_DURATION_DELTA_MS = 2_000L

    /** Below this a reported duration is probably a preview clip or a not-yet-resolved stream. */
    const val RELIABLE_DURATION_MS = 45_000L

    data class Candidate(
        val title: String,
        val artist: String,
        val durationSec: Double?,
        val hasSynced: Boolean,
        val hasPlain: Boolean = true,
        val album: String = ""
    )

    data class MatchResult(
        val accepted: Boolean,
        val score: Double,
        val titleSimilarity: Double,
        val artistSimilarity: Double,
        val durationDeltaMs: Long?,
        val confidence: LyricsConfidence,
        val rejectReason: String? = null
    )

    private val NOISE_WORDS = Regex(
        "\\b(official\\s*(music\\s*)?(video|audio)|lyric(al)?\\s*video|lyrics?|full\\s*video|video\\s*song|" +
            "remaster(ed)?(\\s*\\d{4})?|\\d{4}\\s*remaster(ed)?|hd|4k)\\b"
    )
    private val BRACKETS = Regex("\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}") // escaped: Android ICU rejects `[^]]`
    private val DASH_TAIL = Regex("\\s[-–—]\\s.*$")
    private val FEAT_TAIL = Regex("\\b(feat\\.?|ft\\.?|featuring)\\b.*$")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}\\s]")
    private val SPACES = Regex("\\s+")
    private val DIACRITICS = Regex("[\\u0300-\\u036f]")
    private val ARTIST_SPLIT = Regex("(?i)\\s*(?:[,;/&+]|\\s(?:feat\\.?|ft\\.?|featuring|with|and|x)\\s)\\s*")
    private val UNKNOWN_ARTISTS = setOf("", "unknown", "unknown artist", "various artists", "various", "<unknown>")

    private val VERSION_TAGS: List<Pair<String, Regex>> = listOf(
        "live" to Regex("\\blive\\b"),
        "acoustic" to Regex("\\bacoustic\\b"),
        "remix" to Regex("\\b(remix|rmx|rework|bootleg|flip)\\b"),
        "instrumental" to Regex("\\binstrumental\\b"),
        "karaoke" to Regex("\\bkaraoke\\b"),
        "unplugged" to Regex("\\bunplugged\\b"),
        "demo" to Regex("\\bdemo\\b"),
        "cover" to Regex("\\bcover\\b"),
        "slowed" to Regex("\\b(slowed|reverb)\\b"),
        "spedup" to Regex("\\b(sped\\s*up|speed\\s*up|nightcore)\\b"),
        "mashup" to Regex("\\bmash\\s*up\\b"),
        "lofi" to Regex("\\blo\\s*-?\\s*fi\\b"),
        "reprise" to Regex("\\breprise\\b"),
        "orchestral" to Regex("\\borchestral\\b"),
        "stripped" to Regex("\\bstripped\\b")
    )

    /** Lower-case, diacritic-free, noise-free title for comparison. Keeps non-Latin letters intact. */
    fun normalizeTitle(raw: String): String {
        var s = fold(raw)
        s = s.replace(BRACKETS, " ")
        s = s.replace(DASH_TAIL) { m ->
            val tail = m.value
            if (tail.contains("from") || tail.contains("feat") || tail.contains("remaster") ||
                tail.contains("version") || tail.contains("edit") || VERSION_TAGS.any { it.second.containsMatchIn(tail) }
            ) " " else tail
        }
        s = s.replace(FEAT_TAIL, " ")
        s = s.replace(NOISE_WORDS, " ")
        s = s.replace(NON_WORD, " ")
        return s.replace(SPACES, " ").trim()
    }

    /** Version tags found anywhere in [raw] (including bracketed parts). */
    fun versionTags(raw: String): Set<String> {
        val s = fold(raw)
        return VERSION_TAGS.filter { it.second.containsMatchIn(s) }.mapTo(sortedSetOf()) { it.first }
    }

    /** Normalised individual artist names of a credit string such as "A, B feat. C". */
    fun artistNames(raw: String): List<String> =
        raw.split(ARTIST_SPLIT)
            .map { normalizeName(it) }
            .filter { it.isNotEmpty() }
            .distinct()

    /** First credited artist as written (not normalised), for provider queries. */
    fun primaryArtist(raw: String): String = raw.split(ARTIST_SPLIT).firstOrNull()?.trim().orEmpty().ifEmpty { raw.trim() }

    fun isArtistUnknown(raw: String): Boolean = fold(raw).trim() in UNKNOWN_ARTISTS

    /** Version-aware, duration-bucketed key for caches. Same recording => same key. */
    fun trackKey(title: String, artist: String, durationMs: Long): String {
        val t = normalizeTitle(title).ifEmpty { fold(title).trim() }
        val a = artistNames(artist).firstOrNull().orEmpty()
        val tags = versionTags(title).joinToString("+")
        val bucket = if (durationMs >= RELIABLE_DURATION_MS) (durationMs / 4_000L) else 0L
        return "$t|$a|$bucket|$tags"
    }

    fun evaluate(
        queryTitle: String,
        queryArtist: String,
        queryDurationMs: Long,
        candidate: Candidate
    ): MatchResult {
        fun reject(reason: String, title: Double = 0.0, artist: Double = 0.0, delta: Long? = null) =
            MatchResult(false, -1.0, title, artist, delta, LyricsConfidence.NONE, reason)

        if (versionTags(queryTitle) != versionTags(candidate.title)) return reject("version tags differ")

        val qt = normalizeTitle(queryTitle)
        val ct = normalizeTitle(candidate.title)
        if (qt.isEmpty() || ct.isEmpty()) return reject("blank title")
        val titleSim = similarity(qt, ct)
        if (titleSim < MIN_TITLE_SIMILARITY) return reject("title mismatch", titleSim)

        val artistUnknown = isArtistUnknown(queryArtist)
        val artistSim = if (artistUnknown) 0.5 else bestArtistSimilarity(queryArtist, candidate.artist)
        if (!artistUnknown && artistSim < MIN_ARTIST_SIMILARITY) return reject("artist mismatch", titleSim, artistSim)

        val queryReliable = queryDurationMs >= RELIABLE_DURATION_MS
        val candMs = candidate.durationSec?.takeIf { it > 0.0 }?.let { (it * 1000.0).toLong() }
        val delta = if (queryReliable && candMs != null) abs(queryDurationMs - candMs) else null
        if (delta != null && delta > MAX_DURATION_DELTA_MS) return reject("duration differs", titleSim, artistSim, delta)
        if (delta == null && titleSim < MIN_TITLE_SIMILARITY_UNVERIFIED) {
            return reject("duration unverifiable and title not near-exact", titleSim, artistSim)
        }
        if (artistUnknown && titleSim < MIN_TITLE_SIMILARITY_UNVERIFIED) {
            return reject("artist unknown and title not near-exact", titleSim, artistSim, delta)
        }

        val durationScore = if (delta == null) 0.5 else 1.0 - delta.toDouble() / MAX_DURATION_DELTA_MS
        val score = 100.0 * (0.5 * titleSim + 0.3 * artistSim + 0.2 * durationScore) + if (candidate.hasSynced) 3.0 else 0.0
        val confidence = if (delta != null && delta <= EXACT_DURATION_DELTA_MS) LyricsConfidence.EXACT else LyricsConfidence.APPROX
        return MatchResult(true, score, titleSim, artistSim, delta, confidence)
    }

    /** Index of the best accepted candidate, or null when every candidate is rejected. */
    fun selectBest(
        queryTitle: String,
        queryArtist: String,
        queryDurationMs: Long,
        candidates: List<Candidate>
    ): Pair<Int, MatchResult>? {
        var best: Pair<Int, MatchResult>? = null
        for ((i, c) in candidates.withIndex()) {
            val r = evaluate(queryTitle, queryArtist, queryDurationMs, c)
            if (r.accepted && (best == null || r.score > best.second.score)) best = i to r
        }
        return best
    }

    /** 0..1. Token Jaccard; edit-distance ratio is added only for strings of 8+ chars so short titles must match exactly. */
    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val ta = a.split(' ').toSet()
        val tb = b.split(' ').toSet()
        val inter = ta.count { it in tb }
        val jaccard = inter.toDouble() / (ta.size + tb.size - inter)
        val longest = max(a.length, b.length)
        if (longest < 8) return jaccard
        val lev = 1.0 - levenshtein(a.take(80), b.take(80)).toDouble() / min(longest, 80)
        return max(jaccard, lev)
    }

    private fun bestArtistSimilarity(query: String, candidate: String): Double {
        val qa = artistNames(query)
        val ca = artistNames(candidate)
        if (qa.isEmpty() || ca.isEmpty()) return 0.0
        var best = 0.0
        for (q in qa) for (c in ca) best = max(best, similarity(q, c))
        return best
    }

    private fun normalizeName(raw: String): String {
        val s = fold(raw).replace(NON_WORD, " ").replace(SPACES, " ").trim()
        return s.removePrefix("the ").trim()
    }

    private fun fold(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFD).replace(DIACRITICS, "").lowercase(Locale.ROOT)

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }
}
