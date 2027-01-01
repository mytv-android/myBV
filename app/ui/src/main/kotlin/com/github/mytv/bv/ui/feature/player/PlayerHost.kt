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
import androidx.lifecycle.LifecycleOwner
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
import kotlinx.coroutines.Job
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
    /**
     * 画中画：全屏播放页和详情页内嵌播放器都打开。设备不支持时没有入口；与「后台听」互斥，
     * 开着后台听时不自动进入、不显示入口。小窗参数、进小窗前后的暂停衔接都由这里统一处理。
     */
    enablePictureInPicture: Boolean = false,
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

    // 后台听：仅触屏端设置里提供；开启时切后台 / 熄屏不暂停，交由前台媒体服务维持音频输出
    val backgroundAudioEnabled = remember { !isTv && Prefs.backgroundAudio }
    val activity = remember(context) { context.findActivity() }
    // 画中画：设备不支持时没有入口；与后台听互斥（开着后台听时不自动进入、不登记小窗）
    val pipSupported = remember(context) { PictureInPicture.isSupported(context) }
    val pipEnabled = enablePictureInPicture && pipSupported && !backgroundAudioEnabled
    // 设置里的「自动进入画中画」：关闭后按 Home 只暂停，仍可从「更多」里手动进入小窗
    val autoPipEnabled = remember { Prefs.autoPictureInPicture }
    // 播放状态只用来维护画中画小窗参数（比例、播放 / 暂停动作、要不要自动进入），不参与播放器内部逻辑
    var playerIsPlaying by remember { mutableStateOf(false) }
    // 正在缓冲。触摸端起播前的缓冲里 onReady 之后会自动起播，但这时 playWhenReady 还是 false
    var playerIsBuffering by remember { mutableStateOf(false) }
    // 进画中画前后的暂停衔接，见下面的生命周期处理
    val pipEnter = remember(videoPlayer) { PipEnterTracker() }

    // 立即暂停视频。小窗随后真的来了的话，由 onModeChanged 接着播
    val pauseNow: () -> Unit = remember(videoPlayer, pipEnabled) {
        {
            pipEnter.pauseJob?.cancel()
            pipEnter.resumeOnEnter = pipEnabled && videoPlayer.playWhenReady
            videoPlayer.pause()
        }
    }
    // 「本来要播」：正在播，或者缓冲完会接着播（触摸端起播前的缓冲也算）
    val wantsToPlay: () -> Boolean = remember(videoPlayer, isTv) {
        { videoPlayer.playWhenReady || (!isTv && playerIsBuffering) }
    }
    // 不在前台时是否还该继续播：开着后台听、已经在小窗里、或者正等着进小窗
    val backgroundPlaybackWanted: () -> Boolean = remember(videoPlayer, pipEnabled, backgroundAudioEnabled) {
        {
            backgroundAudioEnabled ||
                PictureInPicture.isInPictureInPictureMode ||
                PictureInPicture.isEnterRequested ||
                pipEnter.pauseJob?.isActive == true
        }
    }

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

    // 离开前台时暂停视频（弹幕引擎通过 isPlayingProvider 跟随，无需单独暂停）。
    //
    // 进画中画是个例外：onPause 在前、onPictureInPictureModeChanged 在后（Android 12+ 要等小窗动画走完），
    // 这一下就暂停的话小窗里先是静止画面。所以能确定要进小窗时先不暂停：
    //   - App 已经把进入请求交给了系统（手动点了「画中画」，或用户按 Home 时由 onUserLeaving 发起，
    //     即 isEnterRequested）；
    //   - Android 12+ 的自动进入没有预告：开着「自动进入画中画」就先等一小会儿，等不到回调再补暂停。
    // 小窗被关掉 / 整个界面退到后台（onStop）时一定要暂停，不能只看 onPause 时的小窗状态。
    DisposableEffect(lifecycleOwner, videoPlayer, pauseNow) {
        val keepPlaying: (waitMs: Long) -> Unit = { waitMs ->
            pipEnter.resumeOnEnter = false
            pipEnter.pauseJob?.cancel()
            pipEnter.pauseJob = scope.launch {
                delay(waitMs)
                // 等不到小窗：只是普通地离开了前台，照常暂停
                if (!PictureInPicture.isInPictureInPictureMode) pauseNow()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    when {
                        backgroundAudioEnabled -> {
                            // 后台听：熄屏 / 切后台继续输出音频
                        }

                        PictureInPicture.isInPictureInPictureMode -> {
                            // 已经在画中画小窗里：保持播放
                        }

                        // 只是这个页面退到了后面（跳去了别的页面），Activity 还在前台：不会进小窗
                        (activity as? LifecycleOwner)?.lifecycle?.currentState
                            ?.isAtLeast(Lifecycle.State.RESUMED) == true -> pauseNow()

                        pipEnabled && wantsToPlay() && PictureInPicture.isEnterRequested ->
                            keepPlaying(PIP_ENTER_REQUEST_TIMEOUT_MS)

                        pipEnabled && wantsToPlay() && autoPipEnabled && !isTv && playerIsPlaying &&
                                PictureInPicture.autoEnterBySystem ->
                            keepPlaying(PIP_ENTER_WAIT_MS)

                        else -> pauseNow()
                    }
                }

                Lifecycle.Event.ON_STOP -> if (pipEnabled && !backgroundAudioEnabled) pauseNow()

                Lifecycle.Event.ON_RESUME -> {
                    pipEnter.pauseJob?.cancel()
                    pipEnter.resumeOnEnter = false
                    // 加载途中离开前台、自动播放被打断过的：回到前台接着播（用户没说要停）
                    if (pipEnter.resumeOnReturn) {
                        pipEnter.resumeOnReturn = false
                        videoPlayer.start()
                    }
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 画中画：登记小窗回调，随播放状态更新小窗比例与播放 / 暂停动作；开着「自动进入画中画」时，
    // 播放中按 Home 直接进小窗（Android 12+ 交给系统，更早的系统或起播等待 / 缓冲中由下面的
    // onUserLeaving 自己发起；电视端不自动进，只提供控制栏里的显式入口）。
    // 只有最新登记的播放页说了算：页面切换动画期间新旧两个播放页同时在组合里，旧的那个晚退出，
    // 不能把新页面刚设好的小窗参数清掉。
    if (pipEnabled) {
        // 「画中画」入口（播放器「更多」面板、详情页「更多」）和自动进入共用：小窗比例按视频尺寸，
        // 带着播放 / 暂停动作；返回系统是否收下了请求
        val enterPictureInPicture: () -> Boolean = {
            activity?.let {
                PictureInPicture.enter(
                    activity = it,
                    width = videoPlayer.videoWidth,
                    height = videoPlayer.videoHeight,
                    isPlaying = videoPlayer.isPlaying,
                )
            } == true
        }

        DisposableEffect(videoPlayer) {
            PictureInPicture.attach(
                owner = videoPlayer,
                enter = { enterPictureInPicture() },
                // 系统没接管「按 Home 进小窗」时来问（Android 11 及以下的 onUserLeaveHint；Android 12+ 里
                // 起播等待 / 缓冲中按了 Home，自动进入没生效时的 onPictureInPictureRequested）：
                // 开着「自动进入画中画」且本来要播，就由 App 自己发起
                onUserLeaving = { autoPipEnabled && !isTv && wantsToPlay() && enterPictureInPicture() },
                onModeChanged = { isInPictureInPictureMode ->
                    pipEnter.pauseJob?.cancel()
                    // 之前已经被 onPause 暂停过的（比如小窗回调来得比宽限期还晚），进了小窗接着播
                    if (isInPictureInPictureMode && pipEnter.resumeOnEnter) videoPlayer.start()
                    pipEnter.resumeOnEnter = false
                },
                // 小窗里的播放 / 暂停按钮：只控制画面，界面状态由播放器监听器回传
                onTogglePlayback = {
                    if (videoPlayer.isPlaying) videoPlayer.pause() else videoPlayer.start()
                },
            )
            onDispose { PictureInPicture.detach(videoPlayer, activity) }
        }

        LaunchedEffect(
            videoPlayer,
            playerIsPlaying,
            playerVm.currentVideoWidth,
            playerVm.currentVideoHeight,
            PictureInPicture.isInPictureInPictureMode,
        ) {
            val act = activity ?: return@LaunchedEffect
            PictureInPicture.syncParams(
                owner = videoPlayer,
                activity = act,
                width = videoPlayer.videoWidth,
                height = videoPlayer.videoHeight,
                isPlaying = playerIsPlaying,
                autoEnter = playerIsPlaying &&
                        autoPipEnabled &&
                        !PictureInPicture.isInPictureInPictureMode &&
                        !isTv,
            )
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
                    isInPictureInPictureMode = pipEnabled && PictureInPicture.isInPictureInPictureMode,
                    onEnterPictureInPicture = if (pipEnabled) PictureInPicture.enterAction else null,
                    onPlaybackStateChange = { isPlaying, isBuffering ->
                        playerIsPlaying = isPlaying
                        playerIsBuffering = isBuffering
                        // 加载途中用户已经离开了前台（比如点开视频马上按 Home）：加载完的自动播放不能在后台出声。
                        // 回到页面时接着播，见 ON_RESUME
                        if (isPlaying &&
                            !backgroundPlaybackWanted() &&
                            (activity as? LifecycleOwner)?.lifecycle?.currentState
                                ?.isAtLeast(Lifecycle.State.RESUMED) != true
                        ) {
                            pipEnter.resumeOnReturn = true
                            pauseNow()
                        }
                    },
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

/** 进画中画前后的暂停衔接（不参与组合）。 */
private class PipEnterTracker {
    /** 这次 onPause 被暂停了、而小窗随后到来时要接着播 */
    var resumeOnEnter = false

    /** 等小窗回调的定时器；回调到了 / 回到前台就作废 */
    var pauseJob: Job? = null

    /** 不在前台时把「加载完自动播放」按下了：回到页面时接着播 */
    var resumeOnReturn = false
}

/**
 * Android 12+ 开着「自动进入画中画」时，onPause 之后等小窗回调的宽限期：
 * 小窗动画走完才回调，慢的机器要 1 秒多；等不到就当普通地离开了前台，补一次暂停。
 */
private const val PIP_ENTER_WAIT_MS = 2_500L

/** 已经确定要进小窗（isEnterRequested）后的兜底：等这么久还没进小窗就照常暂停。 */
private const val PIP_ENTER_REQUEST_TIMEOUT_MS = 5_000L
