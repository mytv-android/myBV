package com.github.mytv.bv.ui.feature.space

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvTabRow
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.LibrarySearchField
import dev.aaa1115910.biliapi.entity.Picture
import kotlinx.coroutines.launch

private val TopBarHeight = 56.dp
private val PagePadding = 16.dp

/**
 * 单栏时的整页，也是分栏时的左栏（下面只放选看什么，内容在右栏）。
 * 资料和标签跟着滚；滚过去以后顶栏变实，标签停在顶栏下面。
 *
 * @param touchesTop 这一栏顶到屏幕上沿，要让开状态栏
 */
@Composable
internal fun SpaceMain(state: SpaceState, onPictures: (List<Picture>, Int) -> Unit, touchesTop: Boolean = true) {
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val statusTop = if (touchesTop) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else 0.dp
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barHeight = statusTop + TopBarHeight
    val barPx = with(density) { barHeight.roundToPx() }
    // 第 0 项是资料，第 1 项是标签
    val collapsed by remember(barPx) {
        derivedStateOf {
            grid.firstVisibleItemIndex > 0 ||
                grid.layoutInfo.visibleItemsInfo.any { it.index == 1 && it.offset.y <= barPx }
        }
    }
    val selectTab: (SpaceTab) -> Unit = { tab ->
        state.selectTab(tab)
        // 标签已经停在顶上时，新标签从头看起
        if (collapsed) scope.launch { grid.scrollToItem(1, -barPx) }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        LazyVerticalGrid(
            columns = if (state.split) GridCells.Fixed(1)
            else LocalDeviceProfile.current.spaceColumns(state.cell(isTv = false)),
            state = grid,
            modifier = Modifier
                .fillMaxSize()
                .focusGroup(),
            contentPadding = PaddingValues(start = PagePadding, end = PagePadding, bottom = bottom + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            wide("header") { SpaceHeader(state, top = barHeight, modifier = Modifier.bleed(PagePadding)) }
            wide("tabs") { SpaceTabs(state, selectTab, Modifier.bleed(PagePadding)) }
            if (state.split) spaceSelector(state) else spaceContent(state, isTv = false, onPictures)
        }
        Column {
            SpaceTopBar(state, solid = collapsed, touchesTop = touchesTop)
            if (collapsed && !state.blocked) {
                SpaceTabs(state, selectTab, Modifier.background(MaterialTheme.colorScheme.surface))
            }
        }
    }
}

@Composable
private fun SpaceTabs(state: SpaceState, onSelect: (SpaceTab) -> Unit, modifier: Modifier = Modifier) {
    // 没加载内容时标签也没有意义
    if (state.blocked) return
    val tabs = state.tabs
    BvTabRow(
        tabs = tabs.map { stringResource(it.label) },
        selected = tabs.indexOf(state.tab).coerceAtLeast(0),
        onSelect = { onSelect(tabs[it]) },
        modifier = modifier,
        horizontalPadding = PagePadding,
    )
}

/** 返回、搜索、更多。[solid] 时有底色并写上名字；搜索时换成输入框。 */
@Composable
private fun SpaceTopBar(state: SpaceState, solid: Boolean, touchesTop: Boolean) {
    val surface = MaterialTheme.colorScheme.surface
    // 顶栏叠在头图上时，图标垫一块圆底，头图再花也看得清
    val iconGround = if (solid || state.searching || state.vm.profile?.banner.isNullOrEmpty()) null else surface.copy(alpha = .72f)
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (solid || state.searching) surface else Color.Transparent)
            .then(if (touchesTop) Modifier.statusBarsPadding() else Modifier)
            .height(TopBarHeight)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvIconButton(
            icon = painterResource(R.drawable.ic_arrow_back_24),
            contentDescription = stringResource(R.string.ds_back),
            onClick = { if (state.searching) state.closeSearch() else state.back() },
            containerColor = iconGround,
        )
        if (state.searching) {
            LibrarySearchField(
                value = state.vm.keyword,
                placeholder = stringResource(R.string.space_search),
                onSearch = state::search,
                autoFocus = state.vm.keyword.isEmpty(),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
        } else {
            Text(
                if (solid) state.vm.profile?.name.orEmpty() else "",
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp),
                style = BvType.Title,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!state.blocked) {
                BvIconButton(
                    icon = painterResource(R.drawable.ic_search_24),
                    contentDescription = stringResource(R.string.space_search),
                    onClick = { state.searching = true },
                    containerColor = iconGround,
                )
            }
            BvIconButton(
                icon = painterResource(R.drawable.ic_more_vert_24),
                contentDescription = stringResource(R.string.common_more),
                onClick = { state.overlay = SpaceOverlay.Menu },
                containerColor = iconGround,
            )
        }
    }
}

/** 分栏时的右栏：左栏选中的内容。 */
@Composable
internal fun SpaceDetailPane(state: SpaceState, onPictures: (List<Picture>, Int) -> Unit, touchesTop: Boolean) {
    val vm = state.vm
    val top = if (touchesTop) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else 0.dp
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val padding = PaddingValues(start = 20.dp, end = 20.dp, top = top + 16.dp, bottom = bottom + 24.dp)

    // 右栏不空着：没选过就看第一个
    if (state.tab == SpaceTab.Collections && !state.blocked) {
        val first = vm.collections.items.firstOrNull()
        LaunchedEffect(first?.key) {
            if (first != null && state.detail.collection == null) state.detail.open(first)
        }
        if (state.detail.collection != null) {
            CollectionGrid(state.detail, state.player, contentPadding = padding)
        }
        return
    }
    // 不公开的话左栏已经写了
    val hidden = state.tab == SpaceTab.Favorites && !vm.showsFavorites || state.tab == SpaceTab.Seasons && !vm.showsSeasons
    if (hidden && !state.blocked) return
    if (state.tab == SpaceTab.Favorites && vm.showsFavorites) {
        val first = vm.folders.items.firstOrNull()
        LaunchedEffect(first?.id) {
            if (first != null && vm.folder == null) vm.openFolder(first)
        }
        // 左栏已经写了加载、失败和没有内容
        if (vm.folder == null) return
    }
    // 换了内容从头看起
    val grid = rememberLazyGridState()
    LaunchedEffect(state.tab, state.feed, state.cinema, vm.folder?.id, vm.sort, vm.tid, vm.keyword) {
        if (grid.firstVisibleItemIndex > 0 && !grid.isScrollInProgress) grid.scrollToItem(0)
    }
    LazyVerticalGrid(
        columns = LocalDeviceProfile.current.spaceColumns(state.cell(isTv = false)),
        state = grid,
        modifier = Modifier
            .fillMaxSize()
            .focusGroup(),
        contentPadding = padding,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (state.tab == SpaceTab.Videos && !state.blocked) wide("title") { VideosTitle(state) }
        spaceContent(state, isTv = false, onPictures)
    }
}

/** 右栏投稿的标题：在搜时写在搜什么，否则是「全部视频」和播放全部。 */
@Composable
private fun VideosTitle(state: SpaceState) {
    val vm = state.vm
    if (vm.keyword.isNotEmpty()) {
        SearchedWord(state)
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.space_all_videos),
                style = BvType.PanelTitle,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (vm.videos.loaded) {
                Text(
                    stringResource(R.string.space_video_count, vm.total),
                    style = BvType.Label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        PlayAllChip(state)
    }
}
