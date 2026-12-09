package com.github.mytv.bv.player.impl.exo.prefetch

/**
 * 「先读缓存、读完再接上游」的纯 Kotlin 字节流逻辑。
 *
 * 命中预取区间时 [open] 不碰网络：直接按缓存声明的总长度返回剩余字节数，播放器立刻拿到
 * 数据；缓存段读完后在同一位置打开上游 `DataSource` 继续读，对上层完全透明。
 *
 * 没命中时行为与普通数据源完全一致；任何参数异常都退回上游，保证最坏情况只是「没预热」。
 *
 * 之所以把这段逻辑与 media3 的 `DataSource` 拆开：`DataSpec` / `android.net.Uri` 在普通
 * JVM 单元测试里无法构造，拆开之后「命中 → 续读 → 结束」的边界条件可以在本机跑干净。
 */
internal class PrefetchStream(
    private val cache: LandingRangeCache,
    private val key: String,
    private val upstream: Upstream,
) {

    /** 上游数据源的最小抽象，由 media3 适配层实现。 */
    interface Upstream {
        /** 从 [position] 开始打开，[length] 为 [SidxParser.LENGTH_UNSET] 表示读到结尾。 */
        fun open(position: Long, length: Long): Long

        fun read(buffer: ByteArray, offset: Int, length: Int): Int

        fun close()
    }

    private var entry: LandingRangeCache.Entry? = null
    private var requestLength: Long = SidxParser.LENGTH_UNSET
    private var position: Long = 0L
    private var remaining: Long = SidxParser.LENGTH_UNSET
    private var upstreamOpened = false

    /** 当前是否正从预取缓存读取（测试与日志用）。 */
    val servingFromCache: Boolean get() = entry != null

    /**
     * 打开流。
     *
     * @return 本次请求还能读到的总字节数，未知时为 [SidxParser.LENGTH_UNSET]
     */
    fun open(position: Long, length: Long): Long {
        closeUpstream()
        this.position = position
        this.requestLength = length
        this.remaining = SidxParser.LENGTH_UNSET
        this.entry = null

        val hit = if (position >= 0L && length != 0L) cache.find(key, position) else null
        if (hit == null) {
            remaining = openUpstream(position, length)
            return remaining
        }

        entry = hit
        val available = if (hit.totalLength > 0L) {
            (hit.totalLength - position).coerceAtLeast(0L)
        } else {
            SidxParser.LENGTH_UNSET
        }
        remaining = when {
            length != SidxParser.LENGTH_UNSET && available != SidxParser.LENGTH_UNSET ->
                minOf(length, available)
            length != SidxParser.LENGTH_UNSET -> length
            else -> available
        }
        return remaining
    }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return END_OF_INPUT

        val cached = entry
        if (cached != null) {
            if (position < cached.endByteExclusive) {
                var available = minOf(length.toLong(), cached.endByteExclusive - position)
                if (remaining != SidxParser.LENGTH_UNSET) available = minOf(available, remaining)
                if (available <= 0L) return END_OF_INPUT
                val count = available.toInt()
                System.arraycopy(cached.data, (position - cached.startByte).toInt(), buffer, offset, count)
                position += count
                if (remaining != SidxParser.LENGTH_UNSET) remaining -= count
                return count
            }
            // 缓存段读完了：在当前位置无缝接上上游。
            entry = null
            if (remaining == 0L) return END_OF_INPUT
            val continuationLength = if (requestLength != SidxParser.LENGTH_UNSET) remaining else SidxParser.LENGTH_UNSET
            val opened = openUpstream(position, continuationLength)
            if (opened == 0L) {
                remaining = 0L
                return END_OF_INPUT
            }
            if (remaining == SidxParser.LENGTH_UNSET && opened != SidxParser.LENGTH_UNSET) {
                remaining = opened
            }
        }

        if (!upstreamOpened) return END_OF_INPUT
        var maxRead = length
        if (remaining != SidxParser.LENGTH_UNSET) {
            maxRead = minOf(length.toLong(), remaining).toInt()
        }
        if (maxRead <= 0) return END_OF_INPUT
        val read = upstream.read(buffer, offset, maxRead)
        if (read == END_OF_INPUT) {
            remaining = 0L
            return END_OF_INPUT
        }
        if (read > 0) {
            position += read
            if (remaining != SidxParser.LENGTH_UNSET) remaining -= read
        }
        return read
    }

    fun close() {
        entry = null
        closeUpstream()
        remaining = SidxParser.LENGTH_UNSET
        requestLength = SidxParser.LENGTH_UNSET
        position = 0L
    }

    /**
     * 打开上游，并在调用**之前**就置位 [upstreamOpened]。
     *
     * 上游 `open()` 可能已经建了一半连接 / 输入流才抛 IOException（典型是
     * `DefaultHttpDataSource` 拿到响应头之后才失败）。如果等 open 正常返回再置位，
     * 调用方随后的 [close] 就不会转到 `upstream.close()`，半开的上游就泄漏了。
     *
     * 先置位换来三个保证：
     * - 失败后 [close]（含重复 close）释放且只释放一次；
     * - 失败后再次 [open] 会先经 [closeUpstream] 释放上一次的残留；
     * - 异常原样抛出，不包装、不吞掉。
     */
    private fun openUpstream(position: Long, length: Long): Long {
        upstreamOpened = true
        return upstream.open(position, length)
    }

    /**
     * 释放上游。先清标志再调用 `close()`：即使 `close()` 自身抛异常，重复 close 或
     * 下次 open 也不会对同一个上游二次释放。
     */
    private fun closeUpstream() {
        if (!upstreamOpened) return
        upstreamOpened = false
        upstream.close()
    }

    companion object {
        /** 对齐 `C.RESULT_END_OF_INPUT`。 */
        const val END_OF_INPUT = -1
    }
}
