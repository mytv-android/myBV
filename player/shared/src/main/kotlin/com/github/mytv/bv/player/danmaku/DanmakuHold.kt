package com.github.mytv.bv.player.danmaku

import android.graphics.RectF
import com.github.mytv.bv.player.danmaku.model.Danmaku

/** 点中后停住的一条弹幕和它在画面里的位置（px）。 */
class DanmakuHold(val danmaku: Danmaku, val bounds: RectF)
