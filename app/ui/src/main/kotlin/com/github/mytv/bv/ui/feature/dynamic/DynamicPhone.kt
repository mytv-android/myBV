package com.github.mytv.bv.ui.feature.dynamic

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.feature.library.PageFooter
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.navigation.ComposeDynamicRoute
import com.github.mytv.bv.ui.navigation.FollowGroupsRoute
import com.github.mytv.bv.ui.navigation.LiveRoute
import com.github.mytv.bv.ui.navigation.LocalBottomBarPadding
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.LoginRoute
import com.github.mytv.bv.ui.navigation.SearchRoute
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.viewmodel.home.DynamicKind
import dev.aaa1115910.biliapi.entity.user.DynamicItem

/**
 * 标题、头像栏、标签和卡片列表。手机上是整页（右下角「发动态」），分栏时是左边那栏。
 *
 * @param split 分栏：标出选中的那条，写动态的入口在标题旁边
 * @param canWrite 双面屏的右屏本来就是写动态，这里不再放入口
 * @param short 这一栏很矮（桌面半开），头像栏跟着列表一起滚
 */
@Composable
internal fun DynamicListPane(
    page: DynamicPage,
    actions: DynamicItemActions,
    nav: NavController,
    onOpen: (DynamicItem) -> Unit,
    split: Boolean = false,
    canWrite: Boolean = true,
    short: Boolean = false,
) {
    val vm = page.vm
    val gate = LocalWriteGate.current
    val write: () -> Unit = { gate.withLogin { nav.navigate(ComposeDynamicRoute()) } }
    val barBottom = LocalBottomBarPadding.current
    // 有底栏时它已经算上了系统导航栏
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottom = when {
        // 这一栏在上半屏，挨不着底栏
        short -> 0.dp
        barBottom > 0.dp -> barBottom
        else -> navBottom
    }
    // 换了筛选就从头看
    val listState = key(vm.filter) { rememberLazyListState() }
    val atTop by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex == 0 } }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(if (page.videoOnly) R.string.nav_home else R.string.dynamic_title),
                    style = if (split) BvType.PageTitleLarge else BvType.PageTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (page.videoOnly) {
                    PureHomeTabs(onLive = { nav.navigate(LiveRoute) })
                } else {
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_group_24),
                        contentDescription = stringResource(R.string.following_title),
                        onClick = { nav.navigate(FollowGroupsRoute) },
                    )
                    if (split && canWrite) {
                        BvIconButton(
                            icon = painterResource(R.drawable.ic_edit_24),
                            contentDescription = stringResource(R.string.dynamic2_write),
                            onClick = write,
                        )
                    } else {
                        BvIconButton(
                            icon = painterResource(R.drawable.ic_search_24),
                            contentDescription = stringResource(R.string.ds_search),
                            onClick = { nav.navigate(SearchRoute()) },
                        )
                    }
                }
            }
            if (!vm.loggedIn) {
                DynamicLoginPrompt(
                    onLogin = { nav.navigate(LoginRoute) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(bottom = bottom),
                )
                return@Column
            }
            val ups: @Composable (Modifier) -> Unit = { modifier ->
                DynamicUpRow(
                    ups = vm.ups,
                    selected = vm.filter.up,
                    onSelect = { vm.select(up = it) },
                    onLoadMore = vm::loadMoreUps,
                    onLongClick = { actions.sheet = DynamicSheet.Up(it) },
                    modifier = modifier,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (!short) ups(Modifier.padding(bottom = 6.dp))
            KindChips(page, Modifier.padding(bottom = 8.dp))
            key(vm.filter) {
                Cards(
                    state = listState,
                    page = page,
                    onOpen = onOpen,
                    onOpenOrig = actions::open,
                    actions = actions,
                    split = split,
                    bottom = bottom + if (split) 16.dp else 84.dp,
                    header = if (short) ups else null,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (!split && vm.loggedIn && !page.videoOnly) {
            ExtendedFloatingActionButton(
                text = { Text(stringResource(R.string.dynamic2_write), style = BvType.Button) },
                icon = { Icon(painterResource(R.drawable.ic_edit_24), contentDescription = stringResource(R.string.dynamic2_write)) },
                onClick = write,
                // 往下看的时候缩成图标，少挡一点卡片
                expanded = atTop,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = bottom + 16.dp)
                    .height(56.dp),
                shape = RoundedCornerShape(18.dp),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun KindChips(page: DynamicPage, modifier: Modifier) {
    val vm = page.vm
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        page.kinds.forEach { kind ->
            BvChip(stringResource(kind.label), selected = vm.filter.kind == kind, onClick = { vm.select(kind) })
        }
        BvChip(
            stringResource(R.string.dynamic2_mute),
            selected = page.mute.isActive,
            icon = painterResource(R.drawable.ic_filter_list_24),
            onClick = { page.muting = true },
        )
    }
}

/** 空列表说清楚是真没有，还是被筛掉了 */
@Composable
internal fun dynamicEmptyText(page: DynamicPage): String {
    val filter = page.vm.filter
    val narrowed = page.mute.isActive || (!page.videoOnly && (filter.up != 0L || filter.kind != DynamicKind.All))
    return stringResource(if (narrowed) R.string.dynamic_filter_empty else R.string.dynamic_empty)
}

@Composable
private fun Cards(
    state: LazyListState,
    page: DynamicPage,
    actions: DynamicItemActions,
    onOpen: (DynamicItem) -> Unit,
    onOpenOrig: (DynamicItem) -> Unit,
    split: Boolean,
    bottom: Dp,
    header: (@Composable (Modifier) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val vm = page.vm
    val feed = vm.feed
    val messages = LocalBvMessages.current
    val items = page.items
    state.LoadMoreEffect { feed.loadMore() }
    var refreshing by remember { mutableStateOf(false) }
    val refresh: () -> Unit = {
        refreshing = true
        vm.refresh()
    }
    LaunchedEffect(feed.loading) {
        if (feed.loading || !refreshing) return@LaunchedEffect
        refreshing = false
        val error = feed.error
        // 新的一批插在最前面，列表自己不会跟着往上走
        if (error == null) state.scrollToItem(0) else if (items.isNotEmpty()) messages.show(error.userMessage())
    }
    // 刚发完动态，新的那条在最前面；本来就在顶上时跟过去
    LaunchedEffect(items.firstOrNull()?.id) {
        if (state.firstVisibleItemIndex in 1..2 && !state.isScrollInProgress) state.animateScrollToItem(0)
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = refresh,
        modifier = modifier.fillMaxWidth(),
    ) {
        if (page.nothingLeft) {
            PageMessage(dynamicEmptyText(page), onRetry = refresh)
        } else PagedBody(feed, dynamicEmptyText(page)) {
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = bottom),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (header != null) item(contentType = "ups") { header(Modifier) }
                items(items, key = { it.listKey }, contentType = { "dynamic" }) { item ->
                    DynamicCard(
                        item = item,
                        onClick = { onOpen(item) },
                        onOpenOrig = onOpenOrig,
                        onPictures = actions::showPictures,
                        selected = split && !page.writing && page.isSelected(item),
                    )
                }
                item(contentType = "footer") { PageFooter(feed) }
            }
        }
        if (vm.newCount > 0 && !refreshing) {
            BvButton(
                text = stringResource(R.string.dynamic2_new_count, vm.newCount),
                onClick = refresh,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp),
                height = 36.dp,
                horizontalPadding = 18.dp,
            )
        }
    }
}
