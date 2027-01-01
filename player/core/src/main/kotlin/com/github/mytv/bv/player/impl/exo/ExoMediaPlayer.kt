package com.github.mytv.bv.player.impl.exo

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import com.github.mytv.bv.player.AbstractVideoPlayer
import com.github.mytv.bv.player.PlayerHttpClient
import com.github.mytv.bv.player.VideoPlayerOptions
import com.github.mytv.bv.player.audio.VolumeBalanceAudioProcessor
import com.github.mytv.bv.player.cdn.FrequentBufferingDetector
import com.github.mytv.bv.player.entity.AudioLoudness
import com.github.mytv.bv.player.entity.PlayerAudioEffects
import com.github.mytv.bv.player.impl.exo.hevc.HevcInitGuardDataSource
import com.github.mytv.bv.player.impl.exo.prefetch.SponsorLandingCache
import com.github.mytv.bv.player.playback.SurfaceRecreateCompatHolder
import com.github.mytv.bv.util.formatHourMinSec
import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI
import java.util.Locale
import kotlin.math.abs

/** 低于该倍速不启用跳过静音：压缩音频时间轴会让作为主时钟的音频位置快进，画面跟着跳帧 */
private const val SKIP_SILENCE_MIN_SPEED = 2.5f

/** 同一个视频最多自动切换 CDN 候选地址的次数（播放失败与频繁缓冲共用此预算） */
private const val MAX_CDN_SWITCHES = 3

/** BEHIND_LIVE_WINDOW 恢复的滑动窗口与限额：15 秒内最多 2 次，最小间隔 1.2 秒 */
private const val BEHIND_LIVE_WINDOW_WINDOW_MS = 15_000L
private const val BEHIND_LIVE_WINDOW_MIN_INTERVAL_MS = 1_200L
private const val BEHIND_LIVE_WINDOW_MAX_RECOVERS = 2

/**
 * 单次缓冲卡死判定：缓冲中进度 [STALL_TIMEOUT_MS] 没有前进就认为当前地址给不出数据。
 * ExoPlayer 对读不到数据的应答会一直等待，不会自己报错，界面就停在转圈上。
 */
private const val STALL_TIMEOUT_MS = 8_000L
private const val STALL_CHECK_INTERVAL_MS = 2_000L

/** 恢复后要真正播过这么久才算「换了一次成功」，否则下一次卡死仍计入同一轮 */
private const val STALL_RECOVERY_PROGRESS_MS = 10_000L

/** 连续恢复次数上限（换候选 / 重建数据源都计入），用尽后把错误抛给上层 */
private const val MAX_STALL_RECOVERS = 2

@OptIn(UnstableApi::class)
class ExoMediaPlayer(
    private val context: Context,
    private val options: VideoPlayerOptions
) : AbstractVideoPlayer(), Player.Listener {
    private companion object {
        private val logger = KotlinLogging.logger("ExoMediaPlayer")
    }

    var mPlayer: ExoPlayer? = null
    protected var mMediaSource: MediaSource? = null

    /** 视频候选地址：首个起播，播放失败/频繁缓冲时依次前进；空表示没有视频流 */
    private var videoCandidates: List<String> = emptyList()

    /** 音频候选地址：与视频候选同步前进；空表示无独立音频流 */
    private var audioCandidates: List<String> = emptyList()

    /** 当前使用的候选下标（视频与音频共用；较短的一方取最后一个有效地址） */
    private var candidateIndex = 0

    override var sponsorSourceGeneration = 0L
        private set
    private var sponsorLandingCache: SponsorLandingCache? = null

    /** 已经发生的自动切换次数，上限 [MAX_CDN_SWITCHES] */
    private var cdnSwitchCount = 0

    private var cdnFailoverEnabled = options.enableCdnFailover

    private val bufferingDetector = FrequentBufferingDetector()

    /** 已渲染视频帧的实时帧率，仅供调试信息展示 */
    private val renderFpsTracker = RenderFpsTracker()

    // BEHIND_LIVE_WINDOW 恢复状态（直播 HLS 播放窗口滑动过快时触发）
    private var behindLiveWindowWindowStartAtMs = 0L
    private var behindLiveWindowLastRecoverAtMs = 0L
    private var behindLiveWindowRecoverCount = 0

    // 缓冲卡死看门狗：缓冲中定期比较进度，长时间不动就重建数据源
    private val stallHandler = Handler(Looper.getMainLooper())
    private var stallRecoverCount = 0
    private var stallRecoveryPosition = C.TIME_UNSET
    private var stallCheckStarted = false
    private var stallLastPosition = C.TIME_UNSET
    private var stallLastBufferedPosition = C.TIME_UNSET
    private var stallLastProgressAtMs = 0L
    private var sourceRefreshHandler: ((Long) -> Unit)? = null
    private var sourceRefreshInFlight = false
    private val stallCheckRunnable = object : Runnable {
        override fun run() {
            checkBufferingStall()
            if (stallCheckStarted) stallHandler.postDelayed(this, STALL_CHECK_INTERVAL_MS)
        }
    }

    private val playbackHttpClient = PlayerHttpClient.get(context)
    private val landingRequestHeaders = buildMap {
        options.userAgent?.let { put("User-Agent", it) }
        options.referer?.let { put("Referer", it) }
    }
    private val dataSourceFactory =
        OkHttpDataSource.Factory(playbackHttpClient).apply {
            options.userAgent?.let { setUserAgent(it) }
            options.referer?.let { setDefaultRequestProperties(mapOf("referer" to it)) }
        }

    private var skipSilenceEnabled = options.enableSkipSilence

    /**
     * 音量均衡、增益和声道处理器。播放中随时能开，所以始终在音频渲染链里；
     * 全部关闭时处理器内部旁路（整块搬运），不会改变声音。
     */
    private val volumeBalanceProcessor = VolumeBalanceAudioProcessor(options.audioBalanceLevel)

    init {
        initPlayer()
    }

    @OptIn(UnstableApi::class)
    override fun initPlayer() {
        // 「换面重建解码器」开关写入进程级镜像，渲染器在解码器初始化时同步读取。
        // 与跳过静音 / FFmpeg 音频等选项一致：只在新建播放器时读一次。
        SurfaceRecreateCompatHolder.enabled.value = options.surfaceRecreateCompat
        val renderersFactory = BvRenderersFactory(context, volumeBalanceProcessor).apply {
            setExtensionRendererMode(
                when (options.enableFfmpegAudioRenderer) {
                    // 用 PREFER 而不是 ON：ON 会对所有轨道强制走扩展渲染器，
                    // 设备上 ffmpeg 扩展初始化失败时整路画面都渲染不出来（黑屏）
                    true -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                    false -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
                }
            )
        }
        mPlayer = ExoPlayer
            .Builder(context)
            .setRenderersFactory(renderersFactory)
            // 只压低起播/恢复门限，最小/最大缓冲时长保持 media3 默认，兼顾弱网容错
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                        DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                        options.bufferProfile.bufferForPlaybackMs,
                        options.bufferProfile.bufferForPlaybackAfterRebufferMs,
                    )
                    .build()
            )
            .setSeekForwardIncrementMs(1000 * 10)
            .setSeekBackIncrementMs(1000 * 5)
            // 后台听 / 媒体控制场景需要正确处理音频焦点与耳机拔出暂停
            .setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        initListener()
        // 播放器自身的音量：与系统音量独立，菜单 / 设置里改的是这一路
        mPlayer?.volume = options.volume.coerceIn(0f, 1f)
    }

    private fun initListener() {
        mPlayer?.addListener(this)
        // 用逐帧回调统计渲染帧率：AnalyticsListener.onVideoFrameProcessingOffset
        // 在 media3 1.11 只在渲染器停止时批量上报，拿不到实时帧率。
        mPlayer?.setVideoFrameMetadataListener { _, _, _, _ ->
            renderFpsTracker.onFrameRendered()
        }
    }

    @OptIn(UnstableApi::class)
    override fun setHeader(headers: Map<String, String>) {

    }

    @OptIn(UnstableApi::class)
    override fun playUrl(videoUrl: String?, audioUrl: String?) {
        // 单地址调用保持旧行为：不做空白过滤、不启用多候选切换，仅有一条候选
        setCandidates(listOfNotNull(videoUrl), listOfNotNull(audioUrl))
    }

    /**
     * 候选地址列表起播：索引 0 起播，播放失败或频繁缓冲时切到下一个候选并重新 prepare，
     * 最多切换 [MAX_CDN_SWITCHES] 次。没有候选时保持与旧实现一致的失败行为（prepare 前无媒体源）。
     */
    @OptIn(UnstableApi::class)
    override fun playUrl(videoUrls: List<String>, audioUrls: List<String>) {
        setCandidates(
            videoUrls.filter { it.isNotBlank() }.distinct(),
            audioUrls.filter { it.isNotBlank() }.distinct()
        )
    }

    private fun setCandidates(videos: List<String>, audios: List<String>) {
        // 刷新播放地址也会走这里：保留本次卡死的恢复计数，避免新地址仍坏时无限重新请求。
        val preserveStallRecovery = sourceRefreshInFlight
        videoCandidates = videos
        audioCandidates = audios
        candidateIndex = 0
        cdnSwitchCount = 0
        if (!preserveStallRecovery) {
            stallRecoverCount = 0
            stallRecoveryPosition = C.TIME_UNSET
        }
        sourceRefreshInFlight = false
        stallLastPosition = C.TIME_UNSET
        stallLastProgressAtMs = SystemClock.elapsedRealtime()
        bufferingDetector.reset()
        mMediaSource = buildMediaSource()
    }

    private fun buildMediaSource(): MediaSource? {
        discardSponsorSource()
        val video = videoCandidates.candidateAt(candidateIndex)
        val audio = audioCandidates.candidateAt(candidateIndex)
        if (video == null && audio == null) return null
        val progressiveFactory = if ((video ?: audio)?.isLocalUrl() == true) {
            // 离线缓存的本地文件：不走网络，也不需要提前缓存跳转落点
            DefaultDataSource.Factory(context)
        } else if (video?.isHlsUrl() == false || audio?.isHlsUrl() == false) {
            val cache = SponsorLandingCache(playbackHttpClient, landingRequestHeaders)
            sponsorLandingCache = cache
            cache.wrap(dataSourceFactory)
        } else dataSourceFactory
        val mediaSources = listOfNotNull(
            video?.let { createMediaSource(it, HevcInitGuardDataSource.Factory(progressiveFactory)) },
            audio?.let { createMediaSource(it, progressiveFactory) },
        )
        return MergingMediaSource(*mediaSources.toTypedArray())
    }

    /** 较短的一方取最后一个候选，避免视频/音频候选数量不一致时丢轨道 */
    private fun List<String>.candidateAt(index: Int): String? =
        getOrNull(index) ?: lastOrNull()

    private fun String.isHlsUrl() = substringBefore('?').trim().endsWith(".m3u8", ignoreCase = true)

    private fun String.isLocalUrl() =
        startsWith("/") || startsWith("file:", ignoreCase = true) || startsWith("content:", ignoreCase = true)

    private fun createMediaSource(url: String, progressiveFactory: DataSource.Factory): MediaSource {
        return if (url.isHlsUrl()) {
            HlsMediaSource
                .Factory(dataSourceFactory)
                .setPlaylistParserFactory(ExtXStartStrippingHlsPlaylistParserFactory())
                .createMediaSource(MediaItem.fromUri(url))
        } else {
            ProgressiveMediaSource.Factory(progressiveFactory)
                .createMediaSource(MediaItem.fromUri(url))
        }
    }

    override fun scheduleSponsorMessage(positionMs: Long, onReached: () -> Unit): (() -> Unit)? {
        val player = mPlayer ?: return null
        if (positionMs < 0L || player.currentTimeline.isEmpty || player.isCurrentMediaItemLive) return null
        val generation = sponsorSourceGeneration
        var active = true
        val message = player.createMessage { _, _ ->
            if (active && generation == sponsorSourceGeneration) onReached()
        }.setLooper(player.applicationLooper).setPosition(positionMs).setDeleteAfterDelivery(true).send()
        return {
            active = false
            message.cancel()
        }
    }

    override fun prefetchSponsorLanding(targetMs: Long) {
        val cache = sponsorLandingCache ?: return
        if (isLive || targetMs < 0L) return
        // 已经连续缓冲到落点时，当前解码队列就能处理 seek，无需再向 CDN 读一遍。
        if ((mPlayer?.bufferedPosition ?: 0L) > targetMs) return
        val video = videoCandidates.candidateAt(candidateIndex)?.takeUnless { it.isHlsUrl() }
        val audio = audioCandidates.candidateAt(candidateIndex)?.takeUnless { it.isHlsUrl() }
        cache.prefetch(video, audio, targetMs)
    }

    override fun cancelSponsorPrefetch() {
        sponsorLandingCache?.cancelPrefetch()
    }

    private fun discardSponsorSource() {
        sponsorSourceGeneration++
        sponsorLandingCache?.close()
        sponsorLandingCache = null
    }

    override fun setCdnFailoverEnabled(enabled: Boolean) {
        cdnFailoverEnabled = enabled
    }

    override fun setSourceRefreshHandler(handler: ((Long) -> Unit)?) {
        sourceRefreshHandler = handler
    }

    override fun onSourceRefreshFailed() {
        sourceRefreshInFlight = false
        stallLastPosition = C.TIME_UNSET
        stallLastProgressAtMs = SystemClock.elapsedRealtime()
        if (mPlayer?.playbackState == Player.STATE_BUFFERING) startStallWatchdog()
    }

    override fun resetSourceRefreshState() {
        sourceRefreshInFlight = false
        stallRecoverCount = 0
        stallRecoveryPosition = C.TIME_UNSET
    }

    @OptIn(UnstableApi::class)
    override fun prepare() {
        mPlayer?.setMediaSource(mMediaSource!!)
        mPlayer?.prepare()
    }

    override fun start() {
        mPlayer?.play()
    }

    override fun pause() {
        mPlayer?.pause()
    }

    override fun stop() {
        cancelSponsorPrefetch()
        mPlayer?.stop()
    }

    override fun reset() {
        TODO("Not yet implemented")
    }

    override val isPlaying: Boolean
        get() = mPlayer?.isPlaying == true

    override val playWhenReady: Boolean
        get() = mPlayer?.playWhenReady == true

    override fun seekTo(time: Long) {
        bufferingDetector.onSeek(SystemClock.elapsedRealtime())
        mPlayer?.seekTo(time)
    }

    override fun release() {
        discardSponsorSource()
        stopStallWatchdog()
        sourceRefreshHandler = null
        mPlayer?.release()
        mPlayer = null
        mMediaSource = null
    }

    override val currentPosition: Long
        get() = mPlayer?.currentPosition ?: 0
    override val duration: Long
        get() = mPlayer?.duration ?: 0
    override val bufferedPercentage: Int
        get() = mPlayer?.bufferedPercentage ?: 0

    override fun setOptions() {
        mPlayer?.playWhenReady = true
    }

    /**
     * 把一块 Surface 设为视频输出面（TextureView / GLSurfaceView 渲染方式用）。
     *
     * 先 clear 再 set：同尺寸的新 Surface 会让解码器销毁并重建输出，同时泄漏图形缓冲。
     * SurfaceView 模式不走这里，PlayerView 自己 `setVideoSurfaceView`。
     */
    override fun setVideoSurface(surface: Surface?) {
        val player = mPlayer ?: return
        player.clearVideoSurface()
        if (surface != null) player.setVideoSurface(surface)
    }

    override var speed: Float
        get() = mPlayer?.playbackParameters?.speed ?: 1f
        set(value) {
            mPlayer?.setPlaybackSpeed(value)
            applySkipSilence()
        }

    override var volume: Float
        get() = mPlayer?.volume ?: 1f
        set(value) {
            mPlayer?.volume = value.coerceIn(0f, 1f)
        }

    /** 运行时开关；实际是否生效还取决于当前播放速度，需达到 [SKIP_SILENCE_MIN_SPEED] 才真正开启 */
    fun setSkipSilenceEnabled(enabled: Boolean) {
        skipSilenceEnabled = enabled
        applySkipSilence()
    }

    private fun applySkipSilence() {
        mPlayer?.setSkipSilenceEnabled(skipSilenceEnabled && speed >= SKIP_SILENCE_MIN_SPEED)
    }

    override fun setAudioLoudness(loudness: AudioLoudness?) {
        volumeBalanceProcessor.setLoudness(loudness)
    }

    override fun setAudioEffects(effects: PlayerAudioEffects) {
        volumeBalanceProcessor.setLevel(effects.balance)
        volumeBalanceProcessor.setBoost(effects.gainPercent / 100.0)
        volumeBalanceProcessor.setChannelMode(effects.channelMode)
        setSkipSilenceEnabled(effects.skipSilence)
    }

    override val isLive: Boolean
        get() = mPlayer?.isCurrentMediaItemLive == true

    override val tcpSpeed: Long
        get() = 0L

    override fun onPlaybackStateChanged(playbackState: Int) {
        when (playbackState) {
            Player.STATE_IDLE -> {
                stopStallWatchdog()
                mPlayerEventListener?.onIdle()
            }

            Player.STATE_BUFFERING -> {
                mPlayerEventListener?.onBuffering()
                startStallWatchdog()
                // 30 秒内缓冲达到 3 次说明当前地址质量差，切到下一个没失败过的候选
                if (isCdnFailoverActive() &&
                    bufferingDetector.onBufferingStart(SystemClock.elapsedRealtime())
                ) {
                    trySwitchToNextCdn("频繁缓冲")
                }
            }

            Player.STATE_READY -> {
                stopStallWatchdog()
                bufferingDetector.onReady()
                mPlayerEventListener?.onReady()
            }

            Player.STATE_ENDED -> {
                stopStallWatchdog()
                mPlayerEventListener?.onEnd()
            }
        }
    }

    /** 进入缓冲后开始检查进度是否卡死；换源/重试后同样重新开始计时 */
    private fun startStallWatchdog() {
        if (stallCheckStarted) return
        stallCheckStarted = true
        stallLastPosition = C.TIME_UNSET
        stallLastBufferedPosition = C.TIME_UNSET
        stallLastProgressAtMs = SystemClock.elapsedRealtime()
        stallHandler.postDelayed(stallCheckRunnable, STALL_CHECK_INTERVAL_MS)
    }

    private fun stopStallWatchdog() {
        stallCheckStarted = false
        stallHandler.removeCallbacks(stallCheckRunnable)
        stallLastPosition = C.TIME_UNSET
    }

    /**
     * 缓冲中进度长时间不动时的恢复。
     *
     * 连接被上游挂住时 ExoPlayer 会一直等下去，既不报错也没有新数据，
     * 界面就永远转圈；这里按「进度没动」而不是「缓冲次数多」来判断，覆盖单次卡死。
     */
    private fun checkBufferingStall() {
        val player = mPlayer ?: return
        // 暂停时缓冲本来就不会前进，不能算卡死
        if (player.playbackState != Player.STATE_BUFFERING || !player.playWhenReady) {
            stallLastPosition = C.TIME_UNSET
            stallLastProgressAtMs = SystemClock.elapsedRealtime()
            return
        }
        val position = player.currentPosition
        // 用缓冲到的毫秒数而不是百分比：百分比在长视频里一格就是几十秒，缓慢但有进展的下载会被误判
        val buffered = player.bufferedPosition
        if (stallLastPosition == C.TIME_UNSET ||
            position != stallLastPosition ||
            buffered != stallLastBufferedPosition
        ) {
            stallLastPosition = position
            stallLastBufferedPosition = buffered
            stallLastProgressAtMs = SystemClock.elapsedRealtime()
            return
        }
        if (SystemClock.elapsedRealtime() - stallLastProgressAtMs < STALL_TIMEOUT_MS) return
        recoverFromStall(position)
    }

    private fun recoverFromStall(position: Long) {
        stallLastProgressAtMs = SystemClock.elapsedRealtime()
        // 恢复之后确实又播了一段，说明上一次救回来了：重新计数。
        // 用绝对差：用户往回拖之后也可能重新卡住，不能因为方向不同就一直不清零。
        if (stallRecoveryPosition != C.TIME_UNSET &&
            abs(position - stallRecoveryPosition) >= STALL_RECOVERY_PROGRESS_MS
        ) {
            stallRecoverCount = 0
            stallRecoveryPosition = C.TIME_UNSET
        }
        if (stallRecoverCount >= MAX_STALL_RECOVERS) {
            logger.warn { "缓冲卡死：已恢复 $stallRecoverCount 次仍无进度，上报错误" }
            stopStallWatchdog()
            mPlayerEventListener?.onError(IllegalStateException("播放长时间没有进度，已停止重试"))
            return
        }
        stallRecoverCount++
        stallRecoveryPosition = position
        // 先换候选地址：换一个上游通常就能恢复；没有备用地址时重新请求 playurl。
        if (trySwitchToNextCdn("缓冲卡死")) return
        val refreshHandler = sourceRefreshHandler
        if (refreshHandler != null) {
            if (sourceRefreshInFlight) return
            sourceRefreshInFlight = true
            logger.warn { "缓冲卡死：候选地址已耗尽，重新请求播放地址（第 $stallRecoverCount/$MAX_STALL_RECOVERS 次）" }
            runCatching { refreshHandler(position) }.onFailure {
                sourceRefreshInFlight = false
                logger.warn(it) { "请求刷新播放地址失败" }
            }
            return
        }
        // 单地址且没有刷新能力时，至少清掉卡死的连接，避免原地重建立刻复用同一条 TCP。
        // 关闭连接要写 TLS close_notify（是网络写），不能放在主线程：个别机型会直接抛
        // NetworkOnMainThreadException。后台清完再回主线程重建数据源。
        val wasPlaying = mPlayer?.playWhenReady == true
        PlayerHttpClient.evictConnections {
            if (mPlayer == null) return@evictConnections
            val source = runCatching { buildMediaSource() }.getOrNull() ?: return@evictConnections
            logger.warn { "缓冲卡死：清理连接池并重建数据源（第 $stallRecoverCount/$MAX_STALL_RECOVERS 次）" }
            mMediaSource = source
            mPlayer?.setMediaSource(source)
            mPlayer?.prepare()
            if (position > 0L) mPlayer?.seekTo(position)
            if (wasPlaying) mPlayer?.play()
            bufferingDetector.reset()
        }
    }

    /** 是否具备自动切候选的条件：开关打开且确实还有其它候选 */
    private fun isCdnFailoverActive(): Boolean =
        cdnFailoverEnabled &&
            maxOf(videoCandidates.lastIndex, audioCandidates.lastIndex) > candidateIndex

    /**
     * 切到下一个候选地址并重新 prepare，保留播放进度与播放状态。
     *
     * @param reason 触发原因（仅用于日志）
     * @return 是否真的发生了切换；没有下一个候选或达到次数上限时返回 false
     */
    private fun trySwitchToNextCdn(reason: String): Boolean {
        if (!cdnFailoverEnabled) return false
        if (cdnSwitchCount >= MAX_CDN_SWITCHES) {
            logger.warn { "CDN $reason：已达到最大切换次数（$MAX_CDN_SWITCHES），不再切换" }
            return false
        }
        val maxIndex = maxOf(videoCandidates.lastIndex, audioCandidates.lastIndex)
        if (candidateIndex >= maxIndex) return false

        val fromHost = currentVideoHost()
        val position = mPlayer?.currentPosition ?: 0L
        val wasPlaying = mPlayer?.playWhenReady == true
        val source = runCatching {
            candidateIndex++
            buildMediaSource()
        }.getOrNull()
        if (source == null) {
            candidateIndex--
            return false
        }
        cdnSwitchCount++
        mMediaSource = source
        mPlayer?.setMediaSource(source)
        mPlayer?.prepare()
        if (position > 0L) mPlayer?.seekTo(position)
        if (wasPlaying) mPlayer?.play()
        bufferingDetector.reset()
        // 新地址从头计时，别把切换前那段停滞算到它头上
        stallLastPosition = C.TIME_UNSET
        stallLastProgressAtMs = SystemClock.elapsedRealtime()
        val toHost = currentVideoHost()
        logger.warn {
            "CDN $reason，自动切换候选地址: $fromHost -> $toHost（第 $cdnSwitchCount/$MAX_CDN_SWITCHES 次）"
        }
        mPlayerEventListener?.onCdnSwitched(fromHost, toHost)
        return true
    }

    private fun currentVideoHost(): String? {
        val url = videoCandidates.candidateAt(candidateIndex)
            ?: audioCandidates.candidateAt(candidateIndex)
            ?: return null
        return runCatching { URI(url).host }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) {
            mPlayerEventListener?.onPlay()
        } else {
            mPlayerEventListener?.onPause()
        }
    }

    override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) {
        mPlayerEventListener?.onSeekBack(seekBackIncrementMs)
    }

    override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) {
        mPlayerEventListener?.onSeekForward(seekForwardIncrementMs)
    }

    override val debugInfo: String
        get() {
            val fps = renderFpsTracker.fps()
            val sourceFps = mPlayer?.videoFormat?.frameRate?.takeIf { it > 0f }
            val fpsLine = if (sourceFps == null) {
                String.format(Locale.US, "fps: %.1f", fps)
            } else {
                String.format(Locale.US, "fps: %.1f (source: %.1f)", fps, sourceFps)
            }
            return """
                player: ${androidx.media3.common.MediaLibraryInfo.VERSION_SLASHY}
                time: ${currentPosition.formatHourMinSec()} / ${duration.formatHourMinSec()}
                buffered: $bufferedPercentage%
                resolution: ${mPlayer?.videoSize?.width} x ${mPlayer?.videoSize?.height}
                $fpsLine
                audio: ${mPlayer?.audioFormat?.bitrate ?: 0} kbps
                video codec: ${mPlayer?.videoFormat?.sampleMimeType ?: "null"}
                audio codec: ${mPlayer?.audioFormat?.sampleMimeType ?: "null"} (${getAudioRendererName()})
            """.trimIndent()
        }

    private fun getAudioRendererName(): String {
        val rendererCount = mPlayer?.rendererCount ?: return "UnknownRenderer"
        for (i in 0 until rendererCount) {
            val renderer = mPlayer!!.getRenderer(i)
            if (renderer.trackType == C.TRACK_TYPE_AUDIO && renderer.state == Renderer.STATE_STARTED) {
                return renderer.name
            }
        }
        return "UnknownRenderer"
    }

    override val videoWidth: Int
        get() = mPlayer?.videoSize?.width ?: 0
    override val videoHeight: Int
        get() = mPlayer?.videoSize?.height ?: 0

    override fun onPlayerError(error: PlaybackException) {
        // 直播 HLS 窗口滑动问题优先走专用恢复，不做 CDN 切换
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            tryRecoverBehindLiveWindow(error)
            return
        }
        // 播放失败先尝试下一个候选地址；候选耗尽或次数用尽才把错误抛给上层
        if (trySwitchToNextCdn("播放失败")) return
        mPlayerEventListener?.onError(error)
    }

    /**
     * BEHIND_LIVE_WINDOW 两级恢复：第 1 次轻量恢复（seekToDefaultPosition + prepare），
     * 第 2 次重建 MediaSource；15 秒滑动窗口内最多 2 次，最小间隔 1.2 秒，超限上报错误。
     */
    private fun tryRecoverBehindLiveWindow(error: PlaybackException) {
        val player = mPlayer ?: run {
            mPlayerEventListener?.onError(error)
            return
        }
        val nowMs = SystemClock.elapsedRealtime()
        if (behindLiveWindowWindowStartAtMs <= 0L ||
            nowMs - behindLiveWindowWindowStartAtMs > BEHIND_LIVE_WINDOW_WINDOW_MS
        ) {
            behindLiveWindowWindowStartAtMs = nowMs
            behindLiveWindowRecoverCount = 0
        }
        if (nowMs - behindLiveWindowLastRecoverAtMs < BEHIND_LIVE_WINDOW_MIN_INTERVAL_MS) return
        if (behindLiveWindowRecoverCount >= BEHIND_LIVE_WINDOW_MAX_RECOVERS) {
            mPlayerEventListener?.onError(error)
            return
        }
        behindLiveWindowRecoverCount++
        behindLiveWindowLastRecoverAtMs = nowMs
        logger.warn { "BEHIND_LIVE_WINDOW 恢复（第 $behindLiveWindowRecoverCount 次）" }
        if (behindLiveWindowRecoverCount == 1) {
            player.seekToDefaultPosition()
            player.prepare()
            player.playWhenReady = true
        } else {
            mMediaSource?.let { source ->
                player.stop()
                player.setMediaSource(source)
                player.prepare()
                player.playWhenReady = true
            } ?: mPlayerEventListener?.onError(error)
        }
    }
}

/**
 * 渲染器工厂：把音量均衡处理器插到音频 sink 的 processor 链里。
 *
 * media3 的 `DefaultRenderersFactory.createRenderers` 只调用一次 [buildAudioSink]，
 * 并把同一个 sink 同时交给 `MediaCodecAudioRenderer` 和扩展的 `FfmpegAudioRenderer`，
 * 所以这个覆盖对硬解与 FFmpeg 音频软解两条分支都生效。
 */
@OptIn(UnstableApi::class)
private class BvRenderersFactory(
    context: Context,
    private val volumeBalanceProcessor: VolumeBalanceAudioProcessor
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        return DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(volumeBalanceProcessor))
            .build()
    }

    /**
     * 用带换面 workaround 的视频渲染器子类替换默认的 [MediaCodecVideoRenderer]。
     *
     * [DefaultRenderersFactory] 把 [MediaCodecVideoRenderer] 作为第一个渲染器加入 [out]，
     * 之后才插入扩展视频渲染器（FFmpeg 等，且都不是 [MediaCodecVideoRenderer] 子类），
     * 所以先交给 super 建好整条链，再把唯一那个 [MediaCodecVideoRenderer] 换成子类，
     * 扩展渲染器与其余逻辑原样不动。用 [getCodecAdapterFactory] 保持与默认一致的解码适配器工厂。
     *
     * `eventHandler` 必须声明成非空：media3 的 [DefaultRenderersFactory.buildVideoRenderers]
     * 这个参数是非空的，声明成 `Handler?` 会「overrides nothing」，连 super 调用也过不去。
     * （[MediaCodecVideoRenderer] 的构造器反而收可空的 handler，往下传没问题。）
     */
    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        super.buildVideoRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            allowedJoiningTimeMs,
            out,
        )
        val index = out.indexOfFirst { it is MediaCodecVideoRenderer }
        if (index >= 0) {
            out[index] = SurfaceRecreateMediaCodecVideoRenderer(
                context = context,
                codecAdapterFactory = codecAdapterFactory,
                mediaCodecSelector = mediaCodecSelector,
                allowedJoiningTimeMs = allowedJoiningTimeMs,
                enableDecoderFallback = enableDecoderFallback,
                eventHandler = eventHandler,
                eventListener = eventListener,
                maxDroppedFramesToNotify = DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY,
            )
        }
    }
}

/**
 * 「换面重建解码器」用的视频渲染器：开关开启时让
 * [MediaCodecVideoRenderer.codecNeedsSetOutputSurfaceWorkaround] 恒为 true，
 * Surface 变化即释放并重建解码器，不在播放中给在役解码器换面。
 *
 * 关闭时退回 super 的判定，行为与 media3 原生完全一致。开关只在这里按整机语义生效，
 * 不再按解码器名分支（名单只用于算出厂默认值，见 VideoSurfaceCompatibility.decoderHasKnownSurfaceSwitchIssue）。
 */
@OptIn(UnstableApi::class)
private class SurfaceRecreateMediaCodecVideoRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    mediaCodecSelector: MediaCodecSelector,
    allowedJoiningTimeMs: Long,
    enableDecoderFallback: Boolean,
    eventHandler: Handler?,
    eventListener: VideoRendererEventListener,
    maxDroppedFramesToNotify: Int,
) : MediaCodecVideoRenderer(
    context,
    codecAdapterFactory,
    mediaCodecSelector,
    allowedJoiningTimeMs,
    enableDecoderFallback,
    eventHandler,
    eventListener,
    maxDroppedFramesToNotify,
) {
    override fun codecNeedsSetOutputSurfaceWorkaround(codecName: String): Boolean =
        SurfaceRecreateCompatHolder.enabled.value ||
            super.codecNeedsSetOutputSurfaceWorkaround(codecName)
}

/**
 * 剥离 `#EXT-X-START` 标签的 HLS playlist 解析器工厂。
 *
 * B 站直播 HLS playlist 带该标签时 ExoPlayer 会算错直播窗口起点，
 * 起播几秒即报 ERROR_CODE_BEHIND_LIVE_WINDOW；解析前把这一行过滤掉。
 */
@OptIn(UnstableApi::class)
private class ExtXStartStrippingHlsPlaylistParserFactory(
    private val delegate: HlsPlaylistParserFactory = DefaultHlsPlaylistParserFactory(),
) : HlsPlaylistParserFactory {
    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> =
        ExtXStartStrippingParser(delegate.createPlaylistParser())

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: HlsMediaPlaylist?,
    ): ParsingLoadable.Parser<HlsPlaylist> =
        ExtXStartStrippingParser(
            delegate.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist),
        )
}

/**
 * 已渲染视频帧的实时帧率：只保留最近 1 秒的帧时间戳，按窗口内的帧数折算。
 *
 * 回调在播放线程、读取在主线程，所以两边都加锁；暂停或缓冲超过 [STALE_NS]
 * 没有新帧时返回 0，避免调试信息里一直挂着停播前的旧帧率。
 */
private class RenderFpsTracker {
    private companion object {
        const val WINDOW_NS = 1_000_000_000L
        const val STALE_NS = 500_000_000L
    }

    private val frameTimes = ArrayDeque<Long>()

    @Synchronized
    fun onFrameRendered(nowNs: Long = SystemClock.elapsedRealtimeNanos()) {
        frameTimes.addLast(nowNs)
        while (frameTimes.isNotEmpty() && nowNs - frameTimes.first() > WINDOW_NS) {
            frameTimes.removeFirst()
        }
    }

    @Synchronized
    fun fps(): Float {
        val newest = frameTimes.lastOrNull() ?: return 0f
        if (SystemClock.elapsedRealtimeNanos() - newest > STALE_NS) return 0f
        val spanNs = newest - frameTimes.first()
        if (frameTimes.size < 2 || spanNs <= 0L) return 0f
        return (frameTimes.size - 1) * 1_000_000_000f / spanNs
    }
}

@OptIn(UnstableApi::class)
private class ExtXStartStrippingParser(
    private val delegate: ParsingLoadable.Parser<HlsPlaylist>,
) : ParsingLoadable.Parser<HlsPlaylist> {
    override fun parse(uri: android.net.Uri, inputStream: InputStream): HlsPlaylist {
        val bytes = inputStream.readBytes()
        val text = String(bytes, Charsets.UTF_8)
        if (!text.contains("#EXT-X-START", ignoreCase = true)) {
            return delegate.parse(uri, ByteArrayInputStream(bytes))
        }
        val filtered = text
            .lineSequence()
            .filterNot { it.trimStart().startsWith("#EXT-X-START", ignoreCase = true) }
            .joinToString("\n")
        return delegate.parse(uri, ByteArrayInputStream(filtered.toByteArray(Charsets.UTF_8)))
    }
}
