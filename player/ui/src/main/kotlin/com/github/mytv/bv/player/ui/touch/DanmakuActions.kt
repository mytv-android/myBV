@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.touch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.player.danmaku.DanmakuHold
import com.github.mytv.bv.player.danmaku.model.Danmaku
import com.github.mytv.bv.player.ui.DanmakuLikes
import com.github.mytv.bv.player.ui.PlayerExtraActions
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.design.PlayerButton
import com.github.mytv.bv.player.ui.design.PlayerButtonStyle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 一条弹幕能做的事：点赞、复制，别人的可以屏蔽和举报，自己的可以撤回。 */
@Composable
internal fun DanmakuActionButtons(
    danmaku: Danmaku,
    likes: DanmakuLikes,
    actions: PlayerExtraActions,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val info = likes[danmaku]
    LaunchedEffect(danmaku.dmid) { likes.load(listOf(danmaku)) }
    if (danmaku.dmid > 0) {
        PlayerButton(
            text = info?.count?.takeIf { it > 0 }?.toString() ?: stringResource(R.string.player_ui_danmaku_like),
            icon = painterResource(
                if (info?.liked == true) R.drawable.ic_thumb_up_24 else R.drawable.ic_thumb_up_outlined_24
            ),
            style = if (info?.liked == true) PlayerButtonStyle.Filled else PlayerButtonStyle.Tonal,
            onClick = {
                if (!actions.isLoggedIn) actions.openLogin() else scope.launch { likes.toggle(danmaku) }
            },
        )
    }
    PlayerButton(
        text = stringResource(R.string.player_ui_danmaku_copy),
        style = PlayerButtonStyle.Outlined,
        onClick = { actions.copyDanmaku(danmaku); onDone() },
    )
    if (danmaku.isSelf) {
        PlayerButton(
            text = stringResource(R.string.player_ui_danmaku_recall),
            icon = painterResource(R.drawable.ic_undo_24),
            style = PlayerButtonStyle.Outlined,
            onClick = { actions.openDanmakuRecall(danmaku); onDone() },
        )
    } else {
        PlayerButton(
            text = stringResource(R.string.player_ui_danmaku_block),
            icon = painterResource(R.drawable.ic_block_24),
            style = PlayerButtonStyle.Outlined,
            onClick = { actions.openDanmakuBlock(danmaku); onDone() },
        )
        PlayerButton(
            text = stringResource(R.string.player_ui_danmaku_report),
            icon = painterResource(R.drawable.ic_flag_24),
            style = PlayerButtonStyle.Outlined,
            onClick = {
                if (!actions.isLoggedIn) actions.openLogin() else actions.openDanmakuReport(danmaku)
                onDone()
            },
        )
    }
}

/** 点中的弹幕：套一个主色圈，正下方（放不下就上方）弹出操作条。 */
@Composable
internal fun HeldDanmakuBar(
    hold: DanmakuHold,
    likes: DanmakuLikes,
    actions: PlayerExtraActions,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val bounds = hold.bounds
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val padX = 10.dp.toPx()
                val padY = 3.dp.toPx()
                drawRoundRect(
                    color = primary,
                    topLeft = Offset(bounds.left - padX, bounds.top - padY),
                    size = Size(bounds.width() + padX * 2, bounds.height() + padY * 2),
                    cornerRadius = CornerRadius(bounds.height()),
                    style = Stroke(2.dp.toPx()),
                )
            },
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Row(
                modifier = Modifier
                    .layout { measurable, constraints ->
                        val bar = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        val margin = 12.dp.roundToPx()
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            val maxX = (constraints.maxWidth - bar.width - margin).coerceAtLeast(margin)
                            val x = (bounds.centerX() - bar.width / 2f).roundToInt().coerceIn(margin, maxX)
                            val below = (bounds.bottom + margin).roundToInt()
                            val y = if (below + bar.height <= constraints.maxHeight - margin) {
                                below
                            } else {
                                (bounds.top - margin - bar.height).roundToInt().coerceAtLeast(margin)
                            }
                            bar.place(x, y)
                        }
                    }
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DanmakuActionButtons(danmaku = hold.danmaku, likes = likes, actions = actions, onDone = onDone)
            }
        }
    }
}
