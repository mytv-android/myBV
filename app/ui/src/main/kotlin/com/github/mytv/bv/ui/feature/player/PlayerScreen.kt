package com.github.mytv.bv.ui.feature.player

import android.content.pm.ActivityInfo
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import dev.aaa1115910.biliapi.repositories.VideoDetailRepository
import dev.aaa1115910.biliapi.util.toBv
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.download.VideoDownloader
import com.github.mytv.bv.entity.proxy.ProxyArea
import com.github.mytv.bv.player.danmaku.DanmakuView
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.feature.video.CommentPicturePreviewerHost
import com.github.mytv.bv.ui.feature.video.EpisodeUrlPrefix
import com.github.mytv.bv.ui.feature.video.SeasonUrlPrefix
import com.github.mytv.bv.ui.feature.video.VideoUrlPrefix
import com.github.mytv.bv.ui.feature.video.rememberCommentPictures
import com.github.mytv.bv.ui.feature.video.shareVideo
import com.github.mytv.bv.ui.feature.video.show
import com.github.mytv.bv.ui.navigation.PlayerRoute
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.VideoPlayerV3ViewModel
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * 全屏播放页（PlayerRoute）：电视详情页的「播放」与其他入口都走这里；手机 / 平板上同样是全屏播放器。
 * 照抄旧 VideoPlayerV3Activity：创建播放内核、读取参数后 loadPlayUrl；离开时内核由 BvVideoPlayer 释放。
 */
@Composable
fun PlayerScreen(nav: NavController, route: PlayerRoute) {
    val playerVm: VideoPlayerV3ViewModel = koinViewModel()
    val commentVm: CommentViewModel = koinViewModel()
    val videoDetailRepository: VideoDetailRepository = koinInject()
    val downloader: VideoDownloader = koinInject()
    val profile = LocalDeviceProfile.current
    val isTv = profile.isTv
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current
    val activity = remember(context) { context.findActivity() }
    val pipSupported = remember(context) { PictureInPicture.isSupported(context) }
    // 后台听与画中画互斥：开启后台听时不提供画中画（不自动进入，也隐藏「更多」里的入口）
    val backgroundAudioEnabled = remember { !isTv && Prefs.backgroundAudio }
    val pipAllowed = pipSupported && !backgroundAudioEnabled
    // 设置里的「自动进入画中画」：关闭后按 Home 只暂停，仍可从「更多」里手动进入小窗
    val autoPipEnabled = remember { Prefs.autoPictureInPicture && !backgroundAudioEnabled }

    val videoPlayer = remember { createVideoPlayer(context) }
    // 自研弹幕引擎 View：每个播放页一个实例，交给 ViewModel 喂数据，离开页面时释放
    val danmakuView = remember { DanmakuView(context).also { playerVm.danmakuView = it } }
    val launchExtras = remember(route.aid) { PlayerLaunchExtras.get(route.aid) }

    var showRemoteHint by remember { mutableStateOf(isTv && !Prefs.showedRemoteControllerPanelDemo) }
    var showComments by rememberSaveable { mutableStateOf(false) }
    var showDownload by rememberSaveable { mutableStateOf(false) }
    // 播放状态只用于维护画中画小窗参数，不参与播放器内部逻辑
    var playerIsPlaying by remember { mutableStateOf(false) }
    val playerFocus = remember { FocusRequester() }
    val commentPictures = rememberCommentPictures()

    val exit: () -> Unit = {
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) nav.popBackStack()
    }

    // 分享当前在播的这一 P / 这一集：番剧优先用 ep 链接，只拿到 seasonId 时退到 ss 链接，
    // 都没有才用 av 号转 BV 号（ep 为 0 的番剧直接给 av 链接是打不开的）
    val onShare: () -> Unit = {
        val epid = playerVm.playingEpid
        val seasonId = playerVm.seasonId
        val url = when {
            epid != 0 -> EpisodeUrlPrefix + epid
            seasonId != 0 -> SeasonUrlPrefix + seasonId
            else -> VideoUrlPrefix + playerVm.playingAid.toBv()
        }
        shareVideo(context, playerVm.title, url)
    }
    val noQualityText = stringResource(R.string.video_detail_download_no_quality)
    val onDownload: () -> Unit = {
        // 清晰度列表为空时没有可选的档位，直接提示，别弹一个空列表
        if (playerVm.availableQuality.isEmpty()) {
            Toast.makeText(context, noQualityText, Toast.LENGTH_SHORT).show()
        } else {
            showDownload = true
        }
    }

    DisposableEffect(videoPlayer) {
        playerVm.videoPlayer = videoPlayer
        onDispose {
            if (playerVm.videoPlayer === videoPlayer) playerVm.videoPlayer = null
            videoPlayer.release()
        }
    }

    DisposableEffect(danmakuView) {
        onDispose {
            // release() 幂等；离开组合时才释放，窗口间搬移不释放
            danmakuView.release()
            if (playerVm.danmakuView === danmakuView) playerVm.danmakuView = null
        }
    }

    // 读取参数并开始播放（旧 VideoPlayerV3Activity.getParamsFromIntent）
    LaunchedEffect(videoPlayer) {
        val request = PlayRequest(
            aid = route.aid,
            cid = route.cid,
            title = route.title,
            partTitle = route.partTitle,
            epid = route.epid.takeIf { it != 0 },
            seasonId = route.seasonId.takeIf { it != 0 },
            fromSeason = route.fromSeason,
            subType = route.subType,
            startMs = route.played.toLong(),
            playerIconIdle = route.playerIconIdle,
            playerIconMoving = route.playerIconMoving,
        )
        playerVm.isVerticalVideo = route.isVerticalVideo
        playerVm.proxyArea = ProxyArea.entries.getOrElse(route.proxyArea) { ProxyArea.MainLand }
        commentVm.commentType = 1L
        commentVm.commentId = route.aid
        // 记忆播放：played 是上次的播放进度，起播即接着播；起播后提示可确认从头播放
        startPlayback(
            playerVm = playerVm,
            request = request,
            videoDetailRepository = videoDetailRepository,
        )
    }

    // 画中画：随播放状态更新小窗比例与播放 / 暂停动作；Android 12+ 播放中按 Home 直接进小窗
    // （电视端不自动进，只提供控制栏里的显式入口）
    LaunchedEffect(
        pipSupported,
        pipAllowed,
        playerIsPlaying,
        playerVm.currentCid,
        playerVm.currentQuality,
        PictureInPicture.isInPictureInPictureMode,
    ) {
        val act = activity
        if (!pipSupported || act == null) return@LaunchedEffect
        if (!pipAllowed) {
            // 后台听开启时禁用画中画：清掉可能残留的自动进入参数
            PictureInPicture.clear(act)
            return@LaunchedEffect
        }
        PictureInPicture.syncParams(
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

    DisposableEffect(videoPlayer, pipSupported, pipAllowed) {
        if (pipSupported && pipAllowed) {
            // 小窗里的播放 / 暂停按钮：只控制画面，界面状态由播放器监听器回传
            PictureInPicture.onTogglePlayback = {
                if (videoPlayer.isPlaying) videoPlayer.pause() else videoPlayer.start()
            }
        }
        onDispose {
            PictureInPicture.onTogglePlayback = null
            if (pipSupported) activity?.let { PictureInPicture.clear(it) }
        }
    }

    val pipActivity = activity
    val onEnterPip: (() -> Unit)? = if (pipAllowed && pipActivity != null) {
        {
            PictureInPicture.enter(
                activity = pipActivity,
                width = videoPlayer.videoWidth,
                height = videoPlayer.videoHeight,
                isPlaying = videoPlayer.isPlaying,
            )
        }
    } else {
        null
    }

    // 手机 / 平板：横屏（竖屏视频保持竖屏）+ 隐藏系统栏；离开时恢复
    if (!isTv) {
        DisposableEffect(activity, route.isVerticalVideo) {
            val window = activity?.window
            val original = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            val isPhoneDevice = configuration.smallestScreenWidthDp < 600
            if (activity != null && isPhoneDevice && !route.isVerticalVideo) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                controller?.show(WindowInsetsCompat.Type.systemBars())
                if (activity != null && isPhoneDevice && !route.isVerticalVideo) {
                    activity.requestedOrientation = original
                }
            }
        }
    }

    CommentPicturePreviewerHost(
        state = commentPictures,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .focusRequester(playerFocus)
        ) {
            BvPlayerHost(
                playerVm = playerVm,
                videoPlayer = videoPlayer,
                danmakuView = danmakuView,
                cover = launchExtras?.cover,
                isTv = isTv,
                isTablet = profile.layout == DeviceLayout.Tablet,
                onExit = exit,
                modifier = Modifier.fillMaxSize(),
                isFullScreen = true,
                onExitFullScreen = exit,
                ownerName = launchExtras?.ownerName.orEmpty(),
                onOpenComments = if (isTv) {
                    {
                        showComments = true
                        if (commentVm.comments.isEmpty() && commentVm.commentId != 0L) {
                            scope.launch { commentVm.refreshComments() }
                        }
                    }
                } else null,
                showRemoteControlHint = showRemoteHint,
                onRemoteControlHintDismiss = {
                    Prefs.showedRemoteControllerPanelDemo = true
                    showRemoteHint = false
                },
                onShare = onShare,
                onDownload = onDownload,
                isInPictureInPictureMode = PictureInPicture.isInPictureInPictureMode,
                onEnterPictureInPicture = onEnterPip,
                onPlaybackStateChange = { playerIsPlaying = it },
            )
            if (showDownload) {
                VideoDownloadDialog(
                    qualities = playerVm.availableQuality,
                    currentQuality = playerVm.currentQuality,
                    onConfirm = { quality ->
                        showDownload = false
                        scope.launch {
                            val result = downloader.download(
                                context = context,
                                request = VideoDownloader.Request(
                                    aid = playerVm.playingAid,
                                    cid = playerVm.currentCid,
                                    epid = playerVm.playingEpid.takeIf { it != 0 },
                                    title = playerVm.title,
                                    partTitle = playerVm.partTitle,
                                    quality = quality,
                                    // 港台番剧必须跟着播放时的区域，否则解析到大陆 CDN 会 403
                                    proxyArea = playerVm.proxyArea,
                                ),
                            )
                            val text = when (result) {
                                is VideoDownloader.Result.Started ->
                                    context.getString(R.string.video_detail_download_started)
                                // 下载器给的是可操作原因（需要购买 / 没有流 / 系统服务不可用）
                                is VideoDownloader.Result.Failed ->
                                    result.message.ifBlank {
                                        context.getString(R.string.video_detail_download_failed)
                                    }
                            }
                            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDismiss = { showDownload = false },
                )
            }
        }
        if (isTv && showComments) {
            TvCommentsPanel(
                commentVm = commentVm,
                onDismiss = {
                    showComments = false
                    scope.launch {
                        // 等面板离开组合后焦点回到播放器
                        kotlinx.coroutines.delay(16)
                        runCatching { playerFocus.requestFocus() }
                    }
                },
                modifier = Modifier.align(Alignment.CenterEnd),
                onPictureClick = { pictures, index ->
                    scope.launch { commentPictures.show(pictures, index) }
                },
            )
        }
    }
}

/**
 * 进入 PlayerRoute 前由详情页登记的附加信息（路由参数里没有）：封面（播放器的封面取色）与 UP 主名字
 * （电视左上角副标题「{视频标题} · {UP}」）。
 */
internal object PlayerLaunchExtras {
    data class Extras(val cover: String?, val ownerName: String)

    private val extras = HashMap<Long, Extras>()

    fun put(aid: Long, cover: String?, ownerName: String) {
        synchronized(extras) {
            if (extras.size > 32) extras.clear()
            extras[aid] = Extras(cover, ownerName)
        }
    }

    fun get(aid: Long): Extras? = synchronized(extras) { extras[aid] }
}
