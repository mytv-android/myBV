package com.github.mytv.bv.ui.feature.offline

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.offline.OfflineGroup
import com.github.mytv.bv.offline.OfflineItem
import com.github.mytv.bv.offline.OfflineLive
import com.github.mytv.bv.offline.OfflineState
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvSearchField
import com.github.mytv.bv.ui.designsystem.component.BvSelectionBar
import com.github.mytv.bv.ui.designsystem.component.BvSelectionHeader
import com.github.mytv.bv.ui.designsystem.component.BvSelectionState
import com.github.mytv.bv.ui.designsystem.component.BvTabRow
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.rememberBvSelection
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.timeline.SubPageTvTitle
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.ui.navigation.OfflineGroupRoute
import com.github.mytv.bv.ui.navigation.OfflinePlayerRoute
import com.github.mytv.bv.viewmodel.offline.OfflineLibrary
import com.github.mytv.bv.viewmodel.offline.OfflineLibraryViewModel
import com.github.mytv.bv.viewmodel.offline.OfflineWork
import org.koin.androidx.compose.koinViewModel

/** 「全部」标签里最多先列几条没下完的，更多的去「下载中」看 */
private const val PENDING_PREVIEW = 5

private enum class LibraryTab { All, Done, Active }

/**
 * 离线缓存。手机：没下完的在上、已缓存的在下，底部是占用；
 * 平板、折叠屏展开、双面屏：左边作品右边选集；电视：四列卡片。
 */
@Composable
fun OfflineScreen(nav: NavController) {
    val vm: OfflineLibraryViewModel = koinViewModel()
    val library by vm.library.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val actions = rememberOfflineActions(vm)
    val selection = rememberBvSelection<Long>()
    val groupSelection = rememberBvSelection<Long>()
    var showMore by remember { mutableStateOf(false) }
    var selectedGroup by rememberSaveable { mutableStateOf<String?>(null) }

    val back: () -> Unit = { nav.popBackStack() }
    val play: (OfflineItem) -> Unit = { nav.navigate(OfflinePlayerRoute(it.id)) }
    val page = LibraryPage(
        vm = vm,
        actions = actions,
        selection = selection,
        onBack = back,
        onPlay = play,
        onMore = { showMore = true },
    )

    LaunchedEffect(library) {
        library?.let { all -> selection.retain(all.works.flatMap { it.items }.map { it.id }) }
    }

    if (LocalDeviceProfile.current.isTv) {
        TvLibrary(page, library, live, onOpen = { nav.navigate(OfflineGroupRoute(it.group.id)) })
    } else when (val layout = rememberBvPaneLayout(tabletFirst = 420.dp)) {
        BvPaneLayout.Single -> LibraryPane(
            page = page,
            library = library,
            live = live,
            split = false,
            selectedGroup = null,
            onOpen = { nav.navigate(OfflineGroupRoute(it.group.id)) },
        )

        is BvPaneLayout.Split -> {
            val work = library?.let { it.work(selectedGroup) ?: it.works.firstOrNull() }
            BvTwoPane(
                layout,
                Modifier.background(MaterialTheme.colorScheme.surface),
                first = {
                    LibraryPane(
                        page = page,
                        library = library,
                        live = live,
                        split = true,
                        selectedGroup = work?.group?.id,
                        onOpen = {
                            groupSelection.exit()
                            selectedGroup = it.group.id
                        },
                    )
                },
                second = {
                    if (work != null) {
                        OfflineGroupPane(
                            work = work,
                            live = live,
                            vm = vm,
                            actions = actions,
                            selection = groupSelection,
                            onBack = null,
                            onPlay = play,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .then(if (layout.vertical) Modifier.statusBarsPadding() else Modifier),
                        )
                    }
                },
            )
        }
    }

    OfflineActionDialogs(vm, actions, onRemoved = {
        selection.exit()
        groupSelection.exit()
    })
    if (showMore) {
        OfflineMoreSheet(
            vm = vm,
            onSelect = library?.takeIf { it.totalCount > 0 }?.let { { selection.enter() } },
            onDismiss = { showMore = false },
        )
    }
}

/** 列表页各部分都要用的东西，免得一层层传 */
private class LibraryPage(
    val vm: OfflineLibraryViewModel,
    val actions: OfflineActions,
    val selection: BvSelectionState<Long>,
    val onBack: () -> Unit,
    val onPlay: (OfflineItem) -> Unit,
    val onMore: () -> Unit,
) {
    fun openMenu(work: OfflineWork, items: List<OfflineItem>, subtitle: String) {
        actions.menu = OfflineMenu(
            title = work.group.title,
            subtitle = subtitle,
            items = items,
            onPlay = work.resume?.let { { onPlay(it) } },
            onSelect = { items.forEach { selection.enter(it.id) } },
        )
    }

    fun openMenu(item: OfflineItem, title: String, subtitle: String) {
        actions.menu = OfflineMenu(
            title = title,
            subtitle = subtitle,
            items = listOf(item),
            onPlay = if (item.completed) ({ onPlay(item) }) else null,
            onSelect = { selection.enter(item.id) },
        )
    }
}

/** 整个作品一起勾选或取消 */
private fun BvSelectionState<Long>.toggleItems(items: List<OfflineItem>) {
    val all = items.all { it.id in this }
    items.forEach { if ((it.id in this) == all) toggle(it.id) }
}

/** 没下完的单独列出来时，要带上作品名才认得出 */
private fun pendingTitle(item: OfflineItem, group: OfflineGroup?): String = when {
    group == null || group.title.isBlank() || group.title == item.title -> item.fullTitle
    else -> "${group.title} ${item.label.ifBlank { item.title }}"
}

// ---------- 手机、平板、折叠屏、双面屏 ----------

@Composable
private fun LibraryPane(
    page: LibraryPage,
    library: OfflineLibrary?,
    live: Map<Long, OfflineLive>,
    split: Boolean,
    selectedGroup: String?,
    onOpen: (OfflineWork) -> Unit,
) {
    val vm = page.vm
    val selection = page.selection
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val query by vm.query.collectAsStateWithLifecycle()
    val volumes by vm.volumes.collectAsStateWithLifecycle()
    val defaultVolume by vm.defaultVolume.collectAsStateWithLifecycle()
    val closeSearch = {
        searching = false
        vm.query.value = ""
    }
    val toggleSearch: () -> Unit = { if (searching) closeSearch() else searching = true }
    BackHandler(searching && !selection.active) { closeSearch() }

    val current = LibraryTab.entries[tab]
    // 两栏时左边只列作品，没下完的归在作品里；单栏时没下完的单独列在上面
    val works = library?.works.orEmpty().filter {
        when (current) {
            LibraryTab.All -> split || it.completed.isNotEmpty()
            LibraryTab.Done -> it.completed.isNotEmpty()
            LibraryTab.Active -> false
        }
    }
    val pending = if (current == LibraryTab.Active || (current == LibraryTab.All && !split)) library?.pending.orEmpty() else emptyList()
    fun itemsOf(work: OfflineWork) = if (split && current == LibraryTab.All) work.items else work.completed

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
    ) {
        if (selection.active) {
            BvSelectionHeader(
                selection,
                all = pending.map { it.id } + works.flatMap { itemsOf(it) }.map { it.id },
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        } else {
            PaneHeader(stringResource(R.string.offline_title), page.onBack) {
                BvIconButton(
                    icon = painterResource(if (searching) R.drawable.ic_close_24 else R.drawable.ic_search_24),
                    contentDescription = stringResource(R.string.offline_search),
                    onClick = toggleSearch,
                )
                BvIconButton(
                    icon = painterResource(R.drawable.ic_more_vert_24),
                    contentDescription = stringResource(R.string.offline_more),
                    onClick = page.onMore,
                )
            }
        }
        if (searching) {
            BvSearchField(
                value = query,
                placeholder = stringResource(R.string.offline_search_hint),
                onValueChange = { vm.query.value = it },
                autoFocus = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        if (library == null) {
            FullPageLoading(Modifier.weight(1f))
            return@Column
        }
        val tabs = listOf(
            stringResource(R.string.offline_tab_all, library.totalCount),
            stringResource(R.string.offline_tab_done, library.completedCount),
            stringResource(R.string.offline_tab_active, library.totalCount - library.completedCount),
        )
        if (split) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tabs.forEachIndexed { index, text -> BvChip(text, selected = tab == index, onClick = { tab = index }) }
            }
        } else {
            BvTabRow(tabs, selected = tab, onSelect = { tab = it })
        }
        if (pending.isEmpty() && works.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth()) { LibraryEmpty(library, query, current) }
        } else {
            LazyColumn(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .focusGroup(),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (pending.isNotEmpty()) {
                    val limit = if (current == LibraryTab.All && pending.size > PENDING_PREVIEW + 1) PENDING_PREVIEW else pending.size
                    pendingRows(page, library, live, pending, limit, onShowAll = { tab = LibraryTab.Active.ordinal })
                }
                if (works.isNotEmpty()) {
                    if (current == LibraryTab.All && !split) {
                        item(key = "done") { SectionTitle(stringResource(R.string.offline_section_done)) }
                    }
                    items(works, key = { it.group.id }) { work ->
                        WorkRow(
                            page = page,
                            work = work,
                            items = itemsOf(work),
                            live = live,
                            split = split,
                            highlighted = split && work.group.id == selectedGroup,
                            onOpen = onOpen,
                        )
                    }
                }
            }
        }
        if (selection.active) {
            val picked = library.works.flatMap { it.items }.filter { it.id in selection }
            BvSelectionBar(page.actions.actionsFor(picked, afterClick = selection::exit))
        } else {
            volumes.default(defaultVolume)?.let { volume ->
                OfflineSpaceBar(
                    library = library,
                    volume = volume,
                    showName = volumes.size > 1,
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .navigationBarsPadding(),
                )
            }
        }
    }
}

@Composable
internal fun PaneHeader(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvIconButton(
            icon = painterResource(R.drawable.ic_arrow_back_24),
            contentDescription = stringResource(R.string.ds_back),
            onClick = onBack,
        )
        Text(
            title,
            style = BvType.PaneTitle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp),
        )
        actions()
    }
}

@Composable
private fun SectionTitle(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = BvType.Section, color = MaterialTheme.colorScheme.onSurface)
        trailing?.invoke()
    }
}

private fun LazyListScope.pendingRows(
    page: LibraryPage,
    library: OfflineLibrary,
    live: Map<Long, OfflineLive>,
    pending: List<OfflineItem>,
    limit: Int,
    onShowAll: () -> Unit,
) {
    item(key = "pending") {
        val active = pending.any { it.canPause }
        val resumable = pending.any { it.canResume }
        SectionTitle(stringResource(R.string.offline_section_active)) {
            if (active || resumable) {
                BvButton(
                    text = stringResource(if (active) R.string.offline_pause_all else R.string.offline_resume_all),
                    onClick = { if (active) page.actions.pause(pending) else page.actions.resume(pending) },
                    style = BvButtonStyle.Tonal,
                    height = 32.dp,
                    horizontalPadding = 14.dp,
                    textStyle = BvType.Label,
                )
            }
        }
    }
    items(pending.take(limit), key = { it.id }) { item ->
        PendingRow(page, item, pendingTitle(item, library.groupOf(item)), live[item.id])
    }
    if (limit < pending.size) {
        item(key = "pending-more") {
            BvButton(
                text = stringResource(R.string.offline_pending_more, pending.size - limit),
                onClick = onShowAll,
                style = BvButtonStyle.Tonal,
                height = 36.dp,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
            )
        }
    }
}

@Composable
private fun PendingRow(page: LibraryPage, item: OfflineItem, title: String, live: OfflineLive?) {
    val context = LocalContext.current
    val selection = page.selection
    val meta = context.offlineStateText(item, live)
    val failed = item.state == OfflineState.Failed
    val menu = { page.openMenu(item, title, meta) }
    OfflineRow(
        title = title,
        meta = meta,
        error = failed,
        progress = item.progressOf(live),
        marked = if (selection.active) item.id in selection else null,
        onClick = { if (selection.active) selection.toggle(item.id) else menu() },
        onLongClick = { if (!selection.active) menu() },
        trailing = if (selection.active) null else {
            { PendingButton(page.actions, item) }
        },
    ) { OfflineItemImage(item, page.vm.storage, Modifier.fillMaxSize()) }
}

/** 暂停、继续、重试；重试也没用的给删除 */
@Composable
private fun PendingButton(actions: OfflineActions, item: OfflineItem) {
    val list = listOf(item)
    when {
        item.canPause -> BvIconButton(
            icon = painterResource(R.drawable.ic_pause_24),
            contentDescription = stringResource(R.string.offline_pause),
            style = BvIconButtonStyle.Tonal,
            onClick = { actions.pause(list) },
        )

        item.canResume -> BvIconButton(
            icon = painterResource(if (item.state == OfflineState.Failed) R.drawable.ic_refresh_24 else R.drawable.ic_play_arrow_24),
            contentDescription = stringResource(if (item.state == OfflineState.Failed) R.string.ds_retry else R.string.offline_resume),
            style = BvIconButtonStyle.Tonal,
            onClick = { actions.resume(list) },
        )

        else -> BvIconButton(
            icon = painterResource(R.drawable.ic_delete_24),
            contentDescription = stringResource(R.string.ds_delete),
            style = BvIconButtonStyle.Tonal,
            onClick = { actions.removing = list },
        )
    }
}

@Composable
private fun WorkRow(
    page: LibraryPage,
    work: OfflineWork,
    items: List<OfflineItem>,
    live: Map<Long, OfflineLive>,
    split: Boolean,
    highlighted: Boolean,
    onOpen: (OfflineWork) -> Unit,
) {
    val context = LocalContext.current
    val selection = page.selection
    val meta = context.offlineWorkText(work, live)
    val single = work.single?.takeIf { it.completed }
    OfflineRow(
        title = work.group.title,
        meta = meta,
        coverWidth = if (split) 92.dp else 112.dp,
        highlighted = highlighted,
        marked = if (selection.active) items.isNotEmpty() && items.all { it.id in selection } else null,
        onClick = {
            when {
                selection.active -> selection.toggleItems(items)
                !split && single != null -> page.onPlay(single)
                else -> onOpen(work)
            }
        },
        onLongClick = { if (!selection.active) page.openMenu(work, items, meta) },
        trailing = when {
            selection.active || split -> null
            single != null -> {
                {
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_play_arrow_24),
                        contentDescription = stringResource(R.string.offline_play),
                        style = BvIconButtonStyle.Tonal,
                        onClick = { page.onPlay(single) },
                    )
                }
            }

            else -> {
                {
                    Icon(
                        painterResource(R.drawable.ic_chevron_right_24),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    ) { OfflineWorkImage(work, page.vm.storage, Modifier.fillMaxSize()) }
}

@Composable
private fun LibraryEmpty(library: OfflineLibrary, query: String, tab: LibraryTab) {
    PageMessage(
        message = stringResource(
            when {
                query.isNotBlank() -> R.string.offline_empty_search
                library.totalCount == 0 -> R.string.offline_empty
                tab == LibraryTab.Active -> R.string.offline_empty_active
                else -> R.string.offline_empty_done
            }
        )
    )
}

// ---------- 电视 ----------

@Composable
private fun TvLibrary(
    page: LibraryPage,
    library: OfflineLibrary?,
    live: Map<Long, OfflineLive>,
    onOpen: (OfflineWork) -> Unit,
) {
    val vm = page.vm
    val selection = page.selection
    val context = LocalContext.current
    var active by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    // 从播放页、分组页回来时，焦点回到刚才那张卡
    var lastKey by rememberSaveable { mutableStateOf<String?>(null) }
    val query by vm.query.collectAsStateWithLifecycle()
    val volumes by vm.volumes.collectAsStateWithLifecycle()
    val defaultVolume by vm.defaultVolume.collectAsStateWithLifecycle()
    val cardFocus = remember { FocusRequester() }
    val tabFocus = remember { FocusRequester() }
    BackHandler(searching && !selection.active) {
        searching = false
        vm.query.value = ""
    }

    val works = library?.works.orEmpty().filter { it.completed.isNotEmpty() }
    val pending = library?.pending.orEmpty()
    val keys = if (active) pending.map { it.id.toString() } else works.map { it.group.id }
    val focusKey = lastKey?.takeIf { it in keys } ?: keys.firstOrNull()

    // 进页面、删掉几张、退出多选之后，焦点要有着落；还在页面里时不抢
    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(library != null, keys.size, selection.active) {
        withFrameNanos { }
        if (library == null || hasFocus || searching || selection.active) return@LaunchedEffect
        if (keys.isEmpty() || !cardFocus.tryRequestFocus()) tabFocus.tryRequestFocus()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .onFocusChanged { hasFocus = it.hasFocus }
    ) {
        Column(Modifier.fillMaxSize()) {
            if (selection.active) {
                BvSelectionHeader(
                    selection,
                    all = if (active) pending.map { it.id } else works.flatMap { it.completed }.map { it.id },
                    modifier = Modifier.padding(start = 48.dp, end = 48.dp, top = 23.dp),
                )
            } else {
                SubPageTvTitle(stringResource(R.string.offline_title)) {
                    if (library != null) {
                        BvChip(
                            stringResource(R.string.offline_tab_done, library.completedCount),
                            selected = !active,
                            onClick = { active = false },
                            modifier = Modifier.focusRequester(tabFocus),
                        )
                        BvChip(
                            stringResource(R.string.offline_tab_active, library.totalCount - library.completedCount),
                            selected = active,
                            onClick = { active = true },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_search_24),
                        contentDescription = stringResource(R.string.offline_search),
                        style = BvIconButtonStyle.Tonal,
                        onClick = { searching = true },
                    )
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_more_horiz_24),
                        contentDescription = stringResource(R.string.offline_more),
                        style = BvIconButtonStyle.Tonal,
                        onClick = page.onMore,
                    )
                }
            }
            if (searching) {
                BvSearchField(
                    value = query,
                    placeholder = stringResource(R.string.offline_search_hint),
                    onValueChange = { vm.query.value = it },
                    autoFocus = true,
                    modifier = Modifier
                        .fillMaxWidth(.5f)
                        .padding(start = 48.dp, top = 14.dp),
                )
            }
            if (library == null) {
                FullPageLoading(Modifier.weight(1f))
                return@Column
            }
            volumes.default(defaultVolume)?.let { volume ->
                Row(
                    Modifier.padding(start = 48.dp, end = 48.dp, top = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    listOf(
                        stringResource(R.string.offline_volume_line, volume.label(), volume.stateText()),
                        stringResource(R.string.offline_space_used, offlineSizeText(library.bytesByVolume[volume.id] ?: 0L)),
                    ).forEach {
                        Text(it, style = BvType.Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (keys.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LibraryEmpty(library, query, if (active) LibraryTab.Active else LibraryTab.Done)
                }
            } else {
                TvLibraryGrid {
                    if (active) {
                        items(pending, key = { it.id }) { item ->
                            val title = pendingTitle(item, library.groupOf(item))
                            val meta = context.offlineStateText(item, live[item.id])
                            OfflineItemCard(
                                item = item,
                                live = live[item.id],
                                storage = vm.storage,
                                title = title,
                                marked = if (selection.active) item.id in selection else null,
                                onClick = {
                                    lastKey = item.id.toString()
                                    when {
                                        selection.active -> selection.toggle(item.id)
                                        item.canPause -> page.actions.pause(listOf(item))
                                        item.canResume -> page.actions.resume(listOf(item))
                                        else -> page.openMenu(item, title, meta)
                                    }
                                },
                                onLongClick = {
                                    lastKey = item.id.toString()
                                    if (!selection.active) page.openMenu(item, title, meta)
                                },
                                modifier = if (item.id.toString() == focusKey) Modifier.focusRequester(cardFocus) else Modifier,
                            )
                        }
                    } else {
                        items(works, key = { it.group.id }) { work ->
                            val meta = context.offlineWorkText(work, live, withSize = false)
                            OfflineCard(
                                title = work.group.title,
                                meta = meta,
                                badge = null,
                                progress = work.watched,
                                marked = if (selection.active) work.completed.all { it.id in selection } else null,
                                onClick = {
                                    lastKey = work.group.id
                                    val single = work.single
                                    when {
                                        selection.active -> selection.toggleItems(work.completed)
                                        single != null -> page.onPlay(single)
                                        else -> onOpen(work)
                                    }
                                },
                                onLongClick = {
                                    lastKey = work.group.id
                                    if (!selection.active) page.openMenu(work, work.completed, meta)
                                },
                                modifier = if (work.group.id == focusKey) Modifier.focusRequester(cardFocus) else Modifier,
                            ) { OfflineWorkImage(work, vm.storage, Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
            if (selection.active) {
                val picked = library.works.flatMap { it.items }.filter { it.id in selection }
                BvSelectionBar(page.actions.actionsFor(picked, afterClick = selection::exit))
            }
        }
        if (!selection.active && keys.isNotEmpty()) {
            BvTvHints(
                stringResource(if (active) R.string.offline_hint_toggle else R.string.offline_hint_play),
                stringResource(R.string.offline_hint_menu),
            )
        }
    }
}

/** 看到几成：单个视频按时长，作品按看到第几集 */
private val OfflineWork.watched: Float?
    get() = single?.watchedProgress ?: lastPlayed?.takeIf { completed.size > 1 }
        ?.let { (completed.indexOf(it) + 1f) / completed.size }

@Composable
private fun ColumnScope.TvLibraryGrid(content: LazyGridScope.() -> Unit) {
    TvColumnPivot {
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .focusGroup(),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 18.dp, bottom = 60.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            content = content,
        )
    }
}
