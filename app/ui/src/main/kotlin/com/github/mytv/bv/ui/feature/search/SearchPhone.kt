package com.github.mytv.bv.ui.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvSearchField
import dev.aaa1115910.biliapi.entity.search.SearchItem
import kotlin.math.roundToInt

/**
 * 手机搜索，也用在双面屏的左屏（给 [onSelect]，点一条结果在右屏预览）。
 * 顶栏是返回和搜索框，有结果时下面加分类和筛选条；往下滚时整个顶栏收起，往上滚立刻露出。
 */
@Composable
internal fun SearchPhone(
    nav: NavController,
    state: SearchUiState,
    actions: SearchActions,
    selectedKey: String? = null,
    onSelect: ((SearchItem) -> Unit)? = null,
) {
    val hasResults = state.submitted.isNotEmpty()
    val showResults = !state.editing && hasResults
    val submit = rememberSearchSubmit(state, actions)
    val cancelEditing = rememberCancelEditing(state)
    val filters = rememberSearchFilterUi(state)
    SuggestEffect(state)

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val header = remember { CollapsingHeader() }
    SideEffect { header.enabled = showResults }
    // 换了一批结果就从顶部开始，顶栏要完全展开，否则顶部会空一截
    LaunchedEffect(showResults, state.submitted, state.category, state.showAnchors, state.result.filters) {
        header.offsetPx = 0f
    }
    val contentTop = statusTop + with(LocalDensity.current) { header.heightPx.toDp() }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .nestedScroll(header.connection)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            when {
                // 结果从顶栏下面滚过去，顶栏收起后结果占满整屏
                showResults -> SearchResultsList(
                    state = state,
                    actions = actions,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = if (onSelect == null) 16.dp else 8.dp,
                        end = if (onSelect == null) 16.dp else 8.dp,
                        top = contentTop + 4.dp,
                        bottom = 16.dp + navBottom,
                    ),
                    selectedKey = selectedKey,
                    onSelect = onSelect,
                )

                state.input.keyword.isNotBlank() -> SuggestionList(
                    state = state,
                    onPick = submit,
                    onTarget = actions::openTarget,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = contentTop),
                    contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = navBottom),
                )

                else -> SearchHome(
                    state = state,
                    onPick = submit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = contentTop),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp + navBottom),
                )
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .onSizeChanged { header.heightPx = it.height }
                .offset { IntOffset(0, header.offsetPx.roundToInt()) }
                .background(MaterialTheme.colorScheme.surface)
        ) {
            SearchTopBar(nav, state, submit, cancelEditing)
            if (showResults) {
                SearchCategoryChips(state, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp))
                SearchSubBar(state, filters, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
            }
        }
        // 状态栏底色：顶栏收起时从它下面滑走，状态栏区域不露出内容
        Spacer(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(MaterialTheme.colorScheme.surface)
        )
    }
}

/** 返回 + 搜索框。 */
@Composable
internal fun SearchTopBar(
    nav: NavController,
    state: SearchUiState,
    submit: (String) -> Unit,
    cancelEditing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasResults = state.submitted.isNotEmpty()
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvIconButton(
            icon = painterResource(R.drawable.ic_arrow_back_24),
            contentDescription = stringResource(R.string.search_back),
            onClick = {
                if (state.editing && hasResults) {
                    cancelEditing()
                } else if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    nav.popBackStack()
                }
            },
        )
        SearchField(state, submit, Modifier.weight(1f))
    }
}

@Composable
internal fun SearchField(state: SearchUiState, submit: (String) -> Unit, modifier: Modifier = Modifier) {
    BvSearchField(
        value = state.input.keyword,
        placeholder = stringResource(R.string.search_placeholder),
        modifier = modifier.onFocusChanged { if (it.hasFocus) state.editing = true },
        onValueChange = state::onInput,
        onSearch = submit,
        onVoiceResult = submit,
        active = true,
        autoFocus = state.submitted.isEmpty(),
        trailing = if (state.input.keyword.isEmpty()) null else {
            {
                BvIconButton(
                    icon = painterResource(R.drawable.ic_close_24),
                    contentDescription = stringResource(R.string.search_clear_input),
                    onClick = { state.onInput("") },
                    size = 36.dp,
                    iconSize = 20.dp,
                )
            }
        },
    )
}

/**
 * 结果页顶栏：位移等于列表实际滚动的距离，往下滚收起、往上滚立刻露出。
 * 只跟随列表真正消耗的距离，所以列表回到顶部时顶栏一定完全展开。
 */
@Stable
private class CollapsingHeader {
    var heightPx by mutableIntStateOf(0)
    var offsetPx by mutableFloatStateOf(0f)

    /** 只在结果页生效；联想和首页滚动时顶栏不动。 */
    var enabled = false

    val connection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (enabled) offsetPx = (offsetPx + consumed.y).coerceIn(-heightPx.toFloat(), 0f)
            return Offset.Zero
        }
    }
}
