package com.spotify.clone.core.recommendation

import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.SmartRadioQueue
import com.spotify.clone.core.recommendation.model.ArtistSpread
import com.spotify.clone.core.recommendation.model.TrackKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class TasteMatchTier(val label: String) {
    VERY_HIGH("90%+ Soulmates"),
    HIGH("High Resonance"),
    MEDIUM("Balanced Blend"),
    LOW("Wild Contrast")
}

data class BlendProfilePreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val tasteVector: FloatArray
)

data class TasteMatchResult(
    val partnerName: String,
    val matchPercent: Int,
    val tier: TasteMatchTier,
    val sharedArtists: List<String>,
    val sharedGenres: List<MusicGenre>,
    val blendedPlaylist: Playlist
)

/**
 * Taste Match and Blend. Cosine similarity between the sum of the listener's favourite and recent genre-prior
 * vectors (12 numbers, a metadata prior, not audio) and a shareable taste code ("echo://blend/...") or a
 * preset archetype. [TasteMatchResult.matchPercent] is that cosine times 100, nothing more.
 * [TasteMatchResult.sharedArtists] are the artists in the blended list.
 */
object TasteBlendEngine {

    val partnerPresets: List<BlendProfilePreset> = listOf(
        BlendProfilePreset(
            id = "tollywood_cinema",
            name = "Hyderabad Cinema Buff",
            subtitle = "Anirudh, DSP, S.S. Thaman & Sid Sriram heavy",
            tasteVector = normalize(floatArrayOf(0.75f, 0.72f, 0.45f, 0.72f, 0.70f, 1.0f, 0.30f, 0.15f, 0.15f, 0.82f, 0.90f, 0.75f))
        ),
        BlendProfilePreset(
            id = "afterhours_synth",
            name = "Midnight Synth & Pop",
            subtitle = "The Weeknd, Billie Eilish, Daft Punk & Lo-Fi",
            tasteVector = normalize(floatArrayOf(0.68f, 0.52f, 0.48f, 0.78f, 0.70f, 0.05f, 0.05f, 0.96f, 0.85f, 0.62f, 0.40f, 0.82f))
        ),
        BlendProfilePreset(
            id = "desi_acoustic",
            name = "Bollywood Acoustic Soul",
            subtitle = "Arijit Singh, Shilpa Rao, Pritam & Unplugged",
            tasteVector = normalize(floatArrayOf(0.42f, 0.66f, 0.82f, 0.40f, 0.45f, 0.32f, 1.0f, 0.20f, 0.10f, 0.95f, 0.55f, 0.65f))
        ),
        BlendProfilePreset(
            id = "festival_hype",
            name = "Gym & Festival Bass",
            subtitle = "Mass Beats, Hip-Hop, Trap & High-BPM EDM",
            tasteVector = normalize(floatArrayOf(0.98f, 0.76f, 0.12f, 0.96f, 0.95f, 0.45f, 0.20f, 0.55f, 0.98f, 0.30f, 0.58f, 0.85f))
        )
    )

    fun exportUserTasteCode(favorites: List<Track>, recentlyPlayed: List<Track>): String {
        val vec = buildUserVector(favorites, recentlyPlayed)
        val encoded = vec.joinToString(",") { String.format(Locale.US, "%.2f", it) }
        return "echo://blend/$encoded"
    }

    fun parseTasteCode(code: String): FloatArray? {
        val raw = code.trim().removePrefix("echo://blend/").removePrefix("echo:blend:")
        val parts = raw.split(",").mapNotNull { it.trim().toFloatOrNull()?.takeIf(Float::isFinite) }
        if (parts.size != EchoTasteMlModel.EMBEDDING_DIM) return null
        return normalize(parts.toFloatArray())
    }

    private val NON_ALNUM = Regex("[^a-z0-9]")

    /** Same as [computeBlend], off the main thread. */
    suspend fun computeBlendAsync(
        partnerName: String,
        partnerVector: FloatArray,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        catalogPool: List<Track>
    ): TasteMatchResult = withContext(Dispatchers.Default) {
        computeBlend(partnerName, partnerVector, favorites, recentlyPlayed, catalogPool)
    }

    fun computeBlend(
        partnerName: String,
        partnerVector: FloatArray,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        catalogPool: List<Track>
    ): TasteMatchResult {
        val userVec = buildUserVector(favorites, recentlyPlayed)
        val normPartner = normalize(partnerVector)
        val cos = EchoTasteMlModel.cosineSimilarity(userVec, normPartner)
        val matchPercent = (cos.coerceIn(0f, 1f) * 100f).roundToInt()
        val tier = when {
            matchPercent >= 88 -> TasteMatchTier.VERY_HIGH
            matchPercent >= 74 -> TasteMatchTier.HIGH
            matchPercent >= 56 -> TasteMatchTier.MEDIUM
            else -> TasteMatchTier.LOW
        }

        // Midpoint centroid vector between User and Partner
        val midpoint = FloatArray(EchoTasteMlModel.EMBEDDING_DIM) { i ->
            (userVec[i] + normPartner.getOrElse(i) { 0f }) * 0.5f
        }
        val normMid = normalize(midpoint)

        val cleanPool = catalogPool
            .filter { !EchoRecommendationEngine.isDismissed(it) && !EchoRecommendationEngine.isJunkTitle(it.title) }
            .distinctBy { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }

        val rankedBlend = cleanPool.map { track ->
            val v = EchoTasteMlModel.embedTrack(track)
            val simMid = EchoTasteMlModel.cosineSimilarity(v, normMid)
            val simUser = EchoTasteMlModel.cosineSimilarity(v, userVec)
            val simPartner = EchoTasteMlModel.cosineSimilarity(v, normPartner)
            // Balance tracks that sit near BOTH listeners (high midpoint, low imbalance)
            val balance = 1f - kotlin.math.abs(simUser - simPartner) * 0.5f
            track to (simMid * 0.65f + balance * 0.35f)
        }.sortedByDescending { it.second }.take(18).map { it.first }

        val groups = HashMap<String, Int>()
        val interleaved = ArtistSpread.spread(rankedBlend) { groups.getOrPut(TrackKey.artist(it.artistName)) { groups.size } }
        val sharedArtists = interleaved.map { EchoRecommendationEngine.primaryArtistOf(it.artistName) }
            .distinct()
            .take(5)
        val sharedGenres = interleaved.map { MusicGenre.inferGenre(it) }
            .filter { it != MusicGenre.ALL }
            .distinct()
            .take(3)

        val playlist = Playlist(
            id = "blend_${partnerName.lowercase(Locale.ROOT).replace(NON_ALNUM, "_")}",
            name = "Blend: You + $partnerName",
            description = "$matchPercent% Taste Match (${tier.label}) • ${sharedArtists.take(3).joinToString(", ")}",
            coverArtUrl = interleaved.firstOrNull()?.coverArtUrl.orEmpty(),
            ownerName = "echo Blend",
            tracks = interleaved
        )

        return TasteMatchResult(
            partnerName = partnerName,
            matchPercent = matchPercent,
            tier = tier,
            sharedArtists = sharedArtists,
            sharedGenres = sharedGenres,
            blendedPlaylist = playlist
        )
    }

    private fun buildUserVector(favorites: List<Track>, recentlyPlayed: List<Track>): FloatArray {
        val acc = FloatArray(EchoTasteMlModel.EMBEDDING_DIM)
        val items = favorites.map { it to 1.6f } + recentlyPlayed.map { it to 1.0f }
        if (items.isEmpty()) {
            return normalize(floatArrayOf(0.6f, 0.6f, 0.5f, 0.6f, 0.6f, 0.5f, 0.5f, 0.6f, 0.4f, 0.7f, 0.5f, 0.6f))
        }
        for ((track, w) in items) {
            val v = EchoTasteMlModel.embedTrack(track)
            for (i in acc.indices) acc[i] += v[i] * w
        }
        return normalize(acc)
    }

    private fun normalize(v: FloatArray): FloatArray {
        var sq = 0f
        for (x in v) sq += x * x
        val norm = sqrt(sq).coerceAtLeast(1e-6f)
        return FloatArray(v.size) { i -> v[i] / norm }
    }
}
