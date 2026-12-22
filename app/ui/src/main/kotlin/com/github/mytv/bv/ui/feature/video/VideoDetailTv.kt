package com.github.mytv.bv.ui.feature.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.Ambient
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.CoverTextShadow
import com.github.mytv.bv.ui.designsystem.component.HoldAction
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.component.TvDetailBackdrop
import com.github.mytv.bv.ui.designsystem.component.VideoCard
import com.github.mytv.bv.ui.designsystem.component.holdRing
import com.github.mytv.bv.ui.designsystem.component.holdToRun
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.LocalTvFocusMemory
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.TvRowPivot
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.focus.horizontalBleed
import com.github.mytv.bv.ui.designsystem.focus.rememberTvFocusMemory
import com.github.mytv.bv.ui.designsystem.focus.tvFocusItem
import com.github.mytv.bv.ui.designsystem.theme.BvType
import kotlinx.coroutines.delay

/** 电视详情的图标按钮（48dp）：点赞 / 投币 / 收藏 / 稍后再看 / UP 主（番剧为追番）。 */
@Immutable
internal data class TvDetailAction(
    val icon: Painter,
    val contentDescription: String,
    val checked: Boolean,
    val onClick: () -> Unit,
    /** 按住确认键的动作（点赞按钮的一键三连） */
    val hold: HoldAction? = null,
)

/**
 * 电视视频详情（原型 `detailTv`，CoverTheme 强制深色由调用方提供）：
 * 氛围光 + 铺满全屏的封面背景；左上信息区（Eyebrow、标题、UP 主行、简介、按钮行），
 * 初始焦点在「▶ 继续 P{n} · {mm:ss}」/「▶ 播放」；下方选集 / 合集 / 相关推荐卡片行（枢轴滚动）。
 */
@Composable
internal fun VideoDetailTv(
    ui: DetailUi,
    playLabel: String,
    onPlayDefault: () -> Unit,
    actions: List<TvDetailAction>,
    currentCid: Long,
    callbacks: DetailCallbacks,
    onShowDescription: () -> Unit,
) {
    val playRequester = remember { FocusRequester() }
    val memory = rememberTvFocusMemory()
    LaunchedEffect(Unit) {
        // 从点评、UP 主页、播放页回来时回到离开前的按钮或卡片
        if (memory.restoreOnce()) return@LaunchedEffect
        // 等第一帧布局完成再请求初始焦点
        delay(16)
        runCatching { playRequester.requestFocus() }
    }

    CompositionLocalProvider(LocalTvFocusMemory provides memory) {
        Box(Modifier.fillMaxSize()) {
            // Ambient 已经用 surface 铺底，这里不再重复画一层全屏背景
            Ambient(ui.cover, Modifier.fillMaxSize())
            TvDetailBackdrop(ui.cover, Modifier.fillMaxSize())

            Column(
                Modifier
                    .padding(start = 48.dp, top = 30.dp)
                    .width(520.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (ui.eyebrow.isNotEmpty()) {
                    Text(
                        ui.eyebrow,
                        style = BvType.Eyebrow.copy(shadow = CoverTextShadow),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    ui.title,
                    style = BvType.DetailTv,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (ui.seasons.size > 1) {
                    TvRowPivot {
                        LazyRow(
                            modifier = Modifier
                                .horizontalBleed(16.dp)
                                .focusRestorer()
                                .focusGroup(),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(
                                items = ui.seasons,
                                key = { index, s -> safeLazyKey(s.seasonId, index) },
                                contentType = { _, _ -> "season" },
                            ) { index, season ->
                                BvChip(
                                    text = season.title,
                                    selected = season.seasonId == ui.currentSeasonId,
                                    onClick = {
                                        if (season.seasonId != ui.currentSeasonId) callbacks.onSeasonSelect(season.seasonId)
                                    },
                                    modifier = tvFocusItem("season/$index"),
                                )
                            }
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (ui.upName.isNotEmpty()) {
                        BvAvatar(url = ui.upFace, size = 32.dp, fallbackText = ui.upName)
                        Text(
                            ui.upName,
                            style = TvUpNameStyle.copy(shadow = CoverTextShadow),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    }
                    if (ui.metaTv.isNotEmpty()) {
                        Text(
                            ui.metaTv,
                            style = BvType.Meta.copy(shadow = CoverTextShadow),
                            // 用主文字色：次要色带封面的色相，压在同色的封面大字上看不清
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // 没写简介的视频，接口给的是一个“-”
                if (ui.description.isNotBlank() && ui.description.trim() != "-") {
                    Text(
                        ui.description,
                        modifier = Modifier
                            .bvFocus(scale = 1.02f, corner = 12.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onShowDescription,
                            ),
                        style = TvDescriptionStyle.copy(shadow = CoverTextShadow),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    Modifier
                        .padding(top = 4.dp)
                        .then(memory.restorer(playRequester))
                        .focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BvButton(
                        text = playLabel,
                        onClick = onPlayDefault,
                        modifier = Modifier.focusRequester(playRequester).then(tvFocusItem("play")),
                        icon = painterResource(R.drawable.ic_play_arrow_24),
                        large = true,
                    )
                    actions.forEachIndexed { index, action ->
                        BvIconButton(
                            icon = action.icon,
                            contentDescription = action.contentDescription,
                            onClick = action.onClick,
                            modifier = tvFocusItem("action/$index")
                                .holdToRun(action.hold, action.onClick)
                                .holdRing(action.hold?.state, MaterialTheme.colorScheme.inversePrimary),
                            style = BvIconButtonStyle.Tonal,
                            size = 48.dp,
                            shape = if (action.checked) RoundedCornerShape(16.dp) else CircleShape,
                            focusCorner = if (action.checked) 16.dp else 999.dp,
                            containerColor = if (action.checked) MaterialTheme.colorScheme.primary else null,
                            contentColor = if (action.checked) MaterialTheme.colorScheme.onPrimary else null,
                        )
                    }
                }
            }

            TvColumnPivot {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = if (ui.seasons.size > 1) 340.dp else 300.dp),
                    contentPadding = PaddingValues(bottom = 27.dp),
                ) {
                    ui.rows.forEach { row ->
                        item(key = "header-${row.key}") {
                            SectionHeader(title = row.title, modifier = Modifier.padding(horizontal = 48.dp))
                        }
                        item(key = "row-${row.key}") {
                            TvRowPivot {
                                LazyRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRestorer()
                                        .focusGroup(),
                                    contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 10.dp, bottom = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    itemsIndexed(
                                        items = row.episodes,
                                        // 同详情页标签行：cid 为 0 的占位退化成下标，避免重复 key
                                        key = { index, ep -> safeLazyKey(ep.cid, index) },
                                        contentType = { _, _ -> "episode" },
                                    ) { index, episode ->
                                        TvEpisodeCard(
                                            episode = episode,
                                            onClick = { callbacks.onPlay(row, episode) },
                                            modifier = tvFocusItem("${row.key}/$index"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (ui.related.isNotEmpty()) {
                        item(key = "related-header") {
                            SectionHeader(
                                title = stringResource(R.string.video_detail_related),
                                modifier = Modifier.padding(start = 48.dp, top = 2.dp, end = 48.dp),
                            )
                        }
                        item(key = "related-row") {
                            TvRowPivot {
                                LazyRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRestorer()
                                        .focusGroup(),
                                    contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 10.dp, bottom = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    itemsIndexed(
                                        items = ui.related,
                                        key = { index, video -> safeLazyKey(video.avid, index) },
                                        contentType = { _, _ -> "related" },
                                    ) { index, video ->
                                        VideoCard(
                                            data = video,
                                            onClick = { callbacks.onRelatedClick(video) },
                                            modifier = tvFocusItem("related/$index"),
                                            width = 180.dp,
                                            showMeta = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
