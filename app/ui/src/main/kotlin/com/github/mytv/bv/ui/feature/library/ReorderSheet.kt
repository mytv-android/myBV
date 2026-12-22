package com.github.mytv.bv.ui.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.theme.BvType
import kotlinx.coroutines.launch

private val RowHeight = 56.dp

/**
 * 排序：触屏拖右边的把手，或者点上移、下移、置顶；电视用按钮。点「保存」才提交。
 *
 * @param pinned 开头固定不动的条数，不列出来，保存时原样放回最前
 */
@Composable
internal fun <T : Any> ReorderSheet(
    title: String,
    items: List<T>,
    keyOf: (T) -> Any,
    labelOf: (T) -> String,
    onSave: (List<T>) -> Unit,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    pinned: Int = 0,
) {
    val order = remember { items.drop(pinned).toMutableStateList() }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val tv = LocalDeviceProfile.current.isTv
    var dragged by remember { mutableStateOf<Any?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }

    fun move(from: Int, to: Int) {
        if (from !in order.indices || to !in order.indices || from == to) return
        order.add(to, order.removeAt(from))
    }

    // 按钮一次可能挪很远，挪完要看得到
    fun moveAndShow(from: Int, to: Int) {
        move(from, to)
        if (state.layoutInfo.visibleItemsInfo.none { it.index == to }) scope.launch { state.scrollToItem(to) }
    }

    BvOverlay(onDismiss = onDismiss, dismissOnOutside = false) {
        BvOverlayHeader(title, subtitle = subtitle)
        LazyColumn(
            Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .focusGroup(),
            state = state,
        ) {
            itemsIndexed(order, key = { _, item -> keyOf(item) }) { index, item ->
                val key = keyOf(item)
                val current by rememberUpdatedState(index)
                val lifted = dragged == key
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(RowHeight)
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer { translationY = if (dragged == key) offset else 0f }
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (lifted) MaterialTheme.colorScheme.surfaceContainerHighest
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                        .padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        labelOf(item),
                        style = BvType.Body,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_push_pin_24),
                        contentDescription = stringResource(R.string.library_move_top),
                        onClick = { moveAndShow(current, 0) },
                        enabled = tv || index > 0,
                        iconSize = 20.dp,
                    )
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_keyboard_arrow_up_24),
                        contentDescription = stringResource(R.string.library_move_up),
                        onClick = { moveAndShow(current, current - 1) },
                        // 电视上按钮变灰会丢焦点，到头时点了不动就行
                        enabled = tv || index > 0,
                    )
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_keyboard_arrow_down_24),
                        contentDescription = stringResource(R.string.library_move_down),
                        onClick = { moveAndShow(current, current + 1) },
                        enabled = tv || index < order.lastIndex,
                    )
                    if (!tv) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .pointerInput(key) {
                                    val height = RowHeight.toPx()
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            dragged = key
                                            offset = 0f
                                        },
                                        onDragEnd = { dragged = null },
                                        onDragCancel = { dragged = null },
                                    ) { change, amount ->
                                        change.consume()
                                        offset += amount
                                        val at = order.indexOfFirst { keyOf(it) == key }
                                        if (offset > height / 2 && at < order.lastIndex) {
                                            move(at, at + 1)
                                            offset -= height
                                        } else if (offset < -height / 2 && at > 0) {
                                            move(at, at - 1)
                                            offset += height
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_drag_handle_24),
                                contentDescription = stringResource(R.string.library_drag),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            BvButton(
                text = stringResource(R.string.ds_cancel),
                onClick = onDismiss,
                style = BvButtonStyle.Tonal,
            )
            BvButton(
                text = stringResource(R.string.common_save),
                onClick = {
                    val sorted = items.take(pinned) + order
                    onDismiss()
                    if (sorted.map(keyOf) != items.map(keyOf)) onSave(sorted)
                },
            )
        }
    }
}
