package com.github.mytv.bv.player.entity

/** 倍速的范围和步长：微调按钮、滑块、电视左右键都按它来。 */
object PlaybackSpeed {
    const val MIN = 0.25f
    const val MAX = 5f
    const val STEP = 0.05f

    /** 常用倍速的出厂值 */
    val DefaultPresets: List<Float> = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f)

    /** 对齐到 0.05 一格并限制在范围内 */
    fun snap(speed: Float): Float =
        (Math.round(speed.coerceIn(MIN, MAX) / STEP) * 5) / 100f
}

/** 触屏手势，每一项都能在播放器或设置里改。 */
data class PlayerGestureSettings(
    val brightness: Boolean = true,
    val volume: Boolean = true,
    /** 左边调音量、右边调亮度 */
    val swapSides: Boolean = false,
    val seek: Boolean = true,
    /** 横向划过整个屏幕对应的秒数 */
    val seekSpanSeconds: Int = 90,
    /** 划过整个屏幕 = 整个视频，不按秒数算 */
    val seekByDuration: Boolean = false,
    /** 向左划前进 */
    val reverseSeek: Boolean = false,
    /** 双击左右两侧快退 / 快进；关闭时整个屏幕双击都是暂停 */
    val doubleTapSeek: Boolean = false,
    val doubleTapSeconds: Int = 10,
    /** 中间上滑进全屏、下滑退出全屏 */
    val centerSwipeFullscreen: Boolean = false,
    val pinchZoom: Boolean = true,
    /** 长按时用当前倍速的两倍，不用固定倍速 */
    val longPressFollowSpeed: Boolean = false,
)

/** 声道。只对双声道音轨起作用。 */
enum class AudioChannelMode { Stereo, Mono, Left, Right, Swap }

/** 播放器里能边播边改的声音效果。 */
data class PlayerAudioEffects(
    val balance: AudioBalanceLevel = AudioBalanceLevel.Off,
    /** 音量增益（百分比），100 是原声 */
    val gainPercent: Int = 100,
    val channelMode: AudioChannelMode = AudioChannelMode.Stereo,
    val skipSilence: Boolean = false,
) {
    companion object {
        const val MAX_GAIN = 300
        const val GAIN_STEP = 5
    }
}

/** 弹幕外观里新增的几项；字号、不透明度等沿用原来的字段。 */
data class PlayerDanmakuStyle(
    val bold: Boolean = true,
    /** 描边宽度（px），0 不描边 */
    val strokeWidth: Int = 3,
    val lineHeight: Float = 1f,
    val mergeDuplicates: Boolean = false,
    val showAdvanced: Boolean = true,
) {
    companion object {
        val StrokeWidths = listOf(0, 2, 3, 5)
    }
}

/** 字幕外观；字号、背景、离底部沿用原来的字段。 */
data class PlayerSubtitleStyle(
    /** 1..9，对应 100..900 */
    val weight: Int = 6,
    /** 描边宽度（dp），0..5，每格 0.5 */
    val stroke: Float = 0f,
    /** ARGB */
    val color: Int = -1,
    val atTop: Boolean = false,
    /** 左右边距（dp） */
    val horizontalMargin: Int = 24,
    /** ASS 按文件自带的样式显示 */
    val useFileStyle: Boolean = true,
) {
    companion object {
        val Colors = listOf(
            -1, 0xFFFFE066.toInt(), 0xFF8CE99A.toInt(), 0xFF7CD7FF.toInt(), 0xFFFFA6C9.toInt(), 0xFFFFB266.toInt(),
        )
    }
}

/** 播放面板里新增的偏好，整组读写。 */
data class PlayerPanelSettings(
    val speedPresets: List<Float> = PlaybackSpeed.DefaultPresets,
    /** 默认倍速；不能从常用里删掉 */
    val defaultSpeed: Float = 1f,
    /** 倍速只用于这次播放；关掉后改倍速会同时写进默认倍速 */
    val speedSessionOnly: Boolean = true,
    val longPressSpeed: Float = 2f,
    val gestures: PlayerGestureSettings = PlayerGestureSettings(),
    val audio: PlayerAudioEffects = PlayerAudioEffects(),
    val danmaku: PlayerDanmakuStyle = PlayerDanmakuStyle(),
    val subtitle: PlayerSubtitleStyle = PlayerSubtitleStyle(),
)

/** 画面旋转和镜像，只管这次播放。 */
data class VideoOrientation(
    /** 0 / 90 / 180 / 270，顺时针 */
    val rotation: Int = 0,
    val mirrored: Boolean = false,
) {
    val isIdentity: Boolean get() = rotation == 0 && !mirrored
    val isQuarterTurn: Boolean get() = rotation % 180 != 0
}

/** 一条配音；[code] 为空是原声。 */
data class AudioLanguage(val code: String, val name: String, val isAi: Boolean = false)

enum class SleepTimerAction { Pause, Home, Exit }

/**
 * 睡眠定时的当前状态。
 *
 * @param minutes 设的分钟数，0 表示没开
 * @param endAtElapsedMs 到点时刻（SystemClock.elapsedRealtime）
 */
data class SleepTimerState(
    val minutes: Int = 0,
    val endAtElapsedMs: Long = 0L,
    /** 到点后等当前视频播完 */
    val waitForEnd: Boolean = false,
    val action: SleepTimerAction = SleepTimerAction.Pause,
) {
    val isRunning: Boolean get() = minutes > 0
}
