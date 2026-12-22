package com.github.mytv.bv.player.danmaku.model

import android.graphics.Bitmap
import com.github.mytv.bv.player.danmaku.DanmakuFilter

internal enum class DanmakuCacheState {
    Init,
    Rendering,
    Rendered,
}

internal class DanmakuItem(
    val data: Danmaku,
) {
    /** 实际画出来的文字；合并重复时带次数 */
    @Volatile var displayText: String = data.text

    // 屏蔽规则的判定结果，规则没变就不重算
    var filterKey: DanmakuFilter? = null
    var blocked: Boolean = false

    @Volatile var cacheBitmap: Bitmap? = null
    @Volatile var cacheGeneration: Int = -1
    @Volatile var cacheState: DanmakuCacheState = DanmakuCacheState.Init

    // Active state (action thread only)
    var isActive: Boolean = false
    var kind: DanmakuKind = DanmakuKind.SCROLL
    var lane: Int = 0
    var startTimeMs: Int = 0
    var durationMs: Int = 0
    var pxPerMs: Float = 0f
    var textWidthPx: Float = 0f

    var fontSizeMul: Float = 0f

    fun timeMs(): Int = data.positionMs
}
