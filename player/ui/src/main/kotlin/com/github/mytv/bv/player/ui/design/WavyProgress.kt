@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.design

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.player.entity.LocalVideoPlayerConfigData

private val WavyTrackColor = Color.White.copy(alpha = 0.35f)
private val SponsorRangeColor = Color(0xFFFFC107)

/**
 * 进度条轨道高度（第 7.14 节）。有高能曲线时组件整体变高，
 * 但轨道和拖动/点按区域始终对齐组件底部的这 12dp。
 */
internal val WavyTrackHeight = 12.dp

/** 高能曲线默认高度；电视端远看传大一点，详情内嵌播放器传小一点。 */
internal val HighEnergyCurveHeight = 14.dp

/** 曲线底边与轨道之间的空隙，避开波浪的波峰。 */
private val HighEnergyCurveGap = 2.dp
private val HighEnergyRidgeWidth = 1.dp

/** 数据层只在曲线非平坦时发布（完整时间轴等距 0..1）；少于 2 个点画不成线，按无数据处理。 */
private fun List<Float>.isDrawableHighEnergyCurve() = size >= 2

internal data class SponsorProgressRange(
    val startFraction: Float,
    val endFraction: Float,
)

/** 只展示启用空降助手后实际获取到的推广片段，越界时间钳制到当前视频时长内。 */
@Composable
internal fun rememberSponsorProgressRanges(duration: Long): List<SponsorProgressRange> {
    val config = LocalVideoPlayerConfigData.current
    val safeDuration = duration.coerceAtLeast(1L)
    return remember(config.skipSponsorSegments, config.sponsorSegments, safeDuration) {
        if (!config.skipSponsorSegments) return@remember emptyList()
        config.sponsorSegments.mapNotNull { segment ->
            val start = (segment.start * 1000 / safeDuration).toFloat().coerceIn(0f, 1f)
            val end = (segment.end * 1000 / safeDuration).toFloat().coerceIn(0f, 1f)
            if (end > start) SponsorProgressRange(start, end) else null
        }
    }
}

/**
 * 高能曲线：在自身边界内（高 [curveHeight]，下方再留 2dp 空隙）画一条纯展示的热度曲线。
 * 已播部分用进度色，未播部分用半透明白。路径只在数据、颜色或尺寸变化时重建；
 * 播放进度只在绘制阶段读取，不触发重组、不逐帧分配。不可聚焦、不处理触摸。
 */
@Composable
private fun HighEnergyCurve(
    curve: List<Float>,
    progress: () -> Float,
    playedColor: Color,
    curveHeight: Dp,
) {
    val currentProgress = rememberUpdatedState(progress)
    val drawModifier = remember(curve, playedColor) {
        Modifier.drawWithCache {
            val ridgeWidth = HighEnergyRidgeWidth.toPx()
            // 顶部留半个描边宽度，峰值的描边也落在边界内
            val top = ridgeWidth / 2f
            val baseline = size.height
            val span = baseline - top
            val stepX = size.width / (curve.size - 1)

            // 相邻点之间用水平切线的三次曲线连接：平滑且不会冲出 [top, baseline]
            val ridge = Path()
            var prevX = 0f
            var prevY = baseline - curve[0].coerceIn(0f, 1f) * span
            ridge.moveTo(prevX, prevY)
            for (i in 1 until curve.size) {
                val x = stepX * i
                val y = baseline - curve[i].coerceIn(0f, 1f) * span
                val midX = (prevX + x) / 2f
                ridge.cubicTo(midX, prevY, midX, y, x, y)
                prevX = x
                prevY = y
            }
            val area = Path().apply {
                addPath(ridge)
                lineTo(size.width, baseline)
                lineTo(0f, baseline)
                close()
            }

            val playedFill = Brush.verticalGradient(
                colors = listOf(playedColor.copy(alpha = 0.55f), playedColor.copy(alpha = 0.10f)),
                startY = top,
                endY = baseline,
            )
            val restFill = Brush.verticalGradient(
                colors = listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.05f)),
                startY = top,
                endY = baseline,
            )
            val playedRidge = playedColor.copy(alpha = 0.9f)
            val restRidge = Color.White.copy(alpha = 0.5f)
            val ridgeStroke = Stroke(width = ridgeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            // RTL 下 Material 进度条从右往左走，曲线整体水平镜像以对齐轨道方向
            val mirror = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f

            onDrawBehind {
                val splitX = size.width * currentProgress.value().coerceIn(0f, 1f)
                scale(scaleX = mirror, scaleY = 1f, pivot = Offset(size.width / 2f, 0f)) {
                    clipRect(left = 0f, top = 0f, right = splitX, bottom = size.height) {
                        drawPath(area, playedFill)
                        drawPath(ridge, playedRidge, style = ridgeStroke)
                    }
                    clipRect(left = splitX, top = 0f, right = size.width, bottom = size.height) {
                        drawPath(area, restFill)
                        drawPath(ridge, restRidge, style = ridgeStroke)
                    }
                }
            }
        }
    }
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = HighEnergyCurveGap)
            .height(curveHeight)
            .then(drawModifier)
    )
}

/**
 * 第 7.14 节 `WavyProgress`：播放中 `LinearWavyProgressIndicator`（高 12dp），
 * 暂停时改用普通 `LinearProgressIndicator`（拉直），切换用 `Crossfade(defaultEffectsSpec)`。
 * 进度色默认 primary（详情内嵌播放器传 inversePrimary），轨道色 White α0.35。
 *
 * [highEnergyCurve] 有数据时在轨道正上方加一段高能曲线（高 [highEnergyHeight] + 2dp 空隙），
 * 组件相应变高、轨道仍在最底部的 12dp；没有数据时与原来完全一样，不占位。
 */
@Composable
internal fun WavyProgress(
    progress: () -> Float,
    waving: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    sponsorRanges: List<SponsorProgressRange> = emptyList(),
    highEnergyCurve: List<Float> = emptyList(),
    highEnergyHeight: Dp = HighEnergyCurveHeight,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (highEnergyCurve.isDrawableHighEnergyCurve()) {
            HighEnergyCurve(
                curve = highEnergyCurve,
                progress = progress,
                playedColor = color,
                curveHeight = highEnergyHeight,
            )
        }
        WavyTrack(
            progress = progress,
            waving = waving,
            color = color,
            sponsorRanges = sponsorRanges,
        )
    }
}

/** 12dp 轨道本体：波浪 / 拉直进度 + 空降助手黄色段。 */
@Composable
private fun WavyTrack(
    progress: () -> Float,
    waving: Boolean,
    color: Color,
    sponsorRanges: List<SponsorProgressRange>,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(WavyTrackHeight),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(
            targetState = waving,
            modifier = Modifier.fillMaxWidth(),
            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
            label = "wavyProgress",
        ) { wavy ->
            if (wavy) {
                LinearWavyProgressIndicator(
                    progress = progress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(WavyTrackHeight),
                    color = color,
                    trackColor = WavyTrackColor,
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(WavyTrackHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    LinearProgressIndicator(
                        progress = progress,
                        modifier = Modifier.fillMaxWidth(),
                        color = color,
                        trackColor = WavyTrackColor,
                    )
                }
            }
        }
        SponsorProgressRanges(sponsorRanges)
    }
}

@Composable
private fun SponsorProgressRanges(ranges: List<SponsorProgressRange>) {
    if (ranges.isEmpty()) return
    Canvas(modifier = Modifier.fillMaxWidth().height(WavyTrackHeight)) {
        val markerHeight = 6.dp.toPx()
        ranges.forEach { range ->
            val startX = size.width * range.startFraction
            val endX = size.width * range.endFraction
            drawRoundRect(
                color = SponsorRangeColor,
                topLeft = Offset(startX, (size.height - markerHeight) / 2),
                size = Size(endX - startX, markerHeight),
                cornerRadius = CornerRadius(markerHeight / 2),
            )
        }
    }
}

/**
 * 可拖动的 [WavyProgress]：在轨道上叠一个透明 `Slider` 处理拖动和点按（第 7.14 节）。
 * 轨道仍是 12dp，透明 Slider 用 requiredHeight 以轨道为中心向上下溢出，扩大触摸区域；
 * 有高能曲线时曲线只加在轨道上方，Slider 与轨道的对齐关系不变。
 *
 * @param progress 当前播放进度 0..1
 * @param onDrag 拖动中回调当前比例；松手后回调 null
 * @param onSeek 松手（或点按）时回调目标比例
 */
@Composable
internal fun DraggableWavyProgress(
    progress: Float,
    waving: Boolean,
    onDrag: (Float?) -> Unit,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    sponsorRanges: List<SponsorProgressRange> = emptyList(),
    highEnergyCurve: List<Float> = emptyList(),
    highEnergyHeight: Dp = HighEnergyCurveHeight,
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnSeek by rememberUpdatedState(onSeek)
    val shown = dragFraction ?: progress.coerceIn(0f, 1f)
    val shownProgress = { dragFraction ?: progress.coerceIn(0f, 1f) }

    Column(modifier = modifier.fillMaxWidth()) {
        if (highEnergyCurve.isDrawableHighEnergyCurve()) {
            HighEnergyCurve(
                curve = highEnergyCurve,
                progress = shownProgress,
                playedColor = color,
                curveHeight = highEnergyHeight,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(WavyTrackHeight),
            contentAlignment = Alignment.Center,
        ) {
            WavyTrack(
                progress = shownProgress,
                waving = waving && dragFraction == null,
                color = color,
                sponsorRanges = sponsorRanges,
            )
            Slider(
                value = shown,
                onValueChange = {
                    dragFraction = it
                    currentOnDrag(it)
                },
                onValueChangeFinished = {
                    dragFraction?.let { currentOnSeek(it) }
                    dragFraction = null
                    currentOnDrag(null)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .requiredHeight(36.dp),
                colors = SliderDefaults.colors(
                    thumbColor = Color.Transparent,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent,
                ),
                thumb = {},
                track = { Spacer(Modifier.fillMaxWidth().height(WavyTrackHeight)) },
            )
        }
    }
}
