package com.github.mytv.bv.player

import android.view.Surface
import com.github.mytv.bv.player.entity.AudioLoudness
import com.github.mytv.bv.player.entity.PlayerAudioEffects

abstract class AbstractVideoPlayer {
    /** 播放器事件回调 */
    protected var mPlayerEventListener: VideoPlayerListener? = null

    /**
     * 初始化播放器实例
     * 视频播放器第一步：创建视频播放器
     */
    abstract fun initPlayer()

    /** 设置请求头 */
    abstract fun setHeader(headers: Map<String, String>)

    /** 设置播放地址（单地址，行为与之前完全一致） */
    abstract fun playUrl(videoUrl: String? = null, audioUrl: String? = null)

    /**
     * 设置候选播放地址列表：用第一个地址起播，播放失败或频繁缓冲时自动切到下一个候选。
     *
     * 默认实现只播放第一个地址（等价于旧签名），需要自动切换的播放器实现应覆盖此方法。
     * [videoUrls] 为空时不会起播。
     */
    open fun playUrl(videoUrls: List<String>, audioUrls: List<String> = emptyList()) {
        playUrl(videoUrls.firstOrNull(), audioUrls.firstOrNull())
    }

    /** 运行时开关「播放失败/频繁缓冲自动切候选」；默认实现忽略（仅单地址能力） */
    open fun setCdnFailoverEnabled(enabled: Boolean) {}

    /**
     * 候选地址耗尽后请求新的播放地址。[positionMs] 是卡死时的播放位置，调用方刷新地址后应续播。
     * 回调在播放器主线程触发；仅支持候选切换的播放器需要覆盖此方法。
     */
    open fun setSourceRefreshHandler(handler: ((positionMs: Long) -> Unit)?) {}

    /** 通知播放器刷新地址失败，允许看门狗继续重试；默认实现忽略。 */
    open fun onSourceRefreshFailed() {}

    /** 开始新的播放会话或用户手动换源时，清空上一轮的刷新 / 卡死恢复状态。 */
    open fun resetSourceRefreshState() {}

    /** 准备开始播放 */
    abstract fun prepare()

    /** 播放 */
    abstract fun start()

    /** 暂停 */
    abstract fun pause()

    /** 停止 */
    abstract fun stop()

    /** 重置播放器 */
    abstract fun reset()

    /** 是否正在播放 */
    abstract val isPlaying: Boolean

    /**
     * 是否想播（用户没有主动暂停）。起播等待、缓冲时 [isPlaying] 为 false，这里是 true。
     * 判断「离开前台之前本来要不要播」用它；默认实现按 [isPlaying]。
     */
    open val playWhenReady: Boolean
        get() = isPlaying

    /** 跳转播放位置 */
    abstract fun seekTo(time: Long)

    /** 换源后，上一条时间轴上的空降消息和预取标记不再有效。 */
    open val sponsorSourceGeneration: Long get() = 0L

    /** 在媒体时间到达时回调一次；返回取消函数，不支持精确调度时交给进度轮询。 */
    open fun scheduleSponsorMessage(positionMs: Long, onReached: () -> Unit): (() -> Unit)? = null

    /** 只预热当前媒体的空降落点，不等待网络，也不改变播放位置。 */
    open fun prefetchSponsorLanding(targetMs: Long) {}
    open fun cancelSponsorPrefetch() {}

    /** 释放播放器 */
    abstract fun release()

    /** 当前播放位置 */
    abstract val currentPosition: Long

    /** 视频总时长 */
    abstract val duration: Long

    /** 缓冲百分比 */
    abstract val bufferedPercentage: Int

    /** 设置其他播放配置 */
    abstract fun setOptions()

    /**
     * 把一块 Surface 设为视频输出面；null 表示摘掉当前输出面。
     *
     * 「TextureView / GLSurfaceView」渲染方式用（见 [BvVideoPlayer] 的 renderMode）：
     * Surface 由 App 自己创建，调用方负责在它失效前先置空。不同内核的等价调用是
     * ExoPlayer `setVideoSurface` / IJK `setSurface` / VLC `vlcVout.setVideoSurface`。
     *
     * 切换渲染方式、Surface 重建时都遵循「**先置空、再设新的**」：同尺寸的新 Surface 会让
     * 解码器销毁并重建输出，同时泄漏图形缓冲，所以不能每次重组都重设一次。
     * 默认实现忽略（没有自建 Surface 能力的内核）。
     */
    open fun setVideoSurface(surface: Surface?) {}

    /** 最近一次把输出面交给内核的归属标记，见 [setVideoSurface]（带 owner）与 [setVideoSurfaceOwner]。 */
    private var videoSurfaceOwner: Any? = null

    /**
     * 把一块 Surface 设为视频输出面并登记归属 [owner]；传 null 表示摘掉当前输出面，
     * 但**只有当前输出面仍归 [owner] 持有时**才真的摘。
     *
     * 同一个内核先后挂到不同画面 View 上时（进出画中画、切换渲染方式），新 View 在组合阶段就先把自己的面
     * 交给内核，旧 View 的收尾清理却排在后面执行。旧 View 不带归属地摘面，会把新 View 的输出面——连同
     * PlayerView 登记在内核里的 Surface 回调——一起摘掉，内核从此不再往新面上画（退出画中画后画面一直黑）。
     * 所以画面 View 一律走这个带归属的入口：设面后来者生效，摘面只允许当前持有者。
     */
    fun setVideoSurface(surface: Surface?, owner: Any) {
        if (surface != null) {
            videoSurfaceOwner = owner
            setVideoSurface(surface)
        } else if (videoSurfaceOwner === owner) {
            videoSurfaceOwner = null
            setVideoSurface(null)
        }
    }

    /**
     * 登记输出面的归属：画面 View 已经通过别的途径把自己的面交给了内核
     * （SurfaceView 渲染方式下 PlayerView 在 `setPlayer` 里自己 `setVideoSurfaceView`，
     * 之后 Surface 重建也由它登记在内核里的回调直接换面）。
     */
    fun setVideoSurfaceOwner(owner: Any) {
        videoSurfaceOwner = owner
    }

    /** 播放速度 */
    abstract var speed: Float

    /**
     * 播放器自身的音量（0..1），与系统音量相互独立：调小它不影响系统媒体音量，
     * 系统音量照旧通过 [android.media.AudioManager] 调节。
     *
     * 内核创建时由 [VideoPlayerOptions.volume] 给出初值，播放过程中可随时改写（播放菜单里调音量）。
     * 内核已释放时写入无效，读取返回 1f。
     */
    abstract var volume: Float

    /**
     * 推入本集的响度元数据，null 表示没有元数据（旁路）。
     *
     * 换集/换清晰度后都必须重新推一次：处理器按当前元数据算静态增益，
     * 不推会沿用上一集的值。
     */
    open fun setAudioLoudness(loudness: AudioLoudness?) {}

    /** 音量均衡、增益、声道、跳过静音，播放中随时可改；默认实现忽略 */
    open fun setAudioEffects(effects: PlayerAudioEffects) {}

    /** 当前媒体是否为直播流（HLS 直播窗口等场景需要区分点播/直播行为） */
    open val isLive: Boolean
        get() = false

    /** 当前缓冲的网速 */
    abstract val tcpSpeed: Long

    /** 调试信息 */
    abstract val debugInfo: String

    /** 视频宽度 */
    abstract val videoWidth: Int

    /** 视频高度 */
    abstract val videoHeight: Int

    /**
     * 绑定VideoView，监听播放异常，完成，开始准备，视频size变化，视频信息等操作
     */
    fun setPlayerEventListener(playerEventListener: VideoPlayerListener?) {
        mPlayerEventListener = playerEventListener
    }
}
