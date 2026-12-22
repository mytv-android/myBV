package com.github.mytv.bv.ui.feature.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvSelectionBar
import com.github.mytv.bv.ui.designsystem.component.BvSelectionHeader
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.TvRowPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.LibrarySearchField
import com.github.mytv.bv.ui.feature.library.MediaCard
import com.github.mytv.bv.ui.feature.library.PageFooter
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.feature.library.TvListFocus
import com.github.mytv.bv.ui.feature.library.rememberTvListFocus
import com.github.mytv.bv.ui.feature.timeline.SubPageTvTitle
import dev.aaa1115910.biliapi.entity.user.HistoryRecord

/** 电视：标题右边是分类、搜索和更多，下面一天一行。确认键接着看，长按确认键打开菜单。 */
@Composable
internal fun HistoryTv(actions: HistoryActions) {
    val vm = actions.vm
    val list = vm.list
    val selection = actions.selection
    var searching by rememberSaveable { mutableStateOf(false) }
    val toggleSearch: () -> Unit = {
        if (searching) vm.search("")
        searching = !searching
    }
    BackHandler(searching && !selection.active, toggleSearch)
    val focus = rememberTvListFocus(
        keys = list.items.map { it.key },
        ready = list.loaded || list.error != null,
        busy = searching || selection.active,
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .then(focus.page)
    ) {
        Column(Modifier.fillMaxSize()) {
            if (selection.active) {
                BvSelectionHeader(
                    selection,
                    all = list.items.map { it.key },
                    modifier = Modifier.padding(start = 48.dp, end = 48.dp, top = 23.dp),
                )
            } else {
                SubPageTvTitle(stringResource(R.string.history2_title)) {
                    Row(
                        Modifier
                            .weight(1f)
                            .focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        historyTabs().forEachIndexed { index, tab ->
                            BvChip(
                                stringResource(tab.label),
                                selected = vm.tab == tab,
                                onClick = { vm.select(tab) },
                                modifier = if (index == 0) Modifier.focusRequester(focus.top) else Modifier,
                            )
                        }
                        BvChip(
                            stringResource(R.string.common_filter),
                            selected = vm.narrow.isActive,
                            icon = painterResource(R.drawable.ic_filter_list_24),
                            onClick = { actions.sheet = HistorySheet.Filter },
                        )
                    }
                    BvIconButton(
                        icon = painterResource(if (searching) R.drawable.ic_close_24 else R.drawable.ic_search_24),
                        contentDescription = stringResource(if (searching) R.string.library_close_search else R.string.library_search),
                        style = BvIconButtonStyle.Tonal,
                        onClick = toggleSearch,
                    )
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_more_horiz_24),
                        contentDescription = stringResource(R.string.history2_manage),
                        style = BvIconButtonStyle.Tonal,
                        onClick = { actions.sheet = HistorySheet.Manage },
                    )
                }
            }
            if (searching) {
                LibrarySearchField(
                    value = vm.keyword,
                    placeholder = stringResource(R.string.history2_search_hint),
                    onSearch = vm::search,
                    autoFocus = vm.keyword.isEmpty(),
                    modifier = Modifier
                        .fillMaxWidth(.5f)
                        .padding(start = 48.dp, top = 14.dp),
                )
            }
            PausedNotice(actions, Modifier.padding(start = 48.dp, end = 48.dp, top = 14.dp))
            PagedBody(list, historyEmptyText(vm), Modifier.weight(1f)) { HistoryDays(actions, focus) }
            if (selection.active) BvSelectionBar(historySelectionActions(actions))
        }
        if (!selection.active && list.items.isNotEmpty()) {
            BvTvHints(stringResource(R.string.history2_hint_play), stringResource(R.string.history2_hint_menu))
        }
    }
}

@Composable
private fun HistoryDays(actions: HistoryActions, focus: TvListFocus) {
    val context = LocalContext.current
    val list = actions.vm.list
    val days = remember(list.items) { list.items.groupBy { context.historyDate(it) }.toList() }
    TvColumnPivot {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .focusGroup(),
            contentPadding = PaddingValues(top = 16.dp, bottom = 60.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            items(days, key = { it.first }) { (day, records) ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        day,
                        style = BvType.Section,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 48.dp),
                    )
                    DayRow(records, actions, focus)
                }
            }
            item(key = "footer") { PageFooter(list) }
        }
    }
}

@Composable
private fun DayRow(records: List<HistoryRecord>, actions: HistoryActions, focus: TvListFocus) {
    val context = LocalContext.current
    val selection = actions.selection
    TvRowPivot {
        LazyRow(
            Modifier
                .fillMaxWidth()
                .focusRestorer()
                .focusGroup(),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(records, key = { it.key }) { record ->
                val ui = remember(record) { context.historyUi(record, short = true) }
                MediaCard(
                    ui,
                    onClick = {
                        focus.opened(record.key)
                        if (selection.active) selection.toggle(record.key) else actions.play(record)
                    },
                    onLongClick = {
                        focus.opened(record.key)
                        actions.openMenu(record)
                    },
                    marked = if (selection.active) record.key in selection else null,
                    modifier = Modifier
                        .width(160.dp)
                        .then(focus.on(record.key)),
                )
            }
        }
    }
}
