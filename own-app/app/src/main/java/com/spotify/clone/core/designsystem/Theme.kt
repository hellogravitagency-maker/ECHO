@file:Suppress("DEPRECATION")

package com.spotify.clone.core.designsystem

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat

val LocalIsDarkTheme = staticCompositionLocalOf { false }

/** Dynamic-Type style cap (was 1.3). */
const val MAX_FONT_SCALE = 1.5f
/** Tab bar labels and mini-player text cap (spec 3.2). */
const val CHROME_MAX_FONT_SCALE = 1.2f

// ---- Legacy resolvers (neutral surfaces now; same signatures) ----
@Deprecated("Use Echo.colors.bg")
fun AppThemeOption.resolvedBackground(isDark: Boolean): Color =
    if (isDark) darkBackgroundColor else lightBackgroundColor

@Deprecated("Use Echo.colors.surface")
fun AppThemeOption.resolvedSurface(isDark: Boolean): Color =
    if (isDark) darkSurfaceColor else lightSurfaceColor

@Deprecated("Use Echo.colors.surfaceContainer")
fun AppThemeOption.resolvedCard(isDark: Boolean): Color =
    if (isDark) tokens.surfaceContainerDark else tokens.surfaceContainerLight

@Deprecated("Use Echo.colors.surfaceHigh")
fun AppThemeOption.resolvedElevated(isDark: Boolean): Color =
    if (isDark) tokens.surfaceHighDark else tokens.surfaceHighLight

@Deprecated("Use Echo.colors.separator")
fun AppThemeOption.resolvedBorder(isDark: Boolean): Color =
    if (isDark) tokens.outlineVariantDark else tokens.outlineVariantLight

/** Resolves the accent spec from user settings (preset, custom colour, or Material You primary). */
@Composable
private fun rememberAccentSpec(
    accentId: String,
    customAccent: Color?,
    useDynamic: Boolean,
): EchoAccentSpec {
    val context = LocalContext.current
    return remember(accentId, customAccent, useDynamic) {
        when {
            useDynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                val l = dynamicLightColorScheme(context)
                val d = dynamicDarkColorScheme(context)
                EchoAccentSpec(l.primary, d.primary, l.onPrimary, d.onPrimary)
            }
            customAccent != null -> echoCustomAccentSpec(customAccent)
            else -> (EchoAccent.fromId(accentId) ?: EchoAccent.Default).spec
        }
    }
}

@Composable
fun EchoTheme(content: @Composable () -> Unit) {
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val isReducedMotion by ThemeManager.reducedMotion.collectAsState()
    val isDynamicColor by ThemeManager.dynamicColorEnabled.collectAsState()
    val accentId by ThemeManager.accentId.collectAsState()
    val customAccent by ThemeManager.customAccentColor.collectAsState()
    val reduceTransparency by ThemeManager.reduceTransparency.collectAsState()
    val hapticsEnabled by ThemeManager.hapticsEnabled.collectAsState()
    val boldFontEnabled by ThemeManager.boldFontEnabled.collectAsState()
    val useAppFont by ThemeManager.useAppFont.collectAsState()
    val legacyTheme by ThemeManager.currentTheme.collectAsState()

    val accentSpec = rememberAccentSpec(accentId, customAccent, isDynamicColor)
    val target = remember(isDarkMode, accentSpec) { echoColorsFor(isDarkMode, accentSpec) }
    val colors = rememberAnimatedEchoColors(target, isReducedMotion)
    val colorScheme = remember(colors) { colors.toMaterialColorScheme() }
    val type = remember(useAppFont, boldFontEnabled) { echoTypeFor(useAppFont, boldFontEnabled) }
    val typography = remember(useAppFont, boldFontEnabled) { echoTypographyFor(useAppFont, boldFontEnabled) }

    val view = LocalView.current
    if (!view.isInEditMode) {
        LaunchedEffect(isDarkMode) {
            updateSystemBarsAppearance(view = view, lightBars = !isDarkMode, updateEdgeToEdge = true)
            view.post {
                updateSystemBarsAppearance(view = view, lightBars = !isDarkMode, updateEdgeToEdge = true)
            }
        }
        DisposableEffect(view, isDarkMode) {
            val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
                if (hasFocus) {
                    view.post {
                        updateSystemBarsAppearance(view = view, lightBars = !isDarkMode, updateEdgeToEdge = true)
                    }
                    view.postDelayed({
                        updateSystemBarsAppearance(view = view, lightBars = !isDarkMode, updateEdgeToEdge = false)
                    }, 220L)
                }
            }
            view.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
            onDispose {
                view.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
            }
        }
    }

    val currentDensity = LocalDensity.current
    val cappedDensity = Density(
        density = currentDensity.density,
        fontScale = currentDensity.fontScale.coerceAtMost(MAX_FONT_SCALE),
    )

    CompositionLocalProvider(
        LocalEchoColors provides colors,
        LocalEchoType provides type,
        LocalAppTheme provides legacyTheme,
        LocalIsDarkTheme provides isDarkMode,
        LocalReducedMotion provides isReducedMotion,
        LocalLiquidGlassEnabled provides !reduceTransparency,
        LocalEchoReduceTransparency provides reduceTransparency,
        LocalEchoHapticsEnabled provides hapticsEnabled,
        LocalDensity provides cappedDensity,
        LocalMinimumInteractiveComponentSize provides EchoSpacing.minHitArea,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = EchoExpressiveShapes,
            typography = typography,
            content = content
        )
    }
}

/**
 * Now Playing is always dark, tinted from the artwork. Wrap the Now Playing tree in this;
 * `Echo.colors`, `MaterialTheme.colorScheme` and `LocalIsDarkTheme` are all dark inside.
 * [artTint] = dominant artwork colour (null = neutral dark). The caller should also force light
 * status-bar icons while it is expanded.
 */
@Composable
fun EchoImmersiveTheme(artTint: Color?, content: @Composable () -> Unit) {
    val accentId by ThemeManager.accentId.collectAsState()
    val customAccent by ThemeManager.customAccentColor.collectAsState()
    val spec = remember(accentId, customAccent) {
        customAccent?.let { echoCustomAccentSpec(it) } ?: (EchoAccent.fromId(accentId) ?: EchoAccent.Default).spec
    }
    val colors = remember(artTint, spec) { echoImmersiveColors(artTint, spec) }
    val scheme = remember(colors) { colors.toMaterialColorScheme() }
    CompositionLocalProvider(
        LocalEchoColors provides colors,
        LocalIsDarkTheme provides true,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = MaterialTheme.shapes,
            typography = MaterialTheme.typography,
            content = content,
        )
    }
}

/** Caps text scaling at [CHROME_MAX_FONT_SCALE] for the tab bar and mini-player. */
@Composable
fun EchoChromeFontScale(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    val capped = remember(d.density, d.fontScale) {
        Density(d.density, d.fontScale.coerceAtMost(CHROME_MAX_FONT_SCALE))
    }
    CompositionLocalProvider(LocalDensity provides capped, content = content)
}

@Deprecated("Brand leak; use EchoTheme", ReplaceWith("EchoTheme(content)"))
@Composable
fun SpotifyTheme(content: @Composable () -> Unit) {
    EchoTheme(content = content)
}

internal fun updateSystemBarsAppearance(
    view: View,
    lightBars: Boolean,
    updateEdgeToEdge: Boolean = false
) {
    val activity = view.context.findActivity() ?: return
    if (updateEdgeToEdge && activity is ComponentActivity) {
        if (lightBars) {
            activity.enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT
                ),
                navigationBarStyle = SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT
                )
            )
        } else {
            activity.enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            )
        }
    }
    val insetsController = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
    insetsController.isAppearanceLightStatusBars = lightBars
    insetsController.isAppearanceLightNavigationBars = lightBars
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val appearance = if (lightBars) {
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        } else {
            0
        }
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        activity.window.insetsController?.setSystemBarsAppearance(appearance, mask)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
