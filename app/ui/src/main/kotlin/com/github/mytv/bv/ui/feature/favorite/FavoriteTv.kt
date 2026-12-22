package com.github.mytv.bv.ui.feature.favorite

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvSelectionBar
import com.github.mytv.bv.ui.designsystem.component.BvSelectionHeader
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.LibrarySearchField
import com.github.mytv.bv.ui.feature.library.MediaCard
import com.github.mytv.bv.ui.feature.library.PageFooter
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.feature.library.TvListFocus
import com.github.mytv.bv.ui.feature.library.rememberTvListFocus
import com.github.mytv.bv.ui.feature.timeline.SubPageTvTitle
import com.github.mytv.bv.viewmodel.user.FavTab
import dev.aaa1115910.biliapi.entity.favorite.FavFolder

/** 正在搜哪里 */
private enum class TvSearch { None, Folder, Everywhere }

/** 电视：上面是分类，左边收藏夹、右边三列内容；其他几类占满整页。长按确认键打开菜单。 */
@Composable
internal fun FavoriteTv(actions: FavoriteActions, tab: FavTab, tabs: List<FavTab>) {
    val vm = actions.vm
    val selection = actions.selection
    val foreign = vm.foreignFolder()
    var search by rememberSaveable {
        mutableStateOf(if (vm.everywhere) TvSearch.Everywhere else if (vm.keyword.isNotEmpty()) TvSearch.Folder else TvSearch.None)
    }
    val closeSearch: () -> Unit = {
        if (vm.everywhere) actions.closeFolder() else vm.search("")
        search = TvSearch.None
    }
    OpenFirstFolder(vm, tab)
    BackHandler(foreign != null && !selection.active) { actions.closeFolder() }
    BackHandler(search != TvSearch.None && !selection.active, closeSearch)

    // 正在显示的是收藏夹内容还是别的几类，焦点跟着换
    val resources = tab == FavTab.Folders || foreign != null || vm.everywhere
    val pages = (if (resources) vm.resources else vm.pagesOf(tab)) ?: vm.resources
    val keys: List<Any> = if (resources) vm.resources.items.map { it.key } else tabKeys(actions, tab)
    val focus = rememberTvListFocus(
        keys = keys,
        ready = pages.loaded || pages.error != null || vm.foldersError != null,
        busy = search != TvSearch.None || selection.active,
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
                    all = vm.resources.items.map { it.key },
                    modifier = Modifier.padding(start = 48.dp, end = 48.dp, top = 23.dp),
                )
            } else {
                SubPageTvTitle(foreign?.title ?: stringResource(R.string.favorite2_title)) {
                    Row(
                        Modifier
                            .weight(1f)
                            .focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        tabs.forEachIndexed { index, item ->
                            BvChip(
                                stringResource(item.label),
                                selected = tab == item && foreign == null,
                                onClick = {
                                    search = TvSearch.None
                                    actions.selectTab(item)
                                },
                                modifier = if (index == 0) Modifier.focusRequester(focus.top) else Modifier,
                            )
                        }
                    }
                    BvIconButton(
                        icon = painterResource(if (search == TvSearch.Everywhere) R.drawable.ic_close_24 else R.drawable.ic_search_24),
                        contentDescription = stringResource(
                            if (search == TvSearch.Everywhere) R.string.library_close_search else R.string.favorite2_search_all
                        ),
                        style = BvIconButtonStyle.Tonal,
                        onClick = { if (search == TvSearch.Everywhere) closeSearch() else search = TvSearch.Everywhere },
                    )
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_create_new_folder_24),
                        contentDescription = stringResource(R.string.favorite2_new),
                        style = BvIconButtonStyle.Tonal,
                        onClick = { actions.sheet = FavSheet.NewFolder },
                    )
                }
            }
            if (search == TvSearch.Everywhere) {
                LibrarySearchField(
                    value = if (vm.everywhere) vm.keyword else "",
                    placeholder = stringResource(R.string.favorite2_search_all),
                    onSearch = actions::searchAll,
                    autoFocus = !vm.everywhere,
                    modifier = Modifier
                        .fillMaxWidth(.5f)
                        .padding(start = 48.dp, top = 14.dp),
                )
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    vm.everywhere -> TvResources(actions, focus, columns = 4, start = 48.dp)
                    foreign != null -> TvFolder(actions, foreign, focus, search, onSearch = { search = it }, columns = 4, start = 48.dp)
                    tab != FavTab.Folders -> TabContent(tab, actions, grid = true, focus = focus)
                    else -> FolderListState(vm) {
                        Row(Modifier.fillMaxSize()) {
                            TvFolders(actions)
                            val folder = vm.current
                            if (folder != null) {
                                TvFolder(actions, folder, focus, search, onSearch = { search = it }, columns = 3, start = 24.dp)
                            }
                        }
                    }
                }
            }
            if (selection.active) BvSelectionBar(favoriteSelectionActions(actions))
        }
        if (!selection.active && keys.isNotEmpty()) {
            BvTvHints(stringResource(if (resources) R.string.favorite2_hint_items else R.string.library_hint_menu))
        }
    }
}

/** 几类内容的键，和卡片上用的一致 */
private fun tabKeys(actions: FavoriteActions, tab: FavTab): List<Any> {
    val vm = actions.vm
    return when (tab) {
        FavTab.Folders -> emptyList()
        FavTab.Bangumi -> vm.bangumi.items.map { it.seasonId }
        FavTab.Cinema -> vm.cinema.items.map { it.seasonId }
        FavTab.Articles -> vm.articles.items.map { it.opusId }
        FavTab.Notes -> vm.notes.items.map { it.id }
        FavTab.Topics -> vm.topics.items.map { it.id }
        FavTab.Subscriptions -> vm.subscriptions.items.map { it.key }
    }
}

/** 左边一竖排收藏夹 */
@Composable
private fun TvFolders(actions: FavoriteActions) {
    val vm = actions.vm
    TvColumnPivot {
        LazyColumn(
            Modifier
                .width(262.dp)
                .fillMaxHeight()
                .focusGroup(),
            contentPadding = PaddingValues(start = 48.dp, top = 18.dp, bottom = 60.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(vm.folders, key = { it.id }) { folder ->
                FolderRow(
                    folder,
                    actions,
                    selected = vm.current?.id == folder.id,
                    coverWidth = 56.dp,
                    menu = false,
                )
            }
        }
    }
}

/** 一个收藏夹：排序、在这里搜、内容 */
@Composable
private fun TvFolder(
    actions: FavoriteActions,
    folder: FavFolder,
    focus: TvListFocus,
    search: TvSearch,
    onSearch: (TvSearch) -> Unit,
    columns: Int,
    start: Dp,
) {
    val vm = actions.vm
    val searching = search == TvSearch.Folder
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = start, end = 48.dp, top = 18.dp)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FolderChips(actions)
            BvChip(
                stringResource(if (searching) R.string.library_close_search else R.string.favorite2_search_here),
                selected = searching,
                icon = painterResource(if (searching) R.drawable.ic_close_24 else R.drawable.ic_search_24),
                onClick = {
                    if (searching) vm.search("")
                    onSearch(if (searching) TvSearch.None else TvSearch.Folder)
                },
            )
            BvIconButton(
                icon = painterResource(R.drawable.ic_more_horiz_24),
                contentDescription = stringResource(R.string.common_more),
                style = BvIconButtonStyle.Tonal,
                size = 36.dp,
                onClick = { actions.sheet = FavSheet.FolderMenu(folder) },
            )
        }
        if (searching) {
            LibrarySearchField(
                value = vm.keyword,
                placeholder = stringResource(R.string.favorite2_search_folder),
                onSearch = vm::search,
                autoFocus = vm.keyword.isEmpty(),
                modifier = Modifier
                    .fillMaxWidth(.7f)
                    .padding(start = start, top = 12.dp),
            )
        }
        if (folder.intro.isNotBlank()) {
            Text(
                folder.intro,
                style = BvType.Label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = start, end = 48.dp, top = 10.dp),
            )
        }
        SkippedNote(vm, Modifier.padding(start = start, top = 10.dp))
        TvResources(actions, focus, columns, start, Modifier.weight(1f))
    }
}

@Composable
private fun TvResources(
    actions: FavoriteActions,
    focus: TvListFocus,
    columns: Int,
    start: Dp,
    modifier: Modifier = Modifier,
) {
    val vm = actions.vm
    val context = LocalContext.current
    val list = vm.resources
    val selection = actions.selection
    PagedBody(list, resourceEmptyText(vm), modifier) {
        TvColumnPivot {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier
                    .fillMaxSize()
                    .focusGroup(),
                contentPadding = PaddingValues(start = start, end = 48.dp, top = 18.dp, bottom = 60.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                items(list.items, key = { it.key }) { item ->
                    val ui = remember(item) { context.favoriteUi(item) }
                    MediaCard(
                        ui,
                        onClick = {
                            focus.opened(item.key)
                            if (selection.active) selection.toggle(item.key) else actions.open(item)
                        },
                        onLongClick = {
                            focus.opened(item.key)
                            if (!selection.active) actions.sheet = FavSheet.ItemMenu(item)
                        },
                        marked = if (selection.active) item.key in selection else null,
                        modifier = focus.on(item.key),
                    )
                }
                item(key = "footer", span = { GridItemSpan(maxLineSpan) }) { PageFooter(list) }
            }
        }
    }
}
