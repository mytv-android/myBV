package com.github.mytv.bv.ui.feature.pgc

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import coil.compose.AsyncImage
import dev.aaa1115910.biliapi.entity.CarouselData
import dev.aaa1115910.biliapi.entity.pgc.PgcItem
import com.github.mytv.bv.appui.R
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
import com.github.mytv.bv.ui.navigation.FollowingSeasonRoute
import com.github.mytv.bv.ui.navigation.PgcIndexRoute
import kotlinx.coroutines.delay

/** 右边时间表的宽度；窗口不到 [WideWindow] 时窄一点 */
private val SideWidth = 380.dp
private val SideWidthNarrow = 320.dp
private val WideWindow = 960.dp

/**
 * 平板影视：标题行（6 个标签、索引、我的追番）；左边「有更新」、横幅、板块、热门网格，
 * 番剧和国创右边是整块时间表，各滚各的。
 */
@Composable
internal fun PgcTablet(nav: NavController, state: PgcUiState, embedded: Boolean = false) {
    val names = pgcTabNames()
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
                icon = painterResource(R.drawable.ic_subscriptions_24),
            )
        }
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            val side = if (maxWidth < WideWindow) SideWidthNarrow else SideWidth
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                TabletFeed(
                    nav,
                    state,
                    names[state.tab],
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                if (state.type.isBangumi) {
                    TimelinePane(
                        state.schedule,
                        state.follow,
                        nav,
                        bottomPadding = 24.dp,
                        modifier = Modifier
                            .width(side)
                            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(top = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TabletFeed(nav: NavController, state: PgcUiState, tabName: String, modifier: Modifier) {
    val feed = state.feed
    val vm = feed.vm
    val schedule = state.schedule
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
        if (!pendingScrollToTop || !feed.pageLoadFinished || feed.isEmpty) return@LaunchedEffect
        withFrameNanos { }
        if (gridState.isScrollInProgress) return@LaunchedEffect
        gridState.scrollToItem(0)
        pendingScrollToTop = false
    }
    gridState.LoadMoreEffect { if (feed.hot.isNotEmpty() && !pendingScrollToTop) feed.loadMore() }

    if (feed.isEmpty && schedule.updates.isEmpty()) {
        EmptyOrLoading(
            loading = vm.updating,
            modifier = modifier,
            message = stringResource(R.string.pgc_empty),
            onRetry = { vm.reloadAll() },
        )
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(132.dp),
        state = gridState,
        modifier = modifier,
        contentPadding = PaddingValues(bottom = bottom),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 「有更新」来得比横幅晚，有这一条垫在最前，插进来时网格还停在顶部
        item(key = "top", span = { GridItemSpan(maxLineSpan) }, contentType = "top") { Spacer(Modifier.height(1.dp)) }
        if (schedule.updates.isNotEmpty()) {
            item(key = "updates", span = { GridItemSpan(maxLineSpan) }, contentType = "updates") {
                UpdatesRow(
                    schedule,
                    state.follow,
                    onOpen = { nav.openSeason(it.seasonId) },
                    onAll = { nav.navigate(FollowingSeasonRoute) },
                    inset = 0.dp,
                )
            }
        }
        item(key = "hero", span = { GridItemSpan(maxLineSpan) }, contentType = "hero") {
            TabletBanner(
                items = feed.featured,
                state = state,
                nav = nav,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp),
            )
        }
        // 网页版的板块（热播榜 / 运营位）做成横滚行，而不是塞进网格：
        // 一个板块 7 项，网格里会孤零零剩一张
        feed.modules.forEachIndexed { index, module ->
            item(key = "module-$index-${module.style}", span = { GridItemSpan(maxLineSpan) }, contentType = "row") {
                TabletPosterRow(
                    feed = feed,
                    title = module.title,
                    posters = module.items,
                    onOpen = { nav.openSeason(it.seasonId) },
                )
            }
        }
        // 推荐流的排行榜行（只有番剧 / 国创的 v3 feed 会下发）
        feed.ranks.forEachIndexed { index, rank ->
            item(key = "rank-$index-${rank.title}", span = { GridItemSpan(maxLineSpan) }, contentType = "row") {
                TabletPosterRow(
                    feed = feed,
                    title = rank.title,
                    posters = rank.items,
                    onOpen = { nav.openSeason(it.seasonId) },
                )
            }
        }
        item(key = "hotHeader", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
            SectionHeader(
                title = stringResource(R.string.pgc_hot, tabName),
                modifier = Modifier.padding(top = 2.dp),
                action = stringResource(R.string.pgc_index_full),
                onAction = { nav.navigate(PgcIndexRoute(state.type.ordinal)) },
            )
        }
        // 带上 index：同一剧目可能重复出现，只用 seasonId 会撞 key
        items(feed.hot.size, key = { "${feed.hot[it].seasonId}-$it" }, contentType = { "poster" }) { index ->
            val item = feed.hot[index]
            PosterCard(data = feed.cardOf(item), onClick = { nav.openSeason(item.seasonId) })
        }
        if (vm.updating) {
            item(span = { GridItemSpan(maxLineSpan) }, contentType = "loading") { LoadMoreIndicator() }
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
    feed: PgcFeed,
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
                PosterCard(data = feed.cardOf(item), onClick = { onOpen(item) }, width = 120.dp)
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

/** 横幅内容：左下 (28, 24) Column(spacedBy 8)：Eyebrow「本季热播」+ 标题 HeroTablet + 「看第 N 话」「追番」。 */
@Composable
private fun TabletBannerPage(item: CarouselData.CarouselItem, state: PgcUiState, nav: NavController) {
    LaunchedEffect(item) { state.model.ensureExtra(item) }
    val extra = state.model.extraOf(item)
    val seasonId = state.model.seasonIdOf(item)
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
                stringResource(R.string.pgc_featured),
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
                if (seasonId != null) FeaturedFollowButton(state, item, seasonId)
            }
        }
    }
}
