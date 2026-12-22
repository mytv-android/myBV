package com.github.mytv.bv.player

import com.github.mytv.bv.player.entity.AudioBalanceLevel
import com.github.mytv.bv.player.entity.PlaybackBufferProfile

data class VideoPlayerOptions(
    val userAgent: String? = null,
    val referer: String? = null,
    val enableFfmpegAudioRenderer: Boolean = false,
    /** 跳过音频静音段；仅 2.5 倍速及以上真正生效，默认关闭 */
    val enableSkipSilence: Boolean = false,
    /** 音量均衡的初始挡位；播放中改动见 [AbstractVideoPlayer.setAudioEffects] */
    val audioBalanceLevel: AudioBalanceLevel = AudioBalanceLevel.Off,
    /** 起播与恢复缓冲档位；只在新播放器创建时读取，默认均衡 1 秒 */
    val bufferProfile: PlaybackBufferProfile = PlaybackBufferProfile.Balanced,
    /**
     * 播放器自身的音量（0..1），与系统音量相互独立。
     * 新内核创建时应用到 ExoPlayer.volume，播放过程中改动见 [AbstractVideoPlayer.volume]。
     */
    val volume: Float = 1f,
    /**
     * 通过候选列表接口起播时，播放失败/频繁缓冲自动切下一个地址。
     * 仅影响新签名 [AbstractVideoPlayer.playUrl] 的列表重载，单地址调用行为不变，默认开启。
     */
    val enableCdnFailover: Boolean = true,
    /**
     * 「换面重建解码器」：开启后 Surface 变化即释放并重建视频解码器
     * （media3 的 codecNeedsSetOutputSurfaceWorkaround），
     * 规避部分 SoC 硬解不支持运行期 setOutputSurface 导致的黑屏 / 播放失败。
     * 只在新建播放器时读一次；出厂默认值按设备解码器自动判定，见
     * [com.github.mytv.bv.player.playback.deviceDefaultsToSurfaceRecreateCompat]。
     */
    val surfaceRecreateCompat: Boolean = false
)