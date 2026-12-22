package com.github.mytv.bv.ui.feature.toview

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import androidx.tvprovider.media.tv.TvContractCompat
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.tv.TvLauncherPublisher
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvSelectionState
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.LocalVideoCardActions
import com.github.mytv.bv.ui.designsystem.component.VideoCardActions
import com.github.mytv.bv.ui.designsystem.component.rememberBvSelection
import com.github.mytv.bv.ui.feature.library.MediaUi
import com.github.mytv.bv.ui.feature.library.asClock
import com.github.mytv.bv.ui.feature.library.playDirect
import com.github.mytv.bv.ui.feature.library.removeLater
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.openVideo
import com.github.mytv.bv.viewmodel.user.ToViewLibraryViewModel
import dev.aaa1115910.biliapi.entity.user.ToViewEntry
import dev.aaa1115910.biliapi.repositories.ToViewLibraryRepository.CleanUp
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** 看到哪了 */
internal fun Context.toViewState(entry: ToViewEntry): String = when {
    entry.invalid -> getString(R.string.library_invalid)
    entry.finished -> getString(R.string.library_finished)
    entry.progress > 0 -> getString(R.string.library_watched_to, entry.progress.asClock())
    else -> getString(R.string.toview2_not_watched)
}

internal fun Context.toViewUi(entry: ToViewEntry) = MediaUi(
    title = entry.title.ifBlank { getString(R.string.library_invalid) },
    meta = listOf(toViewState(entry), entry.author).filter { it.isNotBlank() }.joinToString(" · "),
    cover = entry.cover,
    badge = entry.duration.takeIf { it > 0 }?.asClock(),
    tag = if (entry.isPgc) getString(R.string.library_pgc) else null,
    progress = entry.fraction,
    invalid = entry.invalid,
)

internal enum class ToViewSheet { Manage, ClearFinished, ClearInvalid, ClearAll }

/** 稍后再看页的操作和弹层状态 */
@Stable
internal class ToViewActions(
    val vm: ToViewLibraryViewModel,
    val selection: BvSelectionState<Long>,
    private val context: Context,
    private val nav: NavController,
    private val gate: WriteGate,
    private val messages: BvMessages,
    private val cards: VideoCardActions?,
) {
    var menu by mutableStateOf<ToViewEntry?>(null)
    var sheet by mutableStateOf<ToViewSheet?>(null)

    fun open(entry: ToViewEntry) {
        when {
            entry.invalid -> messages.show(context.getString(R.string.toview2_invalid))
            entry.isPgc && entry.epId > 0 -> nav.navigate(SeasonRoute(epId = entry.epId))
            else -> nav.openVideo(entry.aid)
        }
    }

    /** 直接接着上次的位置播，播完接着放列表里的下一个；番剧打开剧集页 */
    fun play(entry: ToViewEntry, fromStart: Boolean = false) {
        if (!canPlay(entry)) return open(entry)
        vm.preparePlayAll(entry)
        nav.playDirect(
            aid = entry.aid,
            cid = entry.cid,
            title = context.getString(R.string.toview_title),
            part = entry.title,
            cover = entry.cover,
            author = entry.author,
            startMs = if (fromStart || entry.finished || entry.progress <= 0) 0L else entry.progress * 1000L,
            vertical = entry.vertical,
        )
    }

    fun canPlay(entry: ToViewEntry) = !entry.invalid && !entry.isPgc && entry.cid > 0L

    fun playAll() {
        val first = vm.preparePlayAll()
        if (first == null) messages.show(context.getString(R.string.library_nothing_to_play)) else play(first)
    }

    fun openUp(entry: ToViewEntry) {
        cards?.openUp(entry.authorMid)
    }

    fun openMenu(entry: ToViewEntry) {
        if (!selection.active) menu = entry
    }

    /** 先从列表里拿掉，提示消失才真的移出 */
    fun remove(aids: Collection<Long>) {
        if (aids.isEmpty()) return
        gate.withLogin { account ->
            messages.removeLater(
                text = context.getString(R.string.toview2_removed, aids.size),
                undoLabel = context.getString(R.string.common_undo),
                list = vm.list,
                keys = aids,
            ) { vm.remove(account, aids) }
            selection.exit()
        }
    }

    fun cleanUp(target: CleanUp) {
        val done = when (target) {
            CleanUp.Finished -> R.string.toview2_finished_cleared
            CleanUp.Invalid -> R.string.toview2_invalid_cleared
            CleanUp.All -> R.string.toview2_all_cleared
        }
        gate.run(success = context.getString(done)) { vm.cleanUp(it, target) }
    }
}

@Composable
internal fun rememberToViewActions(vm: ToViewLibraryViewModel, nav: NavController): ToViewActions {
    val context = LocalContext.current
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val cards = LocalVideoCardActions.current
    val selection = rememberBvSelection<Long>()
    return remember(vm, nav, context, gate, messages, cards, selection) {
        ToViewActions(vm, selection, context, nav, gate, messages, cards)
    }
}

@Composable
internal fun toViewSelectionActions(actions: ToViewActions): List<BvAction> {
    val picked = actions.vm.list.items.map { it.aid }.filter { it in actions.selection }
    return listOf(
        BvAction(
            label = stringResource(R.string.toview2_remove_count, picked.size),
            icon = R.drawable.ic_delete_24,
            danger = true,
            enabled = picked.isNotEmpty(),
            onClick = { actions.remove(picked) },
        ),
    )
}

@Composable
internal fun ToViewDialogs(actions: ToViewActions) {
    val vm = actions.vm
    val pinToLauncher = rememberLauncherChannel()
    actions.menu?.let { EntryMenu(it, actions) }
    val close: () -> Unit = { actions.sheet = null }
    when (actions.sheet) {
        ToViewSheet.Manage -> ManageMenu(actions, pinToLauncher, close)
        ToViewSheet.ClearFinished -> BvConfirmDialog(
            title = stringResource(R.string.toview2_clear_finished_title),
            text = stringResource(R.string.toview2_clear_finished_text, vm.list.items.count { it.finished }),
            confirmText = stringResource(R.string.toview2_clear_finished),
            onConfirm = { actions.cleanUp(CleanUp.Finished) },
            onDismiss = close,
        )

        ToViewSheet.ClearInvalid -> BvConfirmDialog(
            title = stringResource(R.string.toview2_clear_invalid_title),
            text = stringResource(R.string.toview2_clear_invalid_text, vm.list.items.count { it.invalid }),
            confirmText = stringResource(R.string.toview2_clear_invalid),
            onConfirm = { actions.cleanUp(CleanUp.Invalid) },
            onDismiss = close,
        )

        ToViewSheet.ClearAll -> {
            // 正在筛选或搜索时，读到的总数不是全部的
            val whole = vm.keyword.isEmpty() && !vm.unfinishedOnly && vm.total > 0
            BvConfirmDialog(
                title = stringResource(R.string.toview2_clear_all_title),
                text = stringResource(R.string.toview2_clear_all_text),
                confirmText = if (whole) stringResource(R.string.toview2_clear_all_count, vm.total)
                else stringResource(R.string.toview2_clear_all_confirm),
                onConfirm = { actions.cleanUp(CleanUp.All) },
                onDismiss = close,
            )
        }

        null -> Unit
    }
}

/** 长按一个视频 */
@Composable
private fun EntryMenu(entry: ToViewEntry, actions: ToViewActions) {
    val context = LocalContext.current
    val items = buildList {
        if (actions.canPlay(entry)) {
            if (!entry.finished && entry.progress > 0) {
                add(
                    BvAction(
                        label = stringResource(R.string.library_play_from, entry.progress.asClock()),
                        icon = R.drawable.ic_play_arrow_24,
                        description = stringResource(R.string.toview2_play_next_hint),
                        onClick = { actions.play(entry) },
                    )
                )
            }
            add(
                BvAction(
                    label = stringResource(R.string.library_play_start),
                    icon = R.drawable.ic_repeat_24,
                    description = stringResource(R.string.toview2_play_next_hint),
                    onClick = { actions.play(entry, fromStart = true) },
                )
            )
        }
        if (!entry.invalid) {
            add(
                BvAction(
                    label = stringResource(R.string.toview2_open_detail),
                    icon = R.drawable.ic_open_in_new_24,
                    onClick = { actions.open(entry) },
                )
            )
            if (entry.authorMid > 0L && !entry.isPgc) {
                add(
                    BvAction(
                        label = stringResource(R.string.library_open_up),
                        icon = R.drawable.ic_person_outlined_24,
                        onClick = { actions.openUp(entry) },
                    )
                )
            }
        }
        add(
            BvAction(
                label = stringResource(R.string.common_multi_select),
                icon = R.drawable.ic_select_all_24,
                onClick = { actions.selection.enter(entry.aid) },
            )
        )
        add(
            BvAction(
                label = stringResource(R.string.toview_remove),
                icon = R.drawable.ic_delete_24,
                danger = true,
                onClick = { actions.remove(listOf(entry.aid)) },
            )
        )
    }
    BvActionMenu(
        actions = items,
        onDismiss = { actions.menu = null },
        title = entry.title.ifBlank { stringResource(R.string.library_invalid) },
        subtitle = listOf(context.toViewState(entry), entry.author).filter { it.isNotBlank() }.joinToString(" · "),
    )
}

@Composable
private fun ManageMenu(actions: ToViewActions, pinToLauncher: () -> Unit, onDismiss: () -> Unit) {
    val vm = actions.vm
    val hasItems = vm.list.items.isNotEmpty()
    val tv = LocalDeviceProfile.current.isTv
    val items = buildList {
        add(
            BvAction(
                label = stringResource(R.string.common_multi_select),
                icon = R.drawable.ic_select_all_24,
                enabled = hasItems,
                onClick = { actions.selection.enter() },
            )
        )
        add(
            BvAction(
                label = stringResource(R.string.toview2_oldest_first),
                icon = R.drawable.ic_swap_vert_24,
                checked = vm.oldestFirst,
                onClick = { vm.showOldestFirst(!vm.oldestFirst) },
            )
        )
        if (tv) {
            add(
                BvAction(
                    label = stringResource(R.string.toview_add_to_tv_launcher),
                    icon = R.drawable.ic_add_24,
                    onClick = pinToLauncher,
                )
            )
        }
        add(
            BvAction(
                label = stringResource(R.string.toview2_clear_finished),
                icon = R.drawable.ic_check_circle_24,
                onClick = { actions.sheet = ToViewSheet.ClearFinished },
            )
        )
        add(
            BvAction(
                label = stringResource(R.string.toview2_clear_invalid),
                icon = R.drawable.ic_block_24,
                onClick = { actions.sheet = ToViewSheet.ClearInvalid },
            )
        )
        add(
            BvAction(
                label = stringResource(R.string.toview2_clear_all),
                icon = R.drawable.ic_delete_sweep_24,
                danger = true,
                onClick = { actions.sheet = ToViewSheet.ClearAll },
            )
        )
    }
    BvActionMenu(actions = items, onDismiss = onDismiss, title = stringResource(R.string.toview2_manage))
}

/** 把稍后再看加到电视桌面上的一行；系统会先问一次要不要显示 */
@Composable
private fun rememberLauncherChannel(): () -> Unit {
    val publisher: TvLauncherPublisher = koinInject()
    val scope = rememberCoroutineScope()
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) scope.launch { publisher.syncToView(force = true) }
    }
    return {
        scope.launch {
            val status = publisher.ensureToViewChannel() ?: return@launch
            if (status.browsable) {
                publisher.syncToView(force = true)
            } else {
                runCatching {
                    request.launch(
                        Intent(TvContractCompat.ACTION_REQUEST_CHANNEL_BROWSABLE)
                            .putExtra(TvContractCompat.EXTRA_CHANNEL_ID, status.channelId)
                    )
                }
            }
        }
    }
}
