package com.spotify.clone.core.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import com.spotify.clone.core.database.AppDatabase
import com.spotify.clone.core.database.PlaylistEntity
import com.spotify.clone.core.database.PlaylistTrackCrossRef
import com.spotify.clone.core.database.TrackEntity
import com.spotify.clone.core.model.Artist
import com.spotify.clone.core.model.EditorialBanner
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.MusicMood
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.GenreAlbumBuildResult
import com.spotify.clone.core.recommendation.GenreAlbumCreator
import com.spotify.clone.core.recommendation.SongUpgradeEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

class AudioRepository(
    private val context: Context,
    private val database: AppDatabase = AppDatabase.getDatabase(context),
    private val openMusicApi: OpenMusicApiService = OpenMusicApiService(),
    private val globalCatalog: GlobalCatalogService = GlobalCatalogService()
) {
    private val trackDao = database.trackDao()
    private val playlistDao = database.playlistDao()

    // Ingestion-time metadata upgrade: applied once here so downstream generators receive tracks
    // that are already HTML-decoded, HD-artwork and genre-stamped instead of each re-running it.
    private fun List<Track>.ingested(): List<Track> = map { SongUpgradeEngine.upgradeMetadataFast(it) }
    private fun Playlist.ingested(): Playlist = if (tracks.isEmpty()) this else copy(tracks = tracks.ingested())

    @JvmOverloads
    suspend fun getHomePlaylists(
        preferredLanguages: Set<String> = EchoRecommendationEngine.getOnboardedLanguages(),
        preferredGenres: List<MusicGenre> = EchoRecommendationEngine.getOnboardedGenres().toList(),
        preferredArtists: Set<String> = EchoRecommendationEngine.getOnboardedArtists(),
        preferredMoods: Set<MusicMood> = EchoRecommendationEngine.getOnboardedMoods()
    ): List<Playlist> = withContext(Dispatchers.IO) {
        val prefsSignature = buildString {
            append(preferredLanguages.map { it.lowercase() }.sorted())
            append('|')
            append(preferredGenres.map { it.id }.sorted())
            append('|')
            append(preferredArtists.map { it.lowercase() }.sorted())
            append('|')
            append(preferredMoods.map { it.id }.sorted())
        }
        val inMemory = cachedHomePlaylists
        if (!inMemory.isNullOrEmpty() && cachedHomePrefsSignature == prefsSignature) {
            return@withContext inMemory
        }

        // One builder at a time: concurrent first callers (home, widgets, auto) share the result.
        homePlaylistsMutex.withLock {
        if (cachedHomePrefsSignature == prefsSignature) {
            cachedHomePlaylists?.takeIf { it.isNotEmpty() }?.let { return@withLock it }
        }
        coroutineScope {
            val hasPrefs = preferredLanguages.isNotEmpty() || preferredGenres.isNotEmpty() ||
                preferredArtists.isNotEmpty() || preferredMoods.isNotEmpty()
            val finalPlaylists: List<Playlist> = if (hasPrefs) {
                val defs = mutableListOf<kotlinx.coroutines.Deferred<Playlist?>>()
                preferredArtists.take(4).forEach { artistRaw ->
                    val display = artistRaw.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
                    defs += async {
                        runCatchingCancellable {
                            val tracks = withTimeoutOrNull(2_600L) {
                                getArtistTracks(display, limit = 18)
                            }.orEmpty()
                            if (tracks.isEmpty()) {
                                val country = if (preferredLanguages.any { it in WorldOnboardingCatalog.INDIAN_LANGUAGES }) "IN" else "US"
                                withTimeoutOrNull(2_400L) {
                                    globalCatalog.getCuratedPlaylist(
                                        term = display,
                                        playlistName = "This Is $display",
                                        coverUrl = "",
                                        country = country
                                    )
                                }
                            } else {
                                Playlist(
                                    id = "global_pl_artist_${com.spotify.clone.core.data.export.PlaylistExporter.slugify(display)}",
                                    name = "This Is $display",
                                    description = "Essential songs by $display",
                                    coverArtUrl = tracks.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty(),
                                    ownerName = display,
                                    tracks = tracks
                                )
                            }
                        }.getOrNull()
                    }
                }
                preferredGenres.filter { it != MusicGenre.ALL }.take(2).forEach { genre ->
                    val q = genre.searchQueries.firstOrNull() ?: "${genre.shortLabel} hits"
                    defs += async {
                        runCatchingCancellable {
                            withTimeoutOrNull(3000) {
                                val country = if (genre in setOf(MusicGenre.TOL_TELUGU, MusicGenre.BOLLYWOOD, MusicGenre.DEVOTIONAL) ||
                                    preferredLanguages.any { it in WorldOnboardingCatalog.INDIAN_LANGUAGES }
                                ) "IN" else "US"
                                globalCatalog.getCuratedPlaylist(
                                    term = q,
                                    playlistName = "${genre.shortLabel} Mix",
                                    coverUrl = "",
                                    country = country
                                )
                            }
                        }.getOrNull()
                    }
                }
                preferredLanguages.filter { !it.equals("Global", ignoreCase = true) }.take(2).forEach { lang ->
                    val q = WorldOnboardingCatalog.searchQueriesForLanguage(lang).firstOrNull() ?: "$lang hits"
                    val country = if (lang in WorldOnboardingCatalog.INDIAN_LANGUAGES) "IN" else "US"
                    defs += async {
                        runCatchingCancellable {
                            withTimeoutOrNull(3000) {
                                globalCatalog.getCuratedPlaylist(
                                    term = q,
                                    playlistName = "$lang Top Hits",
                                    coverUrl = "",
                                    country = country
                                )
                            }
                        }.getOrNull()
                    }
                }
                preferredMoods.take(1).forEach { mood ->
                    val q = mood.searchTerms.firstOrNull() ?: mood.title
                    defs += async {
                        runCatchingCancellable {
                            withTimeoutOrNull(3000) {
                                val country = if (preferredLanguages.any { it in WorldOnboardingCatalog.INDIAN_LANGUAGES }) "IN" else "US"
                                globalCatalog.getCuratedPlaylist(
                                    term = q,
                                    playlistName = "${mood.title} Vibes",
                                    coverUrl = "",
                                    country = country
                                )
                            }
                        }.getOrNull()
                    }
                }
                val fetched = defs.awaitAll().filterNotNull().filter { it.tracks.isNotEmpty() }.toMutableList()
                if (fetched.size < 2) {
                    val localMatches = EchoRecommendationEngine.filterByUserPreferences(
                        WorldOnboardingCatalog.allOnboardingTracks() + SampleCatalog.sampleTracks,
                        minResults = 6
                    )
                    if (localMatches.isNotEmpty()) {
                        val leadGenre = preferredGenres.firstOrNull() ?: MusicGenre.inferGenre(localMatches.first())
                        fetched.add(
                            Playlist(
                                id = "pl_for_you_local_${leadGenre.id}",
                                name = "${leadGenre.shortLabel} Picks",
                                description = "Tailored to your onboarding selections",
                                coverArtUrl = localMatches.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty(),
                                ownerName = "echo For You",
                                tracks = localMatches.take(15)
                            )
                        )
                    }
                }
                fetched.distinctBy { it.id }.map { it.ingested() }
            } else {
                val topHitsDeferred = async {
                    runCatchingCancellable {
                        withTimeoutOrNull(3000) {
                            globalCatalog.getCuratedPlaylist(
                                term = "top hits ${CatalogYear.current}",
                                playlistName = "Today's Top Hits",
                                coverUrl = "https://images.unsplash.com/photo-1511671782779-c97d3d27a1d4?w=600&q=80",
                                country = "US"
                            )
                        }
                    }.getOrNull()
                }

                val bollywoodHitsDeferred = async {
                    runCatchingCancellable {
                        withTimeoutOrNull(3000) {
                            globalCatalog.getCuratedPlaylist(
                                term = "hindi top hits",
                                playlistName = "Indian Chartbusters",
                                coverUrl = "https://c.saavncdn.com/871/Brahmastra-Original-Motion-Picture-Soundtrack-Hindi-2022-20221006155213-500x500.jpg"
                            )
                        }
                    }.getOrNull()
                }

                val teluguHitsDeferred = async {
                    runCatchingCancellable {
                        withTimeoutOrNull(3000) { globalCatalog.getTeluguTopHitsPlaylist() }
                    }.getOrNull()
                }

                val chillMixDeferred = async {
                    runCatchingCancellable {
                        withTimeoutOrNull(3000) {
                            globalCatalog.getCuratedPlaylist(
                                term = "chill acoustic hits",
                                playlistName = "Midnight Chill",
                                coverUrl = "https://c.saavncdn.com/041/Sita-Ramam-Telugu-Original-Motion-Picture-Soundtrack-Telugu-2022-20220802140738-500x500.jpg"
                            )
                        }
                    }.getOrNull()
                }

                val melodiesDeferred = async {
                    runCatchingCancellable {
                        withTimeoutOrNull(3000) { globalCatalog.getSidSriramMelodiesPlaylist() }
                    }.getOrNull()
                }

                val popMixDeferred = async {
                    runCatchingCancellable {
                        withTimeoutOrNull(3000) {
                            globalCatalog.getCuratedPlaylist(
                                term = "the weeknd taylor swift",
                                playlistName = "Global Pop Mix",
                                coverUrl = "https://images.unsplash.com/photo-1470225620780-dba8ba36b745?w=600&q=80",
                                country = "US"
                            )
                        }
                    }.getOrNull()
                }

                val combined = listOfNotNull(
                    topHitsDeferred.await(),
                    bollywoodHitsDeferred.await(),
                    teluguHitsDeferred.await(),
                    popMixDeferred.await(),
                    chillMixDeferred.await(),
                    melodiesDeferred.await()
                ).filter { it.tracks.isNotEmpty() }.toMutableList()

                if (combined.size < 2) {
                    combined.addAll(SampleCatalog.samplePlaylists.filter { it.id != "pl_liked_songs" })
                }

                combined.distinctBy { it.id }.map { it.ingested() }
            }
            finalPlaylists.forEach { playlistCache[it.id] = it }
            cachedHomePlaylists = finalPlaylists
            cachedHomePrefsSignature = prefsSignature
            finalPlaylists
        }
        }
    }

    fun getUserPlaylists(): Flow<List<Playlist>> {
        return combine(
            playlistDao.getAllPlaylists(),
            playlistDao.getAllPlaylistTracksWithEntities()
        ) { entities, playlistTracks ->
            val tracksByPlaylist = playlistTracks.groupBy(
                keySelector = { it.playlistId },
                valueTransform = { SongUpgradeEngine.upgradeMetadataFast(it.track.toDomainModel()) }
            )
            entities
                .filterNot { it.id.startsWith("album_custom_") }
                .map { entity ->
                    val tracks = tracksByPlaylist[entity.id].orEmpty()
                    Playlist(
                        id = entity.id,
                        name = entity.name,
                        description = entity.description,
                        coverArtUrl = entity.coverArtUrl,
                        ownerName = entity.ownerName,
                        tracks = tracks
                    )
                }
        }.flowOn(Dispatchers.IO)
    }

    /**
     * Reactive stream of user-created & saved custom albums persisted in Room (`album_custom_*`),
     * automatically synced with their songs' dominant genre.
     */
    fun getCustomAlbumsFlow(): Flow<List<Playlist>> {
        return combine(
            playlistDao.getAllPlaylists(),
            playlistDao.getAllPlaylistTracksWithEntities()
        ) { entities, playlistTracks ->
            val tracksByPlaylist = playlistTracks.groupBy(
                keySelector = { it.playlistId },
                valueTransform = { SongUpgradeEngine.upgradeMetadataFast(it.track.toDomainModel()) }
            )
            entities
                .filter { it.id.startsWith("album_custom_") }
                .map { entity ->
                    val tracks = tracksByPlaylist[entity.id].orEmpty()
                    val raw = Playlist(
                        id = entity.id,
                        name = entity.name,
                        description = entity.description,
                        coverArtUrl = entity.coverArtUrl.ifBlank { tracks.firstOrNull()?.coverArtUrl.orEmpty() },
                        ownerName = entity.ownerName,
                        tracks = tracks
                    )
                    EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(raw)
                }
        }.flowOn(Dispatchers.IO)
    }

    suspend fun getHomeArtists(): List<Artist> = withContext(Dispatchers.IO) {
        val favorites = runCatchingCancellable { trackDao.getFavoriteTracks().first().map { it.toDomainModel() } }.getOrDefault(emptyList())
        val recent = runCatchingCancellable { trackDao.getRecentlyPlayedTracks().first().map { it.toDomainModel() } }.getOrDefault(emptyList())
        val personalizedWorld = EchoRecommendationEngine
            .getOptimizedHomeArtists(
                recentlyPlayed = recent,
                favorites = favorites,
                limit = 16
            )

        if (personalizedWorld.size >= 12 || EchoRecommendationEngine.getOnboardedArtists().isNotEmpty() || EchoRecommendationEngine.getOnboardedLanguages().isNotEmpty()) {
            return@withContext personalizedWorld.take(18)
        }

        val saavnRadios = runCatchingCancellable {
            withTimeoutOrNull(2500) { globalCatalog.getJioSaavnArtistRadios() }
        }.getOrNull().orEmpty()

        (personalizedWorld + saavnRadios + SampleCatalog.sampleArtists)
            .distinctBy { it.name.lowercase().trim() }
            .take(18)
    }

    fun getFavoriteTracks(): Flow<List<Track>> =
        trackDao.getFavoriteTracks()
            .map { list -> list.map { SongUpgradeEngine.upgradeMetadataFast(it.toDomainModel()) } }
            .flowOn(Dispatchers.Default)

    fun getRecentlyPlayedTracks(): Flow<List<Track>> =
        trackDao.getRecentlyPlayedTracks()
            .map { list -> list.map { SongUpgradeEngine.upgradeMetadataFast(it.toDomainModel()) } }
            .flowOn(Dispatchers.Default)

    suspend fun getTrackById(id: String): Track? = withContext(Dispatchers.IO) {
        SampleCatalog.sampleTracksById[id]
            ?: trackDao.getTrackById(id)?.toDomainModel()?.let { SongUpgradeEngine.upgradeMetadataFast(it) }
    }

    suspend fun recordTrackPlayed(track: Track) = withContext(Dispatchers.IO) {
        database.withTransaction {
            val existing = trackDao.getTrackById(track.id)
            val isFav = existing?.isFavorite ?: track.isFavorite
            val now = System.currentTimeMillis()
            val entity = TrackEntity.fromDomainModel(track.copy(isFavorite = isFav), lastPlayed = now)
            trackDao.insertTrack(entity)
            trackDao.updateLastPlayed(track.id, now)
        }
    }

    suspend fun toggleFavorite(track: Track): Boolean = withContext(Dispatchers.IO) {
        val result = database.withTransaction {
            val existing = trackDao.getTrackById(track.id)
            val currentFav = existing?.isFavorite ?: track.isFavorite
            val newStatus = !currentFav
            trackDao.insertTrack(
                TrackEntity.fromDomainModel(
                    track.copy(isFavorite = newStatus),
                    lastPlayed = existing?.lastPlayedTimestamp ?: 0L
                )
            )
            trackDao.setFavorite(track.id, newStatus)
            newStatus
        }
        invalidatePlaylistCache("pl_liked_songs")
        com.spotify.clone.core.data.backup.BackupRepository.scheduleRollingSnapshot(context)
        result
    }

    /** Persists saved songs (such as onboarding picks) as Favorites in Room inside a transaction. */
    suspend fun saveTracksAsFavorites(tracks: List<Track>) = withContext(Dispatchers.IO) {
        if (tracks.isEmpty()) return@withContext
        database.withTransaction {
            tracks.forEach { track ->
                val existing = trackDao.getTrackById(track.id)
                trackDao.insertTrack(
                    TrackEntity.fromDomainModel(
                        track = track.copy(isFavorite = true),
                        lastPlayed = existing?.lastPlayedTimestamp ?: 0L
                    )
                )
                trackDao.setFavorite(track.id, true)
            }
        }
        invalidatePlaylistCache("pl_liked_songs")
        com.spotify.clone.core.data.backup.BackupRepository.scheduleRollingSnapshot(context)
    }

    suspend fun search(query: String): List<Track> = withContext(Dispatchers.IO) {
        if (query.isBlank()) {
            val globalTop = runCatchingCancellable { globalCatalog.searchTracks("top hits", limit = 15) }.getOrDefault(emptyList())
            val localTracks = scanLocalAudioFiles()
            return@withContext (globalTop + localTracks).ingested().distinctBy { it.id }
        }

        val q = query.trim().lowercase()
        val localMatches = scanLocalAudioFiles().filter {
            it.title.lowercase().contains(q) ||
                it.artistName.lowercase().contains(q) ||
                it.albumName.lowercase().contains(q)
        }
        val catalogMatches = (SampleCatalog.sampleTracks + WorldOnboardingCatalog.allOnboardingTracks()).filter {
            it.title.lowercase().contains(q) ||
                it.artistName.lowercase().contains(q) ||
                it.albumName.lowercase().contains(q)
        }

        coroutineScope {
            val globalDef = async {
                runCatchingCancellable { withTimeoutOrNull(3_200L) { globalCatalog.searchTracks(query, limit = 25) } }
                    .getOrNull().orEmpty()
            }
            val cloudDef = async {
                runCatchingCancellable { withTimeoutOrNull(2_800L) { openMusicApi.searchTracks(query, limit = 15) } }
                    .getOrNull().orEmpty()
            }

            (globalDef.await() + cloudDef.await() + catalogMatches + localMatches).ingested().distinctBy {
                "${it.title.lowercase().trim()}_${it.artistName.lowercase().trim()}"
            }
        }
    }

    suspend fun searchArtists(query: String, limit: Int = 12): List<Artist> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()
        val remote = runCatchingCancellable {
            withTimeoutOrNull(2_400L) { globalCatalog.searchArtists(trimmed, limit = limit) }
        }.getOrNull().orEmpty()
        val localCatalogMatches = (
            SampleCatalog.sampleArtists +
                WorldOnboardingCatalog.ALL_ARTISTS
                    .filter { it.name.contains(trimmed, ignoreCase = true) }
                    .map { it.toArtist() }
            ).filter { it.name.contains(trimmed, ignoreCase = true) }

        (remote + localCatalogMatches)
            .distinctBy { ArtistImageResolver.canonicalKey(it.name).ifBlank { it.name.lowercase().trim() } }
            .take(limit)
    }

    suspend fun searchAlbums(query: String): List<Playlist> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val albums = runCatchingCancellable { globalCatalog.searchAlbums(query, limit = 8) }.getOrDefault(emptyList())
            .map { EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(it) }
        albums.forEach { playlistCache[it.id] = it }
        albums
    }

    suspend fun searchPlaylists(query: String): List<Playlist> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val playlists = runCatchingCancellable { globalCatalog.searchPlaylists(query, limit = 8) }.getOrDefault(emptyList())
        playlists.forEach { playlistCache[it.id] = it }
        playlists
    }

    suspend fun getMostPlayedChart(limit: Int = 15): List<Track> =
        SongUpgradeEngine.upgradeCatalogFast(globalCatalog.getMostPlayedChart(limit))

    suspend fun getTrendingByRegion(region: TrendingRegion, limit: Int = 15): List<Track> =
        SongUpgradeEngine.upgradeCatalogFast(globalCatalog.getTrendingByRegion(region, limit))

    fun getRecommendedSearches(region: TrendingRegion): List<String> =
        globalCatalog.getRecommendedSearches(region)

    suspend fun getPlaylistById(id: String): Playlist? = withContext(Dispatchers.IO) {
        if (id == "pl_liked_songs" || id == "liked-songs") {
            val favorites = trackDao.getFavoriteTracks().first().map { it.toDomainModel() }
            return@withContext Playlist(
                id = "pl_liked_songs",
                name = "Liked Songs",
                description = "Your favorite tracks in one place",
                coverArtUrl = favorites.firstOrNull()?.coverArtUrl ?: "",
                ownerName = "You",
                tracks = favorites
            )
        }

        val userEntity = playlistDao.getPlaylistById(id)
        if (userEntity != null) {
            val tracks = playlistDao.getTracksForPlaylist(id).first().map { it.toDomainModel() }
            val pl = Playlist(
                id = userEntity.id,
                name = userEntity.name,
                description = userEntity.description,
                coverArtUrl = userEntity.coverArtUrl.ifBlank { tracks.firstOrNull()?.coverArtUrl ?: "" },
                ownerName = userEntity.ownerName,
                tracks = tracks
            )
            return@withContext if (id.startsWith("album_")) {
                EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(pl)
            } else {
                pl
            }
        }

        val cached = playlistCache[id]
        if (cached != null && cached.tracks.isNotEmpty()) {
            return@withContext if (id.startsWith("album_")) {
                EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(cached)
            } else {
                cached
            }
        }

        // Fast Room slug match for saved custom playlists/blends before any network lookups
        val roomSlugMatch = runCatchingCancellable {
            playlistDao.getAllPlaylists().first().firstOrNull {
                com.spotify.clone.core.data.export.PlaylistExporter.slugify(it.name) == id
            }
        }.getOrNull()
        if (roomSlugMatch != null) {
            val tracks = playlistDao.getTracksForPlaylist(roomSlugMatch.id).first().map { it.toDomainModel() }
            val pl = Playlist(
                id = roomSlugMatch.id,
                name = roomSlugMatch.name,
                description = roomSlugMatch.description,
                coverArtUrl = roomSlugMatch.coverArtUrl.ifBlank { tracks.firstOrNull()?.coverArtUrl ?: "" },
                ownerName = roomSlugMatch.ownerName,
                tracks = tracks,
            )
            return@withContext if (roomSlugMatch.id.startsWith("album_")) {
                EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(pl)
            } else {
                pl
            }
        }

        // Fast dynamic Taste Blend resolution before slower remote home-playlist fetches
        val quickBlendPreset = com.spotify.clone.core.recommendation.TasteBlendEngine.resolvePresetFromSlug(id)
        if (quickBlendPreset != null) {
            val favs = runCatchingCancellable { trackDao.getFavoriteTracks().first().map { it.toDomainModel() } }.getOrDefault(emptyList())
            val recents = runCatchingCancellable { getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
            val fresh = kotlinx.coroutines.withTimeoutOrNull(2_500L) {
                runCatchingCancellable { getBestNewSongs() }.getOrDefault(emptyList())
            }.orEmpty().take(25)
            val top = kotlinx.coroutines.withTimeoutOrNull(2_500L) {
                runCatchingCancellable { getMostPlayedChart(limit = 25) }.getOrDefault(emptyList())
            }.orEmpty()
            val pool = (fresh + top + favs + recents + SampleCatalog.sampleTracks).distinctBy { it.id }
            val result = com.spotify.clone.core.recommendation.TasteBlendEngine.computeBlend(
                partnerName = quickBlendPreset.name,
                partnerVector = quickBlendPreset.tasteVector,
                favorites = favs,
                recentlyPlayed = recents,
                catalogPool = pool,
            )
            playlistCache[id] = result.blendedPlaylist
            return@withContext result.blendedPlaylist
        }

        if (id.startsWith("album_saavn_")) {
            globalCatalog.getAlbumPlaylist(id.removePrefix("album_saavn_"))?.let { album ->
                val aligned = EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(album)
                playlistCache[id] = aligned
                return@withContext aligned
            }
        }

        if (id.startsWith("album_local_") || id.startsWith("album_artist_")) {
            val slug = id.removePrefix("album_local_").removePrefix("album_artist_")
            val allKnown = SampleCatalog.sampleTracks + getAllPersistedTracks()
            val matchedTracks = allKnown.filter { tr ->
                val trSlug = tr.albumName.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
                trSlug == slug && trSlug.isNotBlank()
            }.distinctBy { it.id }
            val title = cached?.name ?: matchedTracks.firstOrNull()?.albumName ?: slug.replace('_', ' ')
                .split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            val owner = cached?.ownerName ?: matchedTracks.firstOrNull()?.artistName?.split(",", "&")?.firstOrNull()?.trim() ?: "Artist"
            val targetGenre = EchoRecommendationEngine.dominantGenreOf(matchedTracks, "$title $owner")
            val resolvedTracks = if (matchedTracks.isNotEmpty()) {
                matchedTracks
            } else {
                val query = cached?.name ?: slug.replace('_', ' ')
                EchoRecommendationEngine.filterTracksForAlbumGenre(
                    tracks = search(query),
                    targetGenre = targetGenre,
                    albumName = title,
                    ownerName = owner
                ).take(15)
            }
            val rawResolved = Playlist(
                id = id,
                name = title,
                description = cached?.description ?: "Album",
                coverArtUrl = cached?.coverArtUrl?.ifBlank { resolvedTracks.firstOrNull()?.coverArtUrl.orEmpty() }
                    ?: resolvedTracks.firstOrNull()?.coverArtUrl.orEmpty(),
                ownerName = owner,
                tracks = resolvedTracks
            )
            val aligned = EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(rawResolved)
            playlistCache[id] = aligned
            return@withContext aligned
        }

        if (id.startsWith("album_apple_")) {
            val appleBase = cached ?: getNewAlbums().find { it.id == id }
            if (appleBase != null) {
                val q = "${appleBase.name} ${appleBase.ownerName}".trim()
                val rawSearched = search(q).ifEmpty { search(appleBase.name) }
                val targetGenre = EchoRecommendationEngine.dominantGenreOf(
                    rawSearched.take(6),
                    "${appleBase.name} ${appleBase.ownerName}"
                )
                val genreSafeTracks = EchoRecommendationEngine.filterTracksForAlbumGenre(
                    tracks = rawSearched.ifEmpty { SampleCatalog.sampleTracks },
                    targetGenre = targetGenre,
                    albumName = appleBase.name,
                    ownerName = appleBase.ownerName
                ).take(15)
                val resolved = EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(
                    appleBase.copy(tracks = genreSafeTracks)
                )
                playlistCache[id] = resolved
                return@withContext resolved
            }
        }

        if (id.startsWith("saavn_chart_")) {
            globalCatalog.getJioSaavnPlaylist(id.removePrefix("saavn_chart_"))?.let {
                playlistCache[id] = it
                return@withContext it
            }
        }

        if (id.startsWith("saavn_pl_")) {
            globalCatalog.getJioSaavnPlaylist(id.removePrefix("saavn_pl_"))?.let {
                playlistCache[id] = it
                return@withContext it
            }
        }

        if (id.startsWith("audius_pl_")) {
            val tracks = runCatchingCancellable { openMusicApi.getPlaylistTracks(id) }.getOrDefault(emptyList())
            if (cached != null) {
                val updated = cached.copy(tracks = tracks)
                playlistCache[id] = updated
                return@withContext updated
            } else if (tracks.isNotEmpty()) {
                val fallback = Playlist(
                    id = id,
                    name = "Audius Playlist",
                    description = "${tracks.size} tracks",
                    coverArtUrl = tracks.first().coverArtUrl,
                    ownerName = "Audius",
                    tracks = tracks
                )
                playlistCache[id] = fallback
                return@withContext fallback
            }
        }

        val base = cached
            ?: getHomePlaylists().find { it.id == id || com.spotify.clone.core.data.export.PlaylistExporter.slugify(it.name) == id }
            ?: SampleCatalog.samplePlaylists.find { it.id == id || com.spotify.clone.core.data.export.PlaylistExporter.slugify(it.name) == id }
            ?: playlistCache.values.firstOrNull { com.spotify.clone.core.data.export.PlaylistExporter.slugify(it.name) == id }
            ?: runCatchingCancellable {
                playlistDao.getAllPlaylists().first().firstOrNull {
                    com.spotify.clone.core.data.export.PlaylistExporter.slugify(it.name) == id
                }
            }.getOrNull()?.let { matchedEntity ->
                val tracks = playlistDao.getTracksForPlaylist(matchedEntity.id).first().map { it.toDomainModel() }
                Playlist(
                    id = matchedEntity.id,
                    name = matchedEntity.name,
                    description = matchedEntity.description,
                    coverArtUrl = matchedEntity.coverArtUrl.ifBlank { tracks.firstOrNull()?.coverArtUrl ?: "" },
                    ownerName = matchedEntity.ownerName,
                    tracks = tracks,
                )
            }

        if (base != null && base.tracks.isEmpty()) {
            val query = "${base.name} ${base.ownerName}".trim()
            val rawSearched = search(query).ifEmpty { search(base.name) }
            val targetGenre = EchoRecommendationEngine.dominantGenreOf(rawSearched.take(6), query)
            val safeTracks = if (id.startsWith("album_")) {
                EchoRecommendationEngine.filterTracksForAlbumGenre(
                    tracks = rawSearched.ifEmpty { SampleCatalog.sampleTracks },
                    targetGenre = targetGenre,
                    albumName = base.name,
                    ownerName = base.ownerName
                ).take(15)
            } else {
                rawSearched.take(15).ifEmpty { SampleCatalog.sampleTracks }
            }
            val updated = base.copy(tracks = safeTracks)
            val resolved = if (id.startsWith("album_")) {
                EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(updated)
            } else updated
            playlistCache[id] = resolved
            return@withContext resolved
        }

        if (base != null && id.startsWith("album_")) {
            val aligned = EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(base)
            playlistCache[id] = aligned
            return@withContext aligned
        }

        if (base != null) return@withContext base

        // Graceful fallback for other shared playlist / blend slugs
        if (!id.startsWith("pl_") && !id.startsWith("album_") && id.contains("-")) {
            val query = id.removePrefix("blend-you-").removePrefix("blend-").replace('-', ' ').trim()
            val found = search(query).take(20)
            if (found.isNotEmpty()) {
                val title = query.split(" ").filter { it.isNotBlank() }.joinToString(" ") { w ->
                    w.replaceFirstChar { it.uppercase() }
                }
                val pl = Playlist(
                    id = id,
                    name = if (id.startsWith("blend-")) "Blend: You + $title" else title,
                    description = "Shared ECHO Playlist",
                    coverArtUrl = found.first().coverArtUrl,
                    ownerName = if (id.startsWith("blend-")) "echo Blend" else "ECHO",
                    tracks = found,
                )
                playlistCache[id] = pl
                return@withContext pl
            }
            if (id.startsWith("blend-")) {
                val friendName = query.split(" ").filter { it.isNotBlank() }.joinToString(" ") { w ->
                    w.replaceFirstChar { it.uppercase() }
                }.ifBlank { "Friend" }
                val favs = runCatchingCancellable { trackDao.getFavoriteTracks().first().map { it.toDomainModel() } }.getOrDefault(emptyList())
                val recents = runCatchingCancellable { getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
                val fresh = runCatchingCancellable { getBestNewSongs() }.getOrDefault(emptyList()).take(25)
                val top = runCatchingCancellable { getMostPlayedChart(limit = 25) }.getOrDefault(emptyList())
                val pool = (fresh + top + favs + recents + SampleCatalog.sampleTracks).distinctBy { it.id }
                val result = com.spotify.clone.core.recommendation.TasteBlendEngine.computeBlend(
                    partnerName = friendName,
                    partnerVector = com.spotify.clone.core.recommendation.TasteBlendEngine.partnerPresets.first().tasteVector,
                    favorites = favs,
                    recentlyPlayed = recents,
                    catalogPool = pool,
                )
                playlistCache[id] = result.blendedPlaylist
                return@withContext result.blendedPlaylist
            }
        }

        null
    }

    suspend fun addTrackToPlaylist(track: Track, playlistId: String) = withContext(Dispatchers.IO) {
        database.withTransaction {
            addTrackToPlaylistInTx(track, playlistId)
        }
        invalidatePlaylistCache(playlistId)
        com.spotify.clone.core.data.backup.BackupRepository.scheduleRollingSnapshot(context)
    }

    private suspend fun addTrackToPlaylistInTx(track: Track, playlistId: String) {
        val existing = trackDao.getTrackById(track.id)
        trackDao.insertTrack(
            TrackEntity.fromDomainModel(
                track.copy(isFavorite = existing?.isFavorite ?: track.isFavorite),
                lastPlayed = existing?.lastPlayedTimestamp ?: 0L
            )
        )
        if (playlistDao.countTrackInPlaylist(playlistId, track.id) == 0) {
            val nextPos = playlistDao.getMaxPositionForPlaylist(playlistId) + 1
            playlistDao.addTrackToPlaylist(
                PlaylistTrackCrossRef(
                    playlistId = playlistId,
                    trackId = track.id,
                    position = nextPos
                )
            )
        }
        val pl = playlistDao.getPlaylistById(playlistId)
        if (pl != null && pl.coverArtUrl.isBlank() && track.coverArtUrl.isNotBlank()) {
            playlistDao.updatePlaylistCover(playlistId, track.coverArtUrl)
        }
    }

    suspend fun updatePlaylistDetails(playlistId: String, name: String, description: String) = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return@withContext
        playlistDao.updatePlaylistDetails(playlistId, cleanName, description.trim())
        invalidatePlaylistCache(playlistId)
        com.spotify.clone.core.data.backup.BackupRepository.scheduleRollingSnapshot(context)
    }

    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) = withContext(Dispatchers.IO) {
        playlistDao.removeTrackFromPlaylist(playlistId, trackId)
        invalidatePlaylistCache(playlistId)
        com.spotify.clone.core.data.backup.BackupRepository.scheduleRollingSnapshot(context)
    }

    suspend fun reorderPlaylistTracks(playlistId: String, orderedTrackIds: List<String>) = withContext(Dispatchers.IO) {
        if (orderedTrackIds.isEmpty()) return@withContext
        database.withTransaction {
            orderedTrackIds.forEachIndexed { index, trackId ->
                playlistDao.updateTrackPosition(playlistId, trackId, index)
            }
        }
        invalidatePlaylistCache(playlistId)
        com.spotify.clone.core.data.backup.BackupRepository.scheduleRollingSnapshot(context)
    }

    private fun invalidatePlaylistCache(playlistId: String) {
        playlistCache.remove(playlistId)
        val keys = synchronized(playlistCache) {
            playlistCache.entries
                .filter { it.value.id == playlistId || com.spotify.clone.core.data.export.PlaylistExporter.slugify(it.value.name) == playlistId }
                .map { it.key }
        }
        keys.forEach { playlistCache.remove(it) }
    }

    /**
     * Returns curated, custom-saved, and catalog albums, all aligned to their songs' dominant
     * genre and sync metadata, and caches them in [playlistCache] for instant navigation.
     */
    suspend fun getLibraryAlbums(): List<Playlist> = withContext(Dispatchers.IO) {
        val customAlbums = runCatchingCancellable { getCustomAlbumsFlow().first() }.getOrDefault(emptyList())
        val onlineAlbums = runCatchingCancellable { withTimeoutOrNull(2500) { getNewAlbums() } }.getOrNull().orEmpty()
        val persisted = runCatchingCancellable { getAllPersistedTracks() }.getOrDefault(emptyList())
        val localAlbums = (SampleCatalog.sampleTracks + persisted)
            .filter { it.albumName.isNotBlank() && !it.albumName.equals("Single", ignoreCase = true) }
            .groupBy { it.albumName.trim() }
            .entries
            .filter { it.value.isNotEmpty() }
            .map { (albumTitle, tracks) ->
                val slug = albumTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
                val primaryArtist = tracks.first().artistName.split(",", "&").firstOrNull()?.trim().orEmpty()
                val year = tracks.firstOrNull { it.releaseYear.isNotBlank() }?.releaseYear.orEmpty()
                val raw = Playlist(
                    id = "album_local_$slug",
                    name = albumTitle,
                    description = buildString {
                        append("Album")
                        if (year.isNotBlank()) append(" • $year")
                    },
                    coverArtUrl = tracks.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty(),
                    ownerName = primaryArtist.ifBlank { "Various Artists" },
                    tracks = tracks.distinctBy { it.id }
                )
                EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(raw)
            }
        val combined = (customAlbums + onlineAlbums + localAlbums)
            .map { EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(it) }
            .distinctBy { it.name.lowercase().trim() }
        combined.forEach { playlistCache[it.id] = it }
        combined
    }

    /**
     * Returns albums and singles for [artistName], combining online album search with local/sample releases.
     */
    suspend fun getArtistDiscography(artistName: String): List<Playlist> = withContext(Dispatchers.IO) {
        val primaryName = artistName.split(",", "&", "•", "/").firstOrNull()?.trim()
            .orEmpty().ifBlank { artistName.trim() }
        if (primaryName.isBlank()) return@withContext emptyList()

        val remoteAlbums = runCatchingCancellable {
            withTimeoutOrNull(2500) { globalCatalog.searchAlbums(primaryName, limit = 8) }
        }.getOrNull().orEmpty().map { EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(it) }

        val matchingTracks = (SampleCatalog.sampleTracks + getAllPersistedTracks())
            .filter { it.artistName.contains(primaryName, ignoreCase = true) }
            .distinctBy { it.id }

        val localReleases = matchingTracks
            .groupBy { it.albumName.ifBlank { it.title }.trim() }
            .map { (albumTitle, tracks) ->
                val distinctTracks = tracks.distinctBy { it.id }
                val isSingle = distinctTracks.size <= 1
                val slug = albumTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
                val year = distinctTracks.firstOrNull { it.releaseYear.isNotBlank() }?.releaseYear.orEmpty()
                val raw = Playlist(
                    id = "album_artist_$slug",
                    name = albumTitle,
                    description = buildString {
                        append(if (isSingle) "Single" else "Album")
                        if (year.isNotBlank()) append(" • $year")
                    },
                    coverArtUrl = distinctTracks.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty(),
                    ownerName = primaryName,
                    tracks = distinctTracks
                )
                EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(raw)
            }

        val combined = (localReleases + remoteAlbums)
            .distinctBy { it.name.lowercase().trim() }
            .take(12)
        combined.forEach { playlistCache[it.id] = it }
        combined
    }

    /**
     * Creates a user/auto-synced Album persisted in Room (`album_custom_*`).
     * Automatically populates and harmonizes maximum genre-matched songs when [tracks] is empty and
     * [autoPopulateByGenre] is true (up to [maxTracks]).
     */
    suspend fun createAlbum(
        name: String,
        tracks: List<Track> = emptyList(),
        preferredGenre: MusicGenre = MusicGenre.ALL,
        description: String = "",
        ownerName: String = "You",
        autoPopulateByGenre: Boolean = true,
        maxTracks: Int = GenreAlbumCreator.DEFAULT_MAX_ALBUM_SONGS
    ): Playlist = withContext(Dispatchers.IO) {
        val cleanName = name.trim().ifBlank { "My Album" }
        var resolvedTracks = tracks
        if (resolvedTracks.isEmpty() && autoPopulateByGenre) {
            val favorites = runCatchingCancellable { getFavoriteTracks().first() }.getOrDefault(emptyList())
            val recent = runCatchingCancellable { getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
            val targetGenre = if (preferredGenre != MusicGenre.ALL) {
                preferredGenre
            } else {
                EchoRecommendationEngine.dominantGenreOf(emptyList(), cleanName)
                    .takeIf { it != MusicGenre.ALL }
                    ?: GenreAlbumCreator.detectPlayedSongsGenre(
                        recentlyPlayed = recent,
                        favorites = favorites
                    )
            }
            val queries = (listOf(cleanName) + GenreAlbumCreator.buildExpansionQueries(targetGenre, recent, favorites))
                .distinct()
                .take(5)
            val catalogCandidates = coroutineScope {
                queries.map { q ->
                    async { runCatchingCancellable { withTimeoutOrNull(3000) { search(q) } }.getOrNull().orEmpty() }
                }.awaitAll().flatten()
            }
            val persisted = runCatchingCancellable { getAllPersistedTracks() }.getOrDefault(emptyList())
            val localAudio = runCatchingCancellable { scanLocalAudioFiles() }.getOrDefault(emptyList())
            val pool = (catalogCandidates + favorites + recent + persisted + localAudio + SampleCatalog.sampleTracks)
                .distinctBy { it.id }
            resolvedTracks = GenreAlbumCreator.buildMaxGenreTracks(
                targetGenre = targetGenre,
                candidatePool = pool,
                seedTracks = recent.take(5),
                favorites = favorites,
                recentlyPlayed = recent,
                maxTracks = maxTracks,
                harmonizeOrder = true
            )
        }

        val raw = EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(
            Playlist(
                id = "album_custom_${System.currentTimeMillis()}",
                name = cleanName,
                description = description.ifBlank { "Album" },
                coverArtUrl = resolvedTracks.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty(),
                ownerName = ownerName,
                tracks = resolvedTracks
            ),
            reorderByFlow = true
        )

        val entity = PlaylistEntity(
            id = raw.id,
            name = raw.name,
            description = raw.description,
            coverArtUrl = raw.coverArtUrl,
            ownerName = raw.ownerName
        )
        database.withTransaction {
            playlistDao.insertPlaylist(entity)
            raw.tracks.forEach { track ->
                addTrackToPlaylistInTx(track, raw.id)
            }
        }
        playlistCache[raw.id] = raw
        raw
    }

    /**
     * Reverse-engineered Spotify Genre Album Creator:
     * Detects the played songs' genre (or uses [targetGenre]), runs parallel multi-query catalog hydration,
     * and creates a saved Album packed with maximum same-genre tracks (up to [maxSongs]).
     */
    suspend fun createGenreAlbum(
        targetGenre: MusicGenre? = null,
        customName: String = "",
        seedTrack: Track? = null,
        maxSongs: Int = GenreAlbumCreator.DEFAULT_MAX_ALBUM_SONGS
    ): GenreAlbumBuildResult = withContext(Dispatchers.IO) {
        val favorites = runCatchingCancellable { getFavoriteTracks().first() }.getOrDefault(emptyList())
        val recent = runCatchingCancellable { getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
        val persisted = runCatchingCancellable { getAllPersistedTracks() }.getOrDefault(emptyList())
        val localAudio = runCatchingCancellable { scanLocalAudioFiles() }.getOrDefault(emptyList())

        val resolvedGenre = targetGenre?.takeIf { it != MusicGenre.ALL }
            ?: GenreAlbumCreator.detectPlayedSongsGenre(
                currentTrack = seedTrack,
                recentlyPlayed = recent,
                favorites = favorites
            )

        val queries = GenreAlbumCreator.buildExpansionQueries(
            targetGenre = resolvedGenre,
            playedTracks = listOfNotNull(seedTrack) + recent,
            favorites = favorites
        ).take(6)

        val onlinePool = coroutineScope {
            queries.map { q ->
                async {
                    runCatchingCancellable { withTimeoutOrNull(3200) { search(q) } }.getOrNull().orEmpty()
                }
            }.awaitAll().flatten()
        }

        val combinedPool = (
            listOfNotNull(seedTrack) +
                onlinePool +
                recent +
                favorites +
                persisted +
                localAudio +
                SampleCatalog.sampleTracks
            ).distinctBy { it.id }

        val result = GenreAlbumCreator.buildMaxGenreAlbum(
            targetGenre = resolvedGenre,
            albumName = customName.ifBlank { "${resolvedGenre.displayName} Edition" },
            candidatePool = combinedPool,
            seedTracks = (listOfNotNull(seedTrack) + recent.take(6)).distinctBy { it.id },
            favorites = favorites,
            recentlyPlayed = recent,
            maxTracks = maxSongs
        )

        val entity = PlaylistEntity(
            id = result.album.id,
            name = result.album.name,
            description = result.album.description,
            coverArtUrl = result.album.coverArtUrl,
            ownerName = result.album.ownerName
        )
        database.withTransaction {
            playlistDao.insertPlaylist(entity)
            result.album.tracks.forEach { tr ->
                addTrackToPlaylistInTx(tr, result.album.id)
            }
        }
        playlistCache[result.album.id] = result.album
        result
    }

    /**
     * Reverse-engineered Spotify PlaylistExtender / SuggestedByGenre:
     * Hydrates any existing album or playlist with maximum additional non-duplicate tracks
     * following the album's or played songs' genre.
     */
    suspend fun extendPlaylistWithMaxGenreSongs(
        playlistId: String,
        targetGenreOverride: MusicGenre? = null,
        maxTotalSongs: Int = GenreAlbumCreator.DEFAULT_MAX_ALBUM_SONGS
    ): Pair<Playlist?, Int> = withContext(Dispatchers.IO) {
        val base = getPlaylistById(playlistId) ?: return@withContext (null to 0)
        val favorites = runCatchingCancellable { getFavoriteTracks().first() }.getOrDefault(emptyList())
        val recent = runCatchingCancellable { getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
        val persisted = runCatchingCancellable { getAllPersistedTracks() }.getOrDefault(emptyList())
        val localAudio = runCatchingCancellable { scanLocalAudioFiles() }.getOrDefault(emptyList())

        val resolvedGenre = targetGenreOverride?.takeIf { it != MusicGenre.ALL }
            ?: GenreAlbumCreator.detectPlayedSongsGenre(
                currentTrack = base.tracks.firstOrNull() ?: recent.firstOrNull(),
                recentlyPlayed = base.tracks + recent,
                favorites = favorites
            )

        val queries = GenreAlbumCreator.buildExpansionQueries(
            targetGenre = resolvedGenre,
            playedTracks = base.tracks + recent,
            favorites = favorites
        ).take(6)

        val onlinePool = coroutineScope {
            queries.map { q ->
                async {
                    runCatchingCancellable { withTimeoutOrNull(3200) { search(q) } }.getOrNull().orEmpty()
                }
            }.awaitAll().flatten()
        }

        val remainingCap = (maxTotalSongs - base.tracks.size).coerceAtLeast(12)
        val existingKeys = base.tracks.mapTo(HashSet()) {
            com.spotify.clone.core.player.SmartRadioQueue.normalizedSongKey(it.title, it.artistName)
        }
        val combinedPool = (onlinePool + recent + favorites + persisted + localAudio + SampleCatalog.sampleTracks)
            .distinctBy { it.id }

        val additionalTracks = GenreAlbumCreator.buildMaxGenreTracks(
            targetGenre = resolvedGenre,
            candidatePool = combinedPool,
            seedTracks = (base.tracks + recent).take(8),
            favorites = favorites,
            recentlyPlayed = recent,
            skipSongKeys = existingKeys,
            maxTracks = remainingCap,
            harmonizeOrder = false
        )

        val combinedTracks = EchoRecommendationEngine.harmonizeTracks(
            (base.tracks + additionalTracks)
                .distinctBy { com.spotify.clone.core.player.SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }
                .take(maxTotalSongs)
        ).first

        val updatedRaw = base.copy(tracks = combinedTracks)
        val updated = if (base.id.startsWith("album_")) {
            EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(updatedRaw, reorderByFlow = false)
        } else {
            updatedRaw
        }

        val isRoomEntity = playlistDao.getPlaylistById(playlistId) != null
        if (playlistId == "pl_liked_songs") {
            if (additionalTracks.isNotEmpty()) {
                database.withTransaction {
                    additionalTracks.forEach { track ->
                        val existing = trackDao.getTrackById(track.id)
                        trackDao.insertTrack(
                            TrackEntity.fromDomainModel(
                                track.copy(isFavorite = true),
                                lastPlayed = existing?.lastPlayedTimestamp ?: 0L
                            )
                        )
                        trackDao.setFavorite(track.id, true)
                    }
                }
                invalidatePlaylistCache(playlistId)
                com.spotify.clone.core.data.backup.BackupRepository.scheduleRollingSnapshot(context)
            }
        } else if (isRoomEntity && updated.tracks.isNotEmpty()) {
            database.withTransaction {
                playlistDao.clearPlaylistTracks(playlistId)
                updated.tracks.forEach { track ->
                    addTrackToPlaylistInTx(track, playlistId)
                }
                if (updated.description.isNotBlank()) {
                    playlistDao.updatePlaylistDetails(playlistId, updated.name, updated.description)
                }
            }
            invalidatePlaylistCache(playlistId)
            com.spotify.clone.core.data.backup.BackupRepository.scheduleRollingSnapshot(context)
        }
        playlistCache[playlistId] = updated
        updated to additionalTracks.size
    }

    /**
     * Hydrates and saves an online or auto-generated album into Library Albums so its songs
     * stay genre-synced and permanently accessible offline/in Library.
     */
    suspend fun saveAlbumToLibrary(album: Playlist): Playlist = withContext(Dispatchers.IO) {
        val hydrated = if (album.tracks.isEmpty()) {
            getPlaylistById(album.id) ?: album
        } else {
            album
        }
        val synced = EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(hydrated, reorderByFlow = false)
        val stableId = "album_custom_saved_${synced.name.lowercase().hashCode().toLong() and 0x7FFFFFFFL}"
        val saved = synced.copy(id = stableId)
        val entity = PlaylistEntity(
            id = saved.id,
            name = saved.name,
            description = saved.description,
            coverArtUrl = saved.coverArtUrl,
            ownerName = saved.ownerName.ifBlank { "Various Artists" }
        )
        database.withTransaction {
            playlistDao.insertPlaylist(entity)
            if (saved.tracks.isNotEmpty()) {
                playlistDao.clearPlaylistTracks(saved.id)
                saved.tracks.forEach { track ->
                    addTrackToPlaylistInTx(track, saved.id)
                }
            }
        }
        playlistCache[saved.id] = saved
        com.spotify.clone.core.data.backup.BackupRepository.scheduleRollingSnapshot(context)
        saved
    }

    suspend fun createPlaylist(name: String, description: String = ""): Playlist = withContext(Dispatchers.IO) {
        val newId = "pl_custom_${System.currentTimeMillis()}"
        val entity = PlaylistEntity(
            id = newId,
            name = name.trim(),
            description = description.trim(),
            coverArtUrl = ""
        )
        playlistDao.insertPlaylist(entity)
        com.spotify.clone.core.data.backup.BackupRepository.scheduleRollingSnapshot(context)
        Playlist(
            id = newId,
            name = entity.name,
            description = entity.description,
            coverArtUrl = "",
            ownerName = "You"
        )
    }

    suspend fun createPlaylistWithTracks(
        name: String,
        description: String = "",
        tracks: List<Track> = emptyList(),
        coverArtUrl: String = ""
    ): Playlist = withContext(Dispatchers.IO) {
        val newId = "pl_custom_${System.currentTimeMillis()}"
        val distinctTracks = tracks.distinctBy { it.id }
        val cover = coverArtUrl.trim().ifBlank {
            distinctTracks.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty()
        }
        val entity = PlaylistEntity(
            id = newId,
            name = name.trim(),
            description = description.trim(),
            coverArtUrl = cover
        )
        database.withTransaction {
            playlistDao.insertPlaylist(entity)
            distinctTracks.forEach { track ->
                addTrackToPlaylistInTx(track, newId)
            }
        }
        com.spotify.clone.core.data.backup.BackupRepository.scheduleRollingSnapshot(context)
        Playlist(
            id = newId,
            name = entity.name,
            description = entity.description,
            coverArtUrl = cover,
            ownerName = "You",
            tracks = distinctTracks
        )
    }

    suspend fun deletePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        database.withTransaction {
            playlistDao.clearPlaylistTracks(playlistId)
            playlistDao.deletePlaylist(playlistId)
        }
        invalidatePlaylistCache(playlistId)
        com.spotify.clone.core.data.backup.BackupRepository.scheduleRollingSnapshot(context)
    }

    private fun hasLocalAudioPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            android.Manifest.permission.READ_MEDIA_AUDIO
        } else {
            android.Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, perm) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    suspend fun scanLocalAudioFiles(forceRefresh: Boolean = false): List<Track> = withContext(Dispatchers.IO) {
        if (!hasLocalAudioPermission()) {
            cachedLocalTracks = null
            lastLocalScanMs = 0L
            return@withContext emptyList()
        }
        localScanMutex.withLock {
            val cached = cachedLocalTracks
            val now = System.currentTimeMillis()
            if (!forceRefresh && cached != null && (now - lastLocalScanMs) < 60_000L) {
                return@withLock cached
            }
            val localTracks = mutableListOf<Track>()
            try {
                val projection = arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.ALBUM_ID
                )
                val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 15000"
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    null,
                    "${MediaStore.Audio.Media.TITLE} ASC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val title = cursor.getString(titleCol) ?: "Unknown Track"
                        val artist = cursor.getString(artistCol) ?: "Unknown Artist"
                        val album = cursor.getString(albumCol) ?: "Unknown Album"
                        val duration = cursor.getLong(durationCol)
                        val albumId = cursor.getLong(albumIdCol)

                        val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        val artUri = resolveLocalAlbumArtUri(contentUri, albumId)

                        localTracks.add(
                            Track(
                                id = "local_$id",
                                title = title,
                                artistName = artist,
                                albumName = album,
                                coverArtUrl = artUri,
                                durationMs = duration,
                                mediaUri = contentUri.toString()
                            )
                        )
                    }
                }
                cachedLocalTracks = localTracks
                lastLocalScanMs = System.currentTimeMillis()
                localTracks
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                cached ?: emptyList()
            }
        }
    }

    private fun resolveLocalAlbumArtUri(contentUri: Uri, albumId: Long): String {
        val legacyUri = if (albumId > 0L) {
            ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId).toString()
        } else {
            ""
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && albumId > 0L) {
            val cacheDir = File(context.cacheDir, "local_album_art").apply { if (!exists()) mkdirs() }
            val cachedFile = File(cacheDir, "album_$albumId.jpg")
            if (cachedFile.exists() && cachedFile.length() > 0L) {
                return Uri.fromFile(cachedFile).toString()
            }
            val loaded = runCatching {
                val bmp = context.contentResolver.loadThumbnail(contentUri, Size(320, 320), null)
                try {
                    FileOutputStream(cachedFile).use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
                    }
                    Uri.fromFile(cachedFile).toString()
                } catch (e: Exception) {
                    cachedFile.delete()
                    throw e
                } finally {
                    bmp.recycle()
                }
            }.getOrNull()
            if (!loaded.isNullOrBlank()) return loaded
        }
        return legacyUri
    }

    fun getEditorialBanners(): List<EditorialBanner> = globalCatalog.getEditorialBanners()

    suspend fun getBestNewSongs(): List<Track> = SongUpgradeEngine.upgradeCatalogFast(globalCatalog.getAppleNewSongs(20))

    suspend fun getNewAlbums(): List<Playlist> = globalCatalog.getAppleNewAlbums(15).map { album ->
        EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(album)
    }.also { albums ->
        albums.forEach { playlistCache[it.id] = it }
    }

    suspend fun getDailyTop100(): List<Track> = SongUpgradeEngine.upgradeCatalogFast(globalCatalog.getDailyTop100(20))

    /**
     * Fetches a fresh daily pool of new releases across global and regional storefronts,
     * tailored to the user's preferred languages and genres, and upgrades metadata immediately.
     */
    private suspend fun collectMatchingLocalArtistTracks(artistName: String, limit: Int): List<Track> {
        val rawTrimmed = artistName.trim()
        val clean = EchoRecommendationEngine.primaryArtistOf(rawTrimmed).ifBlank { rawTrimmed }
        if (clean.isBlank()) return emptyList()

        val onboardingMatch = WorldOnboardingCatalog.findOnboardingArtist(rawTrimmed)
            ?: WorldOnboardingCatalog.findOnboardingArtist(clean)
        val targetNames = buildSet {
            add(clean.lowercase())
            if (rawTrimmed.isNotBlank()) add(rawTrimmed.lowercase())
            onboardingMatch?.name?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let(::add)
        }
        val targetCanon = targetNames.mapNotNullTo(HashSet()) { key ->
            ArtistImageResolver.canonicalKey(key).takeIf { it.isNotBlank() }
        }
        val targetCompact = targetCanon.mapNotNullTo(HashSet()) { key ->
            key.replace(" ", "").takeIf { it.isNotBlank() }
        }

        val persisted = runCatchingCancellable { getAllPersistedTracks() }.getOrDefault(emptyList())
        return (EchoRecommendationEngine.getOnboardedSongTracks() +
            persisted +
            WorldOnboardingCatalog.allOnboardingTracks() +
            SampleCatalog.sampleTracks)
            .filter { track ->
                EchoRecommendationEngine.matchesSelectedArtist(track, targetNames) ||
                    ArtistImageResolver.canonicalKey(EchoRecommendationEngine.primaryArtistOf(track.artistName)) in targetCanon ||
                    ArtistImageResolver.compactKey(EchoRecommendationEngine.primaryArtistOf(track.artistName)) in targetCompact ||
                    WorldOnboardingCatalog.extractArtistTokens(track.artistName).any { token ->
                        ArtistImageResolver.canonicalKey(token) in targetCanon ||
                            ArtistImageResolver.compactKey(token) in targetCompact
                    }
            }
            .filter { !EchoRecommendationEngine.isJunkTitle(it.title) && !EchoRecommendationEngine.isDismissed(it) }
            .distinctBy { com.spotify.clone.core.player.SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }
            .take(limit)
    }

    /**
     * Returns locally available/cached/onboarding tracks for [artistName] immediately without
     * blocking on network calls.
     */
    suspend fun getLocalArtistTracks(artistName: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        collectMatchingLocalArtistTracks(artistName, limit)
    }

    /**
     * Resolves songs authentically by [artistName], merging local/onboarding/Room tracks with
     * network search results and keeping true artist matches ranked first.
     */
    suspend fun getArtistTracks(artistName: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val rawTrimmed = artistName.trim()
        val clean = EchoRecommendationEngine.primaryArtistOf(rawTrimmed).ifBlank { rawTrimmed }
        if (clean.isBlank()) return@withContext emptyList()

        val onboardingMatch = WorldOnboardingCatalog.findOnboardingArtist(rawTrimmed)
            ?: WorldOnboardingCatalog.findOnboardingArtist(clean)
        val searchQuery = onboardingMatch?.name?.takeIf { it.isNotBlank() } ?: clean
        val targetNames = buildSet {
            add(clean.lowercase())
            if (rawTrimmed.isNotBlank()) add(rawTrimmed.lowercase())
            onboardingMatch?.name?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let(::add)
        }
        val targetCanon = targetNames.mapNotNullTo(HashSet()) { key ->
            ArtistImageResolver.canonicalKey(key).takeIf { it.isNotBlank() }
        }
        val targetCompact = targetCanon.mapNotNullTo(HashSet()) { key ->
            key.replace(" ", "").takeIf { it.isNotBlank() }
        }

        val localMatches = collectMatchingLocalArtistTracks(artistName, limit)

        val networkRaw = runCatchingCancellable {
            withTimeoutOrNull(2_800L) { globalCatalog.searchTracks(searchQuery, limit = limit) }
        }.getOrNull().orEmpty()

        val exactNetwork = networkRaw.filter { track ->
            EchoRecommendationEngine.matchesSelectedArtist(track, targetNames) ||
                ArtistImageResolver.canonicalKey(EchoRecommendationEngine.primaryArtistOf(track.artistName)) in targetCanon ||
                ArtistImageResolver.compactKey(EchoRecommendationEngine.primaryArtistOf(track.artistName)) in targetCompact ||
                WorldOnboardingCatalog.extractArtistTokens(track.artistName).any { token ->
                    ArtistImageResolver.canonicalKey(token) in targetCanon ||
                        ArtistImageResolver.compactKey(token) in targetCompact
                }
        }
        val partialNetwork = networkRaw.filter {
            it !in exactNetwork && (
                it.artistName.contains(clean, ignoreCase = true) ||
                    it.title.contains(clean, ignoreCase = true)
                )
        }
        val merged = (exactNetwork + localMatches + partialNetwork + networkRaw)
            .filter { !EchoRecommendationEngine.isJunkTitle(it.title) && !EchoRecommendationEngine.isDismissed(it) }
            .distinctBy { com.spotify.clone.core.player.SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }
            .take(limit)
        SongUpgradeEngine.upgradeCatalogFast(merged)
    }

    /**
     * Fetches songs across all selected [artistNames] concurrently, giving each artist an
     * independent timeout so one slow storefront cannot drop the remaining artists' songs.
     */
    suspend fun getTracksForArtists(
        artistNames: Collection<String>,
        perArtistLimit: Int = 8
    ): List<Track> = withContext(Dispatchers.IO) {
        val distinctNames = artistNames
            .map { EchoRecommendationEngine.primaryArtistOf(it).ifBlank { it.trim() } }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(8)
        if (distinctNames.isEmpty()) return@withContext emptyList()

        coroutineScope {
            val perArtistLists = distinctNames.map { name ->
                async {
                    runCatchingCancellable {
                        getArtistTracks(name, limit = perArtistLimit)
                    }.getOrDefault(emptyList())
                }
            }.awaitAll()

            // Round-robin interleave so every selected artist is represented at the front
            val interleaved = mutableListOf<Track>()
            val maxSize = perArtistLists.maxOfOrNull { it.size } ?: 0
            for (i in 0 until maxSize) {
                for (list in perArtistLists) {
                    list.getOrNull(i)?.let { interleaved.add(it) }
                }
            }
            interleaved.distinctBy {
                com.spotify.clone.core.player.SmartRadioQueue.normalizedSongKey(it.title, it.artistName)
            }
        }
    }

    @JvmOverloads
    suspend fun getDailyNewSongsFeed(
        preferredLanguages: Set<String> = emptySet(),
        preferredGenres: List<MusicGenre> = emptyList(),
        preferredArtists: Set<String> = EchoRecommendationEngine.getOnboardedArtists(),
        preferredMoods: Set<MusicMood> = EchoRecommendationEngine.getOnboardedMoods()
    ): List<Track> = withContext(Dispatchers.IO) {
        coroutineScope {
            val langs = preferredLanguages.filter { it.isNotBlank() }
            val hasLangFilter = langs.isNotEmpty() && langs.none { it.equals("Global", ignoreCase = true) }
            val wantsEnglishOrGlobal = !hasLangFilter || langs.any { it.equals("English", ignoreCase = true) || it.equals("Global", ignoreCase = true) }
            val wantsIndian = !hasLangFilter || langs.any { it in WorldOnboardingCatalog.INDIAN_LANGUAGES }

            val selectedArtistsDef = async {
                getTracksForArtists(preferredArtists, perArtistLimit = 8)
            }
            val appleGlobalDef = async {
                if (wantsEnglishOrGlobal) {
                    runCatchingCancellable {
                        withTimeoutOrNull(2_400L) { globalCatalog.getAppleNewSongs(20) }
                    }.getOrNull().orEmpty()
                } else emptyList()
            }
            val saavnLatestInDef = async {
                if (wantsIndian) {
                    runCatchingCancellable {
                        withTimeoutOrNull(2_400L) { globalCatalog.fetchSaavnTracks("latest indian songs ${CatalogYear.current}", limit = 12) }
                    }.getOrNull().orEmpty()
                } else emptyList()
            }

            val langDefs = langs.filter { !it.equals("Global", ignoreCase = true) }.take(3).map { lang ->
                async {
                    val q = WorldOnboardingCatalog.searchQueriesForLanguage(lang).firstOrNull() ?: "$lang top hits"
                    runCatchingCancellable {
                        withTimeoutOrNull(2_400L) {
                            if (lang in WorldOnboardingCatalog.INDIAN_LANGUAGES) {
                                globalCatalog.fetchSaavnTracks(q, limit = 14)
                            } else {
                                globalCatalog.searchTracks(q, limit = 14)
                            }
                        }
                    }.getOrNull().orEmpty()
                }
            }
            val genreDefs = preferredGenres.filter { it != MusicGenre.ALL }.take(2).map { genre ->
                val q = genre.searchQueries.firstOrNull() ?: "${genre.shortLabel} hits"
                async {
                    runCatchingCancellable {
                        withTimeoutOrNull(2_400L) {
                            if (wantsIndian && genre in setOf(MusicGenre.TOL_TELUGU, MusicGenre.BOLLYWOOD, MusicGenre.MELODIES, MusicGenre.MASS_BEATS, MusicGenre.DEVOTIONAL)) {
                                globalCatalog.fetchSaavnTracks(q, limit = 12)
                            } else {
                                globalCatalog.searchTracks(q, limit = 12)
                            }
                        }
                    }.getOrNull().orEmpty()
                }
            }
            val moodDef = async {
                val mq = preferredMoods.firstOrNull()?.searchTerms?.firstOrNull()
                if (mq != null) {
                    runCatchingCancellable {
                        withTimeoutOrNull(2_400L) { globalCatalog.searchTracks(mq, limit = 10) }
                    }.getOrNull().orEmpty()
                } else emptyList()
            }

            val merged = selectedArtistsDef.await() +
                langDefs.awaitAll().flatten() +
                genreDefs.awaitAll().flatten() +
                moodDef.await() +
                appleGlobalDef.await() +
                saavnLatestInDef.await()
            SongUpgradeEngine.upgradeCatalogFast(
                merged.distinctBy { com.spotify.clone.core.player.SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }
            )
        }
    }

    suspend fun getAllPersistedTracks(): List<Track> = withContext(Dispatchers.IO) {
        trackDao.getAllTracks().map { SongUpgradeEngine.upgradeMetadataFast(it.toDomainModel()) }
    }

    suspend fun persistUpgradedTrack(track: Track) = withContext(Dispatchers.IO) {
        database.withTransaction {
            val existing = trackDao.getTrackById(track.id)
            trackDao.insertTrack(
                TrackEntity.fromDomainModel(
                    track = track.copy(isFavorite = existing?.isFavorite ?: track.isFavorite),
                    lastPlayed = existing?.lastPlayedTimestamp ?: 0L
                )
            )
        }
    }

    suspend fun getJioSaavnCharts(): List<Playlist> = globalCatalog.getJioSaavnCharts()

    suspend fun getJioSaavnTrending(): List<Playlist> = globalCatalog.getJioSaavnTrending()

    companion object {
        private const val MAX_PLAYLIST_CACHE_ENTRIES = 160
        private val playlistCache: MutableMap<String, Playlist> = java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Playlist>(32, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Playlist>?): Boolean =
                    size > MAX_PLAYLIST_CACHE_ENTRIES
            }
        )
        private val localScanMutex = Mutex()
        private val homePlaylistsMutex = Mutex()
        @Volatile private var cachedHomePlaylists: List<Playlist>? = null
        @Volatile private var cachedHomePrefsSignature: String? = null
        @Volatile private var cachedHomeDateKey: String? = null
        @Volatile private var cachedLocalTracks: List<Track>? = null
        @Volatile private var lastLocalScanMs: Long = 0L
        private val _localScanRevision = MutableStateFlow(0L)
        val localScanRevision: StateFlow<Long> = _localScanRevision.asStateFlow()

        fun invalidateDailyCacheIfNewDay(dateKey: String) {
            if (cachedHomeDateKey != dateKey) {
                cachedHomePlaylists = null
                cachedHomePrefsSignature = null
                cachedHomeDateKey = dateKey
            }
        }

        fun forceInvalidateHomeCache() {
            cachedHomePlaylists = null
            cachedHomePrefsSignature = null
        }

        fun clearAllCaches() {
            cachedHomePlaylists = null
            cachedHomePrefsSignature = null
            cachedHomeDateKey = null
            playlistCache.clear()
            cachedLocalTracks = null
            lastLocalScanMs = 0L
        }

        fun registerGeneratedPlaylists(playlists: List<Playlist>) {
            playlists.forEach { playlistCache[it.id] = it }
        }

        fun notifyAudioPermissionGranted() {
            cachedLocalTracks = null
            lastLocalScanMs = 0L
            _localScanRevision.value = System.currentTimeMillis().coerceAtLeast(_localScanRevision.value + 1L)
        }
    }
}
