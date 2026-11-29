package com.spotify.clone.core.recommendation

import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.SmartRadioQueue
import com.spotify.clone.core.player.automix.TrackAnalyzer
import java.util.Locale
import kotlin.math.abs

data class PromptPlaylistPlan(
    val cleanTitle: String,
    val summary: String,
    val detectedYear: String?,
    val preferredGenres: Set<MusicGenre>,
    val targetEnergyRange: ClosedFloatingPointRange<Float>?,
    val excludedTerms: Set<String>,
    val includeKeywords: Set<String>,
    val progressStages: List<String>
)

data class PromptRefinementSnapshot(
    val prompt: String,
    val title: String,
    val summary: String,
    val tracks: List<Track>
)

/**
 * Natural-Language Prompted Playlist Engine modeled after Spotify Spotbot v2
 * (PromptablePlaylistApi) & PlaylistAiCreationServiceV2 (AgentGateway).
 *
 * Parses freeform user prompts into genre/mood/tempo/era/exclusion constraints,
 * scores candidate tracks via EchoTasteMlModel + acoustic energy matching, and maintains
 * conversational restore checkpoints.
 */
object PromptPlaylistEngine {

    val suggestedPrompts: List<String> = listOf(
        "High energy 2026 Telugu & mass workout mix",
        "Late night lo-fi & soulful acoustic without heavy rock",
        "Romantic Hindi & Telugu melodies for a rainy evening drive",
        "Upbeat global synth pop and electronic dance hits",
        "Cinematic epic soundtracks & anthems from top movies"
    )

    private val YEAR_REGEX = Regex("""\b(19\d{2}|20[0-2]\d)\b""")
    private val EXCLUDE_REGEX = Regex("""\b(?:without|no|exclude|avoid|skip)\s+([a-z0-9\s-]{2,28})""", RegexOption.IGNORE_CASE)

    fun parsePrompt(prompt: String): PromptPlaylistPlan {
        val lower = prompt.trim().lowercase(Locale.ROOT)
        val detectedYear = YEAR_REGEX.find(lower)?.groupValues?.getOrNull(1)

        val genres = mutableSetOf<MusicGenre>()
        if (containsAny(lower, "telugu", "tollywood", "devara", "pushpa", "kalki")) genres += MusicGenre.TOL_TELUGU
        if (containsAny(lower, "melody", "melodies", "romantic", "soulful", "love", "rainy")) genres += MusicGenre.MELODIES
        if (containsAny(lower, "mass", "workout", "gym", "hype", "party", "banger", "energy", "fast")) genres += MusicGenre.MASS_BEATS
        if (containsAny(lower, "hindi", "bollywood", "desi", "punjabi")) genres += MusicGenre.BOLLYWOOD
        if (containsAny(lower, "pop", "global", "hits", "trending", "mainstream")) genres += MusicGenre.GLOBAL_POP
        if (containsAny(lower, "hip hop", "hip-hop", "rap", "trap")) genres += MusicGenre.HIP_HOP
        if (containsAny(lower, "edm", "electronic", "synth", "dance", "club", "techno")) genres += MusicGenre.ELECTRONIC
        if (containsAny(lower, "rock", "metal", "guitar")) genres += MusicGenre.ROCK
        if (containsAny(lower, "lofi", "lo-fi", "chill", "sleep", "study", "focus", "coding", "ambient")) genres += MusicGenre.LO_FI
        if (containsAny(lower, "indie", "acoustic", "unplugged")) genres += MusicGenre.INDIE
        if (containsAny(lower, "devotional", "bhakti", "spiritual")) genres += MusicGenre.DEVOTIONAL

        val energyRange: ClosedFloatingPointRange<Float>? = when {
            containsAny(lower, "chill", "lofi", "lo-fi", "calm", "sleep", "midnight", "soft", "study", "acoustic") -> 0.15f..0.55f
            containsAny(lower, "workout", "gym", "run", "hype", "party", "mass", "energetic", "upbeat", "fast", "dance") -> 0.65f..1.0f
            containsAny(lower, "drive", "focus", "evening", "flow", "balanced") -> 0.42f..0.78f
            else -> null
        }

        val excludedTerms = mutableSetOf<String>()
        EXCLUDE_REGEX.findAll(lower).forEach { match ->
            match.groupValues.getOrNull(1)
                ?.split(" ", ",", "&", "and", "or")
                ?.map { it.trim() }
                ?.filter { it.length >= 3 }
                ?.forEach { excludedTerms += it }
        }

        val stopWords = setOf(
            "the", "and", "for", "with", "from", "that", "this", "some", "make", "mix",
            "playlist", "songs", "tracks", "music", "vibes", "without", "no", "exclude"
        )
        val includeKeywords = lower
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 && it !in stopWords && it !in excludedTerms }
            .toSet()

        val cleanTitle = prompt.trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
            .take(42)
            .ifBlank { "AI Prompt Mix" }

        val summaryParts = buildList {
            if (genres.isNotEmpty()) add(genres.take(2).joinToString(" + ") { it.shortLabel })
            if (detectedYear != null) add("$detectedYear era")
            if (energyRange != null) {
                add(if (energyRange.start >= 0.6f) "High energy" else if (energyRange.endInclusive <= 0.6f) "Calm flow" else "Mid tempo")
            }
            if (excludedTerms.isNotEmpty()) add("Excludes ${excludedTerms.take(2).joinToString(", ")}")
        }

        return PromptPlaylistPlan(
            cleanTitle = cleanTitle,
            summary = summaryParts.joinToString(" • ").ifBlank { "Tailored from prompt & listening taste" },
            detectedYear = detectedYear,
            preferredGenres = genres,
            targetEnergyRange = energyRange,
            excludedTerms = excludedTerms,
            includeKeywords = includeKeywords,
            progressStages = listOf(
                "Reading recent history & liked signatures...",
                "Matching prompt constraints (${genres.size.coerceAtLeast(1)} taste clusters)...",
                "Balancing artist spacing & harmonic BPM flow..."
            )
        )
    }

    fun buildPromptedPlaylist(
        prompt: String,
        candidatePool: List<Track>,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        limit: Int = 25,
        harmonizeOrder: Boolean = true
    ): Pair<PromptPlaylistPlan, List<Track>> {
        val plan = parsePrompt(prompt)
        val favIds = favorites.mapTo(HashSet()) { it.id }

        val mlByKey = EchoTasteMlModel.rankCandidatesWithMl(
            candidates = candidatePool,
            favorites = favorites,
            recentlyPlayed = recentlyPlayed,
            limit = candidatePool.size.coerceAtLeast(20)
        ).associateBy { SmartRadioQueue.normalizedSongKey(it.track.title, it.track.artistName) }

        val filteredScored = candidatePool
            .asSequence()
            .filter { !EchoRecommendationEngine.isDismissed(it) && !EchoRecommendationEngine.isJunkTitle(it.title) }
            .mapNotNull { track ->
                val haystack = "${track.title} ${track.artistName} ${track.albumName} ${track.genre} ${track.releaseYear}".lowercase(Locale.ROOT)
                if (plan.excludedTerms.any { haystack.contains(it) }) return@mapNotNull null

                val inferred = MusicGenre.inferGenre(track)
                val audioProfile = TrackAnalyzer.analyze(track)
                var score = 0.0

                // 1. Genre prompt alignment
                if (plan.preferredGenres.isNotEmpty()) {
                    when {
                        inferred in plan.preferredGenres || plan.preferredGenres.any { it.matchesTrack(track) } -> score += 38.0
                        inferred.neighborGenres().any { it in plan.preferredGenres } -> score += 16.0
                        else -> score -= 8.0
                    }
                }

                // 2. Energy target alignment
                plan.targetEnergyRange?.let { range ->
                    score += if (audioProfile.energy in range) {
                        22.0
                    } else {
                        val dist = minOf(abs(audioProfile.energy - range.start), abs(audioProfile.energy - range.endInclusive))
                        (10.0 - dist * 28.0)
                    }
                }

                // 3. Era / year alignment (e.g., "2026")
                plan.detectedYear?.let { year ->
                    if (track.releaseYear == year || haystack.contains(year)) score += 28.0
                }

                // 4. Keyword match bonus
                val kwHits = plan.includeKeywords.count { haystack.contains(it) }
                score += (kwHits.coerceAtMost(4)) * 11.0

                // 5. Personal taste ML blend
                val key = SmartRadioQueue.normalizedSongKey(track.title, track.artistName)
                score += (mlByKey[key]?.totalScore ?: 0.5) * 28.0
                if (track.id in favIds) score += 6.0

                track to score
            }
            .sortedByDescending { it.second }
            .distinctBy { SmartRadioQueue.normalizedSongKey(it.first.title, it.first.artistName) }
            .take(limit.coerceIn(8, 60))
            .map { it.first }
            .toList()

        val ordered = if (harmonizeOrder && filteredScored.size >= 3) {
            EchoRecommendationEngine.harmonizeTracks(filteredScored).first
        } else {
            EchoRecommendationEngine.spotifyArtistInterleave(filteredScored)
        }

        return plan to ordered
    }

    fun toPlaylist(plan: PromptPlaylistPlan, tracks: List<Track>): Playlist = Playlist(
        id = "prompt_ai_${abs(plan.cleanTitle.hashCode())}",
        name = plan.cleanTitle,
        description = "Prompted Playlist • ${plan.summary}",
        coverArtUrl = tracks.firstOrNull()?.coverArtUrl.orEmpty(),
        ownerName = "echo AI Studio",
        tracks = tracks
    )

    private fun containsAny(text: String, vararg tokens: String): Boolean =
        tokens.any { text.contains(it) }
}
