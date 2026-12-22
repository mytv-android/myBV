package com.github.mytv.bv.ui.designsystem.component

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.focus.horizontalBleed
import com.github.mytv.bv.ui.designsystem.theme.BvType

/** 一组筛选条件；[options] 的第一项是默认值（不算「已选」）。 */
@Immutable
data class BvFilterGroup(
    val id: String,
    val title: String,
    val options: List<BvFilterOption>,
)

@Immutable
data class BvFilterOption(val id: String, val label: String)

/** 当前选择：组 id → 选项 id；没有的组就是默认值。 */
typealias BvFilterSelection = Map<String, String>

fun List<BvFilterGroup>.optionOf(selection: BvFilterSelection, groupId: String): BvFilterOption? {
    val group = firstOrNull { it.id == groupId } ?: return null
    return group.options.firstOrNull { it.id == selection[groupId] } ?: group.options.firstOrNull()
}

/** 已选（非默认）的条件 */
fun List<BvFilterGroup>.activeOptions(selection: BvFilterSelection): List<Pair<BvFilterGroup, BvFilterOption>> =
    mapNotNull { group ->
        val picked = selection[group.id] ?: return@mapNotNull null
        group.options.drop(1).firstOrNull { it.id == picked }?.let { group to it }
    }

private const val MAX_ACTIVE_CHIPS = 4

/**
 * 列表上方的筛选条：「筛选」按钮 + 已选条件（最多四个，点一下取消）。[leading] 放分类标签之类的内容。
 */
@Composable
fun BvFilterBar(
    groups: List<BvFilterGroup>,
    selection: BvFilterSelection,
    onSelectionChange: (BvFilterSelection) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    val active = groups.activeOptions(selection)
    val bleed = if (LocalDeviceProfile.current.isTv) 16.dp else 0.dp
    Row(
        modifier
            .fillMaxWidth()
            .horizontalBleed(bleed)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = bleed)
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        BvChip(
            text = stringResource(R.string.common_filter),
            selected = active.isNotEmpty(),
            onClick = onOpen,
            icon = painterResource(R.drawable.ic_filter_list_24),
        )
        active.take(MAX_ACTIVE_CHIPS).forEach { (group, option) ->
            BvChip(
                text = option.label,
                selected = true,
                onClick = { onSelectionChange(selection - group.id) },
                trailing = {
                    Icon(
                        painterResource(R.drawable.ic_close_24),
                        contentDescription = stringResource(R.string.common_remove_filter),
                        modifier = Modifier.size(14.dp),
                    )
                },
            )
        }
        if (active.size > MAX_ACTIVE_CHIPS) {
            BvChip(text = "+${active.size - MAX_ACTIVE_CHIPS}", selected = true, onClick = onOpen)
        }
    }
}

/**
 * 筛选面板。改动立即生效（边选边看结果数）；[resultCount] 为 null 时按钮只写「完成」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BvFilterSheet(
    groups: List<BvFilterGroup>,
    selection: BvFilterSelection,
    onSelectionChange: (BvFilterSelection) -> Unit,
    onDismiss: () -> Unit,
    resultCount: Int? = null,
    title: String = stringResource(R.string.common_filter),
    extra: (@Composable () -> Unit)? = null,
) {
    BvOverlay(onDismiss = onDismiss, maxWidth = 560.dp, tvWidth = 480.dp) {
        BvOverlayHeader(title)
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            groups.forEach { group ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(group.title, style = BvType.BodyBold, color = MaterialTheme.colorScheme.onSurface)
                    FlowRow(
                        Modifier.focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        group.options.forEachIndexed { index, option ->
                            val picked = selection[group.id]
                            BvChip(
                                text = option.label,
                                selected = if (index == 0) {
                                    picked == null || group.options.none { it.id == picked } || picked == option.id
                                } else picked == option.id,
                                onClick = {
                                    onSelectionChange(
                                        if (index == 0) selection - group.id
                                        else selection + (group.id to option.id)
                                    )
                                },
                            )
                        }
                    }
                }
            }
            extra?.invoke()
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BvButton(
                text = stringResource(R.string.common_reset),
                onClick = { onSelectionChange(emptyMap()) },
                style = BvButtonStyle.Tonal,
                enabled = selection.isNotEmpty(),
            )
            BvButton(
                text = if (resultCount == null) stringResource(R.string.common_done)
                else stringResource(R.string.common_show_results, resultCount),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
