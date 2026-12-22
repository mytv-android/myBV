package com.github.mytv.bv.ui.feature.dynamic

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.focus.BvKey
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.onBvKey
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.feature.library.PageFooter
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.feature.library.TvListFocus
import com.github.mytv.bv.ui.feature.library.rememberTvListFocus
import com.github.mytv.bv.ui.feature.library.tvButtonKey
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.ui.navigation.ComposeDynamicRoute
import com.github.mytv.bv.ui.navigation.FollowGroupsRoute
import com.github.mytv.bv.ui.navigation.LiveRoute
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.LoginRoute
import com.github.mytv.bv.ui.navigation.userMessage

/** 焦点在标签上停这么久才加载，划过一排标签不会每个都请求 */
private const val SETTLE_MS = 300L

private val PEOPLE_BUTTON = tvButtonKey("people")
private val WRITE_BUTTON = tvButtonKey("write")

/**
 * 电视动态（原型 dynTv）：标题和标签一行，下面一屏三列、一样高的卡片，方向键不会跳行。
 * 确认键打开，长按确认键出菜单，菜单键刷新。
 */
@Composable
internal fun DynamicTv(page: DynamicPage, actions: DynamicItemActions, nav: NavController) {
    val vm = page.vm
    val feed = vm.feed
    val items = page.items
    val messages = LocalBvMessages.current
    var refreshing by remember { mutableStateOf(false) }
    val refresh: () -> Unit = {
        refreshing = true
        vm.refresh()
    }
    LaunchedEffect(feed.loading) {
        if (feed.loading || !refreshing) return@LaunchedEffect
        refreshing = false
        if (page.items.isNotEmpty()) feed.error?.let { messages.show(it.userMessage()) }
    }
    val focus = rememberTvListFocus(
        keys = items.map { it.listKey },
        ready = vm.loggedIn && (feed.loaded || feed.error != null),
        busy = false,
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .then(focus.page)
            .onBvKey { key ->
                if (key != BvKey.Menu || !vm.loggedIn) return@onBvKey false
                refresh()
                true
            }
    ) {
        Column(Modifier.fillMaxSize()) {
            TvHeader(page, nav, focus, onRefresh = refresh)
            if (!vm.loggedIn) {
                val login = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    login.tryRequestFocus()
                }
                DynamicLoginPrompt(
                    onLogin = { nav.navigate(LoginRoute) },
                    modifier = Modifier.padding(start = 96.dp),
                    buttonRequester = login,
                )
                return@Column
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    // 视口从导航轨右边开始，卡片和头像不会滑到它下面
                    .padding(start = 76.dp)
            ) {
                if (page.nothingLeft) {
                    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 48.dp, top = 12.dp)) {
                        UpRow(page, actions)
                        PageMessage(dynamicEmptyText(page), onRetry = refresh)
                    }
                } else PagedBody(feed, dynamicEmptyText(page)) {
                    // 换了筛选就从头看
                    key(vm.filter) { CardGrid(page, actions, focus) }
                }
            }
        }
        if (vm.loggedIn && items.isNotEmpty()) {
            BvTvHints(stringResource(R.string.dynamic2_hint_open), stringResource(R.string.dynamic2_hint_menu))
        }
    }
}

@Composable
private fun TvHeader(page: DynamicPage, nav: NavController, focus: TvListFocus, onRefresh: () -> Unit) {
    val vm = page.vm
    val gate = LocalWriteGate.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 96.dp, end = 40.dp, top = 23.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(if (page.videoOnly) R.string.nav_home else R.string.dynamic_title),
            style = BvType.PageTitle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        Row(
            Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp)
                // 从下面上来时落在选中的标签上，不会顺带换了筛选
                .then(focus.restorer)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (vm.loggedIn && vm.newCount > 0) {
                BvButton(
                    text = stringResource(R.string.dynamic2_new_count, vm.newCount),
                    onClick = onRefresh,
                    height = 40.dp,
                    horizontalPadding = 18.dp,
                )
            }
            if (page.videoOnly) {
                PureHomeTabs(onLive = { nav.navigate(LiveRoute) }, modifier = Modifier.focusRequester(focus.top).focusGroup())
            } else if (vm.loggedIn) {
                page.kinds.forEach { kind ->
                    BvChip(
                        text = stringResource(kind.label),
                        selected = vm.filter.kind == kind,
                        onClick = { vm.select(kind, settleMs = SETTLE_MS) },
                        modifier = if (vm.filter.kind == kind) Modifier.focusRequester(focus.top) else Modifier,
                        selectOnFocus = true,
                    )
                }
            }
            if (vm.loggedIn) {
                BvIconButton(
                    icon = painterResource(R.drawable.ic_filter_list_24),
                    contentDescription = stringResource(R.string.dynamic2_mute),
                    onClick = { page.muting = true },
                    style = if (page.mute.isActive) BvIconButtonStyle.SecondaryTonal else BvIconButtonStyle.Tonal,
                )
            }
            if (vm.loggedIn && !page.videoOnly) {
                BvIconButton(
                    icon = painterResource(R.drawable.ic_group_24),
                    contentDescription = stringResource(R.string.following_title),
                    onClick = {
                        focus.opened(PEOPLE_BUTTON)
                        nav.navigate(FollowGroupsRoute)
                    },
                    modifier = focus.on(PEOPLE_BUTTON),
                    style = BvIconButtonStyle.Tonal,
                )
                BvIconButton(
                    icon = painterResource(R.drawable.ic_edit_24),
                    contentDescription = stringResource(R.string.dynamic2_write),
                    onClick = {
                        gate.withLogin {
                            focus.opened(WRITE_BUTTON)
                            nav.navigate(ComposeDynamicRoute())
                        }
                    },
                    modifier = focus.on(WRITE_BUTTON),
                    style = BvIconButtonStyle.Tonal,
                )
            }
        }
    }
}

@Composable
private fun UpRow(page: DynamicPage, actions: DynamicItemActions) {
    val vm = page.vm
    DynamicUpRow(
        ups = vm.ups,
        selected = vm.filter.up,
        onSelect = { vm.select(up = it) },
        onLoadMore = vm::loadMoreUps,
        onLongClick = { actions.sheet = DynamicSheet.Up(it) },
        modifier = Modifier
            .fillMaxWidth()
            .focusRestorer()
            .focusGroup(),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
    )
}

@Composable
private fun CardGrid(page: DynamicPage, actions: DynamicItemActions, focus: TvListFocus) {
    val feed = page.vm.feed
    val state = rememberLazyGridState()
    state.LoadMoreEffect { feed.loadMore() }
    TvColumnPivot {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            state = state,
            modifier = Modifier
                .fillMaxSize()
                .focusGroup(),
            contentPadding = PaddingValues(start = 20.dp, end = 48.dp, top = 12.dp, bottom = 60.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // 头像栏跟着卡片一起滚，往下翻时不占地方
            item(span = { GridItemSpan(maxLineSpan) }, contentType = "ups") { UpRow(page, actions) }
            items(page.items, key = { it.listKey }, contentType = { "dynamic" }) { item ->
                DynamicTvCard(
                    item = item,
                    onClick = {
                        focus.opened(item.listKey)
                        actions.open(item)
                    },
                    modifier = focus.on(item.listKey),
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }, contentType = "footer") { PageFooter(feed) }
        }
    }
}
