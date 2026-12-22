@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.touch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.util.rememberBvHapticAction
import androidx.compose.ui.unit.sp
import dev.aaa1115910.biliapi.entity.video.VideoShot
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.SeekPreviewRow
import com.github.mytv.bv.player.ui.design.CinemaScrim
import com.github.mytv.bv.player.ui.design.CompactChipPadding
import com.github.mytv.bv.player.ui.design.CompactChipText
import com.github.mytv.bv.player.ui.design.DraggableWavyProgress
import com.github.mytv.bv.player.ui.design.LocalPlayerDpad
import com.github.mytv.bv.player.ui.design.PlainIconButton
import com.github.mytv.bv.player.ui.design.PlayerChip
import com.github.mytv.bv.player.ui.design.PlayerRoundButton
import com.github.mytv.bv.player.ui.design.PlayerType
import com.github.mytv.bv.player.ui.design.animatedPillShape
import com.github.mytv.bv.player.ui.design.bvFocus
import com.github.mytv.bv.player.ui.design.rememberSponsorProgressRanges
import com.github.mytv.bv.player.ui.design.WavyTrackHeight
import com.github.mytv.bv.player.entity.LocalVideoPlayerConfigData
import androidx.compose.ui.platform.LocalDensity
import com.github.mytv.bv.util.formatHourMinSec

/** 控制栏上吞掉点击，避免点到按钮之间的空白处时切换控制层（旧版 noRippleClickable {} 的作用）。 */
private fun Modifier.consumeTaps(): Modifier = pointerInput(Unit) { detectTapGestures { } }

private val TabularTime = TextStyle(fontFeatureSettings = PlayerType.TabularNum)

/** 手机 / 平板 两套尺寸（原型 playerPhone / playerTablet）。 */
private class FullscreenMetrics(
    val bottomStart: Dp,
    val bottomEnd: Dp,
    val bottomPadding: Dp,
    val maxBottomWidth: Dp,
    val columnSpacing: Dp,
    val rowSpacing: Dp,
    val fontSize: Float,
)

private val PhoneMetrics = FullscreenMetrics(
    bottomStart = 20.dp, bottomEnd = 20.dp, bottomPadding = 12.dp, maxBottomWidth = Dp.Unspecified,
    columnSpacing = 6.dp, rowSpacing = 12.dp, fontSize = 12f,
)
private val TabletMetrics = FullscreenMetrics(
    bottomStart = 28.dp, bottomEnd = 28.dp, bottomPadding = 20.dp, maxBottomWidth = 800.dp,
    columnSpacing = 8.dp, rowSpacing = 14.dp, fontSize = 13f,
)

/** 预览缩略图与进度条顶部的间距（原型：缩略图底边在 bottom 78 处，进度条顶部在 bottom 54 处）。 */
private val PreviewGap = 24.dp

/**
 * 全屏控制层（第 9.4 节 手机 780×360 / 平板）：
 * CinemaScrim + 顶栏 + 中央 72dp 播放按钮 + 底部（可拖动 WavyProgress + 按钮行）。
 * 侧边面板盖在画面上时隐藏顶栏和中央按钮（原型 playerTablet），底部让出 [endInset]。
 *
 * @param onDanmakuLongPress 长按弹幕开关打开弹幕面板
 * @param onCompose 「发弹幕」；为 null 时不显示
 * @param sleepText 睡眠定时的剩余时间；没开时为 null
 */
@Composable
internal fun FullscreenControls(
    isTablet: Boolean,
    panelOpen: Boolean,
    title: String,
    isPlaying: Boolean,
    position: Long,
    duration: Long,
    danmakuEnabled: Boolean,
    showEpisodes: Boolean,
    hasNext: Boolean,
    speedText: String,
    resolutionText: String,
    videoShot: VideoShot?,
    dragFraction: Float?,
    onDragFractionChange: (Float?) -> Unit,
    onBack: () -> Unit,
    onOpenSubtitle: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onOpenMore: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenQuality: () -> Unit,
    onExitFullScreen: () -> Unit,
    onSeek: (Long) -> Unit,
    onDanmakuLongPress: () -> Unit,
    onCompose: (() -> Unit)?,
    onLock: () -> Unit,
    sleepText: String?,
    modifier: Modifier = Modifier,
    endInset: Dp = 0.dp,
) {
    val metrics = if (isTablet) TabletMetrics else PhoneMetrics
    val safeDuration = duration.coerceAtLeast(1L)
    val shownPosition = dragFraction?.let { (it * safeDuration).toLong() } ?: position
    val sponsorRanges = rememberSponsorProgressRanges(duration)
    val highEnergyCurve = LocalVideoPlayerConfigData.current.highEnergyCurve

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(modifier = modifier.fillMaxSize()) {
            CinemaScrim()

            if (!panelOpen) {
                // 顶栏 at (top 12, start 16, end 16)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .padding(top = 12.dp, start = 16.dp, end = 16.dp)
                        .consumeTaps(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlainIconButton(
                        icon = painterResource(R.drawable.ic_arrow_back_24),
                        contentDescription = stringResource(R.string.player_ui_cd_back),
                        onClick = onBack,
                    )
                    Text(
                        modifier = Modifier.weight(1f),
                        text = title,
                        style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (sleepText != null) {
                        Text(text = sleepText, style = TabularTime.copy(fontSize = 12.sp), maxLines = 1)
                    }
                    PlainIconButton(
                        icon = painterResource(R.drawable.ic_subtitles_24),
                        contentDescription = stringResource(R.string.player_ui_cd_subtitle),
                        onClick = onOpenSubtitle,
                    )
                    if (onCompose != null) {
                        VideoOutlineChip(
                            text = stringResource(R.string.player_ui_danmaku_compose),
                            onClick = onCompose,
                        )
                    }
                    PlayerChip(
                        text = stringResource(
                            if (danmakuEnabled) R.string.player_ui_danmaku_on else R.string.player_ui_danmaku_off
                        ),
                        selected = danmakuEnabled,
                        onClick = onToggleDanmaku,
                        onLongClick = onDanmakuLongPress,
                        onLongClickLabel = stringResource(R.string.player_ui_panel_danmaku),
                        contentPadding = CompactChipPadding,
                        textStyle = CompactChipText.copy(fontSize = 12.sp),
                        unselectedContentColor = Color.White,
                        unselectedBorderColor = Color.White.copy(alpha = 0.4f),
                    )
                    PlainIconButton(
                        icon = painterResource(R.drawable.ic_lock_open_24),
                        contentDescription = stringResource(R.string.player_ui_cd_lock),
                        onClick = onLock,
                    )
                    PlainIconButton(
                        icon = painterResource(R.drawable.ic_tune_24),
                        contentDescription = stringResource(R.string.player_ui_cd_settings),
                        onClick = onOpenMore,
                    )
                }

                // 中央大按钮：中心比画面中心高 10dp（原型 margin-top -46）
                CenterPlayButton(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = (-10).dp),
                    isPlaying = isPlaying,
                    onClick = onPlayPause,
                )
            }

            // 底部 Column
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(
                        start = metrics.bottomStart,
                        end = metrics.bottomEnd + endInset,
                        bottom = metrics.bottomPadding,
                    )
                    .widthIn(max = metrics.maxBottomWidth)
                    .fillMaxWidth()
                    .consumeTaps(),
                verticalArrangement = Arrangement.spacedBy(metrics.columnSpacing),
            ) {
                SeekPreviewRow(
                    bottomGap = PreviewGap - metrics.columnSpacing,
                    visible = dragFraction != null,
                    fraction = dragFraction ?: 0f,
                    videoShot = videoShot,
                    position = shownPosition,
                )
                DraggableWavyProgress(
                    progress = position / safeDuration.toFloat(),
                    waving = isPlaying,
                    sponsorRanges = sponsorRanges,
                    highEnergyCurve = highEnergyCurve,
                    onDrag = onDragFractionChange,
                    onSeek = { onSeek((it * safeDuration).toLong()) },
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(metrics.rowSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlainIconButton(
                        icon = painterResource(
                            if (isPlaying) R.drawable.ic_pause_24 else R.drawable.ic_play_arrow_24
                        ),
                        contentDescription = stringResource(
                            if (isPlaying) R.string.player_ui_cd_pause else R.string.player_ui_cd_play
                        ),
                        onClick = onPlayPause,
                    )
                    PlainIconButton(
                        icon = painterResource(R.drawable.ic_skip_next_24),
                        contentDescription = stringResource(R.string.player_ui_cd_next),
                        onClick = onNext,
                        enabled = hasNext,
                    )
                    Text(
                        text = stringResource(
                            R.string.player_ui_time_progress,
                            shownPosition.formatHourMinSec(),
                            duration.formatHourMinSec()
                        ),
                        style = TabularTime.copy(fontSize = metrics.fontSize.sp),
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    if (showEpisodes) {
                        VideoOutlineChip(text = stringResource(R.string.player_ui_episodes), onClick = onOpenEpisodes)
                    }
                    VideoOutlineChip(text = speedText, onClick = onOpenSpeed)
                    PlayerChip(
                        text = resolutionText,
                        selected = true,
                        onClick = onOpenQuality,
                        contentPadding = CompactChipPadding,
                        textStyle = CompactChipText,
                    )
                    PlainIconButton(
                        icon = painterResource(R.drawable.ic_fullscreen_exit_24),
                        contentDescription = stringResource(R.string.player_ui_cd_exit_fullscreen),
                        onClick = onExitFullScreen,
                    )
                }
            }
        }
    }
}

/** 锁定后唯一能按的东西：左侧中间的解锁按钮。 */
@Composable
internal fun UnlockButton(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    PlayerRoundButton(
        modifier = modifier,
        icon = painterResource(R.drawable.ic_lock_24),
        contentDescription = stringResource(R.string.player_ui_cd_unlock),
        size = 52.dp,
        container = Color.Black.copy(alpha = 0.55f),
        content = Color.White,
        onClick = onUnlock,
    )
}

/** 画面上的描边小标签：白字 + 白 α0.4 描边（原型「选集」「1.0×」）。 */
@Composable
private fun VideoOutlineChip(text: String, onClick: () -> Unit) {
    PlayerChip(
        text = text,
        selected = false,
        onClick = onClick,
        contentPadding = CompactChipPadding,
        textStyle = CompactChipText,
        unselectedContentColor = Color.White,
        unselectedBorderColor = Color.White.copy(alpha = 0.4f),
    )
}

/**
 * 中央大按钮 72dp：暂停中 = 圆角 24 的方形、图标播放；播放中 = 圆形、图标暂停。
 * 背景 primaryContainer，形状变化 fastSpatialSpec。
 */
@Composable
private fun CenterPlayButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dpad = LocalPlayerDpad.current
    val shape = animatedPillShape(from = 24.dp, pill = isPlaying, fast = true, label = "centerPlayShape")
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(72.dp)
            .bvFocus(dpad = dpad, corner = 36.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.primaryContainer, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                role = Role.Button,
                onClick = rememberBvHapticAction { onClick() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(if (isPlaying) R.drawable.ic_pause_24 else R.drawable.ic_play_arrow_24),
            contentDescription = stringResource(if (isPlaying) R.string.player_ui_cd_pause else R.string.player_ui_cd_play),
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/**
 * 详情页内嵌播放器的精简控制层（第 9.3 节）：
 * CinemaScrim；左上返回、右上更多；底部 Row：暂停 | WavyProgress(inversePrimary) | 时间 | 全屏。
 * 手机：start/end 12, bottom 8, spacedBy 10，图标 20dp，时间「06:12」11sp；
 * 平板：start/end 20, bottom 14, spacedBy 12，时间「06:12 / 18:42」12sp。
 */
@Composable
internal fun EmbeddedControls(
    isTablet: Boolean,
    isPlaying: Boolean,
    position: Long,
    duration: Long,
    onBack: () -> Unit,
    onMore: (() -> Unit)?,
    onPlayPause: () -> Unit,
    onEnterFullScreen: () -> Unit,
    onSeek: (Long) -> Unit,
    onDragFractionChange: (Float?) -> Unit,
    dragFraction: Float?,
    modifier: Modifier = Modifier,
) {
    val safeDuration = duration.coerceAtLeast(1L)
    val shownPosition = dragFraction?.let { (it * safeDuration).toLong() } ?: position
    val sponsorRanges = rememberSponsorProgressRanges(duration)
    val highEnergyCurve = LocalVideoPlayerConfigData.current.highEnergyCurve
    val iconSize = if (isTablet) 24.dp else 20.dp
    // 底部一行按同一条水平线对齐：图标/时间取自身中线，进度条取 12dp 轨道中线。
    // 没有高能曲线时与原 CenterVertically 等价；有曲线时这一行只向上长高，图标与轨道位置不变。
    val trackHalfPx = with(LocalDensity.current) { (WavyTrackHeight / 2).roundToPx() }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(modifier = modifier.fillMaxSize()) {
            CinemaScrim()
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 4.dp, top = 2.dp)
                    .size(40.dp),
                contentAlignment = Alignment.Center,
            ) {
                PlainIconButton(
                    icon = painterResource(R.drawable.ic_arrow_back_24),
                    contentDescription = stringResource(R.string.player_ui_cd_back),
                    onClick = onBack,
                )
            }
            if (onMore != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 4.dp, top = 2.dp)
                        .size(40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    PlainIconButton(
                        icon = painterResource(R.drawable.ic_more_vert_24),
                        contentDescription = stringResource(R.string.player_ui_cd_more),
                        onClick = onMore,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(
                        start = if (isTablet) 20.dp else 12.dp,
                        end = if (isTablet) 20.dp else 12.dp,
                        bottom = if (isTablet) 14.dp else 8.dp,
                    )
                    .consumeTaps(),
                horizontalArrangement = Arrangement.spacedBy(if (isTablet) 12.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val alignCenter = Modifier.alignBy { it.measuredHeight / 2 }
                PlainIconButton(
                    modifier = alignCenter,
                    icon = painterResource(
                        if (isPlaying) R.drawable.ic_pause_24 else R.drawable.ic_play_arrow_24
                    ),
                    contentDescription = stringResource(
                        if (isPlaying) R.string.player_ui_cd_pause else R.string.player_ui_cd_play
                    ),
                    onClick = onPlayPause,
                    size = iconSize,
                )
                DraggableWavyProgress(
                    modifier = Modifier
                        .weight(1f)
                        .alignBy { it.measuredHeight - trackHalfPx },
                    progress = position / safeDuration.toFloat(),
                    waving = isPlaying,
                    color = MaterialTheme.colorScheme.inversePrimary,
                    sponsorRanges = sponsorRanges,
                    highEnergyCurve = highEnergyCurve,
                    highEnergyHeight = EmbeddedHighEnergyHeight,
                    onDrag = onDragFractionChange,
                    onSeek = { onSeek((it * safeDuration).toLong()) },
                )
                Text(
                    modifier = alignCenter,
                    text = if (isTablet) {
                        stringResource(
                            R.string.player_ui_time_progress,
                            shownPosition.formatHourMinSec(),
                            duration.formatHourMinSec()
                        )
                    } else {
                        shownPosition.formatHourMinSec()
                    },
                    style = TabularTime.copy(fontSize = if (isTablet) 12.sp else 11.sp),
                )
                PlainIconButton(
                    modifier = alignCenter,
                    icon = painterResource(R.drawable.ic_fullscreen_24),
                    contentDescription = stringResource(R.string.player_ui_cd_fullscreen),
                    onClick = onEnterFullScreen,
                    size = iconSize,
                )
            }
        }
    }
}

/** 详情内嵌播放器画面小，高能曲线压低一些。 */
private val EmbeddedHighEnergyHeight = 10.dp
