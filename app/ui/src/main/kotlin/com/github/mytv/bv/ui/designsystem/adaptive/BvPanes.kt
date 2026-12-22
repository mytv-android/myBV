package com.github.mytv.bv.ui.designsystem.adaptive

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 页面怎么分：单栏，或分成前后两栏。 */
@Immutable
sealed interface BvPaneLayout {
    data object Single : BvPaneLayout

    /**
     * @param vertical true = 左右两栏，false = 上下两栏（桌面半开）
     * @param first 左 / 上栏的尺寸
     * @param gap 折叠边或铰链的厚度，平板两栏时是普通间距
     * @param second 右 / 下栏的尺寸，null 表示占满剩余
     * @param fold true = 由折叠边 / 铰链分开；false = 平板的普通两栏
     */
    data class Split(
        val vertical: Boolean,
        val first: Dp,
        val gap: Dp,
        val second: Dp?,
        val fold: Boolean,
    ) : BvPaneLayout
}

/**
 * 算出当前窗口该怎么分栏：
 * - 折叠边 / 铰链把窗口分开，且两侧都不小于 [minPane]：按折叠边分；
 * - 平板布局且给了 [tabletFirst]：左栏固定 [tabletFirst] 宽；
 * - 其余（手机、折叠屏外屏、电视、任一侧太窄）：单栏。
 */
@Composable
fun rememberBvPaneLayout(minPane: Dp = 300.dp, tabletFirst: Dp? = null): BvPaneLayout {
    val profile = LocalDeviceProfile.current
    if (profile.isTv) return BvPaneLayout.Single
    val fold = rememberFoldPanes()?.takeIf { it.isUsable(if (it.vertical) minPane else 240.dp) }
    return remember(fold, profile, tabletFirst) {
        when {
            fold != null -> BvPaneLayout.Split(
                vertical = fold.vertical,
                first = fold.first,
                gap = fold.hinge,
                second = fold.second,
                fold = true,
            )

            profile.layout == DeviceLayout.Tablet && tabletFirst != null -> BvPaneLayout.Split(
                vertical = true,
                first = tabletFirst,
                gap = 0.dp,
                second = null,
                fold = false,
            )

            else -> BvPaneLayout.Single
        }
    }
}

/** 当前内容所在那一栏在窗口里的范围（px）。弹层只在这一范围里显示；null 表示整个窗口。 */
val LocalBvPaneBounds = compositionLocalOf<Rect?> { null }

/** 窗口里最后一次按下的位置（px），由应用外壳的根节点记录。 */
private var lastTouch: Offset? = null

fun Modifier.trackLastTouch(): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        lastTouch = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
    }
}

/**
 * 弹层该待在哪一栏。页面用 [BvTwoPane] 分栏时就是所在的那一栏；没分栏或自己分栏的页面，
 * 窗口又被折叠边 / 铰链隔开时：左右分按最后一次触摸落在哪边算，上下分一律放下半屏。
 * 只在打开弹层时算一次，之后在弹层里点别处不会让它跳到另一边。
 */
@Composable
internal fun rememberOverlayPane(): Rect? {
    LocalBvPaneBounds.current?.let { return it }
    val fold = LocalWindowFold.current?.takeIf { it.separating } ?: return null
    if (rememberFoldPanes()?.isUsable(200.dp) != true) return null
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    return remember(fold, window) {
        with(density) {
            val start = fold.start.toPx()
            val end = start + fold.thickness.toPx()
            when {
                !fold.isVertical -> Rect(0f, end, window.width.toFloat(), window.height.toFloat())
                (lastTouch?.x ?: 0f) < start -> Rect(0f, 0f, start, window.height.toFloat())
                else -> Rect(end, 0f, window.width.toFloat(), window.height.toFloat())
            }
        }
    }
}

/**
 * 贴着窗口底部的提示条左右各让多少，才能只待在 [rememberOverlayPane] 那一栏里；
 * 居中摆会压在铰链上，双面屏看不见。没有折叠边隔开时返回 null。
 */
@Composable
internal fun rememberOverlayPanePadding(): PaddingValues? {
    val pane = rememberOverlayPane() ?: return null
    val width = LocalWindowInfo.current.containerSize.width
    return with(LocalDensity.current) {
        PaddingValues.Absolute(
            left = pane.left.toDp(),
            right = (width - pane.right).coerceAtLeast(0f).toDp(),
        )
    }
}

/**
 * 两栏骨架。折叠边 / 铰链所在的区域一律留空，两栏各滚各的。
 *
 * 折叠边分出的栏里：
 * - [LocalDeviceProfile] 改成这一栏自己的宽度档位（不到 600dp 就按手机排），所以手机版的组合可以直接放进来；
 * - [LocalWindowFold] 置空，里面的页面不会再分一次；
 * - [LocalBvPaneBounds] 是这一栏的范围，`BvOverlay` 的弹层只出现在点开它的那一栏。
 */
@Composable
fun BvTwoPane(
    layout: BvPaneLayout.Split,
    modifier: Modifier = Modifier,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
) {
    if (layout.vertical) {
        Row(modifier.fillMaxSize()) {
            BvPane(layout.fold, layout.first, Modifier.width(layout.first).fillMaxHeight(), first)
            if (layout.gap > 0.dp) Spacer(Modifier.width(layout.gap))
            BvPane(
                layout.fold,
                layout.second,
                if (layout.second != null) Modifier.width(layout.second).fillMaxHeight()
                else Modifier.weight(1f).fillMaxHeight(),
                second,
            )
        }
    } else {
        Column(modifier.fillMaxSize()) {
            BvPane(layout.fold, null, Modifier.height(layout.first).fillMaxWidth(), first)
            if (layout.gap > 0.dp) Spacer(Modifier.height(layout.gap))
            BvPane(layout.fold, null, Modifier.weight(1f).fillMaxWidth(), second)
        }
    }
}

@Composable
private fun BvPane(fold: Boolean, width: Dp?, modifier: Modifier, content: @Composable () -> Unit) {
    if (!fold) {
        Box(modifier) { content() }
        return
    }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val profile = LocalDeviceProfile.current
    val paneProfile = remember(profile, width) {
        when {
            width == null -> profile
            width < 600.dp -> profile.copy(width = WidthClass.Compact, layout = DeviceLayout.Phone)
            width < 840.dp -> profile.copy(width = WidthClass.Medium, layout = DeviceLayout.Phone)
            else -> profile
        }
    }
    Box(modifier.onGloballyPositioned { bounds = it.boundsInWindow() }) {
        CompositionLocalProvider(
            LocalBvPaneBounds provides bounds,
            LocalDeviceProfile provides paneProfile,
            LocalWindowFold provides null,
        ) { content() }
    }
}
