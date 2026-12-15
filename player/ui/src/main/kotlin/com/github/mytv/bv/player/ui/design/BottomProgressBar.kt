package com.github.mytv.bv.player.ui.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.player.entity.LocalVideoPlayerSeekData

private val BottomProgressTrackColor = Color.White.copy(alpha = 0.28f)
private val BottomProgressColor = Color.White

/**
 * 屏幕底部细进度条（设置「播放时显示进度条」）：
 * 2dp 高、铺满屏幕宽度，按播放比例填充白色；不随控制栏淡出，不参与焦点与手势。
 * 进度只在绘制阶段读取，更新时重绘不重组。
 */
@Composable
internal fun BottomProgressBar(modifier: Modifier = Modifier) {
    val seekData = LocalVideoPlayerSeekData.current
    if (seekData.duration <= 0L) return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp)
            .drawBehind {
                val duration = seekData.duration
                val fraction = if (duration > 0L) {
                    seekData.position.coerceIn(0L, duration).toFloat() / duration
                } else {
                    0f
                }
                drawRect(color = BottomProgressTrackColor, size = size)
                if (fraction > 0f) {
                    drawRect(color = BottomProgressColor, size = Size(size.width * fraction, size.height))
                }
            }
    )
}
