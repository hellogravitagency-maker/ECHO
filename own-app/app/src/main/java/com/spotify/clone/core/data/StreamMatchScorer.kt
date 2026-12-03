package com.spotify.clone.core.data

import kotlin.math.abs

/** What the caller wants to play. [durationMs] is null when unknown or untrustworthy (previews). */
internal data class StreamRequest(
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long? = null,
    val language: String = ""
)

/** One search hit from a stream provider, already reduced to plain text fields. */
internal data class StreamCandidate(
    val title: String,
    /** All artist-like names the provider listed (primary artists, singers, composer, subtitle). */
    val artists: String,
    val album: String = "",
    val durationSec: Long? = null,
    /** Position in the provider result list; last tie-break so ordering is deterministic. */
    val index: Int = 0,
    val language: String = ""
)

internal data class StreamMatch(
    val total: Double,
    val titleSimilarity: Double,
    val artistSimilarity: Double?,
    val durationDiffSec: Long?,
    val compilationAlbum: Boolean
)

/**
 * Scores a stream candidate against a request on normalised title + artist + duration.
 *
 * score = 45*title + artist(+25 / -15 / neutral 12) + duration(+20 .. -30 / neutral 8)
 *         + album(+5 / -8) + 5 when the core titles are identical.
 *
 * A candidate is rejected (null) when its title similarity is below [TITLE_MIN], or when it is a
 * karaoke/cover/remix/slowed/8D style variant that the request did not ask for. Candidates below
 * [MIN_SCORE] are not acceptable; the best acceptable candidate wins with deterministic tie-breaks.
 */
internal object StreamMatchScorer {

    const val TITLE_MIN = 0.75
    const val MIN_SCORE = 60.0
    /** A hit this good ends the search over further query variants. */
    const val CONFIDENT_SCORE = 88.0
    /** Durations below this are treated as a preview clip, not as the real track length. */
    const val MIN_TRUSTED_DURATION_MS = 45_000L

    private val VARIANT_PATTERNS: List<Pair<String, Regex>> = listOf(
        "karaoke" to Regex("\\bkaraoke\\b"),
        "cover" to Regex("\\bcovers?\\b"),
        "remix" to Regex("\\bre-?mix(?:ed|es)?\\b"),
        "slowed" to Regex("\\bslowed\\b"),
        "reverb" to Regex("\\breverb\\b"),
        "8d" to Regex("\\b8d\\b"),
        "sped" to Regex("\\bsped up\\b|\\bspeed up\\b"),
        "nightcore" to Regex("\\bnightcore\\b"),
        "instrumental" to Regex("\\binstrumental\\b"),
        "tribute" to Regex("\\btribute\\b"),
        "lofi" to Regex("\\blo ?fi\\b"),
        "mashup" to Regex("\\bmash ?up\\b"),
        "live" to Regex("\\blive\\b")
    )
    private val ALBUM_VARIANT_KEYS = setOf("karaoke", "tribute", "cover")

    private val COMPILATION_KEYWORDS = listOf(
        "superhits", "waves", "collection", "mashup", "top 10", "top 20", "top 50",
        "romantic songs", "dance dhamaka", "jukebox", "hits of", "best of", "greatest"
    )
    private val UNKNOWN_ARTISTS = setOf("", "unknown", "unknown artist", "various", "various artists", "va")
    private val UNKNOWN_ALBUMS = setOf("", "single", "unknown", "unknown album")

    private val LANGUAGE_ALIASES: Map<String, String> = mapOf(
        "te" to "telugu", "telugu" to "telugu", "tollywood" to "telugu",
        "hi" to "hindi", "hindi" to "hindi", "bollywood" to "hindi",
        "ta" to "tamil", "tamil" to "tamil", "kollywood" to "tamil",
        "ml" to "malayalam", "malayalam" to "malayalam",
        "kn" to "kannada", "kannada" to "kannada",
        "pa" to "punjabi", "punjabi" to "punjabi",
        "mr" to "marathi", "marathi" to "marathi",
        "bn" to "bengali", "bengali" to "bengali",
        "gu" to "gujarati", "gujarati" to "gujarati",
        "ur" to "urdu", "urdu" to "urdu",
        "en" to "english", "english" to "english",
        "ko" to "korean", "korean" to "korean", "k-pop" to "korean", "kpop" to "korean",
        "es" to "spanish", "spanish" to "spanish", "latin" to "spanish",
        "ja" to "japanese", "japanese" to "japanese", "j-pop" to "japanese", "jpop" to "japanese",
        "bhojpuri" to "bhojpuri"
    )
    private val EXPLICIT_TEXT_LANGUAGES = listOf(
        "telugu", "hindi", "tamil", "malayalam", "kannada", "punjabi",
        "marathi", "bengali", "bhojpuri", "english", "korean", "spanish", "japanese"
    )

    fun canonicalLanguage(raw: String): String {
        val cleaned = MatchText.fold(raw)
        if (cleaned.isEmpty()) return ""
        LANGUAGE_ALIASES[cleaned]?.let { return it }
        return LANGUAGE_ALIASES.entries.firstOrNull { (k, _) ->
            cleaned.split(' ').any { it == k }
        }?.value.orEmpty()
    }

    fun inferLanguageFromMetadata(languageHint: String, title: String, album: String): String {
        canonicalLanguage(languageHint).takeIf { it.isNotEmpty() }?.let { return it }
        val folded = MatchText.fold("$title $album")
        if (folded.isEmpty()) return ""
        val tokens = folded.split(' ')
        return EXPLICIT_TEXT_LANGUAGES.firstOrNull { lang -> tokens.any { it == lang } }.orEmpty()
    }

    private val ARTIST_SPLIT_REGEX = Regex(
        "\\s*(?:[,&/;\u2022]|\\band\\b|\\bx\\b|\\bwith\\b|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bfeaturing\\b)\\s*",
        RegexOption.IGNORE_CASE
    )

    private fun variantKeys(foldedText: String, album: Boolean = false): Set<String> {
        val result = HashSet<String>()
        for ((key, regex) in VARIANT_PATTERNS) {
            if (album && key !in ALBUM_VARIANT_KEYS) continue
            if (regex.containsMatchIn(foldedText)) result.add(key)
        }
        return result
    }

    /** True when [album] looks like a bulk compilation rather than an original release. */
    fun isCompilationAlbum(album: String): Boolean {
        val folded = MatchText.fold(album)
        if (folded.isEmpty()) return false
        return COMPILATION_KEYWORDS.any { folded.contains(it) }
    }

    fun artistNames(raw: String): List<String> =
        ARTIST_SPLIT_REGEX.split(MatchText.decodeHtml(raw))
            .map { MatchText.fold(it) }
            .filter { it.isNotEmpty() }
            .distinct()

    /** Fraction 0..1 of the requested artists found in [candidateArtists]; null when not comparable. */
    internal fun artistSimilarity(requested: String, candidateArtists: String): Double? {
        val wanted = artistNames(requested)
        val reqFolded = MatchText.fold(requested)
        if (wanted.isEmpty() || reqFolded in UNKNOWN_ARTISTS) return null
        val offered = artistNames(candidateArtists)
        if (offered.isEmpty()) return null
        val offeredJoined = offered.joinToString(" ")
        val offeredNoSpace = offeredJoined.replace(" ", "")
        val offeredTokens = offeredJoined.split(' ').filter { it.isNotEmpty() }

        var matched = 0
        var firstMatched = false
        wanted.forEachIndexed { idx, name ->
            val noSpace = name.replace(" ", "")
            val tokens = name.split(' ').filter { it.isNotEmpty() }
            val hit = (noSpace.length >= 3 && offeredNoSpace.contains(noSpace)) ||
                (tokens.isNotEmpty() && tokens.all { t -> offeredTokens.any { MatchText.tokenSimilarity(t, it) >= 0.85 } })
            if (hit) {
                matched++
                if (idx == 0) firstMatched = true
            }
        }
        if (matched == 0) return 0.0
        val share = matched.toDouble() / wanted.size
        return (0.6 + 0.4 * share).let { if (firstMatched) it else it * 0.85 }
    }

    internal fun titleSimilarity(requestedTitle: String, candidateTitle: String): Double {
        val a = MatchText.fold(MatchText.coreTitle(requestedTitle))
        val b = MatchText.fold(MatchText.coreTitle(candidateTitle))
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        if (MatchText.tokens(a).map(MatchText::phoneticKey) == MatchText.tokens(b).map(MatchText::phoneticKey)) return 0.97
        val tokenScore = MatchText.tokenF1(MatchText.tokens(a), MatchText.tokens(b))
        return maxOf(tokenScore, MatchText.similarity(a, b) * 0.97)
    }

    fun score(request: StreamRequest, candidate: StreamCandidate): StreamMatch? {
        if (request.title.isBlank() || candidate.title.isBlank()) return null

        // 1. Reject variants the request did not ask for.
        val requestVariants = variantKeys(MatchText.fold(request.title + " " + request.album))
        val candidateVariants = variantKeys(MatchText.fold(candidate.title)) +
            variantKeys(MatchText.fold(candidate.album), album = true)
        if ((candidateVariants - requestVariants).isNotEmpty()) return null
        // Asked for a variant (e.g. a remix) but this hit is the plain original: acceptable, worse.
        val missingVariant = (requestVariants - candidateVariants).isNotEmpty()

        // 2. Title gate.
        val title = titleSimilarity(request.title, candidate.title)
        if (title < TITLE_MIN) return null

        var total = 45.0 * title
        if (title >= 0.999) total += 5.0
        if (missingVariant) total -= 25.0

        // 3. Artist.
        val artist = artistSimilarity(request.artist, candidate.artists)
        total += when {
            artist == null -> 12.0
            artist <= 0.0 -> -15.0
            else -> 25.0 * artist
        }

        // 4. Duration.
        val reqMs = request.durationMs?.takeIf { it >= MIN_TRUSTED_DURATION_MS }
        val candSec = candidate.durationSec?.takeIf { it > 0L }
        var diffSec: Long? = null
        total += if (reqMs != null && candSec != null) {
            val d = abs(reqMs / 1000L - candSec)
            diffSec = d
            when {
                d <= 2 -> 20.0
                d <= 5 -> 17.0
                d <= 10 -> 10.0
                d <= 20 -> 3.0
                d <= 40 -> -8.0
                else -> -30.0
            }
        } else 8.0

        // 5. Album: prefer original releases over bulk compilations.
        val compilation = isCompilationAlbum(candidate.album) && !isCompilationAlbum(request.album)
        if (compilation) total -= 8.0
        val reqAlbum = MatchText.fold(MatchText.coreAlbum(request.album))
        val candAlbum = MatchText.fold(MatchText.coreAlbum(candidate.album))
        if (reqAlbum !in UNKNOWN_ALBUMS && candAlbum.isNotEmpty() && MatchText.similarity(reqAlbum, candAlbum) >= 0.8) {
            total += 5.0
        }

        // 6. Language guard: prevent dubbed different-language versions from overriding the original track language.
        val reqLang = canonicalLanguage(request.language)
        val candLang = inferLanguageFromMetadata(candidate.language, candidate.title, candidate.album)
        if (reqLang.isNotEmpty() && candLang.isNotEmpty()) {
            total += if (reqLang == candLang) 22.0 else -45.0
        }

        return StreamMatch(total, title, artist, diffSec, compilation)
    }

    /** Comparator: higher score first, then closer duration, better title, original over compilation, earlier hit. */
    private val ORDER: Comparator<Pair<StreamCandidate, StreamMatch>> = Comparator { x, y ->
        val (cx, mx) = x
        val (cy, my) = y
        var c = my.total.compareTo(mx.total)
        if (c != 0) return@Comparator c
        c = (mx.durationDiffSec ?: Long.MAX_VALUE).compareTo(my.durationDiffSec ?: Long.MAX_VALUE)
        if (c != 0) return@Comparator c
        c = my.titleSimilarity.compareTo(mx.titleSimilarity)
        if (c != 0) return@Comparator c
        c = mx.compilationAlbum.compareTo(my.compilationAlbum)
        if (c != 0) return@Comparator c
        cx.index.compareTo(cy.index)
    }

    /** All acceptable candidates (score >= [minScore]) best first. */
    fun rank(
        request: StreamRequest,
        candidates: List<StreamCandidate>,
        minScore: Double = MIN_SCORE
    ): List<Pair<StreamCandidate, StreamMatch>> =
        candidates.mapNotNull { c -> score(request, c)?.takeIf { it.total >= minScore }?.let { c to it } }
            .sortedWith(ORDER)

    fun pickBest(
        request: StreamRequest,
        candidates: List<StreamCandidate>,
        minScore: Double = MIN_SCORE
    ): Pair<StreamCandidate, StreamMatch>? = rank(request, candidates, minScore).firstOrNull()

    /** Ordering usable across several search rounds (callers merge ranked lists). */
    fun compareRanked(a: Pair<StreamCandidate, StreamMatch>, b: Pair<StreamCandidate, StreamMatch>): Int = ORDER.compare(a, b)
}
