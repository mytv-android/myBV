package com.github.mytv.bv.ui.feature.favorite

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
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
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.feature.timeline.SubGridSpec
import com.github.mytv.bv.ui.feature.timeline.SubPageGrid
import com.github.mytv.bv.viewmodel.user.FavoriteViewModel
import dev.aaa1115910.biliapi.entity.FavoriteFolderMetadata

/** 切换收藏夹 */
private fun FavoriteViewModel.selectFolder(folder: FavoriteFolderMetadata) {
    if (currentFavoriteFolderMetadata?.id == folder.id) return
    currentFavoriteFolderMetadata = folder
    favorites.clear()
    resetPageNumber()
    updateFolderItems(force = true)
}

/**
 * 「我的」平板右栏里的收藏。只看和取消收藏单个，整理收藏夹到完整的页面里做。
 *
 * @param onManage 打开完整的收藏页
 */
@Composable
internal fun FavoriteContent(
    vm: FavoriteViewModel,
    grid: SubGridSpec,
    chipsPadding: PaddingValues,
    onOpen: (VideoCardData) -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val folders = vm.favoriteFolderMetadataList
    val current = vm.currentFavoriteFolderMetadata
    var removing by remember { mutableStateOf<VideoCardData?>(null) }

    Column(modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = chipsPadding,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "manage", contentType = "manage") {
                BvChip(
                    text = stringResource(R.string.library_manage),
                    selected = false,
                    icon = painterResource(R.drawable.ic_open_in_new_24),
                    onClick = onManage,
                )
            }
            itemsIndexed(folders, key = { index, folder -> safeLazyKey(folder.id, index) }, contentType = { _, _ -> "folder" }) { _, folder ->
                BvChip(
                    text = folder.title,
                    selected = current?.id == folder.id,
                    onClick = { vm.selectFolder(folder) },
                )
            }
        }
        SubPageGrid(
            list = vm.favorites,
            grid = grid,
            loading = vm.updatingFolders || vm.updatingFolderItems,
            noMore = !vm.updatingFolderItems,
            modifier = Modifier.weight(1f),
            onLoadMore = { vm.updateFolderItems() },
            onRetry = if (current != null) {
                {
                    vm.favorites.clear()
                    vm.updateFolderItems(force = true)
                }
            } else null,
            emptyMessage = stringResource(
                if (folders.isEmpty()) R.string.favorite_no_folder else R.string.favorite_empty
            ),
            itemKey = { it.avid },
        ) { _, card, itemModifier ->
            val remove = stringResource(R.string.favorite2_unfavorite)
            VideoCard(
                data = card,
                onClick = { onOpen(card) },
                modifier = itemModifier,
                menuActions = {
                    listOf(BvAction(remove, R.drawable.ic_delete_24, danger = true, onClick = { removing = card }))
                },
            )
        }
    }

    removing?.let { target ->
        BvConfirmDialog(
            title = stringResource(R.string.favorite_delete_confirm_title),
            text = stringResource(R.string.favorite_delete_confirm_text, target.title),
            confirmText = stringResource(R.string.favorite2_unfavorite),
            onConfirm = { vm.deleteFavorite(target) },
            onDismiss = { removing = null },
        )
    }
}
