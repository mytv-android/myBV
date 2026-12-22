package com.github.mytv.bv.player.ui

import android.content.Context
import com.github.mytv.bv.player.danmaku.DanmakuLaneDensity
import com.github.mytv.bv.player.entity.AudioChannelMode
import com.github.mytv.bv.player.entity.AudioLanguage
import com.github.mytv.bv.player.entity.DanmakuType
import com.github.mytv.bv.player.entity.SleepTimerAction
import dev.aaa1115910.biliapi.entity.video.Subtitle
import dev.aaa1115910.biliapi.entity.video.SubtitleType
import kotlin.math.abs

// 触屏面板和电视菜单共用的选项名称；公开的几个设置页也用

fun AudioChannelMode.label(context: Context): String = context.getString(
    when (this) {
        AudioChannelMode.Stereo -> R.string.player_ui_channel_stereo
        AudioChannelMode.Mono -> R.string.player_ui_channel_mono
        AudioChannelMode.Left -> R.string.player_ui_channel_left
        AudioChannelMode.Right -> R.string.player_ui_channel_right
        AudioChannelMode.Swap -> R.string.player_ui_channel_swap
    }
)

fun SleepTimerAction.label(context: Context): String = context.getString(
    when (this) {
        SleepTimerAction.Pause -> R.string.player_ui_sleep_action_pause
        SleepTimerAction.Home -> R.string.player_ui_sleep_action_home
        SleepTimerAction.Exit -> R.string.player_ui_sleep_action_exit
    }
)

internal fun DanmakuType.label(context: Context): String = context.getString(
    when (this) {
        DanmakuType.Top -> R.string.player_ui_danmaku_type_top
        DanmakuType.Bottom -> R.string.player_ui_danmaku_type_bottom
        else -> R.string.player_ui_danmaku_type_rolling
    }
)

internal fun DanmakuLaneDensity.label(context: Context): String = context.getString(
    when (this) {
        DanmakuLaneDensity.Sparse -> R.string.player_ui_danmaku_density_sparse
        DanmakuLaneDensity.Standard -> R.string.player_ui_danmaku_density_standard
        DanmakuLaneDensity.Dense -> R.string.player_ui_danmaku_density_dense
    }
)

internal fun AudioLanguage.label(context: Context): String =
    if (isAi) context.getString(R.string.player_ui_ai_name, name) else name

/** 滚动弹幕的快慢；存的是「飘过一屏的时长倍数」，越大越慢。 */
internal enum class DanmakuSpeed(val durationFactor: Float, val labelRes: Int) {
    VerySlow(1.6f, R.string.player_ui_danmaku_speed_very_slow),
    Slow(1.3f, R.string.player_ui_danmaku_speed_slow),
    Normal(1f, R.string.player_ui_danmaku_speed_normal),
    Fast(0.75f, R.string.player_ui_danmaku_speed_fast),
    VeryFast(0.5f, R.string.player_ui_danmaku_speed_very_fast);

    companion object {
        /** 设置页能调出中间值，这里取最接近的一档 */
        fun of(factor: Float): DanmakuSpeed = entries.minBy { abs(it.durationFactor - factor) }
    }
}

/** 机器生成的字幕在名字后面写明（AI） */
internal fun Subtitle.label(context: Context): String {
    if (type != SubtitleType.AI) return langDoc
    val name = langDoc.replace(AutoSuffix, "").trim()
    return context.getString(R.string.player_ui_ai_name, name.ifEmpty { lang })
}

private val AutoSuffix = Regex("[（(](自动生成|自动翻译|AI)[^）)]*[）)]")

/** 「晚 0.5 秒」「早 1.2 秒」 */
internal fun formatSubtitleOffset(context: Context, offsetMs: Long): String {
    if (offsetMs == 0L) return context.getString(R.string.player_ui_subtitle_offset_none)
    val seconds = (abs(offsetMs) / 100 / 10f).toString()
    return context.getString(
        if (offsetMs > 0) R.string.player_ui_subtitle_offset_late else R.string.player_ui_subtitle_offset_early,
        seconds,
    )
}

/** 1.2 万条 */
internal fun formatDanmakuCount(context: Context, count: Int): String = if (count >= 10_000) {
    context.getString(R.string.player_ui_danmaku_count_wan, String.format(java.util.Locale.US, "%.1f", count / 10_000f))
} else {
    context.getString(R.string.player_ui_danmaku_count, count)
}
