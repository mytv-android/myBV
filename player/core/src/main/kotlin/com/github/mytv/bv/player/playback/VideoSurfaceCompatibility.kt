package com.github.mytv.bv.player.playback

import android.media.MediaCodecList
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 运行期更换视频输出 Surface 时，部分 SoC 的硬解码器不支持
 * [android.media.MediaCodec.setOutputSurface]：切换时会抛
 * `IllegalArgumentException`（NVT），或切换后首帧照常但之后每帧
 * `dequeueBuffer failed: INVALID_OPERATION`（Amlogic），或干脆一直黑屏（TPV）。
 *
 * 共享播放器在多个页面 / PlayerView 之间交接时，media3 默认对在役解码器调
 * `setOutputSurface`，撞上这些解码器就播放失败（code=1004）或黑屏。
 * 正确做法是「Surface 变化即释放并重建解码器」，也就是 media3 的
 * `codecNeedsSetOutputSurfaceWorkaround` 机制；由 [SurfaceRecreateCompatHolder]
 * 作为一个整机开关控制，见设置项「换面重建解码器」。
 *
 * 这里的解码器名单只用于算出厂默认值，不要在播放路径里按名字分支。
 */

/** 已知「换面即坏」的视频解码器名前缀（大小写不敏感）。 */
fun decoderHasKnownSurfaceSwitchIssue(name: String): Boolean =
    name.startsWith("OMX.amlogic.", ignoreCase = true) ||
        name.startsWith("c2.amlogic.", ignoreCase = true) ||
        name.startsWith("OMX.NVT.", ignoreCase = true) ||
        name.startsWith("c2.nvt.", ignoreCase = true)

/** 已知厂商缺陷机型：机身属该厂商时不看解码器名单也默认开启。 */
private fun isTpvDevice(): Boolean =
    Build.MANUFACTURER?.equals("TPV", ignoreCase = true) == true

/** 设备是否存在命中名单的视频解码器；查询失败（如 JVM 单测的 stub）按 false。 */
private fun deviceHasAffectedDecoder(): Boolean = runCatching {
    MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any {
        !it.isEncoder && decoderHasKnownSurfaceSwitchIssue(it.name)
    }
}.getOrDefault(false)

/**
 * 「换面重建解码器」的出厂默认值：命中已知问题解码器，或机身属已知厂商缺陷机型时为 true，
 * 其余设备（含查询失败）为 false。整个判定包在 runCatching 里，JVM 单测环境下
 * （[Build.MANUFACTURER] 为 null、[MediaCodecList] 是 stub）必须安全落到 false，不能崩。
 *
 * 只在进程内算一次；查询放在 lazy 里，避免类加载时就碰 Android framework。
 */
val deviceDefaultsToSurfaceRecreateCompat: Boolean by lazy {
    runCatching {
        isTpvDevice() || deviceHasAffectedDecoder()
    }.getOrDefault(false)
}

/**
 * 「换面重建解码器」开关的进程级镜像：渲染器在解码器初始化时要同步读到，
 * 所以用一个进程内可变状态，而不是每次去读设置存储。
 *
 * 新播放器创建时由播放选项写入（见 `ExoMediaPlayer.initPlayer`），
 * 之后用户在手势 / 设置里切换会再次刷新；渲染器只在解码器初始化那一刻取一次值，
 * 因此切换只对「下一次解码器初始化」生效，符合预期。
 */
object SurfaceRecreateCompatHolder {
    val enabled = MutableStateFlow(false)
}
