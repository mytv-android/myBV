package com.github.mytv.bv.ui.feature.live

import com.github.mytv.bv.player.danmaku.DanmakuLaneDensity
import kotlin.test.Test
import kotlin.test.assertEquals

class LivePlaybackDanmakuConfigTest {

    @Test
    fun `forwards global danmaku settings into live danmaku settings`() {
        val settings = LiveDanmakuSettings.fromGlobal(
            scale = 1.25f,
            opacity = 0.7f,
            area = 0.25f,
            laneDensity = DanmakuLaneDensity.Sparse,
            durationMultiplier = 1.4f,
        )

        assertEquals(125, settings.textSizeScale)
        assertEquals(0.7f, settings.opacity, 0.0001f)
        assertEquals(0.25f, settings.area, 0.0001f)
        assertEquals(DanmakuLaneDensity.Sparse, settings.laneDensity)
        assertEquals(1.4f, settings.durationMultiplier, 0.0001f)
    }

    @Test
    fun `clamps out-of-range values defensively`() {
        val settings = LiveDanmakuSettings.fromGlobal(
            scale = 0f,
            opacity = 1.5f,
            area = 0f,
            laneDensity = DanmakuLaneDensity.Dense,
            durationMultiplier = 5f,
        )

        assertEquals(1, settings.textSizeScale)
        assertEquals(1f, settings.opacity, 0.0001f)
        assertEquals(0.05f, settings.area, 0.0001f)
        assertEquals(DanmakuLaneDensity.Dense, settings.laneDensity)
        assertEquals(2f, settings.durationMultiplier, 0.0001f)
    }
}
