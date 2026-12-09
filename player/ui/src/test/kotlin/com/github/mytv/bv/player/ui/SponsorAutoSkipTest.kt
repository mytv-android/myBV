package com.github.mytv.bv.player.ui

import com.github.mytv.bv.player.entity.SponsorSegment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SponsorAutoSkipTest {

    @Test
    fun messageAtStartSkipsOnceAndIgnoresRepeatCallbacks() {
        val harness = Harness()
        harness.segments = listOf(segment(30.0, 40.0))
        harness.position = 10_000L

        harness.tick()
        assertEquals(30_000L, harness.host.scheduledPosition)
        assertEquals(emptyList(), harness.skips)

        harness.position = 30_000L
        harness.host.fire()
        assertEquals(listOf(40_000L), harness.skips)

        // 一次性消息可能被内核重复回调，不能把用户越跳越远
        harness.host.fire()
        harness.tick()
        assertEquals(listOf(40_000L), harness.skips)
    }

    @Test
    fun pollingFallbackSkipsWhenSchedulingIsUnsupported() {
        val harness = Harness()
        harness.host.scheduleSupported = false
        harness.segments = listOf(segment(30.0, 40.0))
        harness.position = 30_500L

        harness.tick()
        assertEquals(listOf(40_000L), harness.skips)

        harness.tick()
        assertEquals(listOf(40_000L), harness.skips)
    }

    @Test
    fun staleGenerationMessageDoesNotSkip() {
        val harness = Harness()
        harness.segments = listOf(segment(30.0, 40.0))
        harness.position = 10_000L
        harness.tick()

        val staleCallback = harness.host.onReached
        harness.host.sourceGeneration = 1L
        harness.position = 30_000L
        staleCallback?.invoke()

        assertEquals(emptyList(), harness.skips)
        // 新源上重新排队，旧时间轴的标记没有生效
        harness.tick()
        assertEquals(30_000L, harness.host.scheduledPosition)
        harness.host.fire()
        assertEquals(listOf(40_000L), harness.skips)
    }

    @Test
    fun canceledScheduleIgnoresItsLateCallback() {
        val harness = Harness()
        harness.segments = listOf(segment(30.0, 40.0))
        harness.position = 10_000L
        harness.tick()
        val lateCallback = harness.host.onReached

        // 用户手动 seek：排程被取消，设置仍然开着
        harness.skip.onManualSeek(10_000L)
        assertEquals(0, harness.host.pendingCount)

        // 取消前的那次消息这时才回调上来，不能执行
        harness.position = 30_000L
        lateCallback?.invoke()
        assertEquals(emptyList(), harness.skips)
    }

    @Test
    fun disablingTheSettingBlocksAPendingCallbackBeforeTheNextTick() {
        val harness = Harness()
        harness.segments = listOf(segment(30.0, 40.0))
        harness.position = 10_000L
        harness.tick()
        val callback = harness.host.onReached

        // 用户刚关掉跳过，下一次轮询还没跑到：消息也不能执行
        harness.enabled = false
        harness.position = 30_000L
        callback?.invoke()
        assertEquals(emptyList(), harness.skips)
    }

    @Test
    fun requeuedSameSegmentIgnoresTheOldCallback() {
        val harness = Harness()
        harness.segments = listOf(segment(30.0, 40.0))
        harness.position = 10_000L
        harness.tick()
        val oldCallback = harness.host.onReached

        // 关闭再打开：旧排程作废，同一区间重新排队，令牌已经不同
        harness.enabled = false
        harness.tick()
        harness.enabled = true
        harness.tick()
        assertEquals(1, harness.host.pendingCount)

        harness.position = 30_000L
        oldCallback?.invoke()
        assertEquals(emptyList(), harness.skips)

        // 新排程的正常回调照旧生效
        harness.host.fire()
        assertEquals(listOf(40_000L), harness.skips)
    }

    @Test
    fun earlyMessageDoesNotCutBeforeSegmentStart() {
        val harness = Harness()
        harness.segments = listOf(segment(30.0, 40.0))
        harness.position = 10_000L
        harness.tick()

        // 内核提前回调，还没进区间：不能剪正片
        harness.position = 29_000L
        harness.host.fire()
        assertEquals(emptyList(), harness.skips)

        // 真正进入区间后由轮询兜底
        harness.position = 30_100L
        harness.tick()
        assertEquals(listOf(40_000L), harness.skips)
    }

    @Test
    fun segmentNearTheVeryStartStillSkipsWhenItActuallyBegins() {
        val harness = Harness()
        harness.segments = listOf(segment(1.0, 5.0))
        harness.position = 0L
        harness.tick()

        // 首帧附近就提前回调，不能抢在片段开始前剪掉正片
        harness.host.fire()
        assertEquals(emptyList(), harness.skips)

        harness.position = 1_050L
        harness.tick()
        assertEquals(listOf(5_000L), harness.skips)
    }

    @Test
    fun pausedDoesNotSkipUntilPlaybackResumes() {
        val harness = Harness()
        harness.segments = listOf(segment(30.0, 40.0))
        harness.playing = false
        harness.position = 35_000L

        harness.tick()
        assertEquals(emptyList(), harness.skips)

        harness.playing = true
        harness.tick()
        assertEquals(listOf(40_000L), harness.skips)
    }

    @Test
    fun disabledSettingCancelsPendingAndNeverSkips() {
        val harness = Harness()
        harness.segments = listOf(segment(30.0, 40.0))
        harness.position = 10_000L
        harness.tick()
        assertEquals(1, harness.host.pendingCount)

        harness.enabled = false
        harness.tick()
        assertEquals(0, harness.host.pendingCount)

        harness.position = 30_500L
        harness.tick()
        assertEquals(emptyList(), harness.skips)
    }

    @Test
    fun manualSeekInsideSegmentIsTreatedAsHandled() {
        val harness = Harness()
        harness.segments = listOf(segment(30.0, 40.0))

        harness.skip.onManualSeek(35_000L)
        harness.position = 35_000L
        harness.tick()

        assertEquals(emptyList(), harness.skips)
    }

    @Test
    fun segmentRefreshKeepsProcessedAndDoesNotRelyOnIndex() {
        val harness = Harness()
        harness.segments = listOf(segment(30.0, 40.0))
        harness.position = 10_000L
        harness.tick()
        harness.position = 30_000L
        harness.host.fire()
        assertEquals(listOf(40_000L), harness.skips)

        // 同 CID 刷新：新列表顺序变了，还多了下一段；已跳过的段不能重跳
        harness.skip.onSegments(
            listOf(
                segment(60.0, 70.0),
                segment(30.0, 40.0),
            )
        )
        harness.position = 30_500L
        harness.tick()
        assertEquals(listOf(40_000L), harness.skips)

        harness.position = 59_000L
        harness.tick()
        assertEquals(60_000L, harness.host.scheduledPosition)
        harness.position = 60_000L
        harness.host.fire()
        assertEquals(listOf(40_000L, 70_000L), harness.skips)
    }

    @Test
    fun newCidAllowsTheSameSegmentToBeSkippedAgain() {
        val harness = Harness()
        harness.skip.onCidChange(1L)
        harness.segments = listOf(segment(30.0, 40.0))
        harness.position = 30_000L
        harness.tick()
        assertEquals(listOf(40_000L), harness.skips)

        harness.skip.onCidChange(2L)
        harness.position = 30_500L
        harness.tick()
        assertEquals(listOf(40_000L, 40_000L), harness.skips)
    }

    @Test
    fun unknownDurationDropsOldMessagesWithoutTriggering() {
        val harness = Harness()
        harness.segments = listOf(segment(30.0, 40.0))
        harness.position = 10_000L
        harness.tick()
        assertEquals(1, harness.host.pendingCount)

        // 刚换源，时长还没出来：旧时间轴的消息必须全部作废
        harness.duration = 0L
        harness.tick()
        assertEquals(0, harness.host.pendingCount)
        assertNull(harness.host.onReached)
        assertEquals(emptyList(), harness.skips)
    }

    @Test
    fun prefetchWindowScalesWithPlaybackSpeed() {
        val normal = Harness()
        normal.segments = listOf(segment(40.0, 50.0))
        normal.position = 10_000L
        normal.tick(speed = 1f)
        assertEquals(emptyList(), normal.host.prefetched)

        val fast = Harness()
        fast.segments = listOf(segment(40.0, 50.0))
        fast.position = 10_000L
        fast.tick(speed = 2f)
        assertEquals(listOf(50_000L), fast.host.prefetched)

        fast.tick(speed = 2f)
        assertEquals(listOf(50_000L), fast.host.prefetched)
    }

    @Test
    fun skipItselfNeverCancelsTheLandingPrefetch() {
        val harness = Harness()
        harness.segments = listOf(segment(40.0, 50.0))
        harness.position = 25_000L
        harness.tick()
        assertEquals(listOf(50_000L), harness.host.prefetched)

        // 消息在区间起点触发，跳转正在消费刚预取的落点
        harness.position = 40_000L
        harness.host.fire()
        assertEquals(listOf(50_000L), harness.skips)
        assertEquals(0, harness.host.prefetchCancels)

        // 跳转后的下一次轮询也不能把缓存/读取清掉
        harness.position = 50_000L
        harness.tick()
        assertEquals(0, harness.host.prefetchCancels)
    }

    @Test
    fun pollingFallbackSkipKeepsPrefetchAlive() {
        val harness = Harness()
        harness.host.scheduleSupported = false
        harness.segments = listOf(segment(40.0, 50.0))
        harness.position = 25_000L
        harness.tick()
        assertEquals(listOf(50_000L), harness.host.prefetched)

        harness.position = 40_500L
        harness.tick()
        assertEquals(listOf(50_000L), harness.skips)
        assertEquals(0, harness.host.prefetchCancels)
    }

    @Test
    fun manualSeekCancelsTheLandingPrefetch() {
        val harness = Harness()
        harness.segments = listOf(segment(40.0, 50.0))
        harness.position = 25_000L
        harness.tick()
        assertEquals(listOf(50_000L), harness.host.prefetched)

        harness.skip.onManualSeek(25_000L)
        assertEquals(1, harness.host.prefetchCancels)
    }

    @Test
    fun disablingSkippingCancelsTheLandingPrefetch() {
        val harness = Harness()
        harness.segments = listOf(segment(40.0, 50.0))
        harness.position = 25_000L
        harness.tick()

        harness.enabled = false
        harness.tick()
        assertEquals(1, harness.host.prefetchCancels)

        // 关闭后持续轮询不应反复调用取消
        harness.tick()
        assertEquals(1, harness.host.prefetchCancels)
    }

    @Test
    fun leavingThePlayerCancelsTheLandingPrefetch() {
        val harness = Harness()
        harness.segments = listOf(segment(40.0, 50.0))
        harness.position = 25_000L
        harness.tick()

        harness.skip.dispose()
        assertEquals(1, harness.host.prefetchCancels)
    }

    @Test
    fun sourceReplacementDoesNotCancelTheNewSourcesPrefetch() {
        val harness = Harness()
        harness.segments = listOf(segment(40.0, 50.0))
        harness.position = 25_000L
        harness.tick()

        // 播放器自己换源时已丢弃旧缓存，这里不要再补一次取消
        harness.host.sourceGeneration = 1L
        harness.tick()
        assertEquals(0, harness.host.prefetchCancels)
        assertEquals(listOf(50_000L, 50_000L), harness.host.prefetched)
    }

    private fun segment(start: Double, end: Double) =
        SponsorSegment(start = start, end = end, category = "sponsor")

    private class Harness {
        val host = FakeHost()
        val skips = mutableListOf<Long>()
        var position = 0L
        var playing = true
        var buffering = false
        var enabled = true
        var duration = 100_000L

        /** 与生产一致：片段列表在刷新时就交给策略，而不是等下一次轮询 */
        var segments: List<SponsorSegment> = emptyList()
            set(value) {
                field = value
                skip.onSegments(value)
            }

        val skip = SponsorAutoSkip(
            host = host,
            onSkip = { skips += it },
            canSkipNow = { playing || buffering },
            isEnabledNow = { enabled },
            currentPositionMs = { position },
            nowMs = { 0L },
        )

        fun tick(speed: Float = 1f) {
            skip.onProgressTick(
                enabled = enabled,
                playing = playing,
                buffering = buffering,
                speed = speed,
                durationMs = duration,
            )
        }
    }

    private class FakeHost : SponsorSkipHost {
        override var sourceGeneration = 0L
        var scheduleSupported = true
        var scheduledPosition: Long? = null
        var onReached: (() -> Unit)? = null

        val pendingCount: Int get() = if (onReached != null) 1 else 0

        override fun scheduleSponsorMessage(
            positionMs: Long,
            onReached: () -> Unit,
        ): (() -> Unit)? {
            if (!scheduleSupported) return null
            scheduledPosition = positionMs
            this.onReached = onReached
            return {
                this.onReached = null
            }
        }

        override fun prefetchSponsorLanding(targetMs: Long) {
            prefetched += targetMs
        }

        override fun cancelSponsorPrefetch() {
            prefetchCancels += 1
        }

        val prefetched = mutableListOf<Long>()
        var prefetchCancels = 0

        fun fire() {
            onReached?.invoke()
        }
    }
}
