package com.github.mytv.bv.ui.feature.me

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.FoldPanes
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.component.VideoCard
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.accounts.AccountsContent
import com.github.mytv.bv.ui.feature.favorite.FavoriteContent
import com.github.mytv.bv.ui.feature.following.FollowingContent
import com.github.mytv.bv.ui.feature.following.FollowingSeasonContent
import com.github.mytv.bv.ui.feature.home.EmptyOrLoading
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.feature.message.UnreadBadge
import com.github.mytv.bv.ui.feature.timeline.SubGridSpec
import com.github.mytv.bv.ui.feature.timeline.SubPageLoginPrompt
import com.github.mytv.bv.ui.feature.toview.ToViewContent
import com.github.mytv.bv.ui.navigation.BackupRoute
import com.github.mytv.bv.ui.navigation.FavoriteRoute
import com.github.mytv.bv.ui.navigation.FollowGroupsRoute
import com.github.mytv.bv.ui.navigation.HistoryRoute
import com.github.mytv.bv.ui.navigation.LocalBottomBarPadding
import com.github.mytv.bv.ui.navigation.LoginRoute
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.ui.navigation.ToViewRoute
import com.github.mytv.bv.ui.navigation.UserLockRoute
import com.github.mytv.bv.ui.navigation.openVideo
import com.github.mytv.bv.viewmodel.following.FollowGroupsViewModel
import com.github.mytv.bv.viewmodel.user.FollowingSeasonViewModel
import org.koin.androidx.compose.koinViewModel

/** 右栏网格：不再额外留边（右栏自带 padding 24），间距 16。 */
private fun paneGrid(columns: Int) = SubGridSpec(
    columns = GridCells.Fixed(columns),
    contentPadding = PaddingValues(bottom = 8.dp),
    spacing = 16.dp,
    tv = false,
)

/**
 * 平板「我的」（原型 meTablet）：列表-详情。
 * 左列 width 340，padding(24, 12)，spacedBy 18：资料头 + 6 个入口（选中项 secondaryContainer，图标容器 primary / onPrimary）
 * + 退出登录（已登录）；
 * 右栏 margin(16, 20, 16, 4)，圆角 28，surfaceContainerLow，padding 24，Column(spacedBy 16)：随左侧选择原地切换内容。
 */
@Composable
internal fun MeTablet(nav: NavController, state: MeState, onLogout: () -> Unit, foldPanes: FoldPanes? = null) {
    var pane by rememberSaveable { mutableStateOf(MeEntry.History) }
    var historyFilter by rememberSaveable { mutableStateOf(HistoryFilter.All) }
    // 纯净模式没有追番：恢复出来的选中项要落回一个仍然存在的入口
    val pureMode = LocalPureMode.current.enabled
    LaunchedEffect(pureMode) {
        if (pureMode) {
            if (pane == MeEntry.Seasons) pane = MeEntry.History
            // 历史只剩已关注 UP 主的视频，筛选标签不再显示，之前选的「番剧」要落回「全部」
            historyFilter = HistoryFilter.All
        }
    }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barBottom = LocalBottomBarPadding.current
    val split = foldPanes?.takeIf { it.vertical }
    val scheme = MaterialTheme.colorScheme

    Row(
        Modifier
            .fillMaxSize()
            .background(scheme.surface)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Column(
            Modifier
                .width(split?.first ?: 340.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 12.dp,
                    end = 12.dp,
                    top = 24.dp,
                    bottom = 24.dp + barBottom,
                ),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            MeHeader(state, onLogin = { nav.navigate(LoginRoute) })
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MeEntry.visible(LocalPureMode.current.enabled).forEach { entry ->
                    val selected = entry == pane
                    BvListItem(
                        title = stringResource(entry.title),
                        subtitle = state.subtitle(entry, tablet = true).ifEmpty { null },
                        icon = entry.icon(),
                        iconContainerColor = if (selected) scheme.primary else scheme.surfaceContainerHigh,
                        iconContentColor = if (selected) scheme.onPrimary else scheme.onSurface,
                        selected = selected,
                        onClick = { if (entry.opensPage) nav.navigate(entry.route) else pane = entry },
                        trailing = { if (entry == MeEntry.Messages) UnreadBadge(state.unread) },
                    )
                }
            }
            IncognitoRow(scheme.surfaceContainerHigh)
            if (state.isLogin) {
                BvListItem(
                    title = stringResource(R.string.me_logout),
                    subtitle = stringResource(R.string.me_logout_sub),
                    icon = painterResource(R.drawable.ic_logout_24),
                    iconContainerColor = scheme.surfaceContainerHigh,
                    iconContentColor = scheme.error,
                    onClick = onLogout,
                )
            }
        }
        if (split != null) {
            // 折叠边 / 物理铰链：一律留空
            Spacer(Modifier.width(split.hinge))
        }
        Column(
            Modifier
                .then(
                    if (split != null) {
                        Modifier.width(split.second)
                    } else {
                        Modifier.weight(1f)
                    }
                )
                .fillMaxHeight()
                .padding(
                    start = if (split != null) 16.dp else 4.dp,
                    top = 16.dp,
                    end = if (split != null) 16.dp else 20.dp,
                    bottom = 16.dp + navBottom + barBottom,
                )
                .clip(RoundedCornerShape(28.dp))
                .background(scheme.surfaceContainerLow)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val needsLogin = pane != MeEntry.Accounts && !state.isLogin
            when {
                needsLogin -> {
                    PaneTitle(stringResource(pane.title))
                    SubPageLoginPrompt(
                        onLogin = { nav.navigate(LoginRoute) },
                        modifier = Modifier.weight(1f),
                        tv = false,
                    )
                }

                pane == MeEntry.History -> HistoryPane(
                    nav = nav,
                    state = state,
                    filter = historyFilter,
                    onFilter = { historyFilter = it },
                )

                pane == MeEntry.Favorite -> {
                    PaneTitle(stringResource(R.string.me_favorite))
                    FavoriteContent(
                        vm = state.favorite,
                        grid = paneGrid(4),
                        chipsPadding = PaddingValues(bottom = 12.dp),
                        onOpen = { nav.openVideo(it) },
                        onManage = { nav.navigate(FavoriteRoute) },
                        modifier = Modifier.weight(1f),
                    )
                }

                pane == MeEntry.ToView -> {
                    PaneTitle(stringResource(R.string.me_toview))
                    ToViewContent(
                        vm = state.toView,
                        grid = paneGrid(4),
                        onOpen = { nav.openVideo(it) },
                        onManage = { nav.navigate(ToViewRoute) },
                        modifier = Modifier.weight(1f),
                    )
                }

                pane == MeEntry.Seasons -> {
                    val seasons: FollowingSeasonViewModel = koinViewModel(key = "me_seasons_${state.uid}")
                    PaneTitle(stringResource(R.string.me_seasons))
                    FollowingSeasonContent(
                        vm = seasons,
                        grid = paneGrid(6),
                        chipsPadding = PaddingValues(bottom = 12.dp),
                        onOpen = { nav.navigate(SeasonRoute(seasonId = it)) },
                        modifier = Modifier.weight(1f),
                    )
                }

                pane == MeEntry.Following -> {
                    val follow: FollowGroupsViewModel = koinViewModel(key = "me_follow_${state.uid}")
                    PaneTitle(stringResource(R.string.me_following))
                    FollowingContent(
                        vm = follow,
                        nav = nav,
                        onManage = { nav.navigate(FollowGroupsRoute) },
                        modifier = Modifier.weight(1f),
                    )
                }

                else -> {
                    PaneTitle(stringResource(R.string.me_accounts))
                    AccountsContent(
                        vm = state.accounts,
                        onAdd = { nav.navigate(LoginRoute) },
                        onUserLock = { nav.navigate(UserLockRoute) },
                        onBackup = { nav.navigate(BackupRoute) },
                        onSwitched = {},
                        contentPadding = PaddingValues(bottom = 8.dp),
                        modifier = Modifier.weight(1f),
                        tv = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun PaneTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        style = BvType.PaneTitle,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * 右栏「历史记录」：Row(SpaceBetween)(标题 + BvChip 全部 / 视频 / 番剧) + 按日期分组（今天 / 昨天 / 更早）的
 * 4 列 VideoCard 网格（带进度）。快到底部时加载下一页。
 */
@Composable
private fun ColumnScope.HistoryPane(
    nav: NavController,
    state: MeState,
    filter: HistoryFilter,
    onFilter: (HistoryFilter) -> Unit,
) {
    val data = state.data
    val pure = LocalPureMode.current.enabled
    val gridState = rememberLazyGridState()
    gridState.LoadMoreEffect { if (data.entries.isNotEmpty()) data.loadMore() }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PaneTitle(stringResource(R.string.me_history))
        // 折叠屏半开时右栏只有半屏宽，标签放不下就左右滑，标题始终写全
        Row(
            Modifier
                .weight(1f, fill = false)
                .padding(start = 16.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 纯净模式下只剩已关注 UP 主的视频，「全部 / 视频 / 番剧」没有可筛的
            if (!pure) {
                HistoryFilter.entries.forEach { item ->
                    BvChip(text = stringResource(item.label), selected = item == filter, onClick = { onFilter(item) })
                }
            }
            BvChip(
                text = stringResource(R.string.library_manage),
                selected = false,
                icon = painterResource(R.drawable.ic_open_in_new_24),
                onClick = { nav.navigate(HistoryRoute) },
            )
        }
    }

    // 已加载的条数（过滤前），只用来判断要不要继续翻页
    val loaded = data.entries.size
    // 每次重组都按当前时间取「今天 0 点」，跨天后分组会立即更新；不能用列表长度做缓存 key。
    val today = startOfTodaySeconds()
    // 历史或筛选条件变化时重新分组；在 derivedStateOf 里读快照（纯净模式下已经只剩已关注
    // UP 主的视频），避免每次重组都主动拷贝。
    val groups by remember(today, filter) {
        derivedStateOf {
            val filtered = state.historySnapshot.filter { filter.accepts(it) }
            HistoryDay.entries.mapNotNull { day ->
                filtered.filter { it.day(today) == day }.takeIf { it.isNotEmpty() }?.let { day to it }
            }
        }
    }

    // 筛选「视频 / 番剧」后（纯净模式下「全部」也一样）剩下的条目太少时继续翻页（网格项数不变时
    // LoadMoreEffect 不会再次触发），最多翻到 200 条
    val shown = groups.sumOf { it.second.size }
    LaunchedEffect(filter, pure, loaded, data.loading, data.noMore) {
        if ((filter != HistoryFilter.All || pure) && shown < 12 && loaded in 1..200 && !data.loading && !data.noMore) {
            data.loadMore()
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .weight(1f)
    ) {
        if (groups.isEmpty()) {
            EmptyOrLoading(
                // 筛选后为空、还在自动翻页时按加载中显示
                loading = data.loading || (loaded in 1..200 && !data.noMore),
                modifier = Modifier.fillMaxSize(),
                message = stringResource(R.string.history_empty),
                onRetry = data::reload,
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                groups.forEach { (day, list) ->
                    item(key = "day_${day.name}", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                        SectionHeader(title = stringResource(day.label))
                    }
                    items(
                        count = list.size,
                        key = { index -> safeLazyKey(list[index].card.avid, index) },
                        contentType = { "video" },
                    ) { index ->
                        val entry = list[index]
                        VideoCard(
                            data = entry.card,
                            onClick = { nav.openHistory(entry) },
                            progress = entry.progress,
                        )
                    }
                }
                if (!data.noMore) {
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = "loading") {
                        LoadMoreIndicator()
                    }
                }
            }
        }
    }
}
