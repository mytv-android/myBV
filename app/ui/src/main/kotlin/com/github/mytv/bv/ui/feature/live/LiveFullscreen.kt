package com.github.mytv.bv.ui.feature.live

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.OrientationEventListener
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.github.mytv.bv.ui.feature.player.findActivity

/** 直播间的全屏。手机横过来就是全屏，竖回去退出；平板和折叠屏只看按钮。 */
@Stable
internal class LiveFullscreen(private val activity: Activity?) {
    var active by mutableStateOf(false)
        internal set

    /** 手机横着点了退出：先锁竖屏，等它真正竖回来再恢复自动旋转，否则会立刻又进全屏 */
    internal var lockedPortrait by mutableStateOf(false)
    internal var isPhone = false
    private val original = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    private val landscape: Boolean
        get() = activity?.resources?.configuration?.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** 正在等手机横过来 */
    internal val turning: Boolean
        get() = activity?.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

    /** @param vertical 竖屏直播，全屏时不用横过来 */
    fun enter(vertical: Boolean) {
        active = true
        if (isPhone && !vertical && !landscape) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    fun exit() {
        active = false
        if (!isPhone) return
        if (landscape) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            lockedPortrait = true
        } else {
            restore()
        }
    }

    internal fun restore() {
        activity?.requestedOrientation = original
        lockedPortrait = false
    }
}

/** @param tabletop 桌面半开时画面和聊天已经分开，手机横过来也不自动全屏 */
@Composable
internal fun rememberLiveFullscreen(tabletop: Boolean): LiveFullscreen {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val phone = configuration.smallestScreenWidthDp < 600
    val state = remember(activity) { LiveFullscreen(activity) }
    state.isPhone = phone

    // 在转屏当帧就改，画面只搬一次，不会先按竖屏布局画一帧
    val key = Triple(landscape, phone, tabletop)
    var lastKey by remember { mutableStateOf<Triple<Boolean, Boolean, Boolean>?>(null) }
    if (lastKey != key) {
        lastKey = key
        if (phone && !tabletop) {
            if (landscape) {
                if (!state.lockedPortrait) state.active = true
            } else if (!state.turning) {
                state.active = false
            }
        }
    }

    DisposableEffect(state, state.lockedPortrait) {
        if (!state.lockedPortrait) return@DisposableEffect onDispose { }
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == OrientationEventListener.ORIENTATION_UNKNOWN) return
                if (orientation <= 20 || orientation >= 340) view.post { if (state.lockedPortrait) state.restore() }
            }
        }
        if (listener.canDetectOrientation()) listener.enable() else state.restore()
        onDispose { listener.disable() }
    }

    DisposableEffect(state.active, activity) {
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        if (state.active) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    DisposableEffect(state) { onDispose { state.restore() } }
    BackHandler(enabled = state.active) { state.exit() }
    return state
}
