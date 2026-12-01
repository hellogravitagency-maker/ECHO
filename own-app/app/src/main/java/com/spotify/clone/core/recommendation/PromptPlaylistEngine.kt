package com.spotify.clone.core.recommendation

import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.model.ArtistSpread
import com.spotify.clone.core.recommendation.model.RankContext
import com.spotify.clone.core.recommendation.model.RankRequest
import com.spotify.clone.core.recommendation.model.TrackFeatures
import com.spotify.clone.core.recommendation.model.TrackKey
import com.spotify.clone.core.recommendation.text.PromptParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.Locale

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

/**
 * Prompt to playlist: [PromptParser] turns the text into genres, languages, era, mood and exclusions, then
 * candidates are scored on whole-token matches against their metadata plus the user's taste from the model.
 * No audio analysis is claimed: matching is on metadata only.
 */
object PromptPlaylistEngine {

    val suggestedPrompts: List<String> = listOf(
        "High energy 2026 Telugu & mass workout mix",
        "Late night lo-fi & soulful acoustic without heavy rock",
        "Romantic Hindi & Telugu melodies for a rainy evening drive",
        "Upbeat global synth pop and electronic dance hits",
        "Cinematic epic soundtracks & anthems from top movies"
    )

    fun parsePrompt(prompt: String): PromptPlaylistPlan {
        val p = PromptParser.parse(prompt)
        val era = p.eraYears
        val detectedYear = era?.let { if (it.first == it.last) it.first.toString() else "${it.first}s" }
        val cleanTitle = prompt.trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
            .take(42)
            .ifBlank { "Prompt Mix" }
        val summaryParts = buildList {
            if (p.genres.isNotEmpty()) add(p.genres.take(2).joinToString(" + ") { it.shortLabel })
            if (detectedYear != null) add("$detectedYear era")
            p.energy?.let { add(if (it.start >= 0.6f) "High energy" else if (it.endInclusive <= 0.6f) "Calm flow" else "Mid tempo") }
            if (p.excluded.isNotEmpty()) add("Excludes ${p.excluded.take(2).joinToString(", ")}")
        }
        return PromptPlaylistPlan(
            cleanTitle = cleanTitle,
            summary = summaryParts.joinToString(" • ").ifBlank { "Tailored from your prompt and listening taste" },
            detectedYear = detectedYear,
            preferredGenres = p.genres,
            targetEnergyRange = p.energy,
            excludedTerms = p.excluded,
            includeKeywords = p.include,
            progressStages = listOf(
                "Reading your recent history and likes...",
                "Matching prompt words (${p.genres.size.coerceAtLeast(1)} genres, ${p.languages.size} languages)...",
                "Ranking by your taste and spreading artists..."
            )
        )
    }

    /** Blocking convenience wrapper for callers that are not in a coroutine yet. Prefer [buildPromptedPlaylistAsync]. */
    fun buildPromptedPlaylist(
        prompt: String,
        candidatePool: List<Track>,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        limit: Int = 25,
        @Suppress("UNUSED_PARAMETER") harmonizeOrder: Boolean = true
    ): Pair<PromptPlaylistPlan, List<Track>> =
        runBlocking(Dispatchers.Default) { buildPromptedPlaylistAsync(prompt, candidatePool, favorites, recentlyPlayed, limit) }

    suspend fun buildPromptedPlaylistAsync(
        prompt: String,
        candidatePool: List<Track>,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        limit: Int = 25
    ): Pair<PromptPlaylistPlan, List<Track>> = withContext(Dispatchers.Default) {
        val plan = parsePrompt(prompt)
        val parsed = PromptParser.parse(prompt)
        val usable = candidatePool.filter { !EchoRecommendationEngine.isDismissed(it) && !EchoRecommendationEngine.isJunkTitle(it.title) }
        val infos = usable.associateWith { TrackFeatures.info(it) }
        val allowed = usable.filter { t ->
            val tokens = PromptParser.tokenize("${t.title} ${t.artistName} ${t.albumName} ${t.genre}")
            infos.getValue(t).genre !in parsed.excludedGenres && tokens.none { it in parsed.excluded }
        }
        if (allowed.isEmpty()) return@withContext plan to emptyList()

        // taste: one ranker pass over all allowed candidates, no impression logging (the user did not see a shelf)
        val taste = EchoTasteMlModel.model.rank(
            RankRequest(
                allowed,
                RankContext(favorites, recentlyPlayed),
                limit = allowed.size,
                diversity = 1f
            )
        ).associate { TrackKey.of(it.track) to it.probability }

        val favIds = favorites.mapTo(HashSet()) { it.id }
        val scored = allowed.map { t ->
            val info = infos.getValue(t)
            val tokens = PromptParser.tokenize("${t.title} ${t.artistName} ${t.albumName} ${t.genre}").toSet()
            var s = 0.0
            if (parsed.genres.isNotEmpty()) {
                s += when {
                    info.genre in parsed.genres || parsed.genres.any { it.matchesTrack(t) } -> 1.0
                    info.genre.neighborGenres().any { it in parsed.genres } -> 0.4
                    else -> -0.2
                }
            }
            if (parsed.languages.isNotEmpty() && info.language in parsed.languages) s += 0.5
            parsed.eraYears?.let { if (info.releaseYear in it) s += 0.7 }
            parsed.energy?.let { range ->
                val est = estimatedEnergy(t, info.genre)
                val mid = (range.start + range.endInclusive) * 0.5f
                s += if (est in range) 0.45 else -kotlin.math.abs(est - mid) * 0.6
            }
            s += parsed.include.count { it in tokens }.coerceAtMost(4) * 0.25
            s + 0.6 * (taste[TrackKey.of(t)] ?: 0f) + if (t.id in favIds) 0.1 else 0.0
        }
        val best = allowed.zip(scored).sortedByDescending { it.second }
            .distinctBy { TrackKey.of(it.first) }
            .take(limit.coerceIn(8, 60))
            .map { it.first }
        val ids = HashMap<String, Int>()
        plan to ArtistSpread.spread(best) { ids.getOrPut(TrackKey.artist(it.artistName)) { ids.size } }
    }

    fun toPlaylist(plan: PromptPlaylistPlan, tracks: List<Track>): Playlist = Playlist(
        id = "prompt_ai_${plan.cleanTitle.lowercase(Locale.ROOT).hashCode().toUInt()}",
        name = plan.cleanTitle,
        description = "Prompted Playlist • ${plan.summary}",
        coverArtUrl = tracks.firstOrNull()?.coverArtUrl.orEmpty(),
        ownerName = "echo AI Studio",
        tracks = tracks
    )

    private fun estimatedEnergy(track: Track, genre: MusicGenre): Float {
        var base = when (genre) {
            MusicGenre.MASS_BEATS, MusicGenre.ELECTRONIC, MusicGenre.ROCK, MusicGenre.HIP_HOP -> 0.82f
            MusicGenre.TOL_TELUGU, MusicGenre.BOLLYWOOD, MusicGenre.GLOBAL_POP -> 0.62f
            MusicGenre.INDIE, MusicGenre.MELODIES, MusicGenre.DEVOTIONAL -> 0.38f
            MusicGenre.LO_FI -> 0.25f
            MusicGenre.ALL -> 0.55f
        }
        val titleLower = track.title.lowercase(Locale.ROOT)
        if (titleLower.contains("lofi") || titleLower.contains("acoustic") || titleLower.contains("unplugged") || titleLower.contains("reprise")) {
            base = (base - 0.22f).coerceAtLeast(0.15f)
        } else if (titleLower.contains("remix") || titleLower.contains("club") || titleLower.contains("anthem") || titleLower.contains("party")) {
            base = (base + 0.16f).coerceAtMost(1.0f)
        }
        return base
    }
}
