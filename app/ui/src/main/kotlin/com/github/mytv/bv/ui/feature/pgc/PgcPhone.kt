package com.github.mytv.bv.ui.feature.pgc

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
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
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.CinemaScrim
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.PosterCard
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.home.EmptyOrLoading
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.navigation.FollowingSeasonRoute
import com.github.mytv.bv.ui.navigation.LocalBottomBarPadding
import com.github.mytv.bv.ui.navigation.PgcIndexRoute
import com.github.mytv.bv.ui.navigation.PgcTimelineRoute
import com.github.mytv.bv.ui.navigation.SearchRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 时间表先列这么多，其余的点一下展开 */
private const val TimelinePreview = 5

/**
 * 手机影视：分类标签、「有更新」、时间表、精选轮播、板块、热门、榜单。
 * 折叠屏、双面屏左边一屏也是它，时间表在另一屏，[withTimeline] 传 false。
 */
@Composable
internal fun PgcPhone(
    nav: NavController,
    state: PgcUiState,
    embedded: Boolean = false,
    withTimeline: Boolean = true,
) {
    val names = pgcTabNames()
    val feed = state.feed
    val vm = feed.vm
    val schedule = state.schedule
    val showTimeline = withTimeline && state.type.isBangumi
    var expanded by rememberSaveable(schedule.selected, schedule.scope) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var pulling by remember { mutableStateOf(false) }
    val bottom = LocalBottomBarPadding.current + 16.dp

    // 首次进入和切分类都等首页 SSR 结束、首屏内容进入列表后回顶一次；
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
        listState.isScrollInProgress,
    ) {
        if (!pendingScrollToTop || !feed.pageLoadFinished || feed.isEmpty) return@LaunchedEffect
        withFrameNanos { }
        if (listState.isScrollInProgress) return@LaunchedEffect
        listState.scrollToItem(0)
        pendingScrollToTop = false
    }
    listState.LoadMoreEffect { if (feed.hot.isNotEmpty() && !pendingScrollToTop) feed.loadMore() }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        if (!embedded) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(start = 20.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.pgc_title),
                    style = BvType.PageTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PhoneEntries(nav, state)
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_search_24),
                        contentDescription = stringResource(R.string.ds_search),
                        onClick = { nav.navigate(SearchRoute()) },
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(names, key = { index, name -> safeLazyKey(name, index) }, contentType = { _, _ -> "tab" }) { index, name ->
                    BvChip(text = name, selected = index == state.tab, onClick = { state.onTab(index) })
                }
            }
            if (embedded) Row(Modifier.padding(end = 8.dp)) { PhoneEntries(nav, state) }
        }
        PullToRefreshBox(
            isRefreshing = pulling,
            onRefresh = {
                pulling = true
                vm.reloadAll()
                schedule.reload()
                scope.launch {
                    delay(600)
                    withTimeoutOrNull(15_000L) { snapshotFlow { vm.updating }.first { !it } }
                    pulling = false
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            if (feed.isEmpty && schedule.updates.isEmpty() && !showTimeline) {
                EmptyOrLoading(
                    loading = vm.updating || pulling,
                    modifier = Modifier.fillMaxSize(),
                    message = stringResource(R.string.pgc_empty),
                    onRetry = { vm.reloadAll() },
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = bottom),
                ) {
                    // 「有更新」和时间表比下面的内容来得晚，有这一条垫在最前，插进来时列表还停在顶部
                    item(key = "top", contentType = "top") { Spacer(Modifier.height(1.dp)) }
                    if (schedule.updates.isNotEmpty()) {
                        item(key = "updates", contentType = "updates") {
                            UpdatesRow(
                                schedule,
                                state.follow,
                                onOpen = { nav.openSeason(it.seasonId) },
                                onAll = { nav.navigate(FollowingSeasonRoute) },
                                inset = 16.dp,
                            )
                        }
                    }
                    if (showTimeline) {
                        item(key = "timelineHeader", contentType = "header") {
                            SectionHeader(
                                title = stringResource(R.string.timeline_title),
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                                action = stringResource(R.string.pgc2_timeline_full),
                                onAction = { nav.navigate(PgcTimelineRoute()) },
                            )
                        }
                        item(key = "days", contentType = "days") { DayBar(schedule, Modifier.padding(bottom = 6.dp)) }
                        val episodes = schedule.days.getOrNull(schedule.selected)?.let(schedule::episodesOf).orEmpty()
                        if (episodes.isEmpty()) {
                            item(key = "dayEmpty", contentType = "dayEmpty") {
                                Box(Modifier.fillMaxWidth().height(120.dp)) { TimelineNotice(schedule, empty = true) }
                            }
                        }
                        val shown = if (expanded) episodes else episodes.take(TimelinePreview)
                        itemsIndexed(shown, key = { index, episode -> "${episode.seasonId}-$index" }, contentType = { _, _ -> "episode" }) { _, episode ->
                            TimelineRow(
                                episode,
                                schedule,
                                state.follow,
                                onOpen = { nav.openSeason(episode.seasonId) },
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                        }
                        if (shown.size < episodes.size) {
                            item(key = "dayMore", contentType = "dayMore") {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BvButton(
                                        text = stringResource(R.string.pgc2_day_more, episodes.size - shown.size),
                                        onClick = { expanded = true },
                                        style = BvButtonStyle.Tonal,
                                        height = 34.dp,
                                        horizontalPadding = 16.dp,
                                    )
                                }
                            }
                        }
                    }
                    if (feed.featured.isNotEmpty()) {
                        item(key = "carousel", contentType = "carousel") {
                            PhoneCarousel(
                                items = feed.featured,
                                state = state,
                                onOpen = { nav.openFeatured(it) },
                            )
                        }
                    }
                    // 网页版的板块（热播榜 / 推荐 / 运营位），按页面顺序渲染在「热门」上面
                    feed.modules.forEachIndexed { index, module ->
                        item(key = "module-$index-${module.style}", contentType = "row") {
                            PhoneFeedRow(
                                feed = feed,
                                title = module.title,
                                posters = module.items,
                                onOpen = { nav.openSeason(it.seasonId) },
                            )
                        }
                    }
                    if (feed.hot.isNotEmpty()) {
                        item(key = "hot", contentType = "row") {
                            PhoneFeedRow(
                                feed = feed,
                                title = stringResource(R.string.pgc_hot, names[state.tab]),
                                posters = feed.hot,
                                onOpen = { nav.openSeason(it.seasonId) },
                                onLoadMore = feed::loadMore,
                                action = stringResource(R.string.pgc_index_full),
                                onAction = { nav.navigate(PgcIndexRoute(state.type.ordinal)) },
                            )
                        }
                    }
                    // key 带上下标：榜单标题只是展示用，接口翻页会重复下发同名榜单，不能单独作为 key
                    itemsIndexed(feed.ranks, key = { index, rank -> "rank-$index-${rank.title}" }, contentType = { _, _ -> "row" }) { _, rank ->
                        PhoneFeedRow(
                            feed = feed,
                            title = rank.title,
                            posters = rank.items,
                            onOpen = { nav.openSeason(it.seasonId) },
                        )
                    }
                    if (vm.updating) {
                        item(contentType = "loading") { LoadMoreIndicator() }
                    } else if (feed.isEmpty) {
                        item(contentType = "empty") {
                            EmptyOrLoading(
                                loading = false,
                                modifier = Modifier.fillMaxWidth().height(180.dp),
                                message = stringResource(R.string.pgc_empty),
                                onRetry = { vm.reloadAll() },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 我的追番、索引 */
@Composable
private fun PhoneEntries(nav: NavController, state: PgcUiState) {
    BvIconButton(
        icon = painterResource(R.drawable.ic_subscriptions_24),
        contentDescription = stringResource(R.string.pgc_my_following),
        onClick = { nav.navigate(FollowingSeasonRoute) },
    )
    BvIconButton(
        icon = painterResource(R.drawable.ic_tune_24),
        contentDescription = stringResource(R.string.pgc_index),
        onClick = { nav.navigate(PgcIndexRoute(state.type.ordinal)) },
    )
}

/**
 * 竖海报轮播：padding(top 14, 水平 16) 高 290，HorizontalMultiBrowseCarousel(220, 8, 34, 90)。
 * 每项 3:4 Crop，maskClip 圆角 28；大项显示 CinemaScrim + 左下 (14,14) 标题 19sp + 「更新至第 N 话 · 每周五 23:00」。
 */
@Composable
private fun PhoneCarousel(
    items: List<CarouselData.CarouselItem>,
    state: PgcUiState,
    onOpen: (CarouselData.CarouselItem) -> Unit,
) {
    val count by rememberUpdatedState(items.size)
    val carouselState = rememberCarouselState { count }
    HorizontalMultiBrowseCarousel(
        state = carouselState,
        preferredItemWidth = 220.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp)
            .height(290.dp),
        itemSpacing = 8.dp,
        minSmallItemWidth = 34.dp,
        maxSmallItemWidth = 90.dp,
    ) { index ->
        val item = items.getOrNull(index)
        if (item != null) {
            LaunchedEffect(item) { state.model.ensureExtra(item) }
            val extra = state.model.extraOf(item)
            val line = extra?.progressLine().orEmpty()
            val info = carouselItemDrawInfo
            Box(
                Modifier
                    .fillMaxSize()
                    .maskClip(RoundedCornerShape(28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onOpen(item) }
            ) {
                AsyncImage(
                    model = item.cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = info.textAlpha() }
                ) {
                    CinemaScrim()
                    Column(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                    ) {
                        Text(
                            item.title,
                            style = TextStyle(fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold),
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (line.isNotEmpty()) {
                            Text(
                                line,
                                style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
                                color = Color.White.copy(alpha = .85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 分区 feed 行：SectionHeader + LazyRow PosterCard(width 112)。 */
@Composable
private fun PhoneFeedRow(
    feed: PgcFeed,
    title: String,
    posters: List<PgcItem>,
    onOpen: (PgcItem) -> Unit,
    onLoadMore: (() -> Unit)? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val rowState = rememberLazyListState()
    if (onLoadMore != null) rowState.LoadMoreEffect { if (posters.isNotEmpty()) onLoadMore() }
    Column {
        SectionHeader(
            title = title,
            action = action,
            onAction = onAction,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 带上 index：同一剧目可能重复出现，只用 seasonId 会撞 key
            items(posters.size, key = { "${posters[it].seasonId}-$it" }, contentType = { "poster" }) { index ->
                val item = posters[index]
                PosterCard(data = feed.cardOf(item), onClick = { onOpen(item) }, width = 112.dp)
            }
        }
    }
}
