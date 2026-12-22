package com.github.mytv.bv.ui.feature.live

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvTabRow
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.compactCount
import com.github.mytv.bv.ui.designsystem.component.overlayFocusOnKeys
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.LiveSuperChatMode
import com.github.mytv.bv.util.SleepTimer
import dev.aaa1115910.biliapi.entity.live.LiveReportReason
import dev.aaa1115910.biliapi.entity.live.LiveShieldUser
import kotlinx.coroutines.delay

private val SleepMinutes = listOf(0, 15, 30, 60, 90)

/** 按用户等级过滤弹幕的档位，0 表示不过滤 */
private val FilterLevels = listOf(0, 10, 20, 30, 40, 50)

/** @param inPage 聊天和输入栏就在页面上（不是全屏，也不是电视） */
@Composable
internal fun LiveSheetHost(ui: LiveRoomUi, inPage: Boolean) {
    ui.sheets.toList().forEach { sheet ->
        key(sheet) {
            val dismiss = { ui.close(sheet) }
            when (sheet) {
                LiveSheet.Settings -> LiveSettingsSheet(ui, inPage, dismiss)
                LiveSheet.Shield -> LiveShieldSheet(ui, dismiss)
                LiveSheet.Compose -> LiveComposeSheet(ui, dismiss)
                LiveSheet.TvMenu -> LiveTvMenu(ui, dismiss)
                LiveSheet.Unfollow -> BvConfirmDialog(
                    title = stringResource(R.string.live_unfollow),
                    text = stringResource(R.string.live_unfollow_text, ui.vm.anchorName),
                    confirmText = stringResource(R.string.live_unfollow),
                    onConfirm = { ui.unfollow() },
                    onDismiss = dismiss,
                )

                is LiveSheet.Tab -> BvOverlay(onDismiss = dismiss, maxWidth = 560.dp, tvWidth = 440.dp) {
                    BvOverlayHeader(liveTabName(ui, sheet.tab), subtitle = ui.vm.title)
                    // 列表自己滚，给个下限免得内容少时面板太扁
                    LiveTabContent(
                        ui, sheet.tab,
                        Modifier
                            .weight(1f, fill = false)
                            .heightIn(min = 320.dp),
                    )
                }

                is LiveSheet.DanmakuMenu -> LiveDanmakuMenu(ui, sheet, inPage, dismiss)
                is LiveSheet.SuperChatMenu -> LiveSuperChatMenu(ui, sheet, dismiss)
                is LiveSheet.BlockUser -> BvConfirmDialog(
                    title = stringResource(R.string.live_block_user_title, sheet.user.name),
                    text = stringResource(R.string.live_block_user_text),
                    confirmText = stringResource(R.string.live_block_user_confirm),
                    onConfirm = { ui.shieldUser(sheet.user, true) },
                    onDismiss = dismiss,
                )

                is LiveSheet.ReportDanmaku, is LiveSheet.ReportSuperChat -> BvActionMenu(
                    title = stringResource(R.string.live_report_title),
                    actions = LiveReportReason.entries.map { reason ->
                        BvAction(reason.label) { ui.report(sheet, reason) }
                    },
                    onDismiss = dismiss,
                )
            }
        }
    }
}

// ------------------------------------------------------------- 弹幕和醒目留言的菜单

@Composable
private fun LiveDanmakuMenu(ui: LiveRoomUi, sheet: LiveSheet.DanmakuMenu, inPage: Boolean, onDismiss: () -> Unit) {
    val danmaku = sheet.danmaku
    val mine = danmaku.sentByMe || (danmaku.mid > 0L && danmaku.mid == ui.myMid)
    BvActionMenu(
        title = danmaku.username,
        subtitle = danmaku.content,
        onDismiss = onDismiss,
        actions = buildList {
            if (!mine && danmaku.mid > 0L) {
                add(BvAction(stringResource(R.string.live_reply), R.drawable.ic_reply_24) { ui.replyTo(danmaku, inPage) })
            }
            add(BvAction(stringResource(R.string.live_copy), R.drawable.ic_content_copy_24) { ui.copy(danmaku.content) })
            if (danmaku.mid > 0L) {
                add(
                    BvAction(stringResource(R.string.live_open_user), R.drawable.ic_person_outlined_24) {
                        ui.openUser(danmaku.mid)
                    }
                )
            }
            if (!mine && danmaku.mid > 0L) {
                add(
                    BvAction(stringResource(R.string.live_block_user), R.drawable.ic_block_24, danger = true) {
                        ui.gate.withLogin {
                            ui.open(LiveSheet.BlockUser(LiveShieldUser(danmaku.mid, danmaku.username)))
                        }
                    }
                )
                add(
                    BvAction(stringResource(R.string.live_report), R.drawable.ic_flag_24, danger = true) {
                        ui.gate.withLogin { ui.open(LiveSheet.ReportDanmaku(danmaku)) }
                    }
                )
            }
        },
    )
}

@Composable
private fun LiveSuperChatMenu(ui: LiveRoomUi, sheet: LiveSheet.SuperChatMenu, onDismiss: () -> Unit) {
    val item = sheet.superChat
    val mine = item.uid == ui.myMid
    BvActionMenu(
        title = item.name,
        subtitle = item.message,
        onDismiss = onDismiss,
        actions = buildList {
            add(BvAction(stringResource(R.string.live_copy), R.drawable.ic_content_copy_24) { ui.copy(item.message) })
            add(
                BvAction(stringResource(R.string.live_open_user), R.drawable.ic_person_outlined_24) {
                    ui.openUser(item.uid)
                }
            )
            if (!mine) {
                add(
                    BvAction(stringResource(R.string.live_report), R.drawable.ic_flag_24, danger = true) {
                        ui.gate.withLogin { ui.open(LiveSheet.ReportSuperChat(item)) }
                    }
                )
            }
        },
    )
}

/** 电视长按确认键 */
@Composable
private fun LiveTvMenu(ui: LiveRoomUi, onDismiss: () -> Unit) {
    val vm = ui.vm
    val following = vm.following
    BvActionMenu(
        title = vm.anchorName.ifBlank { stringResource(R.string.live_tv_menu) },
        subtitle = vm.title,
        onDismiss = onDismiss,
        actions = buildList {
            add(BvAction(stringResource(R.string.live_send_title), R.drawable.ic_send_24) {
                ui.gate.withLogin { ui.open(LiveSheet.Compose) }
            })
            // 可以连着按，不关菜单
            add(
                BvAction(
                    stringResource(R.string.live_like), R.drawable.ic_thumb_up_outlined_24,
                    description = vm.likeCount.takeIf { it > 0L }?.let { likesText(it) },
                    closeOnClick = false,
                ) { ui.like() }
            )
            when {
                following == true -> add(
                    BvAction(stringResource(R.string.live_unfollow), R.drawable.ic_favorite_24) {
                        ui.open(LiveSheet.Unfollow)
                    }
                )

                following == false || !ui.gate.isLoggedIn -> add(
                    BvAction(stringResource(R.string.live_follow), R.drawable.ic_favorite_outlined_24) { ui.follow() }
                )
            }
            add(
                BvAction(stringResource(R.string.live_tv_settings), R.drawable.ic_tune_24) {
                    ui.open(LiveSheet.Settings)
                }
            )
            add(tabAction(ui, LiveTab.Chat, R.drawable.ic_chat_bubble_24))
            add(tabAction(ui, LiveTab.SuperChat, R.drawable.ic_campaign_24))
            add(tabAction(ui, LiveTab.Rank, R.drawable.ic_military_tech_24))
            if ((vm.detail?.matchGameId ?: 0) > 0) add(tabAction(ui, LiveTab.Match, R.drawable.ic_emoji_events_24))
            add(tabAction(ui, LiveTab.Intro, R.drawable.ic_info_24))
            add(
                BvAction(
                    stringResource(if (vm.audioOnly) R.string.live_audio_only_off else R.string.live_audio_only),
                    R.drawable.ic_headphones_24,
                ) { ui.setAudioOnly(!vm.audioOnly) }
            )
            add(
                BvAction(stringResource(R.string.live_open_anchor), R.drawable.ic_person_outlined_24) {
                    ui.openUser(vm.anchorId)
                }
            )
        },
    )
}

@Composable
private fun likesText(count: Long): String =
    stringResource(R.string.live_likes, compactCount(count))

@Composable
private fun tabAction(ui: LiveRoomUi, tab: LiveTab, icon: Int) =
    BvAction(liveTabName(ui, tab), icon) { ui.open(LiveSheet.Tab(tab)) }

// ------------------------------------------------------------- 播放设置

/** 距离定时停止还有几分钟；没定时时为 null */
@Composable
internal fun liveSleepLabel(): String? {
    val timer by SleepTimer.state.collectAsState()
    if (!timer.isRunning) return null
    val end = timer.endAtElapsedMs
    val now by produceState(SystemClock.elapsedRealtime(), end) {
        while (true) {
            value = SystemClock.elapsedRealtime()
            delay(20_000)
        }
    }
    val minutes = ((end - now + 59_999L) / 60_000L).coerceAtLeast(1L).toInt()
    return stringResource(R.string.live_sleep_left, minutes)
}

/** 画质、线路、弹幕、醒目留言、屏蔽、定时停止都收在这一个面板里。 */
@Composable
private fun LiveSettingsSheet(ui: LiveRoomUi, inPage: Boolean, onDismiss: () -> Unit) {
    val vm = ui.vm
    BvOverlay(onDismiss = onDismiss, maxWidth = 560.dp, tvWidth = 440.dp) {
        BvOverlayHeader(stringResource(R.string.live_player_menu_title), subtitle = vm.title)
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val qualities = vm.playInfo?.qualities.orEmpty()
            if (vm.living && qualities.isNotEmpty() && !vm.audioOnly) {
                SettingGroup(stringResource(R.string.live_player_menu_quality)) {
                    qualities.forEach { (qn, name) ->
                        BvChip(text = name, selected = qn == vm.currentQn, onClick = { ui.switchQuality(qn) })
                    }
                }
            }
            val lines = vm.playInfo?.lines?.size ?: 0
            if (vm.living && lines > 0) {
                SettingGroup(stringResource(R.string.live_player_menu_line)) {
                    repeat(lines) { index ->
                        BvChip(
                            text = stringResource(R.string.live_player_line_label, index + 1),
                            selected = index == vm.currentLineIndex,
                            onClick = { ui.switchLine(index) },
                        )
                    }
                    BvChip(
                        text = stringResource(R.string.live_reconnect),
                        selected = false,
                        onClick = { vm.refreshStream() },
                        icon = painterResource(R.drawable.ic_refresh_24),
                    )
                }
            }
            SettingGroup(stringResource(R.string.live_player_menu_danmaku)) {
                BvChip(
                    text = stringResource(
                        if (ui.danmakuOn) R.string.live_player_danmaku_on else R.string.live_player_danmaku_off
                    ),
                    selected = ui.danmakuOn,
                    onClick = { ui.danmakuOn = !ui.danmakuOn },
                )
                BvChip(
                    text = vm.shield
                        ?.let { stringResource(R.string.live_shield_count, it.keywords.size, it.users.size) }
                        ?: stringResource(R.string.live_shield),
                    selected = false,
                    onClick = { ui.gate.withLogin { ui.open(LiveSheet.Shield) } },
                    icon = painterResource(R.drawable.ic_shield_24),
                )
                BvChip(
                    text = stringResource(R.string.live_entry_hints),
                    selected = ui.entryHints,
                    onClick = { ui.changeEntryHints(!ui.entryHints) },
                )
            }
            SettingGroup(stringResource(R.string.live_filter_level)) {
                FilterLevels.forEach { level ->
                    BvChip(
                        text = if (level == 0) stringResource(R.string.live_filter_level_all)
                        else stringResource(R.string.live_filter_level_value, level),
                        selected = level == ui.minLevel,
                        onClick = { ui.changeMinLevel(level) },
                    )
                }
            }
            SettingGroup(stringResource(R.string.live_super_chat_mode)) {
                LiveSuperChatMode.entries.forEach { mode ->
                    BvChip(
                        text = stringResource(
                            when (mode) {
                                LiveSuperChatMode.WhileValid -> R.string.live_super_chat_mode_valid
                                LiveSuperChatMode.Always -> R.string.live_super_chat_mode_always
                                LiveSuperChatMode.Hidden -> R.string.live_super_chat_mode_hidden
                            }
                        ),
                        selected = mode == ui.superChatMode,
                        onClick = { ui.changeSuperChatMode(mode) },
                    )
                }
            }
            LiveSleepGroup()
            SettingGroup(stringResource(R.string.live_other)) {
                BvChip(
                    text = stringResource(R.string.live_audio_only),
                    selected = vm.audioOnly,
                    onClick = { ui.setAudioOnly(!vm.audioOnly) },
                    icon = painterResource(R.drawable.ic_headphones_24),
                )
                BvChip(
                    text = stringResource(R.string.live_tab_rank),
                    selected = false,
                    onClick = {
                        onDismiss()
                        if (inPage) ui.tab = LiveTab.Rank else ui.open(LiveSheet.Tab(LiveTab.Rank))
                    },
                )
                BvChip(
                    text = stringResource(R.string.live_open_anchor),
                    selected = false,
                    onClick = { ui.openUser(vm.anchorId) },
                )
                BvChip(
                    text = stringResource(R.string.live_copy_link),
                    selected = false,
                    onClick = { ui.copy(ui.roomUrl) },
                )
                BvChip(
                    text = stringResource(R.string.live_player_share),
                    selected = false,
                    onClick = {
                        onDismiss()
                        ui.share()
                    },
                )
            }
        }
    }
}

@Composable
private fun SettingGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = BvType.Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) { content() }
    }
}

/** 到点以后做什么，用播放器里选过的（暂停、回首页、退出） */
@Composable
private fun LiveSleepGroup() {
    val timer by SleepTimer.state.collectAsState()
    val left = liveSleepLabel()
    SettingGroup(listOfNotNull(stringResource(R.string.live_sleep), left).joinToString(" · ")) {
        // 播放器里自定义过的时长也列出来
        val choices = (SleepMinutes + timer.minutes).distinct().sorted()
        choices.forEach { minutes ->
            BvChip(
                text = if (minutes == 0) stringResource(R.string.live_sleep_off)
                else stringResource(R.string.live_sleep_minutes, minutes),
                selected = minutes == timer.minutes,
                onClick = { SleepTimer.set(minutes, timer.waitForEnd, timer.action) },
            )
        }
    }
}

// ------------------------------------------------------------- 屏蔽

/** 账号里的屏蔽词和屏蔽的人 */
@Composable
private fun LiveShieldSheet(ui: LiveRoomUi, onDismiss: () -> Unit) {
    val vm = ui.vm
    val rules = vm.shield
    val error = vm.shieldError
    var page by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { if (vm.shield == null) vm.loadShield() }
    BvOverlay(onDismiss = onDismiss, maxWidth = 560.dp, tvWidth = 440.dp, autoFocus = overlayFocusOnKeys) {
        BvOverlayHeader(stringResource(R.string.live_shield), subtitle = stringResource(R.string.live_shield_subtitle))
        when {
            !ui.gate.isLoggedIn -> ShieldPlaceholder { PageMessage(stringResource(R.string.live_shield_login)) }
            rules == null && error != null ->
                ShieldPlaceholder { PageMessage(error.userMessage(), onRetry = { vm.loadShield() }) }

            rules == null -> ShieldPlaceholder { FullPageLoading() }
            else -> {
                BvTabRow(
                    tabs = listOf(
                        stringResource(R.string.live_shield_keywords, rules.keywords.size),
                        stringResource(R.string.live_shield_users, rules.users.size),
                    ),
                    selected = page,
                    onSelect = { page = it },
                    horizontalPadding = 0.dp,
                )
                if (page == 0) ShieldKeywords(ui, rules.keywords) else ShieldUsers(ui, rules.users)
            }
        }
    }
}

@Composable
private fun ColumnScope.ShieldPlaceholder(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .heightIn(min = 200.dp, max = 320.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun ColumnScope.ShieldKeywords(ui: LiveRoomUi, keywords: List<String>) {
    var input by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }

    fun change(keyword: String, shielded: Boolean) {
        if (saving || keyword.isEmpty()) return
        saving = true
        error = null
        ui.gate.run(
            success = ui.text(if (shielded) R.string.live_shield_added else R.string.live_shield_removed),
            showError = !shielded,
            onResult = { failure ->
                saving = false
                if (shielded) {
                    // 没存上就把词留在输入框里
                    if (failure == null) input = "" else error = failure.userMessage()
                }
            },
        ) { ui.vm.setKeywordShielded(it, keyword, shielded) }
    }

    Row(
        Modifier.padding(top = 12.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.weight(1f),
            placeholder = stringResource(R.string.live_shield_keyword_hint),
            error = error,
            onImeAction = { change(input.trim(), true) },
        )
        BvButton(
            text = stringResource(R.string.live_shield_add),
            onClick = { change(input.trim(), true) },
            style = BvButtonStyle.Tonal,
            enabled = input.isNotBlank() && !saving,
        )
    }
    if (keywords.isEmpty()) {
        ShieldEmpty(stringResource(R.string.live_shield_keyword_empty))
    } else {
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(keywords.distinct(), key = { it }) { keyword ->
                ShieldRow(keyword) { removing = keyword }
            }
        }
    }
    removing?.let { keyword ->
        ShieldRemoveDialog(
            stringResource(R.string.live_shield_remove_keyword, keyword),
            onConfirm = { change(keyword, false) },
            onDismiss = { removing = null },
        )
    }
}

@Composable
private fun ColumnScope.ShieldUsers(ui: LiveRoomUi, users: List<LiveShieldUser>) {
    var removing by remember { mutableStateOf<LiveShieldUser?>(null) }
    if (users.isEmpty()) {
        ShieldEmpty(stringResource(R.string.live_shield_user_empty))
    } else {
        LazyColumn(
            Modifier
                .weight(1f, fill = false)
                .padding(top = 8.dp)
        ) {
            items(users.distinctBy { it.uid }, key = { it.uid }) { user ->
                ShieldRow(user.name.ifBlank { user.uid.toString() }) { removing = user }
            }
        }
    }
    removing?.let { user ->
        ShieldRemoveDialog(
            stringResource(R.string.live_shield_remove_user, user.name.ifBlank { user.uid.toString() }),
            onConfirm = { ui.shieldUser(user, false) },
            onDismiss = { removing = null },
        )
    }
}

@Composable
private fun ShieldEmpty(text: String) {
    Text(
        text,
        modifier = Modifier.padding(vertical = 24.dp),
        style = BvType.Body,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 点整行就能取消，电视上不用再找行里的小按钮 */
@Composable
private fun ShieldRow(text: String, onRemove: () -> Unit) {
    BvListItem(
        title = text,
        onClick = onRemove,
        trailing = {
            Text(
                stringResource(R.string.live_shield_remove_confirm),
                style = BvType.Label,
                color = MaterialTheme.colorScheme.error,
            )
        },
        focusScale = 1.02f,
    )
}

@Composable
private fun ShieldRemoveDialog(text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) = BvConfirmDialog(
    title = stringResource(R.string.live_shield_remove_title),
    text = text,
    confirmText = stringResource(R.string.live_shield_remove_confirm),
    onConfirm = onConfirm,
    onDismiss = onDismiss,
    danger = false,
)
