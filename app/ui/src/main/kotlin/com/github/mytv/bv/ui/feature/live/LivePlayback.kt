package com.github.mytv.bv.ui.feature.live

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.player.AbstractVideoPlayer
import com.github.mytv.bv.player.BvDanmakuPlayer
import com.github.mytv.bv.player.BvVideoPlayer
import com.github.mytv.bv.player.VideoPlayerListener
import com.github.mytv.bv.player.VideoPlayerOptions
import com.github.mytv.bv.player.danmaku.DanmakuConfig
import com.github.mytv.bv.player.danmaku.DanmakuFilter
import com.github.mytv.bv.player.danmaku.DanmakuLaneDensity
import com.github.mytv.bv.player.danmaku.DanmakuView
import com.github.mytv.bv.player.danmaku.model.Danmaku
import com.github.mytv.bv.player.entity.SleepTimerAction
import com.github.mytv.bv.player.impl.exo.ExoPlayerFactory
import com.github.mytv.bv.repository.DanmakuRuleStore
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.player.BackgroundAudio
import com.github.mytv.bv.ui.feature.player.findActivity
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.SleepTimer
import dev.aaa1115910.biliapi.http.entity.live.DanmakuEvent
import kotlinx.coroutines.delay
import org.koin.compose.koinInject
import com.github.mytv.bv.R as BvR

/** 出错后自动重新取一次地址，两次之间至少隔这么久 */
private const val AUTO_RETRY_GAP_MS = 30_000L

/** 直播间的播放内核、弹幕引擎和播放状态。离开页面时释放。 */
@Stable
internal class LivePlayback(context: Context) {
    val player: AbstractVideoPlayer = ExoPlayerFactory().create(
        context,
        VideoPlayerOptions(
            userAgent = context.getString(BvR.string.video_player_user_agent_http),
            referer = "https://live.bilibili.com",
            enableFfmpegAudioRenderer = Prefs.enableFfmpegAudioRenderer,
            bufferProfile = Prefs.playerBufferProfile,
            // 播放器自身的音量，与系统音量独立
            volume = Prefs.playerVolume,
            // 换面重建解码器：命中问题解码器的机型默认开启，规避换面黑屏 / 播放失败
            surfaceRecreateCompat = Prefs.surfaceRecreateCompat,
        ),
    )
    val renderMode = Prefs.videoRenderMode
    private val danmakuSettings = LiveDanmakuSettings.fromGlobal(
        scale = Prefs.defaultDanmakuScale,
        opacity = Prefs.defaultDanmakuOpacity,
        area = Prefs.defaultDanmakuArea,
        laneDensity = Prefs.defaultDanmakuLaneDensity,
        durationMultiplier = Prefs.defaultDanmakuRollingDurationFactor,
    )
    val danmakuView = DanmakuView(context).apply {
        setPositionProvider { player.currentPosition.coerceAtLeast(0L) }
        setIsPlayingProvider { player.isPlaying }
        setPlaybackSpeedProvider { player.speed }
    }

    var buffering by mutableStateOf(true)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var aspect by mutableFloatStateOf(16f / 9f)
        private set

    /** [aspect] 是不是真实画面的比例；没出画面之前只是个假定值 */
    var aspectKnown by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set

    /** 用户、定时或切到后台让它停下的；只在明确继续时才再播 */
    var paused by mutableStateOf(false)
        private set
    private var lastAutoRetryAt = 0L

    /** 出错时先自己重取一次地址，返回 true 表示已经在取了 */
    var onAutoRetry: () -> Boolean = { false }

    val listener = object : VideoPlayerListener {
        override fun onError(error: Exception) {
            playing = false
            buffering = false
            val now = SystemClock.elapsedRealtime()
            if (now - lastAutoRetryAt > AUTO_RETRY_GAP_MS && onAutoRetry()) {
                lastAutoRetryAt = now
                buffering = true
                return
            }
            this@LivePlayback.error = error
        }

        override fun onReady() {
            error = null
            buffering = false
            val ratio = player.videoWidth.toFloat() / player.videoHeight.coerceAtLeast(1)
            if (player.videoWidth > 0 && player.videoHeight > 0) {
                aspect = ratio
                aspectKnown = true
            }
            if (!paused) player.start()
        }

        override fun onPlay() {
            playing = true
            buffering = false
            danmakuView.play()
        }

        override fun onPause() {
            playing = false
        }

        override fun onBuffering() {
            buffering = true
        }

        override fun onEnd() {
            playing = false
            buffering = false
        }

        override fun onIdle() = Unit
        override fun onSeekBack(seekBackIncrementMs: Long) = Unit
        override fun onSeekForward(seekForwardIncrementMs: Long) = Unit
    }

    fun play(url: String) {
        error = null
        buffering = true
        paused = false
        player.playUrl(url)
        player.prepare()
    }

    fun pause() {
        paused = true
        playing = false
        player.pause()
    }

    /** 换房间或下播：停下来，不留上一个画面的声音 */
    fun stop() {
        playing = false
        error = null
        player.pause()
    }

    fun showDanmaku(enabled: Boolean, filter: DanmakuFilter = DanmakuFilter()) = danmakuView.setConfig(
        danmakuSettings.toConfig(enabled = enabled, filter = filter)
    )

    /** 位置取当前播放位置稍后一点，下一帧就上屏，也不会被当成迟到的丢掉。在主线程调用。 */
    fun launchDanmaku(danmaku: DanmakuEvent, mine: Boolean) {
        if (danmaku.content.isBlank()) return
        danmakuView.appendDanmakus(
            listOf(
                Danmaku(
                    dmid = 0L,
                    positionMs = player.currentPosition.coerceAtLeast(0L).toInt() + 100,
                    text = danmaku.content,
                    type = Danmaku.MODE_SCROLL,
                    textSize = 25,
                    color = danmaku.color or 0xFF000000.toInt(),
                    isSelf = mine,
                )
            ),
            maxItems = 5000,
            alreadySorted = true,
        )
    }

    fun release() {
        danmakuView.release()
        player.release()
    }
}

internal data class LiveDanmakuSettings(
    val textSizeScale: Int,
    val opacity: Float,
    val area: Float,
    val laneDensity: DanmakuLaneDensity,
    val durationMultiplier: Float,
) {
    fun toConfig(enabled: Boolean, filter: DanmakuFilter = DanmakuFilter()): DanmakuConfig = DanmakuConfig(
        enabled = enabled,
        opacity = opacity,
        textSizeScale = textSizeScale,
        durationMultiplier = durationMultiplier,
        area = area,
        laneDensity = laneDensity,
        filter = filter,
    )

    companion object {
        fun fromGlobal(
            scale: Float,
            opacity: Float,
            area: Float,
            laneDensity: DanmakuLaneDensity,
            durationMultiplier: Float,
        ): LiveDanmakuSettings = LiveDanmakuSettings(
            textSizeScale = (scale * 100).toInt().coerceAtLeast(1),
            opacity = opacity.coerceIn(0f, 1f),
            area = area.coerceIn(0.05f, 1f),
            laneDensity = laneDensity,
            durationMultiplier = durationMultiplier.coerceIn(0.2f, 2f),
        )
    }
}

/** 建播放内核，接上播放地址、弹幕、常亮、后台播放和定时停止。 */
@Composable
internal fun rememberLivePlayback(ui: LiveRoomUi, isTv: Boolean): LivePlayback {
    val context = LocalContext.current
    val view = LocalView.current
    val vm = ui.vm
    val rules = koinInject<DanmakuRuleStore>().state.collectAsState()
    val playback = remember { LivePlayback(context) }
    DisposableEffect(playback) {
        playback.onAutoRetry = {
            (vm.living && !vm.loading && vm.playInfo != null).also { if (it) vm.refreshStream() }
        }
        onDispose { playback.release() }
    }

    LaunchedEffect(playback, vm.streamVersion) {
        val url = vm.playInfo?.lines?.getOrNull(vm.currentLineIndex)?.url
        if (url != null && vm.living) playback.play(url)
    }
    val stopped = vm.playInfo == null || !vm.living
    LaunchedEffect(playback, stopped) { if (stopped) playback.stop() }

    LaunchedEffect(playback, ui.danmakuOn, rules.value.filter) {
        playback.showDanmaku(ui.danmakuOn, rules.value.filter)
    }
    LaunchedEffect(playback, ui) {
        vm.danmaku.collect { event ->
            val mine = event.sentByMe || (event.mid > 0L && event.mid == ui.myMid)
            if (ui.danmakuOn && (mine || event.userLevel >= ui.minLevel)) playback.launchDanmaku(event, mine)
        }
    }

    val awake = playback.playing && !vm.audioOnly
    DisposableEffect(view, awake) {
        view.keepScreenOn = awake
        onDispose { view.keepScreenOn = false }
    }
    LiveBackgroundAudio(ui, playback, isTv)
    LiveSleepTimer(ui, playback)
    return playback
}

/**
 * 切到后台：只听声音时，或设置里开了后台播放时继续响，通知栏能暂停；
 * 其他情况停下，回来时重新取地址，直接看最新的画面。
 */
@Composable
private fun LiveBackgroundAudio(ui: LiveRoomUi, playback: LivePlayback, isTv: Boolean) {
    val context = LocalContext.current
    val vm = ui.vm
    val allowed = remember { !isTv && Prefs.backgroundAudio }
    val keep = allowed || (!isTv && vm.audioOnly)
    val currentKeep by rememberUpdatedState(keep)

    DisposableEffect(keep, playback) {
        if (keep) BackgroundAudio.attach(context, playback.player)
        onDispose { if (keep) BackgroundAudio.detach(context, playback.player) }
    }
    LaunchedEffect(keep, vm.title, vm.anchorName) {
        if (keep) BackgroundAudio.updateMetadata(vm.title, vm.anchorName)
    }
    LaunchedEffect(keep, playback) {
        while (keep) {
            BackgroundAudio.updatePlayback(playback.player.isPlaying, playback.player.currentPosition, 0L)
            delay(500)
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, playback) {
        var stoppedHere = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> if (!currentKeep && !playback.paused) {
                    stoppedHere = true
                    playback.pause()
                }

                Lifecycle.Event.ON_START -> if (stoppedHere) {
                    stoppedHere = false
                    vm.refreshStream()
                }

                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

/** 和视频共用同一个睡眠定时。直播没有“播完”，选过“等播完再停”的到点也停。 */
@Composable
private fun LiveSleepTimer(ui: LiveRoomUi, playback: LivePlayback) {
    val context = LocalContext.current
    DisposableEffect(playback) {
        val onFire: (SleepTimerAction) -> Unit = { action ->
            playback.pause()
            when (action) {
                SleepTimerAction.Pause -> ui.show(ui.text(R.string.player2_sleep_paused), durationMs = 5_000L)
                SleepTimerAction.Home -> context.restartAtHome()
                SleepTimerAction.Exit -> context.findActivity()?.finishAndRemoveTask()
            }
        }
        SleepTimer.loadChoices()
        SleepTimer.attach(onFire)
        onDispose { SleepTimer.detach(onFire) }
    }
    val timer by SleepTimer.state.collectAsState()
    LaunchedEffect(timer) {
        if (!timer.isRunning || !timer.waitForEnd) return@LaunchedEffect
        delay((timer.endAtElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        while (!SleepTimer.onVideoEnded()) delay(1_000)
    }
}

private fun Context.restartAtHome() {
    val home = packageManager.getLaunchIntentForPackage(packageName)
        ?: packageManager.getLeanbackLaunchIntentForPackage(packageName)
        ?: return
    home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    runCatching { startActivity(home) }
}

/** 画面和弹幕。只听声音时盖上主播头像。 */
@Composable
internal fun LiveVideo(ui: LiveRoomUi, playback: LivePlayback, modifier: Modifier = Modifier) {
    val vm = ui.vm
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        BvVideoPlayer(
            modifier = Modifier.aspectRatio(playback.aspect),
            videoPlayer = playback.player,
            playerListener = playback.listener,
            renderMode = playback.renderMode,
            // 画面会在内嵌和全屏之间搬，由 LivePlayback 负责释放
            releasePlayerOnDispose = false,
        )
        if (vm.audioOnly) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainer),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                BvAvatar(vm.anchorFace, size = 72.dp, fallbackText = vm.anchorName)
                Text(
                    stringResource(R.string.live_audio_only_on),
                    style = BvType.Body,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        BvDanmakuPlayer(modifier = Modifier.matchParentSize(), danmakuView = playback.danmakuView)
    }
}
