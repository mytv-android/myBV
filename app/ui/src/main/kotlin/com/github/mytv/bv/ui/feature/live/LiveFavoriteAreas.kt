package com.github.mytv.bv.ui.feature.live

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.viewmodel.live.LiveHomeViewModel
import dev.aaa1115910.biliapi.entity.live.LiveFavoriteArea

private val RowHeight = 56.dp

/** 账号里的常用分区，点一个直接看。没登录时不显示。 */
@Composable
internal fun LiveFavoriteRow(
    vm: LiveHomeViewModel,
    login: Boolean,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    LaunchedEffect(login) { vm.loadFavoriteAreas(login) }
    if (!login) return
    val messages = LocalBvMessages.current
    val gone = stringResource(R.string.live_area_favorite_gone)
    val areas = vm.favoriteAreas
    var editing by remember { mutableStateOf(false) }
    LazyRow(
        modifier.focusGroup(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "title") {
            Text(
                stringResource(R.string.live_area_favorite),
                style = BvType.Label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (areas != null) {
            items(areas, key = { it.id }) { area ->
                BvChip(
                    text = area.name,
                    selected = area.id == vm.selectedAreaId,
                    onClick = {
                        if (vm.areaParents.isEmpty()) vm.ensureAreaList()
                        else if (!vm.openArea(area)) messages.show(gone)
                    },
                )
            }
            item(key = "edit") {
                BvChip(
                    text = stringResource(R.string.live_area_favorite_edit),
                    selected = false,
                    onClick = { editing = true },
                    icon = painterResource(R.drawable.ic_edit_24),
                )
            }
        } else if (vm.favoriteError != null) {
            item(key = "retry") {
                BvChip(
                    text = stringResource(R.string.live_area_favorite_failed),
                    selected = false,
                    onClick = { vm.loadFavoriteAreas(login, force = true) },
                    icon = painterResource(R.drawable.ic_refresh_24),
                )
            }
        }
    }
    if (editing && areas != null) LiveFavoriteEditor(vm, areas, onDismiss = { editing = false })
}

/** 增减和排序，点“保存”才提交；没保存就关会先问一句。 */
@Composable
private fun LiveFavoriteEditor(vm: LiveHomeViewModel, initial: List<LiveFavoriteArea>, onDismiss: () -> Unit) {
    val gate = LocalWriteGate.current
    val tv = LocalDeviceProfile.current.isTv
    val state = rememberLazyListState()
    // 打开时线上的样子，保存前拿它和最新的比
    var before by remember { mutableStateOf(initial) }
    val order = remember { initial.toMutableStateList() }
    var parent by remember { mutableIntStateOf(vm.selectedParent) }
    var dragged by remember { mutableStateOf<Int?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    var saving by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val saved = stringResource(R.string.live_area_favorite_saved)

    fun changed() = order.map { it.id } != before.map { it.id }
    fun close() {
        if (changed()) asking = true else onDismiss()
    }

    fun move(from: Int, to: Int) {
        if (from !in order.indices || to !in order.indices || from == to) return
        // 不让列表跟着被挪走的那一项滚
        state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
        order.add(to, order.removeAt(from))
    }

    fun save() {
        if (saving) return
        if (!changed()) {
            onDismiss()
            return
        }
        saving = true
        val after = order.toList()
        val base = before
        gate.run(
            success = saved,
            onResult = { failure ->
                saving = false
                val latest = vm.favoriteAreas
                if (failure == null) {
                    onDismiss()
                } else if (latest != null && latest != base) {
                    // 别的设备改过：换成最新的，让用户在它上面重新改
                    before = latest
                    order.clear()
                    order.addAll(latest)
                }
            },
        ) { account -> vm.saveFavoriteAreas(account, base, after) }
    }

    BvOverlay(onDismiss = { close() }, dismissOnOutside = false, maxWidth = 560.dp, tvWidth = 480.dp) {
        BvOverlayHeader(
            stringResource(R.string.live_area_favorite_title),
            subtitle = stringResource(
                if (tv) R.string.live_area_favorite_hint_tv else R.string.live_area_favorite_hint
            ),
        )
        LazyColumn(
            Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .focusGroup(),
            state = state,
        ) {
            if (order.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.live_area_favorite_empty),
                        modifier = Modifier.padding(vertical = 16.dp),
                        style = BvType.Body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            itemsIndexed(order, key = { _, area -> "favorite-${area.id}" }) { index, area ->
                val current by rememberUpdatedState(index)
                val lifted = dragged == area.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(RowHeight)
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer { translationY = if (dragged == area.id) offset else 0f }
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (lifted) MaterialTheme.colorScheme.surfaceContainerHighest
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                        .padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        area.name,
                        modifier = Modifier.weight(1f),
                        style = BvType.Body,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // 电视上按钮变灰会丢焦点，到头时点了不动就行
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_keyboard_arrow_up_24),
                        contentDescription = stringResource(R.string.live_area_favorite_up),
                        onClick = { move(current, current - 1) },
                        enabled = tv || index > 0,
                    )
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_keyboard_arrow_down_24),
                        contentDescription = stringResource(R.string.live_area_favorite_down),
                        onClick = { move(current, current + 1) },
                        enabled = tv || index < order.lastIndex,
                    )
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_close_24),
                        contentDescription = stringResource(R.string.live_area_favorite_remove),
                        onClick = { order.removeAll { it.id == area.id } },
                    )
                    if (!tv) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .pointerInput(area.id) {
                                    val height = RowHeight.toPx()
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            dragged = area.id
                                            offset = 0f
                                        },
                                        onDragEnd = { dragged = null },
                                        onDragCancel = { dragged = null },
                                    ) { change, amount ->
                                        change.consume()
                                        offset += amount
                                        val at = order.indexOfFirst { it.id == area.id }
                                        if (offset > height / 2 && at in 0 until order.lastIndex) {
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
                                contentDescription = stringResource(R.string.live_area_favorite_drag),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (vm.areaParents.isNotEmpty()) {
                item(key = "parents") {
                    LiveChipRow(
                        names = vm.areaParents.map { it.name },
                        selected = parent,
                        onSelect = { parent = it },
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                }
            }
            val group = vm.areaParents.getOrNull(parent)
            if (group != null) {
                items(
                    group.list.distinctBy { it.id }.chunked(AREA_COLUMNS),
                    key = { row -> "area-${row.first().id}" },
                ) { row ->
                    Row(
                        Modifier.padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEach { child ->
                            val chosen = order.any { it.id == child.id }
                            BvChip(
                                text = child.name,
                                selected = chosen,
                                onClick = {
                                    if (chosen) {
                                        order.removeAll { it.id == child.id }
                                    } else {
                                        order.add(LiveFavoriteArea(child.id, child.name, group.id, group.name))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(AREA_COLUMNS - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            BvButton(
                text = stringResource(R.string.ds_cancel),
                onClick = { close() },
                style = BvButtonStyle.Tonal,
            )
            BvButton(text = stringResource(R.string.common_save), onClick = { save() })
        }
    }
    if (asking) {
        BvConfirmDialog(
            title = stringResource(R.string.live_area_favorite_discard_title),
            text = stringResource(R.string.live_area_favorite_discard_text),
            confirmText = stringResource(R.string.live_area_favorite_discard),
            onConfirm = onDismiss,
            onDismiss = { asking = false },
            dismissText = stringResource(R.string.live_area_favorite_keep),
        )
    }
}

private const val AREA_COLUMNS = 3
