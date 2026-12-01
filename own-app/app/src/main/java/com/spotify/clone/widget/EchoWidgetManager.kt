package com.spotify.clone.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.widget.RemoteViews
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.transform.CircleCropTransformation
import coil.transform.RoundedCornersTransformation
import com.spotify.clone.R
import com.spotify.clone.core.model.PlaybackState
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Authoritative Widget Manager for ECHO.
 * Coordinates state persistence, asynchronous rounded/circular artwork caching,
 * and RemoteViews generation across all 6 home-screen widgets:
 * Compact (3x1), Expanded (4x2), Strip (4x1), Glass (2x2), Circular (2x2), and Library Hub (4x2).
 */
object EchoWidgetManager {
    private const val TAG = "EchoWidgetManager"
    private const val PREFS_NAME = "echo_widget_state"

    const val ACTION_PLAY_PAUSE   = "com.spotify.clone.widget.ACTION_PLAY_PAUSE"
    const val ACTION_NEXT         = "com.spotify.clone.widget.ACTION_NEXT"
    const val ACTION_PREV         = "com.spotify.clone.widget.ACTION_PREV"
    const val ACTION_OPEN_LIBRARY = "com.spotify.clone.widget.ACTION_OPEN_LIBRARY"

    enum class WidgetKind {
        COMPACT, EXPANDED, STRIP, GLASS, CIRCULAR, LIBRARY
    }

    private class CachedArt(val url: String, val bitmap: Bitmap)

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var updateJob: Job? = null
    @Volatile private var cachedRectArt: CachedArt? = null
    @Volatile private var cachedCircleArt: CachedArt? = null
    @Volatile private var lastPersistedSignature: String? = null

    fun updateAll(context: Context, state: PlaybackState) {
        val appContext = context.applicationContext
        val track = state.currentTrack
        val sig = "${track?.id}|${track?.coverArtUrl}|${state.isPlaying}|${(state.progress * 50).toInt()}"
        if (sig != lastPersistedSignature) {
            lastPersistedSignature = sig
            persistState(appContext, state)
        }

        val appWidgetManager = AppWidgetManager.getInstance(appContext) ?: return
        val activeKinds = providerMapping.mapNotNull { (cls, kind) ->
            val component = ComponentName(appContext, cls)
            val ids = appWidgetManager.getAppWidgetIds(component)
            if (ids.isNotEmpty()) Triple(component, ids, kind) else null
        }
        if (activeKinds.isEmpty()) return

        updateJob?.cancel()
        updateJob = scope.launch {
            val resolvedTrack = track
            val isPlaying = state.isPlaying
            val progress = state.progress

            val artBitmap = loadArtwork(appContext, resolvedTrack?.coverArtUrl, circular = false)
            val needsCircle = activeKinds.any { it.third == WidgetKind.CIRCULAR }
            val circleBitmap = if (needsCircle) {
                loadArtwork(appContext, resolvedTrack?.coverArtUrl, circular = true)
            } else null

            for ((component, _, kind) in activeKinds) {
                val views = buildViewsForKind(
                    context = appContext,
                    kind = kind,
                    track = resolvedTrack,
                    isPlaying = isPlaying,
                    progress = progress,
                    artBitmap = if (kind == WidgetKind.CIRCULAR) circleBitmap else artBitmap
                )
                appWidgetManager.updateAppWidget(component, views)
            }
        }
    }

    fun updateSingleProvider(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        isCompact: Boolean,
        pendingResult: BroadcastReceiver.PendingResult? = null
    ) {
        updateProvider(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetIds = appWidgetIds,
            kind = if (isCompact) WidgetKind.COMPACT else WidgetKind.EXPANDED,
            pendingResult = pendingResult
        )
    }

    fun updateProvider(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        kind: WidgetKind,
        pendingResult: BroadcastReceiver.PendingResult? = null
    ) {
        if (appWidgetIds.isEmpty()) {
            pendingResult?.finish()
            return
        }
        val appContext = context.applicationContext

        scope.launch {
            try {
                val track = getPersistedTrack(appContext)
                val isPlaying = getPersistedIsPlaying(appContext)
                val progress = getPersistedProgress(appContext)
                val artBitmap = loadArtwork(
                    appContext,
                    track?.coverArtUrl,
                    circular = (kind == WidgetKind.CIRCULAR)
                )
                val views = buildViewsForKind(
                    context = appContext,
                    kind = kind,
                    track = track,
                    isPlaying = isPlaying,
                    progress = progress,
                    artBitmap = artBitmap
                )
                for (widgetId in appWidgetIds) {
                    appWidgetManager.updateAppWidget(widgetId, views)
                }
            } finally {
                pendingResult?.finish()
            }
        }
    }

    private fun buildViewsForKind(
        context: Context,
        kind: WidgetKind,
        track: Track?,
        isPlaying: Boolean,
        progress: Float,
        artBitmap: Bitmap?
    ): RemoteViews = when (kind) {
        WidgetKind.COMPACT -> buildCompactRemoteViews(context, track, isPlaying, artBitmap)
        WidgetKind.EXPANDED -> buildExpandedRemoteViews(context, track, isPlaying, progress, artBitmap)
        WidgetKind.STRIP -> buildStripRemoteViews(context, track, isPlaying, artBitmap)
        WidgetKind.GLASS -> buildGlassRemoteViews(context, track, isPlaying, artBitmap)
        WidgetKind.CIRCULAR -> buildCircularRemoteViews(context, track, isPlaying, artBitmap)
        WidgetKind.LIBRARY -> buildLibraryRemoteViews(context, track, isPlaying, artBitmap)
    }

    private fun bindArtwork(views: RemoteViews, viewId: Int, artBitmap: Bitmap?) {
        if (artBitmap != null) {
            views.setImageViewBitmap(viewId, artBitmap)
        } else {
            views.setImageViewResource(viewId, R.drawable.ic_echo_symbol)
        }
    }

    private fun playPauseDrawable(isPlaying: Boolean): Int =
        if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play

    private fun buildCompactRemoteViews(
        context: Context,
        track: Track?,
        isPlaying: Boolean,
        artBitmap: Bitmap?
    ): RemoteViews = RemoteViews(context.packageName, R.layout.widget_compact).apply {
        setTextViewText(R.id.widget_track_title, track?.title ?: "echo")
        setTextViewText(R.id.widget_artist_name, track?.artistName ?: "Feel the sound")
        bindArtwork(this, R.id.widget_album_art, artBitmap)
        setImageViewResource(R.id.widget_btn_play_pause, playPauseDrawable(isPlaying))

        setOnClickPendingIntent(R.id.widget_compact_root, EchoNewWidgetHelper.openAppIntent(context, 300))
        setOnClickPendingIntent(R.id.widget_btn_play_pause, EchoNewWidgetHelper.actionIntent(context, ACTION_PLAY_PAUSE, 101))
        setOnClickPendingIntent(R.id.widget_btn_next, EchoNewWidgetHelper.actionIntent(context, ACTION_NEXT, 102))
        setOnClickPendingIntent(R.id.widget_btn_prev, EchoNewWidgetHelper.actionIntent(context, ACTION_PREV, 103))
    }

    private fun buildExpandedRemoteViews(
        context: Context,
        track: Track?,
        isPlaying: Boolean,
        progress: Float,
        artBitmap: Bitmap?
    ): RemoteViews = RemoteViews(context.packageName, R.layout.widget_expanded).apply {
        setTextViewText(R.id.widget_track_title, track?.title ?: "echo")
        setTextViewText(R.id.widget_artist_name, track?.artistName ?: "Feel the sound")
        setTextViewText(R.id.widget_album_name, track?.albumName?.ifBlank { "Studio Master" } ?: "Studio Master")
        setProgressBar(R.id.widget_progress_bar, 100, (progress * 100f).toInt().coerceIn(0, 100), false)
        bindArtwork(this, R.id.widget_album_art, artBitmap)
        setImageViewResource(R.id.widget_btn_play_pause, playPauseDrawable(isPlaying))

        setOnClickPendingIntent(R.id.widget_expanded_root, EchoNewWidgetHelper.openAppIntent(context, 300))
        setOnClickPendingIntent(R.id.widget_btn_play_pause, EchoNewWidgetHelper.actionIntent(context, ACTION_PLAY_PAUSE, 201))
        setOnClickPendingIntent(R.id.widget_btn_next, EchoNewWidgetHelper.actionIntent(context, ACTION_NEXT, 202))
        setOnClickPendingIntent(R.id.widget_btn_prev, EchoNewWidgetHelper.actionIntent(context, ACTION_PREV, 203))
        setOnClickPendingIntent(R.id.widget_btn_library, EchoNewWidgetHelper.openAppIntent(context, 301, "tab_library"))
    }

    private fun buildStripRemoteViews(
        context: Context,
        track: Track?,
        isPlaying: Boolean,
        artBitmap: Bitmap?
    ): RemoteViews = RemoteViews(context.packageName, R.layout.widget_strip).apply {
        setTextViewText(R.id.widget_strip_title, track?.title ?: "echo")
        setTextViewText(R.id.widget_strip_artist, track?.artistName ?: "Feel the sound")
        bindArtwork(this, R.id.widget_strip_art, artBitmap)
        setImageViewResource(R.id.widget_strip_play_pause, playPauseDrawable(isPlaying))

        setOnClickPendingIntent(R.id.widget_strip_root, EchoNewWidgetHelper.openAppIntent(context, 400))
        setOnClickPendingIntent(R.id.widget_strip_play_pause, EchoNewWidgetHelper.actionIntent(context, ACTION_PLAY_PAUSE, 401))
        setOnClickPendingIntent(R.id.widget_strip_next, EchoNewWidgetHelper.actionIntent(context, ACTION_NEXT, 402))
        setOnClickPendingIntent(R.id.widget_strip_prev, EchoNewWidgetHelper.actionIntent(context, ACTION_PREV, 403))
    }

    private fun buildGlassRemoteViews(
        context: Context,
        track: Track?,
        isPlaying: Boolean,
        artBitmap: Bitmap?
    ): RemoteViews = RemoteViews(context.packageName, R.layout.widget_glass).apply {
        setTextViewText(R.id.widget_glass_title, track?.title ?: "echo")
        setTextViewText(R.id.widget_glass_artist, track?.artistName ?: "Feel the sound")
        bindArtwork(this, R.id.widget_glass_art, artBitmap)
        setImageViewResource(R.id.widget_glass_play_pause, playPauseDrawable(isPlaying))

        setOnClickPendingIntent(R.id.widget_glass_root, EchoNewWidgetHelper.openAppIntent(context, 500))
        setOnClickPendingIntent(R.id.widget_glass_play_pause, EchoNewWidgetHelper.actionIntent(context, ACTION_PLAY_PAUSE, 501))
        setOnClickPendingIntent(R.id.widget_glass_next, EchoNewWidgetHelper.actionIntent(context, ACTION_NEXT, 502))
        setOnClickPendingIntent(R.id.widget_glass_prev, EchoNewWidgetHelper.actionIntent(context, ACTION_PREV, 503))
    }

    private fun buildCircularRemoteViews(
        context: Context,
        track: Track?,
        isPlaying: Boolean,
        artBitmap: Bitmap?
    ): RemoteViews = RemoteViews(context.packageName, R.layout.widget_circular).apply {
        setTextViewText(R.id.widget_circular_title, track?.title ?: "echo")
        bindArtwork(this, R.id.widget_circular_art, artBitmap)
        setImageViewResource(R.id.widget_circular_play_pause, playPauseDrawable(isPlaying))

        setOnClickPendingIntent(R.id.widget_circular_root, EchoNewWidgetHelper.openAppIntent(context, 600))
        setOnClickPendingIntent(R.id.widget_circular_play_pause, EchoNewWidgetHelper.actionIntent(context, ACTION_PLAY_PAUSE, 601))
    }

    private fun buildLibraryRemoteViews(
        context: Context,
        track: Track?,
        isPlaying: Boolean,
        artBitmap: Bitmap?
    ): RemoteViews = RemoteViews(context.packageName, R.layout.widget_library).apply {
        setTextViewText(R.id.widget_library_title, track?.title ?: "echo")
        setTextViewText(R.id.widget_library_artist, track?.artistName ?: "Feel the sound")
        bindArtwork(this, R.id.widget_library_art, artBitmap)
        setImageViewResource(R.id.widget_library_play_pause, playPauseDrawable(isPlaying))

        setOnClickPendingIntent(R.id.widget_library_root, EchoNewWidgetHelper.openAppIntent(context, 700))
        setOnClickPendingIntent(R.id.widget_library_play_pause, EchoNewWidgetHelper.actionIntent(context, ACTION_PLAY_PAUSE, 701))
        setOnClickPendingIntent(R.id.widget_library_next, EchoNewWidgetHelper.actionIntent(context, ACTION_NEXT, 702))
        setOnClickPendingIntent(R.id.widget_library_prev, EchoNewWidgetHelper.actionIntent(context, ACTION_PREV, 703))
        setOnClickPendingIntent(R.id.widget_shortcut_home, EchoNewWidgetHelper.openAppIntent(context, 704, "tab_home"))
        setOnClickPendingIntent(R.id.widget_shortcut_search, EchoNewWidgetHelper.openAppIntent(context, 705, "tab_search"))
        setOnClickPendingIntent(R.id.widget_shortcut_library, EchoNewWidgetHelper.openAppIntent(context, 706, "tab_library"))
    }

    private suspend fun loadArtwork(
        context: Context,
        url: String?,
        circular: Boolean
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isNullOrBlank()) return@withContext null
        val cached = if (circular) cachedCircleArt else cachedRectArt
        if (cached != null && cached.url == url && !cached.bitmap.isRecycled) {
            return@withContext cached.bitmap
        }
        try {
            val transformation = if (circular) CircleCropTransformation() else RoundedCornersTransformation(24f)
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(300, 300)
                .allowHardware(false)
                .transformations(transformation)
                .build()
            val result = context.imageLoader.execute(request)
            if (result is SuccessResult) {
                val bmp = result.drawable.toBitmap()
                val entry = CachedArt(url, bmp)
                if (circular) {
                    cachedCircleArt = entry
                } else {
                    cachedRectArt = entry
                }
                return@withContext bmp
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load artwork for widget: ${e.message}")
        }
        null
    }

    private fun persistState(context: Context, state: PlaybackState) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val track = state.currentTrack
        prefs.edit().apply {
            if (track != null) {
                putString("track_id", track.id)
                putString("track_title", track.title)
                putString("artist_name", track.artistName)
                putString("album_name", track.albumName)
                putString("cover_art_url", track.coverArtUrl)
                putLong("duration_ms", track.durationMs)
            } else {
                remove("track_id")
                remove("track_title")
                remove("artist_name")
                remove("album_name")
                remove("cover_art_url")
                remove("duration_ms")
            }
            putBoolean("is_playing", state.isPlaying)
            putFloat("progress", state.progress)
            apply()
        }
    }

    fun getPersistedTrack(context: Context): Track? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val id = prefs.getString("track_id", null) ?: return null
        return Track(
            id = id,
            title = prefs.getString("track_title", "echo") ?: "echo",
            artistName = prefs.getString("artist_name", "Feel the sound") ?: "Feel the sound",
            albumName = prefs.getString("album_name", "Studio Master") ?: "Studio Master",
            coverArtUrl = prefs.getString("cover_art_url", "") ?: "",
            durationMs = prefs.getLong("duration_ms", 210000L),
            mediaUri = ""
        )
    }

    private fun getPersistedIsPlaying(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean("is_playing", false)

    private fun getPersistedProgress(context: Context): Float =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getFloat("progress", 0f)

    private val providerMapping: List<Pair<Class<out AppWidgetProvider>, WidgetKind>> = listOf(
        EchoCompactWidgetProvider::class.java to WidgetKind.COMPACT,
        EchoExpandedWidgetProvider::class.java to WidgetKind.EXPANDED,
        EchoStripWidgetProvider::class.java to WidgetKind.STRIP,
        EchoGlassWidgetProvider::class.java to WidgetKind.GLASS,
        EchoCircularWidgetProvider::class.java to WidgetKind.CIRCULAR,
        EchoLibraryWidgetProvider::class.java to WidgetKind.LIBRARY,
    )
}
