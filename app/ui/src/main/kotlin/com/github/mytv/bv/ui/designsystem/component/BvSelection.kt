package com.github.mytv.bv.ui.designsystem.component

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.theme.BvType

/**
 * 多选状态，历史、收藏、稍后再看、追番、离线缓存共用。[K] 是条目的稳定标识（不要用下标）。
 *
 * 用法：长按卡片 → 操作菜单里的「多选」→ [enter]；[active] 时点卡片走 [toggle]；
 * 顶部放 [BvSelectionHeader]，底部放 [BvSelectionBar]；返回键退出（[rememberBvSelection] 已接好）。
 */
@Stable
class BvSelectionState<K : Any> {
    private val picked = mutableStateMapOf<K, Unit>()

    var active by mutableStateOf(false)
        private set

    val keys: Set<K> get() = picked.keys.toSet()
    val count: Int get() = picked.size

    operator fun contains(key: K): Boolean = picked.containsKey(key)

    fun enter(first: K? = null) {
        active = true
        first?.let { picked[it] = Unit }
    }

    fun toggle(key: K) {
        if (picked.remove(key) == null) picked[key] = Unit
    }

    /** 全选已加载的；已经全选时变成全不选。 */
    fun toggleAll(all: Collection<K>) {
        if (all.all { it in picked }) picked.clear() else all.forEach { picked[it] = Unit }
    }

    /** 列表刷新后，去掉已经不在的条目 */
    fun retain(all: Collection<K>) {
        val alive = all.toSet()
        picked.keys.toList().forEach { if (it !in alive) picked.remove(it) }
    }

    fun exit() {
        active = false
        picked.clear()
    }
}

@Composable
fun <K : Any> rememberBvSelection(): BvSelectionState<K> {
    val state = remember { BvSelectionState<K>() }
    BackHandler(enabled = state.active) { state.exit() }
    return state
}

/** 多选时顶部一行：关闭、「已选 n 项」、全选。 */
@Composable
fun <K : Any> BvSelectionHeader(
    state: BvSelectionState<K>,
    all: Collection<K>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvIconButton(
            icon = painterResource(R.drawable.ic_close_24),
            contentDescription = stringResource(R.string.common_exit_selection),
            onClick = state::exit,
        )
        Text(
            stringResource(R.string.common_selected_count, state.count),
            style = BvType.Section,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        BvButton(
            text = stringResource(
                if (all.isNotEmpty() && all.all { it in state }) R.string.common_select_none
                else R.string.common_select_all
            ),
            onClick = { state.toggleAll(all) },
            style = BvButtonStyle.Tonal,
            height = 36.dp,
            horizontalPadding = 14.dp,
        )
    }
}

/** 多选时底部的动作条。手机贴底；折叠屏放在触发的那一栏底部；平板放右栏底部；电视放列表下方。 */
@Composable
fun BvSelectionBar(
    actions: List<BvAction>,
    modifier: Modifier = Modifier,
) {
    val tv = LocalDeviceProfile.current.isTv
    Row(
        modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surfaceContainer,
                RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            )
            .then(if (tv) Modifier else Modifier.navigationBarsPadding())
            .padding(horizontal = if (tv) 48.dp else 12.dp, vertical = 10.dp)
            .horizontalScroll(rememberScrollState())
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEach { action ->
            BvButton(
                text = action.label,
                icon = action.icon?.let { painterResource(it) },
                onClick = action.onClick,
                enabled = action.enabled,
                style = if (action.danger) BvButtonStyle.Filled else BvButtonStyle.Tonal,
                containerColor = if (action.danger) MaterialTheme.colorScheme.error else null,
                contentColor = if (action.danger) MaterialTheme.colorScheme.onError else null,
                horizontalPadding = 16.dp,
            )
        }
    }
}

/** 封面角上的勾选圆点，叠在卡片封面左上角。 */
@Composable
fun BvSelectionMark(selected: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(
                if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = .45f)
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(if (selected) R.drawable.ic_check_24 else R.drawable.ic_radio_button_unchecked_24),
            contentDescription = if (selected) stringResource(R.string.common_selected) else null,
            tint = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
            modifier = Modifier.size(18.dp),
        )
    }
}
