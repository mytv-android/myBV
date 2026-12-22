@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.tv

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.bv.player.danmaku.DanmakuLaneDensity
import com.github.mytv.bv.player.entity.AudioBalanceLevel
import com.github.mytv.bv.player.entity.AudioChannelMode
import com.github.mytv.bv.player.entity.DanmakuType
import com.github.mytv.bv.player.entity.LocalVideoPlayerSeekData
import com.github.mytv.bv.player.entity.PlayMode
import com.github.mytv.bv.player.entity.PlayerDanmakuStyle
import com.github.mytv.bv.player.entity.PlayerSubtitleStyle
import com.github.mytv.bv.player.entity.SleepTimerAction
import com.github.mytv.bv.player.ui.DanmakuLikes
import com.github.mytv.bv.player.ui.DanmakuSpeed
import com.github.mytv.bv.player.ui.PlayerExtraActions
import com.github.mytv.bv.player.ui.PlayerMenuState
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.design.BvKey
import com.github.mytv.bv.player.ui.design.PlayerType
import com.github.mytv.bv.player.ui.design.onBvKey
import com.github.mytv.bv.player.ui.formatDanmakuArea
import com.github.mytv.bv.player.ui.formatPercent
import com.github.mytv.bv.player.ui.indexAt
import com.github.mytv.bv.player.ui.label
import com.github.mytv.bv.player.ui.rememberDanmakuList
import com.github.mytv.bv.player.ui.touch.AspectRatioOptions
import com.github.mytv.bv.player.ui.touch.SubtitleBottomRange
import com.github.mytv.bv.player.ui.touch.SubtitleMarginRange
import com.github.mytv.bv.player.ui.touch.SubtitleOffId
import com.github.mytv.bv.player.ui.touch.SubtitleSizeRange
import com.github.mytv.bv.player.ui.touch.secondarySubtitleOptions
import com.github.mytv.bv.player.ui.touch.updateAudio
import com.github.mytv.bv.player.ui.touch.updateSubtitleStyle
import com.github.mytv.bv.util.formatHourMinSec
import com.github.mytv.bv.util.requestFocus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs
import kotlin.math.roundToInt

/** 菜单里再进一层的页面：大多是一组单选项，弹幕列表和字幕样式单独画。 */
internal enum class TvMenuPage(val titleRes: Int) {
    Aspect(R.string.player_ui_section_aspect_ratio),
    Resolution(R.string.player_ui_section_resolution),
    Codec(R.string.player_ui_section_codec),
    AudioQuality(R.string.player_ui_section_audio),
    AudioTrack(R.string.player_ui_section_audio_language),
    Balance(R.string.player_ui_section_balance),
    Channel(R.string.player_ui_section_channel),
    SleepMinutes(R.string.player_ui_section_sleep_timer),
    SleepAction(R.string.player_ui_sleep_action),
    DanmakuListPage(R.string.player_ui_danmaku_list),
    DanmakuTypes(R.string.player_ui_section_danmaku_type),
    Area(R.string.player_ui_danmaku_area),
    Scale(R.string.player_ui_danmaku_size),
    Opacity(R.string.player_ui_danmaku_opacity),
    DanmakuSpeedPage(R.string.player_ui_danmaku_speed),
    Stroke(R.string.player_ui_danmaku_stroke),
    LineHeight(R.string.player_ui_danmaku_line_height),
    Density(R.string.player_ui_danmaku_density),
    FilterLevel(R.string.player_ui_danmaku_filter_level),
    PrimarySubtitle(R.string.player_ui_subtitle_primary),
    SecondarySubtitle(R.string.player_ui_subtitle_secondary),
    SubtitleStyle(R.string.player_ui_subtitle_style),
    PlayModePage(R.string.player_ui_section_play_mode),
}

private val DanmakuScalePresets = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f)
private val DanmakuOpacityPresets = listOf(0.2f, 0.4f, 0.6f, 0.8f, 1f)
private val DanmakuAreaPresets = listOf(0.25f, 0.5f, 0.75f, 1f)
private val DanmakuLineHeightPresets = listOf(1f, 1.2f, 1.5f, 2f)
private val DanmakuFilterLevelPresets = listOf(0, 2, 4, 6, 8, 10)
private val SleepMinutesPresets = listOf(0, 15, 30, 45, 60, 90, 120, 180)

private fun Float.near(other: Float) = abs(this - other) < 0.001f

private class TvOption(val label: String, val selected: Boolean, val onSelect: () -> Unit)

private fun <T> List<T>.toOptions(label: (T) -> String, selected: (T) -> Boolean, onSelect: (T) -> Unit) =
    map { TvOption(label(it), selected(it)) { onSelect(it) } }

/** 单选页的内容。弹幕类型是多选，选完留在页面里。 */
private fun optionsOf(
    page: TvMenuPage,
    menuState: PlayerMenuState,
    actions: PlayerExtraActions,
    context: Context,
): List<TvOption> = when (page) {
    TvMenuPage.Aspect -> AspectRatioOptions.toOptions(
        { it.getDisplayName(context) }, { it == menuState.aspectRatio }, menuState::setAspectRatio,
    )

    TvMenuPage.Resolution -> menuState.availableResolutions.toOptions(
        { it.getDisplayName(context) }, { it == menuState.resolution }, menuState::selectResolution,
    )

    TvMenuPage.Codec -> menuState.availableVideoCodecs.toOptions(
        { it.getDisplayName(context) }, { it == menuState.videoCodec }, menuState::selectVideoCodec,
    )

    TvMenuPage.AudioQuality -> menuState.availableAudios.toOptions(
        { it.getDisplayName(context) }, { it == menuState.audio }, menuState::selectAudio,
    )

    TvMenuPage.AudioTrack -> menuState.audioLanguages.toOptions(
        { it.label(context) }, { it.code == menuState.audioLanguage }, menuState::selectAudioLanguage,
    )

    TvMenuPage.Balance -> AudioBalanceLevel.entries.toOptions(
        { it.getDisplayName(context) },
        { it == menuState.panel.audio.balance },
        { level -> menuState.updateAudio { it.copy(balance = level) } },
    )

    TvMenuPage.Channel -> AudioChannelMode.entries.toOptions(
        { it.label(context) },
        { it == menuState.panel.audio.channelMode },
        { mode -> menuState.updateAudio { it.copy(channelMode = mode) } },
    )

    TvMenuPage.SleepMinutes -> actions.sleepTimer?.let { timer ->
        SleepMinutesPresets.toOptions(
            { if (it == 0) context.getString(R.string.player_ui_off) else context.getString(R.string.player_ui_unit_minutes, it) },
            { it == timer.minutes },
            { actions.setSleepTimer(it, timer.waitForEnd, timer.action) },
        )
    }.orEmpty()

    TvMenuPage.SleepAction -> actions.sleepTimer?.let { timer ->
        SleepTimerAction.entries.toOptions(
            { it.label(context) },
            { it == timer.action },
            { actions.setSleepTimer(timer.minutes, timer.waitForEnd, it) },
        )
    }.orEmpty()

    TvMenuPage.DanmakuTypes -> listOf(DanmakuType.Rolling, DanmakuType.Top, DanmakuType.Bottom).toOptions(
        { it.label(context) }, menuState::isDanmakuTypeShown, menuState::toggleDanmakuType,
    )

    TvMenuPage.Area -> DanmakuAreaPresets.toOptions(
        { formatDanmakuArea(context, it) }, { it.near(menuState.danmakuArea) }, menuState::setDanmakuArea,
    )

    TvMenuPage.Scale -> DanmakuScalePresets.toOptions(
        { formatPercent(it) }, { it.near(menuState.danmakuScale) }, menuState::setDanmakuScale,
    )

    TvMenuPage.Opacity -> DanmakuOpacityPresets.toOptions(
        { formatPercent(it) }, { it.near(menuState.danmakuOpacity) }, menuState::setDanmakuOpacity,
    )

    TvMenuPage.DanmakuSpeedPage -> DanmakuSpeed.entries.toOptions(
        { context.getString(it.labelRes) },
        { it == DanmakuSpeed.of(menuState.danmakuDuration) },
        { menuState.setDanmakuDuration(it.durationFactor) },
    )

    TvMenuPage.Stroke -> PlayerDanmakuStyle.StrokeWidths.toOptions(
        { strokeLabel(context, it) },
        { it == menuState.panel.danmaku.strokeWidth },
        { width -> menuState.updateDanmakuStyle { it.copy(strokeWidth = width) } },
    )

    TvMenuPage.LineHeight -> DanmakuLineHeightPresets.toOptions(
        { formatPercent(it) },
        { it.near(menuState.panel.danmaku.lineHeight) },
        { height -> menuState.updateDanmakuStyle { it.copy(lineHeight = height) } },
    )

    TvMenuPage.Density -> DanmakuLaneDensity.entries.toOptions(
        { it.label(context) }, { it == menuState.danmakuLaneDensity }, menuState::setDanmakuLaneDensity,
    )

    TvMenuPage.FilterLevel -> DanmakuFilterLevelPresets.toOptions(
        { context.getString(R.string.player_ui_danmaku_filter_level_value, it) },
        // 当前等级落在 [这一档, 下一档) 内就算选中这一档
        { preset ->
            val next = DanmakuFilterLevelPresets.getOrNull(DanmakuFilterLevelPresets.indexOf(preset) + 1)
            menuState.danmakuFilterLevel >= preset && (next == null || menuState.danmakuFilterLevel < next)
        },
        menuState::setDanmakuFilterLevel,
    )

    TvMenuPage.PrimarySubtitle -> menuState.subtitleTracks.toOptions(
        { it.label(context) }, { it.id == menuState.subtitleId }, menuState::selectSubtitle,
    )

    TvMenuPage.SecondarySubtitle -> listOf(
        TvOption(
            context.getString(R.string.player_ui_subtitle_secondary_none),
            menuState.secondarySubtitleId == SubtitleOffId,
        ) { actions.selectSecondarySubtitle(null) }
    ) + menuState.secondarySubtitleOptions.toOptions(
        { it.label(context) }, { it.id == menuState.secondarySubtitleId }, actions::selectSecondarySubtitle,
    )

    TvMenuPage.PlayModePage -> PlayMode.entries.toOptions(
        { it.getDisplayName(context) }, { it == menuState.playMode }, menuState::setPlayMode,
    )

    TvMenuPage.DanmakuListPage, TvMenuPage.SubtitleStyle -> emptyList()
}

internal fun strokeLabel(context: Context, width: Int): String = if (width == 0) {
    context.getString(R.string.player_ui_none)
} else {
    context.getString(R.string.player_ui_unit_px, width)
}

internal fun PlayerMenuState.updateDanmakuStyle(change: (PlayerDanmakuStyle) -> PlayerDanmakuStyle) {
    updatePanel { it.copy(danmaku = change(it.danmaku)) }
}

/** 进到下一层后的内容；左键和返回键都回上一层。 */
@Composable
internal fun TvMenuPageContent(
    page: TvMenuPage,
    menuState: PlayerMenuState,
    actions: PlayerExtraActions,
    likes: DanmakuLikes,
    onSeek: (Long) -> Unit,
    onBack: () -> Unit,
) {
    when (page) {
        TvMenuPage.DanmakuListPage -> DanmakuListPage(menuState, actions, likes, onSeek, onBack)
        TvMenuPage.SubtitleStyle -> SubtitleStylePage(menuState)
        else -> OptionsPage(page, menuState, actions, onBack)
    }
}

@Composable
private fun OptionsPage(
    page: TvMenuPage,
    menuState: PlayerMenuState,
    actions: PlayerExtraActions,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val options = optionsOf(page, menuState, actions, context)
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val initialIndex = remember { options.indexOfFirst { it.selected }.coerceAtLeast(0) }
    LaunchedEffect(Unit) {
        // 第 0 项是标题；当前项放在靠上的位置
        listState.scrollToItem((initialIndex - 2).coerceAtLeast(0))
        focusRequester.requestFocus(scope)
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .leftToBack(onBack)
            .focusGroup(),
        state = listState,
        contentPadding = PaddingValues(vertical = 16.dp, horizontal = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "title", contentType = "heading") { Eyebrow(stringResource(page.titleRes), 0.dp) }
        itemsIndexed(options, contentType = { _, _ -> "option" }) { index, option ->
            OptionItem(
                modifier = if (index == initialIndex) Modifier.focusRequester(focusRequester) else Modifier,
                text = option.label,
                selected = option.selected,
                onClick = option.onSelect,
            )
        }
    }
}

private fun Modifier.leftToBack(onBack: () -> Unit): Modifier = onBvKey { key ->
    if (key == BvKey.Left) onBack()
    // 右边没有东西，别让焦点跑到面板外面去
    key == BvKey.Left || key == BvKey.Right
}

/** 弹幕列表：打开时停在当前进度，确认弹出这一条能做的事。 */
@Composable
private fun DanmakuListPage(
    menuState: PlayerMenuState,
    actions: PlayerExtraActions,
    likes: DanmakuLikes,
    onSeek: (Long) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val seekData = LocalVideoPlayerSeekData.current
    val list = rememberDanmakuList(menuState, query = "")
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val emptyRequester = remember { FocusRequester() }
    var initialIndex by remember { mutableIntStateOf(-1) }

    LaunchedEffect(list.isEmpty()) {
        if (list.isEmpty()) {
            emptyRequester.requestFocus(scope)
        } else {
            initialIndex = list.indexAt(seekData.position)
            listState.scrollToItem((initialIndex - 2).coerceAtLeast(0))
            focusRequester.requestFocus(scope)
        }
    }
    LaunchedEffect(list, likes) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.index } }
            .distinctUntilChanged()
            .collectLatest { visible ->
                if (visible.isEmpty()) return@collectLatest
                delay(500)
                likes.load(visible.mapNotNull(list::getOrNull))
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .leftToBack(onBack)
            .padding(horizontal = 10.dp, vertical = 16.dp),
    ) {
        Eyebrow(stringResource(R.string.player_ui_danmaku_list), 0.dp)
        if (list.isEmpty()) {
            TvActionRow(
                modifier = Modifier.focusRequester(emptyRequester),
                title = stringResource(R.string.player_ui_danmaku_list_empty),
                onClick = onBack,
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .focusGroup(),
                state = listState,
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(list, contentType = { _, _ -> "danmaku" }) { index, danmaku ->
                    TvActionRow(
                        modifier = if (index == initialIndex) Modifier.focusRequester(focusRequester) else Modifier,
                        title = danmaku.text,
                        note = danmaku.positionMs.toLong().formatHourMinSec(),
                        value = likes[danmaku]?.count?.takeIf { it > 0 }
                            ?.let { stringResource(R.string.player_ui_danmaku_like_count, it) },
                        onClick = {
                            actions.openDanmakuMenu(danmaku) { onSeek(danmaku.positionMs.toLong()) }
                        },
                    )
                }
            }
        }
    }
}

/** 字幕样式：面板退到右下角，左右键边调边看。 */
@Composable
private fun SubtitleStylePage(menuState: PlayerMenuState) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val style = menuState.panel.subtitle
    LaunchedEffect(Unit) { focusRequester.requestFocus(scope) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .focusGroup()
            .padding(horizontal = 10.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Eyebrow(stringResource(R.string.player_ui_subtitle_style), 0.dp)
        Text(
            modifier = Modifier.padding(horizontal = 12.dp),
            text = stringResource(R.string.player_ui_tv_adjust_note),
            style = PlayerType.Meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val size = menuState.subtitleFontSize.value.roundToInt()
        TvAdjustRow(
            modifier = Modifier.focusRequester(focusRequester),
            title = stringResource(R.string.player_ui_subtitle_size),
            value = size.toString(),
            onStep = { menuState.setSubtitleFontSize((size + it).toFloat().coerceIn(SubtitleSizeRange).sp) },
            onReset = { menuState.setSubtitleFontSize(24.sp) },
        )
        TvAdjustRow(
            title = stringResource(R.string.player_ui_subtitle_weight),
            value = (style.weight * 100).toString(),
            onStep = { step ->
                menuState.updateSubtitleStyle { it.copy(weight = (it.weight + step).coerceIn(1, 9)) }
            },
            onReset = { menuState.updateSubtitleStyle { it.copy(weight = PlayerSubtitleStyle().weight) } },
        )
        TvAdjustRow(
            title = stringResource(R.string.player_ui_subtitle_stroke),
            value = style.stroke.toString(),
            onStep = { step ->
                menuState.updateSubtitleStyle { it.copy(stroke = (it.stroke + step * 0.5f).coerceIn(0f, 5f)) }
            },
            onReset = { menuState.updateSubtitleStyle { it.copy(stroke = PlayerSubtitleStyle().stroke) } },
        )
        TvAdjustRow(
            title = stringResource(R.string.player_ui_subtitle_background),
            value = formatPercent(menuState.subtitleBackgroundOpacity),
            onStep = {
                val percent = (menuState.subtitleBackgroundOpacity * 20).roundToInt() + it
                menuState.setSubtitleBackgroundOpacity((percent / 20f).coerceIn(0f, 1f))
            },
            onReset = { menuState.setSubtitleBackgroundOpacity(0.4f) },
        )
        val bottom = menuState.subtitleBottomPadding.value.roundToInt()
        TvAdjustRow(
            title = stringResource(
                if (style.atTop) R.string.player_ui_subtitle_top_padding else R.string.player_ui_subtitle_padding
            ),
            value = bottom.toString(),
            onStep = {
                menuState.setSubtitleBottomPadding((bottom + it * 2).toFloat().coerceIn(SubtitleBottomRange).dp)
            },
            onReset = { menuState.setSubtitleBottomPadding(12.dp) },
        )
        TvAdjustRow(
            title = stringResource(R.string.player_ui_subtitle_margin),
            value = style.horizontalMargin.toString(),
            onStep = { step ->
                menuState.updateSubtitleStyle {
                    val margin = (it.horizontalMargin + step * 4).toFloat().coerceIn(SubtitleMarginRange)
                    it.copy(horizontalMargin = margin.roundToInt())
                }
            },
            onReset = {
                menuState.updateSubtitleStyle { it.copy(horizontalMargin = PlayerSubtitleStyle().horizontalMargin) }
            },
        )
        TvSwitchRow(
            title = stringResource(R.string.player_ui_subtitle_at_top),
            checked = style.atTop,
            onCheckedChange = { top -> menuState.updateSubtitleStyle { it.copy(atTop = top) } },
        )
        val colorIndex = PlayerSubtitleStyle.Colors.indexOf(style.color)
        TvAdjustRow(
            title = stringResource(R.string.player_ui_subtitle_color),
            value = stringResource(SubtitleColorNames.getOrElse(colorIndex) { R.string.player_ui_color_white }),
            onStep = { step ->
                val next = (colorIndex.coerceAtLeast(0) + step).mod(PlayerSubtitleStyle.Colors.size)
                menuState.updateSubtitleStyle { it.copy(color = PlayerSubtitleStyle.Colors[next]) }
            },
            onReset = { menuState.updateSubtitleStyle { it.copy(color = PlayerSubtitleStyle().color) } },
        )
        TvSwitchRow(
            title = stringResource(R.string.player_ui_subtitle_file_style),
            checked = style.useFileStyle,
            onCheckedChange = { on -> menuState.updateSubtitleStyle { it.copy(useFileStyle = on) } },
        )
    }
}

/** 与 [PlayerSubtitleStyle.Colors] 一一对应 */
private val SubtitleColorNames = listOf(
    R.string.player_ui_color_white,
    R.string.player_ui_color_yellow,
    R.string.player_ui_color_green,
    R.string.player_ui_color_blue,
    R.string.player_ui_color_pink,
    R.string.player_ui_color_orange,
)
