package com.github.mytv.bv.player.ui

import kotlin.test.Test
import kotlin.test.assertEquals

/** 缓冲指示的空降防闪窗口：只压住跳转落地那一小段，普通起播和真实卡顿照旧立即显示 */
class SponsorSkipFlickerGateTest {

    private var nowMs = 0L
    private val gate = SponsorSkipFlickerGate { nowMs }

    @Test
    fun normalStartupBufferingIsNotSuppressed() {
        // 没有执行过空降跳转：普通起播/手动拖动的缓冲必须立即显示
        assertEquals(0L, gate.remainingSuppressionMs())
    }

    @Test
    fun sponsorSkipSuppressesOnlyTheLandingFlicker() {
        nowMs = 10_000L
        gate.onSponsorSkip()
        assertEquals(SPONSOR_SKIP_FLICKER_WINDOW_MS, gate.remainingSuppressionMs())

        nowMs += 400L
        assertEquals(SPONSOR_SKIP_FLICKER_WINDOW_MS - 400L, gate.remainingSuppressionMs())
    }

    @Test
    fun persistentBufferingRecoversWhenTheWindowEnds() {
        nowMs = 5_000L
        gate.onSponsorSkip()

        nowMs = 5_000L + SPONSOR_SKIP_FLICKER_WINDOW_MS
        assertEquals(0L, gate.remainingSuppressionMs())

        // 窗口早已过去，之后再缓冲属于真实卡顿，不能被压制
        nowMs += 60_000L
        assertEquals(0L, gate.remainingSuppressionMs())
    }
}
