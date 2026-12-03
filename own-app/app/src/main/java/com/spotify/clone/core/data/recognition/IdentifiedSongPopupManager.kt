package com.spotify.clone.core.data.recognition

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil.imageLoader
import coil.request.ImageRequest
import coil.transform.RoundedCornersTransformation
import com.spotify.clone.MainActivity
import com.spotify.clone.R
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.notifications.EchoNotificationManager
import com.spotify.clone.core.player.MusicController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger

data class IdentifiedSongPopupEvent(
    val track: Track,
    val confidence: Float,
    val sourceLabel: String,
    val isPlayableStreamReady: Boolean,
    val shownAtMs: Long = System.currentTimeMillis()
)

/**
 * Manages instant song identification popups:
 * 1. **In-app floating banner** (`inAppPopup` StateFlow observed by `AppNavHost`), visible on any
 *    screen inside Echo as soon as a match arrives.
 * 2. **Cross-app system overlay** (`TYPE_APPLICATION_OVERLAY` via `WindowManager`) when Echo is
 *    backgrounded or the user is inside another app (YouTube, Reels, TikTok, etc.) and
 *    `SYSTEM_ALERT_WINDOW` permission is granted.
 */
object IdentifiedSongPopupManager {

    private const val PREFS_NAME = "echo_recognition_popup_prefs"
    private const val KEY_POPUP_OVER_APPS = "popup_over_apps_enabled"
    private const val AUTO_DISMISS_MS = 8_500L
    private val OVERLAY_SHOW_TOKEN = Any()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val startedActivities = AtomicInteger(0)

    private val _isAppInForeground = MutableStateFlow(true)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    private val _inAppPopup = MutableStateFlow<IdentifiedSongPopupEvent?>(null)
    val inAppPopup: StateFlow<IdentifiedSongPopupEvent?> = _inAppPopup.asStateFlow()

    private val stateLock = Any()
    private var dismissJob: Job? = null
    private var activeOverlayView: WeakReference<View>? = null
    private var activeWindowManager: WindowManager? = null

    fun onActivityStarted() {
        val count = startedActivities.incrementAndGet()
        _isAppInForeground.value = count > 0
        if (count > 0) {
            mainHandler.removeCallbacksAndMessages(OVERLAY_SHOW_TOKEN)
            removeSystemOverlay()
        }
    }

    fun onActivityStopped() {
        val count = startedActivities.decrementAndGet().coerceAtLeast(0)
        startedActivities.set(count)
        _isAppInForeground.value = count > 0
    }

    fun canDrawOverlays(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    }

    fun isPopupOverAppsEnabled(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_POPUP_OVER_APPS, true)
    }

    fun setPopupOverAppsEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_POPUP_OVER_APPS, enabled)
            .apply()
    }

    fun buildOverlayPermissionIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun show(
        context: Context,
        track: Track,
        confidence: Float,
        sourceLabel: String,
        isPlayableStreamReady: Boolean
    ) {
        val appContext = context.applicationContext
        val event = IdentifiedSongPopupEvent(
            track = track,
            confidence = confidence,
            sourceLabel = sourceLabel,
            isPlayableStreamReady = isPlayableStreamReady
        )

        _inAppPopup.value = event

        synchronized(stateLock) {
            dismissJob?.cancel()
            dismissJob = scope.launch {
                delay(AUTO_DISMISS_MS)
                dismiss()
            }
        }

        val shouldShowSystemOverlay = !_isAppInForeground.value &&
            isPopupOverAppsEnabled(appContext) &&
            canDrawOverlays(appContext)

        if (shouldShowSystemOverlay) {
            mainHandler.postAtTime(
                { showSystemOverlay(appContext, event) },
                OVERLAY_SHOW_TOKEN,
                android.os.SystemClock.uptimeMillis()
            )
        }
    }

    fun updateMatchedStream(
        context: Context,
        track: Track,
        isPlayableStreamReady: Boolean
    ) {
        val current = _inAppPopup.value ?: return
        if (current.track.id != track.id) return
        val updated = current.copy(track = track, isPlayableStreamReady = isPlayableStreamReady)
        _inAppPopup.value = updated
        if (!_isAppInForeground.value) {
            val appContext = context.applicationContext
            mainHandler.post {
                if (!_isAppInForeground.value && activeOverlayView?.get() != null) {
                    showSystemOverlay(appContext, updated)
                }
            }
        }
    }

    fun dismiss() {
        synchronized(stateLock) {
            dismissJob?.cancel()
            dismissJob = null
        }
        _inAppPopup.value = null
        mainHandler.removeCallbacksAndMessages(OVERLAY_SHOW_TOKEN)
        mainHandler.post { removeSystemOverlay() }
    }

    private fun showSystemOverlay(appContext: Context, event: IdentifiedSongPopupEvent) {
        if (_isAppInForeground.value || !canDrawOverlays(appContext)) return
        val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        removeSystemOverlay()

        val density = appContext.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val card = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(Color.parseColor("#F2141418"))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            elevation = dp(10).toFloat()
        }

        val artwork = ImageView(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                marginEnd = dp(12)
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.mipmap.ic_launcher_round)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#2A2A32"))
            }
            clipToOutline = true
        }
        card.addView(artwork)

        if (event.track.coverArtUrl.isNotBlank()) {
            val req = ImageRequest.Builder(appContext)
                .data(event.track.coverArtUrl)
                .size(dp(48), dp(48))
                .transformations(RoundedCornersTransformation(dp(12).toFloat()))
                .target(artwork)
                .build()
            appContext.imageLoader.enqueue(req)
        }

        val textCol = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }

        val eyebrow = TextView(appContext).apply {
            text = "ECHO IDENTIFIED · ${(event.confidence * 100).toInt()}%"
            setTextColor(Color.parseColor("#A8B3CF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val titleView = TextView(appContext).apply {
            text = event.track.title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val artistView = TextView(appContext).apply {
            text = event.track.artistName.ifBlank { "Unknown Artist" }
            setTextColor(Color.parseColor("#C7C7CC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        textCol.addView(eyebrow)
        textCol.addView(titleView)
        textCol.addView(artistView)
        card.addView(textCol)

        val playBtn = TextView(appContext).apply {
            text = "Play"
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(Color.WHITE)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                MusicController.getInstance(appContext).playTrack(event.track)
                val openIntent = Intent(appContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EchoNotificationManager.EXTRA_DEEP_LINK, "now_playing")
                }
                runCatching { appContext.startActivity(openIntent) }
                dismiss()
            }
        }
        card.addView(playBtn)

        val closeBtn = TextView(appContext).apply {
            text = "✕"
            setTextColor(Color.parseColor("#AEAEB2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { dismiss() }
        }
        card.addView(closeBtn)

        card.setOnClickListener {
            val openIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EchoNotificationManager.EXTRA_DEEP_LINK, "recognition")
            }
            runCatching { appContext.startActivity(openIntent) }
            dismiss()
        }

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val screenWidth = appContext.resources.displayMetrics.widthPixels
        val params = WindowManager.LayoutParams(
            (screenWidth - dp(24)).coerceAtLeast(dp(260)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(44)
        }

        runCatching {
            wm.addView(card, params)
            activeWindowManager = wm
            activeOverlayView = WeakReference(card)
        }
    }

    private fun removeSystemOverlay() {
        val view = activeOverlayView?.get()
        val wm = activeWindowManager
        activeOverlayView = null
        activeWindowManager = null
        if (view != null && wm != null) {
            runCatching { wm.removeViewImmediate(view) }
        }
    }
}
