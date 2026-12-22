@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.touch

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.bv.util.rememberBvHapticAction
import com.github.mytv.bv.player.entity.PgcClipTip
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.SeekPreviewImage
import com.github.mytv.bv.player.ui.design.PlayerType
import com.github.mytv.bv.player.ui.formatSpeed
import com.github.mytv.bv.util.formatHourMinSec
import dev.aaa1115910.biliapi.entity.video.VideoShot
import kotlinx.coroutines.delay
import kotlin.math.abs

// 触摸手势的提示，逻辑照搬旧 player/mobile controller/Tips.kt，样式改为圆角 16 的半透明黑底。

private val TouchTipShape = RoundedCornerShape(16.dp)
private val TouchTipColor = Color.Black.copy(alpha = 0.6f)

@Composable
private fun CenterTip(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .clip(TouchTipShape)
                .background(TouchTipColor)
        ) {
            content()
        }
    }
}

/**
 * 横滑进退：目标位置的画面、时间和差多少；顶部是取消区。
 *
 * @param cancelling 手指已经在取消区里，松手不跳
 */
@Composable
internal fun SeekMoveTip(
    show: Boolean,
    target: Long,
    deltaMs: Long,
    cancelling: Boolean,
    showCancelArea: Boolean,
    videoShot: VideoShot?,
    modifier: Modifier = Modifier,
) {
    if (!show) return
    Box(modifier = modifier.fillMaxSize()) {
        if (showCancelArea) {
            Text(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 14.dp)
                    .clip(CircleShape)
                    .background(
                        if (cancelling) MaterialTheme.colorScheme.primaryContainer
                        else Color.Black.copy(alpha = 0.45f)
                    )
                    .border(1.5.dp, Color.White.copy(alpha = if (cancelling) 0f else 0.6f), CircleShape)
                    .padding(horizontal = 20.dp, vertical = 9.dp),
                text = stringResource(
                    if (cancelling) R.string.player_ui_seek_cancel_ready else R.string.player_ui_seek_cancel_area
                ),
                style = PlayerType.Small,
                color = if (cancelling) MaterialTheme.colorScheme.onPrimaryContainer else Color.White,
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .alpha(if (cancelling) 0.4f else 1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (videoShot != null && showCancelArea) {
                SeekPreviewImage(
                    modifier = Modifier
                        .size(width = 214.dp, height = 120.dp)
                        .border(3.dp, MaterialTheme.colorScheme.primary, SeekImageShape)
                        .clip(SeekImageShape)
                        .background(Color.Black),
                    videoShot = videoShot,
                    position = target,
                )
            }
            Column(
                modifier = Modifier
                    .clip(TouchTipShape)
                    .background(TouchTipColor)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(text = target.formatHourMinSec(), style = SeekTimeStyle, color = Color.White)
                Text(
                    text = formatSeekDelta(LocalContext.current, deltaMs),
                    style = PlayerType.Label,
                    color = Color.White.copy(alpha = 0.85f),
                )
            }
        }
    }
}

private val SeekImageShape = RoundedCornerShape(20.dp)
private val SeekTimeStyle = TextStyle(
    fontSize = 26.sp,
    lineHeight = 32.sp,
    fontWeight = FontWeight.ExtraBold,
    fontFeatureSettings = PlayerType.TabularNum,
)

/** 「+1 分 49 秒」 */
internal fun formatSeekDelta(context: Context, deltaMs: Long): String {
    val seconds = abs(deltaMs) / 1000
    val sign = if (deltaMs < 0) "-" else "+"
    return if (seconds >= 60) {
        context.getString(R.string.player_ui_seek_delta_minutes, sign, seconds / 60, seconds % 60)
    } else {
        context.getString(R.string.player_ui_seek_delta_seconds, sign, seconds)
    }
}

/** 双击两侧进退：在按的那一侧显示累计的秒数。 */
@Composable
internal fun SideSeekTip(
    zone: TapZone?,
    deltaMs: Long,
    modifier: Modifier = Modifier,
) {
    if (zone == null || zone == TapZone.Center) return
    Box(modifier = modifier.fillMaxSize()) {
        Text(
            modifier = Modifier
                .align(if (zone == TapZone.Left) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 48.dp)
                .clip(TouchTipShape)
                .background(TouchTipColor)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            text = formatSeekDelta(LocalContext.current, deltaMs),
            style = PlayerType.BodyBold,
            color = Color.White,
        )
    }
}

/** 长按加速中 */
@Composable
internal fun LongPressSpeedTip(
    show: Boolean,
    speed: Float,
    modifier: Modifier = Modifier,
) {
    if (!show) return
    Box(modifier = modifier.fillMaxSize()) {
        Text(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp)
                .clip(TouchTipShape)
                .background(TouchTipColor)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            text = stringResource(
                R.string.player_ui_long_press_speed_tip,
                formatSpeed(LocalContext.current, speed),
            ),
            style = PlayerType.BodyBold,
            color = Color.White,
        )
    }
}

@Composable
private fun LevelTip(
    show: Boolean,
    progress: Float,
    icon: Painter,
    label: String,
    modifier: Modifier = Modifier,
) {
    val displayProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = label
    )
    var showTip by remember { mutableStateOf(false) }

    LaunchedEffect(show) {
        if (!show) {
            delay(500)
            showTip = false
        } else {
            showTip = true
        }
    }

    if (!showTip) return
    CenterTip(modifier) {
        Row(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(painter = icon, contentDescription = null, tint = Color.White)
            LinearProgressIndicator(
                modifier = Modifier.width(100.dp),
                progress = { displayProgress },
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.White.copy(alpha = 0.35f),
            )
        }
    }
}

@Composable
internal fun BrightnessTip(
    show: Boolean,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    LevelTip(
        modifier = modifier,
        show = show,
        progress = progress,
        icon = when {
            progress < 1 / 3f -> painterResource(R.drawable.ic_brightness_low_24)
            progress < 2 / 3f -> painterResource(R.drawable.ic_brightness_medium_24)
            else -> painterResource(R.drawable.ic_brightness_high_24)
        },
        label = "BrightnessTipProgress",
    )
}

@Composable
internal fun VolumeTip(
    show: Boolean,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    LevelTip(
        modifier = modifier,
        show = show,
        progress = progress,
        icon = when {
            progress == 0f -> painterResource(R.drawable.ic_volume_off_24)
            progress < 0.5f -> painterResource(R.drawable.ic_volume_down_24)
            else -> painterResource(R.drawable.ic_volume_up_24)
        },
        label = "VolumeTipProgress",
    )
}

/** 「已从 xx 续播，点击从头播放」：左下角的临时按钮，不点就继续接着播。 */
@Composable
internal fun ResumeTip(
    time: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = SideTip(stringResource(R.string.player_ui_resume_tip_touch, time), onClick, modifier)

/** 片头片尾的提示，能跳时点一下就跳过去 */
@Composable
internal fun ClipTip(tip: PgcClipTip, onSkip: () -> Unit, modifier: Modifier = Modifier) = SideTip(
    text = stringResource(
        when {
            !tip.canSkip && tip.isIntro -> R.string.player_ui_clip_in_intro
            !tip.canSkip -> R.string.player_ui_clip_in_outro
            tip.isIntro -> R.string.player_ui_clip_skip_intro
            else -> R.string.player_ui_clip_skip_outro
        }
    ),
    onClick = if (tip.canSkip) onSkip else null,
    modifier = modifier,
)

@Composable
private fun SideTip(text: String, onClick: (() -> Unit)?, modifier: Modifier) {
    val click = rememberBvHapticAction { onClick?.invoke() }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (onClick != null) Modifier.clickable(onClick = click) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(
            text = text,
            style = PlayerType.BodyBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
