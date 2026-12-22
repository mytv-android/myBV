package com.github.mytv.bv.ui.designsystem.focus

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile

/**
 * 电视上在输入框里按方向键，焦点移到旁边的控件。
 *
 * Compose 只对实体遥控器这么处理。HDMI-CEC 遥控器和手机遥控器发来的按键算虚拟键盘，
 * 会被当成移动光标，焦点就卡在输入框里出不来。系统键盘上的箭头带 FLAG_SOFT_KEYBOARD，照旧移动光标。
 */
@Composable
internal fun Modifier.tvFieldKeys(): Modifier {
    if (LocalDeviceProfile.current.input != BvInputMode.DPad) return this
    val focus = LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        val key = event.nativeKeyEvent
        if (key.action != KeyEvent.ACTION_DOWN || key.flags and KeyEvent.FLAG_SOFT_KEYBOARD != 0) return@onPreviewKeyEvent false
        val direction = when (key.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
            KeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
            KeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
            KeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
            else -> return@onPreviewKeyEvent false
        }
        focus.moveFocus(direction)
    }
}
