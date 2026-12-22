package com.github.mytv.bv.ui.feature.player

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.ThemeSource
import com.github.mytv.bv.network.SponsorBlockApi
import com.github.mytv.bv.network.SponsorBlockConfig
import com.github.mytv.bv.player.AbstractVideoPlayer
import com.github.mytv.bv.player.danmaku.DanmakuView
import com.github.mytv.bv.player.entity.LocalVideoPlayerConfigData
import com.github.mytv.bv.player.entity.LocalVideoPlayerDanmakuMasksData
import com.github.mytv.bv.player.entity.LocalVideoPlayerHistoryData
import com.github.mytv.bv.player.entity.LocalVideoPlayerInteractiveData
import com.github.mytv.bv.player.entity.LocalVideoPlayerLoadStateData
import com.github.mytv.bv.player.entity.LocalVideoPlayerLogsData
import com.github.mytv.bv.player.entity.LocalVideoPlayerPaymentData
import com.github.mytv.bv.player.entity.LocalVideoPlayerSeekThumbData
import com.github.mytv.bv.player.entity.LocalVideoPlayerVideoInfoData
import com.github.mytv.bv.player.entity.LocalVideoPlayerVideoShotData
import com.github.mytv.bv.player.entity.VideoListInteractiveNode
import com.github.mytv.bv.player.entity.VideoListItemData
import com.github.mytv.bv.player.entity.VideoPlayerConfigData
import com.github.mytv.bv.player.entity.VideoPlayerInteractiveData
import com.github.mytv.bv.player.entity.VideoPlayerDanmakuMasksData
import com.github.mytv.bv.player.entity.VideoPlayerHistoryData
import com.github.mytv.bv.player.entity.VideoPlayerLoadStateData
import com.github.mytv.bv.player.entity.VideoPlayerLogsData
import com.github.mytv.bv.player.entity.VideoPlayerPaymentData
import com.github.mytv.bv.player.entity.VideoPlayerSeekThumbData
import com.github.mytv.bv.player.entity.VideoPlayerVideoInfoData
import com.github.mytv.bv.player.entity.VideoPlayerVideoShotData
import com.github.mytv.bv.player.ui.BvPlayerScreen
import com.github.mytv.bv.player.ui.PlayerPanelPlacement
import com.github.mytv.bv.repository.DanmakuRuleStore
import com.github.mytv.bv.ui.designsystem.adaptive.LocalWindowFold
import com.github.mytv.bv.ui.designsystem.adaptive.rememberFoldPanes
import com.github.mytv.bv.ui.designsystem.theme.BvTheme
import com.github.mytv.bv.ui.designsystem.theme.CoverSeedCache
import com.github.mytv.bv.ui.designsystem.theme.CoverTheme
import com.github.mytv.bv.ui.designsystem.theme.LocalThemePrefs
import com.github.mytv.bv.ui.feature.verify.GeetestTvVerifyDialog
import com.github.mytv.bv.ui.feature.verify.GeetestVerifyDialogHost
import com.github.mytv.bv.util.Incognito
import com.github.mytv.bv.util.PlayerPanelPrefs
import com.github.mytv.bv.util.PgcPrefs
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.SleepTimer
import com.github.mytv.bv.ui.PreferenceWrites
import com.github.mytv.bv.viewmodel.VideoPlayerV3ViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * 播放器宿主（第 9.4 节）：提供旧播放页提供的全部 `LocalVideoPlayer*Data`，
 * 回调照抄旧电视 VideoPlayerV3Screen（弹幕总开关照抄旧手机 onToggleDanmaku），
 * 外层包 `BvTheme(forceDark = true) { CoverTheme(cover, forceDark = true) { … } }`。
 *
 * 播放内核由调用方创建并传入（[videoPlayer]），离开组合时由 `BvVideoPlayer` 释放；
 * 弹幕引擎 View 由调用方创建并传入（[danmakuView]），离开组合时释放。
 *
 * @param onLoadNewVideo 选集面板切换分 P / 剧集；默认照抄旧电视版直接让 ViewModel 播放
 */
@Composable
internal fun BvPlayerHost(
    playerVm: VideoPlayerV3ViewModel,
    videoPlayer: AbstractVideoPlayer,
    danmakuView: DanmakuView?,
    cover: String?,
    isTv: Boolean,
    isTablet: Boolean,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    isFullScreen: Boolean = true,
    onEnterFullScreen: () -> Unit = {},
    onExitFullScreen: () -> Unit = {},
    ownerName: String = "",
    onOpenComments: (() -> Unit)? = null,
    onEmbeddedMore: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    showRemoteControlHint: Boolean = false,
    onRemoteControlHintDismiss: () -> Unit = {},
    onLoadNewVideo: ((VideoListItemData) -> Unit)? = null,
    /** 画中画窗口里只保留画面，收起控制层与浮层 */
    isInPictureInPictureMode: Boolean = false,
    /** 「画中画」入口；为 null 时不显示（设备不支持 / 内嵌播放器） */
    onEnterPictureInPicture: (() -> Unit)? = null,
    /** 播放状态变化，供调用方更新画中画小窗参数 */
    onPlaybackStateChange: ((Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themePrefs = LocalThemePrefs.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnLoadNewVideo by rememberUpdatedState(onLoadNewVideo)

    // Prefs 读取是 runBlocking 的 DataStore 访问：只在进入播放页时读一次，
    // 避免播放状态每次变化都阻塞主线程
    val incognitoMode = remember { Incognito.enabled }
    val playerLongPressAction = remember { Prefs.playerLongPressAction }
    // 播放面板里新增的偏好：界面先变，落盘排队写
    var panelSettings by remember { mutableStateOf(PlayerPanelPrefs.panel) }
    val pgcClipSkip = remember { PgcPrefs.clipSkip }
    val skipSponsorSegments = remember { Prefs.skipSponsorSegments }
    val showPlayerLogs = remember { Prefs.showPlayerLogs }
    val showProgressBar = remember { Prefs.playerProgressBarEnabled }
    var showDebugInfo by remember { mutableStateOf(Prefs.showDebugInfo) }
    var sponsorSubmission by remember { mutableStateOf<SponsorSubmissionRequest?>(null) }
    val canSubmitSponsorSegment = SponsorBlockConfig.SUBMISSION_AVAILABLE &&
        playerVm.playingAid > 0L && playerVm.playingEpid == 0 && playerVm.currentCid > 0L &&
        !playerVm.isPreviewPlayback && !playerVm.isInteractivePlayback
    val onSubmitSponsorSegment: ((Long, Long) -> Unit)? = if (canSubmitSponsorSegment) {
        { positionMs, durationMs ->
            sponsorSubmission = SponsorSubmissionRequest(
                aid = playerVm.playingAid,
                cid = playerVm.currentCid,
                positionMs = positionMs,
                durationMs = durationMs,
                currentPositionMs = { videoPlayer.currentPosition.coerceAtLeast(0L) },
            )
        }
    } else {
        null
    }
    // 渲染方式进播放页时读一次；切换它只影响画面 View，不需要重建播放内核
    val videoRenderMode = remember { Prefs.videoRenderMode }
    // 播放器自身的音量：内核创建时已按它设好，菜单里调节后同步这里并回写 Prefs
    var playerVolume by remember { mutableStateOf(Prefs.playerVolume) }

    val extras = rememberPlayerExtras(playerVm, videoPlayer)
    val ruleStore: DanmakuRuleStore = koinInject()
    val danmakuRules by ruleStore.state.collectAsState()

    val pipEnabled = onEnterPictureInPicture != null
    // 后台听：仅触屏端设置里提供；开启时切后台 / 熄屏不暂停，交由前台媒体服务维持音频输出
    val backgroundAudioEnabled = remember { !isTv && Prefs.backgroundAudio }
    // 进画中画前系统也会先发 onPause：这时不能暂停，否则小窗里是静止画面。
    // 更常见的是 onPause 早于 onPictureInPictureModeChanged，先记下「本来在播」，进小窗后再补一次播放。
    var pausedForPipEnter by remember { mutableStateOf(false) }

    DisposableEffect(backgroundAudioEnabled, videoPlayer) {
        if (backgroundAudioEnabled) BackgroundAudio.attach(context, videoPlayer)
        onDispose {
            if (backgroundAudioEnabled) BackgroundAudio.detach(context, videoPlayer)
        }
    }

    LaunchedEffect(backgroundAudioEnabled, playerVm.title, playerVm.partTitle) {
        if (backgroundAudioEnabled) {
            BackgroundAudio.updateMetadata(playerVm.title, playerVm.partTitle)
        }
    }

    LaunchedEffect(backgroundAudioEnabled, videoPlayer) {
        if (!backgroundAudioEnabled) return@LaunchedEffect
        while (true) {
            BackgroundAudio.updatePlayback(
                playing = videoPlayer.isPlaying,
                positionMs = videoPlayer.currentPosition.coerceAtLeast(0L),
                durationMs = videoPlayer.duration.coerceAtLeast(0L),
            )
            delay(500)
        }
    }

    // 旧播放页 onPause：暂停视频（弹幕引擎通过 isPlayingProvider 跟随，无需单独暂停）
    DisposableEffect(lifecycleOwner, videoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    when {
                        backgroundAudioEnabled -> {
                            // 后台听：熄屏 / 切后台继续输出音频
                        }

                        pipEnabled && PictureInPicture.isInPictureInPictureMode -> {
                            // 已经在画中画小窗里：保持播放
                        }

                        else -> {
                            pausedForPipEnter = pipEnabled && videoPlayer.isPlaying
                            videoPlayer.pause()
                        }
                    }
                }

                // 小窗被关掉 / 整个界面退到后台：一定要暂停，不能只看 onPause 时的画中画状态
                Lifecycle.Event.ON_STOP -> if (pipEnabled && !backgroundAudioEnabled) {
                    videoPlayer.pause()
                    pausedForPipEnter = false
                }

                Lifecycle.Event.ON_RESUME -> pausedForPipEnter = false

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 进入画中画后，把「onPause 时提前暂停」的那一次接上继续播放
    DisposableEffect(videoPlayer, pipEnabled) {
        if (pipEnabled) {
            PictureInPicture.onModeChanged = { isInPictureInPictureMode ->
                if (isInPictureInPictureMode && pausedForPipEnter) {
                    pausedForPipEnter = false
                    videoPlayer.start()
                }
            }
        }
        onDispose {
            if (pipEnabled) PictureInPicture.onModeChanged = null
        }
    }

    // 第 6.5 节「跟随内容」：开始播放一个视频时用它的封面色作为全局种子色
    LaunchedEffect(cover, themePrefs.source) {
        if (themePrefs.source != ThemeSource.Content || cover.isNullOrEmpty()) return@LaunchedEffect
        val seed = CoverSeedCache.get(context, cover) ?: return@LaunchedEffect
        Prefs.setContentSeed(seed)
    }

    BvTheme(forceDark = true, controlSystemBars = isFullScreen) {
        CoverTheme(cover, forceDark = true) {
            CompositionLocalProvider(
                LocalVideoPlayerSeekThumbData provides VideoPlayerSeekThumbData(
                    idleIcon = playerVm.playerIconIdle,
                    movingIcon = playerVm.playerIconMoving
                ),
                LocalVideoPlayerVideoInfoData provides VideoPlayerVideoInfoData(
                    width = playerVm.currentVideoWidth,
                    height = playerVm.currentVideoHeight,
                    codec = playerVm.currentVideoCodec.name,
                    title = playerVm.title,
                    partTitle = playerVm.partTitle,
                ),
                LocalVideoPlayerLogsData provides VideoPlayerLogsData(
                    logs = playerVm.logs
                ),
                LocalVideoPlayerHistoryData provides VideoPlayerHistoryData(
                    lastPlayed = playerVm.lastPlayed,
                ),
                LocalVideoPlayerPaymentData provides VideoPlayerPaymentData(
                    needPay = playerVm.needPay,
                    epid = playerVm.epid,
                    isPreviewPlayback = playerVm.isPreviewPlayback,
                    showPreviewTip = playerVm.showPreviewTip,
                ),
                LocalVideoPlayerInteractiveData provides VideoPlayerInteractiveData(
                    isInteractive = playerVm.isInteractivePlayback,
                    showDialog = playerVm.showInteractiveOptionDialog,
                    options = playerVm.interactiveOptions,
                ),
                LocalVideoPlayerLoadStateData provides VideoPlayerLoadStateData(
                    loadState = playerVm.loadState,
                    errorMessage = playerVm.errorMessage,
                ),
                LocalVideoPlayerConfigData provides VideoPlayerConfigData(
                    availableResolutions = playerVm.availableQuality,
                    availableVideoCodec = playerVm.availableVideoCodec,
                    availableAudio = playerVm.availableAudio,
                    availableSubtitleTracks = playerVm.availableSubtitle,
                    availableVideoList = playerVm.availableVideoList,
                    currentVideoCid = playerVm.currentCid,
                    currentResolution = playerVm.currentQuality,
                    currentVideoCodec = playerVm.currentVideoCodec,
                    currentVideoAspectRatio = playerVm.currentVideoAspectRatio,
                    currentVideoSpeed = playerVm.currentPlaySpeed,
                    currentAudio = playerVm.currentAudio,
                    currentDanmakuEnabled = playerVm.currentDanmakuEnabled,
                    currentDanmakuEnabledList = playerVm.currentDanmakuTypes,
                    currentDanmakuScale = playerVm.currentDanmakuScale,
                    currentDanmakuOpacity = playerVm.currentDanmakuOpacity,
                    currentDanmakuArea = playerVm.currentDanmakuArea,
                    currentDanmakuMask = playerVm.currentDanmakuMask,
                    currentDanmakuLaneDensity = playerVm.currentDanmakuLaneDensity,
                    currentDanmakuRollingDurationFactor = playerVm.currentDanmakuRollingDurationFactor,
                    currentDanmakuFilterLevel = playerVm.currentDanmakuFilterLevel,
                    currentSubtitleId = playerVm.currentSubtitleId,
                    currentSubtitleData = playerVm.currentSubtitleData,
                    currentSubtitleFontSize = playerVm.currentSubtitleFontSize,
                    currentSubtitleBackgroundOpacity = playerVm.currentSubtitleBackgroundOpacity,
                    currentSubtitleBottomPadding = playerVm.currentSubtitleBottomPadding,
                    currentPlayMode = playerVm.currentPlayMode,
                    incognitoMode = incognitoMode,
                    longPressAction = playerLongPressAction,
                    longPressSpeed = panelSettings.longPressSpeed,
                    clipInfoList = playerVm.clipInfoList,
                    pgcClipSkip = pgcClipSkip,
                    skipSponsorSegments = skipSponsorSegments,
                    sponsorSegments = playerVm.currentPlayerSponsorSegments,
                    highEnergyCurve = playerVm.highEnergyCurve,
                    showPlayerLogs = showPlayerLogs,
                    showDebugInfo = showDebugInfo,
                    showProgressBar = showProgressBar,
                    currentVideoRenderMode = videoRenderMode,
                    currentVideoVolume = playerVolume,
                    panel = panelSettings,
                    availableAudioLanguages = playerVm.availableAudioLanguages,
                    currentAudioLanguage = playerVm.currentAudioLanguage,
                    danmakuFilter = danmakuRules.filter,
                    danmakuList = playerVm.danmakuList,
                    currentSecondarySubtitleId = playerVm.currentSecondarySubtitleId,
                    currentSecondarySubtitleData = playerVm.currentSecondarySubtitleData,
                    subtitleOffsetMs = playerVm.subtitleOffsetMs,
                    subtitleError = playerVm.subtitleError,
                ),
                LocalVideoPlayerDanmakuMasksData provides VideoPlayerDanmakuMasksData(
                    danmakuMasks = playerVm.danmakuMasks,
                ),
                LocalVideoPlayerVideoShotData provides VideoPlayerVideoShotData(
                    videoShot = playerVm.videoShot,
                ),
            ) {
                // 风控验证弹窗：电视端用遥控器滑块对话框，触屏端用极验 SDK 对话框
                if (isTv) {
                    if (playerVm.showGeetestDialog) {
                        GeetestTvVerifyDialog(
                            gt = playerVm.geetestGt,
                            challenge = playerVm.geetestChallenge,
                            onResult = { result ->
                                playerVm.onGeetestResult(
                                    result.challenge,
                                    result.validate,
                                    result.seccode
                                )
                            },
                            onDismiss = playerVm::onGeetestCancelled,
                        )
                    }
                } else {
                    GeetestVerifyDialogHost(
                        show = playerVm.showGeetestDialog,
                        gt = playerVm.geetestGt,
                        challenge = playerVm.geetestChallenge,
                        onResult = playerVm::onGeetestResult,
                        onCancelled = playerVm::onGeetestCancelled,
                    )
                }
                BvPlayerScreen(
                    videoPlayer = videoPlayer,
                    danmakuView = danmakuView,
                    isTv = isTv,
                    isTablet = isTablet,
                    onExit = onExit,
                    onSendHeartbeat = { time -> playerVm.uploadHistory(time) },
                    onClearBackToHistoryData = { playerVm.lastPlayed = 0 },
                    // 睡眠定时选了「等当前视频播完」：到这里就停，不再连播
                    onLoadNextVideo = { if (!SleepTimer.onVideoEnded()) playerVm.playNextVideo() },
                    onLoadNewVideo = { videoListItem ->
                        if (videoListItem is VideoListItemData) {
                            if (videoListItem is VideoListInteractiveNode) {
                                // 互动分支：走状态机切换（记录节点路径、跳到节点起始位置），
                                // 优先于页面自己的 override，避免重建选集列表破坏节点图
                                playerVm.playInteractiveOption(videoListItem)
                            } else {
                                val override = latestOnLoadNewVideo
                                if (override != null) {
                                    override(videoListItem)
                                } else {
                                    playerVm.partTitle = videoListItem.title
                                    playerVm.loadPlayUrl(
                                        avid = videoListItem.aid,
                                        cid = videoListItem.cid,
                                        epid = videoListItem.epid,
                                        seasonId = videoListItem.seasonId,
                                        continuePlayNext = true
                                    )
                                }
                            }
                        }
                    },
                    onResolutionChange = { resolution, afterChange ->
                        scope.launch(Dispatchers.Default) {
                            playerVm.playQuality(resolution)
                            afterChange()
                            withContext(Dispatchers.Main) { playerVm.currentQuality = resolution }
                        }
                    },
                    onCodecChange = { videoCodec, afterChange ->
                        playerVm.currentVideoCodec = videoCodec
                        scope.launch(Dispatchers.Default) {
                            playerVm.playQuality(playerVm.currentQuality, playerVm.currentVideoCodec)
                            afterChange()
                        }
                    },
                    onAudioChange = { audio, afterChange ->
                        playerVm.currentAudio = audio
                        scope.launch(Dispatchers.Default) {
                            playerVm.playQuality(audio = audio)
                            afterChange()
                        }
                    },
                    onAspectRatioChange = { aspectRatio ->
                        playerVm.currentVideoAspectRatio = aspectRatio
                    },
                    // 只管这次播放（连播下一集沿用）；关掉「只用于这次播放」时，默认倍速由 onPanelSettingsChange 写
                    onPlaySpeedChange = { speed ->
                        playerVm.currentPlaySpeed = speed
                    },
                    // 播放器音量与系统音量独立：播放内核已由 BvPlayerScreen 立即生效，这里只同步界面与设置
                    onVolumeChange = { volume ->
                        playerVolume = volume
                        PreferenceWrites.enqueueLatest("player-volume") { Prefs.playerVolume = volume }
                    },
                    onDanmakuEnabledChange = { enabled ->
                        playerVm.currentDanmakuEnabled = enabled
                        PreferenceWrites.enqueue { Prefs.defaultDanmakuEnabled = enabled }
                    },
                    onDanmakuSwitchChange = { enabledDanmakuTypes ->
                        val savedTypes = enabledDanmakuTypes.toList()
                        PreferenceWrites.enqueue { Prefs.defaultDanmakuTypes = savedTypes }
                        playerVm.currentDanmakuTypes.clear()
                        playerVm.currentDanmakuTypes.addAll(enabledDanmakuTypes)
                    },
                    onDanmakuSizeChange = { scale ->
                        PreferenceWrites.enqueueLatest("danmaku-scale") { Prefs.defaultDanmakuScale = scale }
                        playerVm.currentDanmakuScale = scale
                    },
                    onDanmakuOpacityChange = { opacity ->
                        PreferenceWrites.enqueueLatest("danmaku-opacity") { Prefs.defaultDanmakuOpacity = opacity }
                        playerVm.currentDanmakuOpacity = opacity
                    },
                    onDanmakuAreaChange = { area ->
                        PreferenceWrites.enqueueLatest("danmaku-area") { Prefs.defaultDanmakuArea = area }
                        playerVm.currentDanmakuArea = area
                    },
                    onDanmakuMaskChange = { mask ->
                        PreferenceWrites.enqueue { Prefs.defaultDanmakuMask = mask }
                        playerVm.currentDanmakuMask = mask
                    },
                    onDanmakuLaneDensityChange = { density ->
                        PreferenceWrites.enqueue { Prefs.defaultDanmakuLaneDensity = density }
                        playerVm.currentDanmakuLaneDensity = density
                    },
                    onDanmakuFilterLevelChange = { level ->
                        PreferenceWrites.enqueueLatest("danmaku-filter-level") { Prefs.defaultDanmakuFilterLevel = level }
                        playerVm.currentDanmakuFilterLevel = level
                    },
                    onSubtitleChange = { subtitle ->
                        playerVm.loadSubtitle(subtitle.id)
                    },
                    onSubtitleSizeChange = { size ->
                        PreferenceWrites.enqueueLatest("subtitle-size") { Prefs.defaultSubtitleFontSize = size }
                        playerVm.currentSubtitleFontSize = size
                    },
                    onSubtitleBackgroundOpacityChange = { opacity ->
                        PreferenceWrites.enqueueLatest("subtitle-background") { Prefs.defaultSubtitleBackgroundOpacity = opacity }
                        playerVm.currentSubtitleBackgroundOpacity = opacity
                    },
                    onSubtitleBottomPadding = { padding ->
                        PreferenceWrites.enqueueLatest("subtitle-bottom") { Prefs.defaultSubtitleBottomPadding = padding }
                        playerVm.currentSubtitleBottomPadding = padding
                    },
                    onPlayModeChange = { playMode ->
                        PreferenceWrites.enqueue { Prefs.defaultPlayMode = playMode }
                        playerVm.currentPlayMode = playMode
                    },
                    onShowDebugInfoChange = { show ->
                        showDebugInfo = show
                        PreferenceWrites.enqueue { Prefs.showDebugInfo = show }
                    },
                    isInPictureInPictureMode = isInPictureInPictureMode,
                    onEnterPictureInPicture = onEnterPictureInPicture,
                    onPlaybackStateChange = onPlaybackStateChange,
                    modifier = modifier,
                    isFullScreen = isFullScreen,
                    onEnterFullScreen = onEnterFullScreen,
                    onExitFullScreen = onExitFullScreen,
                    ownerName = ownerName,
                    watchingCountText = playerVm.onlineWatchingText,
                    onOpenComments = onOpenComments,
                    onEmbeddedMore = onEmbeddedMore,
                    onShare = onShare,
                    onDownload = onDownload,
                    onSubmitSponsorSegment = onSubmitSponsorSegment,
                    showRemoteControlHint = showRemoteControlHint,
                    onRemoteControlHintDismiss = onRemoteControlHintDismiss,
                    reduceMotion = themePrefs.reduceMotion,
                    onPanelSettingsChange = { settings ->
                        panelSettings = settings
                        PreferenceWrites.enqueueLatest("player-panel") { PlayerPanelPrefs.panel = settings }
                    },
                    onDanmakuDurationChange = { factor ->
                        PreferenceWrites.enqueueLatest("danmaku-duration") {
                            Prefs.defaultDanmakuRollingDurationFactor = factor
                        }
                        playerVm.currentDanmakuRollingDurationFactor = factor
                    },
                    extraActions = extras,
                    panelPlacement = rememberPanelPlacement(isTv),
                )
                PlayerExtrasHost(extras, isTv)
                sponsorSubmission?.let { request ->
                    SponsorSegmentSubmitDialog(
                        initialPositionMs = request.positionMs,
                        durationMs = request.durationMs,
                        currentPositionMs = request.currentPositionMs,
                        onSubmit = { start, end, category, duration ->
                            if (playerVm.playingAid != request.aid || playerVm.currentCid != request.cid) {
                                "视频已切换，请重新打开提交窗口"
                            } else {
                                videoPlayer.pause()
                                when (val result = playerVm.submitSponsorSegment(start, end, category, duration)) {
                                    is SponsorBlockApi.SubmissionResult.Success -> {
                                        Toast.makeText(
                                            context,
                                            R.string.sponsor_block_submit_success,
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        null
                                    }

                                    is SponsorBlockApi.SubmissionResult.Failure ->
                                        result.message ?: context.getString(R.string.sponsor_block_submit_failed)
                                }
                            }
                        },
                        onDismiss = { sponsorSubmission = null },
                    )
                }
                // 互动视频选项弹窗：节点播完弹出（Dialog 独立窗口，浮在播放器上）
                val interactiveData = LocalVideoPlayerInteractiveData.current
                if (interactiveData.isInteractive &&
                    interactiveData.showDialog &&
                    interactiveData.options.isNotEmpty()
                ) {
                    InteractiveOptionDialog(
                        options = interactiveData.options,
                        currentCid = playerVm.currentCid,
                        onSelectOption = playerVm::playInteractiveOption,
                        onDismiss = playerVm::dismissInteractiveOptionDialog,
                        onExit = onExit,
                    )
                }
            }
        }
    }
}

/** 触屏全屏时面板放哪：桌面半开放下半屏，左右分开放右屏，其余盖在画面右侧。 */
@Composable
private fun rememberPanelPlacement(isTv: Boolean): PlayerPanelPlacement {
    val fold = LocalWindowFold.current
    val panes = rememberFoldPanes()
    return when {
        isTv || fold == null || panes == null -> PlayerPanelPlacement.Overlay
        !panes.isUsable(if (panes.vertical) 300.dp else 200.dp) -> PlayerPanelPlacement.Overlay
        panes.vertical -> PlayerPanelPlacement.End(panes.first, panes.hinge, keepSplit = fold.occluding)
        else -> PlayerPanelPlacement.Bottom(panes.first, panes.hinge)
    }
}

private data class SponsorSubmissionRequest(
    val aid: Long,
    val cid: Long,
    val positionMs: Long,
    val durationMs: Long,
    val currentPositionMs: () -> Long,
)
