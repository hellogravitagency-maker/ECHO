package com.spotify.clone

import android.app.Activity
import android.app.Application
import android.os.Bundle
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.spotify.clone.core.data.recognition.IdentifiedSongPopupManager
import com.spotify.clone.core.database.AppDatabase
import com.spotify.clone.core.lyrics.LyricsRepository
import com.spotify.clone.core.notifications.EchoNotificationChannels
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.core.signals.SignalStoreProvider
import com.spotify.clone.core.telemetry.EchoTelemetryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

class SpotifyCloneApp : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        // Heal MainActivity component if a prior version disabled it while changing launcher icons.
        runCatching {
            val mainComp = android.content.ComponentName(packageName, "com.spotify.clone.MainActivity")
            if (packageManager.getComponentEnabledSetting(mainComp) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                packageManager.setComponentEnabledSetting(
                    mainComp,
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP
                )
            }
        }
        // Register all notification channels (idempotent, O+)
        EchoNotificationChannels.registerAll(this)
        SettingsManager.init(this)
        LyricsRepository.init(applicationContext)
        val telemetry = EchoTelemetryManager.getInstance(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                IdentifiedSongPopupManager.onActivityStarted()
                telemetry.onAppForegrounded()
            }
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {
                IdentifiedSongPopupManager.onActivityStopped()
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        // Open the signal DB off Main so the first play event does not pay for it, and backfill legacy history once.
        CoroutineScope(Dispatchers.IO).launch {
            val restored = runCatching {
                com.spotify.clone.core.data.backup.BackupRepository(this@SpotifyCloneApp)
                    .restoreRollingSnapshotIfEmpty()
            }.getOrDefault(false)
            if (restored) {
                com.spotify.clone.core.profile.UserProfileManager.reload(this@SpotifyCloneApp)
                com.spotify.clone.core.data.PinnedLibraryStore.reload(this@SpotifyCloneApp)
                runCatching {
                    com.spotify.clone.core.recommendation.EchoRecommendationEngine.reloadSignalsFromPrefs(this@SpotifyCloneApp)
                }
            }
            SignalStoreProvider.get(this@SpotifyCloneApp)
            telemetry.backfillLocalHistoryIfNeeded(AppDatabase.getDatabase(this@SpotifyCloneApp))
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .strongReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "echo_image_cache"))
                    .maxSizeBytes(100L * 1024L * 1024L) // 100 MB disk cache
                    .build()
            }
            .crossfade(true)
            .respectCacheHeaders(false)
            .build()
    }

    companion object {
        /** Legacy constant kept for AudioPlaybackCaptureService compatibility. */
        const val PLAYBACK_CHANNEL_ID = EchoNotificationChannels.CHANNEL_PLAYBACK
    }
}
