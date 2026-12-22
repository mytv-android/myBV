@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.touch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.bv.player.entity.AudioBalanceLevel
import com.github.mytv.bv.player.entity.AudioChannelMode
import com.github.mytv.bv.player.entity.PlayMode
import com.github.mytv.bv.player.entity.PlaybackSpeed
import com.github.mytv.bv.player.entity.PlayerAudioEffects
import com.github.mytv.bv.player.entity.PlayerGestureSettings
import com.github.mytv.bv.player.entity.SleepTimerAction
import com.github.mytv.bv.player.entity.SleepTimerState
import com.github.mytv.bv.player.entity.VideoAspectRatio
import com.github.mytv.bv.player.entity.VideoListItem
import com.github.mytv.bv.player.entity.VideoListItemData
import com.github.mytv.bv.player.entity.VideoListUgcEpisode
import com.github.mytv.bv.player.entity.VideoListUgcEpisodeTitle
import com.github.mytv.bv.player.ui.DanmakuComposerState
import com.github.mytv.bv.player.ui.DanmakuLikes
import com.github.mytv.bv.player.ui.PlayerExtraActions
import com.github.mytv.bv.player.ui.PlayerMenuState
import com.github.mytv.bv.player.ui.PlayerPanelTab
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.SleepTimerMinutes
import com.github.mytv.bv.player.ui.design.ExpressiveSlider
import com.github.mytv.bv.player.ui.design.PlayerButton
import com.github.mytv.bv.player.ui.design.PlayerButtonStyle
import com.github.mytv.bv.player.ui.design.PlayerChip
import com.github.mytv.bv.player.ui.design.PlayerListItem
import com.github.mytv.bv.player.ui.design.PlayerRoundButton
import com.github.mytv.bv.player.ui.design.PlayerType
import com.github.mytv.bv.player.ui.displayTitle
import com.github.mytv.bv.player.ui.formatPercent
import com.github.mytv.bv.player.ui.formatSpeed
import com.github.mytv.bv.player.ui.indexOfCid
import com.github.mytv.bv.player.ui.label
import com.github.mytv.bv.player.ui.lazyContentType
import com.github.mytv.bv.player.ui.rememberSleepTimerText
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class TouchPanel { None, Settings, Episodes }

/** 面板所在的位置，决定弹幕页放不放输入框、内容排几栏。 */
internal enum class PanelForm {
    /** 手机右侧 320dp */
    Phone,

    /** 平板右侧 380dp */
    Side,

    /** 双面屏、展开的书本姿态：占满右屏 */
    Screen,

    /** 桌面半开：占满下半屏，左右两栏 */
    Bottom,
}

/** 面板里会离开面板或离开播放器的动作。为 null 的入口不显示。 */
internal class TouchPanelCallbacks(
    val onPlayNewVideo: (VideoListItem) -> Unit,
    val onShare: (() -> Unit)?,
    val onDownload: (() -> Unit)?,
    val onSubmitSponsorSegment: (() -> Unit)?,
    val onEnterPictureInPicture: (() -> Unit)?,
    val onSeek: (Long) -> Unit,
    val onOpenComposer: () -> Unit,
    /** 返回上一级：从选集回到设置，或收起面板 */
    val onBack: () -> Unit,
    /** 分享、下载、画中画会拉起别的界面，先把面板收掉 */
    val onLeavePanel: () -> Unit,
)

/** 面板内容。外壳（圆角、宽度、背景）由 [TouchController] 按位置给。 */
@Composable
internal fun TouchPanelContent(
    panel: TouchPanel,
    tab: PlayerPanelTab,
    onTabChange: (PlayerPanelTab) -> Unit,
    form: PanelForm,
    menuState: PlayerMenuState,
    actions: PlayerExtraActions,
    likes: DanmakuLikes,
    composer: DanmakuComposerState,
    callbacks: TouchPanelCallbacks,
    modifier: Modifier = Modifier,
) {
    if (panel == TouchPanel.Episodes) {
        EpisodesPanel(menuState = menuState, callbacks = callbacks, modifier = modifier)
        return
    }
    Column(modifier = modifier.fillMaxSize()) {
        PanelTabRow(
            modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
            selected = tab,
            onSelect = onTabChange,
        )
        // 换分类时滚动位置从头开始
        key(tab) {
            when (tab) {
                PlayerPanelTab.Picture -> PicturePanel(form, menuState)
                PlayerPanelTab.Speed -> SpeedPanel(form, menuState)
                PlayerPanelTab.Audio -> AudioPanel(form, menuState, actions)
                PlayerPanelTab.Danmaku -> DanmakuPanel(form, menuState, actions, likes, composer, callbacks)
                PlayerPanelTab.Subtitle -> SubtitlePanel(form, menuState, actions)
                PlayerPanelTab.Others -> OthersPanel(form, menuState, callbacks)
            }
        }
    }
}

/** 一栏或左右两栏；每栏各自滚动。 */
@Composable
internal fun PanelColumns(
    form: PanelForm,
    first: @Composable ColumnScope.() -> Unit,
    second: @Composable ColumnScope.() -> Unit,
) {
    if (form == PanelForm.Bottom) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            HalfColumn(first)
            HalfColumn(second)
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            first()
            second()
        }
    }
}

@Composable
private fun RowScope.HalfColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

// ------------------------------------------------------------------ 画面

@Composable
private fun PicturePanel(form: PanelForm, menuState: PlayerMenuState) {
    val context = LocalContext.current
    PanelColumns(
        form = form,
        first = {
            AspectRatioSection(menuState)
            PanelSection(stringResource(R.string.player_ui_section_orientation)) {
                ChipFlow {
                    PlayerButton(
                        text = stringResource(R.string.player_ui_rotate, menuState.orientation.rotation),
                        icon = painterResource(R.drawable.ic_rotate_right_24),
                        onClick = menuState::rotate,
                    )
                    PlayerButton(
                        text = stringResource(R.string.player_ui_mirror),
                        icon = painterResource(R.drawable.ic_flip_24),
                        style = if (menuState.orientation.mirrored) {
                            PlayerButtonStyle.Filled
                        } else {
                            PlayerButtonStyle.Tonal
                        },
                        onClick = menuState::toggleMirror,
                    )
                }
                PanelNote(stringResource(R.string.player_ui_orientation_note))
            }
        },
        second = {
            if (menuState.availableResolutions.isNotEmpty()) {
                PanelSection(stringResource(R.string.player_ui_panel_quality)) {
                    ChoiceChips(
                        options = menuState.availableResolutions,
                        label = { it.getDisplayName(context) },
                        isSelected = { it == menuState.resolution },
                        onSelect = menuState::selectResolution,
                    )
                }
            }
            if (menuState.availableVideoCodecs.isNotEmpty()) {
                PanelSection(stringResource(R.string.player_ui_section_codec)) {
                    ChoiceChips(
                        options = menuState.availableVideoCodecs,
                        label = { it.getDisplayName(context) },
                        isSelected = { it == menuState.videoCodec },
                        onSelect = menuState::selectVideoCodec,
                    )
                }
            }
        },
    )
}

@Composable
private fun AspectRatioSection(menuState: PlayerMenuState) {
    val context = LocalContext.current
    PanelSection(stringResource(R.string.player_ui_section_aspect_ratio)) {
        ChoiceChips(
            options = AspectRatioOptions,
            label = { it.getDisplayName(context) },
            isSelected = { it == menuState.aspectRatio },
            onSelect = menuState::setAspectRatio,
        )
    }
}

/** 画幅按设计稿的顺序排，不跟枚举的声明顺序（那是保存时用的）。 */
internal val AspectRatioOptions = listOf(
    VideoAspectRatio.Default,
    VideoAspectRatio.Crop,
    VideoAspectRatio.Stretch,
    VideoAspectRatio.EqualWidth,
    VideoAspectRatio.EqualHeight,
    VideoAspectRatio.SixteenToNine,
    VideoAspectRatio.FourToThree,
    VideoAspectRatio.NineToSixteen,
    VideoAspectRatio.Original,
)

// ------------------------------------------------------------------ 倍速

private val BigValueStyle = TextStyle(
    fontSize = 22.sp,
    lineHeight = 28.sp,
    fontWeight = FontWeight.ExtraBold,
    fontFeatureSettings = PlayerType.TabularNum,
)

@Composable
private fun SpeedPanel(form: PanelForm, menuState: PlayerMenuState) {
    PanelColumns(
        form = form,
        first = {
            SpeedAdjuster(menuState)
            SpeedPresets(menuState)
            PanelDivider()
            PanelSwitch(
                title = stringResource(R.string.player_ui_speed_session_only),
                subtitle = stringResource(
                    R.string.player_ui_speed_session_only_note,
                    formatSpeed(LocalContext.current, menuState.speed),
                ),
                checked = menuState.panel.speedSessionOnly,
                onCheckedChange = { only ->
                    menuState.updatePanel {
                        it.copy(
                            speedSessionOnly = only,
                            defaultSpeed = if (only) it.defaultSpeed else menuState.speed,
                        )
                    }
                },
            )
        },
        second = {
            if (form == PanelForm.Bottom) {
                // 下半屏左右两栏：把最常一起调的画幅、配音和增益放在倍速旁边
                AspectRatioSection(menuState)
                AudioLanguageSection(menuState)
                GainSlider(menuState)
            }
            PanelDivider()
            GestureSection(menuState)
        },
    )
}

@Composable
private fun SpeedAdjuster(menuState: PlayerMenuState) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            modifier = Modifier.weight(1f),
            text = stringResource(R.string.player_ui_section_speed),
            style = PlayerType.HeroPhone,
        )
        Text(
            text = formatSpeed(context, menuState.speed),
            style = BigValueStyle,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerRoundButton(
            icon = painterResource(R.drawable.ic_remove_24),
            contentDescription = stringResource(R.string.player_ui_cd_slower),
            onClick = { menuState.setSpeed(menuState.speed - PlaybackSpeed.STEP) },
        )
        ExpressiveSlider(
            modifier = Modifier.weight(1f),
            value = menuState.speed,
            onValueChange = { menuState.setSpeed(it) },
            valueRange = PlaybackSpeed.MIN..PlaybackSpeed.MAX,
        )
        PlayerRoundButton(
            icon = painterResource(R.drawable.ic_add_24),
            contentDescription = stringResource(R.string.player_ui_cd_faster),
            onClick = { menuState.setSpeed(menuState.speed + PlaybackSpeed.STEP) },
        )
    }
    PanelNote(stringResource(R.string.player_ui_speed_range_note))
}

@Composable
private fun SpeedPresets(menuState: PlayerMenuState) {
    val context = LocalContext.current
    var managing by rememberSaveable { mutableStateOf(false) }
    val presets = menuState.panel.speedPresets
    ChipFlow {
        presets.forEach { speed ->
            val text = formatSpeed(context, speed)
            if (managing) {
                val removable = menuState.isSpeedPresetRemovable(speed)
                PlayerButton(
                    text = text,
                    icon = if (removable) painterResource(R.drawable.ic_close_24) else null,
                    style = PlayerButtonStyle.Outlined,
                    enabled = removable,
                    onClick = { menuState.updatePanel { it.copy(speedPresets = it.speedPresets - speed) } },
                )
            } else {
                PlayerChip(
                    text = text,
                    selected = abs(menuState.speed - speed) < 0.001f,
                    onClick = { menuState.setSpeed(speed) },
                )
            }
        }
    }
    ChipFlow {
        if (managing) {
            PlayerButton(
                text = stringResource(R.string.player_ui_done),
                icon = painterResource(R.drawable.ic_check_24),
                onClick = { managing = false },
            )
            PlayerButton(
                text = stringResource(R.string.player_ui_speed_preset_reset),
                style = PlayerButtonStyle.Outlined,
                onClick = { menuState.updatePanel { it.copy(speedPresets = PlaybackSpeed.DefaultPresets) } },
            )
        } else {
            PlayerButton(
                text = stringResource(R.string.player_ui_speed_preset_add),
                icon = painterResource(R.drawable.ic_add_24),
                enabled = presets.none { abs(it - menuState.speed) < 0.001f },
                onClick = {
                    val speed = menuState.speed
                    menuState.updatePanel { it.copy(speedPresets = (it.speedPresets + speed).sorted()) }
                },
            )
            PlayerButton(
                text = stringResource(R.string.player_ui_speed_preset_manage),
                style = PlayerButtonStyle.Outlined,
                onClick = { managing = true },
            )
        }
    }
    if (managing) PanelNote(stringResource(R.string.player_ui_speed_preset_note))
}

@Composable
private fun GestureSection(menuState: PlayerMenuState) {
    val context = LocalContext.current
    val gestures = menuState.panel.gestures
    val update: ((PlayerGestureSettings) -> PlayerGestureSettings) -> Unit = { change ->
        menuState.updatePanel { it.copy(gestures = change(it.gestures)) }
    }
    PanelSection(stringResource(R.string.player_ui_section_gesture)) {
        PanelSwitch(
            title = stringResource(R.string.player_ui_gesture_double_tap),
            subtitle = stringResource(R.string.player_ui_gesture_double_tap_note, gestures.doubleTapSeconds),
            checked = gestures.doubleTapSeek,
            onCheckedChange = { on -> update { it.copy(doubleTapSeek = on) } },
        )
        if (gestures.doubleTapSeek) {
            PanelSlider(
                name = stringResource(R.string.player_ui_gesture_double_tap_step),
                valueText = stringResource(R.string.player_ui_unit_seconds, gestures.doubleTapSeconds),
                value = gestures.doubleTapSeconds.toFloat(),
                range = 1f..180f,
                step = 1f,
                onValueChange = { value -> update { it.copy(doubleTapSeconds = value.roundToInt()) } },
            )
        }
        PanelSwitch(
            title = stringResource(R.string.player_ui_gesture_center_swipe),
            checked = gestures.centerSwipeFullscreen,
            onCheckedChange = { on -> update { it.copy(centerSwipeFullscreen = on) } },
        )
        PanelSwitch(
            title = stringResource(R.string.player_ui_gesture_long_press_follow),
            checked = gestures.longPressFollowSpeed,
            onCheckedChange = { on -> update { it.copy(longPressFollowSpeed = on) } },
        )
        if (!gestures.longPressFollowSpeed) {
            PanelSlider(
                name = stringResource(R.string.player_ui_gesture_long_press_speed),
                valueText = formatSpeed(context, menuState.panel.longPressSpeed),
                value = menuState.panel.longPressSpeed,
                range = PlaybackSpeed.MIN..PlaybackSpeed.MAX,
                onValueChange = { value ->
                    menuState.updatePanel { it.copy(longPressSpeed = PlaybackSpeed.snap(value)) }
                },
            )
        }
        PanelSwitch(
            title = stringResource(R.string.player_ui_gesture_seek),
            checked = gestures.seek,
            onCheckedChange = { on -> update { it.copy(seek = on) } },
        )
        if (gestures.seek) {
            PanelSwitch(
                title = stringResource(R.string.player_ui_gesture_seek_by_duration),
                subtitle = stringResource(R.string.player_ui_gesture_seek_by_duration_note),
                checked = gestures.seekByDuration,
                onCheckedChange = { on -> update { it.copy(seekByDuration = on) } },
            )
            if (!gestures.seekByDuration) {
                PanelSlider(
                    name = stringResource(R.string.player_ui_gesture_seek_span),
                    valueText = stringResource(R.string.player_ui_unit_seconds, gestures.seekSpanSeconds),
                    value = gestures.seekSpanSeconds.toFloat(),
                    range = 1f..600f,
                    step = 1f,
                    onValueChange = { value -> update { it.copy(seekSpanSeconds = value.roundToInt()) } },
                )
            }
            PanelSwitch(
                title = stringResource(R.string.player_ui_gesture_seek_reverse),
                checked = gestures.reverseSeek,
                onCheckedChange = { on -> update { it.copy(reverseSeek = on) } },
            )
        }
        PanelSwitch(
            title = stringResource(
                if (gestures.swapSides) {
                    R.string.player_ui_gesture_brightness_right
                } else {
                    R.string.player_ui_gesture_brightness_left
                }
            ),
            checked = gestures.brightness,
            onCheckedChange = { on -> update { it.copy(brightness = on) } },
        )
        PanelSwitch(
            title = stringResource(
                if (gestures.swapSides) {
                    R.string.player_ui_gesture_volume_left
                } else {
                    R.string.player_ui_gesture_volume_right
                }
            ),
            checked = gestures.volume,
            onCheckedChange = { on -> update { it.copy(volume = on) } },
        )
        PanelSwitch(
            title = stringResource(R.string.player_ui_gesture_swap_sides),
            checked = gestures.swapSides,
            onCheckedChange = { on -> update { it.copy(swapSides = on) } },
        )
        PanelSwitch(
            title = stringResource(R.string.player_ui_gesture_pinch),
            checked = gestures.pinchZoom,
            onCheckedChange = { on -> update { it.copy(pinchZoom = on) } },
        )
    }
}

// ------------------------------------------------------------------ 声音

@Composable
private fun AudioPanel(form: PanelForm, menuState: PlayerMenuState, actions: PlayerExtraActions) {
    val context = LocalContext.current
    val audio = menuState.panel.audio
    PanelColumns(
        form = form,
        first = {
            if (menuState.availableAudios.isNotEmpty()) {
                PanelSection(stringResource(R.string.player_ui_section_audio)) {
                    ChoiceChips(
                        options = menuState.availableAudios,
                        label = { it.getDisplayName(context) },
                        isSelected = { it == menuState.audio },
                        onSelect = menuState::selectAudio,
                    )
                }
            }
            AudioLanguageSection(menuState)
            PanelSection(stringResource(R.string.player_ui_section_balance)) {
                ChoiceChips(
                    options = AudioBalanceLevel.entries,
                    label = { it.getDisplayName(context) },
                    isSelected = { it == audio.balance },
                    onSelect = { level -> menuState.updateAudio { it.copy(balance = level) } },
                )
            }
            GainSlider(menuState)
            PanelSlider(
                name = stringResource(R.string.player_ui_panel_volume),
                valueText = formatPercent(menuState.volume),
                value = menuState.volume,
                range = 0f..1f,
                step = 0.05f,
                onValueChange = menuState::setVolume,
            )
        },
        second = {
            PanelSection(stringResource(R.string.player_ui_section_channel)) {
                ChoiceChips(
                    options = AudioChannelMode.entries,
                    label = { it.label(context) },
                    isSelected = { it == audio.channelMode },
                    onSelect = { mode -> menuState.updateAudio { it.copy(channelMode = mode) } },
                )
            }
            PanelSwitch(
                title = stringResource(R.string.player_ui_skip_silence),
                subtitle = stringResource(R.string.player_ui_skip_silence_note),
                checked = audio.skipSilence,
                onCheckedChange = { on -> menuState.updateAudio { it.copy(skipSilence = on) } },
            )
            actions.sleepTimer?.let {
                PanelDivider()
                SleepTimerSection(timer = it, actions = actions)
            }
        },
    )
}

internal fun PlayerMenuState.updateAudio(change: (PlayerAudioEffects) -> PlayerAudioEffects) {
    updatePanel { it.copy(audio = change(it.audio)) }
}

@Composable
private fun AudioLanguageSection(menuState: PlayerMenuState) {
    if (menuState.audioLanguages.size < 2) return
    val context = LocalContext.current
    PanelSection(stringResource(R.string.player_ui_section_audio_language)) {
        ChoiceChips(
            options = menuState.audioLanguages,
            label = { it.label(context) },
            isSelected = { it.code == menuState.audioLanguage },
            onSelect = menuState::selectAudioLanguage,
        )
    }
}

@Composable
private fun GainSlider(menuState: PlayerMenuState) {
    val gain = menuState.panel.audio.gainPercent
    PanelSlider(
        name = stringResource(R.string.player_ui_audio_gain),
        valueText = formatPercent(gain / 100f),
        value = gain.toFloat(),
        range = 100f..PlayerAudioEffects.MAX_GAIN.toFloat(),
        step = PlayerAudioEffects.GAIN_STEP.toFloat(),
        onValueChange = { value -> menuState.updateAudio { it.copy(gainPercent = value.roundToInt()) } },
    )
}

@Composable
private fun SleepTimerSection(timer: SleepTimerState, actions: PlayerExtraActions) {
    val context = LocalContext.current
    var custom by rememberSaveable { mutableStateOf(false) }
    val isPreset = timer.minutes == 0 || timer.minutes in SleepTimerMinutes
    val setTimer: (Int, Boolean, SleepTimerAction) -> Unit = actions::setSleepTimer
    PanelSection(stringResource(R.string.player_ui_section_sleep_timer)) {
        ChipFlow {
            PlayerChip(
                text = stringResource(R.string.player_ui_off),
                selected = !timer.isRunning,
                onClick = { custom = false; setTimer(0, timer.waitForEnd, timer.action) },
            )
            SleepTimerMinutes.forEach { minutes ->
                PlayerChip(
                    text = stringResource(R.string.player_ui_unit_minutes, minutes),
                    selected = timer.minutes == minutes && !custom,
                    onClick = { custom = false; setTimer(minutes, timer.waitForEnd, timer.action) },
                )
            }
            PlayerChip(
                text = stringResource(R.string.player_ui_sleep_custom),
                selected = custom || !isPreset,
                onClick = {
                    custom = true
                    if (!timer.isRunning) setTimer(DefaultCustomMinutes, timer.waitForEnd, timer.action)
                },
            )
        }
        if (custom || !isPreset) {
            // 拖动时只改数字，松手才重新计时
            var minutes by rememberSaveable(timer.minutes) { mutableStateOf(timer.minutes) }
            Column {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        modifier = Modifier.weight(1f),
                        text = stringResource(R.string.player_ui_sleep_custom),
                        style = PlayerType.Small,
                    )
                    Text(text = stringResource(R.string.player_ui_unit_minutes, minutes), style = PlayerType.Small)
                }
                ExpressiveSlider(
                    value = minutes.toFloat(),
                    onValueChange = { minutes = (it / 5).roundToInt() * 5 },
                    valueRange = 5f..240f,
                    onValueChangeFinished = { setTimer(minutes, timer.waitForEnd, timer.action) },
                )
            }
        }
        rememberSleepTimerText(timer)?.let { PanelNote(it) }
        PanelSwitch(
            title = stringResource(R.string.player_ui_sleep_wait_end),
            checked = timer.waitForEnd,
            onCheckedChange = { setTimer(timer.minutes, it, timer.action) },
        )
        PanelNote(stringResource(R.string.player_ui_sleep_action))
        ChoiceChips(
            options = SleepTimerAction.entries,
            label = { it.label(context) },
            isSelected = { it == timer.action },
            onSelect = { setTimer(timer.minutes, timer.waitForEnd, it) },
        )
    }
}

private const val DefaultCustomMinutes = 90

// ------------------------------------------------------------------ 其他

@Composable
private fun OthersPanel(form: PanelForm, menuState: PlayerMenuState, callbacks: TouchPanelCallbacks) {
    val context = LocalContext.current
    PanelColumns(
        form = form,
        first = {
            PanelSection(stringResource(R.string.player_ui_section_play_mode)) {
                ChoiceChips(
                    options = PlayMode.entries,
                    label = { it.getDisplayName(context) },
                    isSelected = { it == menuState.playMode },
                    onSelect = menuState::setPlayMode,
                )
            }
            PanelSwitch(
                title = stringResource(R.string.player_ui_section_debug_info),
                checked = menuState.showDebugInfo,
                onCheckedChange = menuState::setShowDebugInfo,
            )
        },
        second = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                callbacks.onEnterPictureInPicture?.let {
                    LeaveRow(R.drawable.ic_picture_in_picture_alt_24, R.string.player_ui_action_picture_in_picture, callbacks, it)
                }
                callbacks.onShare?.let {
                    LeaveRow(R.drawable.ic_share_24, R.string.player_ui_action_share, callbacks, it)
                }
                callbacks.onDownload?.let {
                    LeaveRow(R.drawable.ic_download_24, R.string.player_ui_action_download, callbacks, it)
                }
                callbacks.onSubmitSponsorSegment?.let {
                    LeaveRow(R.drawable.ic_flag_24, R.string.player_ui_action_submit_sponsor_segment, callbacks, it)
                }
            }
        },
    )
}

@Composable
private fun LeaveRow(iconRes: Int, labelRes: Int, callbacks: TouchPanelCallbacks, onClick: () -> Unit) {
    PanelActionRow(
        icon = painterResource(iconRes),
        title = stringResource(labelRes),
        onClick = { callbacks.onLeavePanel(); onClick() },
    )
}

// ------------------------------------------------------------------ 选集

@Composable
private fun EpisodesPanel(
    menuState: PlayerMenuState,
    callbacks: TouchPanelCallbacks,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val list = menuState.videoList
    val inUgcSeason = list.any { it is VideoListUgcEpisode }
    val listState = rememberLazyListState()
    val currentIndex = list.indexOfCid(menuState.currentVideoCid)

    LaunchedEffect(Unit) {
        // 第 0 项是标题
        if (currentIndex >= 0) listState.scrollToItem(currentIndex + 1)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(22.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "title", contentType = "title") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.player_ui_episodes),
                    style = PlayerType.HeroPhone,
                )
                PlayerRoundButton(
                    icon = painterResource(R.drawable.ic_close_24),
                    contentDescription = stringResource(R.string.player_ui_cd_back),
                    size = 36.dp,
                    onClick = callbacks.onBack,
                )
            }
        }
        items(items = list, key = { it.lazyKey }, contentType = { it.lazyContentType() }) { item ->
            if (item is VideoListUgcEpisodeTitle) {
                Text(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
                    text = item.displayTitle(context, inUgcSeason).uppercase(),
                    style = PlayerType.Eyebrow,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                val selected = item is VideoListItemData && item.cid == menuState.currentVideoCid
                PlayerListItem(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { if (!selected) callbacks.onPlayNewVideo(item) },
                    selected = selected,
                ) {
                    Text(
                        text = item.displayTitle(context, inUgcSeason),
                        style = PlayerType.BodyBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
