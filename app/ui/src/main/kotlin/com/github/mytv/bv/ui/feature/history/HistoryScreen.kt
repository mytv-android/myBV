package com.github.mytv.bv.ui.feature.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.github.mytv.bv.ui.designsystem.component.BvSelectionBar
import com.github.mytv.bv.ui.designsystem.component.BvSelectionHeader
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.comment.LocalLinkNavigator
import com.github.mytv.bv.ui.feature.library.ActionRow
import com.github.mytv.bv.ui.feature.library.BigCover
import com.github.mytv.bv.ui.feature.library.LibraryLogin
import com.github.mytv.bv.ui.feature.library.LibrarySearchField
import com.github.mytv.bv.ui.feature.library.MediaCard
import com.github.mytv.bv.ui.feature.library.MediaGroup
import com.github.mytv.bv.ui.feature.library.MediaList
import com.github.mytv.bv.ui.feature.library.MediaRow
import com.github.mytv.bv.ui.feature.library.NoticeCard
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.feature.library.SwitchRow
import com.github.mytv.bv.ui.feature.library.asClock
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.viewmodel.user.HistoryLibraryViewModel
import com.github.mytv.bv.viewmodel.user.HistoryTab
import dev.aaa1115910.biliapi.entity.user.HistoryRecord
import org.koin.androidx.compose.koinViewModel

/**
 * 观看历史。手机：分类标签 + 按天分组的列表；平板、折叠屏展开：左边分类和开关，右边内容；
 * 双面屏：左边列表，右边是选中的那一条；电视见 [HistoryTv]。
 */
@Composable
fun HistoryScreen(nav: NavController) {
    val vm: HistoryLibraryViewModel = koinViewModel()
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose { }
    }
    if (!vm.loggedIn) {
        LibraryLogin(stringResource(R.string.history2_title), nav)
        return
    }
    CompositionLocalProvider(LocalLinkNavigator provides nav) {
        val actions = rememberHistoryActions(vm, nav)
        val back: () -> Unit = { nav.popBackStack() }
        LaunchedEffect(vm.list.items) { actions.selection.retain(vm.list.items.map { it.key }) }

        if (LocalDeviceProfile.current.isTv) {
            HistoryTv(actions)
        } else when (val layout = rememberBvPaneLayout(tabletFirst = 348.dp)) {
            BvPaneLayout.Single -> HistoryPane(actions, back, selected = null, onOpen = actions::open)
            is BvPaneLayout.Split -> {
                // 两块屏分得开的（双面屏、桌面半开）：一边列表一边详情；其余左边分类右边内容
                val detail = layout.fold && (layout.gap > 0.dp || !layout.vertical)
                if (detail) {
                    var opened by rememberSaveable { mutableStateOf<String?>(null) }
                    val items = vm.list.items
                    val record = items.firstOrNull { it.key == opened } ?: items.firstOrNull()
                    BvTwoPane(
                        layout,
                        Modifier.background(MaterialTheme.colorScheme.surface),
                        first = { HistoryPane(actions, back, selected = record?.key, onOpen = { opened = it.key }) },
                        second = { RecordPane(actions, record, belowStatusBar = layout.vertical) },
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
        HistoryDialogs(actions)
    }
}

/** 纯净模式下没有番剧 */
@Composable
internal fun historyTabs(): List<HistoryTab> {
    val pure = LocalPureMode.current.enabled
    return if (pure) HistoryTab.entries - HistoryTab.Pgc else HistoryTab.entries
}

// ---------- 手机、折叠屏外屏、双面屏左屏 ----------

@Composable
private fun HistoryPane(
    actions: HistoryActions,
    onBack: () -> Unit,
    selected: String?,
    onOpen: (HistoryRecord) -> Unit,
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
                all = vm.list.items.map { it.key },
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        } else {
            PaneHeader(stringResource(R.string.history2_title), onBack) {
                BvIconButton(
                    icon = painterResource(if (searching) R.drawable.ic_close_24 else R.drawable.ic_search_24),
                    contentDescription = stringResource(if (searching) R.string.library_close_search else R.string.library_search),
                    onClick = toggleSearch,
                )
                BvIconButton(
                    icon = painterResource(R.drawable.ic_more_vert_24),
                    contentDescription = stringResource(R.string.history2_manage),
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
            historyTabs().forEach { tab ->
                BvChip(stringResource(tab.label), selected = vm.tab == tab, onClick = { vm.select(tab) })
            }
            BvChip(
                stringResource(R.string.common_filter),
                selected = vm.narrow.isActive,
                icon = painterResource(R.drawable.ic_filter_list_24),
                onClick = { actions.sheet = HistorySheet.Filter },
            )
        }
        PausedNotice(actions, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        HistoryList(actions, grid = false, selected = selected, onOpen = onOpen, modifier = Modifier.weight(1f))
        if (selection.active) BvSelectionBar(historySelectionActions(actions))
    }
}

@Composable
internal fun PausedNotice(actions: HistoryActions, modifier: Modifier = Modifier) {
    if (actions.vm.paused != true) return
    NoticeCard(
        icon = R.drawable.ic_pause_24,
        title = stringResource(R.string.history2_paused_title),
        text = stringResource(R.string.history2_paused_text),
        action = stringResource(R.string.history2_resume_short),
        onAction = { actions.setPaused(false) },
        modifier = modifier,
    )
}

@Composable
internal fun historyEmptyText(vm: HistoryLibraryViewModel): String = stringResource(
    if (vm.keyword.isNotEmpty() || vm.narrow.isActive || vm.tab != HistoryTab.All) R.string.library_no_match
    else R.string.history_empty
)

@Composable
private fun HistoryList(
    actions: HistoryActions,
    grid: Boolean,
    selected: String?,
    onOpen: (HistoryRecord) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val list = actions.vm.list
    val selection = actions.selection
    PagedBody(list, historyEmptyText(actions.vm), modifier) {
        val groups = remember(list.items) {
            list.items.groupBy { it.day }.map { (day, items) -> MediaGroup(context.getString(day.label), items) }
        }
        MediaList(groups, list, keyOf = HistoryRecord::key, grid = grid) { record ->
            val ui = remember(record) { context.historyUi(record) }
            val marked = if (selection.active) record.key in selection else null
            val click: () -> Unit = { if (selection.active) selection.toggle(record.key) else onOpen(record) }
            val longClick: () -> Unit = { actions.openMenu(record) }
            if (grid) {
                MediaCard(ui, onClick = click, onLongClick = longClick, marked = marked)
            } else {
                MediaRow(
                    ui,
                    onClick = click,
                    onLongClick = longClick,
                    highlighted = selected == record.key,
                    marked = marked,
                )
            }
        }
    }
}

// ---------- 平板、折叠屏展开 ----------

@Composable
private fun SidePane(actions: HistoryActions, onBack: () -> Unit) {
    val vm = actions.vm
    val sync by vm.syncProgress.collectAsStateWithLifecycle()
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        PaneHeader(stringResource(R.string.history2_title), onBack)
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
                placeholder = stringResource(R.string.history2_search_hint),
                onSearch = vm::search,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
            )
            historyTabs().forEach { tab ->
                ActionRow(
                    title = stringResource(tab.label),
                    icon = when (tab) {
                        HistoryTab.All -> R.drawable.ic_history_24
                        HistoryTab.Video -> R.drawable.ic_play_arrow_24
                        HistoryTab.Pgc -> R.drawable.ic_movie_24
                        HistoryTab.Live -> R.drawable.ic_live_tv_24
                        HistoryTab.Article -> R.drawable.ic_article_24
                    },
                    selected = vm.tab == tab,
                    onClick = { vm.select(tab) },
                )
            }
            HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
            val paused = vm.paused
            if (paused == null) {
                ActionRow(
                    title = stringResource(R.string.history2_pause_unknown),
                    subtitle = stringResource(R.string.history2_tap_to_retry),
                    icon = R.drawable.ic_history_toggle_off_24,
                    onClick = vm::loadPaused,
                )
            } else {
                SwitchRow(
                    title = stringResource(R.string.history2_record),
                    subtitle = stringResource(R.string.history2_record_hint),
                    icon = if (paused) R.drawable.ic_history_toggle_off_24 else R.drawable.ic_history_24,
                    checked = !paused,
                    onChange = { actions.setPaused(!it) },
                )
            }
            SwitchRow(
                title = stringResource(R.string.history2_sync),
                subtitle = stringResource(if (sync) R.string.history2_sync_on else R.string.history2_sync_off),
                icon = R.drawable.ic_cloud_upload_24,
                checked = sync,
                onChange = vm::setSyncProgress,
            )
            ActionRow(
                title = stringResource(R.string.history2_clear_finished),
                icon = R.drawable.ic_check_circle_24,
                onClick = actions::askDeleteFinished,
            )
            ActionRow(
                title = stringResource(R.string.history2_clear_all),
                icon = R.drawable.ic_delete_sweep_24,
                danger = true,
                onClick = { actions.sheet = HistorySheet.ClearAll },
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun ResultPane(actions: HistoryActions, grid: Boolean) {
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
                all = vm.list.items.map { it.key },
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
                    if (vm.keyword.isEmpty()) stringResource(vm.tab.label)
                    else stringResource(R.string.history2_search_title, vm.keyword),
                    style = BvType.PaneTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                BvChip(
                    stringResource(R.string.common_filter),
                    selected = vm.narrow.isActive,
                    icon = painterResource(R.drawable.ic_filter_list_24),
                    onClick = { actions.sheet = HistorySheet.Filter },
                )
                BvChip(
                    stringResource(R.string.common_multi_select),
                    selected = false,
                    icon = painterResource(R.drawable.ic_select_all_24),
                    onClick = { selection.enter() },
                )
            }
        }
        PausedNotice(actions, Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        HistoryList(actions, grid = grid, selected = null, onOpen = actions::open, modifier = Modifier.weight(1f))
        if (selection.active) BvSelectionBar(historySelectionActions(actions))
    }
}

// ---------- 双面屏右屏 ----------

@Composable
private fun RecordPane(actions: HistoryActions, record: HistoryRecord?, belowStatusBar: Boolean) {
    val context = LocalContext.current
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (belowStatusBar) Modifier.statusBarsPadding() else Modifier)
    ) {
        if (record == null) {
            PageMessage(historyEmptyText(actions.vm))
            return@Box
        }
        val scheme = MaterialTheme.colorScheme
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BigCover(context.historyUi(record), onPlay = { actions.play(record) })
            Text(record.title, style = BvType.PanelTitle, color = scheme.onSurface)
            if (record.part.isNotBlank() && record.part != record.title) {
                Text(record.part, style = BvType.Body, color = scheme.onSurfaceVariant)
            }
            Text(
                listOf(record.author, context.historyWhen(record)).filter { it.isNotBlank() }.joinToString("\n"),
                style = BvType.Small,
                color = scheme.onSurfaceVariant,
            )
            if (record.isPlayable && record.duration > 0) {
                Text(
                    stringResource(
                        R.string.history2_watched_of,
                        context.historyState(record),
                        record.duration.asClock(),
                    ),
                    style = BvType.Small,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (actions.canPlay(record)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (record.progress > 0 && !record.finished) {
                        BvButton(
                            text = stringResource(R.string.library_play_from, record.progress.asClock()),
                            icon = painterResource(R.drawable.ic_play_arrow_24),
                            onClick = { actions.play(record) },
                        )
                    }
                    BvButton(
                        text = stringResource(R.string.library_play_start),
                        style = BvButtonStyle.Tonal,
                        onClick = { actions.play(record, fromStart = true) },
                    )
                }
            }
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ActionRow(
                    title = stringResource(if (record.isPlayable) R.string.history2_open_detail else R.string.library_open),
                    icon = R.drawable.ic_open_in_new_24,
                    onClick = { actions.open(record) },
                )
                if (record.isPlayable && record.oid > 0L) {
                    ActionRow(
                        title = stringResource(R.string.library_toview),
                        icon = R.drawable.ic_watch_later_24,
                        onClick = { actions.addToView(listOf(record)) },
                    )
                }
                ActionRow(
                    title = stringResource(R.string.history2_delete_one),
                    subtitle = stringResource(R.string.history2_delete_one_hint),
                    icon = R.drawable.ic_delete_24,
                    danger = true,
                    onClick = { actions.delete(listOf(record.key)) },
                )
            }
        }
    }
}
