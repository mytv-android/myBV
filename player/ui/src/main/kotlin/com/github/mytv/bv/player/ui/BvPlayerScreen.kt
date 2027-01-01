@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import dev.aaa1115910.biliapi.entity.video.Subtitle
import dev.aaa1115910.biliapi.http.entity.video.ClipInfo
import dev.aaa1115910.biliapi.http.entity.video.ClipType
import com.github.mytv.bv.player.AbstractVideoPlayer
import com.github.mytv.bv.player.BvDanmakuPlayer
import com.github.mytv.bv.player.BvVideoPlayer
import com.github.mytv.bv.player.VideoPlayerListener
import com.github.mytv.bv.player.danmaku.DanmakuConfig
import com.github.mytv.bv.player.danmaku.DanmakuFontWeight
import com.github.mytv.bv.player.danmaku.DanmakuLaneDensity
import com.github.mytv.bv.player.danmaku.DanmakuView
import com.github.mytv.bv.player.entity.Audio
import com.github.mytv.bv.player.entity.DanmakuType
import com.github.mytv.bv.player.entity.LocalVideoPlayerConfigData
import com.github.mytv.bv.player.entity.LocalVideoPlayerDanmakuMasksData
import com.github.mytv.bv.player.entity.LocalVideoPlayerDebugInfoData
import com.github.mytv.bv.player.entity.LocalVideoPlayerHistoryData
import com.github.mytv.bv.player.entity.LocalVideoPlayerLoadStateData
import com.github.mytv.bv.player.entity.LocalVideoPlayerSeekData
import com.github.mytv.bv.player.entity.LocalVideoPlayerStateData
import com.github.mytv.bv.player.entity.LocalVideoPlayerVideoInfoData
import com.github.mytv.bv.player.entity.PgcClipSkipMode
import com.github.mytv.bv.player.entity.PgcClipTip
import com.github.mytv.bv.player.entity.PlayMode
import com.github.mytv.bv.player.entity.PlayerAudioEffects
import com.github.mytv.bv.player.entity.PlayerDanmakuStyle
import com.github.mytv.bv.player.entity.PlayerPanelSettings
import com.github.mytv.bv.player.entity.RequestState
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.player.entity.VideoAspectRatio
import com.github.mytv.bv.player.entity.VideoCodec
import com.github.mytv.bv.player.entity.VideoListItem
import com.github.mytv.bv.player.entity.VideoPlayerDebugInfoData
import com.github.mytv.bv.player.entity.VideoPlayerSeekData
import com.github.mytv.bv.player.entity.VideoPlayerStateData
import com.github.mytv.bv.player.entity.VideoRenderMode
import com.github.mytv.bv.player.ui.design.LocalPlayerDpad
import com.github.mytv.bv.player.ui.design.LocalPlayerFocusColor
import com.github.mytv.bv.player.ui.design.LocalPlayerReduceMotion
import com.github.mytv.bv.player.ui.design.rememberDpadMode
import com.github.mytv.bv.player.ui.touch.TouchController
import com.github.mytv.bv.player.ui.touch.VideoZoomState
import com.github.mytv.bv.player.ui.tv.TvController
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.formatHourMinSec
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 统一播放器入口（第 11 节）：合并旧 `player/mobile` 与 `player/tv` 的 `BvPlayer`。
 * 内部 `if (isTv) TvController(...) else TouchController(...)`。
 *
 * 本组件**不安装主题**：调用方负责在外层包 `BvTheme(forceDark = true) { CoverTheme(cover, forceDark = true) { … } }`。
 * 和旧版一样，播放数据通过 `LocalVideoPlayer*Data` 系列 CompositionLocal 由调用方提供
 * （VideoInfo / Logs / History / Payment / LoadState / Config / DanmakuMasks / VideoShot / SeekThumb）。
 *
 * @param videoPlayer 播放内核（VideoPlayerV3ViewModel.videoPlayer）
 * @param danmakuView 弹幕引擎渲染 View（VideoPlayerV3ViewModel.danmakuView，由调用方创建并释放）
 * @param isTv 电视布局 + 遥控器按键逻辑；false 时为触摸布局
 * @param isTablet 触摸布局使用平板尺寸（底部控制区宽 800，侧边面板 340）
 * @param isFullScreen 触摸端：全屏控制层；false 时为详情页内嵌播放器的精简控制层。电视端忽略
 * @param onEnterFullScreen 触摸端：内嵌控制层的「全屏」按钮
 * @param onExitFullScreen 触摸端：全屏控制层的「返回」与「退出全屏」按钮
 * @param onExit 退出播放（电视返回键 / 内嵌控制层返回按钮）。调用前已上报一次心跳
 * @param onSendHeartbeat 上报播放进度（秒；播完为 -1），接 VideoPlayerV3ViewModel.uploadHistory。
 *   每 15 秒（播放中）、暂停、换集、播完、退出时调用；无痕模式（incognitoMode）下不调用
 * @param onClearBackToHistoryData 「已续播」提示超时消失或用户确认从头播放，接 `lastPlayed = 0`
 * @param onLoadNextVideo 当前视频播完，接 VideoPlayerV3ViewModel.playNextVideo（按播放模式处理）
 * @param onLoadNewVideo 切换到选集列表里的某一项
 * @param onResolutionChange / onCodecChange / onAudioChange 切换清晰度 / 编码 / 音质；
 *   处理完后调用 afterChange()，播放器会回到切换前的进度继续播放
 * @param onVolumeChange 播放器自身的音量（0..1），与系统音量独立；改动立即在当前播放内核上生效
 * @param onDanmakuEnabledChange 弹幕总开关（触摸端「弹 开」标签、弹幕面板开关、电视菜单「弹幕」项）
 * @param onDanmakuSwitchChange 显示的弹幕类型（含 DanmakuType.All）
 * @param onDanmakuSizeChange 弹幕字号缩放
 * @param ownerName UP 主名字，电视左上角副标题「{视频标题} · {UP}」用
 * @param onOpenComments 电视控制栏「评论」按钮；为 null 时不显示该按钮
 * @param onEmbeddedMore 触摸端内嵌控制层右上角「更多」按钮；为 null 时不显示
 * @param onShare 触摸端「更多」面板的「分享」按钮；为 null 时不显示
 * @param onDownload 触摸端「更多」面板的「下载」按钮；为 null 时不显示
 * @param onSubmitSponsorSegment 电视控制栏 / 触摸端「更多」的「提交空降片段」；为 null 时不显示
 * @param showRemoteControlHint 电视端：在播放器上方显示遥控器操作提示（是否只显示一次由调用方决定）
 * @param onRemoteControlHintDismiss 遥控器操作提示被关闭
 * @param reduceMotion 「减少动效」：形状变形直接跳到终态
 * @param menuState 菜单状态，见 [PlayerMenuState]
 * @param isInPictureInPictureMode 画中画小窗：只保留画面，收起控制层、弹幕与提示
 * @param onEnterPictureInPicture 「画中画」入口（触摸端「更多」/ 电视控制栏）；为 null 时不显示
 * @param onPlaybackStateChange 播放状态变化（是否在播、是否在缓冲），调用方用来维护小窗的播放 / 暂停动作
 */
@Composable
fun BvPlayerScreen(
    videoPlayer: AbstractVideoPlayer,
    danmakuView: DanmakuView?,
    isTv: Boolean,
    isTablet: Boolean,
    onExit: () -> Unit,
    onSendHeartbeat: suspend (time: Int) -> Unit,
    onClearBackToHistoryData: () -> Unit,
    onLoadNextVideo: () -> Unit,
    onLoadNewVideo: (VideoListItem) -> Unit,
    onResolutionChange: (Resolution, afterChange: suspend () -> Unit) -> Unit,
    onCodecChange: (VideoCodec, afterChange: suspend () -> Unit) -> Unit,
    onAudioChange: (Audio, afterChange: suspend () -> Unit) -> Unit,
    onAspectRatioChange: (VideoAspectRatio) -> Unit,
    onPlaySpeedChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onDanmakuEnabledChange: (Boolean) -> Unit,
    onDanmakuSwitchChange: (List<DanmakuType>) -> Unit,
    onDanmakuSizeChange: (Float) -> Unit,
    onDanmakuOpacityChange: (Float) -> Unit,
    onDanmakuAreaChange: (Float) -> Unit,
    onDanmakuMaskChange: (Boolean) -> Unit,
    onDanmakuLaneDensityChange: (DanmakuLaneDensity) -> Unit,
    onDanmakuFilterLevelChange: (Int) -> Unit,
    onSubtitleChange: (Subtitle) -> Unit,
    onSubtitleSizeChange: (TextUnit) -> Unit,
    onSubtitleBackgroundOpacityChange: (Float) -> Unit,
    onSubtitleBottomPadding: (Dp) -> Unit,
    onPlayModeChange: (PlayMode) -> Unit,
    onShowDebugInfoChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isFullScreen: Boolean = true,
    onEnterFullScreen: () -> Unit = {},
    onExitFullScreen: () -> Unit = {},
    ownerName: String = "",
    /** 左下角常驻「N人正在看」；空字符串不显示 */
    watchingCountText: String = "",
    onOpenComments: (() -> Unit)? = null,
    onEmbeddedMore: (() -> Unit)? = null,
    /** 触摸端「更多」面板的「分享」；为 null 时不显示该行。电视端忽略 */
    onShare: (() -> Unit)? = null,
    /** 触摸端「更多」面板的「下载」；为 null 时不显示该行。电视端忽略 */
    onDownload: (() -> Unit)? = null,
    /** 电视控制栏 / 触摸端「更多」的「提交空降片段」；为 null 时不显示。 */
    onSubmitSponsorSegment: ((positionMs: Long, durationMs: Long) -> Unit)? = null,
    showRemoteControlHint: Boolean = false,
    onRemoteControlHintDismiss: () -> Unit = {},
    reduceMotion: Boolean = false,
    menuState: PlayerMenuState = rememberPlayerMenuState(),
    /** 画中画窗口：只保留画面，收起控制层、弹幕与各种提示 */
    isInPictureInPictureMode: Boolean = false,
    /** 「画中画」入口；为 null 时不显示（设备不支持 / 开着后台听） */
    onEnterPictureInPicture: (() -> Unit)? = null,
    /** 播放状态变化（是否在播、是否在缓冲），供调用方维护画中画小窗参数 */
    onPlaybackStateChange: ((isPlaying: Boolean, isBuffering: Boolean) -> Unit)? = null,
    /** 面板里新增的偏好被改动（常用倍速、手势、声音、弹幕和字幕外观），由调用方保存 */
    onPanelSettingsChange: (PlayerPanelSettings) -> Unit = {},
    /** 滚动弹幕的时长倍数，越大越慢 */
    onDanmakuDurationChange: (Float) -> Unit = {},
    /** 发弹幕、第二字幕、配音、睡眠定时这类要靠调用方完成的动作 */
    extraActions: PlayerExtraActions = remember { PlayerExtraActions() },
    /** 触摸端全屏时画面和面板怎么摆（折叠屏、双面屏） */
    panelPlacement: PlayerPanelPlacement = PlayerPanelPlacement.Overlay,
) {
    val logger = remember { KotlinLogging.logger("BvPlayerScreen") }
    // 心跳不跟随组合的生命周期：退出播放器时最后一次上报不能因为 scope 取消而丢失
    val heartbeatScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }

    val configData = LocalVideoPlayerConfigData.current
    val latestConfig by rememberUpdatedState(configData)
    val danmakuMaskData = LocalVideoPlayerDanmakuMasksData.current
    val latestDanmakuMasks by rememberUpdatedState(danmakuMaskData.danmakuMasks)
    val historyData = LocalVideoPlayerHistoryData.current
    val loadStateData = LocalVideoPlayerLoadStateData.current
    val videoInfoData = LocalVideoPlayerVideoInfoData.current

    // 双指缩放只用于触摸端全屏：SurfaceView 放大会超出内嵌容器
    val videoZoomState = remember { VideoZoomState() }
    val zoomEnabled = !isTv && isFullScreen && menuState.panel.gestures.pinchZoom

    val latestVideoInfo by rememberUpdatedState(videoInfoData)
    val latestIsTv by rememberUpdatedState(isTv)
    val latestOnPlaybackStateChange by rememberUpdatedState(onPlaybackStateChange)
    val latestOnSendHeartbeat by rememberUpdatedState(onSendHeartbeat)
    val latestOnLoadNextVideo by rememberUpdatedState(onLoadNextVideo)
    val latestOnClearBackToHistoryData by rememberUpdatedState(onClearBackToHistoryData)

    // 长期监听器始终读取最新 View，不再通过协程复制成另一份状态。
    val mDanmakuView by rememberUpdatedState(danmakuView)

    var isPlaying by rememberSaveable { mutableStateOf(false) }
    var isError by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }

    // 画中画小窗的播放 / 暂停动作要靠它决定图标，播放状态变化时上报给调用方。
    // 缓冲也要报：触摸端起播前的缓冲不算 playWhenReady，但 onReady 后会自动起播（见 onReady）
    LaunchedEffect(isPlaying, isBuffering) {
        latestOnPlaybackStateChange?.invoke(isPlaying, isBuffering)
    }
    var exception by remember { mutableStateOf<Exception?>(null) }
    var showBackToHistory by remember { mutableStateOf(false) }

    // 轮询结果只给心跳/弹幕回调使用，不放进 Composition，避免 10Hz 重组整屏
    val progressSnapshot = remember { PlayerProgressSnapshot() }
    var lastPlayed by remember { mutableLongStateOf(0L) }

    var aspectRatioSetting by remember { mutableStateOf(configData.currentVideoAspectRatio) }
    var defaultAspectRatio by remember { mutableFloatStateOf(16 / 9f) }
    val aspectRatio by animateFloatAsState(
        targetValue = aspectRatioSetting.resolveAspectRatio(defaultAspectRatio),
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "aspectRatio",
    )

    // 换集、切画幅比例、旋转、全屏状态变化后回到 1x
    KeyedSideEffect(
        configData.currentVideoCid,
        aspectRatioSetting,
        isFullScreen,
        menuState.orientation,
        menuState.panel.gestures.pinchZoom,
    ) {
        videoZoomState.reset()
    }

    // 「已续播，可确认从头播放」提示只在起播后停留几秒：
    // 这期间确认键 / 点击按钮才从头播，不操作就继续接着播
    if (showBackToHistory) {
        LaunchedEffect(Unit) {
            delay(RESUME_TIP_MILLIS)
            // Clear locally before a player callback can re-show the expired tip.
            lastPlayed = 0L
            showBackToHistory = false
            latestOnClearBackToHistoryData()
        }
    }

    // 跳过 PGC 片头片尾：同一集每个区间只自动跳一次，换集或拿到新配置时重置
    var processedClipIndices by remember { mutableStateOf(emptySet<Int>()) }
    KeyedSideEffect(configData.currentVideoCid, configData.clipInfoList) {
        processedClipIndices = emptySet()
    }
    var pgcClipTip by remember { mutableStateOf<PgcClipTip?>(null) }

    // 自动跳过后的卡死重试状态：跳到推广片段末尾却仍在缓冲时重跳一次；
    // 用户自己 seek 过之后作废，不能再把人拉回广告末尾
    val autoSkipState = remember { AutoSkipRetryState() }
    KeyedSideEffect(configData.currentVideoCid) {
        autoSkipState.clear()
    }

    // 空降助手推广片段：按区间起点精准触发，落地前提前预取，轮询只做兜底。
    // 同一区间只跳一次；换清晰度/CDN 让排队消息失效，用户手动拖进区间则视为已看过。
    val sponsorFlickerGate = remember { SponsorSkipFlickerGate() }
    val sponsorAutoSkip = remember(videoPlayer) {
        SponsorAutoSkip(
            host = object : SponsorSkipHost {
                override val sourceGeneration: Long get() = videoPlayer.sponsorSourceGeneration
                override fun scheduleSponsorMessage(
                    positionMs: Long,
                    onReached: () -> Unit,
                ): (() -> Unit)? = videoPlayer.scheduleSponsorMessage(positionMs, onReached)

                override fun prefetchSponsorLanding(targetMs: Long) {
                    videoPlayer.prefetchSponsorLanding(targetMs)
                }

                override fun cancelSponsorPrefetch() {
                    videoPlayer.cancelSponsorPrefetch()
                }
            },
            onSkip = { target ->
                logger.info { "Skip sponsor segment -> ${target / 1000.0}s" }
                // 跳转落地后的短暂缓冲属于换落点，先压住转圈；持续缓冲由 BufferingTip 自己恢复
                sponsorFlickerGate.onSponsorSkip()
                videoPlayer.seekTo(target)
                mDanmakuView?.notifySeek(target)
                autoSkipState.onAutoSkip(target, SystemClock.elapsedRealtime())
            },
            canSkipNow = { videoPlayer.isPlaying || isBuffering },
            isEnabledNow = { latestConfig.skipSponsorSegments },
            currentPositionMs = { videoPlayer.currentPosition },
            nowMs = { SystemClock.elapsedRealtime() },
        )
    }
    // 换了播放器实例时即使 cid/片段列表没变，也要把配置推给新的策略对象
    KeyedSideEffect(sponsorAutoSkip, configData.currentVideoCid) {
        sponsorAutoSkip.onCidChange(configData.currentVideoCid)
    }
    KeyedSideEffect(sponsorAutoSkip, configData.currentVideoCid, configData.sponsorSegments) {
        sponsorAutoSkip.onSegments(configData.sponsorSegments)
    }
    DisposableEffect(sponsorAutoSkip) {
        onDispose { sponsorAutoSkip.dispose() }
    }

    // 没传 panel 的调用方（离线播放页）仍按旧字段给的长按倍速来
    KeyedSideEffect(configData.panel, configData.longPressSpeed) {
        menuState.panel = if (configData.panel == PlayerPanelSettings()) {
            configData.panel.copy(longPressSpeed = configData.longPressSpeed)
        } else {
            configData.panel
        }
    }

    // 播放内核创建时已经按设置带了一份声音效果，只在值真的变了时才推过去
    val appliedAudioEffects = remember(videoPlayer) { arrayOf(PlayerAudioEffects()) }
    KeyedSideEffect(videoPlayer, menuState.panel.audio) {
        val effects = menuState.panel.audio
        if (effects != appliedAudioEffects[0]) {
            appliedAudioEffects[0] = effects
            videoPlayer.setAudioEffects(effects)
        }
    }

    var danmakuConfig by remember { mutableStateOf(DanmakuConfig()) }

    // ---------------------------------------------------------------- 弹幕配置

    // 类型开关（含总开关）映射为引擎的 allowScroll / allowTop / allowBottom；
    // 被禁用的固定弹幕由引擎转为滚动（或丢弃），语义与旧 TypeFilter 一致。
    val applyDanmakuTypeFilter: (List<DanmakuType>, Boolean) -> Unit = { types, enabled ->
        val allowAll = types.contains(DanmakuType.All)
        danmakuConfig = danmakuConfig.copy(
            enabled = enabled,
            allowScroll = allowAll || types.contains(DanmakuType.Rolling),
            allowTop = allowAll || types.contains(DanmakuType.Top),
            allowBottom = allowAll || types.contains(DanmakuType.Bottom),
        )
        logger.info { "Update danmaku config: $danmakuConfig" }
        mDanmakuView?.setConfig(danmakuConfig)
    }

    val applyDanmakuScale: (Float) -> Unit = { scale ->
        danmakuConfig = danmakuConfig.copy(
            textSizeScale = (scale * 100).toInt(),
        )
        mDanmakuView?.setConfig(danmakuConfig)
    }

    val initDanmakuConfig: () -> Unit = {
        val config = latestConfig
        danmakuConfig = DanmakuConfig(
            enabled = config.currentDanmakuEnabled,
            opacity = config.currentDanmakuOpacity,
            area = config.currentDanmakuArea,
            laneDensity = config.currentDanmakuLaneDensity,
            durationMultiplier = config.currentDanmakuRollingDurationFactor,
            minLevel = config.currentDanmakuFilterLevel,
            filter = config.danmakuFilter,
        ).withStyle(menuState.panel.danmaku)
        applyDanmakuScale(config.currentDanmakuScale)
        applyDanmakuTypeFilter(config.currentDanmakuEnabledList, config.currentDanmakuEnabled)
        logger.info { "Init danmaku config: $danmakuConfig" }
    }

    val applySpeed: (Float) -> Unit = { speed ->
        videoPlayer.speed = speed
    }

    // ---------------------------------------------------------------- 心跳

    /** [fromPlayer] 为 false 时用最近一次轮询到的进度（退出时播放内核可能已被释放）。 */
    val sendHeartbeat: (fromPlayer: Boolean) -> Unit = { fromPlayer ->
        if (!latestConfig.incognitoMode) {
            val position = if (fromPlayer) videoPlayer.currentPosition else progressSnapshot.position
            val total = if (fromPlayer) videoPlayer.duration else progressSnapshot.duration
            val currentTime = (position.coerceAtLeast(0L) / 1000).toInt()
            val totalTime = (total.coerceAtLeast(0L) / 1000).toInt()
            //播放完后上报的时间应为 -1
            val time = if (currentTime >= totalTime) -1 else currentTime
            // 时长未知（还没加载出来）时不上报，避免误报为「已看完」
            if (totalTime > 0) heartbeatScope.launch {
                runCatching { latestOnSendHeartbeat(time) }
                    .onFailure { logger.fInfo { "Send heartbeat failed: ${it.stackTraceToString()}" } }
            }
        }
    }

    // ---------------------------------------------------------------- 续播提示

    val updateBackToHistory: () -> Unit = {
        // 此处使用 videoPlayerHistoryData.lastPlayed 无法获取到新值
        if (lastPlayed > 0 && !showBackToHistory) {
            logger.info { "show resume tip: $lastPlayed" }
            showBackToHistory = true
        }
    }

    val videoPlayerListener = remember(videoPlayer) {
        object : VideoPlayerListener {
            override fun onError(error: Exception) {
                logger.info { "onError: $error" }
                isError = true
                exception = error.cause as Exception?
            }

            override fun onReady() {
                logger.info { "onReady" }
                isError = false
                exception = null
                // 缓冲结束但没接着播时不会有 onPlay，这里必须自己复位，否则转圈和「缓冲中自动跳过」都会一直挂着
                isBuffering = false
                initDanmakuConfig()

                if (latestVideoInfo.width <= 0 || latestVideoInfo.height <= 0) {
                    val ratio = videoPlayer.videoWidth / videoPlayer.videoHeight.toFloat()
                    if (ratio > 0 && ratio.isFinite()) defaultAspectRatio = ratio
                }
                // 触摸端旧逻辑：准备好后立即播放；电视端由 setOptions() 的 playWhenReady 控制
                if (!latestIsTv) videoPlayer.start()

                //reset default play speed
                val speed = latestConfig.currentVideoSpeed
                logger.info { "Reset default play speed: $speed" }
                applySpeed(speed)
            }

            override fun onPlay() {
                logger.info { "onPlay" }
                mDanmakuView?.play()
                isPlaying = true
                isBuffering = false
                updateBackToHistory()
            }

            override fun onPause() {
                logger.info { "onPause" }
                // 弹幕引擎通过 isPlayingProvider 跟随播放器，无需显式暂停
                isPlaying = false
            }

            override fun onBuffering() {
                logger.info { "onBuffering" }
                isBuffering = true
            }

            override fun onEnd() {
                logger.info { "onEnd" }
                isPlaying = false
                sendHeartbeat(true)
                latestOnLoadNextVideo()
            }

            override fun onIdle() {
                logger.info { "onIdle" }
            }

            override fun onSeekBack(seekBackIncrementMs: Long) {
                mDanmakuView?.notifySeek(progressSnapshot.position)
            }

            override fun onSeekForward(seekForwardIncrementMs: Long) {
                mDanmakuView?.notifySeek(progressSnapshot.position)
            }
        }
    }

    // ---------------------------------------------------------------- 副作用

    // 播放/缓冲时保持屏幕常亮；暂停、结束、出错后允许熄屏
    val view = LocalView.current
    DisposableEffect(view, isPlaying, isBuffering, isError) {
        view.keepScreenOn = !isError && (isPlaying || isBuffering)
        onDispose { view.keepScreenOn = false }
    }

    // updateBackToHistory() 中使用 videoPlayerHistoryData.lastPlayed 无法获取到新值
    KeyedSideEffect(historyData.lastPlayed) {
        lastPlayed = historyData.lastPlayed.toLong()
    }

    KeyedSideEffect(videoInfoData.width, videoInfoData.height) {
        val ratio = videoInfoData.width / videoInfoData.height.toFloat()
        defaultAspectRatio = ratio.takeIf { it > 0 && it.isFinite() } ?: (16 / 9f)
    }

    KeyedSideEffect(configData.currentVideoAspectRatio) {
        aspectRatioSetting = configData.currentVideoAspectRatio
    }

    KeyedSideEffect(menuState.panel.danmaku, configData.danmakuFilter) {
        danmakuConfig = danmakuConfig.copy(filter = configData.danmakuFilter)
            .withStyle(menuState.panel.danmaku)
        mDanmakuView?.setConfig(danmakuConfig)
    }

    KeyedSideEffect(danmakuView) {
        // View 实例可能晚于配置就绪（或换页面重建），挂上后立即同步一次。
        danmakuView?.setConfig(danmakuConfig)
    }

    KeyedSideEffect(loadStateData.loadState, loadStateData.errorMessage) {
        if (loadStateData.loadState == RequestState.Failed) {
            exception = Exception(loadStateData.errorMessage)
            isError = true
        }
    }

    // 进度轮询 + 跳过 PGC 片头/片尾。
    // 轮询结果写进普通对象（不写 Compose State），界面进度由 PlayerSeekDataProvider 单独提供。
    LaunchedEffect(videoPlayer) {
        var tipIndex = -1
        var tipSince = 0L
        while (true) {
            val now = SystemClock.elapsedRealtime()
            val position = videoPlayer.currentPosition.coerceAtLeast(0L)
            progressSnapshot.position = position
            progressSnapshot.duration = videoPlayer.duration.coerceAtLeast(0L)

            val config = latestConfig
            val clips = config.clipInfoList.orEmpty()
            val clipSkip = config.pgcClipSkip

            // 缓冲中也要判定：片段恰好落在卡顿位置上时 isPlaying 一直是 false，
            // 只等「恢复播放」就永远等不到，只能停在那里转圈。
            val canAutoSkip = videoPlayer.isPlaying || isBuffering

            val positionSeconds = (position / 1000).toInt()
            val clipIndex = if (clipSkip == PgcClipSkipMode.Off) -1 else clips.indexOfFirst { it.covers(positionSeconds) }
            val clip = clips.getOrNull(clipIndex)
            if (clipSkip == PgcClipSkipMode.Always && processedClipIndices.isNotEmpty()) {
                // 播过去或拖走以后重新算数；刚跳到末尾时先不算，免得落点偏前又跳一次
                processedClipIndices = processedClipIndices.filterTo(mutableSetOf()) { index ->
                    clips.getOrNull(index)?.let { positionSeconds in it.start until it.end + CLIP_LEAVE_SECONDS } == true
                }
            }
            if ((clipSkip == PgcClipSkipMode.Once || clipSkip == PgcClipSkipMode.Always) &&
                canAutoSkip && clip != null && clipIndex !in processedClipIndices
            ) {
                processedClipIndices = processedClipIndices + clipIndex
                val target = clip.end * 1000L
                logger.info { "Skip PGC clip: ${clip.clipType}, $positionSeconds -> ${clip.end}" }
                videoPlayer.seekTo(target)
                mDanmakuView?.notifySeek(target)
                autoSkipState.onAutoSkip(target, now)
            }
            val asks = clipSkip == PgcClipSkipMode.Manual
            pgcClipTip = if (clip != null && (asks || clipSkip == PgcClipSkipMode.Notice)) {
                if (tipIndex != clipIndex) {
                    tipIndex = clipIndex
                    tipSince = now
                }
                // 触屏的跳过按钮留到片段结束；电视上占着确认键，过几秒就收起
                if ((asks && !latestIsTv) || now - tipSince < CLIP_TIP_MILLIS) {
                    PgcClipTip(isIntro = clip.clipType == ClipType.Op, canSkip = asks)
                } else {
                    null
                }
            } else {
                tipIndex = -1
                null
            }

            sponsorAutoSkip.onProgressTick(
                enabled = config.skipSponsorSegments,
                playing = videoPlayer.isPlaying,
                buffering = isBuffering,
                speed = videoPlayer.speed,
                durationMs = videoPlayer.duration,
            )

            // 自动跳转后仍卡在原地：seek 可能落到了上游给不出数据的位置，换个时机重跳一次。
            // 只重跳自己发起的那个目标，用户手动拖进片段区间时不会被强行拉走。
            autoSkipState.retryTarget(position, isBuffering, now)?.let { (target, attempt) ->
                logger.info {
                    "Retry auto skip: ${position / 1000.0}s -> ${target / 1000}s（第 $attempt 次）"
                }
                videoPlayer.seekTo(target)
                mDanmakuView?.notifySeek(target)
            }

            delay(100)
        }
    }

    // 播放心跳：5 秒后开始，每 15 秒上报一次（播放中）；离开播放器时再上报一次
    LaunchedEffect(videoPlayer) {
        delay(5000)
        while (true) {
            if (videoPlayer.isPlaying) sendHeartbeat(true)
            delay(15000)
        }
    }
    DisposableEffect(videoPlayer) {
        onDispose { sendHeartbeat(false) }
    }

    // 弹幕蒙版：蒙版帧的查找与 DstIn 混合由 DanmakuView 内部完成，这里只同步开关 / 数据 / 画面比例
    KeyedSideEffect(configData.currentDanmakuMask, mDanmakuView) {
        mDanmakuView?.setMaskEnabled(configData.currentDanmakuMask)
    }

    LaunchedEffect(mDanmakuView) {
        snapshotFlow { latestDanmakuMasks.toList() }
            .collect { mDanmakuView?.setMaskSegments(it) }
    }

    KeyedSideEffect(danmakuView, videoPlayer) {
        danmakuView?.apply {
            setPositionProvider { videoPlayer.currentPosition.coerceAtLeast(0L) }
            setIsPlayingProvider { videoPlayer.isPlaying }
            setPlaybackSpeedProvider { videoPlayer.speed }
        }
    }

    // ---------------------------------------------------------------- 菜单状态

    val menuHandlers = PlayerMenuHandlers(
        onResolutionChange = { resolution ->
            videoPlayer.pause()
            val current = videoPlayer.currentPosition
            onResolutionChange(resolution) {
                withContext(Dispatchers.Main) {
                    videoPlayer.seekTo(current)
                    videoPlayer.start()
                }
            }
        },
        onCodecChange = { codec ->
            videoPlayer.pause()
            val current = videoPlayer.currentPosition
            onCodecChange(codec) {
                withContext(Dispatchers.Main) {
                    videoPlayer.seekTo(current)
                    videoPlayer.start()
                }
            }
        },
        onAudioChange = { audio ->
            videoPlayer.pause()
            val current = videoPlayer.currentPosition
            onAudioChange(audio) {
                withContext(Dispatchers.Main) {
                    videoPlayer.seekTo(current)
                    videoPlayer.start()
                }
            }
        },
        onPlaySpeedChange = { speed ->
            logger.info { "Set play speed for this playback: $speed" }
            onPlaySpeedChange(speed)
            applySpeed(speed)
        },
        onVolumeChange = { volume ->
            logger.info { "Set player volume: $volume" }
            // 播放内核先响应用户操作，再交给调用方落盘
            videoPlayer.volume = volume
            onVolumeChange(volume)
        },
        onAspectRatioChange = { ratio ->
            aspectRatioSetting = ratio
            onAspectRatioChange(ratio)
        },
        onDanmakuEnabledChange = { enabled ->
            onDanmakuEnabledChange(enabled)
            applyDanmakuTypeFilter(latestConfig.currentDanmakuEnabledList, enabled)
        },
        onDanmakuTypesChange = { types ->
            logger.info { "On enabled danmaku type change: $types" }
            onDanmakuSwitchChange(types)
            applyDanmakuTypeFilter(types, latestConfig.currentDanmakuEnabled)
        },
        onDanmakuScaleChange = { scale ->
            onDanmakuSizeChange(scale)
            applyDanmakuScale(scale)
        },
        onDanmakuOpacityChange = { opacity ->
            onDanmakuOpacityChange(opacity)
            danmakuConfig = danmakuConfig.copy(opacity = opacity)
            mDanmakuView?.setConfig(danmakuConfig)
        },
        onDanmakuAreaChange = { area ->
            onDanmakuAreaChange(area)
            danmakuConfig = danmakuConfig.copy(area = area)
            mDanmakuView?.setConfig(danmakuConfig)
        },
        onDanmakuMaskChange = onDanmakuMaskChange,
        onDanmakuLaneDensityChange = { density ->
            onDanmakuLaneDensityChange(density)
            danmakuConfig = danmakuConfig.copy(laneDensity = density)
            mDanmakuView?.setConfig(danmakuConfig)
        },
        onDanmakuFilterLevelChange = { level ->
            onDanmakuFilterLevelChange(level)
            danmakuConfig = danmakuConfig.copy(minLevel = level)
            mDanmakuView?.setConfig(danmakuConfig)
        },
        onSubtitleChange = onSubtitleChange,
        onSubtitleSizeChange = onSubtitleSizeChange,
        onSubtitleBackgroundOpacityChange = onSubtitleBackgroundOpacityChange,
        onSubtitleBottomPaddingChange = onSubtitleBottomPadding,
        onPlayModeChange = onPlayModeChange,
        onShowDebugInfoChange = onShowDebugInfoChange,
        onPanelSettingsChange = onPanelSettingsChange,
        onAudioLanguageChange = { language ->
            videoPlayer.pause()
            val current = videoPlayer.currentPosition
            extraActions.selectAudioLanguage(language) {
                withContext(Dispatchers.Main) {
                    videoPlayer.seekTo(current)
                    videoPlayer.start()
                }
            }
        },
        onDanmakuDurationChange = { factor ->
            onDanmakuDurationChange(factor)
            danmakuConfig = danmakuConfig.copy(durationMultiplier = factor)
            mDanmakuView?.setConfig(danmakuConfig)
        },
    )
    SideEffect {
        menuState.config = configData
        menuState.handlers = menuHandlers
    }

    // ---------------------------------------------------------------- 控制层

    // 用户手动 seek 到片头/片尾、推广片段区间内时不强行跳走：把目标区间标记为已处理
    val markManualSeekClip: (position: Long) -> Unit = { position ->
        val positionSeconds = (position.coerceAtLeast(0L) / 1000).toInt()
        val handled = configData.clipInfoList.orEmpty().mapIndexedNotNull { index, clip ->
            if (clip.covers(positionSeconds)) index else null
        }
        if (handled.isNotEmpty()) {
            processedClipIndices = processedClipIndices + handled
        }
        sponsorAutoSkip.onManualSeek(position.coerceAtLeast(0L))
    }

    val controller = PlayerController(
        videoPlayer = videoPlayer,
        menuState = menuState,
        play = { videoPlayer.start() },
        pause = {
            videoPlayer.pause()
            sendHeartbeat(true)
        },
        seekTo = { position ->
            markManualSeekClip(position)
            autoSkipState.clear()
            videoPlayer.seekTo(position)
            mDanmakuView?.notifySeek(position)
        },
        // 已经续播了，用户在这里确认「从头播放」：放弃续播起点，回到片头
        playFromStart = {
            logger.fInfo { "Play from start instead of resumed ${lastPlayed.formatHourMinSec()}" }
            autoSkipState.clear()
            videoPlayer.seekTo(0L)
            mDanmakuView?.notifySeek(0L)
            lastPlayed = 0L
            showBackToHistory = false
            onClearBackToHistoryData()
        },
        skipPgcClip = {
            val seconds = (videoPlayer.currentPosition.coerceAtLeast(0L) / 1000).toInt()
            configData.clipInfoList.orEmpty().firstOrNull { it.covers(seconds) }?.let { clip ->
                val target = clip.end * 1000L
                autoSkipState.clear()
                pgcClipTip = null
                videoPlayer.seekTo(target)
                mDanmakuView?.notifySeek(target)
            }
        },
        playNewVideo = { item ->
            sendHeartbeat(true)
            onLoadNewVideo(item)
        },
        exit = {
            sendHeartbeat(true)
            onExit()
        },
        setTemporarySpeed = { speed -> applySpeed(speed ?: latestConfig.currentVideoSpeed) },
    )

    val videoSurface: @Composable BoxScope.() -> Unit = {
        if (isTv) {
            // 等 AndroidView 和监听器完成挂载后再设置自动播放。
            LaunchedEffect(videoPlayer) {
                videoPlayer.setOptions()
            }
        }

        // 保持唯一调用点，切换全屏时不能销毁并释放播放内核。
        // 画幅动画和缩放只在测量阶段读取，平移只在放置阶段读取。
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            BvVideoPlayer(
                modifier = Modifier
                    .layout { measurable, constraints ->
                        val orientation = menuState.orientation
                        val turned = orientation.isQuarterTurn
                        val pixelWidth = (videoInfoData.width.takeIf { it > 0 } ?: videoPlayer.videoWidth).toFloat()
                        val pixelHeight = (videoInfoData.height.takeIf { it > 0 } ?: videoPlayer.videoHeight).toFloat()
                        val baseSize = resolveVideoBaseSize(
                            maxWidth = constraints.maxWidth.toFloat(),
                            maxHeight = constraints.maxHeight.toFloat(),
                            // 转 90 度后看到的是竖过来的画面
                            aspectRatio = if (turned && aspectRatio > 0f) 1f / aspectRatio else aspectRatio,
                            setting = aspectRatioSetting,
                            videoPixels = if (turned) Size(pixelHeight, pixelWidth) else Size(pixelWidth, pixelHeight),
                        )
                        // 普通字段，仅供手势回调使用，不向 Composition 回写快照状态。
                        videoZoomState.contentSize = IntSize(
                            baseSize.width.roundToInt(),
                            baseSize.height.roundToInt(),
                        )
                        val scale = if (zoomEnabled) videoZoomState.scale else 1f
                        val width = (baseSize.width * scale).roundToInt().coerceAtLeast(1)
                        val height = (baseSize.height * scale).roundToInt().coerceAtLeast(1)
                        val placeable = measurable.measure(
                            if (turned) Constraints.fixed(height, width) else Constraints.fixed(width, height)
                        )
                        mDanmakuView?.setVideoLayout(
                            placeable.width, placeable.height, orientation.rotation, orientation.mirrored,
                        )
                        layout(width, height) {
                            if (orientation.isIdentity) {
                                placeable.place(0, 0)
                            } else {
                                placeable.placeWithLayer(
                                    (width - placeable.width) / 2,
                                    (height - placeable.height) / 2,
                                ) {
                                    rotationZ = orientation.rotation.toFloat()
                                    scaleX = if (orientation.mirrored) -1f else 1f
                                }
                            }
                        }
                    }
                    .offset {
                        val offset = if (zoomEnabled) videoZoomState.offset else Offset.Zero
                        IntOffset(offset.x.roundToInt(), offset.y.roundToInt())
                    },
                videoPlayer = videoPlayer,
                playerListener = videoPlayerListener,
                // 小窗期间改用 TextureView：部分机型 SurfaceView 在画中画里会黑屏。
                // 旋转和镜像也只有 TextureView 能跟着图层变换。
                renderMode = if (isInPictureInPictureMode || !menuState.orientation.isIdentity) {
                    VideoRenderMode.TextureView
                } else {
                    configData.currentVideoRenderMode
                },
                // 画中画分支切换会重建画面 View，内核由播放页创建方在离开时释放
                releasePlayerOnDispose = false,
            )
        }

        // 弹幕层：显示区域 / 透明度 / 蒙版都由引擎 config 内部处理，View 铺满视频区域即可。
        // 画中画小窗缩得只剩画面，弹幕看不清也挡画面，不显示。
        if (!isInPictureInPictureMode) {
            BvDanmakuPlayer(
                modifier = Modifier
                    .align(Alignment.Center)
                    .matchParentSize(),
                danmakuView = mDanmakuView,
            )
        }
    }

    val dpad = rememberDpadMode(isTv)

    CompositionLocalProvider(
        LocalPlayerFocusColor provides MaterialTheme.colorScheme.primary,
        LocalVideoPlayerStateData provides VideoPlayerStateData(
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            isError = isError,
            exception = exception,
            showBackToHistory = showBackToHistory,
            pgcClipTip = pgcClipTip,
        ),
        LocalVideoPlayerDebugInfoData provides VideoPlayerDebugInfoData(
            debugInfo = { videoPlayer.debugInfo }
        ),
        LocalPlayerDpad provides dpad,
        LocalPlayerReduceMotion provides reduceMotion,
        LocalSponsorSkipFlickerGate provides sponsorFlickerGate,
    ) {
        PlayerSeekDataProvider(videoPlayer) {
            when {
                // 画中画：只画画面本身，控制层 / 字幕 / 提示都收起（系统小窗自带展开与关闭）
                isInPictureInPictureMode -> Box(
                    modifier = modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    videoSurface()
                }

                isTv -> TvController(
                    modifier = modifier,
                    controller = controller,
                    ownerName = ownerName,
                    watchingCountText = watchingCountText,
                    onOpenComments = onOpenComments,
                    onSubmitSponsorSegment = onSubmitSponsorSegment,
                    showRemoteControlHint = showRemoteControlHint,
                    onRemoteControlHintDismiss = onRemoteControlHintDismiss,
                    onEnterPictureInPicture = onEnterPictureInPicture,
                    actions = extraActions,
                    content = videoSurface,
                )

                else -> TouchController(
                    modifier = modifier,
                    controller = controller,
                    isTablet = isTablet,
                    watchingCountText = watchingCountText,
                    isFullScreen = isFullScreen,
                    onEnterFullScreen = onEnterFullScreen,
                    onExitFullScreen = onExitFullScreen,
                    onEmbeddedMore = onEmbeddedMore,
                    onShare = onShare,
                    onDownload = onDownload,
                    onSubmitSponsorSegment = onSubmitSponsorSegment,
                    onEnterPictureInPicture = onEnterPictureInPicture,
                    content = videoSurface,
                    zoomState = if (zoomEnabled) videoZoomState else null,
                    actions = extraActions,
                    placement = panelPlacement,
                    danmakuView = danmakuView,
                )
            }
        }
    }
}

/** 缓冲中重复跳同一区间的间隔：跳到片段末尾仍卡住时，过这么久再试一次 */
private const val AUTO_SKIP_RETRY_MS = 4_000L

/** 同一个自动跳转目标最多重试几次，避免在上游给不出数据的位置无限 seek */
private const val MAX_AUTO_SKIP_RETRIES = 3

/**
 * 「已续播，可确认从头播放」提示的停留时间：沿用提示原有的 5 秒。
 * 起播时已经接着历史进度在播了，这段时间里不给任何操作就当继续看，不打断播放。
 */
private const val RESUME_TIP_MILLIS = 5_000L

/** 片头片尾提示的停留时间 */
private const val CLIP_TIP_MILLIS = 8_000L

/** 「总是跳」：过了片段末尾这么多秒才算离开 */
private const val CLIP_LEAVE_SECONDS = 10

/**
 * 自动跳过之后的重试。
 *
 * 跳过片段是靠 seek 到片段末尾实现的；如果那个位置上游给不出数据，播放器会一直缓冲，
 * 界面就停在转圈上、也永远等不到「恢复播放后重新判定」。这里记住自己跳过的目标，
 * 缓冲中进度迟迟没到目标就重跳一次。只重跳自己发起的跳转：用户手动 seek 过就作废，
 * 不然用户往回拖进片段区间时会被强行拉走。
 */
private class AutoSkipRetryState {
    private var targetMs = 0L
    private var skippedAtMs = 0L
    private var retries = 0

    fun onAutoSkip(target: Long, nowMs: Long) {
        targetMs = target
        skippedAtMs = nowMs
        retries = 0
    }

    /** 用户自己跳转过（含「回到上次进度」）：不再自动重跳 */
    fun clear() {
        targetMs = 0L
        retries = 0
    }

    /** 需要重跳时返回 (目标位置, 第几次)，并把计时推后 */
    fun retryTarget(positionMs: Long, buffering: Boolean, nowMs: Long): Pair<Long, Int>? {
        if (targetMs <= 0L) return null
        // 已经播过目标位置：这次跳过生效了，不再管
        if (positionMs >= targetMs - 1_000L) {
            clear()
            return null
        }
        // 还在正常播放时不重跳，只有缓冲卡住了才认为是 seek 落空
        if (!buffering) return null
        if (nowMs - skippedAtMs < AUTO_SKIP_RETRY_MS) return null
        if (retries >= MAX_AUTO_SKIP_RETRIES) {
            clear()
            return null
        }
        retries++
        skippedAtMs = nowMs
        return targetMs to retries
    }
}

/** 进度轮询结果，供心跳、弹幕等回调读取；不参与 Compose 快照。 */
private class PlayerProgressSnapshot {
    @Volatile
    var position: Long = 0L

    @Volatile
    var duration: Long = 0L
}

/**
 * 播放进度只在这个子树里更新：100ms 一次的进度变化只会重组读取
 * [LocalVideoPlayerSeekData] 的控制层，不再让整个播放页跟着重组。
 */
@Composable
private fun PlayerSeekDataProvider(
    videoPlayer: AbstractVideoPlayer,
    content: @Composable () -> Unit,
) {
    val seekData = remember { VideoPlayerSeekData() }
    LaunchedEffect(videoPlayer, seekData) {
        while (true) {
            seekData.position = videoPlayer.currentPosition.coerceAtLeast(0L)
            seekData.duration = videoPlayer.duration.coerceAtLeast(0L)
            seekData.bufferedPercentage = videoPlayer.bufferedPercentage
            delay(100)
        }
    }
    CompositionLocalProvider(
        LocalVideoPlayerSeekData provides seekData,
        content = content,
    )
}

/** 只处理片头/片尾，忽略 HE、多视图、广告等其他 Clip 类型；时间区间无效时也不处理。 */
private fun ClipInfo.isSkippable(): Boolean =
    (clipType == ClipType.Op || clipType == ClipType.Ed) && end > start

private fun ClipInfo.covers(second: Int): Boolean = isSkippable() && second in start until end

/** 控制层共用的播放器操作（由 [BvPlayerScreen] 组装，触摸端和电视端共用）。 */
internal class PlayerController(
    val videoPlayer: AbstractVideoPlayer,
    val menuState: PlayerMenuState,
    val play: () -> Unit,
    /** 暂停并上报心跳。 */
    val pause: () -> Unit,
    /** 跳转到指定进度（同时同步弹幕）。 */
    val seekTo: (Long) -> Unit,
    /** 放弃续播，从头播放（提示期间用户确认）。 */
    val playFromStart: () -> Unit,
    /** 跳过正在播的片头或片尾。 */
    val skipPgcClip: () -> Unit,
    /** 上报心跳后切换到选集里的另一项。 */
    val playNewVideo: (VideoListItem) -> Unit,
    /** 上报心跳后退出播放器。 */
    val exit: () -> Unit,
    /** 临时倍速（长按画面 / 长按确认键）；null 恢复为当前倍速。不写入设置。 */
    val setTemporarySpeed: (Float?) -> Unit,
)

private fun DanmakuConfig.withStyle(style: PlayerDanmakuStyle): DanmakuConfig = copy(
    fontWeight = if (style.bold) DanmakuFontWeight.Bold else DanmakuFontWeight.Normal,
    strokeWidthPx = style.strokeWidth,
    lineHeight = style.lineHeight,
    mergeDuplicates = style.mergeDuplicates,
    showAdvanced = style.showAdvanced,
)

/** 在测量阶段计算视频基础尺寸，等宽 / 等高 / 裁剪铺满允许画面超出容器。 */
private fun resolveVideoBaseSize(
    maxWidth: Float,
    maxHeight: Float,
    aspectRatio: Float,
    setting: VideoAspectRatio,
    videoPixels: Size,
): Size {
    val ratio = aspectRatio.takeIf { it > 0f && it.isFinite() } ?: (16f / 9f)
    val fit = if (maxWidth / maxHeight > ratio) {
        Size(maxHeight * ratio, maxHeight)
    } else {
        Size(maxWidth, maxWidth / ratio)
    }
    return when (setting) {
        VideoAspectRatio.EqualWidth -> Size(maxWidth, maxWidth / ratio)
        VideoAspectRatio.EqualHeight -> Size(maxHeight * ratio, maxHeight)
        VideoAspectRatio.Stretch -> Size(maxWidth, maxHeight)
        VideoAspectRatio.Crop -> if (maxWidth / maxHeight > ratio) {
            Size(maxWidth, maxWidth / ratio)
        } else {
            Size(maxHeight * ratio, maxHeight)
        }

        VideoAspectRatio.Original -> videoPixels.takeIf {
            it.width > 0f && it.height > 0f && it.width <= maxWidth && it.height <= maxHeight
        } ?: fit

        else -> fit
    }
}
