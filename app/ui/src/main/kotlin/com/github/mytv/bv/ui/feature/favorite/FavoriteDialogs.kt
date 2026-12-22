package com.github.mytv.bv.ui.feature.favorite

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.feature.library.ReorderSheet
import com.github.mytv.bv.viewmodel.user.FavTab
import com.github.mytv.bv.viewmodel.user.FavoriteLibraryViewModel
import dev.aaa1115910.biliapi.entity.favorite.FavFolder
import dev.aaa1115910.biliapi.entity.favorite.FavResource
import dev.aaa1115910.biliapi.entity.favorite.FavResourceKind

@Composable
internal fun FavoriteDialogs(actions: FavoriteActions) {
    val vm = actions.vm
    val close: () -> Unit = { actions.sheet = null }
    when (val sheet = actions.sheet) {
        null -> Unit
        FavSheet.NewFolder -> NewFolderSheet(vm, close)
        FavSheet.SortFolders -> ReorderSheet(
            title = stringResource(R.string.favorite2_sort_folders),
            subtitle = stringResource(R.string.favorite2_sort_folders_hint),
            items = vm.folders,
            keyOf = { it.id },
            labelOf = { it.title },
            pinned = if (vm.folders.firstOrNull()?.isDefault == true) 1 else 0,
            onSave = actions::saveFolderOrder,
            onDismiss = close,
        )

        is FavSheet.FolderMenu -> FolderMenu(sheet.folder, actions, close)
        is FavSheet.EditFolder -> FolderEditSheet(
            folder = sheet.folder,
            onDismiss = close,
            save = { account, before, draft ->
                vm.editFolder(account, before ?: sheet.folder, draft.title, draft.intro, draft.isPrivate)
            },
        )

        is FavSheet.DeleteFolder -> BvConfirmDialog(
            title = stringResource(R.string.favorite2_delete_folder_title, sheet.folder.title),
            text = stringResource(R.string.favorite2_delete_folder_text, sheet.folder.count),
            confirmText = stringResource(R.string.favorite2_delete_folder_confirm, sheet.folder.count),
            onConfirm = { actions.deleteFolder(sheet.folder) },
            onDismiss = close,
        )

        is FavSheet.CleanInvalid -> {
            val loaded = if (vm.current?.id == sheet.folder.id) vm.resources.items.count { it.invalid } else 0
            BvConfirmDialog(
                title = stringResource(R.string.favorite2_clean_invalid),
                text = stringResource(R.string.favorite2_clean_invalid_text, sheet.folder.title) +
                    if (loaded > 0) stringResource(R.string.favorite2_clean_invalid_loaded, loaded) else "",
                confirmText = stringResource(R.string.favorite2_clean_invalid_confirm),
                onConfirm = { actions.cleanInvalid(sheet.folder) },
                onDismiss = close,
            )
        }

        is FavSheet.SortItems -> {
            val before = remember { vm.resources.items }
            ReorderSheet(
                title = stringResource(R.string.favorite2_sort_items),
                subtitle = stringResource(R.string.favorite2_sort_items_hint, before.size),
                items = before,
                keyOf = { it.key },
                labelOf = { it.title },
                onSave = { actions.saveItemOrder(sheet.folder, before, it) },
                onDismiss = close,
            )
        }

        is FavSheet.ItemMenu -> ItemMenu(sheet.item, actions, close)
        is FavSheet.Transfer -> TransferSheet(sheet, actions, close)
        is FavSheet.PickFolders -> FavoritePickSheet(
            aid = sheet.aid,
            onDismiss = close,
            onChanged = { actions.onFoldersPicked() },
        )

        is FavSheet.DeleteNote -> BvConfirmDialog(
            title = stringResource(R.string.favorite2_note_delete_title),
            text = stringResource(R.string.favorite2_note_delete_text, sheet.note.title),
            confirmText = stringResource(R.string.favorite2_note_delete),
            onConfirm = { actions.deleteNote(sheet.note) },
            onDismiss = close,
        )

        is FavSheet.SeasonMenu -> SimpleMenu(
            title = sheet.season.title,
            remove = if (sheet.tab == FavTab.Cinema) R.string.favorite2_unfollow_cinema else R.string.favorite2_unfollow,
            onOpen = { actions.openSeason(sheet.season.seasonId) },
            onRemove = { actions.unfollow(sheet.tab, sheet.season) },
            onDismiss = close,
        )

        is FavSheet.ArticleMenu -> SimpleMenu(
            title = sheet.article.content,
            remove = R.string.favorite2_unfavorite,
            onOpen = { actions.openArticle(sheet.article) },
            onRemove = { actions.removeArticle(sheet.article) },
            onDismiss = close,
        )

        is FavSheet.NoteMenu -> SimpleMenu(
            title = sheet.note.title,
            remove = R.string.favorite2_note_delete,
            onOpen = { actions.openNote(sheet.note) },
            onRemove = { actions.sheet = FavSheet.DeleteNote(sheet.note) },
            onDismiss = close,
        )

        is FavSheet.TopicMenu -> SimpleMenu(
            title = sheet.topic.name,
            remove = R.string.favorite2_unfavorite,
            onOpen = { actions.openTopic(sheet.topic) },
            onRemove = { actions.removeTopic(sheet.topic) },
            onDismiss = close,
        )

        is FavSheet.SubscriptionMenu -> SimpleMenu(
            title = sheet.item.title,
            remove = R.string.favorite2_unsubscribe,
            onOpen = { actions.openSubscription(sheet.item) },
            onRemove = { actions.unsubscribe(sheet.item) },
            onDismiss = close,
        )
    }
}

@Composable
private fun NewFolderSheet(vm: FavoriteLibraryViewModel, onDismiss: () -> Unit) {
    FolderEditSheet(
        folder = null,
        onDismiss = onDismiss,
        save = { account, _, draft -> vm.createFolder(account, draft.title, draft.intro, draft.isPrivate) },
    )
}

/** 复制到、移动到：可以当场新建一个夹 */
@Composable
private fun TransferSheet(request: FavSheet.Transfer, actions: FavoriteActions, onDismiss: () -> Unit) {
    val vm = actions.vm
    var creating by remember { mutableStateOf(false) }
    FolderTargetSheet(
        title = stringResource(if (request.move) R.string.favorite2_move else R.string.favorite2_copy),
        count = request.keys.size,
        folders = vm.folders.filter { it.id != request.from.id },
        onCreate = { creating = true },
        onPick = { actions.transfer(request, it) },
        onDismiss = onDismiss,
    )
    if (creating) NewFolderSheet(vm) { creating = false }
}

/** 只有「打开」和「拿掉」两项的菜单 */
@Composable
private fun SimpleMenu(
    title: String,
    remove: Int,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    BvActionMenu(
        title = title,
        onDismiss = onDismiss,
        actions = listOf(
            BvAction(stringResource(R.string.library_open), R.drawable.ic_open_in_new_24, onClick = onOpen),
            BvAction(stringResource(remove), R.drawable.ic_delete_24, danger = true, onClick = onRemove),
        ),
    )
}

/** 长按一个收藏夹，或者点夹名旁边的更多 */
@Composable
private fun FolderMenu(folder: FavFolder, actions: FavoriteActions, onDismiss: () -> Unit) {
    val vm = actions.vm
    val context = LocalContext.current
    val mine = vm.isMine(folder)
    val opened = vm.current?.id == folder.id && !vm.everywhere
    val items = buildList {
        if (!opened) {
            add(
                BvAction(
                    label = stringResource(R.string.library_open),
                    icon = R.drawable.ic_folder_open_24,
                    onClick = { actions.openFolder(folder) },
                )
            )
        }
        if (opened) {
            add(
                BvAction(
                    label = stringResource(R.string.library_play_all),
                    icon = R.drawable.ic_play_arrow_24,
                    onClick = { actions.play(null) },
                )
            )
            add(
                BvAction(
                    label = stringResource(R.string.common_multi_select),
                    icon = R.drawable.ic_select_all_24,
                    enabled = vm.resources.items.isNotEmpty(),
                    onClick = { actions.selection.enter() },
                )
            )
            if (actions.canSortItems(folder)) {
                add(
                    BvAction(
                        label = stringResource(R.string.favorite2_sort_items),
                        icon = R.drawable.ic_swap_vert_24,
                        onClick = { actions.sheet = FavSheet.SortItems(folder) },
                    )
                )
            }
        }
        if (mine) {
            add(
                BvAction(
                    label = stringResource(R.string.favorite2_edit),
                    icon = R.drawable.ic_edit_24,
                    onClick = { actions.sheet = FavSheet.EditFolder(folder) },
                )
            )
            if (vm.folders.size > 2) {
                add(
                    BvAction(
                        label = stringResource(R.string.favorite2_sort_folders),
                        icon = R.drawable.ic_sort_24,
                        onClick = { actions.sheet = FavSheet.SortFolders },
                    )
                )
            }
            add(
                BvAction(
                    label = stringResource(R.string.favorite2_clean_invalid),
                    icon = R.drawable.ic_block_24,
                    onClick = { actions.sheet = FavSheet.CleanInvalid(folder) },
                )
            )
            if (!folder.isDefault) {
                add(
                    BvAction(
                        label = stringResource(R.string.favorite2_delete_folder),
                        icon = R.drawable.ic_delete_24,
                        danger = true,
                        onClick = { actions.sheet = FavSheet.DeleteFolder(folder) },
                    )
                )
            }
        }
    }
    BvActionMenu(actions = items, onDismiss = onDismiss, title = folder.title, subtitle = context.folderSubtitle(folder))
}

/** 长按夹里的一条 */
@Composable
private fun ItemMenu(item: FavResource, actions: FavoriteActions, onDismiss: () -> Unit) {
    val vm = actions.vm
    val context = LocalContext.current
    val folder = vm.current?.takeIf { vm.isMine(it) && !vm.everywhere }
    val video = item.kind == FavResourceKind.Video && !item.invalid
    val ui = context.favoriteUi(item)
    val items = buildList {
        if (actions.canPlay(item)) {
            add(
                BvAction(
                    label = stringResource(R.string.favorite2_play_from_here),
                    icon = R.drawable.ic_play_arrow_24,
                    onClick = { actions.play(item) },
                )
            )
        }
        if (!item.invalid) {
            add(
                BvAction(
                    label = stringResource(R.string.library_open),
                    icon = R.drawable.ic_open_in_new_24,
                    onClick = { actions.open(item) },
                )
            )
        }
        if (video) {
            add(
                BvAction(
                    label = stringResource(R.string.library_toview),
                    icon = R.drawable.ic_watch_later_24,
                    onClick = { actions.addToView(listOf(item)) },
                )
            )
            add(
                BvAction(
                    label = stringResource(R.string.favorite2_change_folders),
                    icon = R.drawable.ic_folder_24,
                    onClick = { actions.sheet = FavSheet.PickFolders(item.id) },
                )
            )
        }
        if (item.authorMid > 0L && item.kind != FavResourceKind.Episode && !item.invalid) {
            add(
                BvAction(
                    label = stringResource(R.string.library_open_up),
                    icon = R.drawable.ic_person_outlined_24,
                    onClick = { actions.openUp(item.authorMid) },
                )
            )
        }
        add(
            BvAction(
                label = stringResource(R.string.common_multi_select),
                icon = R.drawable.ic_select_all_24,
                onClick = { actions.selection.enter(item.key) },
            )
        )
        if (folder != null) {
            add(
                BvAction(
                    label = stringResource(R.string.favorite2_copy),
                    icon = R.drawable.ic_content_copy_24,
                    onClick = { actions.sheet = FavSheet.Transfer(false, folder, listOf(item.key)) },
                )
            )
            add(
                BvAction(
                    label = stringResource(R.string.favorite2_move),
                    icon = R.drawable.ic_move_item_24,
                    onClick = { actions.sheet = FavSheet.Transfer(true, folder, listOf(item.key)) },
                )
            )
            add(
                BvAction(
                    label = stringResource(R.string.favorite2_unfavorite),
                    icon = R.drawable.ic_delete_24,
                    danger = true,
                    onClick = { actions.remove(folder, listOf(item.key)) },
                )
            )
        }
    }
    BvActionMenu(actions = items, onDismiss = onDismiss, title = ui.title, subtitle = ui.meta)
}
