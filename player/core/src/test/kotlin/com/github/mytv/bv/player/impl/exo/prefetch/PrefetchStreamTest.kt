package com.github.mytv.bv.player.impl.exo.prefetch

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import java.io.ByteArrayOutputStream
import java.io.IOException

class PrefetchStreamTest {

    private val upstreamBytes = ByteArray(FILE_SIZE) { (it % 251).toByte() }
    private val cachedBytes = ByteArray(200) { 7 }

    @Test
    fun `serves cached bytes then continues upstream seamlessly`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        cache.put(KEY, 100L, cachedBytes, FILE_SIZE.toLong())
        val upstream = FakeUpstream(upstreamBytes)
        val stream = PrefetchStream(cache, KEY, upstream)

        val length = stream.open(150L, SidxParser.LENGTH_UNSET)
        assertEquals(FILE_SIZE - 150L, length)

        val data = drain(stream)
        assertEquals(FILE_SIZE - 150, data.size)

        val expected = ByteArray(FILE_SIZE - 150) { index ->
            if (index < 150) 7 else upstreamBytes[300 + (index - 150)]
        }
        assertContentEquals(expected, data)
        // 缓存段读完后，上游必须从缓存末尾的同一个字节继续；长度沿用调用方的「读到结尾」。
        assertEquals(listOf(300L to SidxParser.LENGTH_UNSET), upstream.opens)
    }

    @Test
    fun `honours an explicit request length`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        cache.put(KEY, 100L, cachedBytes, FILE_SIZE.toLong())
        val upstream = FakeUpstream(upstreamBytes)
        val stream = PrefetchStream(cache, KEY, upstream)

        assertEquals(30L, stream.open(150L, 30L))
        assertEquals(30, drain(stream).size)
        assertTrue(upstream.opens.isEmpty(), "缓存够用的请求不应打开上游")
    }

    @Test
    fun `delegates to upstream on a cache miss`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        val upstream = FakeUpstream(upstreamBytes)
        val stream = PrefetchStream(cache, KEY, upstream)

        assertEquals(FILE_SIZE.toLong(), stream.open(0L, SidxParser.LENGTH_UNSET))
        assertEquals(listOf(0L to SidxParser.LENGTH_UNSET), upstream.opens)
        assertContentEquals(upstreamBytes, drain(stream))
    }

    @Test
    fun `handles a cached slice with unknown total length`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        cache.put(KEY, 100L, cachedBytes, SidxParser.LENGTH_UNSET)
        val upstream = FakeUpstream(upstreamBytes)
        val stream = PrefetchStream(cache, KEY, upstream)

        assertEquals(SidxParser.LENGTH_UNSET, stream.open(150L, SidxParser.LENGTH_UNSET))
        val data = drain(stream)
        // 150 字节来自缓存，其余从 300 开始由上游提供。
        assertEquals(150 + FILE_SIZE - 300, data.size)
        assertEquals(listOf(300L to SidxParser.LENGTH_UNSET), upstream.opens)
    }

    @Test
    fun `clamps the opened length to the remaining resource`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        cache.put(KEY, 100L, cachedBytes, FILE_SIZE.toLong())
        val upstream = FakeUpstream(upstreamBytes)
        val stream = PrefetchStream(cache, KEY, upstream)

        // 请求超出资源剩余长度：只能返回真实剩余长度。
        assertEquals(FILE_SIZE - 900L, stream.open(900L, 10_000L))
        assertEquals(FILE_SIZE - 900, drain(stream).size)
    }

    @Test
    fun `reports end of input at the end of the resource`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        cache.put(KEY, 0L, ByteArray(FILE_SIZE) { upstreamBytes[it] }, FILE_SIZE.toLong())
        val upstream = FakeUpstream(upstreamBytes)
        val stream = PrefetchStream(cache, KEY, upstream)

        assertEquals(FILE_SIZE.toLong(), stream.open(0L, SidxParser.LENGTH_UNSET))
        assertContentEquals(upstreamBytes, drain(stream))
        assertEquals(PrefetchStream.END_OF_INPUT, stream.read(ByteArray(16), 0, 16))
        assertTrue(upstream.opens.isEmpty())
    }

    @Test
    fun `close does not touch an upstream that was never opened`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        cache.put(KEY, 100L, cachedBytes, FILE_SIZE.toLong())
        val upstream = FakeUpstream(upstreamBytes)
        val stream = PrefetchStream(cache, KEY, upstream)

        stream.open(120L, 10L)
        stream.read(ByteArray(10), 0, 10)
        stream.close()

        assertEquals(0, upstream.closeCount)
    }

    @Test
    fun `close releases the upstream after continuation`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        cache.put(KEY, 100L, cachedBytes, FILE_SIZE.toLong())
        val upstream = FakeUpstream(upstreamBytes)
        val stream = PrefetchStream(cache, KEY, upstream)

        stream.open(150L, SidxParser.LENGTH_UNSET)
        drain(stream)
        stream.close()

        assertEquals(1, upstream.closeCount)
    }

    @Test
    fun `serving from cache flips off once the slice is drained`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        cache.put(KEY, 100L, cachedBytes, FILE_SIZE.toLong())
        val upstream = FakeUpstream(upstreamBytes)
        val stream = PrefetchStream(cache, KEY, upstream)

        stream.open(150L, SidxParser.LENGTH_UNSET)
        assertTrue(stream.servingFromCache)
        stream.read(ByteArray(10), 0, 10)
        assertTrue(stream.servingFromCache)
        drain(stream)
        assertTrue(stream.servingFromCache.not())
        // 已经消费过的缓存段不会因为这次续读被重新写入或残留。
        assertNull(cache.find(KEY, 500L))
    }

    @Test
    fun `closes a partially opened upstream when the first open throws`() {
        val failure = IOException("open failed")
        val upstream = FailingUpstream(upstreamBytes, failures = 1, failure = failure)
        val stream = PrefetchStream(LandingRangeCache(maxTotalBytes = 10_000), KEY, upstream)

        // 上游 open 抛错时必须原样抛出，不能被清理逻辑换成别的异常。
        val thrown = assertFailsWith<IOException> { stream.open(0L, SidxParser.LENGTH_UNSET) }
        assertSame(failure, thrown)
        assertEquals(0, upstream.closeCount, "open 抛出时还没轮到外层 close")

        stream.close()
        assertEquals(1, upstream.closeCount, "外层 close 必须释放半开的上游")
        stream.close()
        assertEquals(1, upstream.closeCount, "重复 close 不得重复释放")
        assertEquals(1, upstream.openCount)
    }

    @Test
    fun `retry after a failed open releases the leftover handle exactly once`() {
        val upstream = FailingUpstream(upstreamBytes, failures = 1)
        val stream = PrefetchStream(LandingRangeCache(maxTotalBytes = 10_000), KEY, upstream)

        assertFailsWith<IOException> { stream.open(0L, SidxParser.LENGTH_UNSET) }
        assertEquals(0, upstream.closeCount)

        // 第二次 open 先经 closeUpstream() 释放上一次的半开上游，再正常打开。
        assertEquals(FILE_SIZE.toLong(), stream.open(0L, SidxParser.LENGTH_UNSET))
        assertEquals(1, upstream.closeCount)
        assertEquals(2, upstream.openCount)

        assertContentEquals(upstreamBytes, drain(stream))
        stream.close()
        assertEquals(2, upstream.closeCount, "成功那次的句柄在最终 close 时释放")
        stream.close()
        assertEquals(2, upstream.closeCount)
    }

    @Test
    fun `closes a partially opened upstream when continuation throws`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        cache.put(KEY, 100L, cachedBytes, FILE_SIZE.toLong())
        val failure = IOException("continuation failed")
        // 缓存命中时不会打开上游，第 1 次 open 就是缓存读完后的续接。
        val upstream = FailingUpstream(upstreamBytes, failures = 1, failure = failure)
        val stream = PrefetchStream(cache, KEY, upstream)

        assertEquals(FILE_SIZE - 150L, stream.open(150L, SidxParser.LENGTH_UNSET))
        assertTrue(stream.servingFromCache)

        val thrown = assertFailsWith<IOException> {
            val buffer = ByteArray(32)
            // 先把缓存段读空，下一次 read 会触发续接并抛出 IOException。
            while (stream.read(buffer, 0, buffer.size) >= 0) {
                // 继续读
            }
        }
        assertSame(failure, thrown)
        assertEquals(1, upstream.openCount, "只有续接那一次 open")
        assertEquals(0, upstream.closeCount)

        stream.close()
        assertEquals(1, upstream.closeCount)
        stream.close()
        assertEquals(1, upstream.closeCount)
    }

    private fun drain(stream: PrefetchStream, limit: Int = 100_000): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(97)
        var total = 0
        while (total < limit) {
            val read = stream.read(buffer, 0, buffer.size)
            if (read < 0) break
            output.write(buffer, 0, read)
            total += read
        }
        return output.toByteArray()
    }

    private class FakeUpstream(private val bytes: ByteArray) : PrefetchStream.Upstream {
        val opens = mutableListOf<Pair<Long, Long>>()
        var closeCount = 0
            private set
        private var position = 0L
        private var remaining = 0L

        override fun open(position: Long, length: Long): Long {
            opens += position to length
            this.position = position
            val available = (bytes.size - position).coerceAtLeast(0L)
            remaining = if (length == SidxParser.LENGTH_UNSET) available else minOf(length, available)
            return remaining
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (remaining <= 0L) return PrefetchStream.END_OF_INPUT
            val count = minOf(length.toLong(), remaining).toInt()
            System.arraycopy(bytes, position.toInt(), buffer, offset, count)
            position += count
            remaining -= count
            return count
        }

        override fun close() {
            closeCount++
        }
    }

    /** 前 [failures] 次 open 抛同一个 IOException，用来验证半开上游的释放。 */
    private class FailingUpstream(
        private val bytes: ByteArray,
        private val failures: Int,
        private val failure: IOException = IOException("open failed"),
    ) : PrefetchStream.Upstream {
        var openCount = 0
            private set
        var closeCount = 0
            private set
        private var position = 0L
        private var remaining = 0L

        override fun open(position: Long, length: Long): Long {
            openCount++
            if (openCount <= failures) throw failure
            this.position = position
            val available = (bytes.size - position).coerceAtLeast(0L)
            remaining = if (length == SidxParser.LENGTH_UNSET) available else minOf(length, available)
            return remaining
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (remaining <= 0L) return PrefetchStream.END_OF_INPUT
            val count = minOf(length.toLong(), remaining).toInt()
            System.arraycopy(bytes, position.toInt(), buffer, offset, count)
            position += count
            remaining -= count
            return count
        }

        override fun close() {
            closeCount++
        }
    }

    private companion object {
        const val KEY = "https://example.test/video.m4s?token=1"
        const val FILE_SIZE = 1_000
    }
}
