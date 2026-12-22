package com.github.mytv.bv.ui.feature.space

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.VideoCard
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.TvFocusMemory
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.resizedImageUrl
import com.github.mytv.bv.viewmodel.user.CollectionViewModel

/** 合集里写在视频上面的内容。 */
internal enum class CollectionHead { None, Buttons, Full }

/**
 * 一个合集里的全部视频。单独一页、空间的右栏和电视都用它。
 *
 * @param head 标题和按钮写多少：别处已经写了标题时只要 [CollectionHead.Buttons]
 */
@Composable
internal fun CollectionGrid(
    vm: CollectionViewModel,
    player: SpacePlayer,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    head: CollectionHead = CollectionHead.Full,
    spacing: Dp = 16.dp,
    focus: TvFocusMemory? = null,
    grid: LazyGridState = rememberLazyGridState(),
) {
    LaunchedEffect(vm.collection?.key, vm.reversed) {
        // 刚回到这一页时列表是满的，不动它的位置
        if (!vm.videos.loaded) grid.scrollToItem(0)
    }
    TvColumnPivot {
        LazyVerticalGrid(
            columns = LocalDeviceProfile.current.spaceColumns(SpaceCell.Video),
            state = grid,
            modifier = modifier
                .fillMaxSize()
                .focusGroup(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            if (head != CollectionHead.None) {
                wide("head") { CollectionInfo(vm, player, showTitle = head == CollectionHead.Full, focus = focus) }
            }
            items(vm.videos.items, key = { it.aid }, contentType = { "video" }) { video ->
                VideoCard(
                    data = remember(video) { video.toCard() },
                    onClick = { player.open(video) },
                    modifier = focus?.item(video.aid) ?: Modifier,
                    // 看完的满格；看了一部分的接口没说清单位，不画
                    progress = if (video.position < 0) 1f else null,
                    menuActions = rememberVideoMenu(
                        video,
                        player,
                        onPlayFrom = { player.playList { vm.preparePlay(video.aid) } },
                    ),
                )
            }
            pagedStatus(vm.videos) { stringResource(R.string.space_empty) }
        }
    }
}

/** 合集的标题、数量、简介，接着看和正倒序。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CollectionInfo(
    vm: CollectionViewModel,
    player: SpacePlayer,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
    showCover: Boolean = false,
    focus: TvFocusMemory? = null,
) {
    val collection = vm.collection ?: return
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showCover && collection.cover.isNotEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(scheme.surfaceContainerHigh)
            ) {
                AsyncImage(
                    model = collection.cover.resizedImageUrl(ImageSize.SmallVideoCardCover),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (showTitle) {
                Text(
                    collection.title,
                    style = BvType.PanelTitle,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (collection.total > 0) {
                Text(
                    stringResource(R.string.space_video_count, collection.total),
                    style = BvType.Label,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (collection.description.isNotBlank()) {
                Text(
                    collection.description,
                    style = BvType.Small,
                    color = scheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        FlowRow(
            modifier = (focus?.header ?: Modifier).focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val resume = vm.resume
            BvButton(
                text = stringResource(if (resume != null) R.string.space_continue else R.string.library_play_all),
                onClick = { player.playList { vm.preparePlay(resume?.aid ?: 0L) } },
                icon = painterResource(R.drawable.ic_play_arrow_24),
                enabled = !player.preparing,
                modifier = focus?.top() ?: Modifier,
            )
            BvChip(
                stringResource(R.string.space_order_forward),
                selected = !vm.reversed,
                onClick = { vm.showReversed(false) },
            )
            BvChip(
                stringResource(R.string.space_order_reversed),
                selected = vm.reversed,
                onClick = { vm.showReversed(true) },
            )
        }
    }
}
