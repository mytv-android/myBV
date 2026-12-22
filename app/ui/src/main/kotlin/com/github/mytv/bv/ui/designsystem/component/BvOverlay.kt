package com.github.mytv.bv.ui.designsystem.component

import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.LocalBvPaneBounds
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.findActivity
import com.github.mytv.bv.ui.designsystem.adaptive.rememberOverlayPane
import com.github.mytv.bv.ui.designsystem.adaptive.WidthClass
import com.github.mytv.bv.ui.designsystem.theme.BvType
import android.view.KeyEvent as AndroidKeyEvent

/** 只在用遥控器或键盘操作时自动聚焦，见 [BvOverlay] */
val overlayFocusOnKeys: Boolean
    @Composable @ReadOnlyComposable
    get() = LocalDeviceProfile.current.input == BvInputMode.DPad

/** 弹层怎么摆。Auto：窄的从底部升起，宽的居中；电视一律靠右的整高面板。 */
enum class BvOverlayStyle { Auto, Center }

/**
 * 弹层外壳，全 App 的菜单、确认框、面板、输入框共用，五种设备各摆各的位置：
 * - 手机、折叠屏外屏、折叠屏 / 双面屏的某一栏：贴着那一栏的底部升起，不盖到另一栏；
 * - 平板：居中，最宽 [maxWidth]；
 * - 电视：右侧整高面板，[BvOverlayStyle.Center] 时居中。
 *
 * 内容超高时要自己滚动。第一个可聚焦项自动得到焦点；打开它的那次长按的抬起会被吞掉。
 *
 * @param autoFocus 触屏上按钮不能聚焦，第一个可聚焦的就是输入框，键盘会跟着弹出来。
 * 输入框不是主角的弹层传 [overlayFocusOnKeys]
 */
@Composable
fun BvOverlay(
    onDismiss: () -> Unit,
    style: BvOverlayStyle = BvOverlayStyle.Auto,
    maxWidth: Dp = 520.dp,
    tvWidth: Dp = 400.dp,
    dismissOnOutside: Boolean = true,
    autoFocus: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val profile = LocalDeviceProfile.current
    val density = LocalDensity.current
    val pane = rememberOverlayPane()
    val host = LocalView.current
    val dismiss by rememberUpdatedState(onDismiss)
    val tv = profile.isTv
    val sheet = !tv && style == BvOverlayStyle.Auto &&
        (profile.width == WidthClass.Compact || pane != null)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            // 只压暗一栏时另一栏还是原来的亮度，系统栏图标要跟着页面，不能用弹窗默认的白色
            val page = host.context.findActivity()?.window
            if (pane != null && window != null && page != null) {
                val bars = WindowCompat.getInsetsController(page, page.decorView)
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = bars.isAppearanceLightStatusBars
                    isAppearanceLightNavigationBars = bars.isAppearanceLightNavigationBars
                }
            }
        }
        // 弹窗是独立窗口，电视密度要重新注入
        CompositionLocalProvider(LocalDensity provides density, LocalBvPaneBounds provides pane) {
            val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
            val guard = remember { InitialKeyUpGuard().apply { arm() } }
            val focus = remember { FocusRequester() }
            if (autoFocus) {
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    withFrameNanos { }
                    runCatching { focus.requestFocus(FocusDirection.Enter) }
                }
            }
            Box(Modifier.fillMaxSize()) {
                // 另一栏没有压暗，点它同样算点了弹层外面
                if (pane != null && dismissOnOutside) {
                    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
                }
                val area = if (pane != null) {
                    with(density) {
                        Modifier
                            .absoluteOffset(pane.left.toDp(), pane.top.toDp())
                            .size(pane.width.toDp(), pane.height.toDp())
                    }
                } else Modifier.fillMaxSize()
                Box(area) {
                    AnimatedVisibility(shown, enter = fadeIn(), exit = fadeOut()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = .5f))
                                // 遮罩不能抢方向键焦点
                                .focusProperties { canFocus = false }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    enabled = dismissOnOutside,
                                    onClick = onDismiss,
                                )
                        )
                    }
                    val alignment = when {
                        tv && style == BvOverlayStyle.Auto -> Alignment.CenterEnd
                        sheet -> Alignment.BottomCenter
                        else -> Alignment.Center
                    }
                    AnimatedVisibility(
                        shown,
                        modifier = Modifier
                            .align(alignment)
                            .imePadding(),
                        enter = when (alignment) {
                            Alignment.CenterEnd -> slideInHorizontally { it / 3 } + fadeIn()
                            Alignment.BottomCenter -> slideInVertically { it / 3 } + fadeIn()
                            else -> fadeIn()
                        },
                        exit = fadeOut(),
                    ) {
                        val shape = when (alignment) {
                            Alignment.CenterEnd -> RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)
                            Alignment.BottomCenter -> RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                            else -> RoundedCornerShape(28.dp)
                        }
                        val size = when (alignment) {
                            Alignment.CenterEnd -> Modifier.width(tvWidth).fillMaxHeight()
                            Alignment.BottomCenter -> Modifier.fillMaxWidth().heightIn(max = 640.dp)
                            else -> Modifier
                                .padding(24.dp)
                                .widthIn(min = 280.dp, max = maxWidth)
                                .fillMaxWidth()
                                .heightIn(max = 640.dp)
                        }
                        CompositionLocalProvider(
                            LocalContentColor provides MaterialTheme.colorScheme.onSurface
                        ) {
                            Column(
                                size
                                    .clip(shape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        enabled = !tv,
                                        onClick = {},
                                    )
                                    .onPreviewKeyEvent { guard.consume(it) }
                                    .then(if (alignment == Alignment.BottomCenter) Modifier.navigationBarsPadding() else Modifier)
                                    .padding(
                                        horizontal = if (tv) 24.dp else 20.dp,
                                        vertical = if (tv) 27.dp else 0.dp,
                                    )
                                    .focusRequester(focus)
                                    .focusGroup(),
                            ) {
                                if (alignment == Alignment.BottomCenter) {
                                    Box(
                                        Modifier
                                            .padding(vertical = 12.dp)
                                            .size(32.dp, 4.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.outlineVariant)
                                            .align(Alignment.CenterHorizontally)
                                    )
                                } else if (!tv) Spacer(Modifier.height(20.dp))
                                content()
                                if (!tv) Spacer(Modifier.height(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 弹层顶部：标题 + 说明 + 右侧按钮。 */
@Composable
fun BvOverlayHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = BvType.PanelTitle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    subtitle,
                    style = BvType.Label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke()
    }
}

/** 操作菜单里的一项。[danger] 用错误色；[checked] 非空时右侧打勾表示当前状态。 */
class BvAction(
    val label: String,
    val icon: Int? = null,
    val description: String? = null,
    val danger: Boolean = false,
    val enabled: Boolean = true,
    val checked: Boolean = false,
    /** 点完是否关掉菜单 */
    val closeOnClick: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * 操作菜单：触屏长按、电视长按确认键，打开的都是它。
 * 有破坏性的动作放最后，标 [BvAction.danger]。
 */
@Composable
fun BvActionMenu(
    actions: List<BvAction>,
    onDismiss: () -> Unit,
    title: String? = null,
    subtitle: String? = null,
    header: (@Composable () -> Unit)? = null,
) {
    BvOverlay(onDismiss = onDismiss, maxWidth = 420.dp) {
        if (title != null) BvOverlayHeader(title, subtitle = subtitle)
        header?.invoke()
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                // 滚动容器会裁剪，给第一项和最后一项的焦点框留出位置
                .padding(vertical = if (LocalDeviceProfile.current.isTv) 8.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            actions.forEach { action ->
                val scheme = MaterialTheme.colorScheme
                BvListItem(
                    title = action.label,
                    subtitle = action.description,
                    icon = action.icon?.let { painterResource(it) },
                    iconContainerColor = if (action.danger) scheme.errorContainer else scheme.surfaceContainerHighest,
                    iconContentColor = if (action.danger) scheme.onErrorContainer else scheme.onSurface,
                    onClick = {
                        if (action.enabled) {
                            if (action.closeOnClick) onDismiss()
                            action.onClick()
                        }
                    },
                    trailing = if (action.checked) {
                        {
                            androidx.compose.material3.Icon(
                                painterResource(R.drawable.ic_check_24),
                                contentDescription = stringResource(R.string.common_selected),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else null,
                    focusScale = 1.03f,
                )
            }
        }
    }
}

/**
 * 确认框：只用于不能撤销的操作，[confirmText] 要写明数量，例如「删除 3 条」。
 * 电视上初始焦点在「取消」。
 */
@Composable
fun BvConfirmDialog(
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    danger: Boolean = true,
    dismissText: String = stringResource(R.string.ds_cancel),
    extra: (@Composable () -> Unit)? = null,
) {
    BvOverlay(onDismiss = onDismiss, style = BvOverlayStyle.Center, maxWidth = 420.dp) {
        BvOverlayHeader(title)
        Text(
            text,
            style = BvType.Body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        )
        if (extra != null) {
            Spacer(Modifier.height(12.dp))
            extra()
        }
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            BvButton(text = dismissText, onClick = onDismiss, style = BvButtonStyle.Tonal)
            BvButton(
                text = confirmText,
                onClick = {
                    onDismiss()
                    onConfirm()
                },
                containerColor = if (danger) MaterialTheme.colorScheme.error else null,
                contentColor = if (danger) MaterialTheme.colorScheme.onError else null,
            )
        }
    }
}

/**
 * 吞掉打开弹层那一次长按确认键的抬起，避免焦点落在按钮上时误触发点击。
 * 只在打开后的很短时间内生效，不影响用户随后的确认。
 */
internal class InitialKeyUpGuard {
    private var armedUntil = 0L
    private var downSeen = false

    fun arm() {
        armedUntil = android.os.SystemClock.uptimeMillis() + 1_500L
    }

    fun consume(event: KeyEvent): Boolean {
        val code = event.nativeKeyEvent.keyCode
        val confirm = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
            code == AndroidKeyEvent.KEYCODE_ENTER ||
            code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
        if (!confirm || armedUntil == 0L) return false
        if (android.os.SystemClock.uptimeMillis() > armedUntil) {
            armedUntil = 0L
            return false
        }
        return when (event.type) {
            // 弹层里的第一次新按下：说明长按已经松开，之后全部放行
            KeyEventType.KeyDown -> if (event.nativeKeyEvent.repeatCount == 0) {
                downSeen = true
                armedUntil = 0L
                false
            } else true

            KeyEventType.KeyUp -> {
                armedUntil = 0L
                !downSeen
            }

            else -> false
        }
    }
}
