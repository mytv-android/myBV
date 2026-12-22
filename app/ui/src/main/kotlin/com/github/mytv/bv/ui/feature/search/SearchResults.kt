package com.github.mytv.bv.ui.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.CardFrame
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.TvRowPivot
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.focus.horizontalBleed
import com.github.mytv.bv.ui.designsystem.focus.tvFocusItem
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.feature.live.LiveBadge
import com.github.mytv.bv.ui.feature.space.FollowButton
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.viewmodel.search.SearchFilters
import dev.aaa1115910.biliapi.entity.search.SearchItem
import dev.aaa1115910.biliapi.entity.user.SpaceVideoSort
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.repositories.SearchType
import dev.aaa1115910.biliapi.repositories.SpaceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

// ---------- 分类 ----------

private fun countText(count: Int): String = if (count > 99) "99+" else count.toString()

/** 结果分类，后面跟着各类的数量。电视上聚焦即选中。只有一类时不显示。 */
@Composable
internal fun SearchCategoryChips(
    state: SearchUiState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    selectOnFocus: Boolean = false,
    selectedRequester: FocusRequester? = null,
    large: Boolean = false,
) {
    if (state.categories.size <= 1) return
    Row(
        modifier
            .horizontalScroll(rememberScrollState())
            .padding(contentPadding)
            .focusRestorer()
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        state.categories.forEach { category ->
            val selected = category == state.category
            val label = stringResource(category.label)
            val count = state.countOf(category)
            BvChip(
                text = if (count == null) label else "$label ${countText(count)}",
                selected = selected,
                onClick = { state.category = category },
                modifier = if (selected && selectedRequester != null) Modifier.focusRequester(selectedRequester) else Modifier,
                selectOnFocus = selectOnFocus,
                contentPadding = if (large) PaddingValues(horizontal = 18.dp, vertical = 11.dp) else PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                textStyle = if (large) BvType.Body.copy(fontWeight = FontWeight.SemiBold) else BvType.Small.copy(fontWeight = FontWeight.Medium),
            )
        }
    }
}

/** 分类下面一行：「直播」分直播间和主播，能筛选的类型是筛选条，其余没有。 */
@Composable
internal fun SearchSubBar(
    state: SearchUiState,
    filters: SearchFilterUi?,
    modifier: Modifier = Modifier,
    showFilters: Boolean = true,
) {
    if (state.category == SearchCategory.Live) {
        Row(
            modifier
                .focusRestorer()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                Triple(false, R.string.search_live_rooms, SearchType.LiveRoom),
                Triple(true, R.string.search_live_anchors, SearchType.Anchor),
            ).forEach { (anchors, label, type) ->
                val text = stringResource(label)
                val count = state.result.countOf(type)
                BvChip(
                    text = if (count == null) text else "$text ${countText(count)}",
                    selected = state.showAnchors == anchors,
                    onClick = { state.showAnchors = anchors },
                )
            }
        }
    } else if (filters != null && showFilters) {
        SearchFilterBar(filters, modifier)
    }
}

// ---------- 状态 ----------

/** 风控和普通失败分开说，不能写成「没有结果」。 */
@Composable
internal fun searchErrorText(error: Throwable): String {
    val blocked = error is BiliApiException && (error.vVoucher != null ||
        error.kind == BiliErrorKind.Captcha || error.kind == BiliErrorKind.RateLimited)
    return if (blocked) stringResource(R.string.search_risk_control) else error.userMessage()
}

/** 列表最后一行：还在取，或者接着取失败了。 */
@Composable
private fun ResultsFooter(loading: Boolean, error: Throwable?, onRetry: () -> Unit) {
    if (loading) {
        LoadMoreIndicator()
    } else if (error != null) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                searchErrorText(error),
                style = BvType.Small,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            BvButton(stringResource(R.string.common_retry), onRetry, style = BvButtonStyle.Tonal)
        }
    }
}

/** 正在看的这一类要显示什么。「综合」最前面带上最匹配的 UP 主、番剧和影视。 */
private class ShownResults(
    val user: SearchItem.User?,
    val pgcs: List<SearchItem.Pgc>,
    val items: List<SearchItem>,
    val loading: Boolean,
    val error: Throwable?,
) {
    val isEmpty: Boolean get() = user == null && pgcs.isEmpty() && items.isEmpty()

    /** 单列时从上到下的顺序，番剧影视只放前两部 */
    fun rows(): List<SearchItem> = listOfNotNull(user) + pgcs.take(2) + items
}

private fun SearchUiState.shown(): ShownResults {
    val main = section
    if (category != SearchCategory.All || result.filters != SearchFilters()) {
        return ShownResults(null, emptyList(), main.items, main.loading, main.error)
    }
    val bangumi = result.section(SearchType.Bangumi)
    val cinema = result.section(SearchType.Cinema)
    return ShownResults(
        user = result.section(SearchType.User).items.firstOrNull() as? SearchItem.User,
        pgcs = (bangumi.items + cinema.items).filterIsInstance<SearchItem.Pgc>(),
        items = main.items,
        loading = main.loading || (main.items.isEmpty() && (bangumi.loading || cinema.loading)),
        error = main.error,
    )
}

/** 单列结果里从上到下有哪些。 */
internal fun SearchUiState.resultRows(): List<SearchItem> = shown().rows()

/** 一条结果都没有时占住整块。 */
@Composable
private fun EmptyResults(results: ShownResults, onRetry: () -> Unit, modifier: Modifier) {
    when {
        results.loading -> FullPageLoading(modifier)
        results.error != null -> PageMessage(searchErrorText(results.error), modifier, onRetry)
        else -> PageMessage(stringResource(R.string.search_no_result), modifier)
    }
}

/** 换关键词、分类或条件后列表从头开始。 */
@Composable
private fun ResultsScope(state: SearchUiState, content: @Composable () -> Unit) {
    key(state.submitted, state.category, state.showAnchors, state.result.filters) { content() }
}

// ---------- 单列：手机、折叠屏的一栏 ----------

/**
 * 单列结果。
 *
 * @param onSelect 双面屏：点一下在另一屏预览，[selectedKey] 那一条高亮；为 null 时点一下直接打开
 */
@Composable
internal fun SearchResultsList(
    state: SearchUiState,
    actions: SearchActions,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    selectedKey: String? = null,
    onSelect: ((SearchItem) -> Unit)? = null,
) {
    ResultsScope(state) {
        val results = state.shown()
        if (results.isEmpty) {
            EmptyResults(results, state::retry, modifier.padding(contentPadding))
            return@ResultsScope
        }
        val rows = remember(results.user, results.pgcs, results.items) { results.rows() }
        val listState = rememberLazyListState()
        listState.LoadMoreEffect(state::loadMore)
        LazyColumn(
            modifier = modifier,
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(if (onSelect == null) 12.dp else 4.dp),
        ) {
            itemsIndexed(rows, key = { index, item -> safeLazyKey(item.key, index) }, contentType = { _, item -> item::class }) { _, item ->
                if (onSelect == null) {
                    SearchItemView(item, actions, SearchItemStyle.Row)
                } else {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (item.key == selectedKey) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surface
                            )
                            .padding(8.dp)
                    ) {
                        SearchItemView(item, actions, SearchItemStyle.Row, onClick = { onSelect(item) })
                    }
                }
            }
            if (results.loading || results.error != null) {
                item(key = "footer", contentType = "footer") {
                    ResultsFooter(results.loading, results.error, state::retry)
                }
            }
        }
    }
}

// ---------- 网格：平板、电视 ----------

/** 平板和电视的结果网格。[menuExtra] 接在每张卡的长按菜单最后（电视上放「筛选」）。 */
@Composable
internal fun SearchResultsGrid(
    state: SearchUiState,
    actions: SearchActions,
    tv: Boolean,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    spacing: Dp = if (tv) 18.dp else 16.dp,
    menuExtra: List<BvAction> = emptyList(),
) {
    ResultsScope(state) {
        val results = state.shown()
        if (results.isEmpty) {
            EmptyResults(results, state::retry, modifier)
            return@ResultsScope
        }
        val style = if (tv) SearchItemStyle.Tv else SearchItemStyle.Card
        val columns = when (state.type) {
            SearchType.Video, SearchType.LiveRoom, SearchType.Article ->
                if (tv) GridCells.Fixed(4) else GridCells.Adaptive(220.dp)

            SearchType.Bangumi, SearchType.Cinema -> if (tv) GridCells.Fixed(6) else GridCells.Adaptive(300.dp)
            SearchType.User, SearchType.Anchor -> if (tv) GridCells.Fixed(3) else GridCells.Adaptive(300.dp)
        }
        // 「综合」：番剧影视那一行排在前两行视频后面
        val leading = if (results.pgcs.isEmpty()) results.items else results.items.take(if (tv) 8 else 6)
        val rest = results.items.drop(leading.size)
        val gridState = rememberLazyGridState()
        gridState.LoadMoreEffect(state::loadMore)
        TvColumnPivot {
            LazyVerticalGrid(
                columns = columns,
                state = gridState,
                modifier = if (tv) modifier.focusRestorer().focusGroup() else modifier,
                contentPadding = contentPadding,
                horizontalArrangement = Arrangement.spacedBy(spacing),
                verticalArrangement = Arrangement.spacedBy(spacing),
            ) {
                results.user?.let { user ->
                    item(key = "user", span = { GridItemSpan(maxLineSpan) }, contentType = "hero") {
                        UpHeroCard(user, actions)
                    }
                }
                itemsIndexed(
                    leading,
                    key = { index, item -> safeLazyKey(item.key, index) },
                    contentType = { _, item -> item::class },
                ) { index, item ->
                    SearchItemView(item, actions, style, tvFocusItem("item/$index"), menuExtra = menuExtra)
                }
                if (results.pgcs.isNotEmpty()) {
                    item(key = "pgcs", span = { GridItemSpan(maxLineSpan) }, contentType = "pgcs") {
                        PgcResultsRow(results.pgcs, actions, menuExtra)
                    }
                }
                itemsIndexed(
                    rest,
                    key = { index, item -> safeLazyKey(item.key, leading.size + index) },
                    contentType = { _, item -> item::class },
                ) { index, item ->
                    SearchItemView(item, actions, style, tvFocusItem("item/${leading.size + index}"), menuExtra = menuExtra)
                }
                if (results.loading || results.error != null) {
                    item(key = "footer", span = { GridItemSpan(maxLineSpan) }, contentType = "footer") {
                        ResultsFooter(results.loading, results.error, state::retry)
                    }
                }
            }
        }
    }
}

@Composable
private fun PgcResultsRow(pgcs: List<SearchItem.Pgc>, actions: SearchActions, menuExtra: List<BvAction>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title = stringResource(R.string.search_section_pgc))
        TvRowPivot {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalBleed(16.dp)
                    .focusRestorer()
                    .focusGroup(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(pgcs, key = { index, item -> safeLazyKey(item.key, index) }) { index, item ->
                    SearchItemView(item, actions, SearchItemStyle.Tv, tvFocusItem("pgc/$index"), width = 124.dp, menuExtra = menuExtra)
                }
            }
        }
    }
}

/** 「综合」最上面那张最匹配的 UP 主：资料、关注，放得下时加上最近几个视频。 */
@Composable
private fun UpHeroCard(user: SearchItem.User, actions: SearchActions) {
    val space: SpaceRepository = koinInject()
    var latest by remember(user.mid) { mutableStateOf<List<Pair<Long, String>>>(emptyList()) }
    LaunchedEffect(user.mid) {
        latest = withContext(Dispatchers.IO) {
            runCatching { space.getArchives(user.mid, SpaceVideoSort.Latest).videos.take(3).map { it.aid to it.cover } }
                .getOrDefault(emptyList())
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val covers = when {
            maxWidth >= 780.dp -> 3
            maxWidth >= 640.dp -> 2
            else -> 0
        }
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(24.dp))
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .then(tvFocusItem("user"))
                    .bvFocus(scale = 1.04f, corner = 20.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { actions.open(user) },
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BvAvatar(url = user.avatar, size = 72.dp, fallbackText = user.name)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            user.name,
                            modifier = Modifier.weight(1f, fill = false),
                            style = BvType.Title,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (user.liveRoomId > 0L) LiveBadge()
                    }
                    listOf(userMeta(user), user.verified.ifBlank { user.sign }).filter { it.isNotBlank() }.forEach {
                        Text(
                            it,
                            style = BvType.Meta,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            FollowButton(user.mid, user.name, actions.follow)
            if (latest.isNotEmpty() && covers > 0) {
                Row(
                    Modifier
                        .focusRestorer()
                        .focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    latest.take(covers).forEach { (aid, cover) ->
                        CardFrame(
                            cover = cover,
                            aspectRatio = 16f / 10f,
                            onClick = { actions.openVideo(aid) },
                            width = 120.dp,
                        ) {}
                    }
                }
            }
        }
    }
}
