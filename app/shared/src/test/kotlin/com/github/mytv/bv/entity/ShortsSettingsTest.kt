package com.github.mytv.bv.entity

import kotlin.test.Test
import kotlin.test.assertEquals

class ShortsSettingsTest {

    @Test
    fun `falls back to device default when global area is not configured`() {
        assertEquals(ShortsDanmakuArea.Few, ShortsDanmakuArea.fromGlobalArea(null, ShortsDanmakuArea.Few))
        assertEquals(ShortsDanmakuArea.Half, ShortsDanmakuArea.fromGlobalArea(null, ShortsDanmakuArea.Half))
        assertEquals(ShortsDanmakuArea.Half, ShortsDanmakuArea.fromGlobalArea(-1f, ShortsDanmakuArea.Half))
        assertEquals(ShortsDanmakuArea.Few, ShortsDanmakuArea.fromGlobalArea(Float.NaN, ShortsDanmakuArea.Few))
    }

    @Test
    fun `maps configured global area to nearest shorts preset`() {
        assertEquals(ShortsDanmakuArea.Few, ShortsDanmakuArea.fromGlobalArea(0.25f, ShortsDanmakuArea.Half))
        assertEquals(ShortsDanmakuArea.Few, ShortsDanmakuArea.fromGlobalArea(0.35f, ShortsDanmakuArea.Half))
        assertEquals(ShortsDanmakuArea.Half, ShortsDanmakuArea.fromGlobalArea(0.5f, ShortsDanmakuArea.Few))
        assertEquals(ShortsDanmakuArea.Half, ShortsDanmakuArea.fromGlobalArea(0.75f, ShortsDanmakuArea.Few))
        assertEquals(ShortsDanmakuArea.Full, ShortsDanmakuArea.fromGlobalArea(0.8f, ShortsDanmakuArea.Few))
        assertEquals(ShortsDanmakuArea.Full, ShortsDanmakuArea.fromGlobalArea(1f, ShortsDanmakuArea.Half))
    }
}
