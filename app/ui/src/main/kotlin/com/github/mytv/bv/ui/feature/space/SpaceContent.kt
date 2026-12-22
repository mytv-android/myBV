package com.github.mytv.bv.ui.feature.space

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.WidthClass
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvFilterBar
import com.github.mytv.bv.ui.designsystem.component.BvFilterGroup
import com.github.mytv.bv.ui.designsystem.component.BvFilterOption
import com.github.mytv.bv.ui.designsystem.component.BvFilterSheet
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.CardFrame
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.PosterCard
import com.github.mytv.bv.ui.designsystem.component.VideoCard
import com.github.mytv.bv.ui.designsystem.focus.focusRing
import com.github.mytv.bv.ui.designsystem.focus.showFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.dynamic.DynamicCard
import com.github.mytv.bv.ui.feature.dynamic.DynamicTvCard
import com.github.mytv.bv.ui.feature.dynamic.allowsDynamic
import com.github.mytv.bv.ui.feature.dynamic.formatCount
import com.github.mytv.bv.ui.feature.library.PageFooter
import com.github.mytv.bv.ui.feature.library.PagedBody
import com.github.mytv.bv.ui.feature.library.asClock
import com.github.mytv.bv.ui.feature.search.SearchFilterInline
import com.github.mytv.bv.ui.feature.search.SearchFilterUi
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.rememberBvHapticAction
import com.github.mytv.bv.util.resizedImageUrl
import com.github.mytv.bv.viewmodel.user.PagedList
import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.SpaceAudio
import dev.aaa1115910.biliapi.entity.user.SpaceCollection
import dev.aaa1115910.biliapi.entity.user.SpaceFolder
import dev.aaa1115910.biliapi.entity.user.SpaceOpus
import dev.aaa1115910.biliapi.entity.user.SpaceVideoSort

/** 网格里一格放什么，决定分几列。 */
internal enum class SpaceCell { Video, Poster, Row }

internal fun DeviceProfile.spaceColumns(cell: SpaceCell): GridCells = when (layout) {
    DeviceLayout.Phone -> {
        val wide = width != WidthClass.Compact
        when (cell) {
            SpaceCell.Video -> GridCells.Fixed(if (wide) 3 else 2)
            SpaceCell.Poster -> GridCells.Fixed(if (wide) 4 else 3)
            SpaceCell.Row -> GridCells.Fixed(1)
        }
    }

    DeviceLayout.Tablet -> when (cell) {
        SpaceCell.Video -> GridCells.Adaptive(180.dp)
        SpaceCell.Poster -> GridCells.Adaptive(120.dp)
        SpaceCell.Row -> GridCells.Adaptive(340.dp)
    }

    DeviceLayout.Tv -> when (cell) {
        SpaceCell.Video -> GridCells.Fixed(4)
        SpaceCell.Poster -> GridCells.Fixed(6)
        SpaceCell.Row -> GridCells.Fixed(3)
    }
}

/** 现在这个标签的内容一格放什么。 */
internal fun SpaceState.cell(isTv: Boolean): SpaceCell = when (tab) {
    SpaceTab.Videos -> SpaceCell.Video
    // 电视上一行就是一个合集
    SpaceTab.Collections -> SpaceCell.Row
    SpaceTab.Dynamics -> when (feed) {
        SpaceFeed.Dynamics -> if (isTv) SpaceCell.Video else SpaceCell.Row
        SpaceFeed.Opus, SpaceFeed.Articles -> SpaceCell.Video
        SpaceFeed.Audios -> SpaceCell.Row
    }

    SpaceTab.Favorites -> if (vm.folder != null) SpaceCell.Video else SpaceCell.Row
    SpaceTab.Seasons -> SpaceCell.Poster
}

/** 让一行伸到网格的左右内边距外面。 */
internal fun Modifier.bleed(horizontal: Dp): Modifier = layout { measurable, constraints ->
    val extra = horizontal.roundToPx()
    val width = constraints.maxWidth + extra * 2
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

internal fun LazyGridScope.wide(key: Any, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = key) { content() }
}

/** 列表为空时的加载、失败和空提示，有内容时是列表末尾的加载更多。 */
internal fun LazyGridScope.pagedStatus(list: PagedList<*, *>, empty: @Composable () -> String) {
    if (list.items.isEmpty()) {
        wide("status") { PagedBody(list, empty(), Modifier.height(220.dp)) {} }
    } else {
        wide("footer") { PageFooter(list) }
    }
}

private fun LazyGridScope.message(text: Int) {
    wide("message") { PageMessage(stringResource(text), Modifier.height(220.dp)) }
}

// ---------- 每个标签的内容 ----------

/**
 * 现在这个标签的内容，接在资料和标签后面，或单独放在右栏。合集在分栏时由右栏的合集详情显示，不在这里。
 *
 * @param itemModifier 加在每一项上，电视用来记住和恢复焦点
 * @param rowModifier 加在标签下面那一行筛选上，不是每个标签都有
 */
internal fun LazyGridScope.spaceContent(
    state: SpaceState,
    isTv: Boolean,
    onPictures: (List<Picture>, Int) -> Unit,
    itemModifier: (Any) -> Modifier = { Modifier },
    rowModifier: Modifier = Modifier,
) {
    val vm = state.vm
    if (state.blocked) {
        message(R.string.pure_mode_space_not_followed)
        return
    }
    when (state.tab) {
        SpaceTab.Videos -> {
            if (!state.split) wide("toolbar") { VideoToolbar(state, rowModifier) }
            items(vm.videos.items, key = { "video-${it.aid}" }, contentType = { "video" }) { video ->
                VideoCard(
                    data = remember(video) { video.toCard() },
                    onClick = { state.player.open(video) },
                    modifier = itemModifier("video-${video.aid}"),
                    menuActions = rememberVideoMenu(
                        video,
                        state.player,
                        onPlayFrom = if (state.canPlayAll) ({ state.playVideos(video) }) else null,
                    ),
                )
            }
            pagedStatus(vm.videos) {
                stringResource(if (vm.keyword.isEmpty()) R.string.space_empty else R.string.space_empty_search)
            }
        }

        SpaceTab.Collections -> collectionRows(state, itemModifier)
        SpaceTab.Dynamics -> feed(state, isTv, onPictures, itemModifier, rowModifier)

        SpaceTab.Favorites -> {
            val folder = vm.folder
            if (!vm.showsFavorites) {
                message(R.string.space_private)
            } else if (folder == null) {
                folderRows(state, itemModifier)
            } else {
                wide("folder") { FolderTitle(folder, onBack = if (state.split) null else vm::closeFolder) }
                items(vm.folderVideos.items, key = { "fav-${it.aid}" }, contentType = { "video" }) { video ->
                    VideoCard(
                        data = remember(video) { video.toCard(showAuthor = true) },
                        onClick = { state.player.open(video) },
                        modifier = itemModifier("fav-${video.aid}"),
                        menuActions = rememberVideoMenu(video, state.player, onPlayFrom = null),
                    )
                }
                pagedStatus(vm.folderVideos) { stringResource(R.string.space_empty_folder) }
            }
        }

        SpaceTab.Seasons -> if (!vm.showsSeasons) {
            message(R.string.space_private)
        } else {
            if (!state.split) {
                wide("seasonKind") {
                    ChipRow(rowModifier) {
                        SeasonKinds.forEach { (cinema, label) ->
                            BvChip(stringResource(label), selected = state.cinema == cinema, onClick = { state.cinema = cinema })
                        }
                    }
                }
            }
            val list = state.seasonList
            items(list.items, key = { "season-${it.seasonId}" }, contentType = { "season" }) { season ->
                PosterCard(
                    title = season.title,
                    cover = season.cover,
                    onClick = { state.openSeason(season) },
                    modifier = itemModifier("season-${season.seasonId}"),
                    rating = season.rating,
                    subtitle = season.progress.ifEmpty { season.badge },
                )
            }
            pagedStatus(list) {
                stringResource(if (state.cinema) R.string.space_empty_cinema else R.string.space_empty_seasons)
            }
        }
    }
}

private val SeasonKinds = listOf(
    false to R.string.space_seasons_bangumi,
    true to R.string.space_seasons_cinema,
)

private fun LazyGridScope.feed(
    state: SpaceState,
    isTv: Boolean,
    onPictures: (List<Picture>, Int) -> Unit,
    itemModifier: (Any) -> Modifier,
    rowModifier: Modifier,
) {
    val vm = state.vm
    if (!state.split) {
        wide("feedKind") {
            ChipRow(rowModifier) {
                SpaceFeed.entries.forEach { feed ->
                    BvChip(stringResource(feed.label), selected = state.feed == feed, onClick = { state.feed = feed })
                }
            }
        }
    }
    when (state.feed) {
        SpaceFeed.Dynamics -> {
            val pure = state.pureMode
            val shown = vm.dynamics.items.filter { pure.allowsDynamic(it) }
            items(shown, key = { it.lazyKey }, contentType = { "dynamic" }) { item ->
                if (isTv) {
                    DynamicTvCard(item, onClick = { state.openFeedItem(item) }, modifier = itemModifier(item.lazyKey))
                } else {
                    DynamicCard(
                        item = item,
                        onClick = { state.openFeedItem(item) },
                        onOpenOrig = state::openFeedItem,
                        onPictures = onPictures,
                    )
                }
            }
            pagedStatus(vm.dynamics) { stringResource(R.string.space_empty_dynamics) }
        }

        SpaceFeed.Opus, SpaceFeed.Articles -> {
            val articles = state.feed == SpaceFeed.Articles
            val list = if (articles) vm.articles else vm.opus
            items(list.items, key = { "opus-${it.id}" }, contentType = { "opus" }) { opus ->
                OpusCard(opus, onClick = { state.openOpus(opus) }, modifier = itemModifier("opus-${opus.id}"))
            }
            pagedStatus(list) {
                stringResource(if (articles) R.string.space_empty_articles else R.string.space_empty_opus)
            }
        }

        SpaceFeed.Audios -> {
            items(vm.audios.items, key = { "audio-${it.id}" }, contentType = { "audio" }) { audio ->
                AudioRow(audio, onClick = { state.openAudio(audio) }, modifier = itemModifier("audio-${audio.id}"))
            }
            pagedStatus(vm.audios) { stringResource(R.string.space_empty_audios) }
        }
    }
}

private val DynamicItem.lazyKey: String get() = "dyn-" + (id?.takeIf { it.isNotBlank() } ?: commentId)

/** 合集和列表，一个一行。分栏时选中的高亮。 */
private fun LazyGridScope.collectionRows(state: SpaceState, itemModifier: (Any) -> Modifier) {
    val list = state.vm.collections
    items(list.items, key = { it.key }, contentType = { "collection" }) { collection ->
        CollectionRow(
            collection = collection,
            selected = state.split && state.detail.collection?.key == collection.key,
            onClick = { state.openCollection(collection) },
            onPlay = { state.playCollection(collection) },
            onShare = { state.player.share(collection.link) },
            modifier = itemModifier(collection.key),
        )
    }
    pagedStatus(list) { stringResource(R.string.space_empty_collections) }
}

private fun LazyGridScope.folderRows(state: SpaceState, itemModifier: (Any) -> Modifier) {
    val vm = state.vm
    items(vm.folders.items, key = { "folder-${it.id}" }, contentType = { "folder" }) { folder ->
        BvListItem(
            title = folder.title,
            subtitle = stringResource(R.string.space_video_count, folder.count),
            icon = painterResource(R.drawable.ic_folder_24),
            selected = vm.folder?.id == folder.id,
            onClick = { state.openFolder(folder) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            focusScale = 1.03f,
            modifier = itemModifier("folder-${folder.id}"),
        )
    }
    pagedStatus(vm.folders) { stringResource(R.string.space_empty_folders) }
}

// ---------- 分栏时左栏里选看什么 ----------

/** 分栏时放在标签下面的一列：投稿的筛选条件、合集列表、动态的几类、收藏夹列表、番剧和影视。 */
internal fun LazyGridScope.spaceSelector(state: SpaceState) {
    val vm = state.vm
    if (state.blocked) return
    when (state.tab) {
        SpaceTab.Videos -> wide("filters") { SearchFilterInline(rememberVideoFilters(state)) }
        SpaceTab.Collections -> collectionRows(state) { Modifier }
        SpaceTab.Dynamics -> items(SpaceFeed.entries, key = { "feed-${it.name}" }, contentType = { "kind" }) { feed ->
            KindRow(stringResource(feed.label), feed.icon, selected = state.feed == feed) { state.feed = feed }
        }

        SpaceTab.Favorites -> if (vm.showsFavorites) folderRows(state) { Modifier } else message(R.string.space_private)
        SpaceTab.Seasons -> if (vm.showsSeasons) {
            items(SeasonKinds, key = { "season-kind-${it.first}" }, contentType = { "kind" }) { (cinema, label) ->
                KindRow(
                    stringResource(label),
                    if (cinema) R.drawable.ic_movie_24 else R.drawable.ic_subscriptions_24,
                    selected = state.cinema == cinema,
                ) { state.cinema = cinema }
            }
        } else {
            message(R.string.space_private)
        }
    }
}

@Composable
private fun KindRow(title: String, icon: Int, selected: Boolean, onClick: () -> Unit) {
    BvListItem(
        title = title,
        icon = painterResource(icon),
        selected = selected,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        focusScale = 1.03f,
    )
}

// ---------- 投稿的筛选 ----------

private const val SORT = "sort"
private const val PARTITION = "partition"

/** 排序和分区。[SearchFilterUi.open] 打开筛选面板。 */
@Composable
private fun rememberVideoFilters(state: SpaceState): SearchFilterUi {
    val vm = state.vm
    var showSheet by remember { mutableStateOf(false) }
    val groups = buildList {
        add(
            BvFilterGroup(
                SORT,
                stringResource(R.string.search_filter_order),
                SpaceVideoSort.entries.map {
                    BvFilterOption(
                        it.name,
                        stringResource(
                            when (it) {
                                SpaceVideoSort.Latest -> R.string.search_order_pubdate
                                SpaceVideoSort.Popular -> R.string.search_order_click
                                SpaceVideoSort.Favorite -> R.string.search_order_favorite
                            }
                        ),
                    )
                },
            )
        )
        // 只有一个分区时没得选
        if (vm.partitions.size > 1) {
            add(
                BvFilterGroup(
                    PARTITION,
                    stringResource(R.string.search_filter_partition),
                    listOf(BvFilterOption("0", stringResource(R.string.search_partition_all))) + vm.partitions.map {
                        BvFilterOption(it.tid.toString(), stringResource(R.string.space_partition_option, it.name, it.count))
                    },
                )
            )
        }
    }
    val selection = buildMap {
        if (vm.sort != SpaceVideoSort.Latest) put(SORT, vm.sort.name)
        if (vm.tid != 0) put(PARTITION, vm.tid.toString())
    }
    val onChange: (Map<String, String>) -> Unit = { next ->
        vm.filterVideos(
            sort = SpaceVideoSort.entries.firstOrNull { it.name == next[SORT] } ?: SpaceVideoSort.Latest,
            tid = next[PARTITION]?.toIntOrNull() ?: 0,
        )
    }
    if (showSheet) {
        BvFilterSheet(
            groups = groups,
            selection = selection,
            onSelectionChange = onChange,
            onDismiss = { showSheet = false },
            resultCount = vm.total.takeIf { !vm.videos.loading },
        )
    }
    return SearchFilterUi(groups, selection, onChange, open = { showSheet = true })
}

/** 投稿上方一行：播放全部、筛选和已选条件；搜索时先写在搜什么。 */
@Composable
internal fun VideoToolbar(state: SpaceState, modifier: Modifier = Modifier) {
    val filters = rememberVideoFilters(state)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SearchedWord(state)
        BvFilterBar(
            groups = filters.groups,
            selection = filters.selection,
            onSelectionChange = filters.onChange,
            onOpen = filters.open,
            leading = if (state.canPlayAll) {
                { PlayAllChip(state) }
            } else null,
        )
    }
}

@Composable
internal fun PlayAllChip(state: SpaceState) {
    BvChip(
        text = stringResource(R.string.library_play_all),
        selected = false,
        onClick = { state.playVideos() },
        icon = painterResource(R.drawable.ic_play_arrow_24),
        enabled = !state.player.preparing,
    )
}

/** “词”的结果 · 12 个视频，右边清除。没在搜时不显示。 */
@Composable
internal fun SearchedWord(state: SpaceState) {
    val vm = state.vm
    if (vm.keyword.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            listOfNotNull(
                stringResource(R.string.space_search_result, vm.keyword),
                if (vm.videos.loaded) stringResource(R.string.space_video_count, vm.total) else null,
            ).joinToString(" · "),
            modifier = Modifier.weight(1f),
            style = BvType.Section,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BvIconButton(
            icon = painterResource(R.drawable.ic_close_24),
            contentDescription = stringResource(R.string.space_search_clear),
            onClick = state::closeSearch,
            size = 36.dp,
        )
    }
}

@Composable
private fun ChipRow(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

// ---------- 各种行和卡片 ----------

@Composable
private fun FolderTitle(folder: SpaceFolder, onBack: (() -> Unit)?) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_arrow_back_24),
                contentDescription = stringResource(R.string.ds_back),
                onClick = onBack,
                size = 36.dp,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                folder.title,
                style = BvType.Section,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.space_video_count, folder.count),
                style = BvType.Meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal val SpaceCollection.link: String
    get() = "https://space.bilibili.com/$mid/lists/$id?type=${if (isSeason) "season" else "series"}"

/** 合集一行：叠着的封面是合集，单张封面是列表。右边直接播放，长按有菜单。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CollectionRow(
    collection: SpaceCollection,
    selected: Boolean,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val show = showFocus(focused)
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .zIndex(if (show) 1f else 0f)
            .focusRing(show, 18.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = rememberBvHapticAction { onClick() },
                onLongClick = { menu = true },
            )
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CollectionCover(collection, Modifier.width(132.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                collection.title,
                style = BvType.CardTitle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.space_video_count, collection.total),
                style = BvType.Meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        BvIconButton(
            icon = painterResource(R.drawable.ic_play_arrow_24),
            contentDescription = stringResource(R.string.space_play_collection),
            onClick = onPlay,
            style = BvIconButtonStyle.Tonal,
        )
    }
    if (menu) {
        BvActionMenu(
            title = collection.title,
            onDismiss = { menu = false },
            actions = listOf(
                BvAction(
                    stringResource(R.string.space_play_collection),
                    R.drawable.ic_play_arrow_24,
                    onClick = onPlay,
                ),
                BvAction(
                    stringResource(R.string.search_copy_link),
                    R.drawable.ic_link_24,
                    onClick = onShare,
                ),
            ),
        )
    }
}

@Composable
private fun CollectionCover(collection: SpaceCollection, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (collection.isSeason) {
            // 露出后面两张的上沿
            Box(StackedEdge.fillMaxWidth(.76f).background(scheme.outlineVariant.copy(alpha = .6f)))
            Box(Modifier.height(2.dp))
            Box(StackedEdge.fillMaxWidth(.88f).background(scheme.outlineVariant))
            Box(Modifier.height(2.dp))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainerHigh)
        ) {
            if (collection.cover.isNotEmpty()) {
                AsyncImage(
                    model = collection.cover.resizedImageUrl(ImageSize.SmallVideoCardCover),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

private val StackedEdge = Modifier
    .height(3.dp)
    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))

/** 图文和专栏：有图显示图，没图把文字放大当封面。 */
@Composable
private fun OpusCard(opus: SpaceOpus, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CardFrame(
        cover = opus.cover.ifEmpty { null },
        aspectRatio = 1f,
        onClick = onClick,
        modifier = modifier,
        coverContent = {
            if (opus.cover.isEmpty()) {
                Text(
                    opus.text,
                    modifier = Modifier.padding(12.dp),
                    style = BvType.Body,
                    color = MaterialTheme.colorScheme.onSurface,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    ) {
        if (opus.cover.isNotEmpty() && opus.text.isNotEmpty()) {
            Text(
                opus.text,
                style = BvType.CardTitle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (opus.likes.isNotEmpty()) {
            Text(
                stringResource(R.string.space_like_count, opus.likes),
                style = BvType.Meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AudioRow(audio: SpaceAudio, onClick: () -> Unit, modifier: Modifier = Modifier) {
    BvListItem(
        title = audio.title,
        subtitle = stringResource(R.string.ds_play_count, formatCount(audio.play)),
        onClick = onClick,
        contentPadding = PaddingValues(8.dp),
        focusScale = 1.03f,
        modifier = modifier,
        leading = {
            Box(
                Modifier
                    .width(56.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                AsyncImage(
                    model = audio.cover.resizedImageUrl(ImageSize.PictureThumbnail),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        },
        trailing = if (audio.duration > 0) {
            { Text(audio.duration.asClock(), style = BvType.Label) }
        } else null,
    )
}
