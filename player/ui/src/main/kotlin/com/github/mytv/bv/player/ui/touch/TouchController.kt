@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui.touch

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.player.entity.LocalVideoPlayerConfigData
import com.github.mytv.bv.player.entity.LocalVideoPlayerHistoryData
import com.github.mytv.bv.player.entity.LocalVideoPlayerPaymentData
import com.github.mytv.bv.player.entity.LocalVideoPlayerSeekData
import com.github.mytv.bv.player.entity.LocalVideoPlayerStateData
import com.github.mytv.bv.player.entity.LocalVideoPlayerVideoInfoData
import com.github.mytv.bv.player.entity.LocalVideoPlayerVideoShotData
import com.github.mytv.bv.player.entity.VideoListItemData
import com.github.mytv.bv.player.ui.BottomSubtitle
import com.github.mytv.bv.player.ui.BufferingTip
import com.github.mytv.bv.player.ui.KeyedSideEffect
import com.github.mytv.bv.player.ui.PaidRequireTip
import com.github.mytv.bv.player.ui.PlayErrorTip
import com.github.mytv.bv.player.ui.PlayerController
import com.github.mytv.bv.player.ui.PlayerDebugInfoText
import com.github.mytv.bv.player.ui.PreviewTip
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.WatchingCountBadge
import com.github.mytv.bv.player.ui.design.BottomProgressBar
import com.github.mytv.bv.player.ui.formatSpeed
import com.github.mytv.bv.player.ui.nextAfter
import com.github.mytv.bv.player.ui.rememberPartLabel
import com.github.mytv.bv.util.formatHourMinSec
import com.github.mytv.bv.util.rememberBvHapticAction
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val TAG = "TouchController"

/** 控制层无操作后自动淡出的时间（第 9.4 节：3 秒）。 */
private const val AutoHideMillis = 3000L

/** 调试信息上边距：顶栏从 top 12dp 起、高约 28dp，浮层放在其下方。 */
private val DebugInfoTop = 56.dp

/**
 * 触摸端控制层：由旧 player/mobile 的 BvPlayerController 改写。
 * - 手势沿用旧版：单击显示/隐藏；双击暂停；长按 2 倍速；横滑快进；左半竖滑亮度、右半竖滑音量；
 * - 控制层单击出现，播放中 3 秒无操作淡出（defaultEffectsSpec）；
 * - 菜单一律从右侧滑出侧边面板；
 * - 补齐字幕（BottomSubtitle + 字幕面板）、画面比例、弹幕蒙版。
 */
@Composable
internal fun TouchController(
    modifier: Modifier,
    controller: PlayerController,
    isTablet: Boolean,
    watchingCountText: String = "",
    isFullScreen: Boolean,
    onEnterFullScreen: () -> Unit,
    onExitFullScreen: () -> Unit,
    onEmbeddedMore: (() -> Unit)?,
    onShare: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onSubmitSponsorSegment: ((positionMs: Long, durationMs: Long) -> Unit)? = null,
    /** 「画中画」入口；为 null 时不显示 */
    onEnterPictureInPicture: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
    zoomState: VideoZoomState? = null,
) {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val seekData = LocalVideoPlayerSeekData.current
    val stateData = LocalVideoPlayerStateData.current
    val configData = LocalVideoPlayerConfigData.current
    val videoInfoData = LocalVideoPlayerVideoInfoData.current
    val videoShotData = LocalVideoPlayerVideoShotData.current
    val historyData = LocalVideoPlayerHistoryData.current
    val paymentData = LocalVideoPlayerPaymentData.current
    val menuState = controller.menuState

    var showControls by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf(TouchPanel.None) }
    var lastPanel by remember { mutableStateOf(TouchPanel.None) }
    var progressDragFraction by remember { mutableStateOf<Float?>(null) }

    var is2xPlaying by remember { mutableStateOf(false) }
    var isMovingSeek by remember { mutableStateOf(false) }
    var moveStartTime by remember { mutableLongStateOf(0L) }
    var moveMs by remember { mutableLongStateOf(0L) }

    var isMovingBrightness by remember { mutableStateOf(false) }
    var movedBrightness by remember { mutableStateOf(false) }
    var moveStartBrightness by remember { mutableFloatStateOf(0f) }
    var currentBrightnessProgress by remember { mutableFloatStateOf(0f) }

    var isMovingVolume by remember { mutableStateOf(false) }
    var moveStartVolume by remember { mutableIntStateOf(0) }
    var currentVolumeProgress by remember { mutableFloatStateOf(0f) }

    val poke: () -> Unit = { interactionTick++ }

    val openPanel: (TouchPanel) -> Unit = { target ->
        lastPanel = target
        panel = target
        poke()
    }
    val closePanel: () -> Unit = { panel = TouchPanel.None }

    val playPause: () -> Unit = {
        poke()
        if (stateData.isPlaying) controller.pause() else controller.play()
    }

    KeyedSideEffect(isFullScreen) {
        if (!isFullScreen) panel = TouchPanel.None
    }

    // 控制层：播放中 3 秒无操作淡出；拖动进度、打开面板时不淡出
    if (showControls && stateData.isPlaying && panel == TouchPanel.None && progressDragFraction == null) {
        LaunchedEffect(interactionTick) {
            delay(AutoHideMillis)
            showControls = false
        }
    }

    BackHandler(enabled = panel != TouchPanel.None) { closePanel() }

    // ------------------------------------------------------------- 手势回调（逻辑照搬旧版）

    val onTap: () -> Unit = rememberBvHapticAction {
        Log.i(TAG, "Screen tap")
        if (panel != TouchPanel.None) {
            closePanel()
            showControls = true
            poke()
        } else {
            if (!is2xPlaying) showControls = !showControls
            poke()
        }
    }

    val onLongPress: () -> Unit = rememberBvHapticAction(HapticFeedbackType.LongPress) {
        Log.i(TAG, "Screen long press")
        is2xPlaying = true
        showControls = false
        controller.setTemporarySpeed(2f)
    }

    val onLongPressEnd: (Float) -> Unit = {
        Log.i(TAG, "Screen long press end")
        is2xPlaying = false
        controller.setTemporarySpeed(null)
    }

    val onDoubleTap: () -> Unit = rememberBvHapticAction(
        feedbackType = if (stateData.isPlaying) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn,
    ) {
        Log.i(TAG, "Screen double tap, isPlaying: ${stateData.isPlaying}")
        if (stateData.isPlaying) controller.pause() else controller.play()
    }

    val onHorizontalDrag: (Float) -> Unit = { move ->
        if (!isMovingSeek) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            moveStartTime = seekData.position
        }
        isMovingSeek = true
        moveMs = move.toLong() * 50
    }

    val onMovingBrightness: (Float) -> Unit = { move ->
        val activity = context.findActivity()
        if (activity != null) {
            val window = activity.window
            val attr = window.attributes
            if (!isMovingBrightness) {
                // Settings.System.SCREEN_BRIGHTNESS [0, 255]
                // attr.screenBrightness [0, 1f]
                val oldBrightness = if (movedBrightness) attr.screenBrightness else {
                    Settings.System.getInt(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS
                    ) / 255f
                }
                moveStartBrightness = oldBrightness
                isMovingBrightness = true
                movedBrightness = true
            }
            val newBrightness = (moveStartBrightness - move / 600).coerceIn(0f, 1f)
            attr.screenBrightness = newBrightness
            window.attributes = attr
            currentBrightnessProgress = newBrightness
        }
    }

    val onMovingVolume: (Float) -> Unit = { move ->
        val audioManager = context.getSystemService(AudioManager::class.java)
        if (audioManager != null) {
            val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (!isMovingVolume) {
                moveStartVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                isMovingVolume = true
            }
            val step = maxVolume.toFloat() / 600f
            val newVolume = ((moveStartVolume - move * step).roundToInt()).coerceIn(0, maxVolume)
            currentVolumeProgress = newVolume / maxVolume.toFloat()
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVolume, 0)
        }
    }

    val nextItem: VideoListItemData? = remember(configData.availableVideoList, configData.currentVideoCid) {
        configData.availableVideoList.nextAfter(configData.currentVideoCid)
    }
    val partLabel = rememberPartLabel()
    val title = if (partLabel != null && videoInfoData.title.isNotBlank()) {
        stringResource(R.string.player_ui_title_join, partLabel, videoInfoData.title)
    } else {
        videoInfoData.title
    }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            content()

            // 底部细进度条：全屏播放中常驻，拖动进度条时让位
            if (isFullScreen && configData.showProgressBar && stateData.isPlaying &&
                progressDragFraction == null
            ) {
                BottomProgressBar(modifier = Modifier.align(Alignment.BottomCenter))
            }

            if (configData.showDebugInfo) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 8.dp, top = DebugInfoTop)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.3f))
                ) {
                    PlayerDebugInfoText(modifier = Modifier.padding(8.dp))
                }
            }

            BottomSubtitle()

            // 常驻「N人正在看」：控制层淡出后也留着，续播提示出现时先让位
            if (watchingCountText.isNotBlank() && !stateData.showBackToHistory) {
                WatchingCountBadge(
                    text = watchingCountText,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp, bottom = if (showControls) 88.dp else 16.dp),
                )
            }

            // 手势层
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .detectPlayerGestures(
                        enableSafetyArea = isFullScreen,
                        currentSpeed = configData.currentVideoSpeed,
                        onTap = onTap,
                        onLongPress = onLongPress,
                        onLongPressEnd = onLongPressEnd,
                        onDoubleTap = onDoubleTap,
                        onVolumeDrag = onMovingVolume,
                        onBrightnessDrag = onMovingBrightness,
                        onSeekDrag = onHorizontalDrag,
                        onDragEnd = { volumeMove, brightnessMove, seekMove ->
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureEnd)
                            if (volumeMove != 0f) {
                                isMovingVolume = false
                            } else if (brightnessMove != 0f) {
                                isMovingBrightness = false
                            } else {
                                isMovingSeek = false
                                val seekMoveMs = seekMove.toLong() * 50
                                controller.seekTo((moveStartTime + seekMoveMs).coerceAtLeast(0L))
                                Log.i(TAG, "Seek move $seekMoveMs")
                            }
                        },
                        zoomState = zoomState,
                    )
            )

            if (stateData.isBuffering && !stateData.isError) {
                BufferingTip(modifier = Modifier.align(Alignment.Center))
            }
            if (stateData.isError) {
                PlayErrorTip(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
                    exception = stateData.exception,
                )
            }
            // 试看可播时短暂提示；完全不可播（needPay 且无流）才显示购买提示
            if (paymentData.isPreviewPlayback) {
                PreviewTip(
                    show = paymentData.showPreviewTip,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (paymentData.needPay) {
                PaidRequireTip(
                    modifier = Modifier.align(Alignment.Center),
                    epid = paymentData.epid,
                )
            }

            SeekMoveTip(
                show = isMovingSeek,
                startTime = moveStartTime,
                move = moveMs,
                totalTime = seekData.duration
            )
            BrightnessTip(show = isMovingBrightness, progress = currentBrightnessProgress)
            VolumeTip(show = isMovingVolume, progress = currentVolumeProgress)
            QuickDoubleSpeedPlaybackTip(show = is2xPlaying)

            if (stateData.showBackToHistory && isFullScreen) {
                ResumeTip(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(bottom = if (showControls) 96.dp else 32.dp),
                    time = historyData.lastPlayed.toLong().formatHourMinSec(),
                    onClick = controller.playFromStart,
                )
            }

            AnimatedVisibility(
                visible = showControls || panel != TouchPanel.None,
                enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()),
            ) {
                if (isFullScreen) {
                    FullscreenControls(
                        isTablet = isTablet,
                        panelOpen = panel != TouchPanel.None,
                        title = title,
                        isPlaying = stateData.isPlaying,
                        position = seekData.position,
                        duration = seekData.duration,
                        danmakuEnabled = menuState.danmakuEnabled,
                        showEpisodes = configData.availableVideoList.size > 1,
                        hasNext = nextItem != null,
                        speedText = formatSpeed(context, menuState.speed),
                        resolutionText = menuState.resolution.getDisplayName(context),
                        videoShot = videoShotData.videoShot,
                        dragFraction = progressDragFraction,
                        onDragFractionChange = {
                            progressDragFraction = it
                            poke()
                        },
                        onBack = onExitFullScreen,
                        onOpenSubtitle = { openPanel(TouchPanel.Subtitle) },
                        onToggleDanmaku = {
                            poke()
                            menuState.setDanmakuEnabled(!menuState.danmakuEnabled)
                        },
                        onOpenMore = { openPanel(TouchPanel.More) },
                        onPlayPause = playPause,
                        onNext = { nextItem?.let { controller.playNewVideo(it) } },
                        onOpenEpisodes = { openPanel(TouchPanel.Episodes) },
                        onOpenSpeed = { openPanel(TouchPanel.Speed) },
                        onOpenQuality = { openPanel(TouchPanel.Quality) },
                        onExitFullScreen = onExitFullScreen,
                        onSeek = { position ->
                            poke()
                            controller.seekTo(position)
                        },
                    )
                } else {
                    EmbeddedControls(
                        isTablet = isTablet,
                        isPlaying = stateData.isPlaying,
                        position = seekData.position,
                        duration = seekData.duration,
                        onBack = controller.exit,
                        onMore = onEmbeddedMore,
                        onPlayPause = playPause,
                        onEnterFullScreen = onEnterFullScreen,
                        onSeek = { position ->
                            poke()
                            controller.seekTo(position)
                        },
                        onDragFractionChange = {
                            progressDragFraction = it
                            poke()
                        },
                        dragFraction = progressDragFraction,
                    )
                }
            }

            AnimatedVisibility(
                modifier = Modifier.align(Alignment.CenterEnd),
                visible = panel != TouchPanel.None && isFullScreen,
                enter = slideInHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()) { it } +
                        fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                exit = slideOutHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()) { it } +
                        fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()),
            ) {
                TouchSidePanel(
                    panel = lastPanel,
                    menuState = menuState,
                    onPlayNewVideo = controller.playNewVideo,
                    onShare = onShare,
                    onDownload = onDownload,
                    onSubmitSponsorSegment = onSubmitSponsorSegment?.let { submit ->
                        {
                            submit(seekData.position, seekData.duration)
                        }
                    },
                    onEnterPictureInPicture = onEnterPictureInPicture,
                    // 分享 / 下载会拉起系统界面：先收面板，别让它盖在选择器或下载弹窗上
                    onLeavePanel = { closePanel(); poke() },
                )
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
