package com.github.mytv.bv.player.highenergy

/**
 * 高能进度条曲线：按时间均匀分布的热度采样，取值 `0f..1f`，峰值固定为 1。
 *
 * 纯 JVM 数学，不依赖 Android / 网络。播放器只拿到校验过的曲线，
 * 任何异常数据（时长对不上、全零、NaN、太稀疏、被截断）都在这里被拒掉，
 * 返回空列表表示「不画」。
 */
object HighEnergyCurve {
    /** 官方采样最多保留多少个点；再多的点画在电视进度条上也看不出差别 */
    private const val MAX_PBP_BUCKETS = 120

    /** 采样间隔的下限，防止 span 计算出现 0 或负值 */
    private const val MIN_STEP_SEC = 1.0e-3

    /** 兜底曲线的最小视频时长和最小弹幕数，太少会画出误导性的尖峰 */
    const val MIN_DURATION_MS = 10_000L
    const val MIN_DANMAKU_COUNT = 20

    private const val MIN_BUCKETS = 24
    private const val MAX_BUCKETS = 72
    private const val TARGET_BUCKET_MS = 15_000L

    /** 弹幕时间戳允许超出片尾的上限（弹幕服务器偶有越界数据） */
    private const val MAX_TIMESTAMP_SLACK_MS = 5_000L

    /**
     * 单遍 5 抽高斯核（σ≈1 桶），与贝塞尔渲染配合后曲线足够顺滑。
     * 只在兜底曲线用；官方数据由服务端聚合好，保持原样。
     */
    private val gaussianKernel = doubleArrayOf(0.06, 0.24, 0.40, 0.24, 0.06)

    /**
     * 官方 PBP 采样 → 曲线。
     *
     * @param samples `events.default` 原始采样（时间顺序，首点对应 t=0）
     * @param stepSec 一个采样点代表的秒数（`step_sec`）
     * @param durationMs 播放器已知的片长；`<= 0` 表示未知，跳过时长校验
     */
    fun fromPbp(samples: List<Double>, stepSec: Double, durationMs: Long): List<Float> {
        if (samples.size < 2) return emptyList()
        if (!stepSec.isFinite() || stepSec < MIN_STEP_SEC) return emptyList()

        // 官方数据是按 cid 聚合的；分 P 视频共用 aid，如果响应是别的分 P 的，
        // 采样覆盖的时长会和实际片长差一大截，此时宁可不画。
        if (durationMs > 0L) {
            // 采样点数 × 步长一般等于「向上取整到步长」的片长，实测偏差 0~1 个步长；
            // 这里额外留 5% 片长的余量给播放器上报的时长误差。
            val toleranceMs = maxOf(
                (stepSec * 2000.0).toLong(),
                (durationMs * 0.05).toLong(),
                2_000L,
            )
            if (kotlin.math.abs(samples.size * stepSec * 1000.0 - durationMs) > toleranceMs) {
                return emptyList()
            }
        }

        var min = Double.MAX_VALUE
        var max = -Double.MAX_VALUE
        for (value in samples) {
            if (!value.isFinite()) return emptyList()
            if (value < min) min = value
            if (value > max) max = value
        }
        // 全零 / 常数曲线没有任何形状可画
        if (max <= min) return emptyList()

        val bucketCount = minOf(samples.size, MAX_PBP_BUCKETS)
        val range = max - min
        return List(bucketCount) { bucket ->
            val from = (bucket.toLong() * samples.size / bucketCount).toInt()
            val to = ((bucket + 1L) * samples.size / bucketCount).toInt()
                .coerceAtLeast(from + 1)
            var peak = samples[from]
            for (i in from + 1 until minOf(to, samples.size)) {
                if (samples[i] > peak) peak = samples[i]
            }
            ((peak - min) / range).toFloat().coerceIn(0f, 1f)
        }
    }

    /**
     * 兜底曲线：用当前分 P 已经加载的弹幕时间戳统计密度。
     *
     * @param positionsMs 弹幕出现时间（毫秒），顺序无所谓
     * @param durationMs 片长；必须已知，否则时间轴无法对齐
     */
    fun fromDanmaku(positionsMs: List<Int>, durationMs: Long): List<Float> {
        if (durationMs < MIN_DURATION_MS) return emptyList()
        if (positionsMs.size < MIN_DANMAKU_COUNT) return emptyList()

        val bucketCount = chooseBucketCount(durationMs)
        val counts = IntArray(bucketCount)
        var maxTimestampMs = 0L
        var total = 0
        for (position in positionsMs) {
            val ms = position.toLong()
            if (ms < 0L || ms > durationMs + MAX_TIMESTAMP_SLACK_MS) continue
            val clamped = minOf(ms, durationMs)
            val bucket = ((clamped * bucketCount) / durationMs).toInt().coerceAtMost(bucketCount - 1)
            counts[bucket]++
            total++
            if (clamped > maxTimestampMs) maxTimestampMs = clamped
        }
        if (total < MIN_DANMAKU_COUNT) return emptyList()
        // XML 弹幕接口对长视频会截断（约 1200 条），只有前半段数据时密度曲线会把后半段抹平
        if (isLikelyTruncated(durationMs, total, maxTimestampMs)) return emptyList()

        // 全部分桶计数相同说明数据没有起伏，画出来是一条直线
        if (counts.max() <= counts.min()) return emptyList()

        val smoothed = convolveZeroPadded(counts.map { it.toDouble() }.toDoubleArray())
        val peak = smoothed.max()
        if (peak <= 0.0) return emptyList()
        return smoothed.map { (it / peak).toFloat().coerceIn(0f, 1f) }
    }

    /** 目标 15 秒一个桶，按片长取 24..72 个。 */
    private fun chooseBucketCount(durationMs: Long): Int {
        val target = ((durationMs + TARGET_BUCKET_MS / 2) / TARGET_BUCKET_MS).toInt()
        return target.coerceIn(MIN_BUCKETS, MAX_BUCKETS)
    }

    /** 弹幕列表可能只覆盖了视频前半段（接口截断），这种曲线不可信。 */
    private fun isLikelyTruncated(durationMs: Long, itemCount: Int, maxTimestampMs: Long): Boolean =
        durationMs >= 120_000L &&
            itemCount >= 1_000 &&
            maxTimestampMs < (durationMs * 0.65).toLong()

    /** 零填充卷积：片头之前、片尾之后没有弹幕，避免把首尾的尖峰放大。 */
    private fun convolveZeroPadded(src: DoubleArray): DoubleArray {
        val half = gaussianKernel.size / 2
        val dst = DoubleArray(src.size)
        for (i in src.indices) {
            var sum = 0.0
            for (k in -half..half) {
                val index = i + k
                if (index in src.indices) {
                    sum += src[index] * gaussianKernel[k + half]
                }
            }
            dst[i] = sum
        }
        return dst
    }
}
