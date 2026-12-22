package com.github.mytv.bv.ui.designsystem.component

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberOverlayPanePadding
import com.github.mytv.bv.ui.designsystem.theme.BvType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 全 App 的底部提示。触屏在底部；电视在右下角，按菜单键执行动作。
 *
 * [undoable]：先从界面上拿掉，5 秒内没点「撤销」才真正提交；换页、来了新提示都会立即提交，不会丢。
 */
@Stable
class BvMessages(private val scope: CoroutineScope) {
    class Message(
        val text: String,
        val action: String?,
        val onAction: () -> Unit,
        internal val onEnd: () -> Unit,
        internal val durationMs: Long,
    )

    var current by mutableStateOf<Message?>(null)
        private set
    private var job: Job? = null

    fun show(text: String, action: String? = null, durationMs: Long = 3_000L, onAction: () -> Unit = {}) =
        post(Message(text, action, onAction, {}, durationMs))

    /**
     * @param restore 点了撤销：把条目放回界面
     * @param commit 没撤销：真正发出请求（在应用级协程里执行，离开页面也会完成）
     */
    fun undoable(text: String, undoLabel: String, restore: () -> Unit, commit: suspend () -> Unit) =
        post(
            Message(
                text = text,
                action = undoLabel,
                onAction = restore,
                onEnd = { scope.launch { runCatching { commit() } } },
                durationMs = 5_000L,
            )
        )

    private fun post(message: Message) {
        finish()
        current = message
        job = scope.launch {
            delay(message.durationMs)
            if (current === message) finish()
        }
    }

    /** 立即结束当前提示；有待提交的操作就提交 */
    fun finish() {
        val message = current ?: return
        job?.cancel()
        current = null
        message.onEnd()
    }

    fun performAction() {
        val message = current ?: return
        if (message.action == null) return
        job?.cancel()
        current = null
        message.onAction()
    }
}

val LocalBvMessages = staticCompositionLocalOf<BvMessages> { error("BvMessages not provided") }

/** 电视：有带动作的提示时，菜单键执行它。加在外壳根节点上。 */
fun Modifier.bvMessageKeys(messages: BvMessages): Modifier = onPreviewKeyEvent { event ->
    if (event.nativeKeyEvent.keyCode != AndroidKeyEvent.KEYCODE_MENU || messages.current?.action == null) {
        false
    } else {
        if (event.type == KeyEventType.KeyDown) messages.performAction()
        true
    }
}

@Composable
fun BoxScope.BvMessageHost(messages: BvMessages, bottomPadding: Dp = 0.dp) {
    val tv = LocalDeviceProfile.current.isTv
    AnimatedContent(
        targetState = messages.current,
        transitionSpec = { (fadeIn() + slideInVertically { it / 2 }) togetherWith fadeOut() },
        modifier = Modifier
            .align(if (tv) Alignment.BottomEnd else Alignment.BottomCenter)
            .then(if (tv) Modifier.padding(end = 48.dp, bottom = 27.dp) else Modifier.navigationBarsPadding())
            .padding(bottom = bottomPadding),
        contentAlignment = if (tv) Alignment.BottomEnd else Alignment.BottomCenter,
        label = "message",
    ) { message ->
        // 每条提示出现时算一次，显示期间不会跳到另一边
        val panePadding = if (tv) null else rememberOverlayPanePadding()
        val area = if (panePadding != null) Modifier.fillMaxWidth().padding(panePadding) else Modifier
        if (message == null) {
            Box(area)
            return@AnimatedContent
        }
        Box(area, contentAlignment = Alignment.BottomCenter) { MessageBar(message, messages, tv) }
    }
}

@Composable
private fun MessageBar(message: BvMessages.Message, messages: BvMessages, tv: Boolean) {
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .widthIn(max = 560.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.inverseSurface)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            message.text,
            style = BvType.Body,
            color = MaterialTheme.colorScheme.inverseOnSurface,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (message.action != null) {
            Text(
                if (tv) stringResource(R.string.common_menu_key_action, message.action) else message.action,
                style = BvType.Button,
                color = MaterialTheme.colorScheme.inversePrimary,
                modifier = if (tv) Modifier else Modifier.clickable { messages.performAction() },
            )
        }
    }
}

/** 电视右下角的按键提示，最多两条；只写这一页特有的按键。 */
@Composable
fun BoxScope.BvTvHints(vararg hints: String) {
    if (!LocalDeviceProfile.current.isTv) return
    val messages = LocalBvMessages.current
    if (messages.current != null) return
    Row(
        Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 48.dp, bottom = 20.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .9f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        hints.take(2).forEach {
            Text(it, style = BvType.Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 换页时提交还没提交的撤销操作。 */
@Composable
internal fun FlushMessagesOnChange(messages: BvMessages, key: Any?) {
    LaunchedEffect(key) { if (messages.current?.action != null) messages.finish() }
}
