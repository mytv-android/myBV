package com.github.mytv.bv.player.highenergy

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HighEnergyCurveTest {

    @Test
    fun officialCurveKeepsShapeAndNormalisesPeak() {
        val samples = listOf(0.0, 100.0, 50.0, 200.0, 25.0)
        val curve = HighEnergyCurve.fromPbp(samples, stepSec = 3.0, durationMs = 15_000L)

        assertEquals(5, curve.size)
        assertEquals(1f, curve.max())
        assertEquals(0f, curve.min())
        // 峰值出现在第 4 个采样点，位置不能被重排
        assertEquals(3, curve.indexOfFirst { it == 1f })
        assertTrue(curve.all { it in 0f..1f })
    }

    @Test
    fun officialCurveAcceptsSmallSpanJitter() {
        // 官方 span 是「向上取整到步长」的片长，实测最多差一个步长
        val samples = List(68) { 1.0 + it }
        val curve = HighEnergyCurve.fromPbp(samples, stepSec = 3.0, durationMs = 199_000L)
        assertTrue(curve.isNotEmpty())
    }

    @Test
    fun officialCurveRejectsDurationMismatch() {
        // 真实案例：payload 覆盖 95×9=855s，视频实际只有 213s（旧版/别的分 P 的数据）
        val samples = List(95) { it.toDouble() }
        assertEquals(
            emptyList(),
            HighEnergyCurve.fromPbp(samples, stepSec = 9.0, durationMs = 213_000L),
        )
    }

    @Test
    fun officialCurveDownsamplesLongPayload() {
        val samples = List(500) { (it % 37).toDouble() }
        val curve = HighEnergyCurve.fromPbp(samples, stepSec = 1.0, durationMs = 500_000L)
        assertEquals(120, curve.size)
        assertEquals(1f, curve.max())
    }

    @Test
    fun officialCurveWithoutKnownDurationSkipsSpanCheck() {
        val samples = List(20) { it.toDouble() }
        assertTrue(HighEnergyCurve.fromPbp(samples, stepSec = 5.0, durationMs = 0L).isNotEmpty())
    }

    @Test
    fun officialCurveRejectsUnusablePayloads() {
        // 单点、全零（常数）、NaN、非法步长都没有可画的信息
        assertEquals(emptyList(), HighEnergyCurve.fromPbp(listOf(1.0), 3.0, 3_000L))
        assertEquals(emptyList(), HighEnergyCurve.fromPbp(List(10) { 7.0 }, 3.0, 30_000L))
        assertEquals(
            emptyList(),
            HighEnergyCurve.fromPbp(listOf(0.0, Double.NaN, 2.0), 3.0, 9_000L),
        )
        assertEquals(emptyList(), HighEnergyCurve.fromPbp(List(10) { it.toDouble() }, 0.0, 30_000L))
        assertEquals(emptyList(), HighEnergyCurve.fromPbp(emptyList(), 3.0, 30_000L))
    }

    @Test
    fun danmakuFallbackBuildsCurveWithPeakAtBusiestStretch() {
        val durationMs = 60_000L
        // 30s 附近弹幕最密，片头几乎没有
        val positions = buildList {
            addAll(List(3) { it * 500 })
            addAll(List(60) { 30_000 + (it % 10) * 100 })
            addAll(List(3) { 59_000 + it })
        }
        val curve = HighEnergyCurve.fromDanmaku(positions, durationMs)

        assertTrue(curve.size in 24..72)
        assertEquals(1f, curve.max())
        val peakIndex = curve.indexOfFirst { it == 1f }
        assertTrue(peakIndex > curve.size / 3, "peak index=$peakIndex size=${curve.size}")
    }

    @Test
    fun danmakuFallbackRejectsTooShortOrTooSparseInput() {
        assertEquals(
            emptyList(),
            HighEnergyCurve.fromDanmaku(List(50) { it * 100 }, durationMs = 5_000L),
        )
        assertEquals(
            emptyList(),
            HighEnergyCurve.fromDanmaku(List(10) { it * 4_000 }, durationMs = 60_000L),
        )
    }

    @Test
    fun danmakuFallbackRejectsFlatDistribution() {
        // 每桶恰好一条弹幕：没有起伏，画出来是直线
        val durationMs = 60_000L
        val buckets = 24
        val positions = List(buckets) { it * (durationMs / buckets).toInt() }
        assertEquals(emptyList(), HighEnergyCurve.fromDanmaku(positions, durationMs))
    }

    @Test
    fun danmakuFallbackRejectsTruncatedList() {
        // 长视频 + 上千条弹幕却只覆盖前 100s：XML 接口被截断的特征
        val durationMs = 600_000L
        val positions = List(1_200) { (it * 80) % 100_000 }
        assertEquals(emptyList(), HighEnergyCurve.fromDanmaku(positions, durationMs))
    }
}
