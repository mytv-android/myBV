package com.github.mytv.bv.ui.designsystem.component

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import coil.size.pxOrElse
import coil.transform.Transformation
import kotlin.math.roundToInt

/**
 * 原型 `.m-backdrop`（电视全幅背景）：右上角，宽 74%、高 76%。
 * 叠横向（surface → surface α0.7 @30% → 透明 @62%）与纵向（底部 2% surface → 48% 透明）两层渐变。
 * 渐变以不透明的 surface 收尾，只能放在纯 surface 底上（首页、影视）：
 * 压在氛围光上时，封面框的左缘和底缘会从氛围光突变成一块纯 surface，详情页用 [TvDetailBackdrop]。
 *
 * @param scrolled 会滚动的页面传入「内容滚走没有」。封面固定不动，滚上来的文字会压到没有渐变的
 * 那半边，碰到浅色封面就看不清，所以滚动后把封面压到只剩一点影子；没滚动时也先压一层。
 * 不滚动的页面传 null
 */
@Composable
fun TvBackdrop(cover: String?, modifier: Modifier = Modifier, scrolled: Boolean? = null) {
    val surface = MaterialTheme.colorScheme.surface
    val dim by animateFloatAsState(
        when (scrolled) {
            null -> 0f
            false -> 0.35f
            true -> 0.9f
        },
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "tvBackdropDim",
    )
    val horizontal = remember(surface) {
        Brush.horizontalGradient(
            0f to surface,
            0.3f to surface.copy(alpha = 0.7f),
            0.62f to Color.Transparent,
        )
    }
    val vertical = remember(surface) {
        Brush.verticalGradient(
            0.52f to Color.Transparent,
            0.98f to surface,
        )
    }
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.74f)
                .fillMaxHeight(0.76f)
        ) {
            Crossfade(
                targetState = cover,
                animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
                label = "tvBackdrop",
            ) { url ->
                if (!url.isNullOrEmpty()) {
                    AsyncImage(
                        model = url,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            // 两层渐变在同一个显示列表里绘制，少一个全屏 RenderNode
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawRect(horizontal)
                        drawRect(vertical)
                        if (dim > 0f) drawRect(surface, alpha = dim)
                    }
            )
        }
    }
}

/** 直接压在封面上的小字用：封面上常有大字，淡出之后仍会和小字搅在一起，加一圈暗影分开。 */
internal val CoverTextShadow = Shadow(color = Color.Black.copy(alpha = 0.8f), offset = Offset(0f, 1f), blurRadius = 10f)

/**
 * 详情页蒙版的节点：(位置, 不透明度)。横向、纵向各一条，相乘后就是封面的不透明度。
 * 只有 alpha、不随主题变，所以做成常量。
 *
 * 横向：屏幕左缘 15%，到信息栏右缘（48 + 520dp，约 59%）才升到 25%，之后放开，75% 处完全显现。
 * 纵向：42% 高度内完全显现，往下渐隐到 82% 处的 30% 并保持到屏幕底，封面看得出一直延伸到底。
 * 文字底下最不利的两点（信息栏右缘、屏幕底部）的节点单独起了名字，算压暗时要用。
 */
private const val DetailTextCover = 0.25f
private const val DetailBottomCover = 0.3f
private const val DetailTextRightEdge = 0.59f
private const val DetailCoverFullAt = 0.75f
private const val DetailCoverFullUntil = 0.42f
private const val DetailBottomFadeEnd = 0.82f
private val DetailHorizontalFade = listOf(0f to 0.15f, DetailTextRightEdge to DetailTextCover, DetailCoverFullAt to 1f)
private val DetailVerticalFade = listOf(DetailCoverFullUntil to 1f, DetailBottomFadeEnd to DetailBottomCover)

/**
 * 压暗的目标：文字底下的相对亮度不超过 [DetailTextLight]（白字在上面对比度约 5:1）。
 * 最多压掉 [DetailMaxScrim]，再亮的封面也给氛围光留两成。
 * 氛围光是模糊后的封面叠在近黑的 surface 上，亮度大约是整张封面的 [AmbientAlpha] 倍。
 */
private const val DetailTextLight = 0.11f
private const val DetailMaxScrim = 0.8f
private const val AmbientAlpha = 0.55f

/**
 * 电视详情页的全屏背景：封面铺满整个父容器，左侧与底部经蒙版渐隐，露出下面的 [Ambient]。
 *
 * 和 [TvBackdrop] 的区别是渐隐靠降低封面自身的不透明度，而不是叠一层不透明的 surface：
 * 封面与氛围光是平滑过渡的，四边都没有硬边，也不会在 70% 高度处「短一截」。必须叠在 [Ambient] 上面用。
 *
 * 封面越亮，淡出的部分叠上氛围光就越亮，白字会看不清。所以蒙版之外还按封面的亮度，
 * 在信息栏和底部各压一层黑色渐变，深色封面不压。
 *
 * 蒙版和压暗都由 [DetailFadeTransformation] 在解码时写进位图，绘制时就是一张普通位图，
 * 不必每帧为它开全屏离屏图层。
 */
@Composable
fun TvDetailBackdrop(cover: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Box(modifier.fillMaxSize()) {
        Crossfade(
            targetState = cover,
            animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
            label = "tvDetailBackdrop",
        ) { url ->
            if (!url.isNullOrEmpty()) {
                val request = remember(url, context) {
                    ImageRequest.Builder(context)
                        .data(url)
                        // 蒙版在软件位图上烘焙，封面原图也直接解码成软件位图
                        .allowHardware(false)
                        .transformations(DetailFadeTransformation)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/** 把节点铺成一条从 (x0, y0) 到 (x1, y1) 的渐变，两端之外各保持端点的不透明度。 */
private fun List<Pair<Float, Float>>.toShader(x0: Float, y0: Float, x1: Float, y1: Float): Shader =
    LinearGradient(
        x0, y0, x1, y1,
        // 只有 alpha 有意义（乘法见下面的 DST_IN），RGB 取 0
        map { (_, alpha) -> (alpha * 255).roundToInt() shl 24 }.toIntArray(),
        map { (at, _) -> at }.toFloatArray(),
        Shader.TileMode.CLAMP,
    )

/**
 * 把蒙版烘进封面位图的 alpha：先按 [ContentScale.Crop] 把封面铺满目标尺寸，
 * 再用 DST_IN 依次乘上横向、纵向两条渐变，最后按需叠上压暗用的黑色渐变。只在解码后做一次。
 */
private object DetailFadeTransformation : Transformation {
    override val cacheKey = "DetailFade"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val width = size.width.pxOrElse { input.width }
        val height = size.height.pxOrElse { input.height }
        val output = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        output.applyCanvas {
            // 同 ContentScale.Crop：等比放大到盖满后居中，多出的部分落在画布外
            val scale = maxOf(width.toFloat() / input.width, height.toFloat() / input.height)
            val drawWidth = input.width * scale
            val drawHeight = input.height * scale
            drawBitmap(
                input,
                null,
                RectF(
                    (width - drawWidth) / 2f,
                    (height - drawHeight) / 2f,
                    (width + drawWidth) / 2f,
                    (height + drawHeight) / 2f,
                ),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )

            // DST_IN 只保留源的不透明度，蒙版的颜色无关
            val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
            drawRect(
                0f, 0f, width.toFloat(), height.toFloat(),
                mask.apply { shader = DetailHorizontalFade.toShader(0f, 0f, width.toFloat(), 0f) },
            )
            drawRect(
                0f, 0f, width.toFloat(), height.toFloat(),
                mask.apply { shader = DetailVerticalFade.toShader(0f, 0f, 0f, height.toFloat()) },
            )

            // 估一下文字底下「淡出的封面 + 氛围光」有多亮，超出的部分压回去
            val (textLight, bottomLight, wholeLight) = output.sampleLight()
            val ambientLight = AmbientAlpha * wholeLight
            val textScrim = scrimFor(DetailTextCover, textLight, ambientLight)
            val bottomScrim = scrimFor(DetailBottomCover, bottomLight, ambientLight)
            val scrim = Paint()
            if (textScrim > 0f) {
                // 盖住整块信息栏，到封面完全显现处收成 0
                drawRect(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    scrim.apply {
                        shader = listOf(0f to textScrim, DetailTextRightEdge to textScrim, DetailCoverFullAt to 0f)
                            .toShader(0f, 0f, width.toFloat(), 0f)
                    },
                )
            }
            if (bottomScrim > 0f) {
                drawRect(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    scrim.apply {
                        shader = listOf(DetailCoverFullUntil to 0f, DetailBottomFadeEnd to bottomScrim)
                            .toShader(0f, 0f, 0f, height.toFloat())
                    },
                )
            }
        }
        return output
    }
}

/** ARGB 像素的相对亮度，伽马按 2 近似。 */
private fun Int.light(): Float {
    val r = (this shr 16 and 0xFF) / 255f
    val g = (this shr 8 and 0xFF) / 255f
    val b = (this and 0xFF) / 255f
    return 0.2126f * r * r + 0.7152f * g * g + 0.0722f * b * b
}

/**
 * 按 48×27 的网格各取一个像素，算三块区域的平均相对亮度：信息栏底下（左上 30×19 格）、
 * 底部卡片行底下（下面 11 行）、整张。
 */
private fun Bitmap.sampleLight(): Triple<Float, Float, Float> {
    var text = 0f
    var bottom = 0f
    var whole = 0f
    var textPixels = 0
    var bottomPixels = 0
    for (row in 0 until 27) {
        val y = height * (2 * row + 1) / 54
        for (column in 0 until 48) {
            val sample = getPixel(width * (2 * column + 1) / 96, y).light()
            whole += sample
            if (column < 30 && row < 19) {
                text += sample
                textPixels++
            }
            if (row >= 17) {
                bottom += sample
                bottomPixels++
            }
        }
    }
    return Triple(text / textPixels, bottom / bottomPixels, whole / (48 * 27))
}

/**
 * 文字底下压着 [coverShare] 的封面，其余是亮度为 [ambientLight] 的氛围光。
 * 要整块压暗多少才落到 [DetailTextLight] 以内；本来就够暗就不压。
 */
private fun scrimFor(coverShare: Float, coverLight: Float, ambientLight: Float): Float {
    val background = coverShare * coverLight + (1f - coverShare) * ambientLight
    if (background <= DetailTextLight) return 0f
    return (1f - DetailTextLight / background).coerceAtMost(DetailMaxScrim)
}
