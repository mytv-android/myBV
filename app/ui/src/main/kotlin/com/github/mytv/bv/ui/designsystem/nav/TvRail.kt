package com.github.mytv.bv.ui.designsystem.nav

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.focus.BvKey
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.focus.focusContainerColor
import com.github.mytv.bv.ui.designsystem.focus.focusContentColor
import com.github.mytv.bv.ui.designsystem.focus.onBvKey
import com.github.mytv.bv.ui.navigation.TopLevel
import com.github.mytv.bv.ui.puremode.LocalPureMode
import kotlinx.coroutines.delay
import android.view.KeyEvent as AndroidKeyEvent
import android.view.ViewConfiguration

/** 电视导航轨里「搜索」也是一个可选中项。 */
sealed interface TvRailTarget {
    data object Search : TvRailTarget
    data class Page(val top: TopLevel) : TvRailTarget
}

/**
 * 原型 `.m-tvrail`：收起 76dp 只有图标；焦点进入时展开为 196dp（defaultSpatialSpec），
 * 背景 surfaceContainer + 向右 48dp 的黑色阴影。按确认键才切换页面。
 * selectedRequester 挂在当前选中项上，外壳用它把焦点移回导航轨。
 */
@Composable
fun TvRail(
    current: TvRailTarget?,
    avatar: String?,
    userName: String,
    onSelect: (TopLevel) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    selectedRequester: FocusRequester,
    modifier: Modifier = Modifier,
    onFocusChanged: (Boolean) -> Unit = {},
    /** 焦点在导航轨上按右；返回 true 表示页面已经把焦点接走 */
    onRight: () -> Boolean = { false },
    autoHide: Boolean = false,
    /** 页面上有全屏层（首启提示、面板）：不显示、也不把焦点抢回导航轨 */
    pageModal: Boolean = false,
    /** 长按确认键或双击确认键：首页 / 刷刷 / 动态可刷新 */
    onLongSelect: (TopLevel) -> Unit = {},
) {
    var open by remember { mutableStateOf(false) }
    var wasFocused by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(false) }
    var collapsed by remember { mutableStateOf(false) }
    val latestPageModal by rememberUpdatedState(pageModal)
    // 切换页面后立即收起，不等新页面请求焦点：影视、动态要等数据加载完才做初始焦点，
    // 不主动收起的话导航轨会在这些页面停留数秒，和其它页面的行为不一致。
    LaunchedEffect(current) {
        open = false
        // 导轨聚焦期间页面被切走（例如确认键切换）时，把焦点同步到新页面对应的项。
        // 延迟是为了给新页面的初始焦点请求让路，避免导轨把焦点抢回去导致自动隐藏不生效；
        // 复查 wasFocused：新页面拿到焦点后就不再抢。
        if (!wasFocused) return@LaunchedEffect
        delay(250L)
        // 页面上有提示层 / 面板时不能抢：焦点一旦回到导轨，页面那层就再也收不到按键，看起来像死机
        if (wasFocused && !latestPageModal) runCatching { selectedRequester.requestFocus() }
    }
    // 全屏页面播放中自动隐藏导航轨；焦点进入或离开自动隐藏页面时立即恢复显示。
    LaunchedEffect(autoHide, wasFocused, pageModal) {
        if (pageModal) {
            hidden = true
        } else if (!autoHide || wasFocused) {
            hidden = false
        } else {
            delay(3_000L)
            hidden = true
        }
    }
    // 淡出结束后把整条导轨折叠成 0 尺寸：alpha(0) 依旧参与触摸命中，
    // 不折叠的话全屏页面左缘的手势会被隐藏的导轨项当成点击。
    LaunchedEffect(hidden) {
        if (hidden) {
            delay(700L)
            collapsed = true
        } else {
            collapsed = false
        }
    }
    val railAlpha = animateFloatAsState(
        if (hidden) 0f else 1f,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "tvRailAlpha",
    )
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.Dp>()
    val width by animateDpAsState(if (open) 196.dp else 76.dp, spatial, label = "tvRailWidth")
    val hPad by animateDpAsState(if (open) 14.dp else 0.dp, spatial, label = "tvRailPad")
    val background by animateColorAsState(
        if (open) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "tvRailBg"
    )
    Column(
        modifier
            .layout { measurable, constraints ->
                if (collapsed) {
                    measurable.measure(Constraints(0, 0, 0, 0))
                    layout(0, 0) {}
                } else {
                    val widthPx = constraints.constrainWidth(width.roundToPx().coerceAtLeast(0))
                    val placeable = measurable.measure(constraints.copy(minWidth = widthPx, maxWidth = widthPx))
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
            }
            .fillMaxHeight()
            .graphicsLayer { alpha = railAlpha.value }
            .drawWithCache {
                val shadowWidth = 48.dp.toPx()
                val shadow = Brush.horizontalGradient(
                    listOf(Color.Black.copy(alpha = .7f), Color.Transparent),
                    startX = size.width,
                    endX = size.width + shadowWidth,
                )
                onDrawBehind {
                    if (open) drawRect(
                        shadow,
                        topLeft = Offset(size.width, 0f),
                        size = Size(shadowWidth, size.height),
                    )
                    drawRect(background)
                }
            }
            .onFocusChanged {
                val focused = it.hasFocus
                // 从内容区进入导航轨时，焦点固定到当前页面对应的项。
                // 不能用 focusRestorer：它会记住上次停留的项（常见是「搜索」），切换页面后焦点会落回搜索，确认键就打开了搜索页。
                if (focused && !wasFocused) runCatching { selectedRequester.requestFocus() }
                wasFocused = focused
                open = focused
                onFocusChanged(focused)
            }
            .onBvKey { key -> key == BvKey.Right && onRight() }
            .focusGroup()
            // 弹簧会过冲，内边距不能为负
            .layout { measurable, constraints ->
                val horizontal = hPad.roundToPx().coerceAtLeast(0)
                val vertical = 27.dp.roundToPx()
                val placeable = measurable.measure(constraints.offset(-horizontal * 2, -vertical * 2))
                layout(
                    constraints.constrainWidth(placeable.width + horizontal * 2),
                    constraints.constrainHeight(placeable.height + vertical * 2),
                ) { placeable.placeRelative(horizontal, vertical) }
            },
        horizontalAlignment = if (open) Alignment.Start else Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RailEntry(
            icon = null,
            label = userName,
            selected = false,
            open = open,
            onClick = { onSelect(TopLevel.Me) },
            leading = { BvAvatar(url = avatar, size = 36.dp, fallbackText = userName) },
        )
        Spacer(Modifier.height(10.dp))
        RailEntry(
            icon = painterResource(R.drawable.ic_search_24),
            label = stringResource(R.string.nav_search),
            selected = current == TvRailTarget.Search,
            open = open,
            onClick = onSearch,
            modifier = if (current == TvRailTarget.Search) Modifier.focusRequester(selectedRequester) else Modifier,
        )
        TopLevel.visible(LocalPureMode.current.enabled).forEach { item ->
            val selected = (current as? TvRailTarget.Page)?.top == item
            RailEntry(
                icon = if (selected) item.iconSelected() else item.icon(),
                label = stringResource(item.label),
                selected = selected,
                open = open,
                onClick = { onSelect(item) },
                onLongClick = if (item != TopLevel.Me) {
                    { if (selected) onLongSelect(item) else onSelect(item) }
                } else null,
                modifier = if (selected) Modifier.focusRequester(selectedRequester) else Modifier,
            )
        }
        Spacer(Modifier.weight(1f))
        RailEntry(
            icon = painterResource(R.drawable.ic_settings_outlined_24),
            label = stringResource(R.string.nav_settings),
            selected = false,
            open = open,
            onClick = onSettings,
        )
    }
}

@Composable
private fun RailEntry(
    icon: Painter?,
    label: String,
    selected: Boolean,
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    val base = when {
        leading != null -> Color.Transparent
        selected -> scheme.secondaryContainer
        else -> Color.Transparent
    }
    val container by focusContainerColor(focused, base)
    val content by focusContentColor(focused, if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant)
    val longPress = if (onLongClick != null) {
        Modifier.navItemRefresh(onLongClick).railRefreshKeys(onClick = onClick, onRefresh = onLongClick)
    } else Modifier
    Surface(
        onClick = onClick,
        modifier = modifier
            .bvFocus()
            .height(44.dp)
            .then(if (open) Modifier.fillMaxWidth() else Modifier.width(44.dp))
            .then(longPress),
        shape = CircleShape,
        color = container,
        contentColor = content,
        interactionSource = interaction,
    ) {
        Row(
            Modifier.padding(horizontal = if (open && leading == null) 14.dp else if (open) 4.dp else 0.dp),
            horizontalArrangement = if (open) Arrangement.spacedBy(14.dp) else Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) { leading() }
            } else if (icon != null) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp))
            }
            AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
                Text(
                    label,
                    style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 电视导航轨的确认键：短按 [onClick]，长按或双击 [onRefresh]。
 * 第一次抬起照常执行点击，不为了区分双击延迟导航。
 */
@Composable
private fun Modifier.railRefreshKeys(
    onClick: () -> Unit,
    onRefresh: () -> Unit,
): Modifier {
    val keys = remember { RailRefreshKeys() }
    keys.onClick = onClick
    keys.onRefresh = onRefresh
    return onPreviewKeyEvent(keys::handle)
}

private class RailRefreshKeys {
    var onClick: () -> Unit = {}
    var onRefresh: () -> Unit = {}
    private var longPressed = false
    private var lastClickUp = 0L

    fun handle(event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        val longKey = native.keyCode == LONG_PRESS_KEY_CODE
        val center = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
            native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
            native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
        if (!center && !longKey) return false
        when (event.type) {
            KeyEventType.KeyDown -> {
                if (center && native.repeatCount == 0) longPressed = false
                if (!longPressed && (longKey || native.isLongPress)) {
                    longPressed = true
                    lastClickUp = 0L
                    onRefresh()
                }
            }

            KeyEventType.KeyUp -> {
                if (longPressed || longKey) {
                    longPressed = false
                    lastClickUp = 0L
                } else {
                    val now = native.eventTime
                    if (lastClickUp != 0L && now - lastClickUp <= ViewConfiguration.getDoubleTapTimeout()) {
                        lastClickUp = 0L
                        onRefresh()
                    } else {
                        lastClickUp = now
                        onClick()
                    }
                }
            }

            else -> return false
        }
        return true
    }

    private companion object {
        /** 部分盒子的「长按确认」键码 */
        const val LONG_PRESS_KEY_CODE = 763
    }
}
