@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.bv.ui.designsystem.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import com.materialkolor.DynamicMaterialTheme
import com.github.mytv.bv.component.FpsMonitor
import com.github.mytv.bv.entity.LayoutMode
import com.github.mytv.bv.entity.ThemePrefs
import com.github.mytv.bv.player.design.LocalBvMotionScheme
import com.github.mytv.bv.puremode.FollowedUpRepository
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.LocalWindowFold
import com.github.mytv.bv.ui.designsystem.adaptive.rememberDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberWindowFold
import com.github.mytv.bv.ui.designsystem.focus.LocalFocusColor
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.ui.puremode.PureModeState
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.ProvideBvHapticFeedback
import org.koin.compose.koinInject

val LocalThemePrefs = staticCompositionLocalOf { ThemePrefs() }
val LocalBvDark = staticCompositionLocalOf { false }

/** 应用根：提供设备画像、主题偏好、电视密度，然后套全局主题。只在 MainActivity.setContent 里调用一次。 */
@Composable
fun BvRoot(
    initialPrefs: ThemePrefs,
    initialShowFps: Boolean,
    initialHapticFeedbackEnabled: Boolean,
    initialLayoutMode: LayoutMode,
    content: @Composable () -> Unit,
) {
    val prefs by Prefs.themePrefsFlow.collectAsStateWithLifecycle(initialValue = initialPrefs)
    val hapticFeedbackEnabled by Prefs.hapticFeedbackFlow.collectAsStateWithLifecycle(initialValue = initialHapticFeedbackEnabled)
    // 使用启动时已读到的布局模式，避免强制电视布局时首帧先按手机主题绘制。
    val profile = rememberDeviceProfile(initialLayoutMode)
    // 折叠边 / 铰链：非折叠设备为 null，布局完全不受影响
    val windowFold = rememberWindowFold()
    val context = LocalContext.current
    val base = LocalDensity.current
    val tvDensity by Prefs.densityFlow.collectAsStateWithLifecycle(initialValue = context.resources.displayMetrics.widthPixels / 960f)
    val density = if (profile.isTv) Density(tvDensity, base.fontScale) else base
    val showFps = initialShowFps
    // 纯净模式：开关和关注名单打包成一个状态，名单刷新后各页面会自动重新判定
    val pureModeRepository: PureModeRepository = koinInject()
    val followedUps: FollowedUpRepository = koinInject()
    val pureEnabled by pureModeRepository.enabledFlow.collectAsStateWithLifecycle(initialValue = pureModeRepository.enabled)
    val followed by followedUps.followed.collectAsStateWithLifecycle()
    CompositionLocalProvider(
        LocalDeviceProfile provides profile,
        LocalThemePrefs provides prefs,
        LocalDensity provides density,
        LocalWindowFold provides windowFold,
        LocalPureMode provides PureModeState(enabled = pureEnabled, followed = followed),
    ) {
        ProvideBvHapticFeedback(
            enabled = hapticFeedbackEnabled && profile.input == BvInputMode.Touch,
        ) {
            BvTheme {
                // 设置「关于」里的「显示 FPS」（沿用旧 BVTheme 的做法，启动时读一次）
                if (showFps) FpsMonitor(content = content) else content()
            }
        }
    }
}

/** 全局主题。forceDark = true 用于播放器、刷刷（原型里的 .cinema）。电视永远深色。 */
@Composable
fun BvTheme(forceDark: Boolean = false, content: @Composable () -> Unit) {
    val prefs = LocalThemePrefs.current
    val profile = LocalDeviceProfile.current
    val systemDark = isSystemInDarkTheme()
    val dark = resolveBvDark(prefs, profile.isTv, systemDark, forceDark)
    val context = LocalContext.current
    val seed = remember(context, prefs.source, prefs.seed, prefs.contentSeed) {
        resolveBvSeed(context, prefs)
    }
    val schemeConfig = bvColorSchemeConfig(prefs, dark)
    if (!profile.isTv) SystemBarsAppearance(dark)
    val motionScheme = if (prefs.reduceMotion) MotionScheme.standard() else MotionScheme.expressive()
    CompositionLocalProvider(LocalBvDark provides dark) {
        DynamicMaterialTheme(
            seedColor = seed,
            isDark = schemeConfig.isDark,
            isAmoled = schemeConfig.isAmoled,
            style = schemeConfig.style,
            contrastLevel = schemeConfig.contrastLevel,
            specVersion = schemeConfig.specVersion,
            animate = true,
            content = {
                // materialKolor 4.x 不再接收 MotionScheme，这里用当前配色重建一层 M3 主题来下发 reduceMotion
                MaterialTheme(
                    colorScheme = MaterialTheme.colorScheme,
                    motionScheme = motionScheme,
                    shapes = MaterialTheme.shapes,
                    typography = MaterialTheme.typography,
                ) {
                    CompositionLocalProvider(
                        LocalBvMotionScheme provides motionScheme,
                        LocalFocusColor provides MaterialTheme.colorScheme.primary,
                    ) {
                        content()
                    }
                }
            },
        )
    }
}

/**
 * 状态栏 / 导航栏图标颜色跟随 App 自己的明暗（enableEdgeToEdge 默认只跟随系统深色模式）。
 * 嵌套的 BvTheme(forceDark = true)（播放器、刷刷）离开时恢复外层的设置。
 */
@Composable
private fun SystemBarsAppearance(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    DisposableEffect(view, dark) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousStatus = controller?.isAppearanceLightStatusBars
        val previousNavigation = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = !dark
        controller?.isAppearanceLightNavigationBars = !dark
        onDispose {
            previousStatus?.let { controller.isAppearanceLightStatusBars = it }
            previousNavigation?.let { controller.isAppearanceLightNavigationBars = it }
        }
    }
}
