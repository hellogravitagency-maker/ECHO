package com.spotify.clone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.designsystem.EchoTheme
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.updateSystemBarsAppearance
import com.spotify.clone.core.player.dsp.DspPreferences
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.ui.navigation.AppNavHost
import com.spotify.clone.ui.player.PlayerChromePreferences
import com.spotify.clone.ui.splash.EchoSplashOverlay
import java.util.Locale

class MainActivity : ComponentActivity() {

    private var pendingIntent by mutableStateOf<Intent?>(null)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioPermGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            results[Manifest.permission.READ_MEDIA_AUDIO] == true
        } else {
            results[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        }
        if (audioPermGranted) {
            AudioRepository.notifyAudioPermissionGranted()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        splashScreen.setOnExitAnimationListener { splashProvider ->
            runCatching {
                splashProvider.view.animate()
                    .alpha(0f)
                    .setDuration(140L)
                    .withEndAction {
                        splashProvider.remove()
                        updateSystemBarsAppearance(window.decorView, lightBars = !ThemeManager.isDarkMode.value)
                    }
                    .start()
                runCatching { splashProvider.iconView }.getOrNull()?.animate()
                    ?.scaleX(1.06f)
                    ?.scaleY(1.06f)
                    ?.alpha(0f)
                    ?.setDuration(140L)
                    ?.start()
            }.onFailure {
                runCatching { splashProvider.remove() }
                updateSystemBarsAppearance(window.decorView, lightBars = !ThemeManager.isDarkMode.value)
            }
        }

        ThemeManager.init(this)
        SettingsManager.init(this)
        UserProfileManager.init(this)
        DspPreferences.init(this)
        PlayerChromePreferences.init(this)
        com.spotify.clone.core.data.PinnedLibraryStore.init(this)
        com.spotify.clone.ui.home.HomeViewModel.prewarm(application)
        applySavedLocaleIfNeeded()
        if (savedInstanceState == null) {
            pendingIntent = intent
        }
        val initialDark = ThemeManager.isDarkMode.value
        enableEdgeToEdge(
            statusBarStyle = if (initialDark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT
                )
            },
            navigationBarStyle = if (initialDark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT
                )
            }
        )
        updateSystemBarsAppearance(window.decorView, lightBars = !initialDark)

        val hasDeepLink = intent?.data != null ||
            intent?.hasExtra("nav_tab") == true ||
            intent?.hasExtra("echo_deep_link") == true ||
            intent?.action == "android.media.action.MEDIA_PLAY_FROM_SEARCH"

        setContent {
            EchoTheme {
                var showSplash by rememberSaveable { mutableStateOf(!hasDeepLink) }
                var splashPlaybackDone by rememberSaveable { mutableStateOf(hasDeepLink) }
                var mountAppContent by rememberSaveable { mutableStateOf(hasDeepLink || !showSplash) }
                var permissionsRequested by rememberSaveable { mutableStateOf(false) }

                LaunchedEffect(splashPlaybackDone) {
                    if (splashPlaybackDone && showSplash) {
                        mountAppContent = true
                        kotlinx.coroutines.delay(60L)
                        showSplash = false
                    }
                }

                val view = LocalView.current
                val isDark by ThemeManager.isDarkMode.collectAsState()
                LaunchedEffect(showSplash, isDark) {
                    updateSystemBarsAppearance(view, lightBars = !isDark, updateEdgeToEdge = true)
                    if (!showSplash && !permissionsRequested) {
                        permissionsRequested = true
                        requestAppPermissions()
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    if (mountAppContent) {
                        AppNavHost(
                            pendingIntent = pendingIntent,
                            onIntentHandled = { pendingIntent = null }
                        )
                    }

                    EchoSplashOverlay(
                        visible = showSplash,
                        fastDismiss = hasDeepLink,
                        onFinished = {
                            splashPlaybackDone = true
                        }
                    )
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            val lightBars = !ThemeManager.isDarkMode.value
            updateSystemBarsAppearance(window.decorView, lightBars = lightBars, updateEdgeToEdge = true)
            // Material3 ModalBottomSheet dialog teardown can reset system bar flags right after focus returns.
            window.decorView.post {
                updateSystemBarsAppearance(window.decorView, lightBars = !ThemeManager.isDarkMode.value, updateEdgeToEdge = true)
            }
            window.decorView.postDelayed({
                updateSystemBarsAppearance(window.decorView, lightBars = !ThemeManager.isDarkMode.value)
            }, 220L)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingIntent = intent
    }

    private fun applySavedLocaleIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        val tag = getSharedPreferences("echo_locale_prefs", MODE_PRIVATE)
            .getString("app_locale_tag", null)
            ?.takeIf { it.isNotBlank() } ?: return
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = resources.configuration
        config.setLocale(locale)
        @Suppress("DEPRECATION")
        resources.updateConfiguration(config, resources.displayMetrics)
    }

    private fun requestAppPermissions() {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        if (permissions.isNotEmpty()) {
            permissionLauncher.launch(permissions.toTypedArray())
        }
    }
}
