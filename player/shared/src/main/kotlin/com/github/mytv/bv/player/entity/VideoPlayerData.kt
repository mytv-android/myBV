package com.github.mytv.bv.player.entity

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuMaskSegment
import dev.aaa1115910.biliapi.entity.video.Subtitle
import dev.aaa1115910.biliapi.http.entity.video.ClipInfo
import dev.aaa1115910.biliapi.entity.video.VideoShot
import dev.aaa1115910.bilisubtitle.entity.SubtitleItem
import com.github.mytv.bv.player.danmaku.DanmakuFilter
import com.github.mytv.bv.player.danmaku.model.Danmaku
import com.github.mytv.bv.player.danmaku.DanmakuLaneDensity

/**
 * 播放进度以可变 State 持有：CompositionLocal 的值保持不变，
 * 只有真正读取对应字段的组件才会在进度更新时重组。
 */
@Stable
class VideoPlayerSeekData {
    var duration by mutableLongStateOf(1L)
    var position by mutableLongStateOf(0L)
    var bufferedPercentage by mutableIntStateOf(0)
}

data class VideoPlayerSeekThumbData(
    val idleIcon: String = "",
    val movingIcon: String = "",
)

data class VideoPlayerVideoInfoData(
    val width: Int = 0,
    val height: Int = 0,
    val codec: String = "",
    val title: String = "Title",
    val partTitle: String = "PartTitle",
)

data class VideoPlayerClockData(
    val hour: Int = 0,
    val minute: Int = 0,
    val second: Int = 0,
)

data class VideoPlayerLogsData(
    val logs: String = "",
)

/** 续播信息：[lastPlayed] 是起播时跳到的历史进度（毫秒），0 表示从头播。 */
data class VideoPlayerHistoryData(
    val lastPlayed: Int = 0,
)

data class VideoPlayerPaymentData(
    val needPay: Boolean = false,
    val epid: Int = 0,
    /** 正在播放可试看的付费内容 */
    val isPreviewPlayback: Boolean = false,
    /** 起播后短暂显示「试看」提示 */
    val showPreviewTip: Boolean = false,
)

/** 互动视频的选项数据（VideoPlayerV3ViewModel 的互动状态机透出）。 */
data class VideoPlayerInteractiveData(
    /** 当前在播互动视频 */
    val isInteractive: Boolean = false,
    /** 播完当前节点后显示选项对话框 */
    val showDialog: Boolean = false,
    /** 当前节点的选项（待选分支，或已走过的节点路径） */
    val options: List<VideoListInteractiveNode> = emptyList(),
)

data class VideoPlayerLoadStateData(
    val loadState: RequestState = RequestState.Ready,
    val errorMessage: String = "",
)

data class VideoPlayerStateData(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isError: Boolean = false,
    val exception: Exception? = null,
    /** 已续播：显示「确认从头播放」的临时提示 */
    val showBackToHistory: Boolean = false,
    /** 正在播片头片尾，需要提示或给跳过按钮时不为空 */
    val pgcClipTip: PgcClipTip? = null,
)

/** 空降助手片段分类；[apiValue] 与上游接口保持一致。 */
enum class SponsorSegmentCategory(val apiValue: String) {
    Sponsor("sponsor"),
    SelfPromo("selfpromo"),
}

/** 空降助手标注的推广片段，单位为秒（接口返回带小数）。 */
data class SponsorSegment(
    val start: Double,
    val end: Double,
    val category: String = "",
)

data class VideoPlayerConfigData(
    val availableResolutions: List<Resolution> = emptyList(),
    val availableVideoCodec: List<VideoCodec> = emptyList(),
    val availableAudio: List<Audio> = emptyList(),
    val availableSubtitleTracks: List<Subtitle> = emptyList(),
    val availableVideoList: List<VideoListItem> = emptyList(),
    val currentVideoCid: Long = 0,
    val currentResolution: Resolution = Resolution.R240P,
    val currentVideoCodec: VideoCodec = VideoCodec.AVC,
    val currentVideoAspectRatio: VideoAspectRatio = VideoAspectRatio.Default,
    val currentVideoSpeed: Float = 1f,
    val currentAudio: Audio = Audio.A192K,
    val currentDanmakuEnabled: Boolean = true,
    val currentDanmakuEnabledList: List<DanmakuType> = listOf(),
    val currentDanmakuSize: DanmakuSize = DanmakuSize.S2,
    val currentDanmakuScale: Float = 1f,
    val currentDanmakuTransparency: DanmakuTransparency = DanmakuTransparency.T1,
    val currentDanmakuOpacity: Float = 1f,
    val currentDanmakuArea: Float = 1f,
    val currentDanmakuMask: Boolean = false,
    val currentDanmakuLaneDensity: DanmakuLaneDensity = DanmakuLaneDensity.Standard,
    val currentDanmakuRollingDurationFactor: Float = 1f,
    val currentDanmakuFilterLevel: Int = 0,
    val currentSubtitleId: Long = 0,
    val currentSubtitleData: List<SubtitleItem> = emptyList(),
    val currentSubtitleFontSize: TextUnit = 24.sp,
    val currentSubtitleBackgroundOpacity: Float = 0.4f,
    val currentSubtitleBottomPadding: Dp = 12.dp,
    val currentPlayMode: PlayMode = PlayMode.Sequential,
    val incognitoMode: Boolean = false,
    val longPressAction: PlayerLongPressAction = PlayerLongPressAction.SpeedUp,
    val longPressSpeed: Float = 2f,
    /** PGC 片头/片尾配置；null 表示当前视频没有（UGC 恒为 null） */
    val clipInfoList: List<ClipInfo>? = null,
    /** 播到 PGC 片头片尾时怎么办 */
    val pgcClipSkip: PgcClipSkipMode = PgcClipSkipMode.Off,
    /** 自动跳过空降助手标注的 UP 推广/赞助片段，默认关闭 */
    val skipSponsorSegments: Boolean = false,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    /**
     * 高能进度条：完整时间轴上等距的 0..1 热度采样（数据层负责归一与降采样，只在非平坦时发布）。
     * 只用于在播放器进度条上方画一条纯展示的曲线；空列表表示没有数据，不画也不占位。
     */
    val highEnergyCurve: List<Float> = emptyList(),
    /** 是否在左下角显示播放器加载日志 */
    val showPlayerLogs: Boolean = true,
    /** 是否显示调试信息（时间 / 分辨率 / 码率 / 编码） */
    val showDebugInfo: Boolean = false,
    /** 播放中是否在屏幕底部显示细进度条（设置项，默认关闭） */
    val showProgressBar: Boolean = false,
    /**
     * 视频画面渲染方式，默认 [VideoRenderMode.SurfaceView]。
     * 由调用方进播放页时读一次 Prefs 后传入，播放过程中不变。
     */
    val currentVideoRenderMode: VideoRenderMode = VideoRenderMode.SurfaceView,
    /**
     * 播放器自身的音量（0..1），与系统音量独立。
     * 由调用方进播放页时读一次 Prefs 后传入；播放菜单里调节后同步更新这里。
     */
    val currentVideoVolume: Float = 1f,
    /** 播放面板里的一组偏好；播放器内改动通过 onPanelSettingsChange 交给调用方保存 */
    val panel: PlayerPanelSettings = PlayerPanelSettings(),
    /** 能选的配音，第一项是原声；不到两项时不显示 */
    val availableAudioLanguages: List<AudioLanguage> = emptyList(),
    val currentAudioLanguage: String = "",
    /** 已经合并好的屏蔽规则 */
    val danmakuFilter: DanmakuFilter = DanmakuFilter(),
    /** 当前视频的弹幕，按时间排好序，给弹幕列表用 */
    val danmakuList: List<Danmaku> = emptyList(),
    /** 第二字幕，-1 表示不显示 */
    val currentSecondarySubtitleId: Long = -1L,
    val currentSecondarySubtitleData: List<SubtitleItem> = emptyList(),
    /** 字幕时间偏移（毫秒），正数表示字幕晚出现；只管这个视频 */
    val subtitleOffsetMs: Long = 0L,
    /** 字幕加载失败的原因；不影响播放，在字幕面板里重试 */
    val subtitleError: String? = null,
)

data class VideoPlayerDanmakuMasksData(
    val danmakuMasks: List<DanmakuMaskSegment> = emptyList(),
)

data class VideoPlayerVideoShotData(
    val videoShot: VideoShot? = null,
)

/** 调试信息取值函数：调试层按固定间隔调用，拿到的是播放内核的实时状态。 */
data class VideoPlayerDebugInfoData(
    val debugInfo: () -> String = { "" },
)

val LocalVideoPlayerSeekData = compositionLocalOf { VideoPlayerSeekData() }
val LocalVideoPlayerSeekThumbData = compositionLocalOf { VideoPlayerSeekThumbData() }
val LocalVideoPlayerVideoInfoData = compositionLocalOf { VideoPlayerVideoInfoData() }
val LocalVideoPlayerClockData = compositionLocalOf { VideoPlayerClockData() }
val LocalVideoPlayerLogsData = compositionLocalOf { VideoPlayerLogsData() }
val LocalVideoPlayerHistoryData = compositionLocalOf { VideoPlayerHistoryData() }
val LocalVideoPlayerPaymentData = compositionLocalOf { VideoPlayerPaymentData() }
val LocalVideoPlayerInteractiveData = compositionLocalOf { VideoPlayerInteractiveData() }
val LocalVideoPlayerLoadStateData = compositionLocalOf { VideoPlayerLoadStateData() }
val LocalVideoPlayerStateData = compositionLocalOf { VideoPlayerStateData() }
val LocalVideoPlayerConfigData = compositionLocalOf { VideoPlayerConfigData() }
val LocalVideoPlayerDanmakuMasksData = compositionLocalOf { VideoPlayerDanmakuMasksData() }
val LocalVideoPlayerVideoShotData = compositionLocalOf { VideoPlayerVideoShotData() }
val LocalVideoPlayerDebugInfoData = compositionLocalOf { VideoPlayerDebugInfoData() }