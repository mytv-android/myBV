package com.github.mytv.bv.ui.designsystem.nav

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 导航项的触屏长按。组件自己带点击（ShortNavigationBarItem / Surface），
 * 这里在 Initial 阶段观察：长按成立后把后续事件消费掉，抬起不再触发点击。
 */
@Composable
internal fun Modifier.navItemLongPress(onLongPress: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    val latest by rememberUpdatedState(onLongPress)
    return pointerInput(haptics) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // 超时返回 null 才算长按成立；提前松手、滑走都返回 true
            val cancelled = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var cancelled = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed ||
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                    ) {
                        cancelled = true
                        break
                    }
                }
                cancelled
            }
            if (cancelled == null) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                latest()
                // 长按后的抬起不再算点击：在 Initial 阶段消费，内层点击收不到
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    if (!change.pressed) break
                }
            }
        }
    }
}
