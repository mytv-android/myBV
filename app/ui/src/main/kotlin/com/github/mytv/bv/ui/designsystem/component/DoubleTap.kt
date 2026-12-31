package com.github.mytv.bv.ui.designsystem.component

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * 双击手势：在 Initial 阶段观察，两次轻点在双击超时与滑动阈值内时执行 [onDoubleTap]。
 * 不消费事件，单击、拖动和长按仍由内层组件照常处理；长按后松手不算一次轻点。
 */
@Composable
fun Modifier.doubleTap(onDoubleTap: () -> Unit): Modifier {
    val latest by rememberUpdatedState(onDoubleTap)
    return pointerInput(Unit) {
        var lastTapUp = 0L
        var lastTapPosition = Offset.Zero
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val doubleTap = lastTapUp != 0L &&
                down.uptimeMillis - lastTapUp <= viewConfiguration.doubleTapTimeoutMillis &&
                (down.position - lastTapPosition).getDistance() <= viewConfiguration.touchSlop
            lastTapUp = 0L
            if (doubleTap) latest()
            var upTime = 0L
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val moved = (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                if (!change.pressed) {
                    if (!doubleTap && !moved &&
                        change.uptimeMillis - down.uptimeMillis <= viewConfiguration.longPressTimeoutMillis
                    ) {
                        upTime = change.uptimeMillis
                    }
                    break
                }
                if (moved) break
            }
            if (!doubleTap && upTime != 0L) {
                lastTapUp = upTime
                lastTapPosition = down.position
            }
        }
    }
}
