package com.github.mytv.bv.ui.feature.message

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.tvCardKeys
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 这一栏是不是贴着屏幕顶边；桌面半开时下半屏不用让开状态栏。 */
internal val LocalPaneTouchesTop = staticCompositionLocalOf { true }

/** 一行消息：触屏点按打开、长按出菜单；遥控器短按打开、长按确认键出菜单。 */
@Composable
internal fun Modifier.messageItem(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    corner: Dp = 16.dp,
    shape: Shape = RoundedCornerShape(corner),
): Modifier {
    return if (LocalDeviceProfile.current.input == BvInputMode.DPad) {
        this
            .bvFocus(scale = 1f, corner = corner)
            .clip(shape)
            .tvCardKeys(onClick, onLongClick)
            .clickable(onClick = onClick)
    } else {
        this
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    }
}

/** 未读数角标，超过 99 显示 99+。 */
@Composable
internal fun UnreadBadge(count: Int, modifier: Modifier = Modifier, muted: Boolean = false) {
    if (count <= 0) return
    val scheme = MaterialTheme.colorScheme
    Text(
        if (count > 99) "99+" else count.toString(),
        modifier = modifier
            .background(if (muted) scheme.surfaceContainerHighest else scheme.error, CircleShape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = BvType.Badge,
        color = if (muted) scheme.onSurfaceVariant else scheme.onError,
        maxLines = 1,
    )
}

/** 聊天和通知的标题行。[onBack] 为 null 表示和列表并排，不需要返回。 */
@Composable
internal fun MessagePaneHeader(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val isTv = LocalDeviceProfile.current.isTv
    Row(
        modifier
            .fillMaxWidth()
            .then(if (LocalPaneTouchesTop.current) Modifier.statusBarsPadding() else Modifier)
            .padding(
                if (isTv) PaddingValues(start = 48.dp, top = 27.dp, end = 48.dp, bottom = 8.dp)
                else PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            )
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 电视用遥控器返回键
        if (onBack != null && !isTv) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_arrow_back_24),
                contentDescription = stringResource(R.string.ds_back),
                onClick = onBack,
            )
        }
        leading?.invoke()
        Column(
            Modifier
                .weight(1f)
                .padding(start = if (onBack == null && leading == null) 8.dp else 0.dp),
        ) {
            Text(
                title,
                style = if (isTv) BvType.PageTitle else BvType.PanelTitle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = BvType.Label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

/** 会话列表和通知里的时间，越近写得越短。 */
@Composable
internal fun shortTime(seconds: Long): String {
    if (seconds <= 0L) return ""
    return when (daysAgo(seconds)) {
        0 -> format(seconds, "HH:mm")
        1 -> stringResource(R.string.message_yesterday)
        else -> format(seconds, if (sameYear(seconds)) "M月d日" else "yyyy-MM-dd")
    }
}

/** 聊天里的时间，精确到分。 */
@Composable
internal fun fullTime(seconds: Long): String {
    if (seconds <= 0L) return ""
    val clock = format(seconds, "HH:mm")
    return when (daysAgo(seconds)) {
        0 -> stringResource(R.string.message_today, clock)
        1 -> stringResource(R.string.message_yesterday_at, clock)
        else -> format(seconds, if (sameYear(seconds)) "M月d日 HH:mm" else "yyyy-MM-dd HH:mm")
    }
}

private fun format(seconds: Long, pattern: String): String =
    SimpleDateFormat(pattern, Locale.CHINA).format(Date(seconds * 1000L))

private fun sameYear(seconds: Long): Boolean = calendar(seconds).get(Calendar.YEAR) ==
    Calendar.getInstance().get(Calendar.YEAR)

/** 按日历日算，不是按 24 小时 */
private fun daysAgo(seconds: Long): Int {
    val today = Calendar.getInstance().startOfDay()
    val day = calendar(seconds).startOfDay()
    return ((today - day + 12 * 3_600_000L) / 86_400_000L).toInt()
}

private fun calendar(seconds: Long): Calendar = Calendar.getInstance().apply { timeInMillis = seconds * 1000L }

private fun Calendar.startOfDay(): Long {
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    return timeInMillis
}

internal fun Context.copyText(text: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("message", text))
}
