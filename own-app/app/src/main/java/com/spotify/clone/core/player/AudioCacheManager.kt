package com.spotify.clone.core.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * Streaming audio cache: Media3 SimpleCache, LRU, capped at [MAX_CACHE_SIZE_BYTES]. Keys: see [CacheKeys].
 * Caches incoming HTTP audio frames in 128KB chunks inside a 250MB local LRU cache
 * so subsequent plays and seeking consume zero network bandwidth.
 */
@OptIn(UnstableApi::class)
object AudioCacheManager {
    private const val MAX_CACHE_SIZE_BYTES = 250L * 1024L * 1024L // 250 MB
    private var cacheInstance: SimpleCache? = null

    @Synchronized
    fun getCache(context: Context): SimpleCache {
        if (cacheInstance == null) {
            val appContext = context.applicationContext
            val cacheFolder = File(appContext.cacheDir, "spotify_chunk_cache")
            if (!cacheFolder.exists()) {
                cacheFolder.mkdirs()
            }
            val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_SIZE_BYTES)
            val dbProvider = StandaloneDatabaseProvider(appContext)
            cacheInstance = SimpleCache(cacheFolder, evictor, dbProvider)
        }
        return cacheInstance!!
    }

    fun createCacheDataSourceFactory(
        context: Context,
        upstreamFactory: DefaultHttpDataSource.Factory
    ): DataSource.Factory {
        val appContext = context.applicationContext
        val cache = getCache(appContext)
        // Local file:// and content:// URIs bypass HTTP upstream caching automatically
        val defaultDataSourceFactory = DefaultDataSource.Factory(appContext, upstreamFactory)

        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(defaultDataSourceFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun getCacheSizeBytes(context: Context): Long {
        return try {
            getCache(context.applicationContext).cacheSpace.coerceAtLeast(0L)
        } catch (e: Exception) {
            0L
        }
    }

    fun clearCache(context: Context) {
        try {
            val cache = getCache(context)
            val keys = cache.keys.toList()
            for (key in keys) {
                cache.removeResource(key)
            }
        } catch (e: Exception) {
            android.util.Log.w("AudioCacheManager", "Failed to clear audio cache: ${e.message}")
        }
    }
}

/**
 * One cache entry per song and quality. Saavn stream URLs carry a signed token in the query, so the
 * default key (the whole URL) never repeats. The file name before the query is stable per quality.
 * Set it with `MediaItem.Builder.setCustomCacheKey`; Media3's default key factory then uses it.
 */
object CacheKeys {
    fun forTrack(trackId: String, url: String): String? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val file = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        return if (trackId.isBlank() || file.isBlank()) null else "$trackId|$file"
    }
}
