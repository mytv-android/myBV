package com.github.mytv.bv.ui.feature.toview

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.carddata.VideoCardData
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.VideoCard
import com.github.mytv.bv.ui.feature.home.toContinueItem
import com.github.mytv.bv.ui.feature.timeline.SubGridSpec
import com.github.mytv.bv.ui.feature.timeline.SubPageGrid
import com.github.mytv.bv.ui.feature.timeline.rememberPendingLoad
import com.github.mytv.bv.viewmodel.user.ToViewViewModel

/**
 * 「我的」平板右栏里的稍后再看。只看和移出单个，多选、排序、清理到完整的页面里做。
 *
 * @param onManage 打开完整的稍后再看
 */
@Composable
internal fun ToViewContent(
    vm: ToViewViewModel,
    grid: SubGridSpec,
    onOpen: (VideoCardData) -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pending = rememberPendingLoad()
    val items = vm.histories.toList()
    var removing by remember { mutableStateOf<VideoCardData?>(null) }
    LaunchedEffect(vm) {
        if (vm.histories.isEmpty() && !vm.noMore) vm.update()
    }

    Column(modifier.fillMaxSize()) {
        BvChip(
            stringResource(R.string.library_manage),
            selected = false,
            icon = painterResource(R.drawable.ic_open_in_new_24),
            onClick = onManage,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        SubPageGrid(
            list = items,
            grid = grid,
            // ToViewViewModel 的加载中状态是私有的：列表为空且没加载完时最多按加载中显示一段时间
            loading = items.isEmpty() && !vm.noMore && pending.waiting,
            noMore = vm.noMore,
            modifier = Modifier.weight(1f),
            onRetry = {
                pending.retry()
                vm.update()
            },
            emptyMessage = stringResource(R.string.toview_empty),
            itemKey = { it.avid },
        ) { _, card, itemModifier ->
            val item = remember(card, card.timeString) { card.toContinueItem() }
            val remove = stringResource(R.string.toview_remove)
            VideoCard(
                data = item.card,
                onClick = { onOpen(item.card) },
                modifier = itemModifier,
                progress = item.progress,
                menuActions = {
                    listOf(
                        BvAction(remove, R.drawable.ic_delete_24, danger = true, onClick = { removing = item.card })
                    )
                },
            )
        }
    }

    removing?.let { target ->
        BvConfirmDialog(
            title = stringResource(R.string.toview_delete_confirm_title),
            text = stringResource(R.string.toview_delete_confirm_text, target.title),
            confirmText = stringResource(R.string.toview2_remove_count, 1),
            onConfirm = { vm.deleteToView(target) },
            onDismiss = { removing = null },
        )
    }
}
