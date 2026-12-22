package com.github.mytv.bv.ui.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane

/** 折叠屏半开：左（上）半边是搜索框、筛选和搜过的，右（下）半边是分类和结果。 */
@Composable
internal fun SearchFold(nav: NavController, state: SearchUiState, actions: SearchActions, layout: BvPaneLayout.Split) {
    BvTwoPane(
        layout = layout,
        modifier = Modifier.background(MaterialTheme.colorScheme.surface),
        first = { SearchConditions(nav, state, actions, touchesBottom = layout.vertical) },
        second = { SearchFoldResults(state, actions, touchesTop = layout.vertical) },
    )
}

@Composable
private fun SearchConditions(nav: NavController, state: SearchUiState, actions: SearchActions, touchesBottom: Boolean) {
    val submit = rememberSearchSubmit(state, actions)
    val cancelEditing = rememberCancelEditing(state)
    val filters = rememberSearchFilterUi(state)
    SuggestEffect(state)
    val bottom = 16.dp + if (touchesBottom) {
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    } else 0.dp
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
    ) {
        SearchTopBar(nav, state, submit, cancelEditing)
        val content = Modifier
            .fillMaxWidth()
            .weight(1f)
        when {
            state.editing && state.input.keyword.isNotBlank() ->
                SuggestionList(state, submit, actions::openTarget, content, PaddingValues(start = 4.dp, end = 4.dp, bottom = bottom))

            filters != null && state.submitted.isNotEmpty() -> Column(
                content
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SearchFilterInline(filters)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SearchHistorySection(state, submit)
            }

            else -> SearchHome(state, submit, content, PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom))
        }
    }
}

@Composable
private fun SearchFoldResults(state: SearchUiState, actions: SearchActions, touchesTop: Boolean) {
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(
        Modifier
            .fillMaxSize()
            .then(if (touchesTop) Modifier.statusBarsPadding() else Modifier)
    ) {
        if (state.submitted.isEmpty()) {
            PreviewHint(R.string.search_fold_hint)
        } else {
            SearchCategoryChips(state, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp))
            // 筛选条件都在另一半，这里只留「直播间 / 主播」
            SearchSubBar(state, filters = null, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
            SearchResultsList(
                state = state,
                actions = actions,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp + bottom),
            )
        }
    }
}

/** 双面屏：左屏是整套手机搜索，点一条结果在右屏预览。 */
@Composable
internal fun SearchDualScreen(nav: NavController, state: SearchUiState, actions: SearchActions, layout: BvPaneLayout.Split) {
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val rows = if (state.submitted.isEmpty()) emptyList() else state.resultRows()
    // 没选过、或者选的那条已经不在结果里：看第一条
    val shown = rows.firstOrNull { it.key == selectedKey } ?: rows.firstOrNull()
    BvTwoPane(
        layout = layout,
        modifier = Modifier.background(MaterialTheme.colorScheme.surface),
        first = {
            SearchPhone(nav, state, actions, selectedKey = shown?.key, onSelect = { selectedKey = it.key })
        },
        second = {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (layout.vertical) Modifier.statusBarsPadding() else Modifier)
            ) {
                if (shown == null) PreviewHint(R.string.search_preview_hint) else SearchPreview(shown, state, actions)
            }
        },
    )
}
