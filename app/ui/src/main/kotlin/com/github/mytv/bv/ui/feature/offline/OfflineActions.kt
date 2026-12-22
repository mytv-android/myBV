package com.github.mytv.bv.ui.feature.offline

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.offline.OfflineExportError
import com.github.mytv.bv.offline.OfflineExtra
import com.github.mytv.bv.offline.OfflineItem
import com.github.mytv.bv.offline.OfflineNetwork
import com.github.mytv.bv.offline.OfflinePhase
import com.github.mytv.bv.offline.OfflineState
import com.github.mytv.bv.offline.OfflineVolume
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvOverlayStyle
import com.github.mytv.bv.ui.designsystem.component.BvSwitch
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.OfflineMeteredPolicy
import com.github.mytv.bv.util.OfflinePrefs
import com.github.mytv.bv.util.OfflineSort
import com.github.mytv.bv.viewmodel.offline.OfflineLibraryViewModel
import kotlinx.coroutines.launch

/** 长按一张卡片打开的菜单 */
internal class OfflineMenu(
    val title: String,
    val subtitle: String,
    val items: List<OfflineItem>,
    val onPlay: (() -> Unit)?,
    val onSelect: (() -> Unit)?,
)

/**
 * 列表页和分组页共用的操作。搬家、导出、更新这些要花时间的放在应用级协程里，离开页面也会做完。
 */
@Stable
internal class OfflineActions(
    private val context: Context,
    private val vm: OfflineLibraryViewModel,
    private val messages: BvMessages,
) {
    var menu by mutableStateOf<OfflineMenu?>(null)
    var removing by mutableStateOf<List<OfflineItem>>(emptyList())
    var updating by mutableStateOf<List<OfflineItem>>(emptyList())
    var moving by mutableStateOf<List<OfflineItem>>(emptyList())

    /** 正在用流量、还没决定要不要继续的 */
    var metered by mutableStateOf<List<OfflineItem>>(emptyList())

    private var exporting = emptyList<OfflineItem>()
    var requestStorage: () -> Unit = {}

    fun pause(items: List<OfflineItem>) = vm.pause(items.filter { it.canPause }.map { it.id })

    /** 继续和重试 */
    fun resume(items: List<OfflineItem>) {
        val targets = items.filter { it.canResume }
        if (targets.isEmpty()) return
        val ask = vm.network.value == OfflineNetwork.Metered && vm.metered.value == OfflineMeteredPolicy.Ask &&
            targets.any { !it.allowMetered }
        if (ask) metered = targets else vm.resume(targets.map { it.id })
    }

    fun answerMetered(allow: Boolean, remember: Boolean) {
        val targets = metered
        metered = emptyList()
        if (remember) vm.setMetered(if (allow) OfflineMeteredPolicy.Always else OfflineMeteredPolicy.WifiOnly)
        vm.resume(targets.map { it.id }, allowMetered = allow)
    }

    fun remove(items: List<OfflineItem>) {
        AppScope.launch {
            vm.manager.remove(items.map { it.id })
            messages.show(context.getString(R.string.offline_removed, items.size))
        }
    }

    fun update(items: List<OfflineItem>, parts: Set<OfflineExtra>) {
        messages.show(context.getString(R.string.offline_updating))
        AppScope.launch {
            val failed = vm.manager.updateExtras(items.map { it.id }, parts)
            messages.show(
                if (failed == 0) context.getString(R.string.offline_updated)
                else context.getString(R.string.offline_update_failed, failed)
            )
        }
    }

    fun move(items: List<OfflineItem>, volumeId: String) {
        AppScope.launch {
            val result = vm.manager.move(items.map { it.id }, volumeId)
            messages.show(
                when {
                    result.failed == 0 -> context.getString(R.string.offline_moved, result.moved)
                    result.noSpace -> context.getString(R.string.offline_move_no_space, result.failed)
                    else -> context.getString(R.string.offline_move_failed, result.failed)
                }
            )
        }
    }

    fun export(items: List<OfflineItem>) {
        exporting = items.filter { it.completed }
        val granted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || ContextCompat.checkSelfPermission(
            context, Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) runExport() else requestStorage()
    }

    fun onStorageResult(granted: Boolean) {
        if (granted) runExport() else messages.show(context.getString(R.string.offline_export_no_permission))
    }

    private fun runExport() {
        val targets = exporting
        exporting = emptyList()
        if (targets.isEmpty()) return
        messages.show(context.getString(R.string.offline_exporting, targets.size))
        AppScope.launch {
            var error: OfflineExportError? = null
            var done = 0
            for (item in targets) {
                val result = vm.exporter.export(item, vm.manager.group(item.groupId)?.title.orEmpty())
                if (result == null) done++ else error = result
            }
            val reason = error
            messages.show(
                when {
                    reason == null -> context.getString(R.string.offline_exported, done)
                    targets.size == 1 -> context.offlineExportErrorText(reason)
                    else -> context.getString(
                        R.string.offline_export_partial, targets.size - done, context.offlineExportErrorText(reason)
                    )
                }
            )
        }
    }

    /** 菜单和多选底栏共用的动作；没有意义的不列出来 */
    fun actionsFor(items: List<OfflineItem>, afterClick: () -> Unit = {}): List<BvAction> = buildList {
        val pausable = items.filter { it.canPause }
        val resumable = items.filter { it.canResume }
        val completed = items.filter { it.completed }
        val waitingWifi = items.filter {
            it.state == OfflineState.Queued && vm.live.value[it.id]?.phase == OfflinePhase.WaitWifi
        }
        if (waitingWifi.isNotEmpty() && vm.network.value == OfflineNetwork.Metered) {
            add(BvAction(context.getString(R.string.offline_use_metered), R.drawable.ic_file_download_24) {
                vm.resume(waitingWifi.map { it.id }, allowMetered = true)
                afterClick()
            })
        }
        if (pausable.isNotEmpty()) {
            add(BvAction(context.getString(R.string.offline_pause), R.drawable.ic_pause_24) {
                pause(pausable)
                afterClick()
            })
        }
        if (resumable.isNotEmpty()) {
            val retry = resumable.all { it.state == OfflineState.Failed }
            add(
                BvAction(
                    context.getString(if (retry) R.string.ds_retry else R.string.offline_resume),
                    if (retry) R.drawable.ic_refresh_24 else R.drawable.ic_file_download_24,
                ) {
                    resume(resumable)
                    afterClick()
                }
            )
        }
        if (completed.isNotEmpty()) {
            add(BvAction(context.getString(R.string.offline_update_extras), R.drawable.ic_subtitles_24) {
                updating = completed
                afterClick()
            })
            if (vm.volumes.value.size > 1) {
                add(BvAction(context.getString(R.string.offline_move), R.drawable.ic_move_item_24) {
                    moving = completed
                    afterClick()
                })
            }
            add(BvAction(context.getString(R.string.offline_export), R.drawable.ic_movie_24) {
                export(completed)
                afterClick()
            })
        }
        add(
            BvAction(
                context.getString(R.string.offline_remove_count, items.size),
                R.drawable.ic_delete_24,
                danger = true,
                enabled = items.isNotEmpty(),
            ) {
                removing = items
            }
        )
    }
}

@Composable
internal fun rememberOfflineActions(vm: OfflineLibraryViewModel): OfflineActions {
    val context = LocalContext.current
    val messages = LocalBvMessages.current
    val actions = remember(vm, messages, context) { OfflineActions(context, vm, messages) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        actions.onStorageResult(it)
    }
    SideEffect { actions.requestStorage = { launcher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) } }
    return actions
}

/** 上面那些操作打开的弹层。[onRemoved]：确认移除后退出多选 */
@Composable
internal fun OfflineActionDialogs(vm: OfflineLibraryViewModel, actions: OfflineActions, onRemoved: () -> Unit = {}) {
    actions.menu?.let { menu ->
        val list = buildList {
            menu.onPlay?.let {
                add(BvAction(stringResource(R.string.offline_play), R.drawable.ic_play_arrow_24, onClick = it))
            }
            addAll(actions.actionsFor(menu.items).filter { !it.danger })
            menu.onSelect?.let {
                add(BvAction(stringResource(R.string.offline_select), R.drawable.ic_select_all_24, onClick = it))
            }
            addAll(actions.actionsFor(menu.items).filter { it.danger })
        }
        BvActionMenu(list, onDismiss = { actions.menu = null }, title = menu.title, subtitle = menu.subtitle)
    }

    val removing = actions.removing
    if (removing.isNotEmpty()) {
        BvConfirmDialog(
            title = stringResource(R.string.offline_remove_title, removing.size),
            text = stringResource(
                R.string.offline_remove_text,
                offlineSizeText(removing.sumOf { if (it.completed) it.totalSize else it.doneSize }),
            ),
            confirmText = stringResource(R.string.offline_remove_count, removing.size),
            onConfirm = {
                actions.remove(removing)
                onRemoved()
            },
            onDismiss = { actions.removing = emptyList() },
        )
    }

    val updating = actions.updating
    if (updating.isNotEmpty()) {
        fun part(label: String, icon: Int, vararg parts: OfflineExtra) =
            BvAction(label, icon) { actions.update(updating, parts.toSet()) }
        BvActionMenu(
            actions = listOf(
                part(
                    stringResource(R.string.offline_update_all), R.drawable.ic_refresh_24,
                    OfflineExtra.Danmaku, OfflineExtra.Subtitle, OfflineExtra.Segments, OfflineExtra.Cover,
                ),
                part(stringResource(R.string.offline_extra_danmaku), R.drawable.ic_subtitles_24, OfflineExtra.Danmaku),
                part(stringResource(R.string.offline_extra_subtitle), R.drawable.ic_subtitles_24, OfflineExtra.Subtitle),
                part(stringResource(R.string.offline_extra_segments), R.drawable.ic_skip_next_24, OfflineExtra.Segments),
                part(stringResource(R.string.offline_extra_cover), R.drawable.ic_image_24, OfflineExtra.Cover),
            ),
            onDismiss = { actions.updating = emptyList() },
            title = stringResource(R.string.offline_update_title, updating.size),
        )
    }

    val moving = actions.moving
    if (moving.isNotEmpty()) {
        val volumes by vm.volumes.collectAsStateWithLifecycle()
        val bytes = moving.sumOf { it.totalSize }
        BvActionMenu(
            actions = volumes.map { volume ->
                val here = moving.all { it.volumeId == volume.id }
                BvAction(
                    label = volume.label(),
                    icon = volume.icon,
                    description = volume.stateText(),
                    enabled = volume.available && !here,
                    checked = here,
                ) { actions.move(moving, volume.id) }
            },
            onDismiss = { actions.moving = emptyList() },
            title = stringResource(R.string.offline_move_title, moving.size),
            subtitle = stringResource(R.string.offline_move_text, offlineSizeText(bytes)),
        )
    }

    val metered = actions.metered
    if (metered.isNotEmpty()) {
        OfflineMeteredDialog(
            bytes = metered.sumOf { (it.totalSize - it.doneSize).coerceAtLeast(0L) },
            onAnswer = actions::answerMetered,
            onDismiss = { actions.metered = emptyList() },
        )
    }
}

internal val OfflineVolume.icon: Int get() = if (internal) R.drawable.ic_storage_24 else R.drawable.ic_usb_24

/** 正在用流量：下载前问一次，可以记住选择。 */
@Composable
internal fun OfflineMeteredDialog(
    bytes: Long,
    onAnswer: (allow: Boolean, remember: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var keep by remember { mutableStateOf(false) }
    BvOverlay(onDismiss = onDismiss, style = BvOverlayStyle.Center, maxWidth = 420.dp) {
        BvOverlayHeader(stringResource(R.string.offline_metered_title))
        Text(
            if (bytes > 0L) stringResource(R.string.offline_metered_text, offlineSizeText(bytes))
            else stringResource(R.string.offline_metered_text_unknown),
            style = BvType.Body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        BvListItem(
            title = stringResource(R.string.offline_metered_remember),
            onClick = { keep = !keep },
            trailing = { BvSwitch(checked = keep, onCheckedChange = null) },
            focusScale = 1.03f,
        )
        Spacer(Modifier.height(16.dp))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BvButton(
                text = stringResource(R.string.offline_metered_wait),
                onClick = { onAnswer(false, keep) },
                style = BvButtonStyle.Tonal,
            )
            BvButton(
                text = stringResource(R.string.offline_use_metered),
                onClick = { onAnswer(true, keep) },
            )
        }
    }
}

/** 列表页「更多」：排序、多选和下载设置。 */
@Composable
internal fun OfflineMoreSheet(
    vm: OfflineLibraryViewModel,
    onSelect: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val sort by vm.sort.collectAsStateWithLifecycle()
    val metered by vm.metered.collectAsStateWithLifecycle()
    val parallel by vm.parallel.collectAsStateWithLifecycle()
    val volumes by vm.volumes.collectAsStateWithLifecycle()
    val defaultVolume by vm.defaultVolume.collectAsStateWithLifecycle()
    BvOverlay(onDismiss = onDismiss) {
        BvOverlayHeader(stringResource(R.string.offline_more))
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (onSelect != null) {
                BvButton(
                    text = stringResource(R.string.offline_select),
                    onClick = {
                        onDismiss()
                        onSelect()
                    },
                    style = BvButtonStyle.Tonal,
                )
            }
            ChoiceGroup(stringResource(R.string.offline_sort)) {
                OfflineSort.entries.forEach { value ->
                    BvChip(
                        text = stringResource(
                            when (value) {
                                OfflineSort.Recent -> R.string.offline_sort_recent
                                OfflineSort.Title -> R.string.offline_sort_title
                                OfflineSort.Size -> R.string.offline_sort_size
                                OfflineSort.Played -> R.string.offline_sort_played
                            }
                        ),
                        selected = sort == value,
                        onClick = { vm.setSort(value) },
                    )
                }
            }
            ChoiceGroup(stringResource(R.string.offline_parallel)) {
                (OfflinePrefs.MIN_PARALLEL..OfflinePrefs.MAX_PARALLEL).forEach { value ->
                    BvChip(
                        text = stringResource(R.string.offline_parallel_value, value),
                        selected = parallel == value,
                        onClick = { vm.setParallel(value) },
                    )
                }
            }
            ChoiceGroup(stringResource(R.string.offline_metered)) {
                OfflineMeteredPolicy.entries.forEach { value ->
                    BvChip(
                        text = stringResource(
                            when (value) {
                                OfflineMeteredPolicy.Ask -> R.string.offline_metered_ask
                                OfflineMeteredPolicy.WifiOnly -> R.string.offline_metered_never
                                OfflineMeteredPolicy.Always -> R.string.offline_metered_always
                            }
                        ),
                        selected = metered == value,
                        onClick = { vm.setMetered(value) },
                    )
                }
            }
            if (volumes.size > 1) {
                ChoiceGroup(stringResource(R.string.offline_default_volume)) {
                    val current = defaultVolume.ifEmpty { OfflineVolume.INTERNAL }
                    volumes.forEach { volume ->
                        BvChip(
                            text = stringResource(R.string.offline_volume_line, volume.label(), volume.stateText()),
                            selected = current == volume.id,
                            enabled = volume.available,
                            onClick = { vm.setDefaultVolume(volume.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = BvType.Section, color = MaterialTheme.colorScheme.onSurface)
        FlowRow(
            // 电视聚焦时会放大，左右留一点
            Modifier.padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { content() }
    }
}
