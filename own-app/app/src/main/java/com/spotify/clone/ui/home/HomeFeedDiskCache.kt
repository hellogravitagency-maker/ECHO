package com.spotify.clone.ui.home

import android.content.Context
import com.spotify.clone.core.model.Artist
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.DailyFeedCoordinator
import com.spotify.clone.core.recommendation.MlTrackPrediction
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Lightweight atomic disk snapshot of the Home feed so cold starts render real content
 * in <20 ms instead of blocking on a 4-second network skeleton.
 */
internal object HomeFeedDiskCache {

    private const val CACHE_FILE = "home_feed_cache_v1.json"

    fun clear(context: Context) {
        runCatching {
            File(context.applicationContext.cacheDir, CACHE_FILE).delete()
        }
    }

    fun load(context: Context): Pair<String, HomeState>? {
        return runCatching {
            val file = File(context.applicationContext.cacheDir, CACHE_FILE)
            if (!file.exists() || file.length() <= 0L) return null
            val root = JSONObject(file.readText())
            val dateKey = root.optString("dateKey")
            if (dateKey.isBlank()) return null

            val recommendedItems = parsePredictions(root.optJSONArray("recommendedItems"))
            val state = HomeState(
                isLoading = false,
                isRefreshing = false,
                errorMessage = null,
                dailyDateLabel = root.optString("dailyDateLabel").ifBlank { DailyFeedCoordinator.friendlyDateLabel() },
                lastUpdatedDateKey = dateKey,
                recentlyPlayed = parseTracks(root.optJSONArray("recentlyPlayed")),
                favoriteTracks = parseTracks(root.optJSONArray("favoriteTracks")),
                recommendedItems = recommendedItems,
                recommendedTracks = recommendedItems.map { it.track },
                newSongsToday = parseTracks(root.optJSONArray("newSongsToday")),
                likedAnchorSubtitle = root.optString("likedAnchorSubtitle"),
                likedInspiredTracks = parseTracks(root.optJSONArray("likedInspiredTracks")),
                quickPicks = parsePlaylists(root.optJSONArray("quickPicks")),
                featuredPlaylists = parsePlaylists(root.optJSONArray("featuredPlaylists")),
                madeForYouPlaylists = parsePlaylists(root.optJSONArray("madeForYouPlaylists")),
                shelfOrder = parseStringList(root.optJSONArray("shelfOrder")),
                newAlbums = parsePlaylists(root.optJSONArray("newAlbums")),
                trendingTracks = parseTracks(root.optJSONArray("trendingTracks")),
                artists = parseArtists(root.optJSONArray("artists")),
                selectedArtistTracks = parseTracks(root.optJSONArray("selectedArtistTracks")),
            )
            if (state.featuredPlaylists.isEmpty() && state.trendingTracks.isEmpty() && state.recommendedTracks.isEmpty()) {
                return null
            }
            dateKey to state
        }.getOrNull()
    }

    fun save(context: Context, dateKey: String, state: HomeState) {
        runCatching {
            val dir = context.applicationContext.cacheDir
            val target = File(dir, CACHE_FILE)
            val tmp = File(dir, "$CACHE_FILE.tmp")
            val root = JSONObject().apply {
                put("dateKey", dateKey)
                put("dailyDateLabel", state.dailyDateLabel)
                put("likedAnchorSubtitle", state.likedAnchorSubtitle)
                put("recentlyPlayed", tracksToJson(state.recentlyPlayed.take(20)))
                put("favoriteTracks", tracksToJson(state.favoriteTracks.take(40)))
                put("recommendedItems", predictionsToJson(state.recommendedItems.take(20)))
                put("newSongsToday", tracksToJson(state.newSongsToday.take(20)))
                put("likedInspiredTracks", tracksToJson(state.likedInspiredTracks.take(20)))
                put("quickPicks", playlistsToJson(state.quickPicks.take(8)))
                put("featuredPlaylists", playlistsToJson(state.featuredPlaylists.take(16)))
                put("madeForYouPlaylists", playlistsToJson(state.madeForYouPlaylists.take(12)))
                put("shelfOrder", JSONArray(state.shelfOrder))
                put("newAlbums", playlistsToJson(state.newAlbums.take(14)))
                put("trendingTracks", tracksToJson(state.trendingTracks.take(20)))
                put("artists", artistsToJson(state.artists.take(18)))
                put("selectedArtistTracks", tracksToJson(state.selectedArtistTracks.take(24)))
            }
            tmp.writeText(root.toString())
            if (!tmp.renameTo(target)) {
                target.writeText(root.toString())
                tmp.delete()
            }
        }
    }

    private fun tracksToJson(tracks: List<Track>): JSONArray = JSONArray().apply {
        tracks.forEach { put(trackToJson(it)) }
    }

    private fun trackToJson(t: Track): JSONObject = JSONObject().apply {
        put("id", t.id)
        put("title", t.title)
        put("artistName", t.artistName)
        put("albumName", t.albumName)
        put("coverArtUrl", t.coverArtUrl)
        put("durationMs", t.durationMs)
        put("mediaUri", t.mediaUri)
        put("isExplicit", t.isExplicit)
        put("isFavorite", t.isFavorite)
        put("genre", t.genre)
        put("releaseYear", t.releaseYear)
        put("playCountHint", t.playCountHint)
        t.badgeLabel?.let { put("badgeLabel", it) }
    }

    private fun parseTracks(arr: JSONArray?): List<Track> {
        if (arr == null) return emptyList()
        val out = ArrayList<Track>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            parseTrack(o)?.let { out.add(it) }
        }
        return out
    }

    private fun parseTrack(o: JSONObject?): Track? {
        if (o == null) return null
        val id = o.optString("id")
        val title = o.optString("title")
        if (id.isBlank() || title.isBlank()) return null
        return Track(
            id = id,
            title = title,
            artistName = o.optString("artistName"),
            albumName = o.optString("albumName"),
            coverArtUrl = o.optString("coverArtUrl"),
            durationMs = o.optLong("durationMs", 0L),
            mediaUri = o.optString("mediaUri"),
            isExplicit = o.optBoolean("isExplicit", false),
            isFavorite = o.optBoolean("isFavorite", false),
            genre = o.optString("genre", "All"),
            releaseYear = o.optString("releaseYear"),
            playCountHint = o.optLong("playCountHint", 0L),
            badgeLabel = o.optString("badgeLabel").ifBlank { null },
        )
    }

    private fun predictionsToJson(items: List<MlTrackPrediction>): JSONArray = JSONArray().apply {
        items.forEach { p ->
            put(JSONObject().apply {
                put("track", trackToJson(p.track))
                put("enjoyProbability", p.enjoyProbability.toDouble())
                put("cosineSimilarity", p.cosineSimilarity.toDouble())
                put("ucbExplorationBonus", p.ucbExplorationBonus.toDouble())
                put("coOccurrenceBoost", p.coOccurrenceBoost.toDouble())
                put("totalScore", p.totalScore)
                put("matchPercent", p.matchPercent)
                put("reasonTag", p.reasonTag)
                put("reasons", JSONArray(p.reasons))
            })
        }
    }

    private fun parsePredictions(arr: JSONArray?): List<MlTrackPrediction> {
        if (arr == null) return emptyList()
        val out = ArrayList<MlTrackPrediction>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val track = parseTrack(o.optJSONObject("track")) ?: continue
            out.add(
                MlTrackPrediction(
                    track = track,
                    enjoyProbability = o.optDouble("enjoyProbability", 0.5).toFloat(),
                    cosineSimilarity = o.optDouble("cosineSimilarity", 0.0).toFloat(),
                    ucbExplorationBonus = o.optDouble("ucbExplorationBonus", 0.0).toFloat(),
                    coOccurrenceBoost = o.optDouble("coOccurrenceBoost", 0.0).toFloat(),
                    totalScore = o.optDouble("totalScore", 0.5),
                    matchPercent = o.optInt("matchPercent", 80),
                    reasonTag = o.optString("reasonTag"),
                    reasons = parseStringList(o.optJSONArray("reasons")),
                )
            )
        }
        return out
    }

    private fun playlistsToJson(playlists: List<Playlist>): JSONArray = JSONArray().apply {
        playlists.forEach { p ->
            put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("description", p.description)
                put("coverArtUrl", p.coverArtUrl)
                put("ownerName", p.ownerName)
                put("isFollowed", p.isFollowed)
                put("tracks", tracksToJson(p.tracks.take(30)))
            })
        }
    }

    private fun parsePlaylists(arr: JSONArray?): List<Playlist> {
        if (arr == null) return emptyList()
        val out = ArrayList<Playlist>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val name = o.optString("name")
            if (id.isBlank() || name.isBlank()) continue
            out.add(
                Playlist(
                    id = id,
                    name = name,
                    description = o.optString("description"),
                    coverArtUrl = o.optString("coverArtUrl"),
                    ownerName = o.optString("ownerName"),
                    isFollowed = o.optBoolean("isFollowed", false),
                    tracks = parseTracks(o.optJSONArray("tracks")),
                )
            )
        }
        return out
    }

    private fun artistsToJson(artists: List<Artist>): JSONArray = JSONArray().apply {
        artists.forEach { a ->
            put(JSONObject().apply {
                put("id", a.id)
                put("name", a.name)
                put("avatarUrl", a.avatarUrl)
                put("monthlyListeners", a.monthlyListeners)
                put("isVerified", a.isVerified)
            })
        }
    }

    private fun parseArtists(arr: JSONArray?): List<Artist> {
        if (arr == null) return emptyList()
        val out = ArrayList<Artist>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val name = o.optString("name")
            if (id.isBlank() || name.isBlank()) continue
            out.add(
                Artist(
                    id = id,
                    name = name,
                    avatarUrl = o.optString("avatarUrl"),
                    monthlyListeners = o.optLong("monthlyListeners", 0L),
                    isVerified = o.optBoolean("isVerified", true),
                )
            )
        }
        return out
    }

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.optString(i)
            if (v.isNotBlank()) out.add(v)
        }
        return out
    }
}
