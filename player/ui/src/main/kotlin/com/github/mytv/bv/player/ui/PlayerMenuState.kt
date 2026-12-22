@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class,
)

package com.github.mytv.bv.player.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import dev.aaa1115910.biliapi.entity.video.Subtitle
import com.github.mytv.bv.player.danmaku.DanmakuLaneDensity
import com.github.mytv.bv.player.entity.Audio
import com.github.mytv.bv.player.entity.AudioLanguage
import com.github.mytv.bv.player.entity.DanmakuType
import com.github.mytv.bv.player.entity.PlayMode
import com.github.mytv.bv.player.entity.PlaybackSpeed
import com.github.mytv.bv.player.entity.PlayerPanelSettings
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.player.entity.VideoAspectRatio
import com.github.mytv.bv.player.entity.VideoCodec
import com.github.mytv.bv.player.entity.VideoListItem
import com.github.mytv.bv.player.entity.VideoOrientation
import com.github.mytv.bv.player.entity.VideoPlayerConfigData
import kotlin.math.abs

/**
 * 播放器菜单的统一状态（第 11 节第 5 条）：分辨率、编码、音质、倍速、画面比例、
 * 弹幕开关 / 类型 / 大小 / 透明度 / 区域 / 蒙版 / 密度 / 等级过滤、字幕轨道 / 字号 / 背景 / 边距、播放模式。
 *
 * 触摸端的侧边面板和电视端的菜单面板都读写它：
 * - 读：当前值来自调用方提供的 `LocalVideoPlayerConfigData`（即 VideoPlayerV3ViewModel 的状态），
 *   由 [BvPlayerScreen] 每次组合时同步进来；
 * - 写：调用 `select*` / `set*`，先做播放器侧的处理（切换后回到原进度、更新弹幕配置、调整画面比例…），
 *   再回调 [BvPlayerScreen] 上对应的 `on*Change` 回调，由调用方持久化到 ViewModel / Prefs。
 *
 * 一般不需要自己创建；需要在播放器外部读取或修改菜单值时，用 [rememberPlayerMenuState] 创建后传给 [BvPlayerScreen]。
 */
@Stable
class PlayerMenuState internal constructor() {
    internal var config: VideoPlayerConfigData by mutableStateOf(VideoPlayerConfigData())
    internal var handlers: PlayerMenuHandlers? = null

    /** 面板里新增的一组偏好。改动当场生效，同时交给调用方保存。 */
    var panel: PlayerPanelSettings by mutableStateOf(PlayerPanelSettings())
        internal set

    /** 旋转和镜像，只管这次播放 */
    var orientation: VideoOrientation by mutableStateOf(VideoOrientation())
        internal set

    // ---------- 画面 / 音频 ----------
    /** 可选分辨率，从高到低。 */
    val availableResolutions: List<Resolution> get() = config.availableResolutions.sortedByDescending { it.code }
    val resolution: Resolution get() = config.currentResolution
    val availableVideoCodecs: List<VideoCodec> get() = config.availableVideoCodec
    val videoCodec: VideoCodec get() = config.currentVideoCodec

    /** 可选音质，从高到低。 */
    val availableAudios: List<Audio> get() = config.availableAudio.sortedByDescending { it.ordinal }
    val audio: Audio get() = config.currentAudio
    val speed: Float get() = config.currentVideoSpeed

    /** 长按时用的倍速 */
    val longPressSpeed: Float
        get() = if (panel.gestures.longPressFollowSpeed) {
            (speed * 2).coerceAtMost(PlaybackSpeed.MAX)
        } else {
            panel.longPressSpeed
        }
    val audioLanguages: List<AudioLanguage> get() = config.availableAudioLanguages
    val audioLanguage: String get() = config.currentAudioLanguage
    /** 播放器自身的音量（0..1），与系统音量独立 */
    val volume: Float get() = config.currentVideoVolume
    val aspectRatio: VideoAspectRatio get() = config.currentVideoAspectRatio

    // ---------- 弹幕 ----------
    val danmakuEnabled: Boolean get() = config.currentDanmakuEnabled
    val danmakuTypes: List<DanmakuType> get() = config.currentDanmakuEnabledList
    val danmakuScale: Float get() = config.currentDanmakuScale
    val danmakuOpacity: Float get() = config.currentDanmakuOpacity
    val danmakuArea: Float get() = config.currentDanmakuArea
    val danmakuMask: Boolean get() = config.currentDanmakuMask
    val danmakuLaneDensity: DanmakuLaneDensity get() = config.currentDanmakuLaneDensity
    val danmakuFilterLevel: Int get() = config.currentDanmakuFilterLevel

    /** 滚动弹幕飘过一屏的时长倍数，越大越慢 */
    val danmakuDuration: Float get() = config.currentDanmakuRollingDurationFactor

    // ---------- 字幕 ----------
    val subtitleTracks: List<Subtitle> get() = config.availableSubtitleTracks
    val subtitleId: Long get() = config.currentSubtitleId
    val secondarySubtitleId: Long get() = config.currentSecondarySubtitleId
    val subtitleOffsetMs: Long get() = config.subtitleOffsetMs
    val subtitleError: String? get() = config.subtitleError
    val subtitleFontSize: TextUnit get() = config.currentSubtitleFontSize
    val subtitleBackgroundOpacity: Float get() = config.currentSubtitleBackgroundOpacity
    val subtitleBottomPadding: Dp get() = config.currentSubtitleBottomPadding

    // ---------- 其他 ----------
    val playMode: PlayMode get() = config.currentPlayMode
    val videoList: List<VideoListItem> get() = config.availableVideoList
    val currentVideoCid: Long get() = config.currentVideoCid
    val showDebugInfo: Boolean get() = config.showDebugInfo

    /** 某类弹幕当前是否显示（「全部」包含所有类型）。 */
    fun isDanmakuTypeShown(type: DanmakuType): Boolean =
        danmakuTypes.contains(DanmakuType.All) || danmakuTypes.contains(type)

    fun selectResolution(resolution: Resolution) {
        handlers?.onResolutionChange?.invoke(resolution)
    }

    fun selectVideoCodec(codec: VideoCodec) {
        handlers?.onCodecChange?.invoke(codec)
    }

    fun selectAudio(audio: Audio) {
        handlers?.onAudioChange?.invoke(audio)
    }

    fun setSpeed(speed: Float) {
        val target = PlaybackSpeed.snap(speed)
        handlers?.onPlaySpeedChange?.invoke(target)
        if (!panel.speedSessionOnly) updatePanel { it.copy(defaultSpeed = target) }
    }

    /** 1 倍、默认倍速和长按倍速不能从常用里删掉 */
    internal fun isSpeedPresetRemovable(speed: Float): Boolean =
        listOf(1f, panel.defaultSpeed, panel.longPressSpeed).none { abs(it - speed) < 0.001f }

    fun updatePanel(transform: (PlayerPanelSettings) -> PlayerPanelSettings) {
        val next = transform(panel)
        if (next == panel) return
        panel = next
        handlers?.onPanelSettingsChange?.invoke(next)
    }

    internal fun rotate() {
        orientation = orientation.copy(rotation = (orientation.rotation + 90) % 360)
    }

    internal fun toggleMirror() {
        orientation = orientation.copy(mirrored = !orientation.mirrored)
    }

    fun selectAudioLanguage(language: AudioLanguage) {
        handlers?.onAudioLanguageChange?.invoke(language)
    }

    fun setDanmakuDuration(factor: Float) {
        handlers?.onDanmakuDurationChange?.invoke(factor)
    }

    /** 播放器自身音量（0..1），与系统音量独立 */
    fun setVolume(volume: Float) {
        handlers?.onVolumeChange?.invoke(volume)
    }

    fun setAspectRatio(aspectRatio: VideoAspectRatio) {
        handlers?.onAspectRatioChange?.invoke(aspectRatio)
    }

    fun setDanmakuEnabled(enabled: Boolean) {
        handlers?.onDanmakuEnabledChange?.invoke(enabled)
    }

    fun setDanmakuTypes(types: List<DanmakuType>) {
        handlers?.onDanmakuTypesChange?.invoke(types)
    }

    /**
     * 切换某类弹幕的显示。规则照搬旧电视菜单：勾选「全部」= 全部类型；取消「全部」= 空；
     * 在「全部」状态下取消某一项会去掉「全部」；其余三项都勾上时自动补上「全部」。
     */
    fun toggleDanmakuType(type: DanmakuType) {
        val current = danmakuTypes
        if (type == DanmakuType.All) {
            setDanmakuTypes(if (current.contains(DanmakuType.All)) emptyList() else DanmakuType.entries)
            return
        }
        val concrete = DanmakuType.entries - DanmakuType.All
        val base = if (current.contains(DanmakuType.All)) concrete else current.filter { it != DanmakuType.All }
        val next = if (base.contains(type)) base - type else base + type
        setDanmakuTypes(if (next.containsAll(concrete)) DanmakuType.entries else next)
    }

    fun setDanmakuScale(scale: Float) {
        handlers?.onDanmakuScaleChange?.invoke(scale)
    }

    fun setDanmakuOpacity(opacity: Float) {
        handlers?.onDanmakuOpacityChange?.invoke(opacity)
    }

    fun setDanmakuArea(area: Float) {
        handlers?.onDanmakuAreaChange?.invoke(area)
    }

    fun setDanmakuMask(enabled: Boolean) {
        handlers?.onDanmakuMaskChange?.invoke(enabled)
    }

    fun setDanmakuLaneDensity(density: DanmakuLaneDensity) {
        handlers?.onDanmakuLaneDensityChange?.invoke(density)
    }

    fun setDanmakuFilterLevel(level: Int) {
        handlers?.onDanmakuFilterLevelChange?.invoke(level)
    }

    fun selectSubtitle(subtitle: Subtitle) {
        handlers?.onSubtitleChange?.invoke(subtitle)
    }

    fun setSubtitleFontSize(size: TextUnit) {
        handlers?.onSubtitleSizeChange?.invoke(size)
    }

    fun setSubtitleBackgroundOpacity(opacity: Float) {
        handlers?.onSubtitleBackgroundOpacityChange?.invoke(opacity)
    }

    fun setSubtitleBottomPadding(padding: Dp) {
        handlers?.onSubtitleBottomPaddingChange?.invoke(padding)
    }

    fun setPlayMode(playMode: PlayMode) {
        handlers?.onPlayModeChange?.invoke(playMode)
    }

    fun setShowDebugInfo(show: Boolean) {
        handlers?.onShowDebugInfoChange?.invoke(show)
    }
}

/** 菜单写入时的处理（播放器侧逻辑 + 调用方回调），由 [BvPlayerScreen] 绑定。 */
internal class PlayerMenuHandlers(
    val onResolutionChange: (Resolution) -> Unit,
    val onCodecChange: (VideoCodec) -> Unit,
    val onAudioChange: (Audio) -> Unit,
    val onPlaySpeedChange: (Float) -> Unit,
    /** 播放器自身音量（0..1），与系统音量独立 */
    val onVolumeChange: (Float) -> Unit,
    val onAspectRatioChange: (VideoAspectRatio) -> Unit,
    val onDanmakuEnabledChange: (Boolean) -> Unit,
    val onDanmakuTypesChange: (List<DanmakuType>) -> Unit,
    val onDanmakuScaleChange: (Float) -> Unit,
    val onDanmakuOpacityChange: (Float) -> Unit,
    val onDanmakuAreaChange: (Float) -> Unit,
    val onDanmakuMaskChange: (Boolean) -> Unit,
    val onDanmakuLaneDensityChange: (DanmakuLaneDensity) -> Unit,
    val onDanmakuFilterLevelChange: (Int) -> Unit,
    val onSubtitleChange: (Subtitle) -> Unit,
    val onSubtitleSizeChange: (TextUnit) -> Unit,
    val onSubtitleBackgroundOpacityChange: (Float) -> Unit,
    val onSubtitleBottomPaddingChange: (Dp) -> Unit,
    val onPlayModeChange: (PlayMode) -> Unit,
    val onShowDebugInfoChange: (Boolean) -> Unit,
    val onPanelSettingsChange: (PlayerPanelSettings) -> Unit,
    val onAudioLanguageChange: (AudioLanguage) -> Unit,
    val onDanmakuDurationChange: (Float) -> Unit,
)

/** 创建一个 [PlayerMenuState]，传给 [BvPlayerScreen] 的 `menuState` 参数。 */
@Composable
fun rememberPlayerMenuState(): PlayerMenuState = remember { PlayerMenuState() }
