@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.player.entity.PgcClipTip
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.design.PlayerType
import com.github.mytv.bv.player.ui.formatSpeed

/** 暂停中且控制层隐藏时，右下角的暂停图标（照搬旧电视版 PauseIcon）。 */
@Composable
internal fun PauseIcon(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.5f))
    ) {
        Icon(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .size(50.dp),
            painter = painterResource(R.drawable.ic_pause_24),
            contentDescription = null,
            tint = Color.White
        )
    }
}

/** 长按确认键加速播放中的提示（底部居中）。 */
@Composable
internal fun TvLongPressSpeedTip(
    speed: Float,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.3f))
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Text(
            text = stringResource(R.string.player_ui_long_press_speed_tip, formatSpeed(context, speed)),
            style = PlayerType.Body,
            color = Color.White.copy(alpha = 0.8f),
        )
    }
}

/** 「已从 xx 续播，按确认键从头播放」（旧电视版 SkipTips / BackToHistoryTip 改写）。 */
@Composable
internal fun TvResumeTip(
    show: Boolean,
    time: String,
    modifier: Modifier = Modifier,
) = TvSideTip(show, stringResource(R.string.player_ui_resume_tip_tv, time), modifier)

/** 片头片尾的提示。[tip] 为空时收起 */
@Composable
internal fun TvClipTip(tip: PgcClipTip?, modifier: Modifier = Modifier) {
    // 收起时文字还要留着，等动画走完
    var last by remember { mutableStateOf(tip) }
    if (tip != null) last = tip
    val shown = last ?: return
    TvSideTip(
        show = tip != null,
        text = stringResource(
            when {
                !shown.canSkip && shown.isIntro -> R.string.player_ui_clip_in_intro
                !shown.canSkip -> R.string.player_ui_clip_in_outro
                shown.isIntro -> R.string.player_ui_clip_skip_intro_tv
                else -> R.string.player_ui_clip_skip_outro_tv
            }
        ),
        modifier = modifier,
    )
}

@Composable
private fun TvSideTip(show: Boolean, text: String, modifier: Modifier) {
    AnimatedVisibility(
        modifier = modifier,
        visible = show,
        enter = slideInHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()) { -it } +
                fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
        exit = slideOutHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()) { -it } +
                fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()),
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(
                text = text,
                style = PlayerType.BodyBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
