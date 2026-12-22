package com.github.mytv.bv.ui.designsystem.theme

import android.app.Activity
import android.view.View
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import java.util.WeakHashMap

/** 一份“系统栏图标用什么颜色”的申请；某一项为 null 表示不管这一项。light = 浅色背景配深色图标 */
private class SystemBarRequest {
    var lightStatusBar: Boolean? = null
    var lightNavigationBar: Boolean? = null
}

/**
 * 每个窗口的申请按进入顺序排队，后进入的说了算。
 *
 * 不能用“进来时记下旧值、离开时写回去”：主题、视频详情、播放器几层会同时存在，销毁顺序不固定，
 * 后销毁的那层会把已经过期的旧值写回去，浅色页面上就留下看不清的白色图标。
 */
private val requests = WeakHashMap<Window, MutableList<SystemBarRequest>>()

private fun apply(window: Window, view: View) {
    val queue = requests[window].orEmpty()
    val controller = WindowCompat.getInsetsController(window, view)
    queue.lastOrNull { it.lightStatusBar != null }?.lightStatusBar
        ?.let { controller.isAppearanceLightStatusBars = it }
    queue.lastOrNull { it.lightNavigationBar != null }?.lightNavigationBar
        ?.let { controller.isAppearanceLightNavigationBars = it }
}

/**
 * 当前界面需要的状态栏 / 导航栏图标颜色（enableEdgeToEdge 默认只跟随系统深色模式，App 有自己的明暗设置）。
 * 离开组合时撤掉自己的申请，恢复成下面那一层要的颜色。
 */
@Composable
fun SystemBarIcons(lightStatusBar: Boolean?, lightNavigationBar: Boolean? = null) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val window = (view.context as? Activity)?.window ?: return
    val request = remember { SystemBarRequest() }
    DisposableEffect(window) {
        requests.getOrPut(window) { mutableListOf() }.add(request)
        onDispose {
            requests[window]?.remove(request)
            apply(window, view)
        }
    }
    DisposableEffect(window, lightStatusBar, lightNavigationBar) {
        request.lightStatusBar = lightStatusBar
        request.lightNavigationBar = lightNavigationBar
        apply(window, view)
        onDispose { }
    }
}
