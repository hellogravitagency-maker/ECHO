package com.spotify.clone.core.recommendation

import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.SmartRadioQueue
import com.spotify.clone.core.recommendation.model.ArtistSpread
import com.spotify.clone.core.recommendation.model.TrackKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLDecoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class TasteMatchTier(val label: String) {
    VERY_HIGH("Sonic Soulmates"),
    HIGH("High Resonance"),
    MEDIUM("Balanced Blend"),
    LOW("Wild Contrast")
}

enum class BlendTrackSource(val label: String) {
    SHARED("Both"),
    YOURS("You"),
    PARTNER("Friend")
}

data class BlendDimensionOverlap(
    val label: String,
    val userScore: Float,
    val partnerScore: Float,
)

data class BlendMixTrack(
    val track: Track,
    val source: BlendTrackSource,
)

data class ParsedTasteCode(
    val vector: FloatArray,
    val label: String? = null,
)

data class BlendProfilePreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val tasteVector: FloatArray,
    val vibeTag: String = "",
)

data class TasteMatchResult(
    val partnerName: String,
    val matchPercent: Int,
    val tier: TasteMatchTier,
    val sharedArtists: List<String>,
    val sharedGenres: List<MusicGenre>,
    val blendedPlaylist: Playlist,
    val dimensionOverlap: List<BlendDimensionOverlap> = emptyList(),
    val trackSources: List<BlendMixTrack> = emptyList(),
    val blendStory: String = "",
    val blendBalance: Float = 0.5f,
)

/**
 * Taste Match and Blend. Cosine similarity between the sum of the listener's favourite and recent genre-prior
 * vectors (12 numbers, a metadata prior, not audio) and a shareable taste code ("echo://blend/...") or a
 * preset archetype. [TasteMatchResult.matchPercent] is that cosine times 100.
 */
object TasteBlendEngine {

    val partnerPresets: List<BlendProfilePreset> = listOf(
        BlendProfilePreset(
            id = "tollywood_cinema",
            name = "Hyderabad Cinema Buff",
            subtitle = "Anirudh, DSP, S.S. Thaman & Sid Sriram heavy",
            tasteVector = normalize(floatArrayOf(0.75f, 0.72f, 0.45f, 0.72f, 0.70f, 1.0f, 0.30f, 0.15f, 0.15f, 0.82f, 0.90f, 0.75f)),
            vibeTag = "Tollywood",
        ),
        BlendProfilePreset(
            id = "afterhours_synth",
            name = "Midnight Synth & Pop",
            subtitle = "The Weeknd, Billie Eilish, Daft Punk & Lo-Fi",
            tasteVector = normalize(floatArrayOf(0.68f, 0.52f, 0.48f, 0.78f, 0.70f, 0.05f, 0.05f, 0.96f, 0.85f, 0.62f, 0.40f, 0.82f)),
            vibeTag = "Synth Pop",
        ),
        BlendProfilePreset(
            id = "desi_acoustic",
            name = "Bollywood Acoustic Soul",
            subtitle = "Arijit Singh, Shilpa Rao, Pritam & Unplugged",
            tasteVector = normalize(floatArrayOf(0.42f, 0.66f, 0.82f, 0.40f, 0.45f, 0.32f, 1.0f, 0.20f, 0.10f, 0.95f, 0.55f, 0.65f)),
            vibeTag = "Acoustic",
        ),
        BlendProfilePreset(
            id = "festival_hype",
            name = "Gym & Festival Bass",
            subtitle = "Mass Beats, Hip-Hop, Trap & High-BPM EDM",
            tasteVector = normalize(floatArrayOf(0.98f, 0.76f, 0.12f, 0.96f, 0.95f, 0.45f, 0.20f, 0.55f, 0.98f, 0.30f, 0.58f, 0.85f)),
            vibeTag = "High BPM",
        ),
        BlendProfilePreset(
            id = "late_night_lofi",
            name = "Late Night Lo-Fi",
            subtitle = "Soft Chillhop, Indie Ballads & Rainy Acoustic",
            tasteVector = normalize(floatArrayOf(0.22f, 0.48f, 0.94f, 0.32f, 0.25f, 0.15f, 0.25f, 0.62f, 0.20f, 0.72f, 0.35f, 0.55f)),
            vibeTag = "Chill",
        ),
        BlendProfilePreset(
            id = "retro_classics",
            name = "Timeless Anthems",
            subtitle = "Golden OSTs, Classic Rock & Evergreen Melodies",
            tasteVector = normalize(floatArrayOf(0.65f, 0.70f, 0.62f, 0.50f, 0.58f, 0.48f, 0.52f, 0.72f, 0.18f, 0.84f, 0.88f, 0.22f)),
            vibeTag = "Classics",
        ),
    )

    fun exportUserShortCode(
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
    ): String {
        val digits = encodeSixDigits(buildUserVector(favorites, recentlyPlayed))
        return "${digits.substring(0, 3)}-${digits.substring(3, 6)}"
    }

    const val SHARE_BASE_URL = "https://hellogravitagency-maker.github.io/ECHO"

    fun exportUserTasteCode(
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        ownerName: String? = null,
    ): String {
        val vec = buildUserVector(favorites, recentlyPlayed)
        val digits = encodeSixDigits(vec)
        val vibe = inferVibeSlug(vec)
        val userSlug = ownerName?.trim()?.let(::slugify)?.takeIf { it.isNotEmpty() }
        return if (userSlug != null) {
            "$SHARE_BASE_URL/blend/$userSlug/$vibe-$digits"
        } else {
            "$SHARE_BASE_URL/blend/$vibe-$digits"
        }
    }

    fun buildPlaylistShareLink(
        result: TasteMatchResult,
        ownerName: String? = null,
    ): String {
        val slug = slugify(result.blendedPlaylist.name).ifEmpty {
            "blend-you-${slugify(result.partnerName).ifEmpty { "friend" }}"
        }
        return "$SHARE_BASE_URL/playlist/$slug"
    }

    /**
     * Resolves a preset archetype from a clean playlist slug or id such as
     * `"blend-you-hyderabad-cinema-buff"`, `"you-and-hyderabad-cinema-buff"`, or `"tollywood_cinema"`.
     */
    fun resolvePresetFromSlug(slugOrId: String): BlendProfilePreset? {
        val clean = slugOrId.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return null
        val hyphenNorm = slugify(clean)
        return partnerPresets.firstOrNull { preset ->
            val pSlug = slugify(preset.name)
            val idSlug = slugify(preset.id)
            hyphenNorm == pSlug ||
                hyphenNorm == idSlug ||
                hyphenNorm == "blend-you-$pSlug" ||
                hyphenNorm == "blend-you-$idSlug" ||
                hyphenNorm == "blend-$pSlug" ||
                hyphenNorm.endsWith("-and-$pSlug") ||
                hyphenNorm.endsWith("-you-$pSlug")
        }
    }

    fun buildPlaylistShareMessage(
        result: TasteMatchResult,
        ownerName: String? = null,
    ): String {
        val link = buildPlaylistShareLink(result, ownerName)
        return "${result.blendedPlaylist.name} · ${result.matchPercent}% Taste Match on ECHO (${result.blendedPlaylist.tracks.size} songs)\n$link"
    }

    fun parseTasteCode(code: String): FloatArray? = parseTasteCodeWithName(code)?.vector

    fun parseTasteCodeWithName(code: String): ParsedTasteCode? {
        val rawInput = code.trim()
        if (rawInput.isEmpty()) return null

        val matchedPrefix = listOf(
            "$SHARE_BASE_URL/blend/",
            "http://hellogravitagency-maker.github.io/ECHO/blend/",
            "echo://blend/",
            "https://echomusic.app/blend/",
            "https://echo.music/blend/",
            "echo:blend:",
        ).firstOrNull { rawInput.contains(it, ignoreCase = true) }
        val afterScheme = (if (matchedPrefix != null) {
            rawInput.substring(rawInput.indexOf(matchedPrefix, ignoreCase = true) + matchedPrefix.length)
        } else {
            rawInput
        }).trim()
        val querySep = afterScheme.indexOfAny(charArrayOf('?', '#'))
        val bodyPart = (if (querySep >= 0) afterScheme.substring(0, querySep) else afterScheme).trim('/')
        val metaPart = if (querySep >= 0) afterScheme.substring(querySep + 1) else ""

        // 1. Legacy 12-float format: echo://blend/0.41,0.35,...?name=...
        val floatParts = bodyPart.split(",").mapNotNull { it.trim().toFloatOrNull()?.takeIf(Float::isFinite) }
        if (floatParts.size == EchoTasteMlModel.EMBEDDING_DIM) {
            if (floatParts.all { abs(it) < 1e-6f }) return null
            val legacyLabel = metaPart
                .split("&")
                .firstOrNull { it.startsWith("name=", ignoreCase = true) }
                ?.substringAfter("=")
                ?.let { rawName -> runCatching { URLDecoder.decode(rawName, "UTF-8") }.getOrNull()?.trim() }
                ?.takeIf { it.isNotEmpty() }
            return ParsedTasteCode(
                vector = normalize(floatParts.toFloatArray()),
                label = legacyLabel,
            )
        }

        // 2. Clean URL format: echo://blend/<owner>/<vibe>-748592 or echo://blend/<vibe>-748592
        val segments = bodyPart.split("/").filter { it.isNotBlank() }
        val lastSeg = segments.lastOrNull().orEmpty()
        val trailingDigits = SIX_DIGIT_SUFFIX.find(lastSeg)?.groupValues?.getOrNull(1)
        if (trailingDigits != null) {
            val vec = expandSixDigitCode(trailingDigits) ?: return null
            val ownerLabel = if (segments.size >= 2) {
                slugToDisplayName(segments[segments.size - 2])
            } else {
                null
            }
            return ParsedTasteCode(vector = vec, label = ownerLabel)
        }

        // 3. Direct 6-digit PIN format: 748-592, 748592, or ECHO-748-592
        val compactPin = bodyPart.replace(Regex("[\\s-]"), "").removePrefix("ECHO").removePrefix("echo")
        if (compactPin.length == 6 && compactPin.all { it.isDigit() }) {
            val vec = expandSixDigitCode(compactPin) ?: return null
            return ParsedTasteCode(vector = vec, label = null)
        }

        return null
    }

    private fun encodeSixDigits(vec: FloatArray): String {
        val axes = floatArrayOf(
            maxOf(vec.getOrElse(0) { 0f }, vec.getOrElse(4) { 0f }),
            vec.getOrElse(1) { 0f },
            vec.getOrElse(2) { 0f },
            maxOf(vec.getOrElse(3) { 0f }, vec.getOrElse(8) { 0f }),
            maxOf(vec.getOrElse(5) { 0f }, vec.getOrElse(6) { 0f }, vec.getOrElse(10) { 0f }),
            maxOf(vec.getOrElse(7) { 0f }, vec.getOrElse(9) { 0f }),
        )
        val peak = axes.maxOrNull()?.coerceAtLeast(0.1f) ?: 1f
        return buildString(6) {
            for (a in axes) {
                val digit = ((a / peak) * 9f).roundToInt().coerceIn(0, 9)
                append(digit)
            }
        }
    }

    private fun expandSixDigitCode(digits: String): FloatArray? {
        if (digits.length != 6 || digits.any { !it.isDigit() } || digits.all { it == '0' }) return null
        val f = FloatArray(6) { idx -> (digits[idx] - '0') / 9f }
        val vec = floatArrayOf(
            f[0].coerceAtLeast(0.05f),
            f[1].coerceAtLeast(0.05f),
            f[2].coerceAtLeast(0.05f),
            f[3].coerceAtLeast(0.05f),
            (f[0] * 0.9f).coerceAtLeast(0.05f),
            f[4] * 0.85f,
            f[4] * 0.70f,
            f[5] * 0.90f,
            f[3] * 0.65f,
            f[5].coerceAtLeast(0.10f),
            f[4] * 0.80f,
            ((f[0] + f[5]) * 0.5f).coerceAtLeast(0.15f),
        )
        return normalize(vec)
    }

    private fun inferVibeSlug(vec: FloatArray): String {
        val regional = maxOf(vec.getOrElse(5) { 0f }, vec.getOrElse(6) { 0f }, vec.getOrElse(10) { 0f })
        val acoustic = vec.getOrElse(2) { 0f }
        val synthElectronic = vec.getOrElse(8) { 0f }
        val energy = vec.getOrElse(0) { 0f }
        return when {
            regional >= acoustic && regional >= synthElectronic && regional >= 0.35f -> "cinema-soul"
            acoustic >= energy && acoustic >= 0.35f -> "acoustic-chill"
            synthElectronic >= energy && synthElectronic >= 0.35f -> "synth-beats"
            energy >= 0.45f -> "high-energy"
            else -> "melodic-pop"
        }
    }

    private fun slugify(raw: String): String = raw
        .lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .take(36)

    private fun slugToDisplayName(slug: String): String? {
        val words = slug.split("-").filter { it.isNotBlank() && !it.equals("listener", ignoreCase = true) }
        if (words.isEmpty()) return null
        return words.joinToString(" ") { w ->
            w.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString() }
        }
    }

    private val SIX_DIGIT_SUFFIX = Regex("(\\d{6})$")
    private val NON_ALNUM = Regex("[^a-z0-9]")

    private val DIMENSION_META = listOf(
        0 to "Energy",
        1 to "Mood",
        2 to "Acoustic",
        3 to "Groove",
        9 to "Vocals",
        10 to "Cinematic",
    )

    /** Same as [computeBlend], off the main thread. */
    suspend fun computeBlendAsync(
        partnerName: String,
        partnerVector: FloatArray,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        catalogPool: List<Track>,
        blendBalance: Float = 0.5f,
    ): TasteMatchResult = withContext(Dispatchers.Default) {
        computeBlend(partnerName, partnerVector, favorites, recentlyPlayed, catalogPool, blendBalance)
    }

    fun computeBlend(
        partnerName: String,
        partnerVector: FloatArray,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        catalogPool: List<Track>,
        blendBalance: Float = 0.5f,
    ): TasteMatchResult {
        val clampedBalance = blendBalance.coerceIn(0.15f, 0.85f)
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

        // Weighted centroid vector between User (1 - blendBalance) and Partner (blendBalance)
        val midpoint = FloatArray(EchoTasteMlModel.EMBEDDING_DIM) { i ->
            userVec[i] * (1f - clampedBalance) + normPartner.getOrElse(i) { 0f } * clampedBalance
        }
        val normMid = normalize(midpoint)

        val favKeys = favorites.mapTo(HashSet()) { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }
        val cleanPool = catalogPool
            .filter { !EchoRecommendationEngine.isDismissed(it) && !EchoRecommendationEngine.isJunkTitle(it.title) }
            .distinctBy { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }

        val trackSims = HashMap<String, Pair<Float, Float>>(cleanPool.size)
        val scored = cleanPool.map { track ->
            val v = EchoTasteMlModel.embedTrack(track)
            val simMid = EchoTasteMlModel.cosineSimilarity(v, normMid)
            val simUser = EchoTasteMlModel.cosineSimilarity(v, userVec)
            val simPartner = EchoTasteMlModel.cosineSimilarity(v, normPartner)
            val trackKey = SmartRadioQueue.normalizedSongKey(track.title, track.artistName)
            trackSims[trackKey] = simUser to simPartner
            val favBonus = if (trackKey in favKeys) 0.04f else 0f
            Triple(track, trackKey, floatArrayOf(simMid, simUser, simPartner, favBonus))
        }

        val totalTarget = minOf(20, scored.size)
        val bridgeQuota = (totalTarget * 0.30f).roundToInt().coerceAtLeast(1)
        val remainingSlots = (totalTarget - bridgeQuota).coerceAtLeast(0)
        val partnerQuota = (remainingSlots * clampedBalance).roundToInt()
        val userQuota = (remainingSlots - partnerQuota).coerceAtLeast(0)

        val pickedKeys = HashSet<String>(totalTarget)
        val bridgePicks = scored
            .sortedByDescending { (_, _, s) -> s[0] * 0.72f + (1f - abs(s[1] - s[2])) * 0.28f + s[3] * 0.5f }
            .take(bridgeQuota)
            .onEach { (_, key, _) -> pickedKeys.add(key) }
        val partnerPicks = scored
            .asSequence()
            .sortedByDescending { (_, _, s) -> s[2] - abs(s[1] - s[2]) * 0.12f }
            .filter { (_, key, _) -> key !in pickedKeys }
            .take(partnerQuota)
            .toList()
            .onEach { (_, key, _) -> pickedKeys.add(key) }
        val userPicks = scored
            .asSequence()
            .sortedByDescending { (_, _, s) -> s[1] + s[3] }
            .filter { (_, key, _) -> key !in pickedKeys }
            .take(userQuota)
            .toList()
            .onEach { (_, key, _) -> pickedKeys.add(key) }

        val combined = buildList {
            val maxLen = maxOf(bridgePicks.size, partnerPicks.size, userPicks.size)
            for (i in 0 until maxLen) {
                bridgePicks.getOrNull(i)?.let { add(it.first) }
                partnerPicks.getOrNull(i)?.let { add(it.first) }
                userPicks.getOrNull(i)?.let { add(it.first) }
            }
            if (size < totalTarget) {
                scored.sortedByDescending { (_, _, s) -> s[0] }.forEach { (track, key, _) ->
                    if (size < totalTarget && pickedKeys.add(key)) add(track)
                }
            }
        }

        val partnerPickIds = partnerPicks.mapTo(HashSet()) { it.second }
        val userPickIds = userPicks.mapTo(HashSet()) { it.second }
        val groups = HashMap<String, Int>()
        val interleaved = ArtistSpread.spread(combined) { groups.getOrPut(TrackKey.artist(it.artistName)) { groups.size } }
        val mixTracks = interleaved.map { track ->
            val key = SmartRadioQueue.normalizedSongKey(track.title, track.artistName)
            val (simU, simP) = trackSims[key] ?: (0.5f to 0.5f)
            val diff = simU - simP
            val src = when {
                key in partnerPickIds && diff < -0.02f -> BlendTrackSource.PARTNER
                key in userPickIds && diff > 0.02f -> BlendTrackSource.YOURS
                abs(diff) <= 0.09f || (simU >= 0.72f && simP >= 0.72f) -> BlendTrackSource.SHARED
                diff > 0f -> BlendTrackSource.YOURS
                else -> BlendTrackSource.PARTNER
            }
            BlendMixTrack(track = track, source = src)
        }

        val sharedArtists = interleaved.map { EchoRecommendationEngine.primaryArtistOf(it.artistName) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(5)
        val sharedGenres = interleaved.map { MusicGenre.inferGenre(it) }
            .filter { it != MusicGenre.ALL }
            .distinct()
            .take(3)

        val dimensionOverlap = buildDimensionOverlap(userVec, normPartner)
        val topAxis = dimensionOverlap.maxByOrNull { minOf(it.userScore, it.partnerScore) }?.label
        val blendStory = when {
            topAxis != null && sharedGenres.isNotEmpty() ->
                "Shared ${sharedGenres.first().shortLabel} pulse with high $topAxis alignment"
            topAxis != null ->
                "Built around mutual $topAxis overlap"
            else ->
                "Tailored mix balancing both listening profiles"
        }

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
            blendedPlaylist = playlist,
            dimensionOverlap = dimensionOverlap,
            trackSources = mixTracks,
            blendStory = blendStory,
            blendBalance = clampedBalance,
        )
    }

    private fun buildDimensionOverlap(userVec: FloatArray, partnerVec: FloatArray): List<BlendDimensionOverlap> {
        val raw = DIMENSION_META.map { (idx, label) ->
            Triple(label, userVec.getOrElse(idx) { 0f }, partnerVec.getOrElse(idx) { 0f })
        }
        val peak = raw.maxOfOrNull { maxOf(it.second, it.third) }?.coerceAtLeast(0.25f) ?: 1f
        return raw
            .map { (label, u, p) ->
                BlendDimensionOverlap(
                    label = label,
                    userScore = (u / peak).coerceIn(0.08f, 1f),
                    partnerScore = (p / peak).coerceIn(0.08f, 1f),
                )
            }
            .sortedByDescending { it.userScore + it.partnerScore }
            .take(4)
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
