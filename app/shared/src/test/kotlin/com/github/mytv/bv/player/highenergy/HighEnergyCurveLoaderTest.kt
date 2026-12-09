package com.github.mytv.bv.player.highenergy

import com.github.mytv.bv.network.PbpCurvePayload
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * 高能进度条的协调顺序回归：不联网、不碰播放器，只用假数据复现真实的
 * 「选集 → 官方请求 → 弹幕加载」交错顺序。
 *
 * 这里刻意用 Unconfined：`start()` 后官方任务会立刻挂起到假请求上，
 * 完成假请求就等于真实里官方响应到达，断言的是顺序而不是时序。
 */
class HighEnergyCurveLoaderTest {

    @Test
    fun officialCurveStartsAtSelectionAndDoesNotWaitForDanmaku() {
        val gate = CompletableDeferred<PbpCurvePayload?>()
        var fetchCount = 0
        val published = mutableListOf<Pair<HighEnergySelection, List<Float>>>()
        val loader = loader(
            fetchOfficial = { _, _ ->
                fetchCount++
                gate.await()
            },
            publish = { selection, curve -> published += selection to curve },
        )

        val selection = loader.start(1L, 11L)
        // 选集那一刻官方请求就已经发出，此时一条弹幕都还没加载
        assertEquals(1, fetchCount)
        assertTrue(published.isEmpty())

        gate.complete(officialPayload())
        assertEquals(listOf(selection.token), published.map { it.first.token })
        assertEquals(officialPayloadSize, published.single().second.size)
        // 官方数据发布后再补弹幕，也不能再画一次
        loader.provideDanmaku(selection, danmakuPositions())
        assertEquals(1, published.size)
    }

    @Test
    fun lateDanmakuOfOldSelectionDoesNotCancelNewCurve() {
        val firstGate = CompletableDeferred<PbpCurvePayload?>()
        val secondGate = CompletableDeferred<PbpCurvePayload?>()
        val published = mutableListOf<Pair<HighEnergySelection, List<Float>>>()
        val loader = loader(
            fetchOfficial = { aid, _ -> if (aid == 1L) firstGate.await() else secondGate.await() },
            publish = { selection, curve -> published += selection to curve },
        )

        val first = loader.start(1L, 11L)
        val second = loader.start(2L, 22L)

        // 旧选集的弹幕在换集之后才加载完：必须被丢弃，而不是取消新选集的任务
        loader.provideDanmaku(first, danmakuPositions())
        firstGate.complete(officialPayload())
        assertTrue(published.isEmpty())

        // 新选集仍然活着，官方数据照常发布
        secondGate.complete(officialPayload())
        assertEquals(listOf(second.token), published.map { it.first.token })
    }

    @Test
    fun danmakuFirstStillWaitsForOfficialCurve() {
        val gate = CompletableDeferred<PbpCurvePayload?>()
        val published = mutableListOf<Pair<HighEnergySelection, List<Float>>>()
        val loader = loader(
            fetchOfficial = { _, _ -> gate.await() },
            publish = { selection, curve -> published += selection to curve },
        )

        val selection = loader.start(1L, 11L)
        // 弹幕比官方数据先到：不能先画兜底曲线，必须等官方结果
        loader.provideDanmaku(selection, danmakuPositions())
        assertTrue(published.isEmpty())

        gate.complete(officialPayload())
        // 官方数据点数 30，兜底桶数是 24..72 里的另一个值，据此区分是哪条链路画的
        assertEquals(officialPayloadSize, published.single().second.size)
    }

    @Test
    fun danmakuFallbackIsUsedOnlyWhenOfficialCurveIsMissing() {
        val gate = CompletableDeferred<PbpCurvePayload?>()
        val published = mutableListOf<Pair<HighEnergySelection, List<Float>>>()
        val loader = loader(
            fetchOfficial = { _, _ -> gate.await() },
            publish = { selection, curve -> published += selection to curve },
        )

        val selection = loader.start(1L, 11L)
        loader.provideDanmaku(selection, danmakuPositions())
        // 官方还没返回，先不画
        assertTrue(published.isEmpty())

        gate.complete(null)
        val curve = published.single().second
        assertTrue(curve.size in 24..72, "size=${curve.size}")
        assertEquals(1f, curve.max())
    }

    @Test
    fun reselectingSameVideoKeepsPerSelectionIdentity() {
        val gates = List(3) { CompletableDeferred<PbpCurvePayload?>() }
        var fetchIndex = 0
        val published = mutableListOf<Pair<HighEnergySelection, List<Float>>>()
        val loader = loader(
            fetchOfficial = { _, _ -> gates[fetchIndex++].await() },
            publish = { selection, curve -> published += selection to curve },
        )

        // A → B → A：第三次虽然 aid/cid 和第一次完全一样，也是新的选集身份
        val firstA = loader.start(1L, 11L)
        val secondB = loader.start(2L, 22L)
        val thirdA = loader.start(1L, 11L)
        assertNotEquals(firstA.token, thirdA.token)

        // 第一次 A 的官方数据晚到：aid/cid 相同也不能写入
        gates[0].complete(officialPayload())
        assertTrue(published.isEmpty())
        // B 的官方数据同样晚到
        gates[1].complete(officialPayload())
        assertTrue(published.isEmpty())

        gates[2].complete(officialPayload())
        assertEquals(listOf(thirdA.token), published.map { it.first.token })
        assertEquals(secondB.aid, 2L)
    }

    @Test
    fun cancelDropsLateResult() {
        val gate = CompletableDeferred<PbpCurvePayload?>()
        val published = mutableListOf<Pair<HighEnergySelection, List<Float>>>()
        val loader = loader(
            fetchOfficial = { _, _ -> gate.await() },
            publish = { selection, curve -> published += selection to curve },
        )

        loader.start(1L, 11L)
        loader.cancel()
        gate.complete(officialPayload())
        assertTrue(published.isEmpty())
    }

    // ---------------------------------------------------------------- 工具

    private fun loader(
        fetchOfficial: suspend (aid: Long, cid: Long) -> PbpCurvePayload?,
        publish: (HighEnergySelection, List<Float>) -> Unit,
        durationMs: Long = 60_000L,
    ) = HighEnergyCurveLoader(
        scope = CoroutineScope(Dispatchers.Unconfined),
        fetchOfficial = fetchOfficial,
        readDurationMs = { _, _ -> durationMs },
        publish = publish,
        workerDispatcher = Dispatchers.Unconfined,
        mainDispatcher = Dispatchers.Unconfined,
    )

    /** 30 点 × 2s = 60s，正好对上默认片长 */
    private fun officialPayload() = PbpCurvePayload(
        samples = List(30) { (it % 7 + 1).toDouble() },
        stepSec = 2.0,
    )

    private val officialPayloadSize = 30

    /** 60s 视频：30s 附近最密，片头片尾稀疏 */
    private fun danmakuPositions(): List<Int> = buildList {
        addAll(List(3) { it * 400 })
        addAll(List(60) { 30_000 + (it % 10) * 100 })
        addAll(List(3) { 59_000 + it })
    }
}
