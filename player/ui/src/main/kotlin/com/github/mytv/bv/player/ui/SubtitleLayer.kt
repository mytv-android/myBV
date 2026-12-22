@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.player.entity.LocalVideoPlayerConfigData
import com.github.mytv.bv.player.entity.LocalVideoPlayerSeekData
import com.github.mytv.bv.player.entity.LocalVideoPlayerVideoInfoData
import com.github.mytv.bv.player.entity.PlayerSubtitleStyle
import dev.aaa1115910.bilisubtitle.entity.SubtitleItem
import dev.aaa1115910.bilisubtitle.entity.SubtitleItemStyle

/** 第二字幕相对主字幕的字号 */
private const val SecondaryScale = 0.76f

/**
 * 按时间取字幕。字幕可能互相重叠（ASS 很常见），所以从最后一条开始往回找，
 * 到「前面所有字幕都已经结束」为止。
 */
internal class SubtitleTrack(items: List<SubtitleItem>) {
    private val sorted = items.sortedBy { it.from.totalMills }
    private val latestEnd = LongArray(sorted.size).also { ends ->
        var max = Long.MIN_VALUE
        sorted.forEachIndexed { index, item ->
            max = maxOf(max, item.to.totalMills)
            ends[index] = max
        }
    }

    fun at(positionMs: Long): List<SubtitleItem> {
        var low = 0
        var high = sorted.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (sorted[mid].from.totalMills <= positionMs) low = mid + 1 else high = mid
        }
        var index = low - 1
        val result = ArrayList<SubtitleItem>(2)
        while (index >= 0 && latestEnd[index] >= positionMs) {
            if (sorted[index].isShowing(positionMs)) result.add(sorted[index])
            index--
        }
        result.reverse()
        return result
    }
}

/**
 * 字幕层：主字幕在上、第二字幕在下排开，不重叠。自带样式的 ASS 按文件里的位置和样式画。
 *
 * @param style 外观偏好
 * @param minBottom 控制层出现时字幕至少抬到这么高
 * @param endInset 右侧面板占掉的宽度，字幕留在剩下的地方
 */
@Composable
internal fun SubtitleLayer(
    style: PlayerSubtitleStyle,
    modifier: Modifier = Modifier,
    minBottom: Dp = 0.dp,
    endInset: Dp = 0.dp,
) {
    val config = LocalVideoPlayerConfigData.current
    val seekData = LocalVideoPlayerSeekData.current
    val offsetMs = config.subtitleOffsetMs
    val primary = rememberTrack(config.currentSubtitleData)
    val secondary = rememberTrack(config.currentSecondarySubtitleData)
    if (primary == null && secondary == null) return

    // 进度每 100ms 变化，但只有真正换字幕时才需要重组
    val primaryItems by remember(seekData, primary, offsetMs) {
        derivedStateOf { primary?.at(seekData.position - offsetMs).orEmpty() }
    }
    val secondaryItems by remember(seekData, secondary, offsetMs) {
        derivedStateOf { secondary?.at(seekData.position - offsetMs).orEmpty() }
    }
    val styled = if (style.useFileStyle) primaryItems.filter { it.style != null } else emptyList()
    val plainText = (primaryItems - styled.toSet()).joinToString("\n") { it.content }
    val secondaryText = secondaryItems.joinToString("\n") { it.content }

    Box(modifier = modifier.fillMaxSize().padding(end = endInset)) {
        if (styled.isNotEmpty()) FileStyledSubtitles(styled, config.currentSubtitleFontSize)
        if (plainText.isBlank() && secondaryText.isBlank()) return@Box
        Column(
            modifier = Modifier
                .align(if (style.atTop) Alignment.TopCenter else Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = style.horizontalMargin.dp)
                .padding(
                    top = if (style.atTop) config.currentSubtitleBottomPadding else 0.dp,
                    bottom = if (style.atTop) 0.dp else maxOf(config.currentSubtitleBottomPadding, minBottom),
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SubtitleLine(plainText, config.currentSubtitleFontSize, config.currentSubtitleBackgroundOpacity, style)
            SubtitleLine(
                secondaryText,
                config.currentSubtitleFontSize * SecondaryScale,
                config.currentSubtitleBackgroundOpacity,
                style,
            )
        }
    }
}

@Composable
private fun rememberTrack(items: List<SubtitleItem>): SubtitleTrack? {
    // 传进来的可能是会原地变化的状态列表，条数和首条一起当键
    return remember(items, items.size, items.firstOrNull()) {
        if (items.isEmpty()) null else SubtitleTrack(items.toList())
    }
}

/** 一条字幕：描边画在底下，文字画在上面。设置页的预览也用它。 */
@Composable
fun SubtitleLine(
    text: String,
    fontSize: TextUnit,
    backgroundOpacity: Float,
    style: PlayerSubtitleStyle,
    modifier: Modifier = Modifier,
) {
    if (text.isBlank()) return
    val textStyle = TextStyle(
        fontSize = fontSize,
        lineHeight = fontSize * 1.3f,
        fontWeight = FontWeight((style.weight * 100).coerceIn(100, 900)),
        textAlign = TextAlign.Center,
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = backgroundOpacity))
            .padding(vertical = 4.dp, horizontal = 12.dp),
    ) {
        StrokedText(text, textStyle, Color(style.color), Color.Black, style.stroke.dp)
    }
}

@Composable
private fun StrokedText(
    text: String,
    textStyle: TextStyle,
    color: Color,
    outline: Color,
    outlineWidth: Dp,
) {
    if (outlineWidth > 0.dp) {
        // 描边以字形边缘为中线，一半被文字盖住，所以画两倍宽
        val width = with(LocalDensity.current) { outlineWidth.toPx() * 2 }
        Text(
            text = text,
            style = textStyle.copy(drawStyle = Stroke(width = width, join = StrokeJoin.Round)),
            color = outline,
        )
    }
    Text(text = text, style = textStyle, color = color)
}

/** ASS 字幕。尺寸和位置都是相对画面的比例，先按视频比例算出画面在哪。 */
@Composable
private fun FileStyledSubtitles(items: List<SubtitleItem>, fallbackSize: TextUnit) {
    val videoInfo = LocalVideoPlayerVideoInfoData.current
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val ratio = (videoInfo.width / videoInfo.height.toFloat())
            .takeIf { it > 0f && it.isFinite() } ?: (16f / 9f)
        val pictureWidth = minOf(maxWidth, maxHeight * ratio)
        val pictureHeight = pictureWidth / ratio
        Box(Modifier.size(pictureWidth, pictureHeight)) {
            items.forEach { item ->
                val itemStyle = item.style ?: return@forEach
                val size = itemStyle.fontSize?.let { with(density) { (pictureHeight * it).toSp() } } ?: fallbackSize
                Box(Modifier.placeStyled(itemStyle)) {
                    StrokedText(
                        text = item.content,
                        textStyle = TextStyle(
                            fontSize = size,
                            lineHeight = size * 1.2f,
                            fontWeight = if (itemStyle.bold) FontWeight.Bold else FontWeight.Normal,
                            fontStyle = if (itemStyle.italic) FontStyle.Italic else FontStyle.Normal,
                            textDecoration = if (itemStyle.underline) TextDecoration.Underline else null,
                            textAlign = when ((itemStyle.alignment - 1) % 3) {
                                0 -> TextAlign.Start
                                1 -> TextAlign.Center
                                else -> TextAlign.End
                            },
                        ),
                        color = itemStyle.color?.let { Color(it) } ?: Color.White,
                        outline = itemStyle.outlineColor?.let { Color(it) } ?: Color.Black,
                        outlineWidth = pictureHeight * itemStyle.outlineWidth,
                    )
                }
            }
        }
    }
}

/** 按 ASS 的规则摆放：有 `\pos` 用锚点，没有就按对齐方式和边距。 */
private fun Modifier.placeStyled(style: SubtitleItemStyle): Modifier = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val column = (style.alignment - 1).coerceIn(0, 8) % 3
    val row = (style.alignment - 1).coerceIn(0, 8) / 3
    val anchorX = style.posX?.let { it * width } ?: when (column) {
        0 -> style.marginLeft * width
        1 -> width / 2f
        else -> width - style.marginRight * width
    }
    val anchorY = style.posY?.let { it * height } ?: when (row) {
        0 -> height - style.marginVertical * height
        1 -> height / 2f
        else -> style.marginVertical * height
    }
    val x = anchorX - placeable.width * column / 2f
    val y = when (row) {
        0 -> anchorY - placeable.height
        1 -> anchorY - placeable.height / 2f
        else -> anchorY
    }
    layout(width, height) { placeable.place(x.toInt(), y.toInt()) }
}
