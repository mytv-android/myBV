package com.github.mytv.bv.ui.feature.toview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvSelectionBar
import com.github.mytv.bv.ui.designsystem.component.BvSelectionHeader
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.ActionRow
import com.github.mytv.bv.ui.feature.library.BigCover
import com.github.mytv.bv.ui.feature.library.LibraryLogin
import com.github.mytv.bv.ui.feature.library.LibrarySearchField
import com.github.mytv.bv.ui.feature.library.MediaCard
import com.github.mytv.bv.ui.feature.library.MediaGroup
import com.github.mytv.bv.ui.feature.library.MediaList
import com.github.mytv.bv.ui.feature.library.MediaRow
import com.github.mytv.bv.ui.feature.library.PageFooter
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.feature.library.SwitchRow
import com.github.mytv.bv.ui.feature.library.TvListFocus
import com.github.mytv.bv.ui.feature.library.asClock
import com.github.mytv.bv.ui.feature.library.rememberTvListFocus
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.feature.timeline.SubPageTvTitle
import com.github.mytv.bv.viewmodel.user.ToViewLibraryViewModel
import dev.aaa1115910.biliapi.entity.user.ToViewEntry
import org.koin.androidx.compose.koinViewModel

/**
 * 稍后再看。手机：标签 + 列表；平板、折叠屏展开：左边筛选和清理，右边内容；
 * 双面屏：左边列表，右边是选中的那一个；电视：四列卡片，确认键连着播。
 */
@Composable
fun ToViewScreen(nav: NavController) {
    val vm: ToViewLibraryViewModel = koinViewModel()
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose { }
    }
    if (!vm.loggedIn) {
        LibraryLogin(stringResource(R.string.toview_title), nav)
        return
    }
    val actions = rememberToViewActions(vm, nav)
    val back: () -> Unit = { nav.popBackStack() }
    LaunchedEffect(vm.list.items) { actions.selection.retain(vm.list.items.map { it.aid }) }

    if (LocalDeviceProfile.current.isTv) {
        ToViewTv(actions)
    } else when (val layout = rememberBvPaneLayout(tabletFirst = 348.dp)) {
        BvPaneLayout.Single -> ListPane(actions, back, selected = null, onOpen = actions::open)
        is BvPaneLayout.Split -> {
            val detail = layout.fold && (layout.gap > 0.dp || !layout.vertical)
            if (detail) {
                var opened by rememberSaveable { mutableStateOf<Long?>(null) }
                val items = vm.list.items
                val entry = items.firstOrNull { it.aid == opened } ?: items.firstOrNull()
                BvTwoPane(
                    layout,
                    Modifier.background(MaterialTheme.colorScheme.surface),
                    first = { ListPane(actions, back, selected = entry?.aid, onOpen = { opened = it.aid }) },
                    second = { EntryPane(actions, entry, belowStatusBar = layout.vertical) },
                )
            } else {
                BvTwoPane(
                    layout,
                    Modifier.background(MaterialTheme.colorScheme.surface),
                    first = { SidePane(actions, back) },
                    second = { ResultPane(actions, grid = !layout.fold) },
                )
            }
        }
    }
    ToViewDialogs(actions)
}

@Composable
private fun toViewEmptyText(vm: ToViewLibraryViewModel): String = stringResource(
    if (vm.keyword.isNotEmpty() || vm.unfinishedOnly) R.string.library_no_match else R.string.toview_empty
)

// ---------- 手机、折叠屏外屏、双面屏左屏 ----------

@Composable
private fun ListPane(
    actions: ToViewActions,
    onBack: () -> Unit,
    selected: Long?,
    onOpen: (ToViewEntry) -> Unit,
) {
    val vm = actions.vm
    val selection = actions.selection
    var searching by rememberSaveable { mutableStateOf(vm.keyword.isNotEmpty()) }
    val toggleSearch: () -> Unit = {
        if (searching) vm.search("")
        searching = !searching
    }
    BackHandler(searching && !selection.active, toggleSearch)

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
    ) {
        if (selection.active) {
            BvSelectionHeader(
                selection,
                all = vm.list.items.map { it.aid },
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        } else {
            PaneHeader(stringResource(R.string.toview_title), onBack) {
                BvIconButton(
                    icon = painterResource(if (searching) R.drawable.ic_close_24 else R.drawable.ic_search_24),
                    contentDescription = stringResource(if (searching) R.string.library_close_search else R.string.library_search),
                    onClick = toggleSearch,
                )
                BvIconButton(
                    icon = painterResource(R.drawable.ic_more_vert_24),
                    contentDescription = stringResource(R.string.toview2_manage),
                    onClick = { actions.sheet = ToViewSheet.Manage },
                )
            }
        }
        if (searching) {
            LibrarySearchField(
                value = vm.keyword,
                placeholder = stringResource(R.string.toview2_search_hint),
                onSearch = vm::search,
                autoFocus = vm.keyword.isEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChips(vm)
            PlayAllChip(actions)
        }
        ToViewList(actions, grid = false, selected = selected, onOpen = onOpen, modifier = Modifier.weight(1f))
        if (selection.active) BvSelectionBar(toViewSelectionActions(actions))
    }
}

/** 全部、没看完 */
@Composable
private fun FilterChips(vm: ToViewLibraryViewModel, first: Modifier = Modifier) {
    BvChip(
        stringResource(R.string.toview2_all),
        selected = !vm.unfinishedOnly,
        onClick = { vm.showUnfinishedOnly(false) },
        modifier = first,
    )
    BvChip(
        stringResource(R.string.toview2_unfinished),
        selected = vm.unfinishedOnly,
        onClick = { vm.showUnfinishedOnly(true) },
    )
}

@Composable
private fun PlayAllChip(actions: ToViewActions) {
    BvChip(
        stringResource(R.string.library_play_all),
        selected = false,
        icon = painterResource(R.drawable.ic_play_arrow_24),
        onClick = actions::playAll,
    )
}

@Composable
private fun ToViewList(
    actions: ToViewActions,
    grid: Boolean,
    selected: Long?,
    onOpen: (ToViewEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val list = actions.vm.list
    val selection = actions.selection
    PagedBody(list, toViewEmptyText(actions.vm), modifier) {
        MediaList(listOf(MediaGroup(null, list.items)), list, keyOf = ToViewEntry::aid, grid = grid) { entry ->
            val ui = remember(entry) { context.toViewUi(entry) }
            val marked = if (selection.active) entry.aid in selection else null
            val click: () -> Unit = { if (selection.active) selection.toggle(entry.aid) else onOpen(entry) }
            val longClick: () -> Unit = { actions.openMenu(entry) }
            if (grid) {
                MediaCard(ui, onClick = click, onLongClick = longClick, marked = marked)
            } else {
                MediaRow(
                    ui,
                    onClick = click,
                    onLongClick = longClick,
                    highlighted = selected == entry.aid,
                    marked = marked,
                )
            }
        }
    }
}

// ---------- 平板、折叠屏展开 ----------

@Composable
private fun SidePane(actions: ToViewActions, onBack: () -> Unit) {
    val vm = actions.vm
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        PaneHeader(stringResource(R.string.toview_title), onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            LibrarySearchField(
                value = vm.keyword,
                placeholder = stringResource(R.string.toview2_search_hint),
                onSearch = vm::search,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
            )
            ActionRow(
                title = stringResource(R.string.toview2_all),
                icon = R.drawable.ic_watch_later_24,
                selected = !vm.unfinishedOnly,
                onClick = { vm.showUnfinishedOnly(false) },
            )
            ActionRow(
                title = stringResource(R.string.toview2_unfinished),
                icon = R.drawable.ic_schedule_24,
                selected = vm.unfinishedOnly,
                onClick = { vm.showUnfinishedOnly(true) },
            )
            HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
            SwitchRow(
                title = stringResource(R.string.toview2_oldest_first),
                subtitle = stringResource(R.string.toview2_oldest_first_hint),
                icon = R.drawable.ic_swap_vert_24,
                checked = vm.oldestFirst,
                onChange = vm::showOldestFirst,
            )
            ActionRow(
                title = stringResource(R.string.toview2_clear_finished),
                icon = R.drawable.ic_check_circle_24,
                onClick = { actions.sheet = ToViewSheet.ClearFinished },
            )
            ActionRow(
                title = stringResource(R.string.toview2_clear_invalid),
                icon = R.drawable.ic_block_24,
                onClick = { actions.sheet = ToViewSheet.ClearInvalid },
            )
            ActionRow(
                title = stringResource(R.string.toview2_clear_all),
                icon = R.drawable.ic_delete_sweep_24,
                danger = true,
                onClick = { actions.sheet = ToViewSheet.ClearAll },
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun ResultPane(actions: ToViewActions, grid: Boolean) {
    val vm = actions.vm
    val selection = actions.selection
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .statusBarsPadding()
    ) {
        if (selection.active) {
            BvSelectionHeader(
                selection,
                all = vm.list.items.map { it.aid },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 28.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (vm.total > 0) stringResource(R.string.toview2_total, vm.total) else "",
                    style = BvType.Section,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                PlayAllChip(actions)
                BvChip(
                    stringResource(R.string.common_multi_select),
                    selected = false,
                    icon = painterResource(R.drawable.ic_select_all_24),
                    onClick = { selection.enter() },
                )
            }
        }
        ToViewList(actions, grid = grid, selected = null, onOpen = actions::open, modifier = Modifier.weight(1f))
        if (selection.active) BvSelectionBar(toViewSelectionActions(actions))
    }
}

// ---------- 双面屏右屏 ----------

@Composable
private fun EntryPane(actions: ToViewActions, entry: ToViewEntry?, belowStatusBar: Boolean) {
    val context = LocalContext.current
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (belowStatusBar) Modifier.statusBarsPadding() else Modifier)
    ) {
        if (entry == null) {
            PageMessage(toViewEmptyText(actions.vm))
            return@Box
        }
        val scheme = MaterialTheme.colorScheme
        val ui = context.toViewUi(entry)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BigCover(ui, onPlay = { actions.play(entry) })
            Text(ui.title, style = BvType.PanelTitle, color = scheme.onSurface)
            Text(ui.meta, style = BvType.Small, color = scheme.onSurfaceVariant)
            if (actions.canPlay(entry)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (entry.progress > 0 && !entry.finished) {
                        BvButton(
                            text = stringResource(R.string.library_play_from, entry.progress.asClock()),
                            icon = painterResource(R.drawable.ic_play_arrow_24),
                            onClick = { actions.play(entry) },
                        )
                    }
                    BvButton(
                        text = stringResource(R.string.library_play_start),
                        style = BvButtonStyle.Tonal,
                        onClick = { actions.play(entry, fromStart = true) },
                    )
                }
            }
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!entry.invalid) {
                    ActionRow(
                        title = stringResource(R.string.toview2_open_detail),
                        icon = R.drawable.ic_open_in_new_24,
                        onClick = { actions.open(entry) },
                    )
                }
                ActionRow(
                    title = stringResource(R.string.toview_remove),
                    subtitle = stringResource(R.string.history2_delete_one_hint),
                    icon = R.drawable.ic_delete_24,
                    danger = true,
                    onClick = { actions.remove(listOf(entry.aid)) },
                )
            }
        }
    }
}

// ---------- 电视 ----------

@Composable
private fun ToViewTv(actions: ToViewActions) {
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
        keys = list.items.map { it.aid },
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
                    all = list.items.map { it.aid },
                    modifier = Modifier.padding(start = 48.dp, end = 48.dp, top = 23.dp),
                )
            } else {
                SubPageTvTitle(stringResource(R.string.toview_title)) {
                    Row(
                        Modifier
                            .weight(1f)
                            .focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilterChips(vm, first = Modifier.focusRequester(focus.top))
                        PlayAllChip(actions)
                    }
                    BvIconButton(
                        icon = painterResource(if (searching) R.drawable.ic_close_24 else R.drawable.ic_search_24),
                        contentDescription = stringResource(if (searching) R.string.library_close_search else R.string.library_search),
                        style = BvIconButtonStyle.Tonal,
                        onClick = toggleSearch,
                    )
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_more_horiz_24),
                        contentDescription = stringResource(R.string.toview2_manage),
                        style = BvIconButtonStyle.Tonal,
                        onClick = { actions.sheet = ToViewSheet.Manage },
                    )
                }
            }
            if (searching) {
                LibrarySearchField(
                    value = vm.keyword,
                    placeholder = stringResource(R.string.toview2_search_hint),
                    onSearch = vm::search,
                    autoFocus = vm.keyword.isEmpty(),
                    modifier = Modifier
                        .fillMaxWidth(.5f)
                        .padding(start = 48.dp, top = 14.dp),
                )
            }
            PagedBody(list, toViewEmptyText(vm), Modifier.weight(1f)) { TvGrid(actions, focus) }
            if (selection.active) BvSelectionBar(toViewSelectionActions(actions))
        }
        if (!selection.active && list.items.isNotEmpty()) {
            BvTvHints(stringResource(R.string.toview2_hint_play), stringResource(R.string.toview2_hint_menu))
        }
    }
}

@Composable
private fun TvGrid(actions: ToViewActions, focus: TvListFocus) {
    val context = LocalContext.current
    val list = actions.vm.list
    val selection = actions.selection
    TvColumnPivot {
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier
                .fillMaxSize()
                .focusGroup(),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 18.dp, bottom = 60.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            items(list.items, key = { it.aid }) { entry ->
                val ui = remember(entry) { context.toViewUi(entry) }
                MediaCard(
                    ui,
                    onClick = {
                        focus.opened(entry.aid)
                        if (selection.active) selection.toggle(entry.aid) else actions.play(entry)
                    },
                    onLongClick = {
                        focus.opened(entry.aid)
                        actions.openMenu(entry)
                    },
                    marked = if (selection.active) entry.aid in selection else null,
                    modifier = focus.on(entry.aid),
                )
            }
            item(key = "footer", span = { GridItemSpan(maxLineSpan) }) { PageFooter(list) }
        }
    }
}
