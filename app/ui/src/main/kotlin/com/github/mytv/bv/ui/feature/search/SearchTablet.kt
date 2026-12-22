package com.github.mytv.bv.ui.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.WidthClass

/**
 * 平板搜索：上面是搜索框和分类，下面左侧常驻筛选、右侧结果网格。
 * 窗口不够宽或这一类没有可筛的条件时不放左侧那张卡，条件收进网格上方的筛选条。
 */
@Composable
internal fun SearchTablet(state: SearchUiState, actions: SearchActions) {
    val showResults = !state.editing && state.submitted.isNotEmpty()
    val submit = rememberSearchSubmit(state, actions)
    rememberCancelEditing(state)
    val filters = rememberSearchFilterUi(state)
    SuggestEffect(state)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val pinned = filters != null && LocalDeviceProfile.current.width >= WidthClass.Expanded

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 8.dp, end = 28.dp, top = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SearchField(state, submit, if (showResults) Modifier.weight(1f, fill = false).width(420.dp) else Modifier.width(560.dp))
            if (showResults) SearchCategoryChips(state, Modifier.weight(1.4f))
        }
        if (showResults) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                if (pinned && filters != null) {
                    SearchFilterInline(
                        filters,
                        Modifier
                            .padding(bottom = 16.dp + navBottom)
                            .width(236.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SearchSubBar(state, filters, showFilters = !pinned)
                    SearchResultsGrid(
                        state = state,
                        actions = actions,
                        tv = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(bottom = 24.dp + navBottom),
                    )
                }
            }
        } else {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .imePadding()
            ) {
                val content = Modifier
                    .width(560.dp)
                    .fillMaxHeight()
                if (state.input.keyword.isNotBlank()) {
                    SuggestionList(state, submit, actions::openTarget, content)
                } else {
                    SearchHome(state, submit, content, PaddingValues(start = 4.dp, end = 4.dp, bottom = 24.dp + navBottom))
                }
            }
        }
    }
}
