package com.github.mytv.bv.player.danmaku

import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.github.mytv.bv.player.danmaku.model.Danmaku
import org.json.JSONArray
import kotlin.math.min

/**
 * 高级（定位）弹幕，mode 7。正文是一个数组：
 * `[起点x, 起点y, "起始透明度-结束透明度", 时长秒, 文字, z 旋转, y 旋转, 终点x, 终点y, 移动毫秒, 延迟毫秒, 描边, 字体, 线性]`，
 * 后半段可以缺省。坐标小于 1 且带小数点时是画面比例，否则是 [BASE_WIDTH] × [BASE_HEIGHT] 画布上的像素。
 */
internal class AdvancedDanmaku private constructor(
    val positionMs: Int,
    val durationMs: Int,
    private val lines: List<String>,
    private val textSize: Float,
    private val color: Int,
    private val fromX: Float,
    private val fromY: Float,
    private val toX: Float,
    private val toY: Float,
    private val fromAlpha: Float,
    private val toAlpha: Float,
    private val rotateZ: Float,
    private val rotateY: Float,
    private val moveMs: Int,
    private val delayMs: Int,
    private val stroke: Boolean,
) {
    fun draw(canvas: Canvas, painter: Painter, width: Int, height: Int, nowMs: Double, opacity: Float) {
        val elapsed = nowMs - positionMs
        if (elapsed < 0 || elapsed > durationMs) return
        val life = (elapsed / durationMs).toFloat().coerceIn(0f, 1f)
        val move = if (moveMs <= 0) 1f else ((elapsed - delayMs) / moveMs).toFloat().coerceIn(0f, 1f)
        val x = (fromX + (toX - fromX) * move) * width
        val y = (fromY + (toY - fromY) * move) * height
        val alpha = ((fromAlpha + (toAlpha - fromAlpha) * life) * opacity * 255f).toInt().coerceIn(0, 255)
        if (alpha == 0) return
        // 字号按画面高度换算，和坐标用同一块画布
        val size = (textSize * min(width / BASE_WIDTH, height / BASE_HEIGHT)).coerceAtLeast(1f)
        canvas.save()
        canvas.translate(x, y)
        if (rotateY != 0f) {
            painter.camera.save()
            painter.camera.rotateY(-rotateY)
            painter.camera.getMatrix(painter.matrix)
            painter.camera.restore()
            canvas.concat(painter.matrix)
        }
        if (rotateZ != 0f) canvas.rotate(rotateZ)
        painter.fill.textSize = size
        painter.stroke.textSize = size
        painter.stroke.strokeWidth = size * .08f
        val lineHeight = size * 1.15f
        lines.forEachIndexed { index, line ->
            val baseline = -painter.fill.ascent() + lineHeight * index
            if (stroke) {
                painter.stroke.color = 0
                painter.stroke.alpha = alpha
                canvas.drawText(line, 0f, baseline, painter.stroke)
            }
            painter.fill.color = color
            painter.fill.alpha = alpha
            canvas.drawText(line, 0f, baseline, painter.fill)
        }
        canvas.restore()
    }

    /** 主线程复用的画笔 */
    class Painter {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        val camera = Camera()
        val matrix = Matrix()
    }

    companion object {
        private const val BASE_WIDTH = 1920f
        private const val BASE_HEIGHT = 1080f
        private const val MAX_DURATION_MS = 60_000

        /** 正文不是合法的定位数组时返回 null，这一条不显示 */
        fun parse(danmaku: Danmaku): AdvancedDanmaku? = runCatching {
            val data = JSONArray(danmaku.text)
            fun number(index: Int, default: Float = 0f): Float =
                data.opt(index)?.toString()?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() } ?: default

            fun coordinate(index: Int, base: Float, default: Float): Float {
                val raw = data.opt(index)?.toString()?.trim()
                val value = raw?.toFloatOrNull()?.takeIf { it.isFinite() } ?: return default
                return if ('.' in raw && value in -1f..1f) value else value / base
            }

            val text = data.optString(4).replace("/n", "\n").replace("\\n", "\n")
            if (text.isBlank()) return@runCatching null
            val alpha = data.optString(2).split('-')
            val fromX = coordinate(0, BASE_WIDTH, 0f)
            val fromY = coordinate(1, BASE_HEIGHT, 0f)
            val fromAlpha = alpha.getOrNull(0)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
            val duration = (number(3, 4f) * 1000f).toInt().coerceIn(1, MAX_DURATION_MS)
            AdvancedDanmaku(
                positionMs = danmaku.positionMs,
                durationMs = duration,
                lines = text.split('\n'),
                textSize = danmaku.textSize.coerceIn(1, 200) * 2f,
                color = danmaku.color or (0xFF shl 24),
                fromX = fromX,
                fromY = fromY,
                toX = coordinate(7, BASE_WIDTH, fromX),
                toY = coordinate(8, BASE_HEIGHT, fromY),
                fromAlpha = fromAlpha,
                toAlpha = alpha.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: fromAlpha,
                rotateZ = number(5),
                rotateY = number(6),
                moveMs = number(9).toInt().coerceIn(0, MAX_DURATION_MS),
                delayMs = number(10).toInt().coerceIn(0, MAX_DURATION_MS),
                stroke = data.opt(11)?.toString().let { it == "true" || it == "1" },
            )
        }.getOrNull()
    }
}
