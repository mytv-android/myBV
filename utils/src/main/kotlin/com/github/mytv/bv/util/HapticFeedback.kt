package com.github.mytv.bv.util

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role

/** 统一控制 Compose 触感，包括文本选择等平台内部调用。 */
@Composable
fun ProvideBvHapticFeedback(enabled: Boolean, content: @Composable () -> Unit) {
    val delegate = LocalHapticFeedback.current
    val enabledState = rememberUpdatedState(enabled)
    val feedback = remember(delegate) { BvHapticFeedback(delegate, enabledState) }
    CompositionLocalProvider(LocalHapticFeedback provides feedback, content = content)
}

private class BvHapticFeedback(
    private val delegate: HapticFeedback,
    private val enabled: State<Boolean>,
) : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        if (enabled.value) delegate.performHapticFeedback(hapticFeedbackType)
    }
}

/** 执行动作前发送标准点击触感；设置关闭或当前不是触屏输入时由全局提供方静默忽略。 */
@Composable
fun rememberBvHapticAction(
    feedbackType: HapticFeedbackType = HapticFeedbackType.Confirm,
    action: () -> Unit,
): () -> Unit {
    val feedback = LocalHapticFeedback.current
    val latestAction by rememberUpdatedState(action)
    return remember(feedback, feedbackType) {
        {
            feedback.performHapticFeedback(feedbackType)
            latestAction()
        }
    }
}

/** 为标准 clickable 增加与设置联动的点击触感。 */
@Composable
fun Modifier.bvClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier {
    val hapticClick = rememberBvHapticAction { onClick() }
    return clickable(
        enabled = enabled,
        onClickLabel = onClickLabel,
        role = role,
        onClick = hapticClick,
    )
}
