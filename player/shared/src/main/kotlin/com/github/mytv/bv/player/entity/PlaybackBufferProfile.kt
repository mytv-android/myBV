package com.github.mytv.bv.player.entity

import android.content.Context
import com.github.mytv.bv.player.shared.R

/**
 * 起播与恢复缓冲档位。
 *
 * 门限只决定“攒够多少媒体数据就开始播”，不改变 ExoPlayer 的最小 / 最大缓冲目标。
 * 低门限起播快，但高码率或 CDN 抖动时更容易立刻见底；高档位多等一会儿换稳定。
 */
enum class PlaybackBufferProfile(
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    private val strRes: Int,
) {
    Fast(300, 1_000, R.string.buffer_profile_fast),
    Balanced(1_000, 2_000, R.string.buffer_profile_balanced),
    Stable(2_500, 5_000, R.string.buffer_profile_stable);

    fun getDisplayName(context: Context) = context.getString(strRes)
}
