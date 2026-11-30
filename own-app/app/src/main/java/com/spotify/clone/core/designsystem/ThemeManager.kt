@file:Suppress("DEPRECATION")

package com.spotify.clone.core.designsystem

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Legacy accent presets. The app now has five accents ([EchoAccent]) plus custom.
 * [selectAccentPreset] maps these onto the new presets; [color] is kept for old call sites only.
 */
@Deprecated("Use EchoAccent")
enum class AccentPreset(val id: String, val label: String, val color: Color, val accent: EchoAccent) {
    VIOLET("violet", "Violet", EchoAccent.Indigo.spec.light, EchoAccent.Indigo),
    CORAL("coral", "Coral", EchoAccent.Rose.spec.light, EchoAccent.Rose),
    EMERALD("emerald", "Emerald", EchoAccent.Teal.spec.light, EchoAccent.Teal),
    AMBER("amber", "Amber", EchoAccent.Amber.spec.light, EchoAccent.Amber),
    CYAN("cyan", "Cyan", EchoAccent.Teal.spec.light, EchoAccent.Teal),
    ROSE("rose", "Rose", EchoAccent.Rose.spec.light, EchoAccent.Rose)
}

/** Neutral token ladder tinted only by the accent (no tinted surfaces any more). */
private fun neutralTokens(accent: EchoAccentSpec): ExpressiveSurfaceTokens {
    val P = EchoPalette
    return ExpressiveSurfaceTokens(
        primaryContainerLight = lerp(P.LightBg, accent.light, 0.14f),
        onPrimaryContainerLight = accent.light,
        secondaryLight = P.LightTextSecondary,
        secondaryContainerLight = P.LightHigh,
        onSecondaryContainerLight = P.LightTextPrimary,
        tertiaryLight = accent.light,
        tertiaryContainerLight = lerp(P.LightBg, accent.light, 0.14f),
        onTertiaryContainerLight = accent.light,
        surfaceLowestLight = P.LightLowest,
        surfaceLowLight = P.LightLow,
        surfaceContainerLight = P.LightContainer,
        surfaceHighLight = P.LightHigh,
        surfaceHighestLight = P.LightHighest,
        outlineVariantLight = EchoLightBorder,

        primaryContainerDark = lerp(P.DarkBg, accent.dark, 0.22f),
        onPrimaryContainerDark = accent.dark,
        secondaryDark = P.DarkTextSecondary,
        secondaryContainerDark = P.DarkHigh,
        onSecondaryContainerDark = P.DarkTextPrimary,
        tertiaryDark = accent.dark,
        tertiaryContainerDark = lerp(P.DarkBg, accent.dark, 0.22f),
        onTertiaryContainerDark = accent.dark,
        surfaceLowestDark = P.DarkLowest,
        surfaceLowDark = P.DarkLow,
        surfaceContainerDark = P.DarkContainer,
        surfaceHighDark = P.DarkHigh,
        surfaceHighestDark = P.DarkHighest,
        outlineVariantDark = EchoDarkBorder,
    )
}

/**
 * Legacy "theme" choices. The tinted themes are gone: every entry now has the same neutral
 * surfaces and differs only by accent ([accent]). Kept so unmigrated screens compile; the
 * settings/onboarding pickers (WP10/WP11) move to [EchoAccent].
 */
@Deprecated("Tinted themes were removed. Use EchoAccent / ThemeManager.accentId")
enum class AppThemeOption(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val accent: EchoAccent,
    val primaryColor: Color,
    val primaryColorDark: Color,
    val primaryPressed: Color,
    val darkBackgroundColor: Color,
    val darkSurfaceColor: Color,
    val darkCardColor: Color,
    val lightBackgroundColor: Color,
    val lightSurfaceColor: Color,
    val lightCardColor: Color,
    val gradientStart: Color,
    val gradientEnd: Color,
    val tokens: ExpressiveSurfaceTokens
) {
    PASTEL_PRISM("pastel_prism", "Echo Indigo", "The default accent", EchoAccent.Indigo, EchoAccent.Indigo.spec, Color(0xFFFF6B9D), Color(0xFF2DD4BF)),
    ELECTRIC_CORAL("electric_coral", "Rose", "A warm rose accent", EchoAccent.Rose, EchoAccent.Rose.spec, Color(0xFFFF5A7A), Color(0xFFFF9F68)),
    AURORA_TEAL("aurora_teal", "Teal", "A calm teal accent", EchoAccent.Teal, EchoAccent.Teal.spec, Color(0xFF2DD4BF), Color(0xFF60A5FA)),
    STUDIO_AMBER("studio_amber", "Amber", "A warm amber accent", EchoAccent.Amber, EchoAccent.Amber.spec, Color(0xFFFFB963), Color(0xFFFF6B9D)),
    SIGNATURE("signature", "Echo Signature", "Indigo accent (legacy duplicate)", EchoAccent.Indigo, EchoAccent.Indigo.spec, Color(0xFF6366F1), Color(0xFF22D3EE));

    private constructor(
        id: String,
        displayName: String,
        subtitle: String,
        accent: EchoAccent,
        spec: EchoAccentSpec,
        gradientStart: Color,
        gradientEnd: Color,
    ) : this(
        id = id,
        displayName = displayName,
        subtitle = subtitle,
        accent = accent,
        primaryColor = spec.light,
        primaryColorDark = spec.dark,
        primaryPressed = spec.light,
        darkBackgroundColor = EchoPalette.DarkBg,
        darkSurfaceColor = EchoPalette.DarkSurface,
        darkCardColor = EchoPalette.DarkContainer,
        lightBackgroundColor = EchoPalette.LightBg,
        lightSurfaceColor = EchoPalette.LightSurface,
        lightCardColor = EchoPalette.LightContainer,
        gradientStart = gradientStart,
        gradientEnd = gradientEnd,
        tokens = neutralTokens(spec),
    )

    fun resolvedPrimary(isDark: Boolean): Color = if (isDark) primaryColorDark else primaryColor

    companion object {
        /** Legacy option that best represents [accent]. */
        fun forAccent(accent: EchoAccent): AppThemeOption = when (accent) {
            EchoAccent.Indigo, EchoAccent.Graphite -> PASTEL_PRISM
            EchoAccent.Rose -> ELECTRIC_CORAL
            EchoAccent.Teal -> AURORA_TEAL
            EchoAccent.Amber -> STUDIO_AMBER
        }
    }
}

@Suppress("DEPRECATION")
val LocalAppTheme = staticCompositionLocalOf { AppThemeOption.PASTEL_PRISM }

/**
 * Theme state. Persistence: SharedPreferences "echo_theme_prefs".
 *
 * Schema v2 (this change): one accent ([accentId]) + custom colour, `reduceTransparency`, `hapticsEnabled`.
 * v1 -> v2 migration runs once in [init]: old theme ids and legacy accent colours map onto accent
 * presets, monochrome -> graphite accent, "liquid glass off" -> reduce transparency; AMOLED is
 * dropped (dark is true black).
 */
object ThemeManager {
    private const val PREFS_NAME = "echo_theme_prefs"
    private const val KEY_SCHEMA = "theme_schema_version"
    private const val SCHEMA_VERSION = 2

    private const val KEY_THEME_ID = "theme_option_id"
    private const val KEY_DARK_MODE = "is_dark_mode"
    private const val KEY_REDUCED_MOTION = "reduced_motion"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color"
    private const val KEY_AMOLED_MODE = "amoled_mode"
    private const val KEY_MONOCHROME_MODE = "monochrome_mode"
    private const val KEY_LIQUID_GLASS = "liquid_glass_enabled"
    private const val KEY_CUSTOM_ACCENT = "custom_accent_argb"
    private const val KEY_BOLD_FONT = "bold_font_enabled"
    private const val KEY_USE_APP_FONT = "use_app_font"
    private const val KEY_ACCENT_ID = "accent_id"
    private const val KEY_REDUCE_TRANSPARENCY = "reduce_transparency"
    private const val KEY_HAPTICS = "ui_haptics_enabled"

    private var prefs: SharedPreferences? = null

    // ---- Accent (new) ----
    private val _accentId = MutableStateFlow(EchoAccent.Default.id)
    /** One of [EchoAccent] ids. Ignored while [customAccentColor] is non-null. */
    val accentId: StateFlow<String> = _accentId.asStateFlow()

    private val _customAccentColor = MutableStateFlow<Color?>(null)
    /** Non-null = the user's custom accent wins over [accentId]. */
    val customAccentColor: StateFlow<Color?> = _customAccentColor.asStateFlow()

    private val _reduceTransparency = MutableStateFlow(false)
    /** All [EchoMaterial]s use their opaque fallback. Auto-on for low-RAM devices until set. */
    val reduceTransparency: StateFlow<Boolean> = _reduceTransparency.asStateFlow()

    private val _hapticsEnabled = MutableStateFlow(true)
    val hapticsEnabled: StateFlow<Boolean> = _hapticsEnabled.asStateFlow()

    // ---- Unchanged ----
    // Light expressive canvas default
    private val _isDarkMode = MutableStateFlow(false)
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private val _reducedMotion = MutableStateFlow(false)
    val reducedMotion: StateFlow<Boolean> = _reducedMotion.asStateFlow()

    private val _dynamicColorEnabled = MutableStateFlow(false)
    /** Material You: only its primary is used as the accent; surfaces stay neutral. */
    val dynamicColorEnabled: StateFlow<Boolean> = _dynamicColorEnabled.asStateFlow()

    private val _boldFontEnabled = MutableStateFlow(false)
    val boldFontEnabled: StateFlow<Boolean> = _boldFontEnabled.asStateFlow()

    private val _useAppFont = MutableStateFlow(true)
    val useAppFont: StateFlow<Boolean> = _useAppFont.asStateFlow()

    // ---- Deprecated (kept so unmigrated screens compile) ----
    private val _currentTheme = MutableStateFlow(AppThemeOption.PASTEL_PRISM)
    @Deprecated("Use accentId / customAccentColor")
    val currentTheme: StateFlow<AppThemeOption> = _currentTheme.asStateFlow()

    private val _amoledMode = MutableStateFlow(false)
    @Deprecated("Dark is true black already; this flag has no effect")
    val amoledMode: StateFlow<Boolean> = _amoledMode.asStateFlow()

    private val _monochromeMode = MutableStateFlow(false)
    @Deprecated("Maps to the Graphite accent; use setAccent(EchoAccent.Graphite)")
    val monochromeMode: StateFlow<Boolean> = _monochromeMode.asStateFlow()

    private val _liquidGlassEnabled = MutableStateFlow(true)
    @Deprecated("Inverse of reduceTransparency")
    val liquidGlassEnabled: StateFlow<Boolean> = _liquidGlassEnabled.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p

        val lowRam = runCatching {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
        }.getOrDefault(false)

        migrateIfNeeded(p)

        // Until the user picks in Settings, follow the system dark theme and
        // "Remove animations" accessibility setting.
        val systemDark = (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val systemNoAnimations = try {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Exception) { false }

        _isDarkMode.value = p.getBoolean(KEY_DARK_MODE, systemDark)
        _reducedMotion.value = p.getBoolean(KEY_REDUCED_MOTION, systemNoAnimations)
        _dynamicColorEnabled.value = p.getBoolean(KEY_DYNAMIC_COLOR, false)
        _boldFontEnabled.value = p.getBoolean(KEY_BOLD_FONT, false)
        _useAppFont.value = p.getBoolean(KEY_USE_APP_FONT, true)
        _hapticsEnabled.value = p.getBoolean(KEY_HAPTICS, true)

        val savedAccent = p.getInt(KEY_CUSTOM_ACCENT, 0)
        _customAccentColor.value = if (savedAccent != 0) Color(savedAccent) else null
        _accentId.value = EchoAccent.fromId(p.getString(KEY_ACCENT_ID, null))?.id ?: EchoAccent.Default.id
        syncLegacyFlows()

        _reduceTransparency.value =
            if (p.contains(KEY_REDUCE_TRANSPARENCY)) p.getBoolean(KEY_REDUCE_TRANSPARENCY, false) else lowRam
        _liquidGlassEnabled.value = !_reduceTransparency.value
    }

    /** v1 -> v2. Idempotent; writes [KEY_SCHEMA] last. */
    private fun migrateIfNeeded(p: SharedPreferences) {
        if (p.getInt(KEY_SCHEMA, 1) >= SCHEMA_VERSION) return
        val edit = p.edit()

        // theme id -> accent id
        val legacyThemeId = p.getString(KEY_THEME_ID, null)
        var accent: EchoAccent = when (legacyThemeId) {
            "electric_coral" -> EchoAccent.Rose
            "aurora_teal" -> EchoAccent.Teal
            "studio_amber" -> EchoAccent.Amber
            else -> EchoAccent.Indigo // pastel_prism, signature, unknown, unset
        }

        // legacy accent presets stored as ARGB custom colours -> preset ids; real customs are kept
        val customArgb = p.getInt(KEY_CUSTOM_ACCENT, 0)
        if (customArgb != 0) {
            val legacy = legacyPresetArgb[customArgb]
            if (legacy != null) {
                accent = legacy
                edit.remove(KEY_CUSTOM_ACCENT)
            }
        }

        if (p.getBoolean(KEY_MONOCHROME_MODE, false)) {
            accent = EchoAccent.Graphite
            edit.remove(KEY_CUSTOM_ACCENT)
        }
        edit.putString(KEY_ACCENT_ID, accent.id)

        // "liquid glass" off meant no glass; reduce transparency is its replacement
        if (p.contains(KEY_LIQUID_GLASS) && !p.getBoolean(KEY_LIQUID_GLASS, true)) {
            edit.putBoolean(KEY_REDUCE_TRANSPARENCY, true)
        }

        edit.remove(KEY_AMOLED_MODE).remove(KEY_MONOCHROME_MODE).remove(KEY_LIQUID_GLASS)
            .putInt(KEY_SCHEMA, SCHEMA_VERSION)
            .apply()
    }

    private val legacyPresetArgb: Map<Int, EchoAccent> = mapOf(
        0xFF7C4DFF.toInt() to EchoAccent.Indigo, // violet
        0xFFFF5277.toInt() to EchoAccent.Rose,   // coral
        0xFF00BFA5.toInt() to EchoAccent.Teal,   // emerald
        0xFFFFAB40.toInt() to EchoAccent.Amber,  // amber
        0xFF00B0FF.toInt() to EchoAccent.Teal,   // cyan
        0xFFFF4081.toInt() to EchoAccent.Rose,   // rose
    )

    private fun syncLegacyFlows() {
        val accent = EchoAccent.fromId(_accentId.value) ?: EchoAccent.Default
        _currentTheme.value = AppThemeOption.forAccent(accent)
        _monochromeMode.value = _customAccentColor.value == null && accent == EchoAccent.Graphite
    }

    // ---- Accent API ----

    fun setAccent(accent: EchoAccent) {
        _accentId.value = accent.id
        _customAccentColor.value = null
        prefs?.edit()?.putString(KEY_ACCENT_ID, accent.id)?.remove(KEY_CUSTOM_ACCENT)?.apply()
        syncLegacyFlows()
    }

    /** Pass null to return to the preset accent ([accentId]). */
    fun setCustomAccentColor(color: Color?) {
        _customAccentColor.value = color
        prefs?.edit()?.apply {
            if (color == null) remove(KEY_CUSTOM_ACCENT) else putInt(KEY_CUSTOM_ACCENT, color.toArgb())
            apply()
        }
        syncLegacyFlows()
    }

    fun setReduceTransparency(enabled: Boolean) {
        _reduceTransparency.value = enabled
        _liquidGlassEnabled.value = !enabled
        prefs?.edit()?.putBoolean(KEY_REDUCE_TRANSPARENCY, enabled)?.apply()
    }

    fun setHapticsEnabled(enabled: Boolean) {
        _hapticsEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_HAPTICS, enabled)?.apply()
    }

    // ---- Unchanged API ----

    fun setDarkMode(dark: Boolean) {
        _isDarkMode.value = dark
        prefs?.edit()?.putBoolean(KEY_DARK_MODE, dark)?.apply()
    }

    fun toggleDarkMode() {
        setDarkMode(!_isDarkMode.value)
    }

    fun setReducedMotion(enabled: Boolean) {
        _reducedMotion.value = enabled
        prefs?.edit()?.putBoolean(KEY_REDUCED_MOTION, enabled)?.apply()
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        _dynamicColorEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_DYNAMIC_COLOR, enabled)?.apply()
    }

    fun setBoldFontEnabled(enabled: Boolean) {
        _boldFontEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_BOLD_FONT, enabled)?.apply()
    }

    fun setUseAppFont(enabled: Boolean) {
        _useAppFont.value = enabled
        prefs?.edit()?.putBoolean(KEY_USE_APP_FONT, enabled)?.apply()
    }

    // ---- Deprecated mutators ----

    @Deprecated("Use setAccent(EchoAccent)")
    fun setTheme(option: AppThemeOption) {
        setAccent(option.accent)
        _currentTheme.value = option
    }

    @Deprecated("No effect: dark theme is true black")
    fun setAmoledMode(enabled: Boolean) {
        // Intentionally a no-op; the flag stays false so legacy toggles read "off".
    }

    @Deprecated("Use setAccent(EchoAccent.Graphite)")
    fun setMonochromeMode(enabled: Boolean) {
        if (enabled) setAccent(EchoAccent.Graphite)
        else if (_customAccentColor.value == null && _accentId.value == EchoAccent.Graphite.id) setAccent(EchoAccent.Default)
    }

    @Deprecated("Use setReduceTransparency(!enabled)")
    fun setLiquidGlassEnabled(enabled: Boolean) {
        setReduceTransparency(!enabled)
    }

    @Deprecated("Use setAccent / setCustomAccentColor")
    fun selectAccentPreset(preset: AccentPreset) {
        setAccent(preset.accent)
    }
}
