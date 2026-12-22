package com.github.mytv.bv.ui.feature.search

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.db.SearchHistoryDB
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.BvKey
import com.github.mytv.bv.ui.designsystem.focus.LocalTvFocusMemory
import com.github.mytv.bv.ui.designsystem.focus.TvRowPivot
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.focus.focusContainerColor
import com.github.mytv.bv.ui.designsystem.focus.focusContentColor
import com.github.mytv.bv.ui.designsystem.focus.onBvKey
import com.github.mytv.bv.ui.designsystem.focus.rememberTvFocusMemory
import com.github.mytv.bv.ui.designsystem.focus.tvFieldKeys
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.feature.message.focusSoon
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import dev.aaa1115910.biliapi.repositories.SearchType
import kotlinx.coroutines.delay

/** 屏幕键盘：A–Z、1–9、0，6 列。 */
private val TvKeys = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890".map { it.toString() }

/** 中列（联想 / 历史）与右列（热搜）最多显示的条数。 */
private const val TvColumnItems = 6

/** 中列搜索历史最多显示的条数，末尾还有「管理搜索历史」一行。 */
private const val TvHistoryItems = TvColumnItems - 1

private enum class TvFocusArea { Keyboard, Results }

/**
 * 电视搜索。输入页（[SearchUiState.editing]）从 x = 96 开始：左列键盘、中列联想或历史、右列热搜，
 * 下面一行是边输入边出的结果；选中一个词或按菜单键进入完整结果，在结果里按左键或返回键回到输入页。
 */
@Composable
internal fun SearchTv(state: SearchUiState, actions: SearchActions) {
    var lastArea by rememberSaveable { mutableStateOf(TvFocusArea.Keyboard) }
    val keyword = state.input.keyword
    val filters = rememberSearchFilterUi(state)

    SuggestEffect(state)
    // 停下 500ms 才刷新结果（拼音首字母直接当关键词，接口支持拼音联想）
    LaunchedEffect(keyword) {
        if (!state.editing || keyword.isBlank() || directTarget(keyword) != null) return@LaunchedEffect
        delay(500)
        state.preview(keyword)
    }
    BackHandler(enabled = !state.editing) { state.editing = true }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .onBvKey { key ->
                if (key == BvKey.Menu && state.editing && keyword.isNotBlank() && state.submitted.isNotEmpty()) {
                    state.recordSubmitted()
                    lastArea = TvFocusArea.Results
                    state.editing = false
                    true
                } else {
                    false
                }
            }
    ) {
        if (state.editing) {
            SearchTvInput(state, actions, filters, lastArea, onArea = { lastArea = it })
        } else {
            SearchTvResults(
                state = state,
                actions = actions,
                filters = filters,
                onBackToInput = {
                    lastArea = TvFocusArea.Keyboard
                    state.editing = true
                },
            )
        }
    }
}

@Composable
private fun SearchTvInput(
    state: SearchUiState,
    actions: SearchActions,
    filters: SearchFilterUi?,
    lastArea: TvFocusArea,
    onArea: (TvFocusArea) -> Unit,
) {
    val context = LocalContext.current
    val keyword = state.input.keyword
    val keyRequester = remember { FocusRequester() }
    val imeRequester = remember { FocusRequester() }
    val resultsRequester = remember { FocusRequester() }
    // 边输入边出的是视频；纯净模式只搜 UP 主
    val previewType = if (state.pureMode) SearchType.User else SearchType.Video
    val preview = state.result.section(previewType)
    val showPreview = keyword.isNotBlank() && state.submitted.isNotEmpty()

    val voiceAvailable = remember(context) {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(context.packageManager) != null
    }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {
                state.input.keyword = it
            }
        }
    }
    val pick: (String) -> Unit = { word ->
        val target = directTarget(word)
        if (target != null) {
            actions.openTarget(target)
        } else if (word.isNotBlank()) {
            // 从完整结果按返回键回来时，焦点还给结果行
            onArea(TvFocusArea.Results)
            state.search(word)
        }
    }

    // 左列最下面一行按 ↓ 直接进入结果行（结果行在右下方，不在默认的焦点搜索方向上）
    val downToResults = Modifier.focusProperties {
        if (showPreview && preview.items.isNotEmpty()) down = resultsRequester
    }

    // 初始焦点「A」；从详情页、完整结果返回时回到结果行
    LaunchedEffect(Unit) {
        withFrameNanos { }
        val restored = lastArea == TvFocusArea.Results && showPreview && preview.items.isNotEmpty() &&
            resultsRequester.tryRequestFocus()
        if (!restored) keyRequester.tryRequestFocus()
    }

    // ---------- 左列：搜索框 + 键盘 + 语音 ----------
    Column(
        Modifier
            .padding(start = 96.dp, top = 27.dp)
            .width(300.dp)
            .onFocusChanged { if (it.hasFocus) onArea(TvFocusArea.Keyboard) },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TvQueryField(
            keyword = keyword,
            onKeywordChange = { state.input.keyword = it },
            onSearch = { pick(keyword) },
            modifier = Modifier.focusRequester(imeRequester),
        )
        Column(
            Modifier
                .focusRestorer()
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TvKeys.chunked(6).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { key ->
                        TvKey(
                            text = key,
                            onClick = { state.input.keyword = state.input.keyword + key },
                            modifier = Modifier
                                .weight(1f)
                                .then(if (key == "A") Modifier.focusRequester(keyRequester) else Modifier),
                        )
                    }
                }
            }
        }
        Row(
            Modifier
                .focusRestorer()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TvKey(
                text = stringResource(R.string.search_tv_space),
                onClick = { if (state.input.keyword.isNotEmpty()) state.input.keyword = state.input.keyword + " " },
                modifier = Modifier.weight(1f),
            )
            TvKey(
                text = stringResource(R.string.search_tv_delete),
                onClick = { state.input.keyword = state.input.keyword.dropLast(1) },
                modifier = Modifier.weight(1f),
            )
            TvKey(
                text = stringResource(R.string.search_tv_clear),
                onClick = { state.input.keyword = "" },
                modifier = Modifier.weight(1f),
            )
            // 聚焦搜索框会拉起系统输入法；保留屏幕键盘给没有输入法的盒子
            TvKey(
                text = stringResource(R.string.search_tv_ime),
                onClick = { imeRequester.tryRequestFocus() },
                modifier = Modifier.weight(1f),
            )
        }
        BvButton(
            text = stringResource(R.string.search_tv_search),
            onClick = { pick(keyword) },
            modifier = Modifier
                .fillMaxWidth()
                .then(if (voiceAvailable) Modifier else downToResults),
            icon = painterResource(R.drawable.ic_search_24),
            large = true,
            enabled = keyword.isNotBlank(),
        )
        if (voiceAvailable) {
            TvWideButton(
                icon = painterResource(R.drawable.ic_mic_24),
                text = stringResource(R.string.search_tv_voice),
                modifier = downToResults,
                onClick = {
                    runCatching {
                        voiceLauncher.launch(
                            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        )
                    }
                },
            )
        }
    }

    // ---------- 中列：直达项和联想；没输入时是搜过的 ----------
    Column(
        Modifier
            .padding(start = 430.dp, top = 27.dp)
            .width(190.dp)
            .focusRestorer()
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            stringResource(if (keyword.isBlank()) R.string.search_history else R.string.search_tv_suggest),
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
            style = BvType.Eyebrow,
            color = MaterialTheme.colorScheme.primary,
        )
        if (keyword.isBlank()) {
            TvHistory(state, onPick = pick, onEmpty = { keyRequester.tryRequestFocus() })
        } else {
            val targets = remember(keyword) { searchTargets(keyword) }
            targets.forEach { target ->
                TvColumnItem(target.label(), icon = target.icon) { actions.openTarget(target) }
            }
            (state.input.matchedSearchHistories.map { it.keyword } + state.input.suggests)
                .distinct()
                .take(TvColumnItems - targets.size)
                .forEach { word -> TvColumnItem(word) { pick(word) } }
        }
    }

    // ---------- 右列：热搜 ----------
    Column(
        Modifier
            .padding(start = 650.dp, top = 27.dp)
            .width(262.dp)
            .focusRestorer()
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.search_hot),
            modifier = Modifier.padding(top = 4.dp),
            style = BvType.Eyebrow,
            color = MaterialTheme.colorScheme.primary,
        )
        state.input.hotwords.take(TvColumnItems).forEachIndexed { index, word ->
            HotwordItem(
                rank = index + 1,
                text = word.showName.ifBlank { word.keyword },
                onClick = { pick(word.keyword) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // ---------- 结果行 ----------
    if (!showPreview) return
    Column(
        Modifier
            .padding(start = 430.dp, top = 312.dp)
            .fillMaxWidth()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.search_results_for, state.submitted),
                modifier = Modifier.weight(1f),
                style = BvType.Section,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (filters != null && state.type == previewType) {
                BvButton(
                    text = stringResource(R.string.common_filter),
                    onClick = filters.open,
                    style = BvButtonStyle.Tonal,
                    icon = painterResource(R.drawable.ic_filter_list_24),
                    height = 40.dp,
                )
            }
            BvButton(
                text = stringResource(R.string.search_tv_open_full),
                onClick = { pick(state.submitted) },
                style = BvButtonStyle.Tonal,
                height = 40.dp,
            )
        }
        when {
            preview.items.isEmpty() && preview.loading -> Box(
                Modifier
                    .fillMaxWidth()
                    .height(150.dp),
                contentAlignment = Alignment.Center,
            ) { LoadingIndicator() }

            preview.items.isEmpty() -> Row(
                Modifier.padding(start = 4.dp, top = 20.dp, end = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    preview.error?.let { searchErrorText(it) } ?: stringResource(R.string.search_no_result),
                    modifier = Modifier.weight(1f, fill = false),
                    style = BvType.Body,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (preview.error != null) {
                    BvButton(
                        text = stringResource(R.string.common_retry),
                        onClick = { state.result.retry(previewType) },
                        style = BvButtonStyle.Tonal,
                    )
                }
            }

            else -> {
                val rowState = rememberLazyListState()
                rowState.LoadMoreEffect { state.result.loadMore(previewType) }
                TvRowPivot {
                    LazyRow(
                        state = rowState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(resultsRequester)
                            .focusRestorer()
                            .focusGroup()
                            .onFocusChanged { if (it.hasFocus) onArea(TvFocusArea.Results) },
                        contentPadding = PaddingValues(start = 4.dp, top = 12.dp, end = 48.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        itemsIndexed(preview.items, key = { index, item -> safeLazyKey(item.key, index) }) { _, item ->
                            SearchItemView(
                                item = item,
                                actions = actions,
                                style = SearchItemStyle.Tv,
                                width = if (state.pureMode) 300.dp else 180.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 中列里的一行。 */
@Composable
private fun TvColumnItem(text: String, modifier: Modifier = Modifier, icon: Int? = null, onClick: () -> Unit) {
    BvListItem(
        title = text,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
        titleStyle = BvType.CardTitle,
        modifier = modifier,
        leading = if (icon != null) {
            { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp)) }
        } else null,
    )
}

/** 搜过的词：确认键搜，长按确认键删；最后一行打开历史设置。 */
@Composable
private fun TvHistory(state: SearchUiState, onPick: (String) -> Unit, onEmpty: () -> Unit) {
    val histories = state.input.searchHistories
    val delete = rememberHistoryDeleter(state)
    val tools = rememberSearchHistoryTools(state)
    var menuOf by remember { mutableStateOf<SearchHistoryDB?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    val firstRequester = remember { FocusRequester() }
    // 删除是异步写库，列表真正变短后再把焦点还给中列，全删光了就回键盘
    var refocus by remember { mutableStateOf(false) }
    LaunchedEffect(histories.size) {
        if (!refocus) return@LaunchedEffect
        refocus = false
        if (histories.isEmpty()) onEmpty() else firstRequester.focusSoon()
    }
    histories.take(TvHistoryItems).forEachIndexed { index, history ->
        TvColumnItem(
            text = history.keyword,
            modifier = Modifier
                .then(if (index == 0) Modifier.focusRequester(firstRequester) else Modifier)
                .onBvKey { key ->
                    if (key == BvKey.CenterLong || key == BvKey.Menu) {
                        menuOf = history
                        true
                    } else {
                        false
                    }
                },
        ) { onPick(history.keyword) }
    }
    TvColumnItem(stringResource(R.string.search_history_settings), icon = R.drawable.ic_tune_24) { showSettings = true }

    menuOf?.let { history ->
        BvActionMenu(
            title = history.keyword,
            onDismiss = { menuOf = null },
            actions = listOf(
                BvAction(stringResource(R.string.search_history_delete), R.drawable.ic_delete_outline_24, danger = true) {
                    refocus = true
                    delete(history)
                },
            ),
        )
    }
    // 问要不要清空时先收起来，答完再回来，焦点就不会停在已经没了的那一行上
    if (showSettings && !tools.confirmClear) {
        BvOverlay(onDismiss = { showSettings = false }) {
            BvOverlayHeader(
                stringResource(R.string.search_history_settings),
                subtitle = stringResource(R.string.search_history_count, state.input.historyCount),
            )
            SearchHistorySettings(state, tools)
        }
    }
}

/** 完整结果：分类（聚焦即选中）、筛选条、网格。最左边再按左键回到输入页。 */
@Composable
private fun SearchTvResults(
    state: SearchUiState,
    actions: SearchActions,
    filters: SearchFilterUi?,
    onBackToInput: () -> Unit,
) {
    val chipRequester = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    // 进来时焦点在当前分类；从卡片菜单里改了筛选，那张卡没了，焦点也回到这里
    val memory = rememberTvFocusMemory()
    LaunchedEffect(state.result.filters) {
        // 从视频页、UP 主页回来时回到点开的那一项
        if (memory.restoreOnce()) return@LaunchedEffect
        withFrameNanos { }
        if (!hasFocus) chipRequester.focusSoon()
    }
    val menuExtra = if (filters == null) emptyList() else {
        listOf(BvAction(stringResource(R.string.common_filter), R.drawable.ic_filter_list_24) { filters.open() })
    }
    Box(
        Modifier
            .fillMaxSize()
            .onFocusChanged { hasFocus = it.hasFocus }
            .focusProperties {
                onExit = {
                    if (requestedFocusDirection == FocusDirection.Left) {
                        cancelFocusChange()
                        onBackToInput()
                    }
                }
            }
            .focusGroup()
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.padding(start = 96.dp, end = 48.dp, top = 24.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    stringResource(R.string.search_tv_keyword, state.submitted),
                    modifier = Modifier.weight(1f, fill = false),
                    style = BvType.PageTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                state.section.total?.let { total ->
                    Text(
                        stringResource(R.string.search_result_total, total),
                        modifier = Modifier.padding(bottom = 4.dp),
                        style = BvType.Body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state.categories.size > 1) {
                SearchCategoryChips(
                    state = state,
                    modifier = memory.header,
                    contentPadding = PaddingValues(start = 96.dp, end = 48.dp, top = 4.dp, bottom = 4.dp),
                    selectOnFocus = true,
                    selectedRequester = chipRequester,
                    large = true,
                )
            }
            SearchSubBar(
                state,
                filters,
                memory.header
                    .padding(start = 96.dp, end = 48.dp, top = 6.dp)
                    // 纯净模式只有一类，没有分类那一行，初始焦点放在筛选条
                    .then(if (state.categories.size > 1) Modifier else Modifier.focusRequester(chipRequester)),
            )
            CompositionLocalProvider(LocalTvFocusMemory provides memory) {
                SearchResultsGrid(
                    state = state,
                    actions = actions,
                    tv = true,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(start = 96.dp, end = 48.dp, top = 16.dp, bottom = 56.dp),
                    menuExtra = menuExtra,
                )
            }
        }
        if (filters != null) {
            BvTvHints(stringResource(R.string.search_tv_hint_back), stringResource(R.string.search_tv_hint_filter))
        } else {
            BvTvHints(stringResource(R.string.search_tv_hint_back), stringResource(R.string.search_tv_hint_menu))
        }
    }
}

/**
 * 电视搜索框：可聚焦的 [BasicTextField]，
 * 聚焦时拉起系统 TV 输入法；屏幕键盘输入仍写回同一个 keyword。
 */
@Composable
private fun TvQueryField(
    keyword: String,
    onKeywordChange: (String) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val placeholder = stringResource(R.string.search_tv_placeholder)
    val keyboard = LocalSoftwareKeyboardController.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = CircleShape,
        color = scheme.surfaceContainerHighest,
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_search_24),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = scheme.onSurfaceVariant,
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (keyword.isEmpty()) {
                    Text(
                        placeholder,
                        style = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = keyword,
                    onValueChange = onKeywordChange,
                    modifier = modifier
                        .fillMaxWidth()
                        .tvFieldKeys()
                        .onFocusChanged {
                            if (it.isFocused) keyboard?.show()
                        },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        onSearch()
                    }),
                )
            }
        }
    }
}

/** 键盘键：高 34，圆角 10，surfaceContainerHigh，14sp SemiBold 等宽；聚焦放大 + 描边 + inverseSurface。 */
@Composable
private fun TvKey(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val container by focusContainerColor(focused, MaterialTheme.colorScheme.surfaceContainerHigh)
    val content by focusContentColor(focused, MaterialTheme.colorScheme.onSurface)
    Surface(
        onClick = onClick,
        modifier = modifier
            .bvFocus(corner = 10.dp)
            .height(34.dp),
        shape = RoundedCornerShape(10.dp),
        color = container,
        contentColor = content,
        interactionSource = interaction,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text,
                style = TextStyle(
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                maxLines = 1,
            )
        }
    }
}

/** 语音按钮：高 40，全圆角，secondaryContainer，Mic 20 + 14sp SemiBold。 */
@Composable
private fun TvWideButton(icon: Painter, text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val container by focusContainerColor(focused, MaterialTheme.colorScheme.secondaryContainer)
    val content by focusContentColor(focused, MaterialTheme.colorScheme.onSecondaryContainer)
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .bvFocus()
            .height(40.dp),
        shape = CircleShape,
        color = container,
        contentColor = content,
        interactionSource = interaction,
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(text, style = BvType.Button, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
