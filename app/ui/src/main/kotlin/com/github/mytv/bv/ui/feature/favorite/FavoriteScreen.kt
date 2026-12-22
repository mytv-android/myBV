package com.github.mytv.bv.ui.feature.favorite

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvSelectionBar
import com.github.mytv.bv.ui.designsystem.component.BvSelectionHeader
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.feature.comment.LocalLinkNavigator
import com.github.mytv.bv.ui.feature.library.LibraryLogin
import com.github.mytv.bv.ui.feature.library.LibrarySearchField
import com.github.mytv.bv.ui.feature.library.MediaRow
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.viewmodel.user.FavTab
import com.github.mytv.bv.viewmodel.user.FavoriteLibraryViewModel
import dev.aaa1115910.biliapi.entity.favorite.FavFolder
import org.koin.androidx.compose.koinViewModel

/**
 * 收藏。手机：分类标签 + 收藏夹列表，点开进收藏夹；平板、折叠屏展开、双面屏：左边收藏夹和
 * 其他几类，右边内容；电视见 [FavoriteTv]。
 */
@Composable
fun FavoriteScreen(nav: NavController) {
    val vm: FavoriteLibraryViewModel = koinViewModel()
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose { }
    }
    if (!vm.loggedIn) {
        LibraryLogin(stringResource(R.string.favorite2_title), nav)
        return
    }
    CompositionLocalProvider(LocalLinkNavigator provides nav) {
        val actions = rememberFavoriteActions(vm, nav)
        val back: () -> Unit = { nav.popBackStack() }
        val tabs = favoriteTabs()
        val tab = vm.tab.takeIf { it in tabs } ?: FavTab.Folders
        LaunchedEffect(vm.resources.items) { actions.selection.retain(vm.resources.items.map { it.key }) }

        if (LocalDeviceProfile.current.isTv) {
            FavoriteTv(actions, tab, tabs)
        } else when (val layout = rememberBvPaneLayout(tabletFirst = 400.dp)) {
            BvPaneLayout.Single -> {
                val folder = vm.current
                if (folder != null && !vm.everywhere) {
                    FolderPane(actions, folder, onBack = actions::closeFolder, split = false, grid = false)
                } else {
                    FavoriteHome(actions, tab, tabs, back)
                }
            }

            is BvPaneLayout.Split -> {
                OpenFirstFolder(vm, tab)
                BvTwoPane(
                    layout,
                    Modifier.background(MaterialTheme.colorScheme.surface),
                    first = { FolderListPane(actions, tab, tabs, back) },
                    second = { ContentPane(actions, tab, grid = !layout.fold) },
                )
            }
        }
        FavoriteDialogs(actions)
    }
}

/** 两栏时右边不能空着：没打开收藏夹就打开第一个 */
@Composable
internal fun OpenFirstFolder(vm: FavoriteLibraryViewModel, tab: FavTab) {
    val first = vm.folders.firstOrNull()
    LaunchedEffect(first?.id, vm.current == null, tab) {
        if (tab == FavTab.Folders && vm.current == null && first != null) vm.open(first)
    }
}

/** 正在看的别人的收藏夹（从「订阅」点进来的） */
internal fun FavoriteLibraryViewModel.foreignFolder(): FavFolder? = current?.takeIf { !everywhere && !isMine(it) }

// ---------- 收藏夹列表 ----------

/** 收藏夹列表的加载和失败状态 */
@Composable
internal fun FolderListState(vm: FavoriteLibraryViewModel, content: @Composable () -> Unit) {
    val error = vm.foldersError
    when {
        vm.folders.isNotEmpty() -> content()
        error != null -> PageMessage(error.userMessage(), onRetry = vm::loadFolders)
        !vm.foldersLoaded -> FullPageLoading()
        else -> PageMessage(stringResource(R.string.favorite2_no_folders), onRetry = vm::loadFolders)
    }
}

/** @param menu 行尾的更多按钮；电视按方向键够不到，用长按确认键 */
@Composable
internal fun FolderRow(
    folder: FavFolder,
    actions: FavoriteActions,
    selected: Boolean,
    coverWidth: Dp,
    modifier: Modifier = Modifier,
    menu: Boolean = true,
    onOpen: () -> Unit = { actions.openFolder(folder) },
) {
    val context = LocalContext.current
    val ui = remember(folder) { context.folderUi(folder) }
    val openMenu: () -> Unit = { actions.sheet = FavSheet.FolderMenu(folder) }
    MediaRow(
        ui,
        onClick = onOpen,
        onLongClick = openMenu,
        coverWidth = coverWidth,
        highlighted = selected,
        modifier = modifier,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (folder.isDefault) {
                    Icon(
                        painterResource(R.drawable.ic_push_pin_filled_24),
                        contentDescription = null,
                        tint = LocalContentColor.current.copy(alpha = .6f),
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (menu) {
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_more_vert_24),
                        contentDescription = stringResource(R.string.common_more),
                        onClick = openMenu,
                    )
                }
            }
        },
    )
}

/** 标题行：搜全部收藏夹、新建、排序 */
@Composable
private fun HomeHeader(actions: FavoriteActions, searching: Boolean, onSearch: () -> Unit, onBack: () -> Unit) {
    PaneHeader(stringResource(R.string.favorite2_title), onBack) {
        BvIconButton(
            icon = painterResource(if (searching) R.drawable.ic_close_24 else R.drawable.ic_search_24),
            contentDescription = stringResource(if (searching) R.string.library_close_search else R.string.favorite2_search_all),
            onClick = onSearch,
        )
        BvIconButton(
            icon = painterResource(R.drawable.ic_create_new_folder_24),
            contentDescription = stringResource(R.string.favorite2_new),
            onClick = { actions.sheet = FavSheet.NewFolder },
        )
        if (actions.vm.folders.size > 2) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_swap_vert_24),
                contentDescription = stringResource(R.string.favorite2_sort_folders),
                onClick = { actions.sheet = FavSheet.SortFolders },
            )
        }
    }
}

@Composable
private fun SearchAllField(actions: FavoriteActions) {
    val vm = actions.vm
    LibrarySearchField(
        value = if (vm.everywhere) vm.keyword else "",
        placeholder = stringResource(R.string.favorite2_search_all),
        onSearch = actions::searchAll,
        autoFocus = !vm.everywhere,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

/** 手机、折叠屏外屏的首页 */
@Composable
private fun FavoriteHome(actions: FavoriteActions, tab: FavTab, tabs: List<FavTab>, onBack: () -> Unit) {
    val vm = actions.vm
    val selection = actions.selection
    var searching by rememberSaveable { mutableStateOf(vm.everywhere) }
    val toggleSearch: () -> Unit = {
        if (searching && vm.everywhere) actions.closeFolder()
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
                all = vm.resources.items.map { it.key },
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        } else {
            HomeHeader(actions, searching, toggleSearch, onBack)
        }
        if (searching) SearchAllField(actions)
        if (vm.everywhere) {
            ResourceList(actions, grid = false, Modifier.weight(1f))
            if (selection.active) BvSelectionBar(favoriteSelectionActions(actions))
            return@Column
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tabs.forEach { BvChip(tabText(vm, it), selected = tab == it, onClick = { actions.selectTab(it) }) }
        }
        if (tab == FavTab.Folders) {
            FolderListState(vm) {
                LazyColumn(
                    Modifier
                        .fillMaxSize()
                        .focusGroup(),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = navigationBarHeight() + 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(vm.folders, key = { it.id }) { FolderRow(it, actions, selected = false, coverWidth = 124.dp) }
                }
            }
        } else {
            TabContent(tab, actions, grid = false, Modifier.weight(1f))
        }
    }
}

/** 「追番 12」；没读到数量时只写名字 */
@Composable
private fun tabText(vm: FavoriteLibraryViewModel, tab: FavTab): String {
    val name = stringResource(tab.label)
    val total = if (tab == FavTab.Folders) null else vm.total(tab)
    return if (total == null) name else stringResource(R.string.favorite2_tab_count, name, total.toString())
}

@Composable
private fun navigationBarHeight(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

// ---------- 平板、折叠屏展开、双面屏 ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FolderListPane(actions: FavoriteActions, tab: FavTab, tabs: List<FavTab>, onBack: () -> Unit) {
    val vm = actions.vm
    var searching by rememberSaveable { mutableStateOf(vm.everywhere) }
    val toggleSearch: () -> Unit = {
        if (searching && vm.everywhere) actions.closeFolder()
        searching = !searching
    }
    BackHandler(searching && !actions.selection.active, toggleSearch)
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        HomeHeader(actions, searching, toggleSearch, onBack)
        if (searching) SearchAllField(actions)
        val selected = vm.current?.id.takeIf { tab == FavTab.Folders && !vm.everywhere }
        Column(Modifier.weight(1f)) {
            FolderListState(vm) {
                LazyColumn(
                    Modifier
                        .fillMaxSize()
                        .focusGroup(),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(vm.folders, key = { it.id }) { folder ->
                        FolderRow(
                            folder,
                            actions,
                            selected = folder.id == selected,
                            coverWidth = 76.dp,
                            onOpen = {
                                if (tab != FavTab.Folders) actions.selectTab(FavTab.Folders)
                                actions.openFolder(folder)
                            },
                        )
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        FlowRow(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = navigationBarHeight() + 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tabs.filter { it != FavTab.Folders }.forEach { item ->
                BvChip(
                    tabText(vm, item),
                    selected = tab == item,
                    icon = painterResource(item.icon),
                    onClick = { actions.selectTab(item) },
                )
            }
        }
    }
}

@Composable
private fun ContentPane(actions: FavoriteActions, tab: FavTab, grid: Boolean) {
    val vm = actions.vm
    val folder = vm.current
    val foreign = vm.foreignFolder()
    when {
        vm.everywhere -> SearchPane(actions, grid)
        foreign != null -> FolderPane(actions, foreign, onBack = actions::closeFolder, split = true, grid = grid)
        tab != FavTab.Folders -> Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .statusBarsPadding()
        ) {
            PaneTitle(stringResource(tab.label))
            TabContent(tab, actions, grid, Modifier.weight(1f))
        }

        folder != null -> FolderPane(actions, folder, onBack = null, split = true, grid = grid)
        else -> PageMessage(stringResource(R.string.favorite2_pick_left))
    }
}
