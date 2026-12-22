package com.github.mytv.bv.player.ui

import androidx.compose.runtime.Stable
import androidx.compose.ui.unit.Dp
import com.github.mytv.bv.player.danmaku.model.Danmaku
import com.github.mytv.bv.player.entity.AudioLanguage
import com.github.mytv.bv.player.entity.SleepTimerAction
import com.github.mytv.bv.player.entity.SleepTimerState
import dev.aaa1115910.biliapi.entity.video.Subtitle

/** 准备发出去的一条弹幕。 */
data class DanmakuDraft(
    val text: String = "",
    /** 1 滚动、5 顶部、4 底部 */
    val mode: Int = Danmaku.MODE_SCROLL,
    val fontSize: Int = FONT_STANDARD,
    /** RGB */
    val color: Int = 0xFFFFFF,
) {
    companion object {
        const val MAX_LENGTH = 100
        const val FONT_STANDARD = 25
        const val FONT_SMALL = 18

        val Colors = listOf(
            0xFFFFFF, 0xFE0302, 0xFF7204, 0xFFAA02, 0xFFD302, 0xFFFF00, 0xA0EE00,
            0x00CD00, 0x019899, 0x4266BE, 0x89D5FF, 0xCC0273, 0x222222, 0x9B9B9B,
        )
    }
}

data class DanmakuLikeInfo(val count: Int, val liked: Boolean)

/**
 * 播放器里要靠调用方完成的动作：账号相关的弹幕操作、字幕文件、配音、睡眠定时。
 * 默认都是「不支持」，对应入口不显示，所以离线播放、刷刷不用传。
 */
@Stable
open class PlayerExtraActions {
    // ---------- 弹幕 ----------

    /** 能发弹幕、点赞、举报 */
    open val danmakuInteractive: Boolean get() = false
    open val isLoggedIn: Boolean get() = false

    /** UP 主关闭弹幕时的说明；null 表示能发 */
    open val danmakuClosedReason: String? get() = null

    open fun openLogin() = Unit

    /** 返回失败原因，null 表示发出去了 */
    open suspend fun sendDanmaku(draft: DanmakuDraft, positionMs: Long): String? = "这里不能发弹幕"

    open suspend fun loadDanmakuLikes(dmids: List<Long>): Map<Long, DanmakuLikeInfo> = emptyMap()

    /** 返回是否成功；失败提示由实现方给出 */
    open suspend fun likeDanmaku(danmaku: Danmaku, like: Boolean): Boolean = false

    open fun copyDanmaku(danmaku: Danmaku) = Unit
    open fun openDanmakuBlock(danmaku: Danmaku) = Unit
    open fun openDanmakuReport(danmaku: Danmaku) = Unit
    open fun openDanmakuRecall(danmaku: Danmaku) = Unit

    /** 电视：打开一条弹幕的操作菜单 */
    open fun openDanmakuMenu(danmaku: Danmaku, seekTo: () -> Unit) = seekTo()

    /** 电视：打开发弹幕的窗口 */
    open fun openDanmakuComposer(positionMs: Long) = Unit

    /** 屏蔽规则条数；null 表示没有规则页入口 */
    open val danmakuRuleCount: Int? get() = null
    open fun openDanmakuRules() = Unit

    // ---------- 字幕 ----------

    /** 支持第二字幕、本地字幕、另存、重试 */
    open val subtitleTools: Boolean get() = false

    /** null 表示不显示 */
    open fun selectSecondarySubtitle(subtitle: Subtitle?) = Unit
    open fun retrySubtitle() = Unit
    open fun openLocalSubtitle() = Unit
    open fun exportSubtitle() = Unit
    open fun setSubtitleOffset(offsetMs: Long) = Unit

    // ---------- 声音 ----------

    /** 切换配音；换好播放地址后调用 [afterChange] 回到原来的进度 */
    open fun selectAudioLanguage(language: AudioLanguage, afterChange: suspend () -> Unit) = Unit

    // ---------- 睡眠定时 ----------

    /** null 表示不支持 */
    open val sleepTimer: SleepTimerState? get() = null

    /** [minutes] 为 0 时关闭 */
    open fun setSleepTimer(minutes: Int, waitForEnd: Boolean, action: SleepTimerAction) = Unit
}

/** 触屏全屏时画面和面板怎么摆。折叠信息由调用方换算好传进来。 */
sealed interface PlayerPanelPlacement {
    /** 面板从右侧滑出，盖在画面上 */
    data object Overlay : PlayerPanelPlacement

    /** 桌面半开：画面在上半屏，面板一直在下半屏 */
    data class Bottom(val top: Dp, val hinge: Dp) : PlayerPanelPlacement

    /**
     * 左右两屏：面板占满右屏。
     *
     * @param keepSplit 中间有物理铰链，画面一直留在左屏，不跨铰链
     */
    data class End(val start: Dp, val hinge: Dp, val keepSplit: Boolean) : PlayerPanelPlacement
}
