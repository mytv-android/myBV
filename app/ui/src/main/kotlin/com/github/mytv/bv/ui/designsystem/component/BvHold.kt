package com.github.mytv.bv.ui.designsystem.component

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 按下多久开始走进度；早于这个时间松手仍算普通点击 */
private const val HOLD_ARM_MILLIS = 400L

/** 进度走满用时，和上面加起来约 1.4 秒 */
private const val HOLD_FILL_MILLIS = 1_000

/** 「按住一会儿才执行」的进度。松手、滑走都会取消。 */
@Stable
class HoldState internal constructor(private val scope: CoroutineScope) {
    private val animation = Animatable(0f)
    private var job: Job? = null
    private var finished = false

    /** 已经不算普通点击了：松手时不再触发点击 */
    internal var armed = false
        private set

    /** 0～1，给画进度用 */
    val fraction: Float get() = animation.value

    internal fun start(onDone: () -> Unit) {
        job?.cancel()
        armed = false
        finished = false
        job = scope.launch {
            animation.snapTo(0f)
            delay(HOLD_ARM_MILLIS)
            armed = true
            animation.animateTo(1f, tween(HOLD_FILL_MILLIS, easing = LinearEasing))
            finished = true
            onDone()
            animation.animateTo(0f, tween(300))
        }
    }

    /** 松手或滑走。已经走满的不受影响。 */
    internal fun release() {
        if (finished) return
        job?.cancel()
        if (animation.value > 0f) job = scope.launch { animation.animateTo(0f, tween(200)) }
    }
}

@Composable
fun rememberHoldState(): HoldState {
    val scope = rememberCoroutineScope()
    return remember(scope) { HoldState(scope) }
}

/**
 * 按住执行的动作。
 *
 * @param onHold 按满时间后执行
 * @param onAssist 无障碍的「长按」没法表达按住多久，改成先弹确认框
 */
class HoldAction(val state: HoldState, val label: String, val onHold: () -> Unit, val onAssist: () -> Unit)

/**
 * 给按钮加上按住执行。放在按钮自己的点击之外：短按照常走按钮的点击。
 *
 * @param onClick 按钮的点击动作；方向键的确认键由这里统一处理
 */
@Composable
fun Modifier.holdToRun(action: HoldAction?, onClick: () -> Unit): Modifier {
    if (action == null) return this
    val haptics = LocalHapticFeedback.current
    val state = action.state
    val currentClick by rememberUpdatedState(onClick)
    val currentAction by rememberUpdatedState(action)
    val done = remember(haptics) {
        {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            currentAction.onHold()
        }
    }
    return this
        .semantics {
            onLongClick(action.label) {
                action.onAssist()
                true
            }
        }
        .pointerInput(state) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                state.start(done)
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null) {
                        state.release()
                        break
                    }
                    // 走过进度的这次按压不再算点击
                    if (state.armed) change.consume()
                    val moved = (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                    if (!change.pressed || moved) {
                        state.release()
                        break
                    }
                }
            }
        }
        .onPreviewKeyEvent { event ->
            val center = when (event.nativeKeyEvent.keyCode) {
                AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                AndroidKeyEvent.KEYCODE_ENTER,
                AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> true

                else -> false
            }
            if (!center) return@onPreviewKeyEvent false
            when (event.type) {
                KeyEventType.KeyDown -> if (event.nativeKeyEvent.repeatCount == 0) state.start(done)
                KeyEventType.KeyUp -> {
                    val click = !state.armed
                    state.release()
                    if (click) currentClick()
                }
            }
            true
        }
}

/** 在按钮底下画进度，从下往上涨。 */
fun Modifier.holdFill(state: HoldState?, color: Color): Modifier =
    if (state == null) this else drawBehind {
        val height = size.height * state.fraction
        if (height > 0f) drawRect(color, Offset(0f, size.height - height), Size(size.width, height))
    }

/** 沿圆形按钮的边画一圈进度。 */
fun Modifier.holdRing(state: HoldState?, color: Color): Modifier =
    if (state == null) this else drawWithContent {
        drawContent()
        val fraction = state.fraction
        if (fraction > 0f) {
            val stroke = 4.dp.toPx()
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 360f * fraction,
                useCenter = false,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(size.width - stroke, size.height - stroke),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
