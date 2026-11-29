package com.spotify.clone.core.data

import android.text.Html
import android.util.Log
import com.spotify.clone.core.model.Artist
import com.spotify.clone.core.model.EditorialBanner
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

enum class TrendingRegion(
    val id: String,
    val label: String,
    val countryCode: String,
    val regionalQuery: String
) {
    GLOBAL("global", "Global", "US", "global top hits 2026"),
    INDIA("india", "India", "IN", "trending indian hits 2026"),
    HYDERABAD("hyderabad", "Hyderabad (Telugu)", "IN", "telugu trending 2026"),
    MUMBAI("mumbai", "Mumbai (Hindi)", "IN", "hindi trending 2026"),
    USA("usa", "United States", "US", "us billboard hits 2026"),
    KOREA("korea", "Seoul (K-Pop)", "KR", "kpop trending 2026"),
    JAPAN("japan", "Tokyo (J-Pop)", "JP", "jpop trending 2026")
}

/**
 * Service providing direct access to both Regional (Telugu / Indian) and Global (Western / Worldwide)
 * music catalogs with authentic studio full-length recordings (160kbps / 320kbps) and high-resolution artwork.
 */
class GlobalCatalogService {

    companion object {
        private const val TAG = "GlobalCatalog"
        private const val MAX_TRACK_QUERY_CACHE = 50
        private val COMPILATION_KEYWORDS = listOf(
            "superhits", "waves", "collection", "mashup",
            "top 10", "top 20", "top 50", "romantic songs", "dance dhamaka"
        )
        private val trackQueryCache: MutableMap<String, List<Track>> = java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, List<Track>>(32, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Track>>?): Boolean =
                    size > MAX_TRACK_QUERY_CACHE
            }
        )
    }

    private fun openConnection(urlStr: String, referer: String? = null): HttpURLConnection {
        val safeUrl = NetworkSecurity.enforceHttpsOrUpgradeKnownCdn(urlStr)
            ?: throw SecurityException("Blocked non-HTTPS catalog request")
        val url = URL(safeUrl)
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 3000
        conn.readTimeout = 4000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
        if (referer != null) {
            conn.setRequestProperty("Referer", referer)
        }
        conn.setRequestProperty("Accept", "application/json")
        return conn
    }

    /**
     * Fetches full-length studio tracks directly from high-fidelity streaming pipeline.
     */
    suspend fun fetchSaavnTracks(query: String, limit: Int = 25): List<Track> = withContext(Dispatchers.IO) {
        val cacheKey = "${query.trim().lowercase()}_$limit"
        val cached = trackQueryCache[cacheKey]
        if (cached != null && cached.isNotEmpty()) {
            return@withContext cached
        }

        val tracks = mutableListOf<Track>()
        var conn: HttpURLConnection? = null
        try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=$limit&p=1&q=$encoded"
            conn = openConnection(url, referer = "https://www.jiosaavn.com/")
            if (conn.responseCode == 200) {
                val json = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                val results = json.optJSONArray("results") ?: return@withContext emptyList()

                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val id = item.safeOptString("id")
                    val rawTitle = item.safeOptString("title")
                    if (id.isBlank() || rawTitle.isBlank()) continue

                    val title = Html.fromHtml(rawTitle, Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    val moreInfo = item.optJSONObject("more_info")
                    val fallbackArtist = moreInfo?.safeOptString("music", "Unknown Artist") ?: "Unknown Artist"
                    val rawArtist = item.safeOptString("subtitle", fallbackArtist)
                    val artist = Html.fromHtml(rawArtist, Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    val rawAlbum = moreInfo?.safeOptString("album", "Single") ?: "Single"
                    val rawCover = item.safeOptString("image")
                    val (album, highResCover) = normalizeMovieMetadata(title, rawAlbum, rawCover)

                    val durationSec = moreInfo?.optLong("duration", 210L) ?: 210L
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
                            isExplicit = item.safeOptString("explicit_content", "0") == "1",
                            releaseYear = year,
                            playCountHint = playCount,
                            badgeLabel = if (year == "2026") "2026" else null
                        )
                    )
                }
                Log.d(TAG, "fetchSaavnTracks for '$query' successfully found ${tracks.size} tracks")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in fetchSaavnTracks for query '$query'", e)
        } finally {
            conn?.disconnect()
        }
        val sortedTracks = tracks.sortedBy { t ->
            val lower = t.albumName.lowercase()
            if (COMPILATION_KEYWORDS.any { lower.contains(it) }) 1 else 0
        }
        if (sortedTracks.isNotEmpty()) {
            trackQueryCache[cacheKey] = sortedTracks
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
                val cleanAlb = Html.fromHtml(rawAlbum, Html.FROM_HTML_MODE_LEGACY).toString().trim()
                Pair(cleanAlb.ifBlank { "Single" }, rawCover.replace("150x150", "500x500"))
            }
        }
    }

    private fun fetchAppleTracks(urlStr: String): List<Track> {
        val tracks = mutableListOf<Track>()
        var conn: HttpURLConnection? = null
        try {
            conn = openConnection(urlStr)
            if (conn.responseCode == 200) {
                val json = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                val results = json.optJSONArray("results") ?: return emptyList()

                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val trackId = item.optLong("trackId", 0L)
                    val title = item.safeOptString("trackName")
                    if (title.isBlank()) continue

                    val artist = item.safeOptString("artistName", "Unknown Artist")
                    val album = item.safeOptString("collectionName", "Single")
                    val rawCover = item.safeOptString("artworkUrl100")
                    val highResCover = rawCover.replace("100x100bb", "600x600bb")
                    val duration = item.optLong("trackTimeMillis", 210000L)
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
                            badgeLabel = if (releaseYear == "2026") "2026" else null
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed fetching tracks from Apple endpoint: $urlStr", e)
        } finally {
            conn?.disconnect()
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
            if (shouldExpandMovie2026) fetchSaavnTracks("$cleanQuery 2026", limit = 10) else emptyList()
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
        var conn: HttpURLConnection? = null
        try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=search.getPlaylistResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=$limit&p=1&q=$encoded"
            conn = openConnection(url, referer = "https://www.jiosaavn.com/")
            if (conn.responseCode == 200) {
                val json = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                val results = json.optJSONArray("results") ?: return@withContext emptyList()
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val id = item.safeOptString("id")
                    val rawTitle = item.safeOptString("title")
                    if (id.isBlank() || rawTitle.isBlank()) continue
                    val title = Html.fromHtml(rawTitle, Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    val sub = Html.fromHtml(item.safeOptString("subtitle", "Playlist"), Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    val cover = item.safeOptString("image").replace("150x150", "500x500")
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
        } catch (e: Exception) {
            Log.e(TAG, "Error in searchPlaylists for '$query'", e)
        } finally {
            conn?.disconnect()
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
                releaseYear = track.releaseYear.ifBlank { "2026" },
                badgeLabel = track.badgeLabel ?: if (idx < 3) "TRENDING" else null
            )
        }
    }

    fun getRecommendedSearches(region: TrendingRegion): List<String> = when (region) {
        TrendingRegion.HYDERABAD -> listOf("Om 2026", "Devara", "Pushpa 2", "Anirudh 2026", "Sid Sriram", "Kalki 2898 AD")
        TrendingRegion.MUMBAI -> listOf("Om 2026", "Arijit Singh", "Bollywood 2026", "Stree 2", "Shilpa Rao", "Pritam Hits")
        TrendingRegion.INDIA -> listOf("Om 2026", "Trending India 2026", "Telugu Hits", "Hindi Top 50", "Anirudh", "Arijit Singh")
        TrendingRegion.KOREA -> listOf("K-Pop 2026", "NewJeans", "BTS", "BLACKPINK", "Stray Kids", "ILLIT")
        TrendingRegion.JAPAN -> listOf("J-Pop 2026", "Fujii Kaze", "YOASOBI", "Anime OST", "Ado", "Kenshi Yonezu")
        else -> listOf("Om 2026", "Global Top 50", "The Weeknd", "Sabrina Carpenter", "Kendrick Lamar", "2026 Soundtracks")
    }

    private fun fetchRssSongsUrl(urlStr: String): List<Track> {
        val tracks = mutableListOf<Track>()
        var conn: HttpURLConnection? = null
        try {
            conn = openConnection(urlStr)
            if (conn.responseCode == 200) {
                val json = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                val results = json.optJSONObject("feed")?.optJSONArray("results")
                if (results != null) {
                    for (i in 0 until results.length()) {
                        val item = results.optJSONObject(i) ?: continue
                        val id = item.safeOptString("id")
                        val title = item.safeOptString("name")
                        val artist = item.safeOptString("artistName", "Unknown Artist")
                        val rawArt = item.safeOptString("artworkUrl100")
                        val cover = rawArt.replace("100x100bb", "600x600bb")
                        val releaseYear = item.safeOptString("releaseDate", "2026").take(4)
                        if (id.isBlank() || title.isBlank()) continue
                        tracks.add(
                            Track(
                                id = "apple_rss_$id",
                                title = title,
                                artistName = artist,
                                albumName = "Trending Chart",
                                coverArtUrl = cover,
                                durationMs = 210_000L,
                                mediaUri = "",
                                releaseYear = releaseYear,
                                badgeLabel = if (releaseYear == "2026") "2026" else null
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            conn?.disconnect()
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
        val tracks = fetchSaavnTracks(term, limit = 20)
        val finalTracks = if (tracks.isNotEmpty()) tracks else searchTracks(term, limit = 20)

        Playlist(
            id = "global_pl_${term.lowercase().replace(" ", "_")}",
            name = playlistName,
            description = "The hottest tracks right now across the catalog (Full Length).",
            coverArtUrl = coverUrl,
            ownerName = "echo Curated",
            tracks = finalTracks
        )
    }

    /**
     * Searches for movie soundtrack albums and playlists matching a film or title query.
     */
    suspend fun searchAlbums(query: String, limit: Int = 6): List<Playlist> = withContext(Dispatchers.IO) {
        val albums = mutableListOf<Playlist>()
        var conn: HttpURLConnection? = null
        try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=search.getAlbumResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=$limit&p=1&q=$encoded"
            conn = openConnection(url, referer = "https://www.jiosaavn.com/")
            if (conn.responseCode == 200) {
                val json = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                val results = json.optJSONArray("results") ?: return@withContext emptyList()
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val id = item.safeOptString("id")
                    val rawTitle = item.safeOptString("title")
                    if (id.isBlank() || rawTitle.isBlank()) continue
                    val title = Html.fromHtml(rawTitle, Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    val year = item.safeOptString("year")
                    val rawImage = item.safeOptString("image")
                    val cover = rawImage.replace("150x150", "500x500")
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
                            ownerName = Html.fromHtml(artist, Html.FROM_HTML_MODE_LEGACY).toString().trim(),
                            tracks = emptyList()
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in searchAlbums for query '$query'", e)
        } finally {
            conn?.disconnect()
        }
        albums
    }

    /**
     * Fetches complete movie album soundtrack playlist with all full-length studio tracks.
     */
    suspend fun getAlbumPlaylist(albumId: String): Playlist? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val encodedId = URLEncoder.encode(albumId.trim(), "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=content.getAlbumDetails&_format=json&_marker=0&api_version=4&ctx=web6dot0&albumid=$encodedId"
            conn = openConnection(url, referer = "https://www.jiosaavn.com/")
            if (conn.responseCode == 200) {
                val json = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                val rawTitle = json.safeOptString("title")
                if (rawTitle.isBlank()) return@withContext null
                val title = Html.fromHtml(rawTitle, Html.FROM_HTML_MODE_LEGACY).toString().trim()
                val year = json.safeOptString("year")
                val rawImage = json.safeOptString("image")
                val cover = rawImage.replace("150x150", "500x500")
                val artist = Html.fromHtml(json.safeOptString("primary_artists", "Original Soundtrack"), Html.FROM_HTML_MODE_LEGACY).toString().trim()
                val list = json.optJSONArray("list") ?: return@withContext null

                val tracks = mutableListOf<Track>()
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val id = item.safeOptString("id")
                    val songTitle = Html.fromHtml(item.safeOptString("title"), Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    if (id.isBlank() || songTitle.isBlank()) continue
                    val moreInfo = item.optJSONObject("more_info")
                    val songArtist = Html.fromHtml(item.safeOptString("subtitle", artist), Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    val encUrl = moreInfo?.safeOptString("encrypted_media_url") ?: ""
                    val duration = (moreInfo?.optLong("duration", 210L) ?: 210L) * 1000L
                    val songCover = item.safeOptString("image", cover).replace("150x150", "500x500")

                    tracks.add(
                        Track(
                            id = "saavn_$id",
                            title = songTitle,
                            artistName = songArtist,
                            albumName = title,
                            coverArtUrl = songCover,
                            durationMs = duration,
                            mediaUri = if (encUrl.isNotBlank()) "saavn_enc:$encUrl" else "",
                            isExplicit = item.safeOptString("explicit_content", "0") == "1"
                        )
                    )
                }

                return@withContext Playlist(
                    id = "album_saavn_$albumId",
                    name = title,
                    description = "Official Movie Album • $year • ${tracks.size} songs",
                    coverArtUrl = cover,
                    ownerName = if (artist.isNotBlank()) artist else "Original Soundtrack",
                    tracks = tracks
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch album details for albumId $albumId", e)
        } finally {
            conn?.disconnect()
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
                targetPlaylistId = "global_pl_top_hits_2026",
                targetQuery = "top hits 2026"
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
        var conn: HttpURLConnection? = null
        try {
            val url = "https://rss.applemarketingtools.com/api/v2/us/music/most-played/$limit/songs.json"
            conn = openConnection(url)
            if (conn.responseCode == 200) {
                val json = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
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
                                durationMs = 210000L,
                                mediaUri = "", // dynamically resolved by FullTrackStreamResolver
                                isExplicit = item.optJSONArray("genres")?.toString()?.contains("Explicit") == true
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch Apple New Songs", e)
        } finally {
            conn?.disconnect()
        }
        if (tracks.isEmpty()) {
            searchTracks("top hits 2026", limit = limit)
        } else {
            tracks
        }
    }

    /**
     * Fetches real-time new albums from Apple Music's top albums feed.
     */
    suspend fun getAppleNewAlbums(limit: Int = 15): List<Playlist> = withContext(Dispatchers.IO) {
        val albums = mutableListOf<Playlist>()
        var conn: HttpURLConnection? = null
        try {
            val url = "https://rss.applemarketingtools.com/api/v2/us/music/most-played/$limit/albums.json"
            conn = openConnection(url)
            if (conn.responseCode == 200) {
                val json = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                val results = json.optJSONObject("feed")?.optJSONArray("results")
                if (results != null) {
                    for (i in 0 until results.length()) {
                        val item = results.optJSONObject(i) ?: continue
                        val id = item.safeOptString("id")
                        val title = item.safeOptString("name")
                        val artist = item.safeOptString("artistName", "Unknown Artist")
                        val rawArt = item.safeOptString("artworkUrl100")
                        val cover = rawArt.replace("100x100bb", "600x600bb")
                        val releaseDate = item.safeOptString("releaseDate", "2026")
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
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch Apple New Albums", e)
        } finally {
            conn?.disconnect()
        }
        albums
    }

    /**
     * Fetches ranked Daily Top 100 charts (merges global chartbusters and top Indian hits).
     */
    suspend fun getDailyTop100(limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val halfLimit = (limit / 2).coerceAtLeast(1)
        val usTracks = async { getAppleNewSongs(limit = halfLimit) }
        val inTracks = async { fetchSaavnTracks("top hits 2026", limit = halfLimit) }
        (usTracks.await() + inTracks.await()).distinctBy {
            "${it.title.lowercase().trim()}_${it.artistName.lowercase().trim()}"
        }
    }

    /**
     * Fetches official JioSaavn Top Charts (India Superhits Top 50, Trending Today, etc.).
     */
    suspend fun getJioSaavnCharts(): List<Playlist> = withContext(Dispatchers.IO) {
        val charts = mutableListOf<Playlist>()
        var conn: HttpURLConnection? = null
        try {
            val url = "https://www.jiosaavn.com/api.php?__call=content.getCharts&api_version=4&_format=json&_marker=0&ctx=web6dot0"
            conn = openConnection(url, referer = "https://www.jiosaavn.com/")
            if (conn.responseCode == 200) {
                val array = org.json.JSONArray(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.safeOptString("id")
                    val rawTitle = obj.safeOptString("title")
                    val image = obj.safeOptString("image").replace("150x150", "500x500")
                    if (id.isBlank() || rawTitle.isBlank()) continue
                    val title = Html.fromHtml(rawTitle, Html.FROM_HTML_MODE_LEGACY).toString().trim()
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
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch JioSaavn charts", e)
        } finally {
            conn?.disconnect()
        }
        charts
    }

    /**
     * Fetches JioSaavn "Trending Now" carousel modules from webapi.getLaunchData.
     */
    suspend fun getJioSaavnTrending(): List<Playlist> = withContext(Dispatchers.IO) {
        val trending = mutableListOf<Playlist>()
        var conn: HttpURLConnection? = null
        try {
            val url = "https://www.jiosaavn.com/api.php?__call=webapi.getLaunchData&api_version=4&_format=json&_marker=0&ctx=web6dot0"
            conn = openConnection(url, referer = "https://www.jiosaavn.com/")
            if (conn.responseCode == 200) {
                val json = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                val newTrending = json.optJSONArray("new_trending")
                if (newTrending != null) {
                    for (i in 0 until newTrending.length()) {
                        val item = newTrending.optJSONObject(i) ?: continue
                        val id = item.safeOptString("id")
                        val rawTitle = item.safeOptString("title")
                        val rawSub = item.safeOptString("subtitle", "Trending Now")
                        val image = item.safeOptString("image").replace("150x150", "500x500")
                        val type = item.safeOptString("type", "playlist")
                        if (id.isBlank() || rawTitle.isBlank()) continue
                        val title = Html.fromHtml(rawTitle, Html.FROM_HTML_MODE_LEGACY).toString().trim()
                        val sub = Html.fromHtml(rawSub, Html.FROM_HTML_MODE_LEGACY).toString().trim()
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
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch JioSaavn trending", e)
        } finally {
            conn?.disconnect()
        }
        trending
    }

    /**
     * Fetches JioSaavn Artist Radio recommendations.
     */
    suspend fun getJioSaavnArtistRadios(): List<Artist> = withContext(Dispatchers.IO) {
        val radios = mutableListOf<Artist>()
        var conn: HttpURLConnection? = null
        try {
            val url = "https://www.jiosaavn.com/api.php?__call=webapi.getLaunchData&api_version=4&_format=json&_marker=0&ctx=web6dot0"
            conn = openConnection(url, referer = "https://www.jiosaavn.com/")
            if (conn.responseCode == 200) {
                val json = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                val artistRecos = json.optJSONArray("artist_recos")
                if (artistRecos != null) {
                    for (i in 0 until artistRecos.length()) {
                        val item = artistRecos.optJSONObject(i) ?: continue
                        val id = item.safeOptString("id")
                        val rawName = item.safeOptString("title", item.safeOptString("name"))
                        val rawArt = item.safeOptString("image").replace("150x150", "500x500")
                        if (rawName.isBlank()) continue
                        val name = Html.fromHtml(rawName, Html.FROM_HTML_MODE_LEGACY).toString().trim()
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
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch JioSaavn artist radios", e)
        } finally {
            conn?.disconnect()
        }
        radios
    }

    /**
     * Fetches full 50-song playlist or chart from JioSaavn.
     */
    suspend fun getJioSaavnPlaylist(listId: String): Playlist? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val encodedId = URLEncoder.encode(listId.trim(), "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=playlist.getDetails&listid=$encodedId&api_version=4&_format=json&_marker=0&ctx=web6dot0"
            conn = openConnection(url, referer = "https://www.jiosaavn.com/")
            if (conn.responseCode == 200) {
                val json = JSONObject(conn.inputStream.use { NetworkSecurity.readBoundedText(it) })
                val rawTitle = json.safeOptString("title")
                if (rawTitle.isBlank()) return@withContext null
                val title = Html.fromHtml(rawTitle, Html.FROM_HTML_MODE_LEGACY).toString().trim()
                val image = json.safeOptString("image").replace("150x150", "500x500")
                val subtitle = json.safeOptString("subtitle", "Official Chart")
                val list = json.optJSONArray("list") ?: return@withContext null

                val tracks = mutableListOf<Track>()
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val id = item.safeOptString("id")
                    val songTitle = Html.fromHtml(item.safeOptString("title"), Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    if (id.isBlank() || songTitle.isBlank()) continue
                    val moreInfo = item.optJSONObject("more_info")
                    val songArtist = Html.fromHtml(item.safeOptString("subtitle", "Unknown Artist"), Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    val albumName = Html.fromHtml(moreInfo?.safeOptString("album", title) ?: title, Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    val encUrl = moreInfo?.safeOptString("encrypted_media_url") ?: ""
                    val duration = (moreInfo?.optLong("duration", 210L) ?: 210L) * 1000L
                    val songCover = item.safeOptString("image", image).replace("150x150", "500x500")

                    tracks.add(
                        Track(
                            id = "saavn_$id",
                            title = songTitle,
                            artistName = songArtist,
                            albumName = albumName,
                            coverArtUrl = songCover,
                            durationMs = duration,
                            mediaUri = if (encUrl.isNotBlank()) "saavn_enc:$encUrl" else "",
                            isExplicit = item.safeOptString("explicit_content", "0") == "1"
                        )
                    )
                }

                return@withContext Playlist(
                    id = "saavn_pl_$listId",
                    name = title,
                    description = "$subtitle • ${tracks.size} songs",
                    coverArtUrl = image,
                    ownerName = "JioSaavn Editorial",
                    tracks = tracks
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch JioSaavn playlist details for listId $listId", e)
        } finally {
            conn?.disconnect()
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
    private fun JSONObject.safeOptString(key: String, fallback: String = ""): String {
        if (isNull(key)) return fallback
        val value = optString(key, fallback).trim()
        return if (value.isEmpty() || value.equals("null", ignoreCase = true)) fallback else value
    }
}
