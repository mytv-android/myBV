@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.touch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.bv.player.danmaku.DanmakuLaneDensity
import com.github.mytv.bv.player.danmaku.model.Danmaku
import com.github.mytv.bv.player.entity.DanmakuType
import com.github.mytv.bv.player.entity.LocalVideoPlayerSeekData
import com.github.mytv.bv.player.entity.PlayerDanmakuStyle
import com.github.mytv.bv.player.ui.DanmakuComposer
import com.github.mytv.bv.player.ui.DanmakuComposerState
import com.github.mytv.bv.player.ui.DanmakuLikes
import com.github.mytv.bv.player.ui.DanmakuSpeed
import com.github.mytv.bv.player.ui.PlayerExtraActions
import com.github.mytv.bv.player.ui.PlayerMenuState
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.design.PlayerButton
import com.github.mytv.bv.player.ui.design.PlayerButtonStyle
import com.github.mytv.bv.player.ui.design.PlayerChip
import com.github.mytv.bv.player.ui.design.PlayerType
import com.github.mytv.bv.player.ui.formatDanmakuArea
import com.github.mytv.bv.player.ui.formatDanmakuCount
import com.github.mytv.bv.player.ui.formatPercent
import com.github.mytv.bv.player.ui.indexAt
import com.github.mytv.bv.player.ui.label
import com.github.mytv.bv.player.ui.rememberDanmakuList
import com.github.mytv.bv.util.formatHourMinSec
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.roundToInt

private val MetaStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = PlayerType.TabularNum)
private val DanmakuTypes = listOf(DanmakuType.Rolling, DanmakuType.Top, DanmakuType.Bottom)

/** 弹幕页：宽的面板先看列表，手机先看样式；桌面半开时左边发送和样式、右边列表。 */
@Composable
internal fun DanmakuPanel(
    form: PanelForm,
    menuState: PlayerMenuState,
    actions: PlayerExtraActions,
    likes: DanmakuLikes,
    composer: DanmakuComposerState,
    callbacks: TouchPanelCallbacks,
) {
    val seekData = LocalVideoPlayerSeekData.current
    val hasList = actions.danmakuInteractive || menuState.config.danmakuList.isNotEmpty()
    if (form == PanelForm.Bottom) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (actions.danmakuInteractive) {
                    DanmakuComposer(
                        state = composer,
                        actions = actions,
                        currentPositionMs = { seekData.position },
                    )
                    PanelDivider()
                }
                DanmakuStyleControls(menuState, actions)
            }
            if (hasList) {
                DanmakuListView(
                    modifier = Modifier.weight(1f),
                    menuState = menuState,
                    actions = actions,
                    likes = likes,
                    onSeek = callbacks.onSeek,
                    showHeader = false,
                )
            }
        }
        return
    }

    var showList by rememberSaveable { mutableStateOf(form != PanelForm.Phone) }
    Column(modifier = Modifier.fillMaxSize()) {
        if (hasList) {
            Row(
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerChip(
                    text = stringResource(R.string.player_ui_danmaku_tab_list),
                    selected = showList,
                    onClick = { showList = true },
                )
                PlayerChip(
                    text = stringResource(R.string.player_ui_danmaku_tab_style),
                    selected = !showList,
                    onClick = { showList = false },
                )
                if (form == PanelForm.Phone && actions.danmakuInteractive) {
                    Box(modifier = Modifier.weight(1f))
                    PlayerButton(
                        text = stringResource(R.string.player_ui_danmaku_compose),
                        icon = painterResource(R.drawable.ic_send_24),
                        onClick = callbacks.onOpenComposer,
                    )
                }
            }
        }
        if (hasList && showList) {
            DanmakuListView(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp),
                menuState = menuState,
                actions = actions,
                likes = likes,
                onSeek = callbacks.onSeek,
            )
            if (form != PanelForm.Phone && actions.danmakuInteractive) {
                DanmakuComposer(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .imePadding()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    state = composer,
                    actions = actions,
                    currentPositionMs = { seekData.position },
                    styleOnTop = true,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                DanmakuStyleControls(menuState, actions)
            }
        }
    }
}

@Composable
private fun DanmakuStyleControls(menuState: PlayerMenuState, actions: PlayerExtraActions) {
    val context = LocalContext.current
    val style = menuState.panel.danmaku
    val update: ((PlayerDanmakuStyle) -> PlayerDanmakuStyle) -> Unit = { change ->
        menuState.updatePanel { it.copy(danmaku = change(it.danmaku)) }
    }
    PanelSwitch(
        title = stringResource(R.string.player_ui_danmaku_show),
        subtitle = stringResource(
            R.string.player_ui_danmaku_show_note,
            formatDanmakuArea(context, menuState.danmakuArea),
            formatPercent(menuState.danmakuScale),
        ),
        checked = menuState.danmakuEnabled,
        onCheckedChange = menuState::setDanmakuEnabled,
    )
    PanelSwitch(
        title = stringResource(R.string.player_ui_danmaku_merge),
        subtitle = stringResource(R.string.player_ui_danmaku_merge_note),
        checked = style.mergeDuplicates,
        onCheckedChange = { on -> update { it.copy(mergeDuplicates = on) } },
    )
    PanelSection(stringResource(R.string.player_ui_section_danmaku_type)) {
        ChoiceChips(
            options = DanmakuTypes,
            label = { it.label(context) },
            isSelected = menuState::isDanmakuTypeShown,
            onSelect = menuState::toggleDanmakuType,
        )
        PanelSwitch(
            title = stringResource(R.string.player_ui_danmaku_advanced),
            subtitle = stringResource(R.string.player_ui_danmaku_advanced_note),
            checked = style.showAdvanced,
            onCheckedChange = { on -> update { it.copy(showAdvanced = on) } },
        )
    }
    // 1/4 屏、1/2 屏、3/4 屏、全屏
    PanelSlider(
        name = stringResource(R.string.player_ui_danmaku_area),
        valueText = formatDanmakuArea(context, menuState.danmakuArea),
        value = menuState.danmakuArea,
        range = 0.25f..1f,
        step = 0.25f,
        onValueChange = menuState::setDanmakuArea,
    )
    PanelSlider(
        name = stringResource(R.string.player_ui_danmaku_size),
        valueText = formatPercent(menuState.danmakuScale),
        value = menuState.danmakuScale,
        range = 0.5f..2f,
        step = 0.05f,
        onValueChange = menuState::setDanmakuScale,
    )
    PanelSlider(
        name = stringResource(R.string.player_ui_danmaku_opacity),
        valueText = formatPercent(menuState.danmakuOpacity),
        value = menuState.danmakuOpacity,
        range = 0f..1f,
        step = 0.05f,
        onValueChange = menuState::setDanmakuOpacity,
    )
    PanelSection(stringResource(R.string.player_ui_danmaku_speed)) {
        ChoiceChips(
            options = DanmakuSpeed.entries,
            label = { stringResource(it.labelRes) },
            isSelected = { it == DanmakuSpeed.of(menuState.danmakuDuration) },
            onSelect = { menuState.setDanmakuDuration(it.durationFactor) },
        )
    }
    PanelSection(stringResource(R.string.player_ui_danmaku_stroke)) {
        ChoiceChips(
            options = PlayerDanmakuStyle.StrokeWidths,
            label = {
                if (it == 0) stringResource(R.string.player_ui_none) else stringResource(R.string.player_ui_unit_px, it)
            },
            isSelected = { it == style.strokeWidth },
            onSelect = { width -> update { it.copy(strokeWidth = width) } },
        )
    }
    PanelSwitch(
        title = stringResource(R.string.player_ui_danmaku_bold),
        checked = style.bold,
        onCheckedChange = { on -> update { it.copy(bold = on) } },
    )
    PanelSlider(
        name = stringResource(R.string.player_ui_danmaku_line_height),
        valueText = formatPercent(style.lineHeight),
        value = style.lineHeight,
        range = DanmakuLineHeightRange,
        step = 0.1f,
        onValueChange = { value -> update { it.copy(lineHeight = value) } },
    )
    PanelSection(stringResource(R.string.player_ui_danmaku_density)) {
        ChoiceChips(
            options = DanmakuLaneDensity.entries,
            label = { it.label(context) },
            isSelected = { it == menuState.danmakuLaneDensity },
            onSelect = menuState::setDanmakuLaneDensity,
        )
    }
    PanelSwitch(
        title = stringResource(R.string.player_ui_danmaku_mask),
        checked = menuState.danmakuMask,
        onCheckedChange = menuState::setDanmakuMask,
    )
    PanelSlider(
        name = stringResource(R.string.player_ui_danmaku_filter_level),
        valueText = stringResource(R.string.player_ui_danmaku_filter_level_value, menuState.danmakuFilterLevel),
        value = menuState.danmakuFilterLevel.toFloat(),
        range = 0f..10f,
        step = 1f,
        onValueChange = { menuState.setDanmakuFilterLevel(it.roundToInt()) },
    )
    actions.danmakuRuleCount?.let { count ->
        PanelDivider()
        PanelActionRow(
            icon = painterResource(R.drawable.ic_block_24),
            title = stringResource(R.string.player_ui_danmaku_rules),
            subtitle = stringResource(R.string.player_ui_danmaku_rules_count, count),
            onClick = actions::openDanmakuRules,
        )
    }
}

internal val DanmakuLineHeightRange = 1f..2f

/** 弹幕列表：打开时停在当前进度，点一条展开能做的事。 */
@Composable
private fun DanmakuListView(
    menuState: PlayerMenuState,
    actions: PlayerExtraActions,
    likes: DanmakuLikes,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
) {
    val context = LocalContext.current
    val seekData = LocalVideoPlayerSeekData.current
    var query by rememberSaveable { mutableStateOf("") }
    val list = rememberDanmakuList(menuState, query)
    val listState = rememberLazyListState()
    var expanded by remember { mutableLongStateOf(-1L) }

    // 列表后台算好后定位到当前进度；搜索时从头看
    LaunchedEffect(list) {
        if (list.isEmpty()) return@LaunchedEffect
        listState.scrollToItem(if (query.isBlank()) (list.indexAt(seekData.position) - 2).coerceAtLeast(0) else 0)
    }
    // 停下来再查看得见的这几条，滚动途中不发请求
    LaunchedEffect(list, likes) {
        snapshotFlow { if (listState.isScrollInProgress) null else listState.layoutInfo.visibleItemsInfo.map { it.index } }
            .distinctUntilChanged()
            .collectLatest { visible ->
                if (visible.isNullOrEmpty()) return@collectLatest
                delay(LikesDelayMillis)
                likes.load(visible.mapNotNull(list::getOrNull))
            }
    }

    Column(modifier = modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showHeader) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.player_ui_danmaku_list),
                    style = PlayerType.HeroPhone,
                )
                Text(
                    text = formatDanmakuCount(context, menuState.config.danmakuList.size),
                    style = MetaStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Switch(checked = menuState.danmakuEnabled, onCheckedChange = menuState::setDanmakuEnabled)
            }
        }
        SearchField(value = query, onValueChange = { query = it })
        if (list.isEmpty()) {
            Box(modifier = Modifier.padding(12.dp)) {
                PanelNote(
                    stringResource(
                        if (query.isBlank()) R.string.player_ui_danmaku_list_empty
                        else R.string.player_ui_danmaku_search_empty
                    )
                )
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            // 弹幕 id 可能缺失或重复，用下标当键
            itemsIndexed(items = list, contentType = { _, _ -> "danmaku" }) { index, danmaku ->
                DanmakuRow(
                    danmaku = danmaku,
                    expanded = expanded == index.toLong(),
                    likes = likes,
                    actions = actions,
                    onClick = { expanded = if (expanded == index.toLong()) -1L else index.toLong() },
                    onSeek = { onSeek(danmaku.positionMs.toLong()) },
                    onDone = { expanded = -1L },
                )
            }
        }
    }
}

private const val LikesDelayMillis = 500L

@Composable
private fun DanmakuRow(
    danmaku: Danmaku,
    expanded: Boolean,
    likes: DanmakuLikes,
    actions: PlayerExtraActions,
    onClick: () -> Unit,
    onSeek: () -> Unit,
    onDone: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (expanded) colors.secondaryContainer else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val meta = if (expanded) colors.onSecondaryContainer else colors.onSurfaceVariant
            Text(text = danmaku.positionMs.toLong().formatHourMinSec(), style = MetaStyle, color = meta)
            Text(
                modifier = Modifier.weight(1f),
                text = danmaku.text,
                style = PlayerType.Body,
                color = if (expanded) colors.onSecondaryContainer else colors.onSurface,
                maxLines = if (expanded) 4 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            likes[danmaku]?.count?.takeIf { it > 0 }?.let {
                Text(text = stringResource(R.string.player_ui_danmaku_like_count, it), style = MetaStyle, color = meta)
            }
        }
        if (expanded) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (actions.danmakuInteractive) DanmakuActionButtons(danmaku, likes, actions, onDone)
                PlayerButton(
                    text = stringResource(R.string.player_ui_danmaku_seek),
                    style = PlayerButtonStyle.Outlined,
                    onClick = { onSeek(); onDone() },
                )
            }
        }
    }
}

@Composable
private fun SearchField(value: String, onValueChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(CircleShape)
            .background(colors.surfaceContainerHighest, CircleShape),
        textStyle = PlayerType.Body.copy(color = colors.onSurface),
        singleLine = true,
        cursorBrush = SolidColor(colors.primary),
        decorationBox = { field ->
            Row(
                modifier = Modifier.padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_search_24),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = colors.onSurfaceVariant,
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(
                            text = stringResource(R.string.player_ui_danmaku_search_hint),
                            style = PlayerType.Body,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    field()
                }
            }
        },
    )
}
