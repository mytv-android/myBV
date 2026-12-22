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
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.player.danmaku.DanmakuHold
import com.github.mytv.bv.player.danmaku.DanmakuView
import com.github.mytv.bv.player.entity.LocalVideoPlayerConfigData
import com.github.mytv.bv.player.entity.LocalVideoPlayerHistoryData
import com.github.mytv.bv.player.entity.LocalVideoPlayerPaymentData
import com.github.mytv.bv.player.entity.LocalVideoPlayerSeekData
import com.github.mytv.bv.player.entity.LocalVideoPlayerStateData
import com.github.mytv.bv.player.entity.LocalVideoPlayerVideoInfoData
import com.github.mytv.bv.player.entity.LocalVideoPlayerVideoShotData
import com.github.mytv.bv.player.entity.VideoListItemData
import com.github.mytv.bv.player.ui.BufferingTip
import com.github.mytv.bv.player.ui.DanmakuComposer
import com.github.mytv.bv.player.ui.KeyedSideEffect
import com.github.mytv.bv.player.ui.PaidRequireTip
import com.github.mytv.bv.player.ui.PlayErrorTip
import com.github.mytv.bv.player.ui.PlayerController
import com.github.mytv.bv.player.ui.PlayerDebugInfoText
import com.github.mytv.bv.player.ui.PlayerExtraActions
import com.github.mytv.bv.player.ui.PlayerPanelPlacement
import com.github.mytv.bv.player.ui.PlayerPanelTab
import com.github.mytv.bv.player.ui.PreviewTip
import com.github.mytv.bv.player.ui.R
import com.github.mytv.bv.player.ui.SubtitleLayer
import com.github.mytv.bv.player.ui.WatchingCountBadge
import com.github.mytv.bv.player.ui.design.BottomProgressBar
import com.github.mytv.bv.player.ui.formatSpeed
import com.github.mytv.bv.player.ui.nextAfter
import com.github.mytv.bv.player.ui.rememberDanmakuComposerState
import com.github.mytv.bv.player.ui.rememberDanmakuLikes
import com.github.mytv.bv.player.ui.rememberPartLabel
import com.github.mytv.bv.player.ui.rememberSleepTimerText
import com.github.mytv.bv.util.formatHourMinSec
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** 控制层无操作后自动淡出的时间（第 9.4 节：3 秒）。 */
private const val AutoHideMillis = 3000L

/** 双击两侧进退之后，多久内再点算接着加 */
private const val SideSeekWindowMillis = 700L

/** 点住一条弹幕后，没有操作就放它走 */
private const val HoldMillis = 8000L

/** 竖滑这么多个画面高度，亮度或音量从最低到最高 */
private const val LevelTravel = 0.7f

/** 中间竖滑超过这么多个画面高度才进出全屏 */
private const val FullscreenSwipe = 0.12f

private const val DefaultScreenBrightness = 128

/** 调试信息上边距：顶栏从 top 12dp 起、高约 28dp，浮层放在其下方。 */
private val DebugInfoTop = 56.dp

/** 控制层出现时字幕抬到进度条上面 */
private val ControlsHeight = 84.dp

private val PanelShape = RoundedCornerShape(28.dp)
private val PhonePanelWidth = 320.dp
private val PhonePanelMargin = 12.dp
private val TabletPanelWidth = 380.dp
private val TabletPanelMargin = 20.dp

/**
 * 触摸端控制层。
 * - 手势见 [PlayerGestureHandler]，哪些打开由面板里的手势设置决定；
 * - 控制层单击出现，播放中 3 秒无操作淡出；锁定后只剩解锁按钮；
 * - 面板的位置看 [placement]：右侧滑出、桌面半开的下半屏、双面屏的右屏。
 *
 * @param actions 要靠调用方完成的动作（发弹幕、第二字幕、睡眠定时……）
 * @param danmakuView 用来点住正在飘的弹幕；没有弹幕时为 null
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
    actions: PlayerExtraActions = remember { PlayerExtraActions() },
    placement: PlayerPanelPlacement = PlayerPanelPlacement.Overlay,
    danmakuView: DanmakuView? = null,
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
    var lastPanel by remember { mutableStateOf(TouchPanel.Settings) }
    var tab by rememberSaveable { mutableStateOf(PlayerPanelTab.Picture) }
    var progressDragFraction by remember { mutableStateOf<Float?>(null) }

    var locked by rememberSaveable { mutableStateOf(false) }
    var showUnlock by remember { mutableStateOf(false) }
    var composing by rememberSaveable { mutableStateOf(false) }
    val composer = rememberDanmakuComposerState()
    val likes = rememberDanmakuLikes(actions, configData.currentVideoCid)
    // 换了视频，没发出去的草稿不能再用上一个视频的时间
    LaunchedEffect(configData.currentVideoCid) { composer.positionMs = 0L }
    var held by remember { mutableStateOf<DanmakuHold?>(null) }

    var longPressing by remember { mutableStateOf(false) }
    var stageWidth by remember { mutableIntStateOf(0) }

    // 横滑进退
    var isMovingSeek by remember { mutableStateOf(false) }
    var seekCancelling by remember { mutableStateOf(false) }
    var seekStart by remember { mutableLongStateOf(0L) }
    var seekTarget by remember { mutableLongStateOf(0L) }

    // 双击两侧进退
    var sideZone by remember { mutableStateOf<TapZone?>(null) }
    var sideStart by remember { mutableLongStateOf(0L) }
    var sideDelta by remember { mutableLongStateOf(0L) }
    var sideTick by remember { mutableIntStateOf(0) }

    var isMovingBrightness by remember { mutableStateOf(false) }
    var movedBrightness by remember { mutableStateOf(false) }
    var moveStartBrightness by remember { mutableFloatStateOf(0f) }
    var currentBrightnessProgress by remember { mutableFloatStateOf(0f) }

    var isMovingVolume by remember { mutableStateOf(false) }
    var moveStartVolume by remember { mutableIntStateOf(0) }
    var currentVolumeProgress by remember { mutableFloatStateOf(0f) }

    // 只有全屏才分屏；面板在另一屏时一直开着，不盖画面
    val shownPlacement = if (isFullScreen) placement else PlayerPanelPlacement.Overlay
    val persistent = shownPlacement is PlayerPanelPlacement.Bottom ||
        (shownPlacement is PlayerPanelPlacement.End && shownPlacement.keepSplit)
    val overlayOpen = isFullScreen && shownPlacement == PlayerPanelPlacement.Overlay && panel != TouchPanel.None
    val overlayInset = when {
        !overlayOpen -> 0.dp
        isTablet -> TabletPanelWidth + TabletPanelMargin
        else -> PhonePanelWidth + PhonePanelMargin
    }

    val poke: () -> Unit = { interactionTick++ }

    val releaseHold: () -> Unit = {
        if (held != null) {
            held = null
            danmakuView?.releaseHold()
        }
    }

    val openPanel: (TouchPanel) -> Unit = { target ->
        releaseHold()
        composing = false
        lastPanel = target
        panel = target
        poke()
    }
    val openTab: (PlayerPanelTab) -> Unit = { target ->
        tab = target
        openPanel(TouchPanel.Settings)
    }
    val closePanel: () -> Unit = { panel = TouchPanel.None }

    val openComposer: () -> Unit = {
        if (persistent) {
            openTab(PlayerPanelTab.Danmaku)
        } else {
            closePanel()
            composing = true
        }
    }

    val playPause: () -> Unit = {
        poke()
        if (stateData.isPlaying) controller.pause() else controller.play()
    }

    KeyedSideEffect(isFullScreen) {
        if (!isFullScreen) {
            panel = TouchPanel.None
            composing = false
            locked = false
        }
    }
    // 换集、退出全屏后不再点着原来那条弹幕
    KeyedSideEffect(isFullScreen, configData.currentVideoCid) { releaseHold() }
    DisposableEffect(danmakuView) {
        onDispose { danmakuView?.releaseHold() }
    }

    // 控制层：播放中 3 秒无操作淡出；拖动进度、面板盖着画面时不淡出
    if (showControls && stateData.isPlaying && !overlayOpen && progressDragFraction == null) {
        LaunchedEffect(interactionTick) {
            delay(AutoHideMillis)
            showControls = false
        }
    }
    if (showUnlock) {
        LaunchedEffect(interactionTick) {
            delay(AutoHideMillis)
            showUnlock = false
        }
    }
    if (held != null) {
        LaunchedEffect(held) {
            delay(HoldMillis)
            releaseHold()
        }
    }
    if (sideZone != null) {
        LaunchedEffect(sideTick) {
            delay(SideSeekWindowMillis)
            sideZone = null
        }
    }

    BackHandler(enabled = isFullScreen && (if (persistent) panel == TouchPanel.Episodes else panel != TouchPanel.None)) {
        closePanel()
    }
    BackHandler(enabled = composing) { composing = false }
    BackHandler(enabled = held != null) { releaseHold() }
    BackHandler(enabled = locked) {
        showUnlock = true
        poke()
    }

    // ------------------------------------------------------------- 手势回调

    val gestureSettings = menuState.panel.gestures

    val sideSeek: (TapZone, Int) -> Unit = { zone, steps ->
        if (sideZone != zone) {
            sideZone = zone
            sideStart = seekData.position
            sideDelta = 0L
        }
        val step = gestureSettings.doubleTapSeconds * 1000L * steps * (if (zone == TapZone.Left) -1 else 1)
        val target = (sideStart + sideDelta + step).coerceIn(0L, seekData.duration.coerceAtLeast(0L))
        sideDelta = target - sideStart
        sideTick++
        hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
        controller.seekTo(target)
    }

    val onTap: (Offset) -> Unit = { position ->
        val zone = when {
            position.x < stageWidth * 0.25f -> TapZone.Left
            position.x > stageWidth * 0.75f -> TapZone.Right
            else -> TapZone.Center
        }
        when {
            // 刚双击过这一侧：再点一下接着加
            sideZone != null && sideZone == zone -> sideSeek(zone, 1)
            composing -> composing = false
            overlayOpen -> {
                closePanel()
                showControls = true
                poke()
            }

            held != null -> releaseHold()
            else -> {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                val hit = if (isFullScreen && actions.danmakuInteractive && menuState.danmakuEnabled) {
                    danmakuView?.holdAt(position.x, position.y)
                } else {
                    null
                }
                if (hit != null) {
                    held = hit
                    showControls = false
                } else {
                    if (!longPressing) showControls = !showControls
                    poke()
                }
            }
        }
    }

    val onDoubleTap: (TapZone) -> Unit = { zone ->
        if (gestureSettings.doubleTapSeek && zone != TapZone.Center) {
            sideSeek(zone, if (sideZone == zone) 2 else 1)
        } else {
            hapticFeedback.performHapticFeedback(
                if (stateData.isPlaying) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn
            )
            if (stateData.isPlaying) controller.pause() else controller.play()
        }
    }

    val onLongPress: () -> Unit = {
        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
        longPressing = true
        showControls = false
        controller.setTemporarySpeed(menuState.longPressSpeed)
    }

    val onLongPressEnd: () -> Unit = {
        longPressing = false
        controller.setTemporarySpeed(null)
    }

    val moveSeek: (Float, Boolean) -> Unit = { fraction, cancelling ->
        if (!isMovingSeek) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            seekStart = seekData.position
            isMovingSeek = true
        }
        val span = if (gestureSettings.seekByDuration) {
            seekData.duration
        } else {
            gestureSettings.seekSpanSeconds * 1000L
        }
        val delta = (fraction * span).toLong() * (if (gestureSettings.reverseSeek) -1 else 1)
        seekTarget = (seekStart + delta).coerceIn(0L, seekData.duration.coerceAtLeast(0L))
        seekCancelling = cancelling
    }

    val moveBrightness: (Float) -> Unit = { fraction ->
        context.findActivity()?.window?.let { window ->
            val attr = window.attributes
            if (!isMovingBrightness) {
                // Settings.System.SCREEN_BRIGHTNESS [0, 255]，attr.screenBrightness [0, 1]
                moveStartBrightness = if (movedBrightness) {
                    attr.screenBrightness
                } else {
                    Settings.System.getInt(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS,
                        DefaultScreenBrightness,
                    ) / 255f
                }
                isMovingBrightness = true
                movedBrightness = true
            }
            val brightness = (moveStartBrightness + fraction / LevelTravel).coerceIn(0f, 1f)
            attr.screenBrightness = brightness
            window.attributes = attr
            currentBrightnessProgress = brightness
        }
    }

    val moveVolume: (Float) -> Unit = { fraction ->
        context.getSystemService(AudioManager::class.java)?.let { audioManager ->
            val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (!isMovingVolume) {
                moveStartVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                isMovingVolume = true
            }
            val volume = (moveStartVolume + fraction / LevelTravel * maxVolume).roundToInt().coerceIn(0, maxVolume)
            currentVolumeProgress = volume / maxVolume.toFloat()
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
        }
    }

    val onDrag: (PlayerDrag, Float, Boolean) -> Unit = { kind, fraction, cancelling ->
        when (kind) {
            PlayerDrag.Seek -> moveSeek(fraction, cancelling)
            PlayerDrag.Brightness -> moveBrightness(fraction)
            PlayerDrag.Volume -> moveVolume(fraction)
            PlayerDrag.Fullscreen -> Unit
        }
    }

    val onDragEnd: (PlayerDrag, Float, Boolean) -> Unit = { kind, fraction, cancelled ->
        hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureEnd)
        when (kind) {
            PlayerDrag.Seek -> {
                if (isMovingSeek && !cancelled) controller.seekTo(seekTarget)
                isMovingSeek = false
                seekCancelling = false
            }

            PlayerDrag.Brightness -> isMovingBrightness = false
            PlayerDrag.Volume -> isMovingVolume = false
            PlayerDrag.Fullscreen -> if (!cancelled) {
                if (fraction > FullscreenSwipe && !isFullScreen) onEnterFullScreen()
                if (fraction < -FullscreenSwipe && isFullScreen) onExitFullScreen()
            }
        }
    }

    val gestures = remember { PlayerGestureHandler() }
    SideEffect {
        gestures.fullScreen = isFullScreen
        gestures.settings = gestureSettings
        gestures.zoomState = zoomState
        gestures.onTap = onTap
        gestures.onDoubleTap = onDoubleTap
        gestures.onLongPress = onLongPress
        gestures.onLongPressEnd = onLongPressEnd
        gestures.onDrag = onDrag
        gestures.onDragEnd = onDragEnd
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

    val panelCallbacks = TouchPanelCallbacks(
        onPlayNewVideo = controller.playNewVideo,
        onShare = onShare,
        onDownload = onDownload,
        onSubmitSponsorSegment = onSubmitSponsorSegment?.let { submit ->
            { submit(seekData.position, seekData.duration) }
        },
        onEnterPictureInPicture = onEnterPictureInPicture,
        onSeek = controller.seekTo,
        onOpenComposer = openComposer,
        onBack = closePanel,
        onLeavePanel = { closePanel(); poke() },
    )
    val panelBody: @Composable (PanelForm, TouchPanel, Modifier) -> Unit = { form, shown, bodyModifier ->
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            TouchPanelContent(
                modifier = bodyModifier,
                panel = shown,
                tab = tab,
                onTabChange = { tab = it },
                form = form,
                menuState = menuState,
                actions = actions,
                likes = likes,
                composer = composer,
                callbacks = panelCallbacks,
            )
        }
    }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            // 画面区。只换尺寸不换位置：切换分屏时播放内核不能重建
            Box(
                modifier = when {
                    shownPlacement is PlayerPanelPlacement.Bottom -> Modifier
                        .fillMaxWidth()
                        .height(shownPlacement.top)
                        .clipToBounds()

                    shownPlacement is PlayerPanelPlacement.End && (persistent || panel != TouchPanel.None) -> Modifier
                        .fillMaxHeight()
                        .width(shownPlacement.start)
                        .clipToBounds()

                    else -> Modifier.fillMaxSize()
                }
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

                SubtitleLayer(
                    style = menuState.panel.subtitle,
                    minBottom = if (isFullScreen && (showControls || overlayOpen)) ControlsHeight else 0.dp,
                    endInset = overlayInset,
                )

                // 常驻「N人正在看」：控制层淡出后也留着，续播提示出现时先让位
                if (watchingCountText.isNotBlank() && !stateData.showBackToHistory && stateData.pgcClipTip == null) {
                    WatchingCountBadge(
                        text = watchingCountText,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 16.dp, bottom = if (showControls) 88.dp else 16.dp),
                    )
                }

                // 手势层；锁定后只认点按，用来唤出解锁按钮
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { stageWidth = it.width }
                        .then(
                            if (locked) {
                                Modifier.pointerInput(Unit) {
                                    detectTapGestures {
                                        showUnlock = true
                                        interactionTick++
                                    }
                                }
                            } else {
                                Modifier.playerGestures(gestures)
                            }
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
                    target = seekTarget,
                    deltaMs = seekTarget - seekStart,
                    cancelling = seekCancelling,
                    showCancelArea = isFullScreen,
                    videoShot = videoShotData.videoShot,
                )
                SideSeekTip(zone = sideZone, deltaMs = sideDelta)
                BrightnessTip(show = isMovingBrightness, progress = currentBrightnessProgress)
                VolumeTip(show = isMovingVolume, progress = currentVolumeProgress)
                LongPressSpeedTip(show = longPressing, speed = menuState.longPressSpeed)

                if (stateData.showBackToHistory && isFullScreen && !locked) {
                    ResumeTip(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(bottom = if (showControls) 96.dp else 32.dp),
                        time = historyData.lastPlayed.toLong().formatHourMinSec(),
                        onClick = controller.playFromStart,
                    )
                } else if (!locked) {
                    stateData.pgcClipTip?.let { tip ->
                        ClipTip(
                            tip = tip,
                            onSkip = controller.skipPgcClip,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(
                                    bottom = when {
                                        isFullScreen -> if (showControls) 96.dp else 32.dp
                                        else -> if (showControls) 56.dp else 16.dp
                                    }
                                ),
                        )
                    }
                }

                AnimatedVisibility(
                    visible = (showControls || overlayOpen) && !locked && !composing && held == null,
                    enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()),
                ) {
                    if (isFullScreen) {
                        FullscreenControls(
                            isTablet = isTablet,
                            panelOpen = overlayOpen,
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
                            onOpenSubtitle = { openTab(PlayerPanelTab.Subtitle) },
                            onToggleDanmaku = {
                                poke()
                                menuState.setDanmakuEnabled(!menuState.danmakuEnabled)
                            },
                            onOpenMore = { openPanel(TouchPanel.Settings) },
                            onPlayPause = playPause,
                            onNext = { nextItem?.let { controller.playNewVideo(it) } },
                            onOpenEpisodes = { openPanel(TouchPanel.Episodes) },
                            onOpenSpeed = { openTab(PlayerPanelTab.Speed) },
                            onOpenQuality = { openTab(PlayerPanelTab.Picture) },
                            onExitFullScreen = onExitFullScreen,
                            onSeek = { position ->
                                poke()
                                controller.seekTo(position)
                            },
                            onDanmakuLongPress = { openTab(PlayerPanelTab.Danmaku) },
                            onCompose = openComposer.takeIf { actions.danmakuInteractive },
                            onLock = {
                                closePanel()
                                showControls = false
                                locked = true
                                showUnlock = true
                                poke()
                            },
                            sleepText = rememberSleepTimerText(actions.sleepTimer),
                            endInset = overlayInset,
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

                if (locked && showUnlock) {
                    UnlockButton(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 28.dp),
                        onUnlock = {
                            locked = false
                            showUnlock = false
                            showControls = true
                            poke()
                        },
                    )
                }

                held?.let { hold ->
                    HeldDanmakuBar(hold = hold, likes = likes, actions = actions, onDone = releaseHold)
                }

                // 发弹幕：画面不暂停，发在打开输入框的那一刻
                if (composing) {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                        DanmakuComposer(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .imePadding()
                                .padding(12.dp)
                                .clip(PanelShape)
                                .background(MaterialTheme.colorScheme.surfaceContainer, PanelShape)
                                .pointerInput(Unit) { detectTapGestures { } }
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            state = composer,
                            actions = actions,
                            currentPositionMs = { seekData.position },
                            autoFocus = true,
                            onSent = { composing = false },
                        )
                    }
                }
            }

            when (shownPlacement) {
                PlayerPanelPlacement.Overlay -> AnimatedVisibility(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    visible = overlayOpen,
                    enter = panelEnter(),
                    exit = panelExit(),
                ) {
                    val margin = if (isTablet) TabletPanelMargin else PhonePanelMargin
                    panelBody(
                        if (isTablet) PanelForm.Side else PanelForm.Phone,
                        lastPanel,
                        Modifier
                            .padding(top = margin, end = margin, bottom = margin)
                            .width(if (isTablet) TabletPanelWidth else PhonePanelWidth)
                            .fillMaxHeight()
                            .clip(PanelShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer, PanelShape)
                            // 面板内的空白处点击不穿透到画面手势层
                            .pointerInput(Unit) { detectTapGestures { } },
                    )
                }

                // 铰链那一段只铺底色，不放内容
                is PlayerPanelPlacement.Bottom -> panelBody(
                    PanelForm.Bottom,
                    if (panel == TouchPanel.Episodes) TouchPanel.Episodes else TouchPanel.Settings,
                    Modifier
                        .padding(top = shownPlacement.top)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(top = shownPlacement.hinge),
                )

                is PlayerPanelPlacement.End -> AnimatedVisibility(
                    visible = persistent || panel != TouchPanel.None,
                    enter = panelEnter(),
                    exit = panelExit(),
                ) {
                    panelBody(
                        PanelForm.Screen,
                        if (persistent && panel == TouchPanel.None) TouchPanel.Settings else lastPanel,
                        Modifier
                            .padding(start = shownPlacement.start)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(start = shownPlacement.hinge),
                    )
                }
            }
        }
    }
}

@Composable
private fun panelEnter(): EnterTransition =
    slideInHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()) { it } +
        fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec())

@Composable
private fun panelExit(): ExitTransition =
    slideOutHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()) { it } +
        fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec())

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
