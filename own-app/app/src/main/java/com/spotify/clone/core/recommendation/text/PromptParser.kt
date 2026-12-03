package com.spotify.clone.core.recommendation.text

import com.spotify.clone.core.model.MusicGenre
import java.util.Locale

/**
 * Parsed playlist prompt. Everything is matched on whole tokens: "brunch" is not "run", "popular" is not "pop".
 *
 * @param genres wanted genres (from genre, language and mood words). A track matching any of them counts.
 * @param languages language codes as used by `TrackInfo.language` ("te", "hi", ...).
 * @param eraYears wanted release years: one year ("2026") or a decade ("90s" = 1990..1999).
 * @param moods readable mood names that were found, for summaries.
 * @param energy 0..1 band implied by the moods, null when the prompt names none.
 * @param include remaining content tokens (artist or title words), minus excluded ones.
 * @param excluded tokens named after "without", "no", "avoid"... up to the end of that clause.
 * @param excludedGenres genres implied by [excluded] ("without rock" drops rock tracks).
 */
data class ParsedPrompt(
    val genres: Set<MusicGenre>,
    val languages: Set<String>,
    val eraYears: IntRange?,
    val moods: Set<String>,
    val energy: ClosedFloatingPointRange<Float>?,
    val include: Set<String>,
    val excluded: Set<String>,
    val excludedGenres: Set<MusicGenre>
)

object PromptParser {

    private val GENRE_WORDS: Map<MusicGenre, Set<String>> = mapOf(
        MusicGenre.TOL_TELUGU to setOf("telugu", "tollywood", "devara", "pushpa", "kalki"),
        MusicGenre.MELODIES to setOf("melody", "melodies", "romantic", "soulful", "love", "rainy"),
        MusicGenre.MASS_BEATS to setOf("mass", "workout", "gym", "hype", "party", "banger", "fast"),
        MusicGenre.BOLLYWOOD to setOf("hindi", "bollywood", "desi", "punjabi"),
        MusicGenre.GLOBAL_POP to setOf("pop", "global", "hits", "trending", "mainstream"),
        MusicGenre.HIP_HOP to setOf("hiphop", "rap", "trap"),
        MusicGenre.ELECTRONIC to setOf("edm", "electronic", "synth", "dance", "club", "techno"),
        MusicGenre.ROCK to setOf("rock", "metal", "guitar"),
        MusicGenre.LO_FI to setOf("lofi", "chill", "sleep", "study", "focus", "coding", "ambient"),
        MusicGenre.INDIE to setOf("indie", "acoustic", "unplugged"),
        MusicGenre.DEVOTIONAL to setOf("devotional", "bhakti", "spiritual")
    )

    private val LANGUAGES = mapOf(
        "telugu" to "te", "hindi" to "hi", "tamil" to "ta", "kannada" to "kn", "malayalam" to "ml",
        "bengali" to "bn", "punjabi" to "pa", "gujarati" to "gu", "marathi" to "mr", "urdu" to "ur",
        "bhojpuri" to "bho", "korean" to "ko", "japanese" to "ja", "spanish" to "es", "french" to "fr",
        "portuguese" to "pt", "chinese" to "zh", "arabic" to "ar", "russian" to "ru", "english" to "en"
    )

    private val CALM = setOf("chill", "lofi", "calm", "sleep", "midnight", "soft", "study", "acoustic", "mellow", "melancholy", "sad", "rainy", "peaceful")
    private val HIGH = setOf("workout", "gym", "run", "hype", "party", "mass", "energetic", "upbeat", "fast", "dance", "energy", "boost", "feel", "happy", "uplift")
    private val STEADY = setOf("drive", "road", "trip", "focus", "evening", "morning", "flow", "balanced")
    private val ROMANTIC = setOf("romantic", "love", "melody", "melodies", "soulful")

    private val NEGATORS = setOf("without", "no", "exclude", "avoid", "skip", "not")
    private val CLAUSE_END = setOf("but", "with", "plus", "then", "also")
    private val LINKS = setOf("and", "or", "any", "heavy", "too", "the", "a", "an", "of", "any")
    private val STOP = setOf(
        "the", "and", "for", "with", "from", "that", "this", "some", "make", "mix", "playlist", "songs", "tracks",
        "music", "vibes", "without", "exclude", "avoid", "skip", "not", "but", "plus", "then", "also", "heavy", "any",
        "in", "on", "at", "to", "by", "is", "it", "my"
    )

    private val YEAR = Regex("^(19\\d{2}|20[0-4]\\d)$")
    private val DECADE = Regex("^(\\d{2}|\\d{4})s$")

    /** Lowercase tokens of letters and digits. "lo-fi" becomes "lofi", "hip hop" and "hip-hop" become "hiphop". */
    fun tokenize(text: String): List<String> {
        val t = text.lowercase(Locale.ROOT)
            .replace("lo-fi", "lofi").replace("hip hop", "hiphop").replace("hip-hop", "hiphop")
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (ch in t) {
            if (ch.isLetterOrDigit()) sb.append(ch) else if (sb.isNotEmpty()) { out += sb.toString(); sb.clear() }
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out
    }

    fun parse(prompt: String): ParsedPrompt {
        val excluded = LinkedHashSet<String>()
        val wanted = ArrayList<String>()
        var negating = false
        // clause by clause: a comma, period or semicolon ends an exclusion list, so does "but" / "with"
        for (clause in prompt.split(',', '.', ';', '!', '\n')) {
            negating = false
            for (tok in tokenize(clause)) {
                when {
                    tok in NEGATORS -> negating = true
                    tok in CLAUSE_END -> negating = false
                    tok in LINKS -> Unit
                    negating -> if (tok.length >= 2) excluded += tok
                    else -> wanted += tok
                }
            }
        }

        val genres = LinkedHashSet<MusicGenre>()
        val moods = LinkedHashSet<String>()
        val languages = LinkedHashSet<String>()
        var era: IntRange? = null
        val include = LinkedHashSet<String>()
        var calmHits = 0
        var highHits = 0
        var steadyHits = 0
        for (tok in wanted) {
            GENRE_WORDS.forEach { (genre, words) -> if (tok in words) genres += genre }
            LANGUAGES[tok]?.let { languages += it }
            if (tok in CALM) { moods += "calm"; calmHits++ }
            if (tok in HIGH) { moods += "energetic"; highHits++ }
            if (tok in STEADY) { moods += "steady"; steadyHits++ }
            if (tok in ROMANTIC) moods += "romantic"
            if (era == null) era = eraOf(tok)
            if (tok.length >= 2 && tok !in STOP && !YEAR.matches(tok)) include += tok
        }
        val energy = when {
            highHits > calmHits && highHits >= steadyHits -> 0.65f..1.0f
            calmHits > highHits && calmHits >= steadyHits -> 0.15f..0.55f
            steadyHits > 0 -> 0.42f..0.78f
            "calm" in moods -> 0.15f..0.55f
            "energetic" in moods -> 0.65f..1.0f
            "steady" in moods -> 0.42f..0.78f
            "romantic" in moods -> 0.25f..0.65f
            else -> null
        }
        val excludedGenres = excluded.flatMapTo(LinkedHashSet()) { tok ->
            GENRE_WORDS.filterValues { tok in it }.keys
        }
        return ParsedPrompt(genres, languages, era, moods, energy, include - excluded, excluded, excludedGenres)
    }

    private fun eraOf(tok: String): IntRange? {
        if (YEAR.matches(tok)) return tok.toInt()..tok.toInt()
        if (!DECADE.matches(tok)) return null
        val n = tok.dropLast(1).toInt()
        val start = when {
            n >= 1000 -> n
            n >= 30 -> 1900 + n
            else -> 2000 + n
        }
        return start..(start + 9)
    }
}
