package com.github.mytv.bv.ui.feature.offline

import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.offline.OfflineExtrasStore
import com.github.mytv.bv.offline.OfflineItem
import com.github.mytv.bv.offline.OfflineStorage
import com.github.mytv.bv.player.AbstractVideoPlayer
import com.github.mytv.bv.player.danmaku.DanmakuView
import com.github.mytv.bv.player.entity.Audio
import com.github.mytv.bv.player.entity.LocalVideoPlayerConfigData
import com.github.mytv.bv.player.entity.LocalVideoPlayerHistoryData
import com.github.mytv.bv.player.entity.LocalVideoPlayerLoadStateData
import com.github.mytv.bv.player.entity.LocalVideoPlayerVideoInfoData
import com.github.mytv.bv.player.entity.RequestState
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.player.entity.VideoAspectRatio
import com.github.mytv.bv.player.entity.VideoCodec
import com.github.mytv.bv.player.entity.VideoListItemData
import com.github.mytv.bv.player.entity.VideoListPgcEpisode
import com.github.mytv.bv.player.entity.VideoPlayerConfigData
import com.github.mytv.bv.player.entity.VideoPlayerHistoryData
import com.github.mytv.bv.player.entity.VideoPlayerLoadStateData
import com.github.mytv.bv.player.entity.VideoPlayerVideoInfoData
import com.github.mytv.bv.player.ui.BvPlayerScreen
import com.github.mytv.bv.repository.DanmakuRuleStore
import com.github.mytv.bv.ui.PreferenceWrites
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.theme.BvTheme
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.designsystem.theme.CoverTheme
import com.github.mytv.bv.ui.designsystem.theme.LocalThemePrefs
import com.github.mytv.bv.ui.feature.player.BackgroundAudio
import com.github.mytv.bv.ui.feature.player.createVideoPlayer
import com.github.mytv.bv.ui.feature.player.findActivity
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.ui.navigation.OfflinePlayerRoute
import com.github.mytv.bv.util.Incognito
import com.github.mytv.bv.util.PlayerPanelPrefs
import com.github.mytv.bv.util.PgcPrefs
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.viewmodel.offline.OfflinePlayError
import com.github.mytv.bv.viewmodel.offline.OfflinePlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.io.File

/** 离线播放：界面和在线播放一样，画面、弹幕、字幕都来自本地文件，不联网也不上报进度。 */
@Composable
fun OfflinePlayerScreen(nav: NavController, route: OfflinePlayerRoute) {
    val vm: OfflinePlayerViewModel = koinViewModel()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val exit: () -> Unit = {
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) nav.popBackStack()
    }
    val videoPlayer = remember { createVideoPlayer(context) }
    val danmakuView = remember { DanmakuView(context) }

    DisposableEffect(videoPlayer, danmakuView) {
        vm.videoPlayer = videoPlayer
        vm.danmakuView = danmakuView
        vm.start(route.itemId)
        onDispose {
            // 先记进度再释放，释放后就读不到位置了
            vm.leave()
            vm.videoPlayer = null
            vm.danmakuView = null
            danmakuView.release()
            videoPlayer.release()
        }
    }

    PlayerWindow(vertical = vm.current?.let { it.height > it.width })
    PausePlayback(videoPlayer, vm)

    val error = vm.error
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (error == null) OfflinePlayer(vm, videoPlayer, danmakuView, exit) else PlayError(error, exit)
    }
}

/** 手机横屏（竖屏视频保持竖屏），隐藏系统栏；离开时恢复。[vertical] 为 null = 还没读出来。 */
@Composable
private fun PlayerWindow(vertical: Boolean?) {
    if (LocalDeviceProfile.current.isTv) return
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findActivity() } ?: return
    val phone = LocalConfiguration.current.smallestScreenWidthDp < 600
    DisposableEffect(activity) {
        val controller = WindowCompat.getInsetsController(activity.window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
    DisposableEffect(activity, vertical == false, phone) {
        val lock = phone && vertical == false
        val original = activity.requestedOrientation
        if (lock) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { if (lock) activity.requestedOrientation = original }
    }
}

/** 退到后台时暂停并记进度；开了后台听就接着放。 */
@Composable
private fun PausePlayback(videoPlayer: AbstractVideoPlayer, vm: OfflinePlayerViewModel) {
    val context = LocalContext.current
    val isTv = LocalDeviceProfile.current.isTv
    val lifecycleOwner = LocalLifecycleOwner.current
    val background = remember { !isTv && Prefs.backgroundAudio }

    DisposableEffect(lifecycleOwner, videoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                if (!background) videoPlayer.pause()
                vm.saveProgress()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!background) return
    DisposableEffect(videoPlayer) {
        BackgroundAudio.attach(context, videoPlayer)
        onDispose { BackgroundAudio.detach(context, videoPlayer) }
    }
    val item = vm.current
    LaunchedEffect(item?.id, vm.group?.id) {
        if (item != null) BackgroundAudio.updateMetadata(vm.group?.title ?: item.title, item.fullTitle)
    }
    LaunchedEffect(videoPlayer) {
        while (true) {
            BackgroundAudio.updatePlayback(
                playing = videoPlayer.isPlaying,
                positionMs = videoPlayer.currentPosition.coerceAtLeast(0L),
                durationMs = videoPlayer.duration.coerceAtLeast(0L),
            )
            delay(500)
        }
    }
}

@Composable
private fun PlayError(error: OfflinePlayError, onBack: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.tryRequestFocus() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                stringResource(
                    when (error) {
                        OfflinePlayError.NotFound -> R.string.offline_play_not_found
                        OfflinePlayError.StorageRemoved -> R.string.offline_play_storage_removed
                        OfflinePlayError.FileMissing -> R.string.offline_play_file_missing
                    }
                ),
                style = BvType.Body,
                color = Color.White,
            )
            BvButton(
                text = stringResource(R.string.ds_back),
                onClick = onBack,
                modifier = Modifier.focusRequester(focus),
            )
        }
    }
}

/** 本地封面的地址，给播放器取色用；没有本地封面时用网络地址 */
@Composable
private fun rememberCoverUrl(item: OfflineItem?): String? {
    val storage: OfflineStorage = koinInject()
    val url by produceState<String?>(null, item?.id) {
        if (item == null) return@produceState
        value = withContext(Dispatchers.IO) {
            storage.dirOf(item)?.let { File(it, OfflineExtrasStore.COVER) }?.takeIf { it.exists() }
                ?.let { Uri.fromFile(it).toString() }
        } ?: item.cover
    }
    return url
}

@Composable
private fun OfflinePlayer(
    vm: OfflinePlayerViewModel,
    videoPlayer: AbstractVideoPlayer,
    danmakuView: DanmakuView,
    onExit: () -> Unit,
) {
    val profile = LocalDeviceProfile.current
    val scope = rememberCoroutineScope()
    val reduceMotion = LocalThemePrefs.current.reduceMotion
    val item = vm.current

    // 偏好只在进入时读一次；播放器里的改动写回偏好，和在线播放共用
    var config by remember { mutableStateOf(basePlayerConfig()) }
    val danmakuRules by koinInject<DanmakuRuleStore>().state.collectAsState()
    fun change(transform: (VideoPlayerConfigData) -> VideoPlayerConfigData) {
        config = transform(config)
    }

    val videoList = remember(vm.items) {
        vm.items.mapIndexed { index, entry ->
            VideoListPgcEpisode(
                aid = entry.aid,
                cid = entry.cid,
                epid = entry.epid,
                seasonId = entry.seasonId,
                title = entry.fullTitle,
                index = index,
            )
        }
    }
    val codec = VideoCodec.fromCode(item?.codec)
    val resolution = item?.let { Resolution.fromCode(it.quality) } ?: Resolution.R1080P
    val title = vm.group?.title?.ifBlank { null } ?: item?.title.orEmpty()

    BvTheme(forceDark = true) {
        CoverTheme(rememberCoverUrl(item), forceDark = true) {
            CompositionLocalProvider(
                LocalVideoPlayerVideoInfoData provides VideoPlayerVideoInfoData(
                    width = item?.width ?: 0,
                    height = item?.height ?: 0,
                    codec = codec.name,
                    title = title,
                    partTitle = item?.fullTitle?.takeIf { it != title }.orEmpty(),
                ),
                LocalVideoPlayerHistoryData provides VideoPlayerHistoryData(lastPlayed = vm.resumedFrom),
                LocalVideoPlayerLoadStateData provides VideoPlayerLoadStateData(loadState = RequestState.Ready),
                LocalVideoPlayerConfigData provides config.copy(
                    availableSubtitleTracks = vm.subtitles,
                    availableVideoList = videoList,
                    currentVideoCid = item?.cid ?: 0L,
                    currentResolution = resolution,
                    currentVideoCodec = codec,
                    currentAudio = item?.let { Audio.fromCode(it.audio) } ?: Audio.A192K,
                    currentSubtitleId = vm.subtitleId,
                    currentSubtitleData = vm.subtitleItems,
                    currentPlayMode = vm.playMode,
                    clipInfoList = vm.clips.ifEmpty { null },
                    sponsorSegments = vm.segments,
                    danmakuList = vm.danmakus,
                    danmakuFilter = danmakuRules.filter,
                ),
            ) {
                BvPlayerScreen(
                    videoPlayer = videoPlayer,
                    danmakuView = danmakuView,
                    isTv = profile.isTv,
                    isTablet = profile.layout == DeviceLayout.Tablet,
                    onExit = onExit,
                    // 进度由 ViewModel 记在本机，不上报
                    onSendHeartbeat = {},
                    onClearBackToHistoryData = { vm.resumedFrom = 0 },
                    onLoadNextVideo = vm::onEnded,
                    onLoadNewVideo = { target -> (target as? VideoListItemData)?.let { vm.playCid(it.cid) } },
                    // 本地只有一种清晰度、编码和音质，列表是空的，选不到；播放器会先暂停，所以仍要接着放
                    onResolutionChange = { _, afterChange -> scope.launch { afterChange() } },
                    onCodecChange = { _, afterChange -> scope.launch { afterChange() } },
                    onAudioChange = { _, afterChange -> scope.launch { afterChange() } },
                    onAspectRatioChange = { value -> change { it.copy(currentVideoAspectRatio = value) } },
                    onPlaySpeedChange = { value -> change { it.copy(currentVideoSpeed = value) } },
                    onVolumeChange = { value ->
                        change { it.copy(currentVideoVolume = value) }
                        PreferenceWrites.enqueueLatest("player-volume") { Prefs.playerVolume = value }
                    },
                    onDanmakuEnabledChange = { value ->
                        change { it.copy(currentDanmakuEnabled = value) }
                        PreferenceWrites.enqueue { Prefs.defaultDanmakuEnabled = value }
                    },
                    onDanmakuSwitchChange = { value ->
                        val types = value.toList()
                        change { it.copy(currentDanmakuEnabledList = types) }
                        PreferenceWrites.enqueue { Prefs.defaultDanmakuTypes = types }
                    },
                    onDanmakuSizeChange = { value ->
                        change { it.copy(currentDanmakuScale = value) }
                        PreferenceWrites.enqueueLatest("danmaku-scale") { Prefs.defaultDanmakuScale = value }
                    },
                    onDanmakuOpacityChange = { value ->
                        change { it.copy(currentDanmakuOpacity = value) }
                        PreferenceWrites.enqueueLatest("danmaku-opacity") { Prefs.defaultDanmakuOpacity = value }
                    },
                    onDanmakuAreaChange = { value ->
                        change { it.copy(currentDanmakuArea = value) }
                        PreferenceWrites.enqueueLatest("danmaku-area") { Prefs.defaultDanmakuArea = value }
                    },
                    onDanmakuMaskChange = { value ->
                        change { it.copy(currentDanmakuMask = value) }
                        PreferenceWrites.enqueue { Prefs.defaultDanmakuMask = value }
                    },
                    onDanmakuLaneDensityChange = { value ->
                        change { it.copy(currentDanmakuLaneDensity = value) }
                        PreferenceWrites.enqueue { Prefs.defaultDanmakuLaneDensity = value }
                    },
                    onDanmakuFilterLevelChange = { value ->
                        change { it.copy(currentDanmakuFilterLevel = value) }
                        PreferenceWrites.enqueueLatest("danmaku-filter-level") { Prefs.defaultDanmakuFilterLevel = value }
                    },
                    onSubtitleChange = { subtitle -> vm.selectSubtitle(subtitle.id) },
                    onSubtitleSizeChange = { value ->
                        change { it.copy(currentSubtitleFontSize = value) }
                        PreferenceWrites.enqueueLatest("subtitle-size") { Prefs.defaultSubtitleFontSize = value }
                    },
                    onSubtitleBackgroundOpacityChange = { value ->
                        change { it.copy(currentSubtitleBackgroundOpacity = value) }
                        PreferenceWrites.enqueueLatest("subtitle-background") { Prefs.defaultSubtitleBackgroundOpacity = value }
                    },
                    onSubtitleBottomPadding = { value ->
                        change { it.copy(currentSubtitleBottomPadding = value) }
                        PreferenceWrites.enqueueLatest("subtitle-bottom") { Prefs.defaultSubtitleBottomPadding = value }
                    },
                    onPlayModeChange = { value ->
                        vm.playMode = value
                        PreferenceWrites.enqueue { Prefs.defaultPlayMode = value }
                    },
                    onShowDebugInfoChange = { value ->
                        change { it.copy(showDebugInfo = value) }
                        PreferenceWrites.enqueue { Prefs.showDebugInfo = value }
                    },
                    onPanelSettingsChange = { value ->
                        change { it.copy(panel = value) }
                        PreferenceWrites.enqueueLatest("player-panel") { PlayerPanelPrefs.panel = value }
                    },
                    onDanmakuDurationChange = { value ->
                        change { it.copy(currentDanmakuRollingDurationFactor = value) }
                        PreferenceWrites.enqueueLatest("danmaku-duration") { Prefs.defaultDanmakuRollingDurationFactor = value }
                    },
                    onExitFullScreen = onExit,
                    modifier = Modifier.fillMaxSize(),
                    reduceMotion = reduceMotion,
                )
            }
        }
    }
}

/** 和在线播放同一套偏好 */
private fun basePlayerConfig() = VideoPlayerConfigData(
    currentVideoAspectRatio = VideoAspectRatio.Default,
    currentVideoSpeed = Prefs.defaultPlaySpeed,
    currentDanmakuEnabled = Prefs.defaultDanmakuEnabled,
    currentDanmakuEnabledList = Prefs.defaultDanmakuTypes,
    currentDanmakuScale = Prefs.defaultDanmakuScale,
    currentDanmakuOpacity = Prefs.defaultDanmakuOpacity,
    currentDanmakuArea = Prefs.defaultDanmakuArea,
    currentDanmakuMask = Prefs.defaultDanmakuMask,
    currentDanmakuLaneDensity = Prefs.defaultDanmakuLaneDensity,
    currentDanmakuRollingDurationFactor = Prefs.defaultDanmakuRollingDurationFactor,
    currentDanmakuFilterLevel = Prefs.defaultDanmakuFilterLevel,
    currentSubtitleFontSize = Prefs.defaultSubtitleFontSize,
    currentSubtitleBackgroundOpacity = Prefs.defaultSubtitleBackgroundOpacity,
    currentSubtitleBottomPadding = Prefs.defaultSubtitleBottomPadding,
    incognitoMode = Incognito.enabled,
    longPressAction = Prefs.playerLongPressAction,
    longPressSpeed = Prefs.playerLongPressSpeed,
    pgcClipSkip = PgcPrefs.clipSkip,
    skipSponsorSegments = Prefs.skipSponsorSegments,
    showPlayerLogs = false,
    showDebugInfo = Prefs.showDebugInfo,
    showProgressBar = Prefs.playerProgressBarEnabled,
    currentVideoRenderMode = Prefs.videoRenderMode,
    currentVideoVolume = Prefs.playerVolume,
    panel = PlayerPanelPrefs.panel,
)
