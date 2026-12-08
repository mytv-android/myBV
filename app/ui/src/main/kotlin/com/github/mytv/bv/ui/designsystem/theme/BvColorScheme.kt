package com.github.mytv.bv.ui.designsystem.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import com.github.mytv.bv.entity.DarkMode
import com.github.mytv.bv.entity.ThemePrefs
import com.github.mytv.bv.entity.ThemeSource
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec

internal data class BvColorSchemeConfig(
    val isDark: Boolean,
    val isAmoled: Boolean,
    val style: PaletteStyle,
    val contrastLevel: Double,
    val specVersion: ColorSpec.SpecVersion,
)

internal fun resolveBvDark(
    prefs: ThemePrefs,
    isTv: Boolean,
    systemDark: Boolean,
    forceDark: Boolean = false,
): Boolean = forceDark || isTv || when (prefs.darkMode) {
    DarkMode.System -> systemDark
    DarkMode.Light -> false
    DarkMode.Dark, DarkMode.PureBlack -> true
}

internal fun resolveBvSeed(context: Context, prefs: ThemePrefs): Color = when {
    prefs.source == ThemeSource.Wallpaper && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
        dynamicLightColorScheme(context).primary

    prefs.source == ThemeSource.Content -> prefs.contentSeed ?: prefs.seed
    else -> prefs.seed
}

internal fun bvColorSchemeConfig(prefs: ThemePrefs, isDark: Boolean): BvColorSchemeConfig =
    BvColorSchemeConfig(
        isDark = isDark,
        isAmoled = isDark && prefs.darkMode == DarkMode.PureBlack,
        style = prefs.style,
        contrastLevel = prefs.contrast,
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    )

internal fun createBvColorScheme(seed: Color, config: BvColorSchemeConfig): ColorScheme =
    dynamicColorScheme(
        seedColor = seed,
        isDark = config.isDark,
        isAmoled = config.isAmoled,
        style = config.style,
        contrastLevel = config.contrastLevel,
        specVersion = config.specVersion,
    )
