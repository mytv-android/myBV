package com.github.mytv.bv.ui.feature.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import dev.aaa1115910.biliapi.entity.ugc.UgcItem
import dev.aaa1115910.biliapi.entity.ugc.UgcTypeV2
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.carddata.VideoCardData
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.CoverTextShadow
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.TvBackdrop
import com.github.mytv.bv.ui.designsystem.component.VideoCard
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.BvKey
import com.github.mytv.bv.ui.designsystem.focus.LocalTvFocusMemory
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.TvRowPivot
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.focus.onBvKey
import com.github.mytv.bv.ui.designsystem.focus.rememberTvFocusMemory
import com.github.mytv.bv.ui.designsystem.focus.tvFocusItem
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.live.LiveScreen
import com.github.mytv.bv.ui.feature.pgc.PgcScreen
import com.github.mytv.bv.ui.navigation.LoginRoute
import com.github.mytv.bv.ui.navigation.OnTopLevelRefresh
import com.github.mytv.bv.ui.navigation.TopLevel
import com.github.mytv.bv.ui.navigation.TvReturnToContent
import com.github.mytv.bv.ui.navigation.openVideo
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val ChipRecommend = PageRecommend
private const val ChipPopular = PagePopular
private const val ChipRegion = PageRegion
private const val ChipPgc = PagePgc
private const val ChipLive = PageLive
private const val ChipFollowing = 5

/** 「推荐」页里分区行的个数（前 5 个分区）。 */
private const val TvRecommendRegionRows = 5

/** LazyColumn 顶部留给顶栏标签的空间。 */
private val TvContentTop = 74.dp

/**
 * 电视首页（原型 homeTv）：TvBackdrop(当前精选封面) + 顶栏标签（聚焦即选中）与时钟 + 内容。
 * 「推荐」：精选信息区（固定 292dp，「播放」为初始焦点，每 8 秒切换，圆点支持左右切换）+ 为你推荐 / 热门 / 前 5 个分区各一行。
 * 「热门」「关注」：4 列网格；「分区」：31 个分区各一行（原型未画，照旧电视版：热门/动态为网格，分区按分区浏览）。
 */
@Composable
internal fun HomeTv(nav: NavController, state: HomeState) {
    var chip by rememberSaveable { mutableIntStateOf(ChipRecommend) }
    val recommendList = rememberLazyListState()
    val popularGrid = rememberLazyGridState()
    val regionList = rememberLazyListState()
    val followingGrid = rememberLazyGridState()
    var chipsFocused by remember { mutableStateOf(false) }
    // 影视、直播自己滚动，滚没滚走由它们报上来
    var embeddedAtTop by remember { mutableStateOf(true) }
    // 每次进入页面（含从详情返回）只做一次初始焦点
    var entryPending by remember { mutableStateOf(true) }
    val chipRequesters = remember { List(6) { FocusRequester() } }
    val focusMemory = rememberTvFocusMemory()
    TvReturnToContent { focusMemory.focusSaved() || chipRequesters[chip].tryFocus() }

    val featured = state.featured
    var featuredIndex by rememberSaveable { mutableIntStateOf(0) }
    val current = if (featured.isEmpty()) null else featured[featuredIndex % featured.size]
    OnTopLevelRefresh(TopLevel.Home) {
        when (chip) {
            ChipRecommend -> state.refreshRecommend()
            ChipPopular -> state.refreshPopular()
            ChipRegion -> state.refreshCurrentRegion()
            ChipFollowing -> state.refreshDynamic()
        }
    }

    LaunchedEffect(Unit) {
        state.ensureRecommend()
        state.ensurePopular()
    }

    val topThreshold = with(LocalDensity.current) { 8.dp.roundToPx() }
    val atTop by remember(topThreshold) {
        derivedStateOf {
            when (chip) {
                ChipRecommend -> recommendList.isNearTop(topThreshold)
                ChipPopular -> popularGrid.isNearTop(topThreshold)
                ChipRegion -> regionList.isNearTop(topThreshold)
                ChipFollowing -> followingGrid.isNearTop(topThreshold)
                else -> embeddedAtTop
            }
        }
    }
    // 内容滚动到顶栏下面时隐藏顶栏，避免与卡片重叠；焦点在标签上时始终显示
    val barAlpha by animateFloatAsState(
        if (atTop || chipsFocused) 1f else 0f,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "tvTopBar",
    )
    // 滚下去之后焦点回到标签上，标签后面压着卡片，垫一层底色才看得清
    val barScrim by animateFloatAsState(
        if (chipsFocused && !atTop) 1f else 0f,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "tvTopBarScrim",
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            // 遥控器菜单键刷新当前信息流（推荐 / 热门）
            .onBvKey { key ->
                if (key != BvKey.Menu) return@onBvKey false
                when (chip) {
                    ChipRecommend -> {
                        state.refreshRecommend()
                        true
                    }

                    ChipPopular -> {
                        state.refreshPopular()
                        true
                    }

                    else -> false
                }
            }
    ) {
        if (chip == ChipRecommend) TvBackdrop(cover = current?.cover)

        CompositionLocalProvider(LocalTvFocusMemory provides focusMemory) {
            when (chip) {
                ChipRecommend -> TvRecommendContent(
                    nav = nav,
                    state = state,
                    listState = recommendList,
                    featuredIndex = featuredIndex,
                    onFeaturedIndex = { featuredIndex = it },
                    entryPending = entryPending,
                    onEntryDone = { entryPending = false },
                )

                ChipPopular -> TvGridContent(
                    gridState = popularGrid,
                    cards = state.popular.popularVideoList.toList(),
                    cardKey = { it.aid },
                    toCard = { it.toCard() },
                    loading = state.popular.loading,
                    onOpen = { nav.openVideo(it) },
                    onLoadMore = state::loadMorePopular,
                    entryPending = entryPending,
                    fallbackRequester = chipRequesters[ChipPopular],
                    onEntryDone = { entryPending = false },
                )

                ChipRegion -> TvRegionContent(
                    nav = nav,
                    state = state,
                    listState = regionList,
                    entryPending = entryPending,
                    fallbackRequester = chipRequesters[ChipRegion],
                    onEntryDone = { entryPending = false },
                )

                ChipPgc -> PgcScreen(
                    nav = nav,
                    embedded = true,
                    tvEntryPending = entryPending,
                    onTvEntryDone = { entryPending = false },
                )

                ChipLive -> LiveScreen(
                    nav = nav,
                    embedded = true,
                    tvEntryPending = entryPending,
                    onTvEntryDone = { entryPending = false },
                    onTvEntryRequest = { entryPending = true },
                    onTvAtTopChange = { embeddedAtTop = it },
                )

                ChipFollowing -> {
                    LaunchedEffect(Unit) { state.ensureDynamic() }
                    if (!state.dynamic.isLogin) {
                        val loginRequester = remember { FocusRequester() }
                        PageMessage(
                            message = stringResource(R.string.home_login_required),
                            onRetry = { nav.navigate(LoginRoute) },
                            actionText = stringResource(R.string.me_login),
                            actionModifier = Modifier.focusRequester(loginRequester),
                        )
                        LaunchedEffect(entryPending) {
                            if (entryPending) {
                                withFrameNanos { }
                                if (!loginRequester.tryFocus()) chipRequesters[ChipFollowing].tryFocus()
                                entryPending = false
                            }
                        }
                    } else {
                        TvGridContent(
                            gridState = followingGrid,
                            cards = state.dynamic.dynamicVideoList.toList(),
                            cardKey = { it.aid },
                            toCard = { it.toCard() },
                            loading = state.dynamic.loadingVideo,
                            onOpen = { nav.openVideo(it) },
                            onLoadMore = state::loadMoreDynamic,
                            entryPending = entryPending,
                            fallbackRequester = chipRequesters[ChipFollowing],
                            onEntryDone = { entryPending = false },
                        )
                    }
                }
            }
        }

        val surface = MaterialTheme.colorScheme.surface
        Box(
            Modifier
                .fillMaxWidth()
                .height(TvContentTop + 36.dp)
                .graphicsLayer { alpha = barScrim }
                .background(Brush.verticalGradient(0.6f to surface, 1f to surface.copy(alpha = 0f))),
        )
        TvTopBar(
            chip = chip,
            requesters = chipRequesters,
            onSelect = { chip = it },
            onReselect = {
                // 同旧电视版：在已选中的标签上按确认键刷新该页
                when (it) {
                    ChipRecommend -> state.refreshRecommend()
                    ChipPopular -> state.refreshPopular()
                    ChipFollowing -> state.refreshDynamic()
                }
            },
            onDown = { entryPending = true },
            alpha = { barAlpha },
            modifier = focusMemory.header,
            onFocusChanged = {
                chipsFocused = it
                // 用户已经自己把焦点移到标签上，不再做初始焦点
                if (it) entryPending = false
            },
        )
    }
}

private fun LazyListState.isNearTop(threshold: Int) =
    firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset <= threshold

private fun LazyGridState.isNearTop(threshold: Int) =
    firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset <= threshold

/** requestFocus 不抛异常且成功时返回 true。 */
private fun FocusRequester.tryFocus(): Boolean =
    runCatching { requestFocus(FocusDirection.Enter) }.getOrDefault(false)

/** 顶栏 at (left 96, top 24, right 48)：标签（聚焦即选中）+ 时钟。 */
@Composable
private fun TvTopBar(
    chip: Int,
    requesters: List<FocusRequester>,
    onSelect: (Int) -> Unit,
    onReselect: (Int) -> Unit,
    onDown: () -> Unit,
    alpha: () -> Float,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = homeTabs() + stringResource(R.string.home_tab_following)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 96.dp, top = 24.dp, end = 48.dp)
            .graphicsLayer { this.alpha = alpha() },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier
                .onFocusChanged { onFocusChanged(it.hasFocus) }
                // ↓ 从标签进入内容：交给内容侧的焦点请求器，默认焦点搜索在网格里会丢焦点
                .onBvKey { key -> if (key == BvKey.Down) { onDown(); true } else false }
                .focusRestorer()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            labels.forEachIndexed { index, label ->
                BvChip(
                    text = label,
                    selected = chip == index,
                    onClick = { if (chip == index) onReselect(index) else onSelect(index) },
                    modifier = Modifier.focusRequester(requesters[index]),
                    selectOnFocus = true,
                )
            }
        }
        TvClock()
    }
}

/** 时钟「HH:mm」15sp SemiBold，每分钟刷新。精选封面会铺到它下面，加一圈暗影，亮图上也看得清。 */
@Composable
private fun TvClock() {
    val format = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    var text by remember { mutableStateOf(format.format(Date())) }
    LaunchedEffect(Unit) {
        while (true) {
            text = format.format(Date())
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    Text(
        text,
        style = TextStyle(
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum",
            shadow = CoverTextShadow,
        ),
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * 「推荐」页的纵向列表滚动：0.30 枢轴（同 TvColumnPivot），但焦点在精选信息区时回到顶部，
 * 否则聚焦「播放」会把精选标题滚到顶栏下面。
 */
private class TvHomeColumnSpec(private val topLock: () -> Float?) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        topLock() ?: (offset - containerSize * 0.30f)
}

@Composable
private fun TvRecommendContent(
    nav: NavController,
    state: HomeState,
    listState: LazyListState,
    featuredIndex: Int,
    onFeaturedIndex: (Int) -> Unit,
    entryPending: Boolean,
    onEntryDone: () -> Unit,
) {
    val featured = state.featured
    val recommend = state.recommend.recommendVideoList
    val popular = state.popular.popularVideoList
    val playRequester = remember { FocusRequester() }
    // 行焦点请求器：索引 = LazyColumn 的 item 索引（0 是精选信息区）
    val rowRequesters = remember { List(3 + TvRecommendRegionRows) { FocusRequester() } }
    var savedRow by rememberSaveable { mutableIntStateOf(0) }
    var focusInFeatured by remember { mutableStateOf(false) }
    val spec = remember(listState) {
        TvHomeColumnSpec {
            if (focusInFeatured && listState.firstVisibleItemIndex == 0) {
                -listState.firstVisibleItemScrollOffset.toFloat()
            } else null
        }
    }

    // 精选每 8 秒切到下一条；焦点在精选区时不切换
    LaunchedEffect(focusInFeatured, featuredIndex, featured.size) {
        if (focusInFeatured || featured.size < 2) return@LaunchedEffect
        var index = featuredIndex
        while (true) {
            delay(8_000L)
            index = (index + 1) % featured.size
            onFeaturedIndex(index)
        }
    }

    if (featured.isEmpty()) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(start = 96.dp)
        ) {
            EmptyOrLoading(
                loading = state.recommend.loading || state.recommend.refreshing,
                modifier = Modifier.fillMaxSize(),
                onRetry = state::loadMoreRecommend,
            )
        }
        return
    }
    val current = featured[featuredIndex % featured.size]

    // 初始焦点：「播放」；从详情返回时回到之前所在的行；在标签行按 ↓ 时也重新进入内容
    val memory = LocalTvFocusMemory.current
    LaunchedEffect(entryPending) {
        if (!entryPending) return@LaunchedEffect
        if (memory?.restoreOnce() == true) {
            onEntryDone()
            return@LaunchedEffect
        }
        withFrameNanos { }
        val row = savedRow
        val restored = row > 0 &&
            listState.layoutInfo.visibleItemsInfo.any { it.index == row } &&
            rowRequesters[row].tryFocus()
        if (!restored) {
            if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                listState.scrollToItem(0)
                withFrameNanos { }
            }
            playRequester.tryFocus()
        }
        onEntryDone()
    }

    TvColumnPivot {
        CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = TvContentTop, bottom = 27.dp),
            ) {
                item(key = "featured", contentType = "featured") {
                    TvFeaturedBlock(
                        item = current,
                        state = state,
                        playRequester = playRequester,
                        onOpen = { nav.openVideo(current.toCard()) },
                        featuredCount = featured.size,
                        featuredIndex = featuredIndex % featured.size,
                        onFeaturedIndex = onFeaturedIndex,
                        modifier = Modifier.onFocusChanged {
                            focusInFeatured = it.hasFocus
                            if (it.hasFocus) savedRow = 0
                        },
                    )
                }
                item(key = "forYou", contentType = "row") {
                    // 精选已展示的前 5 条不再重复
                    TvVideoRow(
                        title = stringResource(R.string.home_for_you),
                        hint = stringResource(R.string.home_more_rows_hint),
                        cards = recommend.toList().drop(featured.size),
                        cardKey = { it.aid },
                        toCard = { it.toCard() },
                        loading = state.recommend.loading,
                        onOpen = { nav.openVideo(it) },
                        onLoadMore = state::loadMoreRecommend,
                        requester = rowRequesters[1],
                        onFocused = { savedRow = 1 },
                    )
                }
                item(key = "popular", contentType = "row") {
                    TvVideoRow(
                        title = stringResource(R.string.home_tab_popular),
                        cards = popular.toList(),
                        cardKey = { it.aid },
                        toCard = { it.toCard() },
                        loading = state.popular.loading,
                        onOpen = { nav.openVideo(it) },
                        onLoadMore = state::loadMorePopular,
                        requester = rowRequesters[2],
                        onFocused = { savedRow = 2 },
                    )
                }
                items(TvRecommendRegionRows, key = { "region$it" }, contentType = { "row" }) { index ->
                    TvRegionRow(
                        nav = nav,
                        state = state,
                        type = HomeRegions[index],
                        requester = rowRequesters[3 + index],
                        onFocused = { savedRow = 3 + index },
                    )
                }
            }
        }
    }
}

/**
 * 精选信息区：Column(start 96, width 430, spacedBy 8)，整块高 292。
 * 「今日精选 · 分区」、标题（Display，2 行）、「播放 · 时长 · UP」、简介（按需取，取不到隐藏）、按钮行与轮播圆点。
 */
@Composable
private fun TvFeaturedBlock(
    item: UgcItem,
    state: HomeState,
    playRequester: FocusRequester,
    onOpen: () -> Unit,
    featuredCount: Int,
    featuredIndex: Int,
    onFeaturedIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(item.aid) { state.loadFeaturedExtra(item.aid) }
    Column(
        modifier
            .padding(start = 96.dp)
            .width(430.dp)
            .height(292.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Crossfade(
            targetState = item,
            animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
            label = "tvFeaturedText",
        ) { shown ->
            TvFeaturedText(shown, state)
        }
        Row(
            Modifier
                .padding(top = 6.dp)
                .focusRestorer()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BvButton(
                text = stringResource(R.string.home_play),
                onClick = onOpen,
                modifier = Modifier.focusRequester(playRequester).then(tvFocusItem("hero/play")),
                icon = painterResource(R.drawable.ic_play_arrow_24),
                large = true,
            )
            BvButton(
                text = stringResource(R.string.home_watch_later),
                onClick = { state.addToView(item.aid) },
                modifier = tvFocusItem("hero/later"),
                style = BvButtonStyle.Tonal,
                icon = painterResource(R.drawable.ic_watch_later_24),
                large = true,
            )
            BvIconButton(
                icon = painterResource(R.drawable.ic_thumb_up_24),
                contentDescription = stringResource(R.string.home_like),
                onClick = { state.toggleLike(item.aid) },
                modifier = tvFocusItem("hero/like"),
                style = if (state.isLiked(item.aid)) BvIconButtonStyle.Filled else BvIconButtonStyle.Tonal,
                size = 52.dp,
            )
        }
        if (featuredCount > 1) {
            TvFeaturedIndicator(
                count = featuredCount,
                selectedIndex = featuredIndex,
                onSelect = onFeaturedIndex,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@Composable
private fun TvFeaturedText(item: UgcItem, state: HomeState) {
    val extra = state.extraOf(item.aid)
    val card = remember(item) { item.toCard() }
    val meta = listOfNotNull(
        card.playString.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.home_play_count, it) },
        card.timeString.takeIf { it.isNotEmpty() },
        card.upName.takeIf { it.isNotEmpty() },
    ).joinToString(" · ")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (extra?.region != null) stringResource(R.string.home_featured_region, extra.region)
            else stringResource(R.string.home_featured),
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
        // 画质标签（4K/HDR）：推荐数据里没有画质信息，不显示
        if (meta.isNotEmpty()) {
            Text(
                meta,
                style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        extra?.description?.let { description ->
            Text(
                description,
                style = TextStyle(fontSize = 13.sp, lineHeight = 21.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 单个焦点项，左右键与确认键循环切换；不会占用精选按钮行的左右导航。 */
@Composable
private fun TvFeaturedIndicator(
    count: Int,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.home_featured_page, selectedIndex + 1, count)
    Surface(
        onClick = { onSelect((selectedIndex + 1) % count) },
        modifier = modifier
            .semantics { contentDescription = description }
            .onBvKey { key ->
                when (key) {
                    BvKey.Left -> {
                        onSelect((selectedIndex - 1 + count) % count)
                        true
                    }

                    BvKey.Right -> {
                        onSelect((selectedIndex + 1) % count)
                        true
                    }

                    else -> false
                }
            }
            .bvFocus(scale = 1f, glow = 6.dp),
        shape = CircleShape,
        color = Color.Transparent,
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(count) { index ->
                val selected = index == selectedIndex
                Box(Modifier.size(8.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(if (selected) 8.dp else 6.dp)
                            .background(
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                                shape = CircleShape,
                            )
                    )
                }
            }
        }
    }
}

/**
 * 内容行：Row(start 96, end 48) 标题 15sp +（第一行）提示；
 * TvRowPivot { LazyRow(contentPadding start 102 / end 48 / top 12 / bottom 16, spacedBy 18, focusRestorer + focusGroup) }，
 * VideoCard(width 180, showMeta = false)。
 *
 * 列表为空时：加载中显示 LoadingIndicator；传了 [onRetry] 且 [failed]（首载彻底失败）时显示
 * 「加载失败 + 重试」而不是让整行消失，重试中（[retryPending]）按钮留在树上以保住焦点，数据到达后把焦点还给本行。
 */
@Composable
private fun <T> TvVideoRow(
    title: String,
    cards: List<T>,
    cardKey: (T) -> Long,
    toCard: (T) -> VideoCardData,
    loading: Boolean,
    onOpen: (VideoCardData) -> Unit,
    onLoadMore: () -> Unit,
    requester: FocusRequester,
    onFocused: () -> Unit,
    hint: String? = null,
    failed: Boolean = false,
    onRetry: (() -> Unit)? = null,
) {
    // 重试相关的两个本地状态：retryPending=用户点了重试、正在重载；focusLeft=重载期间用户把焦点移走了。
    var retryPending by remember { mutableStateOf(false) }
    var focusLeft by remember { mutableStateOf(false) }
    // 空 + 空闲 + 没失败 + 没在重试 → 整行隐藏（保持旧行为）
    if (cards.isEmpty() && !loading && !failed && !retryPending) return
    // 重试落定：成功拿到数据就把焦点交还本行（requester 挂在下面的 LazyRow 上），但用户已经走到别处就不抢；
    // 重试结束仍空且没失败（成功但 0 条）则退出重试态，让行正常隐藏。
    LaunchedEffect(cards.isNotEmpty(), loading, retryPending) {
        if (!retryPending) return@LaunchedEffect
        when {
            cards.isNotEmpty() -> {
                retryPending = false
                // 等一帧让 LazyRow 的子项落地再抢焦点；focusLeft 也要等这一帧之后再看——
                // 落定时整块空态被 LazyRow 替换，按钮节点 dispose 派发的焦点事件可能晚于这里到达。
                withFrameNanos { }
                if (!focusLeft) requester.tryFocus()
            }
            !loading && !failed -> retryPending = false
        }
    }
    val rowState = rememberLazyListState()
    rowState.LoadMoreEffect { if (cards.isNotEmpty()) onLoadMore() }
    val retry = onRetry
    // 重载期间焦点离开本行就记住，落定时不再把焦点拽回来
    Column(Modifier.onFocusChanged {
        if (it.hasFocus) onFocused() else if (retryPending) focusLeft = true
    }) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 96.dp, end = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = BvType.Section,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            if (hint != null) {
                Text(hint, style = BvType.Label, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        if (cards.isEmpty()) {
            when {
                // 彻底失败、或用户点了重试正在重载：两种情况共用同一个 Row 和同一个 BvButton，
                // 只换行里的内容（文案 ↔ 转圈）。按钮节点不能在两个 when 分支之间被 dispose 重建，
                // 否则焦点被清掉、Column 的 onFocusChanged(false) 还会把 focusLeft 永久置 true，
                // 重试成功后 requester.tryFocus() 就被跳过——整个首页没有一个焦点，方向键失灵。
                retry != null && (failed || retryPending) -> {
                    Row(
                        Modifier
                            .padding(start = 102.dp, top = 12.dp, bottom = 16.dp)
                            .height(156.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (retryPending && !failed) {
                            LoadingIndicator()
                        } else {
                            Text(
                                stringResource(R.string.ds_load_failed),
                                style = BvType.Label,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        BvButton(
                            text = stringResource(R.string.ds_retry),
                            // 重载期间再点是空操作，别又起一轮 reloadAll
                            onClick = {
                                if (!retryPending) {
                                    retryPending = true
                                    focusLeft = false
                                    retry()
                                }
                            },
                            style = BvButtonStyle.Tonal,
                        )
                    }
                }
                // 普通加载中（首载）
                else -> {
                    Box(
                        Modifier
                            .padding(start = 102.dp, top = 12.dp, bottom = 16.dp)
                            .height(156.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        LoadingIndicator()
                    }
                }
            }
        } else {
            TvRowPivot {
                LazyRow(
                    state = rowState,
                    // 视口从导航轨右边缘（收起 76dp）开始：往右翻时卡片不会滑到侧栏下面
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 76.dp)
                        .focusRequester(requester)
                        .focusRestorer()
                        .focusGroup(),
                    contentPadding = PaddingValues(start = 26.dp, end = 48.dp, top = 12.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(
                        count = cards.size,
                        key = { index -> safeLazyKey(cardKey(cards[index]), index) },
                        contentType = { "video" },
                    ) { index ->
                        val item = cards[index]
                        val card = remember(item, toCard) { toCard(item) }
                        VideoCard(
                            data = card,
                            onClick = { onOpen(card) },
                            modifier = tvFocusItem("$title/$index/${cardKey(item)}"),
                            width = 180.dp,
                            showMeta = false,
                        )
                    }
                }
            }
        }
    }
}

/** 一个分区一行（标题为分区名），数据来自对应的 Ugc*ViewModel。 */
@Composable
private fun TvRegionRow(
    nav: NavController,
    state: HomeState,
    type: UgcTypeV2,
    requester: FocusRequester,
    onFocused: () -> Unit,
) {
    val vm = regionViewModel(type)
    val names = rememberRegionNames()
    val refreshOwner = remember { Any() }
    DisposableEffect(state) {
        state.registerRegionRefresher(refreshOwner) { vm.reloadAll() }
        onDispose { state.unregisterRegionRefresher(refreshOwner) }
    }
    TvVideoRow(
        title = names[HomeRegions.indexOf(type)],
        cards = vm.ugcItems.toList(),
        cardKey = { it.aid },
        toCard = { it.toCard() },
        loading = vm.updating,
        onOpen = { nav.openVideo(it) },
        onLoadMore = { state.loadMoreRegion(vm) },
        requester = requester,
        onFocused = onFocused,
        failed = vm.loadFailed,
        onRetry = { vm.reloadAll() },
    )
}

/** 「分区」标签：31 个分区各一行。 */
@Composable
private fun TvRegionContent(
    nav: NavController,
    state: HomeState,
    listState: LazyListState,
    entryPending: Boolean,
    fallbackRequester: FocusRequester,
    onEntryDone: () -> Unit,
) {
    val rowRequesters = remember { List(HomeRegions.size) { FocusRequester() } }
    var savedRow by rememberSaveable { mutableIntStateOf(0) }
    val memory = LocalTvFocusMemory.current
    LaunchedEffect(entryPending) {
        if (!entryPending) return@LaunchedEffect
        if (memory?.restoreOnce() == true) {
            onEntryDone()
            return@LaunchedEffect
        }
        withFrameNanos { }
        val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == savedRow }
        if (!(visible && rowRequesters[savedRow].tryFocus())) fallbackRequester.tryFocus()
        onEntryDone()
    }
    TvColumnPivot {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = TvContentTop, bottom = 27.dp),
        ) {
            items(HomeRegions.size, key = { index -> safeLazyKey(index, HomeRegions[index].name) }, contentType = { "row" }) { index ->
                TvRegionRow(
                    nav = nav,
                    state = state,
                    type = HomeRegions[index],
                    requester = rowRequesters[index],
                    onFocused = { savedRow = index },
                )
            }
        }
    }
}

/** 「热门」「关注」：4 列网格（旧电视版同为 4 列），VideoCard(showMeta = true)。 */
@Composable
private fun <T> TvGridContent(
    gridState: LazyGridState,
    cards: List<T>,
    cardKey: (T) -> Long,
    toCard: (T) -> VideoCardData,
    loading: Boolean,
    onOpen: (VideoCardData) -> Unit,
    onLoadMore: () -> Unit,
    entryPending: Boolean,
    fallbackRequester: FocusRequester,
    onEntryDone: () -> Unit,
) {
    val gridRequester = remember { FocusRequester() }
    gridState.LoadMoreEffect { if (cards.isNotEmpty()) onLoadMore() }
    val memory = LocalTvFocusMemory.current
    LaunchedEffect(entryPending, cards.isNotEmpty()) {
        if (!entryPending) return@LaunchedEffect
        if (cards.isEmpty() && loading) return@LaunchedEffect
        if (cards.isNotEmpty() && memory?.restoreOnce() == true) {
            onEntryDone()
            return@LaunchedEffect
        }
        withFrameNanos { }
        if (!(cards.isNotEmpty() && gridRequester.tryFocus())) fallbackRequester.tryFocus()
        onEntryDone()
    }
    if (cards.isEmpty()) {
        EmptyOrLoading(
            loading = loading,
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 96.dp, top = TvContentTop),
            onRetry = onLoadMore,
        )
        return
    }
    TvColumnPivot {
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(gridRequester)
                .focusRestorer()
                .focusGroup(),
            contentPadding = PaddingValues(start = 102.dp, end = 48.dp, top = TvContentTop + 12.dp, bottom = 27.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            items(
                count = cards.size,
                key = { index -> safeLazyKey(cardKey(cards[index]), index) },
                contentType = { "video" },
            ) { index ->
                val item = cards[index]
                val card = remember(item, toCard) { toCard(item) }
                VideoCard(
                    data = card,
                    onClick = { onOpen(card) },
                    modifier = tvFocusItem("grid/$index/${cardKey(item)}"),
                )
            }
            if (loading) {
                item(
                    key = "loading",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "loading",
                ) { LoadMoreIndicator() }
            }
        }
    }
}
