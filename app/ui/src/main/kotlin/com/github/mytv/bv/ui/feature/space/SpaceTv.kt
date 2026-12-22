package com.github.mytv.bv.ui.feature.space

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.CardFrame
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.VideoCard
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.TvRowPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import dev.aaa1115910.biliapi.entity.user.SpaceCollection
import kotlinx.coroutines.flow.drop

private val TvPadding = 48.dp

/**
 * 电视页面的焦点：第一次进来落在 [top] 上；从别的页面回来时，回到离开前的那一项。
 */
@Stable
internal class TvFocusMemory(private val saved: MutableState<String?>) {
    // 只在进页面时看一次；之后每动一次焦点都会写，不能让界面跟着重组
    private val restore = Snapshot.withoutReadObservation { saved.value }
    private val card = FocusRequester()
    val first = FocusRequester()

    /** 加在每一项上，[key] 在这一页里不能重复 */
    fun item(key: Any): Modifier {
        val name = key.toString()
        val remembered = Modifier.onFocusChanged { if (it.hasFocus) saved.value = name }
        return if (name == restore) remembered.focusRequester(card) else remembered
    }

    /** 加在内容以外的按钮上：离开时焦点在这里，回来就不用找内容里的哪一项 */
    val header: Modifier = Modifier.onFocusChanged { if (it.hasFocus) saved.value = null }

    fun top(): Modifier = Modifier.focusRequester(first)

    suspend fun start() {
        // 网格里的项要量过一次才有
        repeat(3) {
            withFrameNanos { }
            if (restore != null && card.tryRequestFocus()) return
        }
        first.tryRequestFocus()
    }

    suspend fun focusTop() {
        withFrameNanos { }
        first.tryRequestFocus()
    }
}

@Composable
internal fun rememberTvFocusMemory(): TvFocusMemory {
    val saved = rememberSaveable { mutableStateOf<String?>(null) }
    return remember { TvFocusMemory(saved) }
}

/** 电视：头图做背景，资料、标签、内容从上到下；合集标签里一个合集一行视频。 */
@Composable
internal fun SpaceTv(state: SpaceState) {
    val vm = state.vm
    val focus = rememberTvFocusMemory()
    val grid = rememberLazyGridState()
    // 资料区滚出去了，下面的卡片开始压到头图上
    val headGone by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 } }
    val profile = LocalDeviceProfile.current
    val showsRows = state.tab == SpaceTab.Collections && !state.blocked

    BackHandler(state.tab == SpaceTab.Favorites && vm.folder != null) { vm.closeFolder() }
    BackHandler(state.tab == SpaceTab.Videos && vm.keyword.isNotEmpty()) { state.closeSearch() }
    LaunchedEffect(Unit) { focus.start() }
    // 打开或关上收藏夹、开始或清除搜索后，原来那一项已经不在了，焦点回到标签
    LaunchedEffect(vm, focus) {
        snapshotFlow { vm.folder?.id to vm.keyword }.drop(1).collect { focus.focusTop() }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        SpaceTvBackground(state, scrolled = headGone)
        TvColumnPivot {
            LazyVerticalGrid(
                columns = if (showsRows) GridCells.Fixed(1) else profile.spaceColumns(state.cell(isTv = true)),
                state = grid,
                modifier = Modifier
                    .fillMaxSize()
                    .focusGroup(),
                contentPadding = PaddingValues(start = TvPadding, end = TvPadding, top = 27.dp, bottom = 27.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                wide("header") {
                    Box(focus.header.then(if (state.blocked) focus.top() else Modifier).focusGroup()) {
                        SpaceTvHeader(state) { TvHeaderButtons(state) }
                    }
                }
                if (!state.blocked) wide("tabs") { TvTabs(state, focus) }
                if (showsRows) {
                    items(vm.collections.items, key = { it.key }, contentType = { "row" }) { collection ->
                        TvCollectionRow(state, collection, focus)
                    }
                    pagedStatus(vm.collections) { stringResource(R.string.space_empty_collections) }
                } else {
                    spaceContent(state, isTv = true, onPictures = { _, _ -> }, itemModifier = focus::item)
                }
            }
        }
        if (!state.blocked) BvTvHints(stringResource(R.string.library_hint_menu))
    }
}

@Composable
private fun TvHeaderButtons(state: SpaceState) {
    if (!state.vm.isSelf) {
        BvButton(
            text = stringResource(R.string.space_message),
            onClick = state::openChat,
            style = BvButtonStyle.Tonal,
            icon = painterResource(R.drawable.ic_mail_24),
        )
    }
    if (!state.blocked) {
        BvButton(
            text = stringResource(R.string.space_search),
            onClick = { state.overlay = SpaceOverlay.Search },
            style = BvButtonStyle.Tonal,
            icon = painterResource(R.drawable.ic_search_24),
        )
    }
    BvButton(
        text = stringResource(R.string.common_more),
        onClick = { state.overlay = SpaceOverlay.Menu },
        style = BvButtonStyle.Tonal,
        icon = painterResource(R.drawable.ic_more_horiz_24),
    )
}

/** 聚焦即切换；从下面按上键进来时回到选中的那个，不会误切。 */
@Composable
private fun TvTabs(state: SpaceState, focus: TvFocusMemory) {
    Row(
        focus.header
            .focusRestorer(focus.first)
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.tabs.forEach { tab ->
            BvChip(
                text = stringResource(tab.label),
                selected = state.tab == tab,
                onClick = { state.selectTab(tab) },
                selectOnFocus = true,
                modifier = if (state.tab == tab) focus.top() else Modifier,
            )
        }
    }
}

/** 一个合集：名字和数量，下面是头一页视频，最后一张打开整个合集。 */
@Composable
private fun TvCollectionRow(state: SpaceState, collection: SpaceCollection, focus: TvFocusMemory) {
    val vm = state.vm
    LaunchedEffect(collection.key) { vm.loadPreview(collection) }
    val videos = vm.previews[collection.key]
    Column(Modifier.bleed(TvPadding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.padding(horizontal = TvPadding),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                collection.title,
                modifier = Modifier.weight(1f, fill = false),
                style = BvType.Section,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.space_video_count, collection.total),
                style = BvType.Label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TvRowPivot {
            LazyRow(
                modifier = Modifier
                    .focusRestorer()
                    .focusGroup(),
                contentPadding = PaddingValues(horizontal = TvPadding, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(videos.orEmpty(), key = { it.aid }, contentType = { "video" }) { video ->
                    VideoCard(
                        data = remember(video) { video.toCard() },
                        onClick = { state.player.open(video) },
                        modifier = focus.item("${collection.key}-${video.aid}"),
                        width = 196.dp,
                        menuActions = rememberVideoMenu(
                            video,
                            state.player,
                            onPlayFrom = { state.playCollection(collection, video) },
                        ),
                    )
                }
                // 不给固定 key：它比视频先出现，带 key 的话视频插到前面后，这一行会跟着它停在末尾
                item(contentType = "all") {
                    // 视频没读到时也能从这里进去
                    CardFrame(
                        cover = null,
                        aspectRatio = 16f / 10f,
                        onClick = { state.openCollection(collection) },
                        width = 196.dp,
                        modifier = focus.item("${collection.key}-all"),
                        coverContent = {
                            Text(
                                stringResource(R.string.space_view_all),
                                modifier = Modifier.align(Alignment.Center),
                                style = BvType.BodyBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        },
                    ) {}
                }
                if (videos == null) {
                    item(contentType = "loading") {
                        Box(Modifier.height(122.dp), contentAlignment = Alignment.Center) { LoadMoreIndicator() }
                    }
                }
            }
        }
    }
}
