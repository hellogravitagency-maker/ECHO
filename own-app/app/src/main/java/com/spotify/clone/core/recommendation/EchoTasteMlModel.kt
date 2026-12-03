package com.spotify.clone.core.recommendation

import android.content.Context
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.MusicMood
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.model.DayPart
import com.spotify.clone.core.recommendation.model.ExploreConfig
import com.spotify.clone.core.recommendation.model.Exploration
import com.spotify.clone.core.recommendation.model.Mmr
import com.spotify.clone.core.recommendation.model.ModelStore
import com.spotify.clone.core.recommendation.model.OnDeviceTasteModel
import com.spotify.clone.core.recommendation.model.OutcomeKind
import com.spotify.clone.core.recommendation.model.RankContext
import com.spotify.clone.core.recommendation.model.RankRequest
import com.spotify.clone.core.recommendation.model.ScoredTrack
import com.spotify.clone.core.recommendation.model.TasteModel
import com.spotify.clone.core.recommendation.model.TasteSnapshot
import com.spotify.clone.core.recommendation.model.TrackFeatures
import com.spotify.clone.core.recommendation.model.TrackKey
import com.spotify.clone.core.recommendation.model.TrackOutcome
import com.spotify.clone.core.recommendation.model.VecMath
import java.io.File

/**
 * Legacy signal types. New code should use [TrackOutcome] / [OutcomeKind] on [TasteModel] directly.
 * `weight` and `rewardLabel` are kept only for source compatibility.
 */
enum class TasteSignalType(val weight: Float, val rewardLabel: Float, internal val kind: OutcomeKind) {
    PLAY_START(0.12f, 0.62f, OutcomeKind.PLAY_START),
    COMPLETION(0.28f, 0.88f, OutcomeKind.COMPLETION),
    LIKE(0.48f, 1.0f, OutcomeKind.LIKE),
    REPLAY(0.32f, 0.92f, OutcomeKind.REPEAT),
    UNLIKE(-0.22f, 0.25f, OutcomeKind.UNLIKE),
    EARLY_SKIP(-0.34f, 0.05f, OutcomeKind.SKIP_EARLY)
}

/**
 * Legacy prediction row. `enjoyProbability` is the calibrated logistic probability, `matchPercent` is that
 * probability as a percentage (1..99), not a similarity. `ucbExplorationBonus` is the Thompson exploration
 * bonus. `reasons` lists all explanation labels, `reasonTag` is the first.
 */
data class MlTrackPrediction(
    val track: Track,
    val enjoyProbability: Float,
    val cosineSimilarity: Float,
    val ucbExplorationBonus: Float,
    val coOccurrenceBoost: Float,
    val totalScore: Double,
    val matchPercent: Int,
    val reasonTag: String,
    val reasons: List<String> = emptyList()
)

data class TasteCluster(
    val id: String,
    val dominantGenre: MusicGenre,
    val centroid: FloatArray,
    val tracks: List<Track>
)

/**
 * Thin facade over the on-device taste model in `core/recommendation/model`. Public names are kept for the
 * existing callers; everything is delegated to [OnDeviceTasteModel] (session-graph, implicit ALS, online
 * logistic ranker, Thompson exploration, incremental MMR, spherical k-means).
 *
 * The legacy methods are synchronous but lock-free on the read path. Heavy callers should still invoke them
 * from a background dispatcher, or use the suspend [rank].
 */
object EchoTasteMlModel : TasteModel {

    /** Dimension of [embedTrack], the 12-D genre prior (cold start only, not an audio analysis). */
    const val EMBEDDING_DIM = TrackFeatures.PRIOR_DIM

    private const val LEGACY_PREFS = "echo_ml_taste_model_v1"
    private const val LEGACY_KEY = "ml_state_json"

    @Volatile
    private var engine = OnDeviceTasteModel()

    @Volatile
    private var initialized = false

    /** The model behind this facade, for new feed builders. */
    val model: TasteModel get() = engine

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        val store = ModelStore(File(app.filesDir, "reco"))
        engine.attachStore(store)
        if (!engine.load()) importLegacyPrefs(app)
        initialized = true
    }

    /** Re-reads the persisted file (after a backup restore replaced it). */
    @Synchronized
    fun reload(): Boolean = engine.load()

    /** Writes the model now (backup export, app going to background). */
    fun flush() = engine.flush()

    /** Serialised model for backups, or null when nothing was learned yet. */
    fun exportState(): ByteArray? {
        if (engine.profile.events == 0 && engine.itemGraph.size == 0) return null
        return ModelStore.encode(engine.toPersisted())
    }

    /** Restores a model produced by [exportState]. Returns false for corrupt or too new data. */
    fun importState(bytes: ByteArray): Boolean {
        val p = ModelStore.decode(bytes) ?: return false
        engine.restore(p)
        engine.flush()
        return true
    }

    /** Wipes everything learned (Reset App). The persisted file is deleted and cannot be rewritten by a pending save. */
    fun clearAll() = resetForTests()

    fun resetForTests() {
        engine.reset(deleteStore = true)
    }

    // ---------------------------------------------------------------------------------------------
    // TasteModel
    // ---------------------------------------------------------------------------------------------

    override suspend fun rank(request: RankRequest): List<ScoredTrack> = engine.rank(request)
    override fun recordOutcome(outcome: TrackOutcome) = engine.recordOutcome(outcome)
    override fun recordCollection(tracks: List<Track>, nowMs: Long) = engine.recordCollection(tracks, nowMs)
    override fun snapshot(): TasteSnapshot = engine.snapshot()

    // ---------------------------------------------------------------------------------------------
    // Legacy API
    // ---------------------------------------------------------------------------------------------

    /** 12-D genre/semantic prior vector (unit length). A cold-start prior, not audio analysis. */
    fun embedTrack(track: Track): FloatArray = TrackFeatures.info(track).prior12.copyOf()

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float = VecMath.cosineSafe(a, b)

    @JvmOverloads
    fun seedFromPreferences(
        artists: Set<String>,
        genreIds: Set<String>,
        languages: Set<String>,
        catalogSeedTracks: List<Track>,
        selectedSongTracks: List<Track> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        moodIds: Set<String> = emptySet(),
        resetPreviousSeeds: Boolean = false
    ) {
        val artistKeys = artists.map { TrackKey.artist(it) }.filter { it.isNotBlank() }.toSet()
        val selectedKeys = selectedSongTracks.map { TrackFeatures.info(it).key }.toSet()
        val moodGenres = MusicMood.fromIds(moodIds).flatMapTo(HashSet()) { m -> m.relatedGenres.map { it.id } }
        val effectiveGenreIds = (genreIds + moodGenres).filter { it.isNotBlank() }.toSet()

        // Strictly prioritize selected songs, then selected artists, then tracks matching BOTH language & genre
        val artistMatched = catalogSeedTracks.filter { t ->
            val info = TrackFeatures.info(t)
            info.artistKey in artistKeys ||
                WorldOnboardingCatalog.extractArtistTokens(t.artistName).any { TrackKey.artist(it) in artistKeys }
        }
        val langAndGenreMatched = catalogSeedTracks.filter { t ->
            val info = TrackFeatures.info(t)
            val langOk = languages.isEmpty() || WorldOnboardingCatalog.matchesPreferredLanguages(t, languages)
            val genreOk = effectiveGenreIds.isEmpty() || info.genre.id in effectiveGenreIds
            langOk && genreOk
        }
        val genreFallback = if (langAndGenreMatched.isEmpty()) {
            catalogSeedTracks.filter { TrackFeatures.info(it).genre.id in effectiveGenreIds }
        } else emptyList()

        val matched = (selectedSongTracks + artistMatched + langAndGenreMatched + genreFallback)
            .distinctBy { TrackFeatures.info(it).key }
        val seedTracks = matched.take(18).map { t ->
            val info = TrackFeatures.info(t)
            val w = when {
                info.key in selectedKeys -> 0.50f
                info.artistKey in artistKeys -> 0.40f
                else -> 0.25f
            }
            t to w
        }
        val languageGenres = languages.flatMap { lang ->
            runCatching { WorldOnboardingCatalog.genresForLanguage(lang).toList() }.getOrDefault(emptyList())
        }
        engine.seed(
            artistKeys = artistKeys,
            genreIds = effectiveGenreIds,
            languageGenreIds = languageGenres,
            seedTracks = seedTracks,
            selectedSongs = selectedSongTracks,
            nowMs = nowMs,
            resetPriorSeeds = resetPreviousSeeds
        )
    }

    fun recordInteraction(
        track: Track,
        signal: TasteSignalType,
        timeBucket: TimeOfDayBucket = EchoRecommendationEngine.getTimeOfDayBucket(),
        nowMs: Long = System.currentTimeMillis()
    ) {
        engine.recordOutcome(
            TrackOutcome(track, signal.kind, nowMs, signal.kind.defaultReward, DayPart.valueOf(timeBucket.name))
        )
    }

    /** Feeds new likes to the graph as one pseudo-playlist; idempotent (already synced tracks are ignored). */
    fun syncLikedCoOccurrence(likedTracks: List<Track>) = engine.syncLiked(likedTracks)

    fun getDecayedArtistAffinity(artistName: String, nowMs: Long = System.currentTimeMillis()): Float =
        engine.artistAffinity(artistName, nowMs)

    fun getDecayedGenreAffinity(genre: MusicGenre, nowMs: Long = System.currentTimeMillis()): Float =
        engine.genreAffinity(genre, nowMs)

    fun getRankedPreferredGenres(
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        nowMs: Long = System.currentTimeMillis()
    ): List<MusicGenre> =
        engine.rankedGenres(
            favorites = favorites,
            recentlyPlayed = recentlyPlayed,
            onboarded = EchoRecommendationEngine.getOnboardedGenres(),
            nowMs = nowMs,
            preferredMoods = EchoRecommendationEngine.getOnboardedMoods()
        )

    fun rankCandidatesWithMl(
        candidates: List<Track>,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        timeBucket: TimeOfDayBucket = EchoRecommendationEngine.getTimeOfDayBucket(),
        limit: Int = 12,
        lambdaMmr: Float = 0.74f,
        explorationAlpha: Float = 0.28f,
        dailySeed: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ): List<MlTrackPrediction> {
        if (limit <= 0) return emptyList()
        val clean = candidates.filter { !EchoRecommendationEngine.isJunkTitle(it.title) }
        if (clean.isEmpty()) return emptyList()
        val request = RankRequest(
            candidates = clean,
            context = RankContext(
                favorites = favorites,
                recentlyPlayed = recentlyPlayed,
                daypart = DayPart.valueOf(timeBucket.name),
                nowMs = nowMs,
                seed = dailySeed,
                preferredLanguages = EchoRecommendationEngine.getOnboardedLanguages(),
                preferredGenres = EchoRecommendationEngine.getOnboardedGenres(),
                preferredArtists = EchoRecommendationEngine.getOnboardedArtists(),
                preferredMoods = EchoRecommendationEngine.getOnboardedMoods()
            ),
            limit = limit,
            explore = ExploreConfig(enabled = explorationAlpha > 0f, strength = explorationAlpha),
            diversity = lambdaMmr
        )
        return engine.rankSync(request).map { it.toPrediction() }
    }

    private fun ScoredTrack.toPrediction() = MlTrackPrediction(
        track = track,
        enjoyProbability = probability,
        cosineSimilarity = similarity,
        ucbExplorationBonus = exploration,
        coOccurrenceBoost = graphBoost,
        totalScore = score,
        matchPercent = Math.round(probability * 100f).coerceIn(1, 99),
        reasonTag = reasons.firstOrNull().orEmpty().ifBlank { MusicGenre.inferGenre(track).shortLabel },
        reasons = reasons
    )

    /** Spherical k-means Daily Mix clusters over the user's history vectors, pool tracks assigned by cosine. */
    fun clusterTracksForDailyMixes(
        pool: List<Track>,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        k: Int = 3,
        maxIterations: Int = 6
    ): List<TasteCluster> {
        if (k <= 0) return emptyList()
        val clean = pool.filter { !EchoRecommendationEngine.isJunkTitle(it.title) }
        return engine.clusterForMixes(clean, favorites, recentlyPlayed, k, maxIterations, System.currentTimeMillis())
            .map { TasteCluster("cluster_${it.index}_${it.dominantGenre.id}", it.dominantGenre, it.centroid, it.tracks) }
    }

    /**
     * Incremental MMR (O(k*n)) over already scored predictions. [embeddings] are keyed by track id, any
     * dimension; tracks without an embedding count as dissimilar.
     */
    fun mmrRerank(
        predictions: List<MlTrackPrediction>,
        embeddings: Map<String, FloatArray>,
        limit: Int,
        lambda: Float = 0.74f
    ): List<MlTrackPrediction> {
        if (limit <= 0) return emptyList()
        if (predictions.size <= 1) return predictions
        val groupIds = HashMap<String, Int>()
        val scores = DoubleArray(predictions.size) { predictions[it].totalScore }
        val groups = IntArray(predictions.size) { groupIds.getOrPut(TrackFeatures.info(predictions[it].track).artistKey) { groupIds.size } }
        val vecs = Array(predictions.size) { embeddings[predictions[it].track.id]?.let(VecMath::normalized) }
        return Mmr.rerank(scores, vecs, groups, limit, lambda.toDouble()).map { predictions[it] }
    }

    fun getCoOccurrenceBoost(candidate: Track, anchorTracks: List<Track>): Float =
        engine.coOccurrenceBoost(candidate, anchorTracks)

    fun ucbBonus(totalPulls: Int, armPulls: Int, alpha: Float = 0.28f): Float =
        Exploration.ucbBonus(totalPulls, armPulls, alpha)

    /** One-time best-effort import of the old SharedPreferences JSON (artist and genre scores only). */
    private fun importLegacyPrefs(app: Context) {
        runCatching {
            val prefs = app.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
            val raw = prefs.getString(LEGACY_KEY, null) ?: return
            val root = org.json.JSONObject(raw)
            val now = System.currentTimeMillis()
            val artists = root.optJSONObject("artists")
            val genres = root.optJSONObject("genres")
            val artistKeys = ArrayList<String>()
            artists?.keys()?.forEach { k -> artistKeys.add(TrackKey.artist(k)) }
            val genreIds = ArrayList<String>()
            genres?.keys()?.forEach { k -> genreIds.add(k) }
            engine.seed(artistKeys, genreIds, emptyList(), emptyList(), emptyList(), now)
            prefs.edit().remove(LEGACY_KEY).apply()
        }
    }
}
