package com.spotify.clone.core.data

import com.spotify.clone.core.model.songCount
import android.util.Log
import com.spotify.clone.core.model.Artist
import com.spotify.clone.core.model.EditorialBanner
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/** Single source for "this year" so catalog queries and badges do not rot every January. */
internal object CatalogYear {
    val current: Int = java.time.Year.now().value
    val currentText: String = current.toString()
}

enum class TrendingRegion(
    val id: String,
    val label: String,
    val countryCode: String,
    val regionalQuery: String
) {
    GLOBAL("global", "Global", "US", "global top hits ${CatalogYear.current}"),
    INDIA("india", "India", "IN", "trending indian hits ${CatalogYear.current}"),
    HYDERABAD("hyderabad", "Hyderabad (Telugu)", "IN", "telugu trending ${CatalogYear.current}"),
    MUMBAI("mumbai", "Mumbai (Hindi)", "IN", "hindi trending ${CatalogYear.current}"),
    USA("usa", "United States", "US", "us billboard hits ${CatalogYear.current}"),
    KOREA("korea", "Seoul (K-Pop)", "KR", "kpop trending ${CatalogYear.current}"),
    JAPAN("japan", "Tokyo (J-Pop)", "JP", "jpop trending ${CatalogYear.current}")
}

/**
 * Service providing direct access to both Regional (Telugu / Indian) and Global (Western / Worldwide)
 * music catalogs with authentic studio full-length recordings (160kbps / 320kbps) and high-resolution artwork.
 */
class GlobalCatalogService {

    companion object {
        private const val TAG = "GlobalCatalog"
        private const val MAX_TRACK_QUERY_CACHE = 50
        private const val TRACK_QUERY_TTL_MS = 10L * 60L * 1000L
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
        private val COMPILATION_KEYWORDS = listOf(
            "superhits", "waves", "collection", "mashup",
            "top 10", "top 20", "top 50", "romantic songs", "dance dhamaka"
        )
        private val trackQueryCache: MutableMap<String, Pair<Long, List<Track>>> = java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Pair<Long, List<Track>>>(32, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<Track>>>?): Boolean =
                    size > MAX_TRACK_QUERY_CACHE
            }
        )

        /** Current year as text, e.g. for "new this year" badges and trending queries. */
        private val currentYear: String get() = CatalogYear.currentText
    }

    /**
     * GET [urlStr] over HTTPS with timeouts, retry/backoff+jitter and cancellation support.
     * Returns null on failure; [CancellationException] is rethrown to the caller.
     */
    private suspend fun fetchBody(urlStr: String, referer: String? = null): String? {
        val headers = HashMap<String, String>(3)
        headers["User-Agent"] = USER_AGENT
        headers["Accept"] = "application/json"
        if (referer != null) headers["Referer"] = referer
        return NetworkSecurity.httpGetText(
            urlStr = urlStr,
            headers = headers,
            connectTimeoutMs = 4_000,
            readTimeoutMs = 6_000,
            maxAttempts = 2
        )
    }

    /**
     * Fetches full-length studio tracks directly from high-fidelity streaming pipeline.
     */
    suspend fun fetchSaavnTracks(query: String, limit: Int = 25): List<Track> = withContext(Dispatchers.IO) {
        val cacheKey = "${query.trim().lowercase()}_$limit"
        val cached = trackQueryCache[cacheKey]
        if (cached != null && cached.second.isNotEmpty() &&
            System.currentTimeMillis() - cached.first <= TRACK_QUERY_TTL_MS
        ) {
            return@withContext cached.second
        }

        val tracks = mutableListOf<Track>()
        try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=$limit&p=1&q=$encoded"
            val body = fetchBody(url, referer = "https://www.jiosaavn.com/")
            if (body != null) {
                val json = JSONObject(body)
                val results = json.optJSONArray("results") ?: return@withContext emptyList()

                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val id = item.safeOptString("id")
                    val rawTitle = item.safeOptString("title")
                    if (id.isBlank() || rawTitle.isBlank()) continue

                    val title = MatchText.decodeHtml(rawTitle).trim()
                    val moreInfo = item.optJSONObject("more_info")
                    val fallbackArtist = moreInfo?.safeOptString("music", "Unknown Artist") ?: "Unknown Artist"
                    // Saavn subtitles read "Artist1, Artist2 - Album"; only the artist part belongs in artistName.
                    val rawArtist = item.safeOptString("subtitle", fallbackArtist).substringBefore(" - ").ifBlank { fallbackArtist }
                    val artist = MatchText.decodeHtml(rawArtist).trim()
                    val rawAlbum = moreInfo?.safeOptString("album", "Single") ?: "Single"
                    val rawCover = item.safeOptString("image")
                    val (album, highResCover) = normalizeMovieMetadata(title, rawAlbum, rawCover)

                    val durationSec = moreInfo?.optLong("duration", 0L) ?: 0L
                    val durationMs = durationSec * 1000L

                    val encUrl = moreInfo?.safeOptString("encrypted_media_url") ?: ""
                    val mediaUri = if (encUrl.isNotBlank()) "saavn_enc:$encUrl" else ""
                    val year = item.safeOptString("year").ifBlank { moreInfo?.safeOptString("year").orEmpty() }
                    val playCount = item.safeOptString("play_count").toLongOrNull() ?: 0L

                    tracks.add(
                        Track(
                            id = "saavn_$id",
                            title = title,
                            artistName = artist,
                            albumName = album,
                            coverArtUrl = highResCover,
                            durationMs = durationMs,
                            mediaUri = mediaUri,
                            genre = saavnGenreFromItem(item, moreInfo),
                            isExplicit = item.safeOptString("explicit_content", "0") == "1",
                            releaseYear = year,
                            playCountHint = playCount,
                            badgeLabel = if (year == currentYear) currentYear else null
                        )
                    )
                }
                Log.d(TAG, "fetchSaavnTracks for '$query' successfully found ${tracks.size} tracks")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error in fetchSaavnTracks for query '$query'", e)
        }
        val sortedTracks = tracks.sortedBy { t ->
            val lower = t.albumName.lowercase()
            if (COMPILATION_KEYWORDS.any { lower.contains(it) }) 1 else 0
        }
        if (sortedTracks.isNotEmpty()) {
            trackQueryCache[cacheKey] = System.currentTimeMillis() to sortedTracks
        }
        sortedTracks
    }

    private fun normalizeMovieMetadata(title: String, rawAlbum: String, rawCover: String): Pair<String, String> {
        val tLower = title.lowercase()
        val aLower = rawAlbum.lowercase()
        val full = "$tLower $aLower"

        return when {
            full.contains("chuttamalle") || full.contains("fear song") || full.contains("daavudi") || full.contains("ayudha pooja") || full.contains("devara") ->
                Pair("Devara: Part 1", "https://c.saavncdn.com/313/Devara-Part-1-Telugu-Telugu-2024-20240926171010-500x500.jpg")
            full.contains("pushpa pushpa") || full.contains("sooseki") || full.contains("peelings") || full.contains("kissik") || full.contains("pushpa") ->
                Pair("Pushpa 2: The Rule", "https://c.saavncdn.com/366/Pushpa-2-The-Rule-Telugu-Telugu-2024-20241205211012-500x500.jpg")
            full.contains("kurchi madathapetti") || full.contains("dum masala") || full.contains("guntur kaaram") ->
                Pair("Guntur Kaaram", "https://c.saavncdn.com/000/Guntur-Kaaram-Telugu-2023-20240126145901-500x500.jpg")
            full.contains("bhairava anthem") || full.contains("ta takkara") || full.contains("kalki") ->
                Pair("Kalki 2898 AD", "https://c.saavncdn.com/888/Kalki-2898-Ad-Telugu-Telugu-2024-20240712063717-500x500.jpg")
            full.contains("samajavaragamana") || full.contains("butta bomma") || full.contains("ramuloo ramulaa") || full.contains("ala vaikunthapurramuloo") ->
                Pair("Ala Vaikunthapurramuloo", "https://c.saavncdn.com/517/Ala-Vaikunthapurramuloo-Telugu-2019-20200116144338-500x500.jpg")
            full.contains("inthandham") || full.contains("oh sita") || full.contains("kaanunna kalyanam") || full.contains("sita ramam") ->
                Pair("Sita Ramam", "https://c.saavncdn.com/041/Sita-Ramam-Telugu-Original-Motion-Picture-Soundtrack-Telugu-2022-20220802140738-500x500.jpg")
            full.contains("naatu naatu") || full.contains("komuram bheemudo") || full.contains("rrr") ->
                Pair("RRR", "https://c.saavncdn.com/683/RRR-Telugu-Telugu-2022-20250828171313-500x500.jpg")
            full.contains("samayama") || full.contains("gaaju bomma") || full.contains("hi nanna") ->
                Pair("Hi Nanna", "https://c.saavncdn.com/253/Hi-Nanna-Telugu-Telugu-2023-20240109191037-500x500.jpg")
            full.contains("inkem inkem") || full.contains("geetha govindam") ->
                Pair("Geetha Govindam", "https://c.saavncdn.com/237/Geetha-Govindam-Telugu-2018-20180921-500x500.jpg")
            else -> {
                val cleanAlb = MatchText.decodeHtml(rawAlbum).trim()
                val safeCover = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(rawCover.replace("150x150", "500x500")).orEmpty()
                Pair(cleanAlb.ifBlank { "Single" }, safeCover)
            }
        }
    }

    private suspend fun fetchAppleTracks(urlStr: String): List<Track> {
        val tracks = mutableListOf<Track>()
        try {
            val body = fetchBody(urlStr)
            if (body != null) {
                val json = JSONObject(body)
                val results = json.optJSONArray("results") ?: return emptyList()

                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val trackId = item.optLong("trackId", 0L)
                    val title = item.safeOptString("trackName")
                    if (title.isBlank()) continue

                    val artist = item.safeOptString("artistName", "Unknown Artist")
                    val album = item.safeOptString("collectionName", "Single")
                    val rawCover = item.safeOptString("artworkUrl100")
                    val highResCover = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(
                        rawCover.replace("100x100bb", "600x600bb")
                    ).orEmpty()
                    val duration = item.optLong("trackTimeMillis", 0L)
                    val previewUrl = item.safeOptString("previewUrl")
                    val isExplicit = item.safeOptString("trackExplicitness") == "explicit"
                    val releaseYear = item.safeOptString("releaseDate").take(4)

                    tracks.add(
                        Track(
                            id = "apple_$trackId",
                            title = title,
                            artistName = artist,
                            albumName = album,
                            coverArtUrl = highResCover,
                            durationMs = duration,
                            mediaUri = previewUrl,
                            isExplicit = isExplicit,
                            releaseYear = releaseYear,
                            badgeLabel = if (releaseYear == currentYear) currentYear else null
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed fetching tracks from Apple endpoint: $urlStr", e)
        }
        return tracks
    }

    /**
     * Searches across both Regional (Telugu / Indian) and Global catalogs.
     * Concurrently queries JioSaavn, Apple India, and Apple Global storefronts and merges results.
     */
    suspend fun searchTracks(query: String, limit: Int = 30): List<Track> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()

        val cleanQuery = query.trim()
        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        val saavnDeferred = async { fetchSaavnTracks(cleanQuery, limit = limit) }
        val shouldExpandMovie2026 = cleanQuery.length <= 6 && !cleanQuery.contains("202")
        val movie2026Deferred = async {
            if (shouldExpandMovie2026) fetchSaavnTracks("$cleanQuery ${CatalogYear.current}", limit = 10) else emptyList()
        }
        val movieOstDeferred = async {
            if (shouldExpandMovie2026) fetchSaavnTracks("$cleanQuery movie songs", limit = 8) else emptyList()
        }
        val indiaDeferred = async {
            val urlIndia = "https://itunes.apple.com/search?term=$encoded&country=IN&entity=song&limit=$limit"
            fetchAppleTracks(urlIndia)
        }
        val globalDeferred = async {
            val urlGlobal = "https://itunes.apple.com/search?term=$encoded&entity=song&limit=$limit"
            fetchAppleTracks(urlGlobal)
        }

        val saavnTracks = saavnDeferred.await()
        val movie2026Tracks = movie2026Deferred.await()
        val movieOstTracks = movieOstDeferred.await()
        val inTracks = indiaDeferred.await()
        val globalTracks = globalDeferred.await()

        val combined = mutableListOf<Track>()
        // 1. Regional studio streams & 2026 / movie expansion first
        combined.addAll(saavnTracks)
        combined.addAll(movie2026Tracks)
        combined.addAll(movieOstTracks)
        // 2. India storefront
        combined.addAll(inTracks)
        // 3. Global international storefront
        combined.addAll(globalTracks)

        val distinct = combined.distinctBy {
            "${it.title.lowercase().trim()}_${it.artistName.lowercase().trim()}"
        }
        Log.d(TAG, "Search '$cleanQuery' merged ${distinct.size} tracks across Saavn, 2026/Movie expansion & Apple storefronts")
        distinct
    }

    /**
     * Searches curated playlists matching a query (including movie/year playlists like "om 2026").
     */
    suspend fun searchPlaylists(query: String, limit: Int = 8): List<Playlist> = withContext(Dispatchers.IO) {
        val playlists = mutableListOf<Playlist>()
        try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=search.getPlaylistResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=$limit&p=1&q=$encoded"
            val body = fetchBody(url, referer = "https://www.jiosaavn.com/")
            if (body != null) {
                val json = JSONObject(body)
                val results = json.optJSONArray("results") ?: return@withContext emptyList()
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val id = item.safeOptString("id")
                    val rawTitle = item.safeOptString("title")
                    if (id.isBlank() || rawTitle.isBlank()) continue
                    val title = MatchText.decodeHtml(rawTitle).trim()
                    val sub = MatchText.decodeHtml(item.safeOptString("subtitle", "Playlist")).trim()
                    val cover = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(
                        item.safeOptString("image").replace("150x150", "500x500")
                    ).orEmpty()
                    playlists.add(
                        Playlist(
                            id = "saavn_pl_$id",
                            name = title,
                            description = sub.ifBlank { "Curated Playlist" },
                            coverArtUrl = cover,
                            ownerName = "Playlist",
                            tracks = emptyList()
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error in searchPlaylists for '$query'", e)
        }
        playlists
    }

    /**
     * Most Played Chart (Spotify most-played/v1/chart & SongDNA searchcontent.mostplayed equivalent).
     */
    suspend fun getMostPlayedChart(limit: Int = 15): List<Track> = withContext(Dispatchers.IO) {
        val top = getDailyTop100(limit = limit.coerceAtLeast(10))
        top.mapIndexed { idx, track ->
            val rankHint = ((limit - idx).coerceAtLeast(1) * 125_000L)
            track.copy(
                playCountHint = maxOf(track.playCountHint, rankHint),
                badgeLabel = track.badgeLabel ?: if (idx < 3) "#${idx + 1} MOST PLAYED" else null
            )
        }
    }

    /**
     * Trending Near You (Spotify trending-near-you/v1/locations:suggest & geo-trending equivalent).
     */
    suspend fun getTrendingByRegion(region: TrendingRegion, limit: Int = 15): List<Track> = withContext(Dispatchers.IO) {
        val raw = when (region.countryCode) {
            "IN" -> fetchSaavnTracks(region.regionalQuery, limit = limit).ifEmpty {
                searchTracks(region.regionalQuery, limit = limit)
            }
            else -> {
                val url = "https://rss.applemarketingtools.com/api/v2/${region.countryCode.lowercase(Locale.ROOT)}/music/most-played/$limit/songs.json"
                val apple = fetchRssSongsUrl(url)
                apple.ifEmpty { searchTracks(region.regionalQuery, limit = limit) }
            }
        }
        raw.mapIndexed { idx, track ->
            track.copy(
                releaseYear = track.releaseYear,
                badgeLabel = track.badgeLabel ?: if (idx < 3) "TRENDING" else null
            )
        }
    }

    fun getRecommendedSearches(region: TrendingRegion): List<String> = when (region) {
        TrendingRegion.HYDERABAD -> listOf("Om ${CatalogYear.current}", "Devara", "Pushpa 2", "Anirudh ${CatalogYear.current}", "Sid Sriram", "Kalki 2898 AD")
        TrendingRegion.MUMBAI -> listOf("Om ${CatalogYear.current}", "Arijit Singh", "Bollywood ${CatalogYear.current}", "Stree 2", "Shilpa Rao", "Pritam Hits")
        TrendingRegion.INDIA -> listOf("Om ${CatalogYear.current}", "Trending India ${CatalogYear.current}", "Telugu Hits", "Hindi Top 50", "Anirudh", "Arijit Singh")
        TrendingRegion.KOREA -> listOf("K-Pop ${CatalogYear.current}", "NewJeans", "BTS", "BLACKPINK", "Stray Kids", "ILLIT")
        TrendingRegion.JAPAN -> listOf("J-Pop ${CatalogYear.current}", "Fujii Kaze", "YOASOBI", "Anime OST", "Ado", "Kenshi Yonezu")
        else -> listOf("Om ${CatalogYear.current}", "Global Top 50", "The Weeknd", "Sabrina Carpenter", "Kendrick Lamar", "${CatalogYear.current} Soundtracks")
    }

    private suspend fun fetchRssSongsUrl(urlStr: String): List<Track> {
        val tracks = mutableListOf<Track>()
        try {
            val body = fetchBody(urlStr)
            if (body != null) {
                val json = JSONObject(body)
                val results = json.optJSONObject("feed")?.optJSONArray("results")
                if (results != null) {
                    for (i in 0 until results.length()) {
                        val item = results.optJSONObject(i) ?: continue
                        val id = item.safeOptString("id")
                        val title = item.safeOptString("name")
                        val artist = item.safeOptString("artistName", "Unknown Artist")
                        val rawArt = item.safeOptString("artworkUrl100")
                        val cover = rawArt.replace("100x100bb", "600x600bb")
                        val releaseYear = item.safeOptString("releaseDate").take(4)
                        if (id.isBlank() || title.isBlank()) continue
                        tracks.add(
                            Track(
                                id = "apple_rss_$id",
                                title = title,
                                artistName = artist,
                                albumName = "Trending Chart",
                                coverArtUrl = cover,
                                durationMs = 0L,
                                mediaUri = "",
                                releaseYear = releaseYear,
                                badgeLabel = if (releaseYear == currentYear) currentYear else null
                            )
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
        return tracks
    }

    /**
     * Fetches dedicated Telugu Top Hits playlist with authentic full-length studio recordings.
     */
    suspend fun getTeluguTopHitsPlaylist(): Playlist = withContext(Dispatchers.IO) {
        val teluguTerms = listOf(
            "chuttamalle devara",
            "pushpa pushpa",
            "sooseki pushpa 2",
            "kurchi madathapetti",
            "bhairava anthem kalki",
            "samajavaragamana",
            "naatu naatu rrr",
            "oo antava pushpa",
            "inkem inkem",
            "fear song devara"
        )

        val deferredTracks = teluguTerms.map { term ->
            async {
                val found = fetchSaavnTracks(term, limit = 1)
                found.firstOrNull()
            }
        }

        val tracks = deferredTracks.awaitAll().filterNotNull().distinctBy { it.id }

        // Fallback if needed
        val finalTracks = if (tracks.isNotEmpty()) {
            tracks
        } else {
            searchTracks("telugu top hits", limit = 10)
        }

        Playlist(
            id = "pl_telugu_top_hits",
            name = "Tollywood Top Hits",
            description = "The biggest Telugu chartbusters from Devara, Pushpa 2, RRR, Kalki 2898 AD & more (Full Studio Versions).",
            coverArtUrl = "https://c.saavncdn.com/313/Devara-Part-1-Telugu-Telugu-2024-20240926171010-500x500.jpg",
            ownerName = "echo Telugu",
            tracks = finalTracks
        )
    }

    /**
     * Fetches Sid Sriram Telugu Melodies playlist with full studio recordings.
     */
    suspend fun getSidSriramMelodiesPlaylist(): Playlist = withContext(Dispatchers.IO) {
        val tracks = fetchSaavnTracks("sid sriram telugu", limit = 15)
        val finalTracks = if (tracks.isNotEmpty()) tracks else searchTracks("sid sriram telugu", limit = 15)

        Playlist(
            id = "pl_sid_sriram_melodies",
            name = "Sid Sriram Telugu Hits",
            description = "Soulful Telugu melodies sung by Sid Sriram: Inkem Inkem, Samajavaragamana & more (Full Versions).",
            coverArtUrl = "https://c.saavncdn.com/517/Ala-Vaikunthapurramuloo-Telugu-2019-20200116144338-500x500.jpg",
            ownerName = "echo Curated",
            tracks = finalTracks
        )
    }

    /**
     * Fetches curated playlist by keyword and storefront.
     */
    suspend fun getCuratedPlaylist(term: String, playlistName: String, coverUrl: String, country: String = "IN"): Playlist = withContext(Dispatchers.IO) {
        val tracks = if (country.equals("IN", ignoreCase = true)) {
            fetchSaavnTracks(term, limit = 20)
        } else {
            val apple = fetchAppleTracks("https://itunes.apple.com/search?term=${URLEncoder.encode(term.trim(), "UTF-8")}&country=${country.uppercase()}&entity=song&limit=20")
            if (apple.isNotEmpty()) apple else searchTracks(term, limit = 20)
        }
        val finalTracks = if (tracks.isNotEmpty()) tracks else searchTracks(term, limit = 20)

        Playlist(
            id = "global_pl_${term.lowercase().replace(" ", "_")}",
            name = playlistName,
            description = "The hottest tracks right now across the catalog (Full Length).",
            coverArtUrl = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(coverUrl).orEmpty(),
            ownerName = "echo Curated",
            tracks = finalTracks
        )
    }

    /**
     * Searches for movie soundtrack albums and playlists matching a film or title query.
     */
    suspend fun searchAlbums(query: String, limit: Int = 6): List<Playlist> = withContext(Dispatchers.IO) {
        val albums = mutableListOf<Playlist>()
        try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=search.getAlbumResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=$limit&p=1&q=$encoded"
            val body = fetchBody(url, referer = "https://www.jiosaavn.com/")
            if (body != null) {
                val json = JSONObject(body)
                val results = json.optJSONArray("results") ?: return@withContext emptyList()
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val id = item.safeOptString("id")
                    val rawTitle = item.safeOptString("title")
                    if (id.isBlank() || rawTitle.isBlank()) continue
                    val title = MatchText.decodeHtml(rawTitle).trim()
                    val year = item.safeOptString("year")
                    val rawImage = item.safeOptString("image")
                    val cover = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(
                        rawImage.replace("150x150", "500x500")
                    ).orEmpty()
                    val moreInfo = item.optJSONObject("more_info")
                    val rawArtist = moreInfo?.safeOptString("music")
                        ?.ifBlank { item.safeOptString("subtitle") }
                        ?: item.safeOptString("subtitle")
                    val artist = rawArtist.ifBlank { if (year.isNotBlank()) "Album • $year" else "Original Soundtrack" }

                    albums.add(
                        Playlist(
                            id = "album_saavn_$id",
                            name = title,
                            description = if (year.isNotBlank()) "Movie Soundtrack • $year" else "Movie Soundtrack",
                            coverArtUrl = cover,
                            ownerName = MatchText.decodeHtml(artist).trim(),
                            tracks = emptyList()
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error in searchAlbums for query '$query'", e)
        }
        albums
    }

    /**
     * Fetches complete movie album soundtrack playlist with all full-length studio tracks.
     */
    suspend fun getAlbumPlaylist(albumId: String): Playlist? = withContext(Dispatchers.IO) {
        try {
            val encodedId = URLEncoder.encode(albumId.trim(), "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=content.getAlbumDetails&_format=json&_marker=0&api_version=4&ctx=web6dot0&albumid=$encodedId"
            val body = fetchBody(url, referer = "https://www.jiosaavn.com/")
            if (body != null) {
                val json = JSONObject(body)
                val rawTitle = json.safeOptString("title")
                if (rawTitle.isBlank()) return@withContext null
                val title = MatchText.decodeHtml(rawTitle).trim()
                val year = json.safeOptString("year")
                val rawImage = json.safeOptString("image")
                val cover = rawImage.replace("150x150", "500x500")
                val artist = MatchText.decodeHtml(json.safeOptString("primary_artists", "Original Soundtrack")).trim()
                val list = json.optJSONArray("list") ?: return@withContext null

                val tracks = mutableListOf<Track>()
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val id = item.safeOptString("id")
                    val songTitle = MatchText.decodeHtml(item.safeOptString("title")).trim()
                    if (id.isBlank() || songTitle.isBlank()) continue
                    val moreInfo = item.optJSONObject("more_info")
                    val songArtist = MatchText.decodeHtml(item.safeOptString("subtitle", artist).substringBefore(" - ")).trim()
                    val encUrl = moreInfo?.safeOptString("encrypted_media_url") ?: ""
                    val duration = (moreInfo?.optLong("duration", 0L) ?: 0L) * 1000L
                    val songCover = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(
                        item.safeOptString("image", cover).replace("150x150", "500x500")
                    ).orEmpty()

                    tracks.add(
                        Track(
                            id = "saavn_$id",
                            title = songTitle,
                            artistName = songArtist,
                            albumName = title,
                            coverArtUrl = songCover,
                            durationMs = duration,
                            mediaUri = if (encUrl.isNotBlank()) "saavn_enc:$encUrl" else "",
                            genre = saavnGenreFromItem(item, moreInfo).takeUnless { it == "All" }
                                ?: saavnGenreFromItem(json, json.optJSONObject("more_info")),
                            isExplicit = item.safeOptString("explicit_content", "0") == "1"
                        )
                    )
                }

                return@withContext Playlist(
                    id = "album_saavn_$albumId",
                    name = title,
                    description = "Official Movie Album • $year • ${songCount(tracks.size)}",
                    coverArtUrl = cover,
                    ownerName = if (artist.isNotBlank()) artist else "Original Soundtrack",
                    tracks = tracks
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch album details for albumId $albumId", e)
        }
        null
    }

    /**
     * Editorial hero banners inspired by Apple Music's "Listen Now" showcase.
     * Balanced mix of Global and Indian music.
     */
    fun getEditorialBanners(): List<EditorialBanner> {
        return listOf(
            EditorialBanner(
                id = "hero_top_hits",
                eyebrow = "FEATURED MIX",
                title = "Today's Top Hits",
                subtitle = "The biggest global chart-toppers and viral favorites right now",
                coverArtUrl = "https://images.unsplash.com/photo-1511671782779-c97d3d27a1d4?w=600&q=80",
                targetPlaylistId = "global_pl_top_hits_${CatalogYear.current}",
                targetQuery = "top hits ${CatalogYear.current}"
            ),
            EditorialBanner(
                id = "hero_indian_hits",
                eyebrow = "NEW & TRENDING",
                title = "Indian Chartbusters",
                subtitle = "Arijit Singh, Anirudh, Sid Sriram & chart-topping film hits",
                coverArtUrl = "https://c.saavncdn.com/313/Devara-Part-1-Telugu-Telugu-2024-20240926171010-500x500.jpg",
                targetPlaylistId = "pl_telugu_top_hits",
                targetQuery = "indian top hits"
            ),
            EditorialBanner(
                id = "hero_chill_vibes",
                eyebrow = "LATE NIGHT",
                title = "Midnight Acoustic & Lo-Fi",
                subtitle = "Mellow melodies, soulful vocals, and late-night calm",
                coverArtUrl = "https://c.saavncdn.com/041/Sita-Ramam-Telugu-Original-Motion-Picture-Soundtrack-Telugu-2022-20220802140738-500x500.jpg",
                targetPlaylistId = "global_pl_chill_acoustic_hits",
                targetQuery = "chill acoustic hits"
            )
        )
    }

    /**
     * Fetches real-time "Best New Songs" directly from Apple Music's top releases RSS feed.
     */
    suspend fun getAppleNewSongs(limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<Track>()
        try {
            val url = "https://rss.applemarketingtools.com/api/v2/us/music/most-played/$limit/songs.json"
            val body = fetchBody(url)
            if (body != null) {
                val json = JSONObject(body)
                val results = json.optJSONObject("feed")?.optJSONArray("results")
                if (results != null) {
                    for (i in 0 until results.length()) {
                        val item = results.optJSONObject(i) ?: continue
                        val id = item.safeOptString("id")
                        val title = item.safeOptString("name")
                        val artist = item.safeOptString("artistName", "Unknown Artist")
                        val rawArt = item.safeOptString("artworkUrl100")
                        val cover = rawArt.replace("100x100bb", "600x600bb")
                        if (id.isBlank() || title.isBlank()) continue
                        tracks.add(
                            Track(
                                id = "apple_new_$id",
                                title = title,
                                artistName = artist,
                                albumName = "Apple Music New Releases",
                                coverArtUrl = cover,
                                durationMs = 0L,
                                mediaUri = "", // dynamically resolved by FullTrackStreamResolver
                                isExplicit = item.optJSONArray("genres")?.toString()?.contains("Explicit") == true
                            )
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch Apple New Songs", e)
        }
        if (tracks.isEmpty()) {
            searchTracks("top hits ${CatalogYear.current}", limit = limit)
        } else {
            tracks
        }
    }

    /**
     * Fetches real-time new albums from Apple Music's top albums feed.
     */
    suspend fun getAppleNewAlbums(limit: Int = 15): List<Playlist> = withContext(Dispatchers.IO) {
        val albums = mutableListOf<Playlist>()
        try {
            val url = "https://rss.applemarketingtools.com/api/v2/us/music/most-played/$limit/albums.json"
            val body = fetchBody(url)
            if (body != null) {
                val json = JSONObject(body)
                val results = json.optJSONObject("feed")?.optJSONArray("results")
                if (results != null) {
                    for (i in 0 until results.length()) {
                        val item = results.optJSONObject(i) ?: continue
                        val id = item.safeOptString("id")
                        val title = item.safeOptString("name")
                        val artist = item.safeOptString("artistName", "Unknown Artist")
                        val rawArt = item.safeOptString("artworkUrl100")
                        val cover = rawArt.replace("100x100bb", "600x600bb")
                        val releaseDate = item.safeOptString("releaseDate")
                        val year = releaseDate.take(4)
                        if (id.isBlank() || title.isBlank()) continue
                        albums.add(
                            Playlist(
                                id = "album_apple_$id",
                                name = title,
                                description = "New Album • $year • $artist",
                                coverArtUrl = cover,
                                ownerName = artist,
                                tracks = emptyList()
                            )
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch Apple New Albums", e)
        }
        albums
    }

    /**
     * Fetches ranked Daily Top 100 charts (merges global chartbusters and top Indian hits).
     */
    suspend fun getDailyTop100(limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val halfLimit = (limit / 2).coerceAtLeast(1)
        val usTracks = async { getAppleNewSongs(limit = halfLimit) }
        val inTracks = async { fetchSaavnTracks("top hits ${CatalogYear.current}", limit = halfLimit) }
        (usTracks.await() + inTracks.await()).distinctBy {
            "${it.title.lowercase().trim()}_${it.artistName.lowercase().trim()}"
        }
    }

    /**
     * Fetches official JioSaavn Top Charts (India Superhits Top 50, Trending Today, etc.).
     */
    suspend fun getJioSaavnCharts(): List<Playlist> = withContext(Dispatchers.IO) {
        val charts = mutableListOf<Playlist>()
        try {
            val url = "https://www.jiosaavn.com/api.php?__call=content.getCharts&api_version=4&_format=json&_marker=0&ctx=web6dot0"
            val body = fetchBody(url, referer = "https://www.jiosaavn.com/")
            if (body != null) {
                val array = org.json.JSONArray(body)
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.safeOptString("id")
                    val rawTitle = obj.safeOptString("title")
                    val image = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(
                        obj.safeOptString("image").replace("150x150", "500x500")
                    ).orEmpty()
                    if (id.isBlank() || rawTitle.isBlank()) continue
                    val title = MatchText.decodeHtml(rawTitle).trim()
                    charts.add(
                        Playlist(
                            id = "saavn_chart_$id",
                            name = title,
                            description = "Official JioSaavn Chart • Top 50 Songs",
                            coverArtUrl = image,
                            ownerName = "JioSaavn Editorial",
                            tracks = emptyList()
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch JioSaavn charts", e)
        }
        charts
    }

    /**
     * Fetches JioSaavn "Trending Now" carousel modules from webapi.getLaunchData.
     */
    suspend fun getJioSaavnTrending(): List<Playlist> = withContext(Dispatchers.IO) {
        val trending = mutableListOf<Playlist>()
        try {
            val url = "https://www.jiosaavn.com/api.php?__call=webapi.getLaunchData&api_version=4&_format=json&_marker=0&ctx=web6dot0"
            val body = fetchBody(url, referer = "https://www.jiosaavn.com/")
            if (body != null) {
                val json = JSONObject(body)
                val newTrending = json.optJSONArray("new_trending")
                if (newTrending != null) {
                    for (i in 0 until newTrending.length()) {
                        val item = newTrending.optJSONObject(i) ?: continue
                        val id = item.safeOptString("id")
                        val rawTitle = item.safeOptString("title")
                        val rawSub = item.safeOptString("subtitle", "Trending Now")
                        val image = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(
                            item.safeOptString("image").replace("150x150", "500x500")
                        ).orEmpty()
                        val type = item.safeOptString("type", "playlist")
                        if (id.isBlank() || rawTitle.isBlank()) continue
                        val title = MatchText.decodeHtml(rawTitle).trim()
                        val sub = MatchText.decodeHtml(rawSub).trim()
                        val prefix = if (type == "album") "album_saavn_" else "saavn_pl_"
                        trending.add(
                            Playlist(
                                id = "$prefix$id",
                                name = title,
                                description = if (sub.isNotBlank()) "Trending • $sub" else "Trending on JioSaavn",
                                coverArtUrl = image,
                                ownerName = "JioSaavn Trending",
                                tracks = emptyList()
                            )
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch JioSaavn trending", e)
        }
        trending
    }

    /**
     * Fetches JioSaavn Artist Radio recommendations.
     */
    suspend fun getJioSaavnArtistRadios(): List<Artist> = withContext(Dispatchers.IO) {
        val radios = mutableListOf<Artist>()
        try {
            val url = "https://www.jiosaavn.com/api.php?__call=webapi.getLaunchData&api_version=4&_format=json&_marker=0&ctx=web6dot0"
            val body = fetchBody(url, referer = "https://www.jiosaavn.com/")
            if (body != null) {
                val json = JSONObject(body)
                val artistRecos = json.optJSONArray("artist_recos")
                if (artistRecos != null) {
                    for (i in 0 until artistRecos.length()) {
                        val item = artistRecos.optJSONObject(i) ?: continue
                        val id = item.safeOptString("id")
                        val rawName = item.safeOptString("title", item.safeOptString("name"))
                        val rawArt = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(
                            item.safeOptString("image").replace("150x150", "500x500")
                        ).orEmpty()
                        if (rawName.isBlank()) continue
                        val name = MatchText.decodeHtml(rawName).trim()
                        radios.add(
                            Artist(
                                id = if (id.isNotBlank()) "saavn_radio_$id" else "saavn_radio_${name.lowercase().replace(" ", "_")}",
                                name = name,
                                avatarUrl = rawArt,
                                monthlyListeners = 15000000L,
                                isVerified = true
                            )
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch JioSaavn artist radios", e)
        }
        radios
    }

    /**
     * Fetches full 50-song playlist or chart from JioSaavn.
     */
    /**
     * Searches JioSaavn for artists matching [query], caching their portraits for UI reuse.
     */
    suspend fun searchArtists(query: String, limit: Int = 12): List<Artist> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()
        val artists = mutableListOf<Artist>()
        try {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=search.getArtistResults&q=$encoded&_format=json&_marker=0&ctx=web6dot0"
            val body = fetchBody(url, referer = "https://www.jiosaavn.com/")
            if (body != null) {
                val results = JSONObject(body).optJSONArray("results")
                if (results != null) {
                    val seenKeys = HashSet<String>()
                    for (i in 0 until results.length()) {
                        if (artists.size >= limit) break
                        val item = results.optJSONObject(i) ?: continue
                        val rawName = item.safeOptString("name", item.safeOptString("title"))
                        val name = MatchText.decodeHtml(rawName).trim()
                        if (name.isBlank()) continue
                        val key = ArtistImageResolver.canonicalKey(name)
                        if (key.isBlank() || !seenKeys.add(key)) continue
                        val id = item.safeOptString("id").ifBlank { "saavn_art_${key.replace(" ", "_")}" }
                        val rawArt = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(
                            item.safeOptString("image")
                                .replace("50x50", "500x500")
                                .replace("150x150", "500x500")
                        ).orEmpty()
                        if (ArtistImageResolver.isValidPortraitUrl(rawArt)) {
                            ArtistImageResolver.primeCache(name, rawArt)
                        }
                        artists.add(
                            Artist(
                                id = id,
                                name = name,
                                avatarUrl = rawArt.takeIf { ArtistImageResolver.isValidPortraitUrl(it) }.orEmpty(),
                                monthlyListeners = 0L,
                                isVerified = item.optBoolean("isRadioPresent", true)
                            )
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to search JioSaavn artists for $trimmed", e)
        }
        artists
    }

    suspend fun getJioSaavnPlaylist(listId: String): Playlist? = withContext(Dispatchers.IO) {
        try {
            val encodedId = URLEncoder.encode(listId.trim(), "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=playlist.getDetails&listid=$encodedId&api_version=4&_format=json&_marker=0&ctx=web6dot0"
            val body = fetchBody(url, referer = "https://www.jiosaavn.com/")
            if (body != null) {
                val json = JSONObject(body)
                val rawTitle = json.safeOptString("title")
                if (rawTitle.isBlank()) return@withContext null
                val title = MatchText.decodeHtml(rawTitle).trim()
                val image = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(
                    json.safeOptString("image").replace("150x150", "500x500")
                ).orEmpty()
                val subtitle = json.safeOptString("subtitle", "Official Chart")
                val list = json.optJSONArray("list") ?: return@withContext null

                val tracks = mutableListOf<Track>()
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val id = item.safeOptString("id")
                    val songTitle = MatchText.decodeHtml(item.safeOptString("title")).trim()
                    if (id.isBlank() || songTitle.isBlank()) continue
                    val moreInfo = item.optJSONObject("more_info")
                    val songArtist = MatchText.decodeHtml(item.safeOptString("subtitle", "Unknown Artist").substringBefore(" - ")).trim()
                    val albumName = MatchText.decodeHtml(moreInfo?.safeOptString("album", title) ?: title).trim()
                    val encUrl = moreInfo?.safeOptString("encrypted_media_url") ?: ""
                    val duration = (moreInfo?.optLong("duration", 0L) ?: 0L) * 1000L
                    val songCover = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(
                        item.safeOptString("image", image).replace("150x150", "500x500")
                    ).orEmpty()

                    tracks.add(
                        Track(
                            id = "saavn_$id",
                            title = songTitle,
                            artistName = songArtist,
                            albumName = albumName,
                            coverArtUrl = songCover,
                            durationMs = duration,
                            mediaUri = if (encUrl.isNotBlank()) "saavn_enc:$encUrl" else "",
                            genre = saavnGenreFromItem(item, moreInfo).takeUnless { it == "All" }
                                ?: saavnGenreFromItem(json, json.optJSONObject("more_info")),
                            isExplicit = item.safeOptString("explicit_content", "0") == "1"
                        )
                    )
                }

                return@withContext Playlist(
                    id = "saavn_pl_$listId",
                    name = title,
                    description = "$subtitle • ${songCount(tracks.size)}",
                    coverArtUrl = image,
                    ownerName = "JioSaavn Editorial",
                    tracks = tracks
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch JioSaavn playlist details for listId $listId", e)
        }
        null
    }

    /**
     * Fetches regional or global songs for any supported Indian or World language.
     */
    suspend fun getSongsForLanguage(language: String): List<Track> = withContext(Dispatchers.IO) {
        val query = WorldOnboardingCatalog.searchQueriesForLanguage(language).firstOrNull()
            ?: "top hits"
        val isIndian = language.trim() in WorldOnboardingCatalog.INDIAN_LANGUAGES
        if (isIndian) {
            val saavn = fetchSaavnTracks(query, limit = 20)
            saavn.ifEmpty { searchTracks(query, limit = 20) }
        } else {
            searchTracks(query, limit = 20)
        }
    }

    /**
     * Reads a JSON string while guarding against JSONObject.optString returning literal "null".
     */
    private fun saavnGenreFromItem(item: JSONObject, moreInfo: JSONObject?): String {
        val raw = item.safeOptString("language").ifBlank { moreInfo?.safeOptString("language").orEmpty() }
        if (raw.isBlank()) return "All"
        return raw.lowercase().replaceFirstChar { it.uppercaseChar() }
    }

    private fun JSONObject.safeOptString(key: String, fallback: String = ""): String {
        if (isNull(key)) return fallback
        val value = optString(key, fallback).trim()
        return if (value.isEmpty() || value.equals("null", ignoreCase = true)) fallback else value
    }
}
