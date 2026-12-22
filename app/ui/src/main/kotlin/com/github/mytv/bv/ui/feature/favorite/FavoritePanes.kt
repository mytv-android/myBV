package com.github.mytv.bv.ui.feature.favorite

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvSelectionBar
import com.github.mytv.bv.ui.designsystem.component.BvSelectionHeader
import com.github.mytv.bv.ui.designsystem.component.PosterCard
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.LibrarySearchField
import com.github.mytv.bv.ui.feature.library.MediaCard
import com.github.mytv.bv.ui.feature.library.MediaGroup
import com.github.mytv.bv.ui.feature.library.MediaList
import com.github.mytv.bv.ui.feature.library.MediaRow
import com.github.mytv.bv.ui.feature.library.MediaUi
import com.github.mytv.bv.ui.feature.library.PageFooter
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.feature.library.TvListFocus
import com.github.mytv.bv.ui.feature.library.countText
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.resizedImageUrl
import com.github.mytv.bv.viewmodel.user.FavTab
import com.github.mytv.bv.viewmodel.user.FavoriteLibraryViewModel
import com.github.mytv.bv.viewmodel.user.PagedList
import dev.aaa1115910.biliapi.entity.favorite.FavFolder
import dev.aaa1115910.biliapi.entity.favorite.FavOrder

// ---------- 一个收藏夹 ----------

/**
 * 收藏夹里的内容：排序、夹内搜索、多选。
 *
 * @param onBack 单栏、或者看别人的收藏夹时才有
 * @param split 放在右栏
 */
@Composable
internal fun FolderPane(
    actions: FavoriteActions,
    folder: FavFolder,
    onBack: (() -> Unit)?,
    split: Boolean,
    grid: Boolean,
) = key(folder.id) {
    val vm = actions.vm
    val selection = actions.selection
    val context = LocalContext.current
    var searching by rememberSaveable { mutableStateOf(vm.keyword.isNotEmpty()) }
    val toggleSearch: () -> Unit = {
        if (searching) vm.search("")
        searching = !searching
    }
    if (onBack != null) BackHandler(!selection.active) { if (searching) toggleSearch() else onBack() }

    Column(
        Modifier
            .fillMaxSize()
            .background(if (split) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
    ) {
        if (selection.active) {
            BvSelectionHeader(
                selection,
                all = vm.resources.items.map { it.key },
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = if (onBack == null) 28.dp else 8.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_arrow_back_24),
                        contentDescription = stringResource(R.string.ds_back),
                        onClick = onBack,
                    )
                }
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = if (onBack == null) 0.dp else 4.dp)
                ) {
                    Text(
                        folder.title,
                        style = BvType.PanelTitle,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        context.folderSubtitle(folder),
                        style = BvType.Label,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BvIconButton(
                    icon = painterResource(if (searching) R.drawable.ic_close_24 else R.drawable.ic_search_24),
                    contentDescription = stringResource(if (searching) R.string.library_close_search else R.string.library_search),
                    onClick = toggleSearch,
                )
                BvIconButton(
                    icon = painterResource(R.drawable.ic_more_vert_24),
                    contentDescription = stringResource(R.string.common_more),
                    onClick = { actions.sheet = FavSheet.FolderMenu(folder) },
                )
            }
        }
        if (searching) {
            LibrarySearchField(
                value = vm.keyword,
                placeholder = stringResource(R.string.favorite2_search_folder),
                onSearch = vm::search,
                autoFocus = vm.keyword.isEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (split) 20.dp else 16.dp, vertical = 4.dp),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = if (split) 20.dp else 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { FolderChips(actions) }
        if (folder.intro.isNotBlank()) {
            Text(
                folder.intro,
                style = BvType.Label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = if (split) 28.dp else 16.dp, vertical = 2.dp),
            )
        }
        SkippedNote(vm, Modifier.padding(horizontal = if (split) 28.dp else 16.dp, vertical = 2.dp))
        ResourceList(actions, grid, Modifier.weight(1f))
        if (selection.active) BvSelectionBar(favoriteSelectionActions(actions))
    }
}

/** 三种排序和播放全部 */
@Composable
internal fun FolderChips(actions: FavoriteActions) {
    val vm = actions.vm
    FavOrder.entries.forEach { order ->
        BvChip(stringResource(order.label), selected = vm.order == order, onClick = { vm.sortBy(order) })
    }
    BvChip(
        stringResource(R.string.library_play_all),
        selected = false,
        icon = painterResource(R.drawable.ic_play_arrow_24),
        onClick = { actions.play(null) },
    )
}

/** 认不出类型的没有显示，说一声，免得数量对不上 */
@Composable
internal fun SkippedNote(vm: FavoriteLibraryViewModel, modifier: Modifier = Modifier) {
    if (vm.skipped <= 0) return
    Text(
        stringResource(R.string.favorite2_skipped, vm.skipped),
        style = BvType.Label,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
internal fun resourceEmptyText(vm: FavoriteLibraryViewModel): String = stringResource(
    if (vm.keyword.isNotEmpty()) R.string.library_no_match else R.string.favorite2_empty_folder
)

/** 收藏夹里的内容，或者搜全部收藏夹的结果 */
@Composable
internal fun ResourceList(actions: FavoriteActions, grid: Boolean, modifier: Modifier = Modifier) {
    val vm = actions.vm
    val context = LocalContext.current
    val selection = actions.selection
    val list = vm.resources
    PagedBody(list, resourceEmptyText(vm), modifier) {
        MediaList(listOf(MediaGroup(null, list.items)), list, keyOf = { it.key }, grid = grid) { item ->
            val ui = remember(item) { context.favoriteUi(item) }
            val marked = if (selection.active) item.key in selection else null
            val click: () -> Unit = { if (selection.active) selection.toggle(item.key) else actions.open(item) }
            val longClick: () -> Unit = { if (!selection.active) actions.sheet = FavSheet.ItemMenu(item) }
            if (grid) MediaCard(ui, onClick = click, onLongClick = longClick, marked = marked)
            else MediaRow(ui, onClick = click, onLongClick = longClick, marked = marked)
        }
    }
}

/** 搜全部收藏夹的结果，放在右栏 */
@Composable
internal fun SearchPane(actions: FavoriteActions, grid: Boolean) {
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
                all = actions.vm.resources.items.map { it.key },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        } else {
            PaneTitle(stringResource(R.string.favorite2_search_result))
        }
        ResourceList(actions, grid, Modifier.weight(1f))
        if (selection.active) BvSelectionBar(favoriteSelectionActions(actions))
    }
}

@Composable
internal fun PaneTitle(text: String) {
    Text(
        text,
        style = BvType.PaneTitle,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 28.dp, end = 20.dp, top = 14.dp, bottom = 10.dp),
    )
}

// ---------- 追番、追剧、专栏、笔记、话题、订阅 ----------

/** 这几类里的一条 */
@Immutable
internal class FavEntry(val key: Any, val ui: MediaUi, val onOpen: () -> Unit, val onMenu: () -> Unit)

internal val FavTab.isPoster: Boolean get() = this == FavTab.Bangumi || this == FavTab.Cinema

@Composable
private fun favEntries(tab: FavTab, actions: FavoriteActions): List<FavEntry> {
    val vm = actions.vm
    val context = LocalContext.current
    return when (tab) {
        FavTab.Folders -> emptyList()
        FavTab.Bangumi, FavTab.Cinema -> {
            val items = (if (tab == FavTab.Cinema) vm.cinema else vm.bangumi).items
            remember(items) {
                items.map {
                    FavEntry(
                        key = it.seasonId,
                        ui = MediaUi(it.title, "", it.cover),
                        onOpen = { actions.openSeason(it.seasonId) },
                        onMenu = { actions.sheet = FavSheet.SeasonMenu(tab, it) },
                    )
                }
            }
        }

        FavTab.Articles -> {
            val items = vm.articles.items
            remember(items) {
                items.map {
                    FavEntry(
                        key = it.opusId,
                        ui = MediaUi(it.content, listOfTexts(it.author, it.time), it.cover, icon = tab.icon),
                        onOpen = { actions.openArticle(it) },
                        onMenu = { actions.sheet = FavSheet.ArticleMenu(it) },
                    )
                }
            }
        }

        FavTab.Notes -> {
            val items = vm.notes.items
            remember(items) {
                items.map {
                    FavEntry(
                        key = it.id,
                        ui = MediaUi(it.title.ifBlank { it.summary }, listOfTexts(it.summary, it.time), it.cover, icon = tab.icon),
                        onOpen = { actions.openNote(it) },
                        onMenu = { actions.sheet = FavSheet.NoteMenu(it) },
                    )
                }
            }
        }

        FavTab.Topics -> {
            val items = vm.topics.items
            remember(items) {
                items.map {
                    FavEntry(
                        key = it.id,
                        ui = MediaUi(
                            title = it.name,
                            meta = context.getString(
                                R.string.favorite2_topic_meta,
                                context.countText(it.views),
                                context.countText(it.discussions),
                            ),
                            cover = "",
                            icon = tab.icon,
                        ),
                        onOpen = { actions.openTopic(it) },
                        onMenu = { actions.sheet = FavSheet.TopicMenu(it) },
                    )
                }
            }
        }

        FavTab.Subscriptions -> {
            val items = vm.subscriptions.items
            remember(items) {
                items.map {
                    val kind = context.getString(
                        if (it.isSeason) R.string.favorite2_sub_season else R.string.favorite2_sub_folder,
                        it.count,
                    )
                    FavEntry(
                        key = it.key,
                        ui = MediaUi(
                            title = it.title,
                            meta = if (it.invalid) context.getString(R.string.library_invalid) else listOfTexts(kind, it.owner),
                            cover = it.cover,
                            invalid = it.invalid,
                            icon = tab.icon,
                        ),
                        onOpen = { actions.openSubscription(it) },
                        onMenu = { actions.sheet = FavSheet.SubscriptionMenu(it) },
                    )
                }
            }
        }
    }
}

private fun listOfTexts(vararg texts: String) = texts.filter { it.isNotBlank() }.joinToString(" · ")

/** @param tv 电视：四列卡片、六列海报，焦点由 [focus] 管 */
@Composable
internal fun TabContent(
    tab: FavTab,
    actions: FavoriteActions,
    grid: Boolean,
    modifier: Modifier = Modifier,
    focus: TvListFocus? = null,
) {
    val vm = actions.vm
    val pages: PagedList<*, *> = vm.pagesOf(tab) ?: return
    LaunchedEffect(pages, pages.loaded, pages.loading) { pages.ensure() }
    val entries = favEntries(tab, actions)
    Column(modifier.fillMaxSize()) {
        if (tab == FavTab.Notes) {
            val side = if (focus != null) 48.dp else 16.dp
            Row(
                Modifier
                    .padding(horizontal = side, vertical = 8.dp)
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BvChip(
                    stringResource(R.string.favorite2_note_private),
                    selected = !vm.publicNotes,
                    onClick = { vm.showPublicNotes(false) },
                )
                BvChip(
                    stringResource(R.string.favorite2_note_public),
                    selected = vm.publicNotes,
                    onClick = { vm.showPublicNotes(true) },
                )
            }
        }
        PagedBody(pages, stringResource(R.string.favorite2_empty), Modifier.weight(1f)) {
            when {
                focus != null -> EntryGrid(tab, entries, pages, focus)
                tab.isPoster -> EntryGrid(tab, entries, pages, focus = null)
                else -> MediaList(
                    groups = listOf(MediaGroup(null, entries)),
                    pages = pages,
                    keyOf = { it.key },
                    // 话题没有封面，排成网格都是空格子
                    grid = grid && tab != FavTab.Topics,
                ) { entry ->
                    if (grid && tab != FavTab.Topics) MediaCard(entry.ui, onClick = entry.onOpen, onLongClick = entry.onMenu)
                    else MediaRow(entry.ui, onClick = entry.onOpen, onLongClick = entry.onMenu, coverWidth = 96.dp)
                }
            }
        }
    }
}

/** 海报网格；电视上几类都用它 */
@Composable
private fun EntryGrid(tab: FavTab, entries: List<FavEntry>, pages: PagedList<*, *>, focus: TvListFocus?) {
    val tv = LocalDeviceProfile.current.isTv
    TvColumnPivot {
        LazyVerticalGrid(
            columns = when {
                tv -> GridCells.Fixed(if (tab.isPoster) 6 else 4)
                else -> GridCells.Adaptive(104.dp)
            },
            modifier = Modifier
                .fillMaxSize()
                .focusGroup(),
            contentPadding = if (tv) PaddingValues(start = 48.dp, end = 48.dp, top = 18.dp, bottom = 60.dp)
            else PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (tv) 22.dp else 16.dp),
        ) {
            items(entries, key = { "item-${it.key}" }) { entry ->
                val modifier = focus?.on(entry.key) ?: Modifier
                val open: () -> Unit = {
                    focus?.opened(entry.key)
                    entry.onOpen()
                }
                val menu: () -> Unit = {
                    focus?.opened(entry.key)
                    entry.onMenu()
                }
                if (tab.isPoster) {
                    PosterCard(
                        title = entry.ui.title,
                        cover = entry.ui.cover.resizedImageUrl(ImageSize.SeasonCoverThumbnail),
                        onClick = open,
                        onLongClick = menu,
                        modifier = modifier,
                    )
                } else {
                    MediaCard(entry.ui, onClick = open, onLongClick = menu, modifier = modifier)
                }
            }
            item(key = "footer", span = { GridItemSpan(maxLineSpan) }) { PageFooter(pages) }
        }
    }
}
