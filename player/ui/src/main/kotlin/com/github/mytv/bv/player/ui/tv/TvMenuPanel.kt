@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.tv

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.bv.player.entity.PlaybackSpeed
import com.github.mytv.bv.player.entity.PlayerAudioEffects
import com.github.mytv.bv.player.ui.DanmakuLikes
import com.github.mytv.bv.player.ui.DanmakuSpeed
import com.github.mytv.bv.player.ui.PlayerExtraActions
import com.github.mytv.bv.player.ui.PlayerMenuState
import com.github.mytv.bv.player.ui.PlayerPanelTab
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.design.BvKey
import com.github.mytv.bv.player.ui.design.PlayerListItem
import com.github.mytv.bv.player.ui.design.onBvKey
import com.github.mytv.bv.player.ui.formatDanmakuArea
import com.github.mytv.bv.player.ui.formatPercent
import com.github.mytv.bv.player.ui.formatSpeed
import com.github.mytv.bv.player.ui.formatSubtitleOffset
import com.github.mytv.bv.player.ui.label
import com.github.mytv.bv.player.ui.rememberSleepTimerText
import com.github.mytv.bv.player.ui.touch.SubtitleOffId
import com.github.mytv.bv.player.ui.touch.secondarySubtitleOptions
import com.github.mytv.bv.player.ui.touch.updateAudio
import com.github.mytv.bv.util.requestFocus
import kotlin.math.abs
import kotlin.math.roundToInt

private val CategoryText = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)

/**
 * 电视菜单面板（长按确认或菜单键打开）：左列分类（聚焦即选中），右列选项。
 * 取值多的选项只显示当前值，确认后进下一页；开关和微调直接在行上改。
 * 下一页按返回或左键回来，焦点落回打开它的那一行。
 *
 * @param focusOption 打开时焦点直接落在倍速微调上（控制栏「倍速」按钮打开时），否则落在分类上
 * @param onCompactChange 字幕样式页把面板缩到右下角，外面跟着收起控制层，看得到真实位置
 */
@Composable
internal fun TvMenuPanel(
    menuState: PlayerMenuState,
    actions: PlayerExtraActions,
    likes: DanmakuLikes,
    category: PlayerPanelTab,
    onCategoryChange: (PlayerPanelTab) -> Unit,
    positionMs: () -> Long,
    onSeek: (Long) -> Unit,
    onCompactChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    focusOption: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val categoryRequesters = remember { PlayerPanelTab.entries.associateWith { FocusRequester() } }
    val speedRequester = remember { FocusRequester() }
    val rowRequesters = remember { TvMenuPage.entries.associateWith { FocusRequester() } }
    // 放在外面记住：从下一页回来时列表还停在原来的位置
    val listState = rememberLazyListState()

    var page by remember { mutableStateOf<TvMenuPage?>(null) }
    var returnTo by remember { mutableStateOf<TvMenuPage?>(null) }
    val openPage: (TvMenuPage) -> Unit = {
        page = it
        onCompactChange(it == TvMenuPage.SubtitleStyle)
    }
    val closePage: () -> Unit = {
        returnTo = page
        page = null
        onCompactChange(false)
    }

    LaunchedEffect(Unit) {
        (if (focusOption) speedRequester else categoryRequesters.getValue(category)).requestFocus(scope)
    }
    LaunchedEffect(page) {
        if (page == null) {
            returnTo?.let { rowRequesters.getValue(it).requestFocus(scope) }
            returnTo = null
        }
    }
    LaunchedEffect(category) { listState.scrollToItem(0) }
    BackHandler(enabled = page != null, onBack = closePage)

    TvPanelShell(modifier = modifier, compact = page == TvMenuPage.SubtitleStyle) {
        val currentPage = page
        if (currentPage != null) {
            TvMenuPageContent(
                page = currentPage,
                menuState = menuState,
                actions = actions,
                likes = likes,
                onSeek = onSeek,
                onBack = closePage,
            )
        } else Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .width(88.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(vertical = 16.dp, horizontal = 8.dp)
                    // 左边没有东西，别让焦点跑到控制栏上
                    .onBvKey { it == BvKey.Left }
                    .focusRestorer(categoryRequesters.getValue(category))
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PlayerPanelTab.entries.forEach { item ->
                    PlayerListItem(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(categoryRequesters.getValue(item)),
                        onClick = { onCategoryChange(item) },
                        selected = item == category,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        onFocused = { if (it) onCategoryChange(item) },
                    ) {
                        Text(
                            text = stringResource(item.labelRes),
                            style = CategoryText,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                        )
                    }
                }
            }

            val sleepText = rememberSleepTimerText(actions.sleepTimer)
            val menu = TvMenuScope(
                state = menuState,
                actions = actions,
                context = LocalContext.current,
                positionMs = positionMs,
                openPage = openPage,
                rowRequesters = rowRequesters,
                focusRow = { rowRequesters.getValue(it).requestFocus(scope) },
                speedRequester = speedRequester,
                sleepText = sleepText,
            )
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusRestorer()
                    .focusGroup(),
                state = listState,
                contentPadding = PaddingValues(vertical = 16.dp, horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                when (category) {
                    PlayerPanelTab.Picture -> pictureRows(menu)
                    PlayerPanelTab.Speed -> speedRows(menu)
                    PlayerPanelTab.Audio -> audioRows(menu)
                    PlayerPanelTab.Danmaku -> danmakuRows(menu)
                    PlayerPanelTab.Subtitle -> subtitleRows(menu)
                    PlayerPanelTab.Others -> othersRows(menu)
                }
            }
        }
    }
}

private class TvMenuScope(
    val state: PlayerMenuState,
    val actions: PlayerExtraActions,
    val context: Context,
    val positionMs: () -> Long,
    val openPage: (TvMenuPage) -> Unit,
    val rowRequesters: Map<TvMenuPage, FocusRequester>,
    val focusRow: (TvMenuPage) -> Unit,
    val speedRequester: FocusRequester,
    val sleepText: String?,
)

/** 进下一页的一行：标题就是那一页的标题，右边写当前值。 */
private fun LazyListScope.pageRow(menu: TvMenuScope, page: TvMenuPage, value: String?, note: String? = null) {
    item(key = page.name, contentType = "row") {
        TvActionRow(
            modifier = Modifier.focusRequester(menu.rowRequesters.getValue(page)),
            title = stringResource(page.titleRes),
            value = value,
            note = note,
            opensPage = true,
            onClick = { menu.openPage(page) },
        )
    }
}

private fun LazyListScope.switchRow(
    titleRes: Int,
    checked: Boolean,
    noteRes: Int? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    item(key = "switch-$titleRes", contentType = "row") {
        TvSwitchRow(
            title = stringResource(titleRes),
            checked = checked,
            note = noteRes?.let { stringResource(it) },
            onCheckedChange = onCheckedChange,
        )
    }
}

private fun LazyListScope.actionRow(titleRes: Int, value: String? = null, noteRes: Int? = null, onClick: () -> Unit) {
    item(key = "action-$titleRes", contentType = "row") {
        TvActionRow(
            title = stringResource(titleRes),
            value = value,
            note = noteRes?.let { stringResource(it) },
            onClick = onClick,
        )
    }
}

private fun LazyListScope.adjustRow(
    titleRes: Int,
    value: String,
    onStep: (Int) -> Unit,
    onReset: () -> Unit,
    requester: FocusRequester? = null,
    noteRes: Int? = null,
) {
    item(key = "adjust-$titleRes", contentType = "row") {
        TvAdjustRow(
            modifier = if (requester != null) Modifier.focusRequester(requester) else Modifier,
            title = stringResource(titleRes),
            value = value,
            onStep = onStep,
            onReset = onReset,
            note = noteRes?.let { stringResource(it) },
        )
    }
}

private fun LazyListScope.pictureRows(menu: TvMenuScope) {
    val state = menu.state
    val context = menu.context
    pageRow(menu, TvMenuPage.Aspect, state.aspectRatio.getDisplayName(context))
    if (state.availableResolutions.isNotEmpty()) {
        pageRow(menu, TvMenuPage.Resolution, state.resolution.getDisplayName(context))
    }
    if (state.availableVideoCodecs.isNotEmpty()) {
        pageRow(menu, TvMenuPage.Codec, state.videoCodec.getDisplayName(context))
    }
    actionRow(
        titleRes = R.string.player_ui_rotate_title,
        value = context.getString(R.string.player_ui_unit_degree, state.orientation.rotation),
        noteRes = R.string.player_ui_orientation_note,
        onClick = state::rotate,
    )
    switchRow(R.string.player_ui_mirror, state.orientation.mirrored) { state.toggleMirror() }
}

private fun LazyListScope.speedRows(menu: TvMenuScope) {
    val state = menu.state
    val context = menu.context
    val presets = state.panel.speedPresets
    adjustRow(
        titleRes = R.string.player_ui_speed_fine,
        value = formatSpeed(context, state.speed),
        onStep = { state.setSpeed(state.speed + it * PlaybackSpeed.STEP) },
        onReset = { state.setSpeed(1f) },
        requester = menu.speedRequester,
        noteRes = R.string.player_ui_speed_fine_note,
    )
    item(key = "presets-title", contentType = "heading") {
        Eyebrow(stringResource(R.string.player_ui_speed_presets), 10.dp)
    }
    presets.forEach { speed ->
        item(key = "preset-$speed", contentType = "option") {
            val selected = abs(speed - state.speed) < 0.001f
            OptionItem(
                text = formatSpeed(context, speed),
                selected = selected,
                note = if (selected && state.panel.speedSessionOnly) {
                    stringResource(R.string.player_ui_speed_session_only)
                } else {
                    null
                },
                onClick = { state.setSpeed(speed) },
            )
        }
    }
    val inPresets = presets.any { abs(it - state.speed) < 0.001f }
    if (!inPresets || state.isSpeedPresetRemovable(state.speed)) {
        // 加入和移除共用一行，点完焦点还在原处
        item(key = "preset-toggle", contentType = "row") {
            TvActionRow(
                title = stringResource(
                    if (inPresets) R.string.player_ui_speed_preset_remove else R.string.player_ui_speed_preset_add
                ),
                value = formatSpeed(context, state.speed),
                onClick = {
                    val speed = state.speed
                    state.updatePanel { panel ->
                        val others = panel.speedPresets.filter { abs(it - speed) >= 0.001f }
                        panel.copy(speedPresets = if (inPresets) others else (others + speed).sorted())
                    }
                },
            )
        }
    }
    actionRow(R.string.player_ui_speed_preset_reset) {
        state.updatePanel { it.copy(speedPresets = PlaybackSpeed.DefaultPresets) }
    }
    switchRow(
        titleRes = R.string.player_ui_speed_session_only,
        checked = state.panel.speedSessionOnly,
        noteRes = R.string.player_ui_speed_session_only_tv_note,
    ) { only ->
        state.updatePanel {
            it.copy(speedSessionOnly = only, defaultSpeed = if (only) it.defaultSpeed else state.speed)
        }
    }
    adjustRow(
        titleRes = R.string.player_ui_gesture_long_press_speed,
        value = formatSpeed(context, state.panel.longPressSpeed),
        onStep = { step ->
            state.updatePanel {
                it.copy(longPressSpeed = PlaybackSpeed.snap(it.longPressSpeed + step * PlaybackSpeed.STEP))
            }
        },
        onReset = { state.updatePanel { it.copy(longPressSpeed = 2f) } },
    )
}

private fun LazyListScope.audioRows(menu: TvMenuScope) {
    val state = menu.state
    val context = menu.context
    val audio = state.panel.audio
    if (state.availableAudios.isNotEmpty()) {
        pageRow(menu, TvMenuPage.AudioQuality, state.audio.getDisplayName(context))
    }
    if (state.audioLanguages.size > 1) {
        pageRow(
            menu,
            TvMenuPage.AudioTrack,
            state.audioLanguages.find { it.code == state.audioLanguage }?.label(context),
        )
    }
    pageRow(menu, TvMenuPage.Balance, audio.balance.getDisplayName(context))
    adjustRow(
        titleRes = R.string.player_ui_audio_gain,
        value = formatPercent(audio.gainPercent / 100f),
        onStep = { step ->
            state.updateAudio {
                val gain = it.gainPercent + step * PlayerAudioEffects.GAIN_STEP
                it.copy(gainPercent = gain.coerceIn(100, PlayerAudioEffects.MAX_GAIN))
            }
        },
        onReset = { state.updateAudio { it.copy(gainPercent = 100) } },
        noteRes = R.string.player_ui_tv_adjust_note,
    )
    // 播放器自身的音量：与系统音量（遥控音量键）互不影响
    adjustRow(
        titleRes = R.string.player_ui_panel_volume,
        value = formatPercent(state.volume),
        onStep = { state.setVolume((((state.volume * 20).roundToInt() + it) / 20f).coerceIn(0f, 1f)) },
        onReset = { state.setVolume(1f) },
    )
    pageRow(menu, TvMenuPage.Channel, audio.channelMode.label(context))
    switchRow(R.string.player_ui_skip_silence, audio.skipSilence, R.string.player_ui_skip_silence_note) { on ->
        state.updateAudio { it.copy(skipSilence = on) }
    }
    val timer = menu.actions.sleepTimer ?: return
    pageRow(
        menu,
        TvMenuPage.SleepMinutes,
        menu.sleepText ?: context.getString(R.string.player_ui_off),
    )
    pageRow(menu, TvMenuPage.SleepAction, timer.action.label(context))
    switchRow(R.string.player_ui_sleep_wait_end, timer.waitForEnd) {
        menu.actions.setSleepTimer(timer.minutes, it, timer.action)
    }
}

private fun LazyListScope.danmakuRows(menu: TvMenuScope) {
    val state = menu.state
    val context = menu.context
    val style = state.panel.danmaku
    switchRow(R.string.player_ui_danmaku_show, state.danmakuEnabled) { state.setDanmakuEnabled(it) }
    if (menu.actions.danmakuInteractive) {
        actionRow(R.string.player_ui_danmaku_compose, noteRes = R.string.player_ui_danmaku_compose_tv_note) {
            menu.actions.openDanmakuComposer(menu.positionMs())
        }
    }
    if (menu.actions.danmakuInteractive || state.config.danmakuList.isNotEmpty()) {
        pageRow(
            menu,
            TvMenuPage.DanmakuListPage,
            value = null,
            note = if (menu.actions.danmakuInteractive) {
                context.getString(R.string.player_ui_danmaku_list_tv_note)
            } else {
                null
            },
        )
    }
    pageRow(menu, TvMenuPage.Area, formatDanmakuArea(context, state.danmakuArea))
    pageRow(menu, TvMenuPage.Scale, formatPercent(state.danmakuScale))
    pageRow(menu, TvMenuPage.Stroke, strokeLabel(context, style.strokeWidth))
    pageRow(menu, TvMenuPage.Opacity, formatPercent(state.danmakuOpacity))
    pageRow(
        menu,
        TvMenuPage.DanmakuSpeedPage,
        context.getString(DanmakuSpeed.of(state.danmakuDuration).labelRes),
    )
    switchRow(R.string.player_ui_danmaku_bold, style.bold) { on -> state.updateDanmakuStyle { it.copy(bold = on) } }
    pageRow(menu, TvMenuPage.LineHeight, formatPercent(style.lineHeight))
    pageRow(menu, TvMenuPage.Density, state.danmakuLaneDensity.label(context))
    pageRow(menu, TvMenuPage.DanmakuTypes, value = null)
    switchRow(R.string.player_ui_danmaku_merge, style.mergeDuplicates, R.string.player_ui_danmaku_merge_note) { on ->
        state.updateDanmakuStyle { it.copy(mergeDuplicates = on) }
    }
    switchRow(R.string.player_ui_danmaku_advanced, style.showAdvanced, R.string.player_ui_danmaku_advanced_note) { on ->
        state.updateDanmakuStyle { it.copy(showAdvanced = on) }
    }
    switchRow(R.string.player_ui_danmaku_mask, state.danmakuMask) { state.setDanmakuMask(it) }
    pageRow(
        menu,
        TvMenuPage.FilterLevel,
        context.getString(R.string.player_ui_danmaku_filter_level_value, state.danmakuFilterLevel),
    )
    menu.actions.danmakuRuleCount?.let { count ->
        actionRow(
            titleRes = R.string.player_ui_danmaku_rules,
            value = context.getString(R.string.player_ui_danmaku_rules_count, count),
            onClick = menu.actions::openDanmakuRules,
        )
    }
}

private fun LazyListScope.subtitleRows(menu: TvMenuScope) {
    val state = menu.state
    val context = menu.context
    val actions = menu.actions
    state.subtitleError?.let { message ->
        item(key = "subtitle-error", contentType = "row") {
            TvActionRow(
                title = stringResource(R.string.player_ui_retry),
                note = message,
                onClick = {
                    actions.retrySubtitle()
                    // 重试后这一行会消失，焦点先挪到字幕选择上
                    menu.focusRow(TvMenuPage.PrimarySubtitle)
                },
            )
        }
    }
    val current = state.subtitleTracks.find { it.id == state.subtitleId }
    val hasTracks = state.subtitleTracks.any { it.id != SubtitleOffId }
    if (hasTracks) {
        pageRow(menu, TvMenuPage.PrimarySubtitle, current?.label(context))
    } else {
        item(key = "subtitle-empty", contentType = "heading") {
            Eyebrow(stringResource(R.string.player_ui_subtitle_empty), 0.dp)
        }
    }
    val showing = current != null && current.id != SubtitleOffId
    if (actions.subtitleTools && showing && state.secondarySubtitleOptions.isNotEmpty()) {
        pageRow(
            menu,
            TvMenuPage.SecondarySubtitle,
            state.secondarySubtitleOptions.find { it.id == state.secondarySubtitleId }?.label(context)
                ?: context.getString(R.string.player_ui_subtitle_secondary_none),
        )
    }
    pageRow(menu, TvMenuPage.SubtitleStyle, value = null, note = context.getString(R.string.player_ui_subtitle_style_tv_note))
    if (actions.subtitleTools) {
        adjustRow(
            titleRes = R.string.player_ui_subtitle_offset,
            value = formatSubtitleOffset(context, state.subtitleOffsetMs),
            onStep = { actions.setSubtitleOffset(state.subtitleOffsetMs + it * 100L) },
            onReset = { actions.setSubtitleOffset(0L) },
            noteRes = R.string.player_ui_tv_adjust_note,
        )
        actionRow(
            titleRes = R.string.player_ui_subtitle_open_file,
            noteRes = R.string.player_ui_subtitle_open_file_note,
            onClick = actions::openLocalSubtitle,
        )
        if (showing && state.config.currentSubtitleData.isNotEmpty()) {
            actionRow(R.string.player_ui_subtitle_save_file, onClick = actions::exportSubtitle)
        }
    }
}

private fun LazyListScope.othersRows(menu: TvMenuScope) {
    val state = menu.state
    pageRow(menu, TvMenuPage.PlayModePage, state.playMode.getDisplayName(menu.context))
    switchRow(R.string.player_ui_section_debug_info, state.showDebugInfo) { state.setShowDebugInfo(it) }
}
