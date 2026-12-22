package com.github.mytv.bv.ui.feature.pgc

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil.compose.AsyncImage
import dev.aaa1115910.biliapi.entity.CarouselData
import dev.aaa1115910.biliapi.entity.pgc.PgcItem
import dev.aaa1115910.biliapi.entity.season.TimelineFilter
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.FoldPanes
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.CinemaScrim
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.PosterCard
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.home.EmptyOrLoading
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.feature.timeline.thumbnail
import com.github.mytv.bv.ui.feature.timeline.todayDayOfWeek
import com.github.mytv.bv.ui.navigation.FollowingSeasonRoute
import com.github.mytv.bv.ui.navigation.LocalBottomBarPadding
import com.github.mytv.bv.ui.navigation.PgcIndexRoute
import com.github.mytv.bv.ui.navigation.PgcTimelineRoute
import kotlinx.coroutines.delay

/**
 * 平板影视（原型 pgcTablet）：标题行（「影视」+ 6 个标签 + 索引 / 我的追番）、
 * 横幅（weight 1，高 320）+「今天更新」侧卡（300）、「热门」6 列海报网格。
 */
@Composable
internal fun PgcTablet(
    nav: NavController,
    state: PgcUiState,
    foldPanes: FoldPanes? = null,
    embedded: Boolean = false,
) {
    if (foldPanes != null) PgcFold(nav, state, foldPanes) else PgcFlat(nav, state, embedded)
}

@Composable
private fun PgcFlat(nav: NavController, state: PgcUiState, embedded: Boolean) {
    val names = pgcTabNames()
    val feed = state.feed
    val vm = feed.vm
    val filter = state.type.timelineFilter
    val gridState = rememberLazyGridState()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp

    // 首次进入和切分类都等首页 SSR 结束、首屏内容进入网格后回顶一次；
    // 从详情返回时 shownTab 已恢复，pending 为 false，保留原来的浏览位置。
    var shownTab by rememberSaveable { mutableIntStateOf(-1) }
    var pendingScrollToTop by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(state.tab) {
        if (shownTab != state.tab) {
            shownTab = state.tab
            pendingScrollToTop = true
        }
    }
    LaunchedEffect(
        state.tab,
        feed.pageLoadFinished,
        feed.featured.isNotEmpty(),
        feed.modules.size,
        feed.hot.isNotEmpty(),
        feed.ranks.isNotEmpty(),
        gridState.isScrollInProgress,
    ) {
        if (!pendingScrollToTop || !feed.pageLoadFinished) return@LaunchedEffect
        if (feed.featured.isEmpty() && feed.modules.isEmpty() && feed.hot.isEmpty() && feed.ranks.isEmpty()) return@LaunchedEffect
        withFrameNanos { }
        if (gridState.isScrollInProgress) return@LaunchedEffect
        gridState.scrollToItem(0)
        pendingScrollToTop = false
    }
    gridState.LoadMoreEffect { if (feed.hot.isNotEmpty() && !pendingScrollToTop) feed.loadMore() }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .then(if (embedded) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars))
            .padding(
                start = if (embedded) 0.dp else 8.dp,
                end = if (embedded) 0.dp else 28.dp,
                top = if (embedded) 0.dp else 20.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!embedded) {
                Text(
                    stringResource(R.string.pgc_title),
                    style = BvType.PageTitleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                names.forEachIndexed { index, name ->
                    BvChip(text = name, selected = index == state.tab, onClick = { state.onTab(index) })
                }
            }
            BvButton(
                text = stringResource(R.string.pgc_index),
                onClick = { nav.navigate(PgcIndexRoute(state.type.ordinal)) },
                style = BvButtonStyle.Tonal,
                icon = painterResource(R.drawable.ic_tune_24),
            )
            BvButton(
                text = stringResource(R.string.pgc_my_following),
                onClick = { nav.navigate(FollowingSeasonRoute) },
                style = BvButtonStyle.Tonal,
                icon = painterResource(R.drawable.ic_star_24),
            )
        }

        // 板块也要算进去：ssr 成功但推荐流失败时，新板块是页面上唯一的内容
        if (feed.featured.isEmpty() && feed.modules.isEmpty() && feed.hot.isEmpty() && feed.ranks.isEmpty()) {
            EmptyOrLoading(
                loading = vm.updating,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                message = stringResource(R.string.pgc_empty),
                onRetry = { vm.reloadAll() },
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                state = gridState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = bottom),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "hero", span = { GridItemSpan(maxLineSpan) }, contentType = "hero") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(320.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        TabletBanner(
                            items = feed.featured,
                            state = state,
                            nav = nav,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        if (filter != null) {
                            TabletTodayCard(
                                filter = filter,
                                state = state,
                                nav = nav,
                                modifier = Modifier
                                    .width(300.dp)
                                    .fillMaxHeight(),
                            )
                        }
                    }
                }
                // 网页版的板块（热播榜 / 运营位）做成横滚行，而不是塞进 6 列网格：
                // 一个板块 7 项，网格里会是 6 + 孤零零一张 + 5 个空位
                feed.modules.forEachIndexed { index, module ->
                    item(key = "module-$index-${module.style}", span = { GridItemSpan(maxLineSpan) }, contentType = "row") {
                        TabletPosterRow(
                            title = module.title,
                            posters = module.items,
                            onOpen = { nav.openSeason(it.seasonId) },
                        )
                    }
                }
                // 推荐流的排行榜行（只有番剧 / 国创的 v3 feed 会下发）；
                // 手机和电视一直都渲染，平板之前漏了
                feed.ranks.forEachIndexed { index, rank ->
                    item(key = "rank-$index-${rank.title}", span = { GridItemSpan(maxLineSpan) }, contentType = "row") {
                        TabletPosterRow(
                            title = rank.title,
                            posters = rank.items,
                            onOpen = { nav.openSeason(it.seasonId) },
                        )
                    }
                }
                item(key = "hotHeader", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    SectionHeader(
                        title = stringResource(R.string.pgc_hot, names[state.tab]),
                        modifier = Modifier.padding(top = 2.dp),
                        action = stringResource(R.string.pgc_index_full),
                        onAction = { nav.navigate(PgcIndexRoute(state.type.ordinal)) },
                    )
                }
                // 带上 index：同一剧目可能重复出现，只用 seasonId 会撞 key
                items(feed.hot.size, key = { "${feed.hot[it].seasonId}-$it" }, contentType = { "poster" }) { index ->
                    val item = feed.hot[index]
                    PosterCard(data = item.toCard(), onClick = { nav.openSeason(item.seasonId) })
                }
                if (vm.updating) {
                    item(key = "loading", span = { GridItemSpan(maxLineSpan) }, contentType = "loading") {
                        LoadMoreIndicator()
                    }
                }
            }
        }
    }
}

/**
 * 竖向折叠 / 双屏的影视页：左片是分类导航与「今天更新」，右片是精选横幅与热门海报。
 * 宽度取真实折叠边位置，中间留出铰链；海报列数随右片宽度自适应。
 */
@Composable
private fun PgcFold(nav: NavController, state: PgcUiState, panes: FoldPanes) {
    val names = pgcTabNames()
    val feed = state.feed
    val vm = feed.vm
    val filter = state.type.timelineFilter
    val gridState = rememberLazyGridState()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        LocalBottomBarPadding.current + 16.dp

    // 首次进入和切分类都等首页 SSR 结束、首屏内容进入网格后回顶一次；
    // 从详情返回时 shownTab 已恢复，pending 为 false，保留原来的浏览位置。
    var shownTab by rememberSaveable { mutableIntStateOf(-1) }
    var pendingScrollToTop by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(state.tab) {
        if (shownTab != state.tab) {
            shownTab = state.tab
            pendingScrollToTop = true
        }
    }
    LaunchedEffect(
        state.tab,
        feed.pageLoadFinished,
        feed.featured.isNotEmpty(),
        feed.modules.size,
        feed.hot.isNotEmpty(),
        feed.ranks.isNotEmpty(),
        gridState.isScrollInProgress,
    ) {
        if (!pendingScrollToTop || !feed.pageLoadFinished) return@LaunchedEffect
        if (feed.featured.isEmpty() && feed.modules.isEmpty() && feed.hot.isEmpty() && feed.ranks.isEmpty()) return@LaunchedEffect
        withFrameNanos { }
        if (gridState.isScrollInProgress) return@LaunchedEffect
        gridState.scrollToItem(0)
        pendingScrollToTop = false
    }
    gridState.LoadMoreEffect { if (feed.hot.isNotEmpty() && !pendingScrollToTop) feed.loadMore() }

    Row(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Column(
            Modifier
                .width(panes.first)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 16.dp, top = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.pgc_title),
                style = BvType.PageTitleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                names.forEachIndexed { index, name ->
                    BvChip(text = name, selected = index == state.tab, onClick = { state.onTab(index) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BvButton(
                    text = stringResource(R.string.pgc_index),
                    onClick = { nav.navigate(PgcIndexRoute(state.type.ordinal)) },
                    style = BvButtonStyle.Tonal,
                    icon = painterResource(R.drawable.ic_tune_24),
                )
                BvButton(
                    text = stringResource(R.string.pgc_my_following),
                    onClick = { nav.navigate(FollowingSeasonRoute) },
                    style = BvButtonStyle.Tonal,
                    icon = painterResource(R.drawable.ic_star_24),
                )
            }
            if (filter != null) {
                TabletTodayCard(
                    filter = filter,
                    state = state,
                    nav = nav,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp),
                )
            }
        }
        // 折叠边 / 物理铰链：一律留空
        Spacer(Modifier.width(panes.hinge))
        Column(
            Modifier
                .width(panes.second)
                .fillMaxHeight()
                .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 板块也要算进去：ssr 成功但推荐流失败时，新板块是页面上唯一的内容
            if (feed.featured.isEmpty() && feed.modules.isEmpty() && feed.hot.isEmpty() && feed.ranks.isEmpty()) {
                EmptyOrLoading(
                    loading = vm.updating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    message = stringResource(R.string.pgc_empty),
                    onRetry = { vm.reloadAll() },
                )
            } else {
                TabletBanner(
                    items = feed.featured,
                    state = state,
                    nav = nav,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                )
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(120.dp),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 板块放在横幅下面、网格最前面：标题必须在自己的行上面，
                    // 放在网格外面会变成「热门」标题顶着上面的板块标题
                    feed.modules.forEachIndexed { index, module ->
                        item(key = "module-$index-${module.style}", span = { GridItemSpan(maxLineSpan) }, contentType = "row") {
                            TabletPosterRow(
                                title = module.title,
                                posters = module.items,
                                onOpen = { nav.openSeason(it.seasonId) },
                            )
                        }
                    }
                    // 推荐流的排行榜行（只有番剧 / 国创的 v3 feed 会下发）；平板之前漏了
                    feed.ranks.forEachIndexed { index, rank ->
                        item(key = "rank-$index-${rank.title}", span = { GridItemSpan(maxLineSpan) }, contentType = "row") {
                            TabletPosterRow(
                                title = rank.title,
                                posters = rank.items,
                                onOpen = { nav.openSeason(it.seasonId) },
                            )
                        }
                    }
                    item(key = "hotHeader", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                        SectionHeader(
                            title = stringResource(R.string.pgc_hot, names[state.tab]),
                            action = stringResource(R.string.pgc_index_full),
                            onAction = { nav.navigate(PgcIndexRoute(state.type.ordinal)) },
                        )
                    }
                    items(feed.hot.size, key = { "${feed.hot[it].seasonId}-$it" }, contentType = { "poster" }) { index ->
                        val item = feed.hot[index]
                        PosterCard(data = item.toCard(), onClick = { nav.openSeason(item.seasonId) })
                    }
                    if (vm.updating) {
                        item(key = "loading", span = { GridItemSpan(maxLineSpan) }, contentType = "loading") {
                            LoadMoreIndicator()
                        }
                    }
                }
            }
        }
    }
}

/**
 * 平板上的一个横滚海报行：网页版板块（热播榜 / 运营位）和推荐流的排行榜行都用它。
 *
 * 做成横滚行而不是塞进下面的 6 列网格：一个板块 7 项，网格里会是 6 张 + 孤零零一张 + 5 个空位。
 */
@Composable
private fun TabletPosterRow(
    title: String,
    posters: List<PgcItem>,
    onOpen: (PgcItem) -> Unit,
) {
    Column {
        SectionHeader(
            title = title,
            modifier = Modifier.padding(top = 2.dp),
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 带上 index：同一剧目可能重复出现，只用 seasonId 会撞 key
            items(posters.size, key = { "${posters[it].seasonId}-$it" }, contentType = { "poster" }) { index ->
                val item = posters[index]
                PosterCard(data = item.toCard(), onClick = { onOpen(item) }, width = 120.dp)
            }
        }
    }
}

/** 横幅：圆角 28，横图 Crop + CinemaScrim；每 6 秒切换到下一条精选。 */
@Composable
private fun TabletBanner(
    items: List<CarouselData.CarouselItem>,
    state: PgcUiState,
    nav: NavController,
    modifier: Modifier,
) {
    if (items.isEmpty()) {
        PgcHeroPlaceholder(modifier)
    } else {
        val count by rememberUpdatedState(items.size)
        val pager = rememberPagerState { count }
        LaunchedEffect(pager) {
            while (true) {
                delay(6_000L)
                if (count > 1 && !pager.isScrollInProgress) {
                    pager.animateScrollToPage((pager.currentPage + 1) % count)
                }
            }
        }
        HorizontalPager(
            state = pager,
            modifier = modifier.clip(RoundedCornerShape(28.dp)),
        ) { page ->
            val item = items.getOrNull(page)
            if (item != null) TabletBannerPage(item, state, nav)
        }
    }
}

/** 横幅内容：左下 (28, 24) Column(spacedBy 8)：Eyebrow「本季热播 · {评分} 分」+ 标题 HeroTablet + 「看第 N 话」「追番」。 */
@Composable
private fun TabletBannerPage(item: CarouselData.CarouselItem, state: PgcUiState, nav: NavController) {
    LaunchedEffect(item) { state.model.ensureExtra(item) }
    val extra = state.model.extraOf(item)
    val rating = state.feed.ratingOf(extra?.seasonId ?: item.seasonId)
    val followed = state.follow.isFollowed(item, extra)
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { nav.openFeatured(item) }
    ) {
        AsyncImage(
            model = item.cover,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        CinemaScrim()
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 28.dp, end = 28.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                if (rating != null) stringResource(R.string.pgc_featured_rating, rating)
                else stringResource(R.string.pgc_featured),
                style = BvType.Eyebrow,
                color = Color.White,
                maxLines = 1,
            )
            Text(
                item.title,
                style = BvType.HeroTablet,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BvButton(
                    text = watchLabel(extra),
                    onClick = { nav.openFeatured(item) },
                    icon = painterResource(R.drawable.ic_play_arrow_24),
                )
                BvButton(
                    text = stringResource(if (followed) R.string.pgc_followed else R.string.pgc_follow),
                    onClick = { state.follow.toggle(item, extra) },
                    style = BvButtonStyle.Tonal,
                    icon = if (followed) painterResource(R.drawable.ic_check_24) else painterResource(R.drawable.ic_add_24),
                )
            }
        }
    }
}

/** 侧卡：width 300 圆角 28 surfaceContainer padding 18：「今天更新」+「周X」，3 行（海报 44×58 + 标题 + 「HH:mm 更新」）。 */
@Composable
private fun TabletTodayCard(
    filter: TimelineFilter,
    state: PgcUiState,
    nav: NavController,
    modifier: Modifier,
) {
    val weekdays = stringArrayResource(R.array.timeline_weekday)
    val today = remember { todayDayOfWeek() }
    val episodes = state.model.timelinesOf(filter).episodesOf(today)
    Column(
        modifier
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader(
            title = stringResource(R.string.pgc_today_update),
            action = weekdays.getOrElse(today - 1) { "" },
            onAction = { nav.navigate(PgcTimelineRoute()) },
        )
        when {
            episodes.isEmpty() && state.model.isTimelineLoading(filter) -> Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                LoadingIndicator()
            }

            episodes.isEmpty() -> Text(
                stringResource(R.string.pgc_today_empty),
                style = BvType.Small,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            else -> episodes.take(3).forEach { episode ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { nav.openSeason(episode.seasonId) },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = episode.thumbnail,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 44.dp, height = 58.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            episode.title,
                            style = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            stringResource(R.string.pgc_update_at, episode.publishTime),
                            style = BvType.Meta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
