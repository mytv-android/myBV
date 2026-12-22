package com.github.mytv.bv.ui.feature.history

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvFilterGroup
import com.github.mytv.bv.ui.designsystem.component.BvFilterOption
import com.github.mytv.bv.ui.designsystem.component.BvFilterSheet
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvSelectionState
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.LocalVideoCardActions
import com.github.mytv.bv.ui.designsystem.component.VideoCardActions
import com.github.mytv.bv.ui.designsystem.component.rememberBvSelection
import com.github.mytv.bv.ui.feature.comment.BvLinkOpener
import com.github.mytv.bv.ui.feature.comment.rememberBvLinkOpener
import com.github.mytv.bv.ui.feature.library.MediaUi
import com.github.mytv.bv.ui.feature.library.asClock
import com.github.mytv.bv.ui.feature.library.playDirect
import com.github.mytv.bv.ui.feature.library.removeLater
import com.github.mytv.bv.ui.feature.library.toViewResultText
import com.github.mytv.bv.ui.navigation.LivePlayerRoute
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.openVideo
import com.github.mytv.bv.viewmodel.user.HistoryLibraryViewModel
import com.github.mytv.bv.viewmodel.user.HistoryNarrow
import com.github.mytv.bv.viewmodel.user.HistoryTab
import dev.aaa1115910.biliapi.entity.user.HistoryDevice
import dev.aaa1115910.biliapi.entity.user.HistoryKind
import dev.aaa1115910.biliapi.entity.user.HistoryRecord

// ---------- 显示 ----------

internal enum class HistoryDay(val label: Int) {
    Today(R.string.history_today),
    Yesterday(R.string.history_yesterday),
    Earlier(R.string.history_earlier),
}

internal val HistoryRecord.day: HistoryDay
    get() = when {
        DateUtils.isToday(viewAt * 1000) -> HistoryDay.Today
        DateUtils.isToday(viewAt * 1000 + DateUtils.DAY_IN_MILLIS) -> HistoryDay.Yesterday
        else -> HistoryDay.Earlier
    }

/** 今天、昨天，再早的写日期 */
internal fun Context.historyDate(record: HistoryRecord): String = when (record.day) {
    HistoryDay.Earlier -> DateFormat.format(getString(R.string.history2_date_format), record.viewAt * 1000).toString()
    else -> getString(record.day.label)
}

/** 「今天 08:20」 */
internal fun Context.historyTime(record: HistoryRecord): String =
    "${historyDate(record)} ${DateFormat.format("HH:mm", record.viewAt * 1000)}"

internal val HistoryTab.label: Int
    get() = when (this) {
        HistoryTab.All -> R.string.history_filter_all
        HistoryTab.Video -> R.string.history_filter_video
        HistoryTab.Pgc -> R.string.history_filter_pgc
        HistoryTab.Live -> R.string.history2_tab_live
        HistoryTab.Article -> R.string.history2_tab_article
    }

private val HistoryDevice.label: Int
    get() = when (this) {
        HistoryDevice.Phone -> R.string.history2_device_phone
        HistoryDevice.Web -> R.string.history2_device_web
        HistoryDevice.Tablet -> R.string.history2_device_tablet
        HistoryDevice.Tv -> R.string.history2_device_tv
        HistoryDevice.Other -> R.string.history2_device_other
    }

/** 看到哪了；直播、专栏写种类 */
internal fun Context.historyState(record: HistoryRecord): String = when {
    record.finished -> getString(R.string.library_finished)
    record.isPlayable -> if (record.progress > 0) getString(R.string.library_watched_to, record.progress.asClock())
    else getString(R.string.history2_opened)

    record.kind == HistoryKind.Live -> getString(if (record.living) R.string.history2_living else R.string.history2_tab_live)
    record.kind.isArticle -> getString(R.string.history2_tab_article)
    else -> getString(R.string.history2_other)
}

internal fun Context.historyMeta(record: HistoryRecord): String =
    listOf(historyState(record), record.author).filter { it.isNotBlank() }.joinToString(" · ")

/** 「今天 08:20 · 在手机上」；认不出设备就不写 */
internal fun Context.historyWhen(record: HistoryRecord): String =
    if (record.device == HistoryDevice.Other) historyTime(record)
    else getString(R.string.history2_when_where, historyTime(record), getString(record.device.label))

/** @param short 电视的小卡片只写看到哪 */
internal fun Context.historyUi(record: HistoryRecord, short: Boolean = false) = MediaUi(
    title = record.title,
    meta = if (short) historyState(record) else historyMeta(record),
    cover = record.cover,
    badge = record.duration.takeIf { it > 0 }?.asClock(),
    tag = when {
        record.kind == HistoryKind.Pgc -> getString(R.string.library_pgc)
        record.kind == HistoryKind.Live && record.living -> getString(R.string.history2_living)
        else -> null
    },
    progress = record.fraction,
)

// ---------- 操作 ----------

internal enum class HistorySheet { Manage, Filter, ClearFinished, ClearAll }

/** 历史页的操作和弹层状态 */
@Stable
internal class HistoryActions(
    val vm: HistoryLibraryViewModel,
    val selection: BvSelectionState<String>,
    private val context: Context,
    private val nav: NavController,
    private val gate: WriteGate,
    private val messages: BvMessages,
    private val opener: BvLinkOpener,
    private val cards: VideoCardActions?,
) {
    var menu by mutableStateOf<HistoryRecord?>(null)
    var sheet by mutableStateOf<HistorySheet?>(null)

    fun open(record: HistoryRecord) {
        when (record.kind) {
            HistoryKind.Video -> nav.openVideo(record.oid)
            HistoryKind.Pgc -> nav.navigate(
                if (record.epId > 0) SeasonRoute(epId = record.epId) else SeasonRoute(seasonId = record.kid.toInt())
            )

            HistoryKind.Live -> nav.navigate(LivePlayerRoute(record.oid.toInt()))
            HistoryKind.Article -> opener.open("https://www.bilibili.com/read/cv${record.oid}")
            HistoryKind.ArticleList -> opener.open("https://www.bilibili.com/read/cv${record.cid}")
            HistoryKind.Other -> {
                if (record.uri.isNotBlank()) opener.open(record.uri)
                else messages.show(context.getString(R.string.history2_cannot_open))
            }
        }
    }

    /** 直接接着上次的位置播，不经过详情页；番剧、直播等照常打开 */
    fun play(record: HistoryRecord, fromStart: Boolean = false) {
        if (!canPlay(record)) return open(record)
        vm.preparePlay(record)
        nav.playDirect(
            aid = record.oid,
            cid = record.cid,
            title = record.title,
            part = record.part,
            cover = record.cover,
            author = record.author,
            startMs = if (fromStart || record.finished) 0L else record.progress * 1000L,
        )
    }

    fun canPlay(record: HistoryRecord) = record.kind == HistoryKind.Video && record.cid > 0L

    fun openUp(record: HistoryRecord) {
        cards?.openUp(record.authorMid)
    }

    fun openMenu(record: HistoryRecord) {
        if (!selection.active) menu = record
    }

    /** 先从列表里拿掉，提示消失才真的删 */
    fun delete(keys: Collection<String>) {
        if (keys.isEmpty()) return
        gate.withLogin { account ->
            messages.removeLater(
                text = context.getString(R.string.history2_deleted, keys.size),
                undoLabel = context.getString(R.string.common_undo),
                list = vm.list,
                keys = keys,
            ) { vm.delete(account, keys) }
            selection.exit()
        }
    }

    fun addToView(records: List<HistoryRecord>) {
        gate.withLogin { account ->
            if (records.size > 1) messages.show(context.getString(R.string.library_toview_adding), durationMs = 30_000L)
            var text = ""
            gate.run(
                account = account,
                onResult = { error -> if (error == null) messages.show(text) },
            ) { text = context.toViewResultText(vm.addToView(it, records)) }
        }
        selection.exit()
    }

    fun setPaused(value: Boolean) {
        gate.run(
            success = context.getString(if (value) R.string.history2_paused_done else R.string.history2_resumed_done),
        ) { vm.setPaused(it, value) }
    }

    fun deleteFinished(keys: List<String>) {
        gate.run(success = context.getString(R.string.history2_deleted, keys.size)) { vm.delete(it, keys) }
    }

    fun clearAll() {
        gate.run(success = context.getString(R.string.history2_cleared)) { vm.clear(it) }
    }

    /** 看完的一条都没有时不弹确认框 */
    fun askDeleteFinished() {
        if (vm.list.items.any { it.finished }) sheet = HistorySheet.ClearFinished
        else messages.show(context.getString(R.string.history2_no_finished))
    }
}

@Composable
internal fun rememberHistoryActions(vm: HistoryLibraryViewModel, nav: NavController): HistoryActions {
    val context = LocalContext.current
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val cards = LocalVideoCardActions.current
    val opener = rememberBvLinkOpener()
    val selection = rememberBvSelection<String>()
    return remember(vm, nav, context, gate, messages, cards, opener, selection) {
        HistoryActions(vm, selection, context, nav, gate, messages, opener, cards)
    }
}

/** 多选时底部的动作 */
@Composable
internal fun historySelectionActions(actions: HistoryActions): List<BvAction> {
    val picked = actions.vm.list.items.filter { it.key in actions.selection }
    val playable = picked.filter { it.isPlayable && it.oid > 0L }
    return listOf(
        BvAction(
            label = stringResource(R.string.library_toview),
            icon = R.drawable.ic_watch_later_24,
            enabled = playable.isNotEmpty(),
            onClick = { actions.addToView(playable) },
        ),
        BvAction(
            label = stringResource(R.string.history2_delete_count, picked.size),
            icon = R.drawable.ic_delete_24,
            danger = true,
            enabled = picked.isNotEmpty(),
            onClick = { actions.delete(picked.map { it.key }) },
        ),
    )
}

@Composable
internal fun HistoryDialogs(actions: HistoryActions) {
    val vm = actions.vm
    actions.menu?.let { RecordMenu(it, actions) }
    val close: () -> Unit = { actions.sheet = null }
    when (actions.sheet) {
        HistorySheet.Manage -> ManageMenu(actions, close)
        HistorySheet.Filter -> NarrowSheet(vm, close)
        HistorySheet.ClearFinished -> {
            val finished = remember { vm.list.items.filter { it.finished }.map { it.key } }
            BvConfirmDialog(
                title = stringResource(R.string.history2_clear_finished_title, finished.size),
                text = stringResource(R.string.history2_clear_finished_text, vm.list.items.size, finished.size),
                confirmText = stringResource(R.string.history2_delete_count, finished.size),
                onConfirm = { actions.deleteFinished(finished) },
                onDismiss = close,
            )
        }

        HistorySheet.ClearAll -> BvConfirmDialog(
            title = stringResource(R.string.history2_clear_all_title),
            text = stringResource(R.string.history2_clear_all_text),
            confirmText = stringResource(R.string.history2_clear_all_confirm),
            onConfirm = actions::clearAll,
            onDismiss = close,
        )

        null -> Unit
    }
}

/** 长按一条记录 */
@Composable
private fun RecordMenu(record: HistoryRecord, actions: HistoryActions) {
    val context = LocalContext.current
    val items = buildList {
        if (actions.canPlay(record)) {
            if (!record.finished && record.progress > 0) {
                add(
                    BvAction(
                        label = stringResource(R.string.library_play_from, record.progress.asClock()),
                        icon = R.drawable.ic_play_arrow_24,
                        onClick = { actions.play(record) },
                    )
                )
            }
            add(
                BvAction(
                    label = stringResource(R.string.library_play_start),
                    icon = R.drawable.ic_repeat_24,
                    onClick = { actions.play(record, fromStart = true) },
                )
            )
        }
        add(
            BvAction(
                label = stringResource(if (record.isPlayable) R.string.history2_open_detail else R.string.library_open),
                icon = R.drawable.ic_open_in_new_24,
                onClick = { actions.open(record) },
            )
        )
        if (record.isPlayable && record.oid > 0L) {
            add(
                BvAction(
                    label = stringResource(R.string.library_toview),
                    icon = R.drawable.ic_watch_later_24,
                    onClick = { actions.addToView(listOf(record)) },
                )
            )
        }
        if (record.authorMid > 0L && record.kind != HistoryKind.Pgc) {
            add(
                BvAction(
                    label = stringResource(R.string.library_open_up),
                    icon = R.drawable.ic_person_outlined_24,
                    onClick = { actions.openUp(record) },
                )
            )
        }
        add(
            BvAction(
                label = stringResource(R.string.common_multi_select),
                icon = R.drawable.ic_select_all_24,
                onClick = { actions.selection.enter(record.key) },
            )
        )
        add(
            BvAction(
                label = stringResource(R.string.history2_delete_one),
                icon = R.drawable.ic_delete_24,
                danger = true,
                onClick = { actions.delete(listOf(record.key)) },
            )
        )
    }
    BvActionMenu(
        actions = items,
        onDismiss = { actions.menu = null },
        title = record.title,
        subtitle = context.historyWhen(record),
    )
}

/** 「管理历史」 */
@Composable
private fun ManageMenu(actions: HistoryActions, onDismiss: () -> Unit) {
    val vm = actions.vm
    val sync by vm.syncProgress.collectAsStateWithLifecycle()
    val paused = vm.paused
    val hasItems = vm.list.items.isNotEmpty()
    BvActionMenu(
        title = stringResource(R.string.history2_manage),
        onDismiss = onDismiss,
        actions = listOf(
            BvAction(
                label = stringResource(R.string.common_multi_select),
                icon = R.drawable.ic_select_all_24,
                enabled = hasItems,
                onClick = { actions.selection.enter() },
            ),
            BvAction(
                label = stringResource(R.string.history2_clear_finished),
                icon = R.drawable.ic_check_circle_24,
                description = stringResource(R.string.history2_clear_finished_hint),
                enabled = hasItems,
                onClick = actions::askDeleteFinished,
            ),
            BvAction(
                label = stringResource(
                    when (paused) {
                        null -> R.string.history2_pause_unknown
                        true -> R.string.history2_resume
                        false -> R.string.history2_pause
                    }
                ),
                icon = if (paused == true) R.drawable.ic_play_arrow_24 else R.drawable.ic_pause_24,
                description = stringResource(
                    if (paused == null) R.string.history2_tap_to_retry else R.string.history2_pause_scope
                ),
                closeOnClick = paused != null,
                onClick = { if (paused == null) vm.loadPaused() else actions.setPaused(!paused) },
            ),
            BvAction(
                label = stringResource(R.string.history2_sync),
                icon = R.drawable.ic_cloud_upload_24,
                description = stringResource(if (sync) R.string.history2_sync_on else R.string.history2_sync_off),
                checked = sync,
                closeOnClick = false,
                onClick = { vm.setSyncProgress(!sync) },
            ),
            BvAction(
                label = stringResource(R.string.history2_clear_all),
                icon = R.drawable.ic_delete_sweep_24,
                description = stringResource(R.string.history2_clear_all_hint),
                danger = true,
                onClick = { actions.sheet = HistorySheet.ClearAll },
            ),
        ),
    )
}

private const val GROUP_STATE = "state"
private const val GROUP_DEVICE = "device"
private const val OPTION_ALL = "all"
private const val OPTION_UNFINISHED = "unfinished"
private const val OPTION_FINISHED = "finished"

/** 按看没看完、在哪台设备上看的筛 */
@Composable
private fun NarrowSheet(vm: HistoryLibraryViewModel, onDismiss: () -> Unit) {
    val all = BvFilterOption(OPTION_ALL, stringResource(R.string.history_filter_all))
    val groups = listOf(
        BvFilterGroup(
            GROUP_STATE,
            stringResource(R.string.history2_filter_state),
            listOf(
                all,
                BvFilterOption(OPTION_UNFINISHED, stringResource(R.string.history2_unfinished)),
                BvFilterOption(OPTION_FINISHED, stringResource(R.string.library_finished)),
            ),
        ),
        BvFilterGroup(
            GROUP_DEVICE,
            stringResource(R.string.history2_filter_device),
            listOf(all) + HistoryDevice.entries.map { BvFilterOption(it.name, stringResource(it.label)) },
        ),
    )
    val narrow = vm.narrow
    val selection = buildMap<String, String> {
        narrow.finished?.let { put(GROUP_STATE, if (it) OPTION_FINISHED else OPTION_UNFINISHED) }
        narrow.device?.let { put(GROUP_DEVICE, it.name) }
    }
    BvFilterSheet(
        groups = groups,
        selection = selection,
        onSelectionChange = { picked ->
            vm.narrow(
                HistoryNarrow(
                    finished = when (picked[GROUP_STATE]) {
                        OPTION_FINISHED -> true
                        OPTION_UNFINISHED -> false
                        else -> null
                    },
                    device = HistoryDevice.entries.firstOrNull { it.name == picked[GROUP_DEVICE] },
                )
            )
        },
        onDismiss = onDismiss,
    )
}
