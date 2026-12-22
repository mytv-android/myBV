package com.github.mytv.bv.ui.feature.offline

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.offline.OfflineExtrasStore
import com.github.mytv.bv.offline.OfflineGroupKind
import com.github.mytv.bv.offline.OfflineItem
import com.github.mytv.bv.offline.OfflineLive
import com.github.mytv.bv.offline.OfflineState
import com.github.mytv.bv.offline.OfflineStorage
import com.github.mytv.bv.offline.OfflineVolume
import com.github.mytv.bv.ui.designsystem.component.BvSelectionMark
import com.github.mytv.bv.ui.designsystem.component.CardFrame
import com.github.mytv.bv.ui.designsystem.component.DurationBadge
import com.github.mytv.bv.ui.designsystem.focus.focusRing
import com.github.mytv.bv.ui.designsystem.focus.showFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.formatHourMinSec
import com.github.mytv.bv.util.resizedImageUrl
import com.github.mytv.bv.viewmodel.offline.OfflineLibrary
import com.github.mytv.bv.viewmodel.offline.OfflineWork
import java.io.File

/** 本地有封面就用本地的（断网时也有图），没有再用地址。 */
@Composable
internal fun OfflineImage(file: File?, url: String, version: Any?, modifier: Modifier = Modifier) {
    val model: Any = remember(file, url, version) {
        file?.takeIf { it.exists() } ?: url.resizedImageUrl(ImageSize.SmallVideoCardCover)
    }
    AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

@Composable
internal fun OfflineItemImage(item: OfflineItem, storage: OfflineStorage, modifier: Modifier = Modifier) {
    val file = remember(item.id, item.volumeId) { storage.dirOf(item)?.let { File(it, OfflineExtrasStore.COVER) } }
    OfflineImage(file, item.cover, item.completed, modifier)
}

/** 横的封面。剧集的作品封面是竖的，横着放时用最近看的那一集的 */
@Composable
internal fun OfflineWorkImage(work: OfflineWork, storage: OfflineStorage, modifier: Modifier = Modifier) {
    val episode = (work.lastPlayed ?: work.items.firstOrNull())?.takeIf { work.group.kind == OfflineGroupKind.Pgc && it.cover.isNotBlank() }
    if (episode != null) OfflineItemImage(episode, storage, modifier)
    else OfflineImage(remember(work.group.id) { storage.groupCover(work.group.id) }, work.group.cover, work.items.size, modifier)
}

/** 细进度条；[error] 时用错误色 */
@Composable
internal fun OfflineProgress(value: Float, modifier: Modifier = Modifier, error: Boolean = false, height: Dp = 4.dp) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHighest)
    ) {
        Box(
            Modifier
                .fillMaxWidth(value.coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(if (error) scheme.error else scheme.primary)
        )
    }
}

/**
 * 列表行：封面 + 标题 + 说明 + 进度条 + 右侧按钮。
 *
 * @param marked 非空时在多选，封面左上角显示勾选状态
 * @param highlighted 两栏时左栏当前选中的作品
 */
@Composable
internal fun OfflineRow(
    title: String,
    meta: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverWidth: Dp = 112.dp,
    error: Boolean = false,
    progress: Float? = null,
    highlighted: Boolean = false,
    marked: Boolean? = null,
    trailing: (@Composable () -> Unit)? = null,
    cover: @Composable BoxScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier
            .fillMaxWidth()
            .focusRing(showFocus(focused), 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (highlighted) scheme.secondaryContainer else Color.Transparent)
            .indication(interaction, ripple())
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(coverWidth)
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainerHigh)
        ) {
            cover()
            if (marked != null) BvSelectionMark(marked, Modifier.padding(5.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                title,
                style = BvType.CardTitle,
                color = if (highlighted) scheme.onSecondaryContainer else scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                meta,
                style = BvType.Label.copy(fontFeatureSettings = "tnum"),
                color = when {
                    error -> scheme.error
                    highlighted -> scheme.onSecondaryContainer
                    else -> scheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (progress != null) OfflineProgress(progress, error = error)
        }
        trailing?.invoke()
    }
}

/** 网格卡：封面 + 时长 + 进度条 + 标题 + 说明。分集网格和电视的作品网格都用它。 */
@Composable
internal fun OfflineCard(
    title: String,
    meta: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    progress: Float? = null,
    error: Boolean = false,
    marked: Boolean? = null,
    cover: @Composable BoxScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    CardFrame(
        cover = null,
        aspectRatio = 16f / 10f,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        coverContent = {
            cover()
            if (badge != null) DurationBadge(badge, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            if (progress != null && progress > 0f) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(if (error) scheme.error else scheme.primary)
                )
            }
            if (marked != null) BvSelectionMark(marked, Modifier.align(Alignment.TopStart).padding(6.dp))
        },
    ) {
        Text(
            title,
            style = BvType.CardTitle,
            color = scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            meta,
            style = BvType.Meta.copy(fontFeatureSettings = "tnum"),
            color = if (error) scheme.error else scheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 一条缓存的网格卡：没下完的显示下载进度，下完的显示看到哪了。 */
@Composable
internal fun OfflineItemCard(
    item: OfflineItem,
    live: OfflineLive?,
    storage: OfflineStorage,
    marked: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = item.fullTitle,
) {
    val context = LocalContext.current
    val busy = !item.completed || live != null
    OfflineCard(
        title = title,
        meta = if (busy) context.offlineStateText(item, live)
        else "${context.offlineWatchedText(item)} · ${context.offlineSize(item.totalSize)}",
        badge = item.durationMs.takeIf { it > 0L }?.formatHourMinSec(),
        progress = if (busy) item.progressOf(live) else item.watchedProgress,
        error = item.state == OfflineState.Failed,
        marked = marked,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
    ) { OfflineItemImage(item, storage, Modifier.fillMaxSize()) }
}

/** 当前默认存储：没设过或没插上时是本机 */
internal fun List<OfflineVolume>.default(id: String): OfflineVolume? =
    firstOrNull { it.id == id && it.available } ?: firstOrNull { it.internal }

/** 底部的占用条：myBV 占多少、还剩多少。 */
@Composable
internal fun OfflineSpaceBar(
    library: OfflineLibrary,
    volume: OfflineVolume,
    showName: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val mine = library.bytesByVolume[volume.id] ?: 0L
    val total = volume.totalBytes.coerceAtLeast(1L)
    Column(
        modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainer)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                stringResource(R.string.offline_space_used, offlineSizeText(mine)),
                style = BvType.Label,
                color = scheme.onSurfaceVariant,
            )
            Text(
                if (showName) stringResource(R.string.offline_volume_line, volume.label(), volume.stateText())
                else volume.stateText(),
                style = BvType.Label,
                color = scheme.onSurfaceVariant,
            )
        }
        // 深色是 myBV 占的，浅色是设备上其他东西占的
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(scheme.surfaceContainerHighest)
        ) {
            val used = (total - volume.freeBytes).coerceIn(0L, total)
            Box(
                Modifier
                    .fillMaxWidth(used.toFloat() / total)
                    .fillMaxHeight()
                    .background(scheme.outlineVariant)
            )
            Box(
                Modifier
                    .fillMaxWidth((mine.toFloat() / total).coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(scheme.primary)
            )
        }
    }
}
