package com.spotify.clone.core.recommendation.model

import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.MusicMood
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Random
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One Daily Mix cluster produced by [OnDeviceTasteModel.clusterForMixes]. */
class MixCluster(
    val index: Int,
    val dominantGenre: MusicGenre,
    val centroid: FloatArray,
    val tracks: List<Track>
)

/**
 * On-device taste model. Signals in, ranked tracks out, nothing leaves the phone.
 *
 * Parts (all in this package): decayed [TasteProfile] with multi-centroid content taste, session/playlist
 * [ItemGraph] (tracks and artists), [ImplicitAls] item embeddings, a [LogisticRanker] trained online on
 * impression feature vectors and real outcomes, Thompson-sampling exploration, [Mmr] diversity and
 * [SphericalKMeans] for Daily Mixes.
 *
 * Concurrency: state lives in immutable values or concurrent maps; readers ([rankSync], affinity getters,
 * [snapshot]) never lock. Writers serialise on one private lock and each write is O(window), so
 * `recordOutcome` stays well below a millisecond. Heavy work (ALS retraining, persistence) runs on
 * background dispatchers and installs its result with a volatile write.
 */
class OnDeviceTasteModel(
    initialStore: ModelStore? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val persistDebounceMs: Long = 3_000L,
    private val alsParams: AlsParams = AlsParams(),
    private val autoTrainAls: Boolean = true
) : TasteModel {

    /** Persistence target; attach after construction with [attachStore] once the app files dir is known. */
    @Volatile var store: ModelStore? = initialStore
        private set

    fun attachStore(s: ModelStore?) { store = s }

    val profile = TasteProfile()
    val itemGraph = ItemGraph()
    val artistGraph = ItemGraph(maxItems = 1_500, maxNeighbors = 40)
    val ranker = LogisticRanker(RankFeatures.DIM, RankFeatures.INITIAL_WEIGHTS, RankFeatures.INITIAL_BIAS)

    private val writeLock = Any()
    private val persistLock = Any()
    private val impressions = ImpressionLog()
    private val sessions = ArrayDeque<StoredSession>()
    private val syncedLiked = HashSet<String>()

    // open (current) listening session, writer-owned
    private val openKeys = ArrayList<String>()
    private val openArtists = ArrayList<String>()
    private val openRewards = ArrayList<Float>()
    private var openStartedAt = 0L
    private var openLastAt = 0L
    private var graphDecayAtMs = 0L
    private var dirtySessions = 0

    private class TailItem(val key: String, val artistKey: String)

    @Volatile private var tail: List<TailItem> = emptyList()
    @Volatile var als: AlsModel? = null
        private set
    @Volatile var mixCentroids: List<FloatArray> = emptyList()
        private set
    @Volatile private var generation = 0

    private var persistJob: Job? = null
    private val alsRunning = AtomicBoolean(false)

    // =================================================================================================
    // TasteModel
    // =================================================================================================

    override suspend fun rank(request: RankRequest): List<ScoredTrack> =
        withContext(Dispatchers.Default) { rankSync(request) }

    override fun recordOutcome(outcome: TrackOutcome) {
        var trainAls = false
        synchronized(writeLock) {
            applyOutcome(outcome)
            if (autoTrainAls && dirtySessions >= ALS_RETRAIN_EVERY) trainAls = true
        }
        schedulePersist()
        if (trainAls) trainAlsInBackground()
    }

    override fun recordCollection(tracks: List<Track>, nowMs: Long) {
        if (tracks.size < 2) return
        synchronized(writeLock) {
            val infos = tracks.take(MAX_COLLECTION).map { TrackFeatures.info(it) }.distinctBy { it.key }
            if (infos.size < 2) return
            addCollection(infos, nowMs)
        }
        schedulePersist()
    }

    override fun snapshot(): TasteSnapshot {
        val now = System.currentTimeMillis()
        val st = ranker.state
        return TasteSnapshot(
            schemaVersion = ModelStore.SCHEMA_VERSION,
            events = profile.events,
            topArtists = profile.artists.entries.map { it.key to TasteDecay.squash(it.value.value(now)) }
                .sortedByDescending { it.second }.take(8),
            topGenres = profile.genres.entries.map { it.key to TasteDecay.squash(it.value.value(now)) }
                .sortedByDescending { it.second }.take(8),
            centroids = profile.centroids.size,
            graphItems = itemGraph.size,
            sessions = synchronized(writeLock) { sessions.size },
            alsItems = als?.itemCount ?: 0,
            rankerSteps = st.steps,
            rankerWeights = RankFeatures.NAMES.indices.associate { RankFeatures.NAMES[it] to st.weights[it] } + ("bias" to st.bias)
        )
    }

    // =================================================================================================
    // Ranking
    // =================================================================================================

    private class FeatureCtx(
        val now: Long,
        val part: DayPart,
        val nowYear: Int,
        val likedArtists: Set<String>,
        val anchorWeights: FloatArray,
        val anchorArtists: Array<String>,
        val anchorRows: Array<ItemGraph.Row?>,
        val anchorArtistRows: Array<ItemGraph.Row?>,
        val anchorKeys: Array<String>,
        val sessionVecs: List<FloatArray>,
        val centroidVecs: List<FloatArray>,
        val als: AlsModel?,
        val alsUser: FloatArray?
    )

    private fun buildFeatureCtx(now: Long, part: DayPart, favorites: List<Track>, recents: List<Track>): FeatureCtx {
        val favInfos = favorites.take(MAX_FAV_ANCHORS_SCAN).map { TrackFeatures.info(it) }
        val recentInfos = recents.take(6).map { TrackFeatures.info(it) }

        val anchorW = LinkedHashMap<String, Float>()
        val anchorArtist = HashMap<String, String>()
        fun anchor(key: String, artist: String, w: Float) {
            val cur = anchorW[key]
            if (cur == null || w > cur) anchorW[key] = w
            anchorArtist[key] = artist
        }
        recentInfos.forEachIndexed { i, inf -> anchor(inf.key, inf.artistKey, 1f / (1f + 0.3f * i)) }
        tail.asReversed().take(4).forEachIndexed { i, t -> anchor(t.key, t.artistKey, 1f / (1f + 0.3f * i)) }
        favInfos.take(8).forEach { inf -> anchor(inf.key, inf.artistKey, 0.7f) }

        val keys = anchorW.keys.toTypedArray()
        val weights = FloatArray(keys.size) { anchorW[keys[it]] ?: 0f }
        val artists = Array(keys.size) { anchorArtist[keys[it]] ?: "" }

        var centroidVecs = profile.centroids.filter { it.massAt(now) >= 0.05f }.map { it.vec }
        if (centroidVecs.isEmpty()) {
            val seedInfos = (favInfos.take(20) + recentInfos)
            if (seedInfos.isNotEmpty()) {
                val sum = FloatArray(TrackFeatures.DIM)
                for (inf in seedInfos) for (i in sum.indices) sum[i] += inf.vec[i]
                centroidVecs = listOf(VecMath.normalized(sum))
            }
        }

        val alsModel = als
        val alsUser = if (alsModel != null) foldInUser(alsModel, now, favInfos) else null

        return FeatureCtx(
            now = now,
            part = part,
            nowYear = 1970 + (now / 31_556_952_000L).toInt(),
            likedArtists = favInfos.mapTo(HashSet()) { it.artistKey },
            anchorWeights = weights,
            anchorArtists = artists,
            anchorRows = Array(keys.size) { itemGraph.row(keys[it]) },
            anchorArtistRows = Array(keys.size) { artistGraph.row(artists[it]) },
            anchorKeys = keys,
            sessionVecs = recentInfos.take(3).map { it.vec },
            centroidVecs = centroidVecs,
            als = alsModel,
            alsUser = alsUser
        )
    }

    private fun foldInUser(model: AlsModel, now: Long, favInfos: List<TrackInfo>): FloatArray? {
        val items = ArrayList<Pair<String, Float>>()
        for ((k, a) in profile.tracks) {
            val v = a.value(now)
            if (v >= 0.5f && model.contains(k)) items.add(k to (v / 2f).coerceAtMost(2f))
        }
        if (items.size > 80) items.sortByDescending { it.second }
        val top = if (items.size > 80) items.subList(0, 80) else items
        for (f in favInfos.take(20)) if (model.contains(f.key)) top.add(f.key to 1f)
        if (top.isEmpty()) return null
        return model.foldIn(top)
    }

    private fun computeFeatures(track: Track, info: TrackInfo, ctx: FeatureCtx, out: FloatArray) {
        val now = ctx.now
        val artistAff = TasteDecay.squash(profile.artistRaw(info.artistKey, now))
        val genreAff = TasteDecay.squash(profile.genreRaw(info.genre.id, now))
        val trackAff = TasteDecay.squash(profile.trackRaw(info.key, now))
        out[RankFeatures.ARTIST_AFFINITY] = artistAff
        out[RankFeatures.GENRE_AFFINITY] = genreAff
        out[RankFeatures.ITEM_GRAPH] = graphScore(info, ctx)
        out[RankFeatures.ALS_AFFINITY] = alsScore(info, ctx)
        out[RankFeatures.SESSION_SIMILARITY] = sessionSimilarity(info, ctx)
        out[RankFeatures.CONTENT_SIMILARITY] = contentSimilarity(info, ctx)
        out[RankFeatures.NOVELTY] = 1f - max(artistAff, max(0.5f * genreAff, trackAff))
        out[RankFeatures.FRESHNESS] = freshness(info, ctx)
        out[RankFeatures.CONTEXT_AFFINITY] = TasteDecay.squash(profile.contextRaw(info.genre.id, ctx.part, now))
        out[RankFeatures.POPULARITY] = if (info.playCountHint <= 0L) 0.4f else (ln(1.0 + info.playCountHint) / 20.0).toFloat().coerceIn(0f, 1f)
        val negArtist = profile.artists[info.artistKey]?.negativity(now) ?: 0f
        val negTrack = profile.tracks[info.key]?.negativity(now) ?: 0f
        out[RankFeatures.SKIP_PENALTY] = (negArtist / 3f + negTrack / 2f).coerceIn(0f, 1f)
        out[RankFeatures.LIKED] = if (track.isFavorite || info.artistKey in ctx.likedArtists) 1f else 0f
    }

    private fun contentSimilarity(info: TrackInfo, ctx: FeatureCtx): Float {
        if (ctx.centroidVecs.isEmpty()) return 0.5f
        var best = 0f
        for (c in ctx.centroidVecs) {
            val s = VecMath.dot(c, info.vec)
            if (s > best) best = s
        }
        return best.coerceAtMost(1f)
    }

    private fun sessionSimilarity(info: TrackInfo, ctx: FeatureCtx): Float {
        var best = 0f
        for (v in ctx.sessionVecs) {
            val s = VecMath.dot(v, info.vec)
            if (s > best) best = s
        }
        return best.coerceAtMost(1f)
    }

    private fun alsScore(info: TrackInfo, ctx: FeatureCtx): Float {
        val m = ctx.als ?: return 0f
        val u = ctx.alsUser ?: return 0f
        return m.predict(u, info.key).coerceIn(0f, 1f)
    }

    private fun freshness(info: TrackInfo, ctx: FeatureCtx): Float = when {
        info.releaseYear > 0 -> exp(-(ctx.nowYear - info.releaseYear).coerceAtLeast(0) / 1.5).toFloat()
        info.id.startsWith("apple_new_") -> 0.9f
        else -> 0.3f
    }

    /** Association of the candidate with the anchors through the item graph, artist graph and same-artist rule, 0..1. */
    private fun graphScore(info: TrackInfo, ctx: FeatureCtx): Float {
        if (ctx.anchorKeys.isEmpty()) return 0f
        var best = 0f
        val candItem = itemGraph.row(info.key)
        val candArtist = artistGraph.row(info.artistKey)
        for (a in ctx.anchorKeys.indices) {
            val w = ctx.anchorWeights[a]
            if (ctx.anchorKeys[a] == info.key) continue
            val row = ctx.anchorRows[a]
            if (row != null && candItem != null) {
                val e = row.neighbors[info.key]
                if (e != null) best = max(best, itemGraph.association(e, row.degree, candItem.degree) * w)
            }
            if (ctx.anchorArtists[a] == info.artistKey) {
                best = max(best, SAME_ARTIST_ASSOCIATION * w)
            } else {
                val arow = ctx.anchorArtistRows[a]
                if (arow != null && candArtist != null) {
                    val e = arow.neighbors[info.artistKey]
                    if (e != null) best = max(best, artistGraph.association(e, arow.degree, candArtist.degree) * w)
                }
            }
        }
        return best.coerceIn(0f, 1f)
    }

    fun rankSync(req: RankRequest): List<ScoredTrack> {
        val limit = req.limit
        if (limit <= 0 || req.candidates.isEmpty()) return emptyList()
        val c = req.context
        val now = c.nowMs

        val tracks = ArrayList<Track>(req.candidates.size)
        val infos = ArrayList<TrackInfo>(req.candidates.size)
        val seen = HashSet<String>(req.candidates.size * 2)
        for (t in req.candidates) {
            val inf = TrackFeatures.info(t)
            if (seen.add(inf.key)) { tracks.add(t); infos.add(inf) }
        }
        val n = tracks.size
        val ctx = buildFeatureCtx(now, c.daypart, c.favorites, c.recentlyPlayed)
        val st = ranker.state
        val recentKeys = c.recentlyPlayed.take(4).mapTo(HashSet()) { TrackFeatures.info(it).key }
        val explore = req.explore
        val seed = if (c.seed != 0L) c.seed else DEFAULT_SEED
        val armBonus = HashMap<String, Float>()
        val prefArtistKeys = c.preferredArtists.mapTo(HashSet()) { TrackKey.artist(it) }.filterTo(HashSet()) { it.isNotBlank() }
        val prefGenres = c.preferredGenres.filterTo(HashSet()) { it != MusicGenre.ALL }
        val prefMoods = c.preferredMoods
        val moodGenres = prefMoods.flatMapTo(HashSet()) { it.relatedGenres }
        val hasLangPrefs = c.preferredLanguages.isNotEmpty()
        val hasGlobalLang = c.preferredLanguages.any { it.equals("Global", ignoreCase = true) }

        val feats = arrayOfNulls<FloatArray>(n)
        val probs = FloatArray(n)
        val bonus = FloatArray(n)
        val scores = DoubleArray(n)
        for (i in 0 until n) {
            val x = FloatArray(RankFeatures.DIM)
            computeFeatures(tracks[i], infos[i], ctx, x)
            feats[i] = x
            val p = ranker.probability(st, x)
            probs[i] = p
            var b = 0f
            if (explore.enabled && explore.strength > 0f) {
                val gid = infos[i].genre.id
                b = armBonus.getOrPut(gid) {
                    val arm = profile.arms[gid]?.decayed(now)
                    explore.strength * Exploration.thompsonBonus(seed, gid, arm?.successes ?: 0f, arm?.failures ?: 0f)
                }
            }
            bonus[i] = b
            var prefAdj = 0.0
            val artistMatched = prefArtistKeys.isNotEmpty() && (
                infos[i].artistKey in prefArtistKeys ||
                    WorldOnboardingCatalog.extractArtistTokens(tracks[i].artistName)
                        .any { TrackKey.artist(it) in prefArtistKeys }
                )
            if (artistMatched) prefAdj += 0.36
            if (prefGenres.isNotEmpty()) {
                val exactGenre = infos[i].genre in prefGenres || prefGenres.any { it.matchesTrack(tracks[i]) }
                val neighborGenre = !exactGenre && infos[i].genre.neighborGenres().any { it in prefGenres }
                prefAdj += when {
                    exactGenre -> 0.28
                    neighborGenre -> 0.06
                    artistMatched -> 0.0
                    else -> -0.32
                }
            }
            if (prefMoods.isNotEmpty()) {
                val bestMood = prefMoods.maxOfOrNull { it.matchScore(tracks[i]) } ?: 0f
                val moodGenreMatch = infos[i].genre in moodGenres || moodGenres.any { it.matchesTrack(tracks[i]) }
                prefAdj += (bestMood - 0.35) * 0.35 + (if (moodGenreMatch) 0.08 else 0.0)
            }
            if (hasLangPrefs && !hasGlobalLang) {
                val langMatched = WorldOnboardingCatalog.matchesPreferredLanguages(tracks[i], c.preferredLanguages)
                if (langMatched) prefAdj += 0.30
                else if (!artistMatched) prefAdj -= 0.48
            }
            scores[i] = p + b + prefAdj + (if (infos[i].key in recentKeys) RECENT_PENALTY else 0.0)
        }

        // diversity
        val groupIds = HashMap<String, Int>()
        val groups = IntArray(n) { groupIds.getOrPut(infos[it].artistKey) { groupIds.size } }
        val vecs = Array<FloatArray?>(n) { infos[it].vec }
        val k = minOf(limit, n)
        val order = Mmr.rerank(scores, vecs, groups, k, req.diversity.toDouble())

        val chosen = order.toMutableList()
        val explored = HashSet<Int>()
        if (explore.enabled && explore.epsilon > 0f && n > limit && limit in 5..60) {
            val slots = max(1, (limit * explore.epsilon).roundToInt())
            insertExplorationSlots(
                chosen = chosen,
                explored = explored,
                slots = slots,
                n = n,
                tracks = tracks,
                infos = infos,
                feats = feats,
                probs = probs,
                scores = scores,
                seed = seed,
                limit = limit,
                preferredLanguages = c.preferredLanguages,
                preferredGenres = c.preferredGenres,
                preferredMoods = c.preferredMoods
            )
        }

        val favByArtist = HashMap<String, Track>()
        for (f in c.favorites) { val fi = TrackFeatures.info(f); if (!favByArtist.containsKey(fi.artistKey)) favByArtist[fi.artistKey] = f }

        val result = ArrayList<ScoredTrack>(chosen.size)
        for (idx in chosen) {
            val x = feats[idx]!!
            val reasons = reasonsFor(tracks[idx], infos[idx], x, st, favByArtist, ctx.part, idx in explored)
            result.add(
                ScoredTrack(
                    track = tracks[idx],
                    score = scores[idx],
                    reasons = reasons,
                    probability = probs[idx],
                    similarity = x[RankFeatures.CONTENT_SIMILARITY],
                    graphBoost = x[RankFeatures.ITEM_GRAPH],
                    exploration = bonus[idx]
                )
            )
        }

        val shelf = req.shelfId
        if (shelf != null) {
            synchronized(writeLock) {
                drainExpiredImpressions(now)
                for (idx in chosen) {
                    impressions.add(Impression(infos[idx].key, shelf, feats[idx]!!.copyOf(), now), ::onImpressionEvicted)
                }
            }
        }
        return result
    }

    /** Epsilon-greedy slots filled with high-novelty, decently scored candidates, chosen with a seeded generator. */
    private fun insertExplorationSlots(
        chosen: MutableList<Int>,
        explored: MutableSet<Int>,
        slots: Int,
        n: Int,
        tracks: List<Track>,
        infos: List<TrackInfo>,
        feats: Array<FloatArray?>,
        probs: FloatArray,
        scores: DoubleArray,
        seed: Long,
        limit: Int,
        preferredLanguages: Set<String>,
        preferredGenres: Set<MusicGenre>,
        preferredMoods: Set<MusicMood>
    ) {
        val inResult = HashSet<Int>(chosen)
        val sortedProbs = chosen.map { probs[it] }.sorted()
        val medianP = sortedProbs[sortedProbs.size / 2]
        val langRestricted = preferredLanguages.isNotEmpty() &&
            preferredLanguages.none { it.equals("Global", ignoreCase = true) }
        val activeGenres = preferredGenres.filterTo(HashSet()) { it != MusicGenre.ALL }
        val rawPool = (0 until n).filter { it !in inResult && feats[it]!![RankFeatures.NOVELTY] >= 0.6f && probs[it] >= medianP * 0.8f }
        val langPool = if (langRestricted) {
            rawPool.filter { WorldOnboardingCatalog.matchesPreferredLanguages(tracks[it], preferredLanguages) }
        } else {
            rawPool
        }
        val pool = when {
            activeGenres.isNotEmpty() -> langPool.filter { idx ->
                val g = infos[idx].genre
                g in activeGenres || activeGenres.any { it.matchesTrack(tracks[idx]) }
            }
            preferredMoods.isNotEmpty() -> langPool.filter { idx ->
                preferredMoods.any { it.matchesTrack(tracks[idx]) }
            }
            langRestricted -> langPool.ifEmpty { rawPool }
            else -> langPool
        }
        if (pool.isEmpty()) return
        val rng = Random(seed xor 0x5DEECE66DL)
        val avail = pool.toMutableList()
        repeat(minOf(slots, avail.size)) {
            // weighted draw by score
            var total = 0.0
            for (i in avail) total += scores[i].coerceAtLeast(0.01)
            var r = rng.nextDouble() * total
            var pickPos = avail.size - 1
            for (j in avail.indices) {
                r -= scores[avail[j]].coerceAtLeast(0.01)
                if (r <= 0.0) { pickPos = j; break }
            }
            val pick = avail.removeAt(pickPos)
            if (chosen.size >= limit) chosen.removeAt(chosen.size - 1)
            val at = 2 + rng.nextInt(max(1, chosen.size - 1))
            chosen.add(at.coerceAtMost(chosen.size), pick)
            explored.add(pick)
        }
    }

    private fun reasonsFor(
        track: Track,
        info: TrackInfo,
        x: FloatArray,
        st: RankerState,
        favByArtist: Map<String, Track>,
        part: DayPart,
        exploredSlot: Boolean
    ): List<String> {
        val out = ArrayList<String>(3)
        val liked = favByArtist[info.artistKey]
        if (exploredSlot) out.add("Discover • ${info.genre.shortLabel}")
        if (liked != null && liked.id != track.id) out.add("Because you liked ${liked.title}")
        // top two positive contributors
        var b1 = -1; var v1 = REASON_MIN_CONTRIBUTION
        var b2 = -1; var v2 = REASON_MIN_CONTRIBUTION
        for (f in 0 until RankFeatures.DIM) {
            if (f == RankFeatures.SKIP_PENALTY || f == RankFeatures.POPULARITY) continue
            val v = st.weights[f] * x[f]
            if (v > v1) { b2 = b1; v2 = v1; b1 = f; v1 = v } else if (v > v2) { b2 = f; v2 = v }
        }
        for (f in intArrayOf(b1, b2)) {
            if (f < 0) continue
            val label = when (f) {
                RankFeatures.ARTIST_AFFINITY, RankFeatures.LIKED -> "More from ${displayArtist(track)}"
                RankFeatures.GENRE_AFFINITY, RankFeatures.CONTEXT_AFFINITY -> "${part.label} • ${info.genre.shortLabel}"
                RankFeatures.ITEM_GRAPH -> "Often played with your favorites"
                RankFeatures.ALS_AFFINITY -> "Similar to what you've been playing"
                RankFeatures.SESSION_SIMILARITY -> "Fits your current listening"
                RankFeatures.CONTENT_SIMILARITY -> "Matches your liked vibes"
                RankFeatures.NOVELTY -> "Discover • ${info.genre.shortLabel}"
                RankFeatures.FRESHNESS -> "Fresh release • ${info.genre.shortLabel}"
                else -> null
            }
            if (label != null && label !in out) out.add(label)
        }
        if (out.isEmpty()) out.add(info.genre.shortLabel)
        return out
    }

    private fun displayArtist(track: Track): String =
        track.artistName.substringBefore(',').substringBefore('&').trim().ifBlank { track.artistName }

    /** Content/graph association of [candidate] with [anchors], 0..1; used by the legacy `getCoOccurrenceBoost`. */
    fun coOccurrenceBoost(candidate: Track, anchors: List<Track>): Float {
        if (anchors.isEmpty()) return 0f
        val now = System.currentTimeMillis()
        val info = TrackFeatures.info(candidate)
        val ctx = buildFeatureCtx(now, DayPart.now(), emptyList(), anchors)
        val graph = graphScore(info, ctx)
        var maxCos = 0f
        for (a in anchors) maxCos = max(maxCos, VecMath.dot(TrackFeatures.info(a).vec, info.vec))
        return (graph * 0.65f + maxCos * 0.35f).coerceIn(0f, 1f)
    }

    // =================================================================================================
    // Affinities
    // =================================================================================================

    fun artistAffinity(artistName: String, nowMs: Long): Float {
        val key = TrackKey.artist(artistName)
        if (key.isBlank()) return 0f
        return TasteDecay.squash(profile.artistRaw(key, nowMs))
    }

    fun genreAffinity(genre: MusicGenre, nowMs: Long): Float = TasteDecay.squash(profile.genreRaw(genre.id, nowMs))

    /** Genres ordered by decayed model preference + history + onboarding priors + active moods. */
    @JvmOverloads
    fun rankedGenres(
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        onboarded: Set<MusicGenre>,
        nowMs: Long,
        preferredMoods: Set<MusicMood> = emptySet()
    ): List<MusicGenre> {
        val history = HashMap<MusicGenre, Float>()
        for (t in favorites) { val g = TrackFeatures.info(t).genre; history[g] = (history[g] ?: 0f) + 2.0f }
        recentlyPlayed.forEachIndexed { idx, t ->
            val g = TrackFeatures.info(t).genre
            history[g] = (history[g] ?: 0f) + 1.5f / (1f + idx * 0.15f)
        }
        val moodGenres = preferredMoods.flatMapTo(HashSet()) { it.relatedGenres }
        val onboardBoost = if (history.isEmpty()) 6.0f else 3.2f
        val scored = MusicGenre.selectableGenres.map { g ->
            val moodBonus = if (g in moodGenres) 1.5f else 0f
            g to (profile.genreRaw(g.id, nowMs) + (history[g] ?: 0f) + (if (g in onboarded) onboardBoost else 0f) + moodBonus)
        }
        return scored.sortedByDescending { it.second }.map { it.first }
    }

    // =================================================================================================
    // Seeding and liked batches
    // =================================================================================================

    /** Onboarding priors: they decay like likes (half-life 120 d) instead of staying forever. */
    @JvmOverloads
    fun seed(
        artistKeys: Collection<String>,
        genreIds: Collection<String>,
        languageGenreIds: Collection<String>,
        seedTracks: List<Pair<Track, Float>>,
        selectedSongs: List<Track>,
        nowMs: Long,
        resetPriorSeeds: Boolean = false
    ) {
        synchronized(writeLock) {
            if (resetPriorSeeds) {
                val keepArtists = artistKeys.mapTo(HashSet()) { it }
                val keepGenres = genreIds.toSet()
                if (profile.events == 0) {
                    profile.artists.clear()
                    profile.genres.clear()
                    profile.tracks.clear()
                } else {
                    profile.artists.keys.filter { it !in keepArtists }.forEach { k ->
                        profile.artists[k]?.let { aff ->
                            if (aff.play <= 0f) profile.artists.remove(k)
                            else profile.artists[k] = Affinity(aff.play, 0f, aff.atMs)
                        }
                    }
                    profile.genres.keys.filter { it !in keepGenres }.forEach { k ->
                        profile.genres[k]?.let { aff ->
                            if (aff.play <= 0f) profile.genres.remove(k)
                            else profile.genres[k] = Affinity(aff.play, 0f, aff.atMs)
                        }
                    }
                }
                profile.centroids = emptyList()
                mixCentroids = emptyList()
                syncedLiked.clear()
            }
            for ((t, w) in seedTracks) {
                val info = TrackFeatures.info(t)
                profile.updateCentroids(info.vec, w * 4f, nowMs)
                profile.bumpTrack(info.key, w * 3f, true, false, nowMs)
            }
            for (a in artistKeys) profile.seedArtist(a, 4.0f, nowMs)
            for (t in selectedSongs) profile.seedArtist(TrackFeatures.info(t).artistKey, 4.0f, nowMs)
            for (g in genreIds) if (g.isNotBlank()) profile.seedGenre(g, 4.0f, nowMs)
            val langWeight = if (genreIds.isEmpty()) 2.5f else 0.6f
            for (g in languageGenreIds) if (g.isNotBlank() && g !in genreIds) profile.seedGenre(g, langWeight, nowMs)
            if (selectedSongs.size >= 2) syncLikedLocked(selectedSongs)
        }
        schedulePersist()
    }

    /**
     * Feeds newly liked tracks to the graph as one pseudo-playlist. Idempotent: tracks that were already
     * synced are ignored, so repeated calls with the same library cost one hash lookup per track.
     */
    fun syncLiked(liked: List<Track>) {
        if (liked.size < 2) return
        val changed = synchronized(writeLock) { syncLikedLocked(liked) }
        if (changed) schedulePersist()
    }

    private fun syncLikedLocked(liked: List<Track>): Boolean {
        val fresh = ArrayList<TrackInfo>()
        for (t in liked) {
            val inf = TrackFeatures.info(t)
            if (syncedLiked.add(inf.key)) fresh.add(inf)
            if (fresh.size >= MAX_COLLECTION) break
        }
        if (syncedLiked.size > 5_000) syncedLiked.clear()
        if (fresh.size < 2) return false
        itemGraph.addSequence(fresh.map { it.key }, null, window = 3, scale = 0.4f)
        artistGraph.addSequence(fresh.map { it.artistKey }, null, window = 3, scale = 0.4f)
        return true
    }

    // =================================================================================================
    // Outcome application (writer side)
    // =================================================================================================

    private fun applyOutcome(o: TrackOutcome) {
        val now = o.atMs
        val info = TrackFeatures.info(o.track)
        val r = o.reward
        val part = o.daypart ?: hourPart(now)
        drainExpiredImpressions(now)

        // 1. ranker training on serve-time (or pre-update) features
        val label = when {
            r >= 0.5f -> 1f
            r <= -0.5f -> 0f
            else -> null
        }
        if (o.kind == OutcomeKind.PLAY_START) impressions.peek(info.key)?.engaged = true
        if (label != null) {
            val imp = impressions.resolve(info.key)
            val x = imp?.features ?: FloatArray(RankFeatures.DIM).also {
                computeFeatures(o.track, info, buildFeatureCtx(now, part, emptyList(), emptyList()), it)
            }
            ranker.train(x, label, (0.8f + 0.2f * kotlin.math.abs(r)).coerceAtMost(1.5f))
        }

        // 2. profile
        val explicitPos = o.kind.explicit && r > 0f
        val undo = o.kind == OutcomeKind.UNLIKE || o.kind == OutcomeKind.DISMISS
        profile.bumpArtist(info.artistKey, r, explicitPos, undo, now)
        profile.bumpGenre(info.genre.id, r, explicitPos, undo, now)
        profile.bumpContext(info.genre.id, part, r, now)
        profile.bumpTrack(info.key, r, explicitPos, undo, now)
        profile.updateCentroids(info.vec, r, now)
        if (r >= 0.5f) profile.armSuccess(info.genre.id, true, now)
        else if (r <= -0.5f) profile.armSuccess(info.genre.id, false, now)
        profile.events++

        // 3. sessions and graph
        if (r > 0.2f) addToSession(info, r, now)
        maybeDecayGraph(now)
    }

    private fun addToSession(info: TrackInfo, r: Float, now: Long) {
        if (openKeys.isNotEmpty() && (now - openLastAt > SESSION_GAP_MS || now < openLastAt - SESSION_GAP_MS)) closeSession()
        if (openKeys.isEmpty()) openStartedAt = now
        val last = openKeys.size - 1
        if (last >= 0 && openKeys[last] == info.key) {
            val old = openRewards[last]
            if (r > old) {
                // upgrade the pair weights already added for this entry (PLAY_START -> COMPLETION)
                for (d in 1..GRAPH_WINDOW) {
                    val j = last - d
                    if (j < 0) break
                    val rj = openRewards[j]
                    val delta = (sqrt(r * rj) - sqrt(old * rj)) / d
                    if (delta > 0f) {
                        itemGraph.addEdge(info.key, openKeys[j], delta)
                        if (openArtists[j] != info.artistKey) artistGraph.addEdge(info.artistKey, openArtists[j], delta)
                    }
                }
                openRewards[last] = r
            }
        } else {
            for (d in 1..GRAPH_WINDOW) {
                val j = openKeys.size - d
                if (j < 0) break
                val w = sqrt(r * openRewards[j]) / d
                itemGraph.addEdge(info.key, openKeys[j], w)
                if (openArtists[j] != info.artistKey) artistGraph.addEdge(info.artistKey, openArtists[j], w)
            }
            openKeys.add(info.key); openArtists.add(info.artistKey); openRewards.add(r)
            if (openKeys.size >= MAX_SESSION_LEN) { closeSessionKeepTail(); openLastAt = now; publishTail(); return }
        }
        openLastAt = now
        publishTail()
    }

    private fun closeSession() {
        if (openKeys.size >= 2) {
            sessions.addLast(StoredSession(openKeys.toList(), openRewards.toFloatArray(), openStartedAt))
            while (sessions.size > MAX_SESSIONS) sessions.removeFirst()
            dirtySessions++
        }
        openKeys.clear(); openArtists.clear(); openRewards.clear()
        publishTail()
    }

    private fun closeSessionKeepTail() {
        val keepFrom = (openKeys.size - GRAPH_WINDOW).coerceAtLeast(0)
        val tk = openKeys.subList(keepFrom, openKeys.size).toList()
        val ta = openArtists.subList(keepFrom, openArtists.size).toList()
        val tr = openRewards.subList(keepFrom, openRewards.size).toList()
        closeSession()
        openKeys.addAll(tk); openArtists.addAll(ta); openRewards.addAll(tr)
    }

    private fun publishTail() {
        val from = (openKeys.size - 6).coerceAtLeast(0)
        tail = (from until openKeys.size).map { TailItem(openKeys[it], openArtists[it]) }
    }

    private fun addCollection(infos: List<TrackInfo>, nowMs: Long) {
        val keys = infos.map { it.key }
        itemGraph.addSequence(keys, null, window = GRAPH_WINDOW, scale = 0.6f)
        artistGraph.addSequence(infos.map { it.artistKey }, null, window = GRAPH_WINDOW, scale = 0.6f)
        sessions.addLast(StoredSession(keys, FloatArray(keys.size) { 1f }, nowMs))
        while (sessions.size > MAX_SESSIONS) sessions.removeFirst()
        dirtySessions++
    }

    private fun maybeDecayGraph(now: Long) {
        if (graphDecayAtMs == 0L) { graphDecayAtMs = now; return }
        val days = (now - graphDecayAtMs) / TasteDecay.MS_PER_DAY
        if (days >= 1.0) {
            val f = ItemGraph.dailyFactor(days)
            itemGraph.decayAll(f)
            artistGraph.decayAll(f)
            graphDecayAtMs = now
        }
    }

    private fun drainExpiredImpressions(now: Long) {
        impressions.drainExpired(now) { imp -> if (!imp.engaged) ranker.train(imp.features, 0f, IGNORED_WEIGHT) }
    }

    private fun onImpressionEvicted(imp: Impression) {
        if (!imp.engaged) ranker.train(imp.features, 0f, IGNORED_WEIGHT)
    }

    private fun hourPart(now: Long): DayPart {
        val cal = Calendar.getInstance()
        cal.timeInMillis = now
        return DayPart.ofHour(cal.get(Calendar.HOUR_OF_DAY))
    }

    // =================================================================================================
    // ALS
    // =================================================================================================

    private fun trainAlsInBackground() {
        if (!alsRunning.compareAndSet(false, true)) return
        scope.launch(Dispatchers.Default) {
            try { trainAlsNow() } finally { alsRunning.set(false) }
        }
    }

    /** Synchronous retrain from the stored sessions (warm start from the previous model). Returns false if too little data. */
    fun trainAlsNow(): Boolean {
        val rows = synchronized(writeLock) {
            dirtySessions = 0
            val list = ArrayList<SparseRow>(sessions.size + 1)
            for (s in sessions) list.add(SparseRow(s.keys, s.rewards))
            if (openKeys.size >= 2) list.add(SparseRow(openKeys.toList(), openRewards.toFloatArray()))
            list
        }
        val model = ImplicitAls.fit(rows, alsParams, als) ?: return false
        als = model
        schedulePersist()
        return true
    }

    // =================================================================================================
    // Daily Mix clustering
    // =================================================================================================

    fun clusterForMixes(
        pool: List<Track>,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        k: Int,
        maxIterations: Int,
        nowMs: Long
    ): List<MixCluster> {
        if (k <= 0) return emptyList()
        val seen = HashSet<String>()
        val tracks = ArrayList<Track>()
        val infos = ArrayList<TrackInfo>()
        for (t in pool) { val i = TrackFeatures.info(t); if (seen.add(i.key)) { tracks.add(t); infos.add(i) } }
        if (infos.size < 3) return emptyList()
        val kk = minOf(k, infos.size / 3).coerceAtLeast(1)

        // user history points: favourites and recent plays (weighted), falls back to the pool itself
        val histKeys = HashSet<String>()
        val histVecs = ArrayList<FloatArray>()
        val histW = ArrayList<Float>()
        for (f in favorites) { val i = TrackFeatures.info(f); if (histKeys.add(i.key)) { histVecs.add(i.vec); histW.add(2.0f) } }
        recentlyPlayed.forEachIndexed { idx, t ->
            val i = TrackFeatures.info(t)
            if (histKeys.add(i.key)) { histVecs.add(i.vec); histW.add(1.5f / (1f + idx * 0.15f)) }
        }
        val usePool = histVecs.size < kk
        val points = if (usePool) infos.map { it.vec } else histVecs
        val weights = if (usePool) null else histW.toFloatArray()

        val warm = synchronized(writeLock) { mixCentroids.takeIf { it.size == minOf(kk, points.size) } }
        val res = SphericalKMeans.cluster(points, weights, kk, maxIterations.coerceAtLeast(1), seed = MIX_SEED, init = warm)
        val cents = res.centroids

        val order: IntArray = synchronized(writeLock) {
            // stable order: match to yesterday's centroids by cosine, else heaviest first
            val prev = mixCentroids
            val ord: IntArray = if (prev.size == cents.size && prev.isNotEmpty()) {
                val used = BooleanArray(cents.size)
                IntArray(prev.size) { p ->
                    var bi = -1; var bs = -2f
                    for (c in cents.indices) if (!used[c]) { val s = VecMath.dot(prev[p], cents[c]); if (s > bs) { bs = s; bi = c } }
                    used[bi] = true
                    bi
                }
            } else {
                val mass = FloatArray(cents.size)
                for (i in res.assignments.indices) mass[res.assignments[i]] += weights?.get(i) ?: 1f
                (cents.indices).sortedByDescending { mass[it] }.toIntArray()
            }
            mixCentroids = ord.map { cents[it] }
            ord
        }

        // assign pool tracks to the nearest centroid
        val members = Array(cents.size) { ArrayList<Int>() }
        for (i in infos.indices) {
            var best = 0; var bs = -2f
            for (c in cents.indices) { val s = VecMath.dot(infos[i].vec, cents[c]); if (s > bs) { bs = s; best = c } }
            members[best].add(i)
        }

        val out = ArrayList<MixCluster>()
        for (pos in order.indices) {
            val c = order[pos]
            val idxs = members[c]
            if (idxs.size < 3) continue
            val ranked = idxs.sortedByDescending { VecMath.dot(infos[it].vec, cents[c]) }
            val dominant = idxs.groupingBy { infos[it].genre }.eachCount().maxByOrNull { it.value }?.key ?: MusicGenre.GLOBAL_POP
            val sameGenreRanked = ranked.filter { infos[it].genre == dominant || dominant.matchesTrack(tracks[it]) }
            val cohesiveRanked = if (sameGenreRanked.size >= 3) {
                sameGenreRanked
            } else {
                val neighbors = dominant.neighborGenres().toSet()
                val neighborRanked = ranked.filter { it !in sameGenreRanked && infos[it].genre in neighbors }
                (sameGenreRanked + neighborRanked).ifEmpty { ranked }
            }
            val familiar = cohesiveRanked.filter { isFamiliar(infos[it], nowMs) }
            val unheard = cohesiveRanked.filter { !isFamiliar(infos[it], nowMs) }
            val picked = LinkedHashSet<Int>()
            familiar.take(MIX_SIZE * 7 / 10).forEach { picked.add(it) }
            unheard.take(MIX_SIZE - picked.size).forEach { picked.add(it) }
            for (i in cohesiveRanked) { if (picked.size >= MIX_SIZE) break; picked.add(i) }
            val artistIds = HashMap<String, Int>()
            val spread = ArtistSpread.spread(picked.toList()) { artistIds.getOrPut(infos[it].artistKey) { artistIds.size } }
            out.add(MixCluster(pos + 1, dominant, cents[c], spread.map { tracks[it] }))
        }
        return out
    }

    private fun isFamiliar(info: TrackInfo, now: Long): Boolean =
        profile.trackRaw(info.key, now) > 0.3f || profile.artistRaw(info.artistKey, now) > 1.0f

    // =================================================================================================
    // Persistence and lifecycle
    // =================================================================================================

    fun toPersisted(): PersistedModel = synchronized(writeLock) {
        val st = ranker.state
        val a = als
        PersistedModel(
            savedAtMs = System.currentTimeMillis(),
            events = profile.events,
            artists = HashMap(profile.artists),
            genres = HashMap(profile.genres),
            genreDaypart = HashMap(profile.genreDaypart),
            tracks = HashMap(profile.tracks),
            arms = HashMap(profile.arms),
            centroids = profile.centroids,
            rankerWeights = st.weights.copyOf(),
            rankerBias = st.bias,
            rankerSteps = st.steps,
            itemGraph = itemGraph.export(),
            artistGraph = artistGraph.export(),
            sessions = sessions.toList() + (if (openKeys.size >= 2) listOf(StoredSession(openKeys.toList(), openRewards.toFloatArray(), openStartedAt)) else emptyList()),
            mixCentroids = mixCentroids,
            syncedLiked = HashSet(syncedLiked),
            graphDecayAtMs = graphDecayAtMs,
            als = a?.let { StoredAls(it.rank, it.keys.toList(), it.factors.copyOf(), it.lambda, it.alpha) }
        )
    }

    fun restore(p: PersistedModel) {
        var needAls = false
        synchronized(writeLock) {
            clearLocked()
            profile.artists.putAll(p.artists); profile.genres.putAll(p.genres)
            profile.genreDaypart.putAll(p.genreDaypart); profile.tracks.putAll(p.tracks)
            profile.arms.putAll(p.arms)
            profile.centroids = p.centroids
            profile.events = p.events
            if (p.rankerWeights.size == RankFeatures.DIM) ranker.restore(p.rankerWeights, p.rankerBias, p.rankerSteps)
            itemGraph.import(p.itemGraph); artistGraph.import(p.artistGraph)
            p.sessions.forEach { sessions.addLast(it) }
            while (sessions.size > MAX_SESSIONS) sessions.removeFirst()
            mixCentroids = p.mixCentroids
            syncedLiked.addAll(p.syncedLiked)
            graphDecayAtMs = p.graphDecayAtMs
            p.als?.let {
                if (it.factors.size == it.rank * it.keys.size && it.rank > 0) {
                    als = AlsModel.rebuild(it.rank, it.keys.toTypedArray(), it.factors, it.lambda, it.alpha)
                }
            }
            needAls = als == null && sessions.size >= alsParams.minRows
        }
        if (needAls && autoTrainAls) trainAlsInBackground()
    }

    /** Loads the persisted file if present. Returns true when a model was restored. */
    fun load(): Boolean {
        val p = store?.load() ?: return false
        restore(p)
        return true
    }

    /** Wipes all learned state and deletes the file; a pending debounced save can no longer resurrect it. */
    fun reset(deleteStore: Boolean = true) {
        synchronized(writeLock) {
            generation++
            persistJob?.cancel()
            persistJob = null
            clearLocked()
        }
        if (deleteStore) synchronized(persistLock) { store?.delete() }
    }

    fun shutdown() {
        persistJob?.cancel()
        scope.coroutineContext[Job]?.cancel()
    }

    private fun clearLocked() {
        profile.clear(); itemGraph.clear(); artistGraph.clear(); impressions.clear()
        ranker.restore(RankFeatures.INITIAL_WEIGHTS, RankFeatures.INITIAL_BIAS, 0)
        sessions.clear(); syncedLiked.clear()
        openKeys.clear(); openArtists.clear(); openRewards.clear(); tail = emptyList()
        als = null; mixCentroids = emptyList(); dirtySessions = 0; graphDecayAtMs = 0L
    }

    private fun schedulePersist() {
        if (store == null) return
        val gen = generation
        synchronized(writeLock) {
            persistJob?.cancel()
            persistJob = scope.launch(Dispatchers.IO) {
                delay(persistDebounceMs)
                persistNow(gen)
            }
        }
    }

    /** Writes the current state immediately (backup export, app going to background). */
    fun flush() { persistNow(generation) }

    private fun persistNow(gen: Int) {
        val st = store ?: return
        synchronized(persistLock) {
            if (gen != generation) return
            val snap = toPersisted()
            st.save(snap)
        }
    }

    companion object {
        const val SESSION_GAP_MS = 30L * 60_000L
        const val MAX_SESSIONS = 300
        const val MAX_SESSION_LEN = 80
        const val MAX_COLLECTION = 60
        const val GRAPH_WINDOW = 4
        const val ALS_RETRAIN_EVERY = 20
        private const val MAX_FAV_ANCHORS_SCAN = 400
        private const val SAME_ARTIST_ASSOCIATION = 0.45f
        private const val RECENT_PENALTY = -0.18
        private const val IGNORED_WEIGHT = 0.2f
        private const val REASON_MIN_CONTRIBUTION = 0.15f
        private const val DEFAULT_SEED = 0x5EEDL
        private const val MIX_SEED = 17L
        private const val MIX_SIZE = 15
    }
}
