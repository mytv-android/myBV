package com.github.mytv.bv.ui.feature.player

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.offline.OfflineNetwork
import com.github.mytv.bv.offline.OfflineTarget
import com.github.mytv.bv.ui.designsystem.adaptive.LocalBvPaneBounds
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvSwitch
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.focusRing
import com.github.mytv.bv.ui.designsystem.focus.showFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.offline.OfflineMeteredDialog
import com.github.mytv.bv.ui.feature.offline.icon
import com.github.mytv.bv.ui.feature.offline.label
import com.github.mytv.bv.ui.feature.offline.offlineErrorText
import com.github.mytv.bv.ui.feature.offline.offlineSizeText
import com.github.mytv.bv.ui.feature.offline.stateText
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.OfflineMeteredPolicy
import com.github.mytv.bv.util.formatHourMinSec
import com.github.mytv.bv.viewmodel.offline.OfflinePickViewModel
import dev.aaa1115910.biliapi.repositories.OfflineCatalogEntry
import dev.aaa1115910.biliapi.repositories.OfflineCatalogKind
import dev.aaa1115910.biliapi.repositories.OfflineCatalogSection
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/** 全选时达到这么多集，开始前先问一次 */
private const val ASK_ALL_FROM = 5

private enum class PickMenu { Quality, Audio, Codec, Volume }
private enum class PickAsk { All, Metered }

/**
 * 「缓存到这台设备」：选画质、音质、编码和要缓存的分 P / 剧集，
 * 大小和剩余空间先算好写出来，已经缓存的不能重复选。
 */
@Composable
internal fun VideoDownloadDialog(target: OfflineTarget, onDismiss: () -> Unit) {
    val vm: OfflinePickViewModel = koinViewModel()
    val context = LocalContext.current
    val messages = LocalBvMessages.current
    val tv = LocalDeviceProfile.current.isTv
    var menu by remember { mutableStateOf<PickMenu?>(null) }
    var ask by remember { mutableStateOf<PickAsk?>(null) }
    val confirmFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    // 只是为了看到下载进度的通知，不给也照样下载
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    LaunchedEffect(target) { vm.open(target) }
    DisposableEffect(Unit) { onDispose { vm.close() } }

    fun submit(allowMetered: Boolean) {
        ask = null
        AppScope.launch {
            val added = vm.confirm(allowMetered)
            messages.show(context.getString(R.string.offline_pick_added, added))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        onDismiss()
    }

    fun askMeteredOrSubmit() {
        if (vm.needMeteredAsk) ask = PickAsk.Metered else submit(false)
    }

    BvOverlay(onDismiss = onDismiss, tvWidth = 460.dp) {
        BvOverlayHeader(stringResource(R.string.offline_pick_title)) {
            BvButton(
                text = stringResource(if (vm.allSelected) R.string.offline_pick_none else R.string.offline_pick_all),
                onClick = vm::toggleAll,
                style = BvButtonStyle.Tonal,
                height = 36.dp,
                horizontalPadding = 14.dp,
            )
        }
        if (vm.loading) {
            Box(Modifier.fillMaxWidth().height(260.dp)) { FullPageLoading() }
        } else {
            val section = vm.section
            val showSections = vm.sections.size > 1
            // 横屏手机、桌面半开的下半屏太矮，开关放进列表里一起滚
            val density = LocalDensity.current
            val paneHeight = LocalBvPaneBounds.current?.let { with(density) { it.height.toDp() } }
            val short = (paneHeight ?: LocalConfiguration.current.screenHeightDp.dp) < 480.dp
            // 打开时滚到正在看的那一集；前面的固定行是选项、开关和小节标签
            LaunchedEffect(vm.sectionIndex) {
                val index = section?.entries?.indexOfFirst { it.cid == target.cid || it.cid in vm.selected } ?: -1
                if (index > 2) listState.scrollToItem(index + listOf(showSections, short).count { it })
            }
            LaunchedEffect(Unit) {
                if (!tv) return@LaunchedEffect
                withFrameNanos { }
                confirmFocus.tryRequestFocus()
            }
            LazyColumn(
                Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .focusGroup(),
                state = listState,
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "options") {
                    FlowRow(
                        Modifier.padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PickBox(stringResource(R.string.offline_pick_quality), vm.quality.getDisplayName(context)) { menu = PickMenu.Quality }
                        PickBox(stringResource(R.string.offline_pick_audio), vm.audio.getDisplayName(context)) { menu = PickMenu.Audio }
                        PickBox(stringResource(R.string.offline_pick_codec), vm.codec.getDisplayName(context)) { menu = PickMenu.Codec }
                        if (vm.volumes.size > 1) {
                            PickBox(stringResource(R.string.offline_pick_volume), vm.volume?.label().orEmpty()) { menu = PickMenu.Volume }
                        }
                    }
                }
                if (short) item(key = "extras") { ExtrasSwitch(vm) }
                if (showSections) {
                    item(key = "sections") {
                        LazyRow(
                            Modifier
                                .padding(bottom = 4.dp)
                                .focusGroup(),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(vm.sections) { index, item ->
                                BvChip(item.name(), selected = index == vm.sectionIndex, onClick = { vm.sectionIndex = index })
                            }
                        }
                    }
                }
                val entries = section?.entries.orEmpty()
                itemsIndexed(entries, key = { index, entry -> safeLazyKey(index, entry.cid) }) { _, entry ->
                    EntryRow(vm, entry)
                }
                if (entries.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(R.string.offline_pick_empty),
                            style = BvType.Body,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
            if (!short) ExtrasSwitch(vm)
            SpaceNote(vm)
            val count = vm.selected.size
            val bytes = vm.selectedBytes
            BvButton(
                text = when {
                    count == 0 -> stringResource(R.string.offline_pick_confirm_none)
                    bytes > 0L -> stringResource(R.string.offline_pick_confirm_size, count, offlineSizeText(bytes))
                    else -> stringResource(R.string.offline_pick_confirm, count)
                },
                icon = painterResource(R.drawable.ic_file_download_24),
                large = true,
                enabled = vm.canConfirm,
                onClick = { if (vm.allSelected && count >= ASK_ALL_FROM) ask = PickAsk.All else askMeteredOrSubmit() },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(confirmFocus),
            )
        }
    }

    menu?.let { current -> PickOptions(vm, current, onDismiss = { menu = null }) }
    when (ask) {
        PickAsk.All -> BvConfirmDialog(
            title = stringResource(R.string.offline_pick_all_title, vm.selected.size),
            text = vm.selectedBytes.let { bytes ->
                if (bytes > 0L) stringResource(R.string.offline_pick_all_text, offlineSizeText(bytes), vm.volume?.stateText().orEmpty())
                else vm.volume?.stateText().orEmpty()
            },
            confirmText = stringResource(R.string.offline_pick_confirm, vm.selected.size),
            // onDismiss 先于 onConfirm 调用，后者可能接着打开流量询问
            onConfirm = { askMeteredOrSubmit() },
            onDismiss = { ask = null },
            danger = false,
        )

        PickAsk.Metered -> OfflineMeteredDialog(
            bytes = vm.selectedBytes,
            onAnswer = { allow, keep ->
                if (keep) vm.rememberMetered(if (allow) OfflineMeteredPolicy.Always else OfflineMeteredPolicy.WifiOnly)
                submit(allow)
            },
            onDismiss = { ask = null },
        )

        null -> Unit
    }
}

@Composable
private fun OfflineCatalogSection.name(): String = title.ifBlank {
    stringResource(if (kind == OfflineCatalogKind.Pgc) R.string.offline_pick_section_main else R.string.offline_pick_section_parts)
}

/** 选择框：上面小字写选的是什么，下面是当前值。 */
@Composable
private fun PickBox(label: String, value: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        Modifier
            .focusRing(showFocus(focused), 14.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerHighest)
            .clickable(interactionSource = interaction, indication = ripple(), onClick = onClick)
            .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(label, style = BvType.Meta, color = scheme.onSurfaceVariant)
            Text(value, style = BvType.Label, color = scheme.onSurface, maxLines = 1)
        }
        Icon(
            painterResource(R.drawable.ic_arrow_drop_down_24),
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun ExtrasSwitch(vm: OfflinePickViewModel) {
    BvListItem(
        title = stringResource(R.string.offline_pick_extras),
        subtitle = stringResource(R.string.offline_pick_extras_desc),
        onClick = { vm.changeWithExtras(!vm.withExtras) },
        trailing = { BvSwitch(checked = vm.withExtras, onCheckedChange = null) },
        focusScale = 1.03f,
    )
}

@Composable
private fun EntryRow(vm: OfflinePickViewModel, entry: OfflineCatalogEntry) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val cached = vm.cached[entry.cid]
    val blocked = vm.blocked?.takeIf { entry.cid == vm.blockedCid }
    val selected = entry.cid in vm.selected
    val size = vm.estimate(entry)
    val info = listOfNotNull(
        entry.durationMs.takeIf { it > 0L }?.formatHourMinSec(),
        if (size > 0L) stringResource(R.string.offline_pick_estimate, offlineSizeText(size)) else null,
        entry.badge.ifBlank { null },
    ).joinToString(" · ")
    BvListItem(
        title = listOf(entry.label, entry.title).filter { it.isNotBlank() }.distinct().joinToString(" "),
        // 不能缓存的写明原因
        subtitle = blocked?.let { context.offlineErrorText(it) } ?: info.ifBlank { null },
        selected = selected,
        onClick = { vm.toggle(entry.cid) },
        focusScale = 1.03f,
        trailing = {
            when {
                cached != null -> Text(
                    stringResource(if (cached.completed) R.string.offline_pick_cached else R.string.offline_pick_queued),
                    style = BvType.Badge,
                    color = scheme.onSecondaryContainer,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(scheme.secondaryContainer)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )

                blocked == null -> Icon(
                    painterResource(if (selected) R.drawable.ic_check_circle_24 else R.drawable.ic_radio_button_unchecked_24),
                    contentDescription = if (selected) stringResource(R.string.common_selected) else null,
                    tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
        },
    )
}

/** 还剩多少空间；不够时在开始前就说明差多少。 */
@Composable
private fun SpaceNote(vm: OfflinePickViewModel) {
    val missing = vm.missingBytes
    val volume = vm.volume
    val metered = vm.network == OfflineNetwork.Metered
    val text = when {
        volume == null -> ""
        missing > 0L -> stringResource(R.string.offline_pick_no_space, volume.stateText(), offlineSizeText(missing))
        else -> listOfNotNull(
            stringResource(R.string.offline_pick_space, volume.stateText()),
            when {
                metered && vm.meteredPolicy == OfflineMeteredPolicy.WifiOnly -> stringResource(R.string.offline_pick_wait_wifi)
                vm.meteredPolicy == OfflineMeteredPolicy.Ask && !LocalDeviceProfile.current.isTv ->
                    stringResource(R.string.offline_pick_ask_metered)
                else -> null
            },
        ).joinToString("")
    }
    Text(
        text,
        style = BvType.Label,
        color = if (missing > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
    )
}

@Composable
private fun PickOptions(vm: OfflinePickViewModel, menu: PickMenu, onDismiss: () -> Unit) {
    val context = LocalContext.current
    BvActionMenu(
        title = stringResource(
            when (menu) {
                PickMenu.Quality -> R.string.offline_pick_quality
                PickMenu.Audio -> R.string.offline_pick_audio
                PickMenu.Codec -> R.string.offline_pick_codec
                PickMenu.Volume -> R.string.offline_pick_volume
            }
        ),
        actions = when (menu) {
            PickMenu.Quality -> vm.qualities.map { value ->
                BvAction(value.getDisplayName(context), checked = value == vm.quality) { vm.selectQuality(value) }
            }

            PickMenu.Audio -> vm.audios.map { value ->
                BvAction(value.getDisplayName(context), checked = value == vm.audio) { vm.selectAudio(value) }
            }

            PickMenu.Codec -> vm.codecs.map { value ->
                BvAction(value.getDisplayName(context), checked = value == vm.codec) { vm.selectCodec(value) }
            }

            PickMenu.Volume -> vm.volumes.map { volume ->
                BvAction(
                    label = volume.label(),
                    icon = volume.icon,
                    description = volume.stateText(),
                    enabled = volume.available,
                    checked = volume.id == vm.volumeId,
                ) { vm.selectVolume(volume.id) }
            }
        },
        onDismiss = onDismiss,
    )
}
