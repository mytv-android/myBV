package com.github.mytv.bv.ui.feature.pgc

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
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
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.CinemaScrim
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.PosterCard
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.component.TvBackdrop
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.LocalTvFocusMemory
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.TvRowPivot
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.focus.tvFocusItem
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.designsystem.theme.CoverTheme
import com.github.mytv.bv.ui.feature.home.EmptyOrLoading
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.ui.navigation.FollowingSeasonRoute
import com.github.mytv.bv.ui.navigation.PgcIndexRoute
import com.github.mytv.bv.ui.navigation.PgcTimelineRoute
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.resizedImageUrl
import kotlinx.coroutines.delay

/** 内容行区域的顶边（原型 pgcTv：行 at top 318）。 */
private val TvRowsTop = 318.dp

/**
 * 电视影视（原型 pgcTv）：整页 CoverTheme(当前精选封面, forceDark)，TvBackdrop；
 * 顶栏 (96, 24, 48) 标签（聚焦即选中）+ 时钟；信息区 (96, 78) width 420（「▶ 看第 N 话」为初始焦点）；
 * 行 at (96, 318)：「热门」+ 排行榜各一行 PosterCard(112)。
 */
@Composable
internal fun PgcTv(
    nav: NavController,
    state: PgcUiState,
    embedded: Boolean = false,
    externalEntryPending: Boolean? = null,
    onExternalEntryDone: () -> Unit = {},
) {
    val names = pgcTabNames()
    val feed = state.feed
    val featured = feed.featured
    val type = state.type
    val model = state.model
    // 轮播接口失败（HTML 解析失败 / 风控）时用热门数据兜底，精选区不再整块空掉
    val heroItems = if (featured.isNotEmpty()) {
        featured
    } else {
        feed.hot.take(10).map {
            CarouselData.CarouselItem(
                cover = it.cover,
                title = it.title,
                seasonId = it.seasonId,
                episodeId = it.episodeId.takeIf { id -> id > 0 },
            )
        }
    }
    val current = if (heroItems.isEmpty()) null else heroItems[model.featuredIndex(type) % heroItems.size]

    // 精选为空但热门已有数据时，自动重试一次轮播接口
    LaunchedEffect(type, featured.isEmpty()) {
        if (featured.isEmpty() && feed.hot.isNotEmpty()) {
            delay(2_500L)
            if (featured.isEmpty()) feed.vm.retryCarousel()
        }
    }

    val playRequester = remember { FocusRequester() }
    val chipRequesters = remember { List(PgcTabs.size) { FocusRequester() } }
    var localEntryPending by remember { mutableStateOf(true) }
    val entryPending = externalEntryPending ?: localEntryPending
    fun finishEntry() {
        if (externalEntryPending == null) localEntryPending = false else onExternalEntryDone()
    }
    // 首页主标签占顶部 74dp；嵌入时把影视自己的分类和内容整体下移，避免两排标签重叠。
    val topOffset = if (embedded) 50.dp else 0.dp
    var focusInInfo by remember { mutableStateOf(false) }
    var focusInCarousel by remember { mutableStateOf(false) }
    var focusInRows by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var shownType by rememberSaveable { mutableIntStateOf(-1) }
    var pendingScrollToTop by rememberSaveable { mutableStateOf(true) }

    // 首次进入和切分类都等首页 SSR 结束、首屏内容进入 LazyColumn 后回顶一次。
    // 从详情返回时 shownType 已恢复，pending 为 false，保留原来的浏览位置。
    LaunchedEffect(type) {
        if (shownType != type.ordinal) {
            shownType = type.ordinal
            pendingScrollToTop = true
        }
    }
    LaunchedEffect(
        type,
        feed.pageLoadFinished,
        feed.featured.isNotEmpty(),
        feed.modules.size,
        feed.hot.isNotEmpty(),
        feed.ranks.isNotEmpty(),
        listState.isScrollInProgress,
    ) {
        if (!pendingScrollToTop || !feed.pageLoadFinished) return@LaunchedEffect
        if (feed.isEmpty) return@LaunchedEffect
        withFrameNanos { }
        if (focusInRows) {
            pendingScrollToTop = false
            return@LaunchedEffect
        }
        if (listState.isScrollInProgress) return@LaunchedEffect
        listState.scrollToItem(0)
        pendingScrollToTop = false
    }

    // 精选每 8 秒切换到下一条；焦点在信息区 / 海报轮播上时不切换
    LaunchedEffect(type, focusInInfo, focusInCarousel, heroItems.size) {
        if (focusInInfo || focusInCarousel || heroItems.size < 2) return@LaunchedEffect
        while (true) {
            delay(8_000L)
            model.setFeaturedIndex(type, (model.featuredIndex(type) + 1) % heroItems.size)
        }
    }

    // 初始焦点：「▶ 看第 N 话」；精选一直没有加载出来时聚焦当前标签
    val memory = LocalTvFocusMemory.current
    LaunchedEffect(entryPending, current != null) {
        if (!entryPending) return@LaunchedEffect
        if (current != null && memory?.restoreOnce() == true) {
            finishEntry()
            return@LaunchedEffect
        }
        if (current == null) {
            delay(1_500L)
            if (!entryPending) return@LaunchedEffect
            chipRequesters[state.tab].tryRequestFocus()
        } else {
            withFrameNanos { }
            if (!playRequester.tryRequestFocus()) chipRequesters[state.tab].tryRequestFocus()
        }
        finishEntry()
    }

    val content: @Composable () -> Unit = {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
        ) {
            TvBackdrop(cover = current?.cover)

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 96.dp, top = 24.dp + topOffset, end = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    (memory?.header ?: Modifier)
                        .onFocusChanged { if (it.hasFocus) finishEntry() }
                        .focusRestorer()
                        .focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    names.forEachIndexed { index, name ->
                        BvChip(
                            text = name,
                            selected = index == state.tab,
                            // 同旧电视版：在已选中的标签上按确认键重新加载该分类
                            onClick = { if (index == state.tab) feed.vm.reloadAll() else state.onTab(index) },
                            modifier = Modifier.focusRequester(chipRequesters[index]),
                            selectOnFocus = true,
                        )
                    }
                }
                if (!embedded) PgcTvClock()
            }

            // 索引是内容操作，不是分区标签：始终放在精选信息区的操作行里。
            // 信息区本身保持挂载，精选数据迟到时只插入标题和播放按钮，索引焦点不会丢。
            TvInfoBlock(
                item = current,
                state = state,
                nav = nav,
                playRequester = playRequester,
                modifier = Modifier
                    .padding(start = 96.dp, top = 78.dp + topOffset)
                    .width(420.dp)
                    .onFocusChanged {
                        focusInInfo = it.hasFocus
                        if (it.hasFocus) finishEntry()
                    },
            )
            if (current != null) {
                TvPosterCarousel(
                    items = heroItems,
                    currentIndex = model.featuredIndex(type) % heroItems.size,
                    onSelect = { model.setFeaturedIndex(type, it) },
                    onOpen = { nav.openFeatured(it) },
                    onFocusChanged = { focusInCarousel = it },
                    modifier = Modifier
                        .padding(start = 560.dp, top = 78.dp + topOffset, end = 48.dp)
                        .height(210.dp)
                        .fillMaxWidth(),
                )
            }

            if (feed.isEmpty && state.schedule.updates.isEmpty()) {
                EmptyOrLoading(
                    loading = feed.vm.updating,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 96.dp, top = 74.dp + topOffset),
                    message = stringResource(R.string.pgc_empty),
                    onRetry = { feed.vm.reloadAll() },
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(top = TvRowsTop + topOffset)
                        .onFocusChanged { focusInRows = it.hasFocus },
                ) {
                    TvPgcRows(
                        nav,
                        state,
                        names[state.tab],
                        listState,
                        loadMoreEnabled = !pendingScrollToTop,
                    )
                }
            }
        }
    }
    // 嵌入首页时沿用首页主题，保证外层的首页标签与影视内容使用同一套颜色。
    if (embedded) content() else CoverTheme(current?.cover, forceDark = true, content = content)
}

/**
 * 精选海报轮播：信息区右侧一排 3:4 海报，跟随 [currentIndex] 自动滚动；
 * 聚焦某张海报时同步精选信息，确认键打开详情。
 */
@Composable
private fun TvPosterCarousel(
    items: List<CarouselData.CarouselItem>,
    currentIndex: Int,
    onSelect: (Int) -> Unit,
    onOpen: (CarouselData.CarouselItem) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    // 用户聚焦海报时只同步信息，不再把该海报滚到最前，避免抢焦点
    var skipNextScroll by remember { mutableStateOf(false) }
    LaunchedEffect(currentIndex, items.size) {
        if (items.isEmpty()) return@LaunchedEffect
        if (skipNextScroll) {
            skipNextScroll = false
            return@LaunchedEffect
        }
        runCatching {
            listState.animateScrollToItem(currentIndex.coerceIn(0, items.lastIndex))
        }
    }
    LazyRow(
        state = listState,
        modifier = modifier.onFocusChanged { onFocusChanged(it.hasFocus) },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(end = 24.dp),
    ) {
        itemsIndexed(
            items = items,
            key = { index, item -> "${item.seasonId}-${item.episodeId}-$index" },
        ) { index, item ->
            Box(
                Modifier
                    .width(158.dp)
                    .height(210.dp)
                    .then(tvFocusItem("poster/$index"))
                    .bvFocus(scale = 1.06f, corner = 18.dp)
                    .onFocusChanged {
                        if (it.isFocused && index != currentIndex) {
                            skipNextScroll = true
                            onSelect(index)
                        }
                    }
                    .clickable { onOpen(item) }
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                AsyncImage(
                    model = item.cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                CinemaScrim()
                Text(
                    item.title,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp),
                    style = TextStyle(
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 信息区 Column(spacedBy 10)：Eyebrow「本季热播」、标题 Display 2 行、Meta 12sp「更新至第 N 话 · 每周五 23:00 · 风格」、
 * 按钮行（高 52）、标签行「时间表」「索引」「我的追番」。[item] 为空时只保留标签行，保证索引入口始终可用。
 */
@Composable
private fun TvInfoBlock(
    item: CarouselData.CarouselItem?,
    state: PgcUiState,
    nav: NavController,
    playRequester: FocusRequester,
    modifier: Modifier,
) {
    val extra = item?.let { state.model.extraOf(it) }
    val seasonId = item?.let { state.model.seasonIdOf(it) }
    val meta = extra?.progressLine(withStyles = true).orEmpty()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (item != null) {
            LaunchedEffect(item) { state.model.ensureExtra(item) }
            Text(
                stringResource(R.string.pgc_featured),
                style = BvType.Eyebrow,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
            Text(
                item.title,
                style = BvType.Display,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotEmpty()) {
                Text(
                    meta,
                    style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                Modifier
                    .padding(top = 6.dp)
                    .focusRestorer()
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BvButton(
                    text = watchLabel(extra),
                    onClick = { nav.openFeatured(item) },
                    modifier = Modifier.focusRequester(playRequester).then(tvFocusItem("hero/play")),
                    icon = painterResource(R.drawable.ic_play_arrow_24),
                    large = true,
                )
                if (seasonId != null) FeaturedFollowButton(state, item, seasonId, large = true)
            }
        }
        Row(
            Modifier
                .padding(top = 4.dp)
                .focusRestorer()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BvChip(
                text = stringResource(R.string.pgc_timeline_chip),
                selected = false,
                onClick = { nav.navigate(PgcTimelineRoute()) },
                modifier = tvFocusItem("hero/timeline"),
            )
            BvChip(
                text = stringResource(R.string.pgc_index),
                selected = false,
                onClick = { nav.navigate(PgcIndexRoute(state.type.ordinal)) },
                modifier = tvFocusItem("hero/index"),
            )
            BvChip(
                text = stringResource(R.string.pgc_my_following),
                selected = false,
                onClick = { nav.navigate(FollowingSeasonRoute) },
                modifier = tvFocusItem("hero/following"),
            )
        }
    }
}

/** 行区域：TvColumnPivot { LazyColumn }，每行 SectionHeader + TvRowPivot { LazyRow(spacedBy 16, top 12, end 48) }。 */
@Composable
private fun TvPgcRows(
    nav: NavController,
    state: PgcUiState,
    tabName: String,
    listState: LazyListState,
    loadMoreEnabled: Boolean,
) {
    val feed = state.feed
    val schedule = state.schedule
    val today = schedule.days.firstOrNull { it.isToday }?.let(schedule::episodesOf).orEmpty()
    TvColumnPivot {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 27.dp),
        ) {
            // 「有更新」和今天的时间表来得晚，有这一条垫在最前，插进来时列表还停在顶部
            item(key = "top", contentType = "top") { Spacer(Modifier.height(1.dp)) }
            if (schedule.updates.isNotEmpty()) {
                item(key = "updates", contentType = "season-row") {
                    TvRow(
                        title = stringResource(R.string.pgc2_updates),
                        action = stringResource(R.string.pgc2_all_count, schedule.watchingTotal),
                        onAction = { nav.navigate(FollowingSeasonRoute) },
                    ) {
                        itemsIndexed(schedule.updates, key = { index, it -> safeLazyKey(it.seasonId, index) }) { index, season ->
                            FollowedPoster(
                                season,
                                onClick = { nav.openSeason(season.seasonId) },
                                onLongClick = { state.follow.click(season.seasonId, season.title) },
                                modifier = tvFocusItem("updates/$index"),
                                width = 112.dp,
                            )
                        }
                    }
                }
            }
            if (state.type.isBangumi && today.isNotEmpty()) {
                item(key = "today", contentType = "season-row") {
                    TvRow(
                        title = stringResource(R.string.pgc_today_update),
                        action = stringResource(R.string.pgc2_timeline_full),
                        onAction = { nav.navigate(PgcTimelineRoute()) },
                    ) {
                        itemsIndexed(today, key = { index, it -> safeLazyKey(it.seasonId, index) }) { index, episode ->
                            PosterCard(
                                title = episode.title,
                                cover = episode.cover.resizedImageUrl(ImageSize.SeasonCoverThumbnail),
                                onClick = { nav.openSeason(episode.seasonId) },
                                onLongClick = { state.follow.click(episode.seasonId, episode.title) },
                                modifier = tvFocusItem("today/$index"),
                                width = 112.dp,
                                rating = if (schedule.isFollowed(episode)) stringResource(R.string.timeline_followed) else null,
                                subtitle = "${episode.time} ${episodeNote(episode)}",
                            )
                        }
                    }
                }
            }
            // 网页版的板块（热播榜 / 推荐 / 运营位），按页面顺序渲染在「热门」上面：
            // 电影 / 电视剧 / 纪录片 / 综艺的推荐流没有排行榜模块，这些板块是那部分内容唯一的来源
            feed.modules.forEachIndexed { index, module ->
                item(key = "module-$index-${module.style}", contentType = "row") {
                    TvPosterRow(
                        feed = feed,
                        title = module.title,
                        posters = module.items,
                        onOpen = { nav.openSeason(it.seasonId) },
                    )
                }
            }
            if (feed.hot.isNotEmpty()) {
                item(key = "hot", contentType = "row") {
                    TvPosterRow(
                        feed = feed,
                        title = stringResource(R.string.pgc_hot, tabName),
                        posters = feed.hot,
                        onOpen = { nav.openSeason(it.seasonId) },
                        onLoadMore = { if (loadMoreEnabled) feed.loadMore() },
                        action = stringResource(R.string.pgc_index_full),
                        onAction = { nav.navigate(PgcIndexRoute(state.type.ordinal)) },
                    )
                }
            }
            // key 带上下标：榜单标题只是展示用，接口翻页会重复下发同名榜单，不能单独作为 key
            itemsIndexed(feed.ranks, key = { index, rank -> "rank-$index-${rank.title}" }, contentType = { _, _ -> "row" }) { _, rank ->
                TvPosterRow(
                    feed = feed,
                    title = rank.title,
                    posters = rank.items,
                    onOpen = { nav.openSeason(it.seasonId) },
                )
            }
            if (feed.vm.updating) {
                item(contentType = "loading") { LoadMoreIndicator() }
            }
        }
    }
}

@Composable
private fun TvPosterRow(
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
    TvRow(title, action, onAction, rowState) {
        // 带上 index：同一剧目在推荐/排行榜里可能重复出现，只用 seasonId 会撞 key
        items(posters.size, key = { "${posters[it].seasonId}-$it" }, contentType = { "poster" }) { index ->
            val item = posters[index]
            PosterCard(
                data = feed.cardOf(item),
                onClick = { onOpen(item) },
                modifier = tvFocusItem("$title/$index/${item.seasonId}"),
                width = 112.dp,
            )
        }
    }
}

/** 一行：标题 + 横滑的卡片 */
@Composable
private fun TvRow(
    title: String,
    action: String?,
    onAction: (() -> Unit)?,
    rowState: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    Column {
        SectionHeader(
            title = title,
            action = action,
            onAction = onAction,
            modifier = Modifier.padding(start = 96.dp, end = 48.dp),
        )
        TvRowPivot {
            LazyRow(
                state = rowState,
                // 视口从导航轨右边缘（收起 76dp）开始：往右翻的时候榜单不会滑到侧边栏下面
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 76.dp)
                    .focusRestorer()
                    .focusGroup(),
                contentPadding = PaddingValues(start = 24.dp, end = 48.dp, top = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                content = content,
            )
        }
    }
}
