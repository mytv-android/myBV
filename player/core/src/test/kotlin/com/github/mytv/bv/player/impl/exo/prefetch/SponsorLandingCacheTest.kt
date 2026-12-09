package com.github.mytv.bv.player.impl.exo.prefetch

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SponsorLandingCacheTest {

    @Test
    fun `prefetches the landing segment of the video and audio tracks`() {
        val video = buildSyntheticTrack(segmentSizes = List(6) { 1_000 })
        val audio = buildSyntheticTrack(segmentSizes = List(6) { 256 })
        val fetcher = FakeFetcher(
            mapOf(VIDEO_URL to video.bytes, AUDIO_URL to audio.bytes),
        )
        val cache = SponsorLandingCache(fetcher, windowMs = 9_000L)

        cache.prefetch(VIDEO_URL, AUDIO_URL, targetMs = 6_000L)
        assertTrue(cache.awaitIdle(5_000L))

        // 6s 落在第 2 个 5s 分片（下标 1），9s 窗口覆盖到 15s，正好两个分片。
        val videoEntry = entry(cache, VIDEO_URL)
        val expectedStart = video.segmentStarts[1]
        assertEquals(expectedStart, videoEntry.startByte)
        assertEquals(video.bytes.size.toLong(), videoEntry.totalLength)
        assertContentEquals(
            video.range(expectedStart, expectedStart + 1_999L),
            videoEntry.data,
        )

        val audioEntry = entry(cache, AUDIO_URL)
        assertEquals(audio.segmentStarts[1], audioEntry.startByte)
        assertEquals(512, audioEntry.length)
        assertEquals(2_512, cache.cachedBytes())

        cache.close()
    }

    @Test
    fun `prefetches audio before video so the earliest landing is usable`() {
        val fetcher = FakeFetcher(
            mapOf(
                VIDEO_URL to buildSyntheticTrack().bytes,
                AUDIO_URL to buildSyntheticTrack(segmentSizes = List(10) { 128 }).bytes,
            ),
        )
        val cache = SponsorLandingCache(fetcher)

        cache.prefetch(VIDEO_URL, AUDIO_URL, targetMs = 0L)
        assertTrue(cache.awaitIdle(5_000L))

        assertEquals(AUDIO_URL, fetcher.requests.first().url)
        cache.close()
    }

    @Test
    fun `prefetches the same landing point only once`() {
        val track = buildSyntheticTrack()
        val fetcher = FakeFetcher(mapOf(VIDEO_URL to track.bytes))
        val cache = SponsorLandingCache(fetcher)

        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertTrue(cache.awaitIdle(5_000L))
        val firstRound = fetcher.requests.size
        assertEquals(2, firstRound, "一次探测 + 一次区间读取")

        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertTrue(cache.awaitIdle(5_000L))
        assertEquals(firstRound, fetcher.requests.size)

        cache.close()
    }

    @Test
    fun `does nothing when the header has no sidx`() {
        val mdat = ByteArray(8_192)
        putU32(mdat, 0, mdat.size.toLong())
        putU32(mdat, 4, 0x6D646174L) // 'mdat'
        val fetcher = FakeFetcher(mapOf(VIDEO_URL to mdat))
        val cache = SponsorLandingCache(fetcher)

        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertTrue(cache.awaitIdle(5_000L))

        assertEquals(0, cache.cachedBytes())
        assertTrue(fetcher.requests.all { it.allowShort }, "没有 sidx 时不应发起区间读取")
        cache.close()
    }

    @Test
    fun `escalates the probe window when sidx sits past the first probe`() {
        // sidx 被推到 100 KiB 之后：64 KiB 探测必然「不完整」，必须继续放大。
        val track = buildSyntheticTrack(
            segmentSizes = List(4) { 500 },
            leadingPadding = 100_000,
        )
        assertTrue(track.sidxStart > 64 * 1024)
        val fetcher = FakeFetcher(mapOf(VIDEO_URL to track.bytes))
        val cache = SponsorLandingCache(fetcher)

        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertTrue(cache.awaitIdle(5_000L))

        val probes = fetcher.requests.filter { it.allowShort }
        assertEquals(2, probes.size, "64 KiB 不够后应放大一次")
        assertEquals(64L * 1024L - 1L, probes[0].endByteInclusive)
        assertEquals(256L * 1024L - 1L, probes[1].endByteInclusive)

        val videoEntry = entry(cache, VIDEO_URL)
        assertEquals(track.segmentStarts[0], videoEntry.startByte)
        cache.close()
    }

    @Test
    fun `gives up after the maximum probe size`() {
        val track = buildSyntheticTrack(
            segmentSizes = List(4) { 500 },
            leadingPadding = 600_000,
        )
        assertTrue(track.sidxStart > 512 * 1024)
        val fetcher = FakeFetcher(mapOf(VIDEO_URL to track.bytes))
        val cache = SponsorLandingCache(fetcher)

        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertTrue(cache.awaitIdle(5_000L))

        assertEquals(3, fetcher.requests.size, "64 KiB → 256 KiB → 512 KiB 后放弃")
        assertTrue(fetcher.requests.all { it.allowShort })
        assertEquals(0, cache.cachedBytes())
        cache.close()
    }

    @Test
    fun `cancelPrefetch releases bytes that are already cached`() {
        val track = buildSyntheticTrack()
        val fetcher = FakeFetcher(mapOf(VIDEO_URL to track.bytes))
        val cache = SponsorLandingCache(fetcher)

        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertTrue(cache.awaitIdle(5_000L))
        assertTrue(cache.cachedBytes() > 0)

        cache.cancelPrefetch()
        assertEquals(0, cache.cachedBytes(), "取消必须清掉已缓存的字节")
        assertTrue(cache.cacheSnapshot().isEmpty())

        // 取消只清缓存，不废实例：同一落点可以重新预热。
        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertTrue(cache.awaitIdle(5_000L))
        assertTrue(cache.cachedBytes() > 0)
        cache.close()
    }

    @Test
    fun `keeps the prefetch thread alive when the fetcher throws`() {
        val track = buildSyntheticTrack()
        val delegate = FakeFetcher(mapOf(VIDEO_URL to track.bytes))
        val fetcher = object : RangeFetcher {
            override fun fetch(
                url: String,
                startByte: Long,
                endByteInclusive: Long,
                allowShort: Boolean,
                cancelled: () -> Boolean,
            ): FetchedRange? {
                // 模拟「非法 URL 之类的运行时异常」外溢到预取线程。
                if (url == BAD_URL) throw IllegalArgumentException("bad url")
                return delegate.fetch(url, startByte, endByteInclusive, allowShort, cancelled)
            }

            override fun cancelInFlight() = delegate.cancelInFlight()
        }
        val cache = SponsorLandingCache(fetcher)

        cache.prefetch(BAD_URL, null, targetMs = 0L)
        assertTrue(cache.awaitIdle(5_000L), "异常不应让预取任务卡死")
        assertEquals(0, cache.cachedBytes())

        // 同一条预取线程必须还能继续跑正常样本（线程池没有被异常带走）。
        val workerBefore = assertNotNull(prefetchThread())
        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertTrue(cache.awaitIdle(5_000L))
        assertTrue(cache.cachedBytes() > 0, "异常之后正常视频仍然预热成功")
        assertEquals(workerBefore, prefetchThread())
        cache.close()
    }

    @Test
    fun `cancel aborts an in flight transfer and allows a retry`() {
        val track = buildSyntheticTrack()
        val fetcher = FakeFetcher(mapOf(VIDEO_URL to track.bytes))
        fetcher.blockDataFetch = true
        val cache = SponsorLandingCache(fetcher)

        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertTrue(fetcher.dataFetchEntered.await(5, TimeUnit.SECONDS), "数据请求没有开始")

        cache.cancelPrefetch()
        assertTrue(cache.awaitIdle(5_000L))
        assertEquals(0, cache.cachedBytes(), "取消后不得发布字节")
        assertTrue(fetcher.cancelCount >= 1)

        // 实例仍然可用：取消过的同一落点可以重新预取。
        fetcher.blockDataFetch = false
        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertTrue(cache.awaitIdle(5_000L))
        assertTrue(cache.cachedBytes() > 0)
        cache.close()
    }

    @Test
    fun `close cancels pending work and rejects later prefetches`() {
        val track = buildSyntheticTrack()
        val fetcher = FakeFetcher(mapOf(VIDEO_URL to track.bytes))
        fetcher.blockDataFetch = true
        val cache = SponsorLandingCache(fetcher)

        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertTrue(fetcher.dataFetchEntered.await(5, TimeUnit.SECONDS))

        cache.close()
        assertEquals(0, cache.cachedBytes())
        assertTrue(fetcher.cancelCount >= 1)

        val requestsBefore = fetcher.requests.size
        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertFalse(cache.awaitIdle(1_000L), "线程池已关闭，不应再接受任务")
        assertEquals(requestsBefore, fetcher.requests.size)
    }

    @Test
    fun `discards a response whose start does not match the request`() {
        val track = buildSyntheticTrack()
        val fetcher = ShiftingFetcher(FakeFetcher(mapOf(VIDEO_URL to track.bytes)))
        val cache = SponsorLandingCache(fetcher)

        cache.prefetch(VIDEO_URL, null, targetMs = 0L)
        assertTrue(cache.awaitIdle(5_000L))

        assertEquals(0, cache.cachedBytes())
        cache.close()
    }

    @Test
    fun `ignores invalid arguments`() {
        val fetcher = FakeFetcher(mapOf(VIDEO_URL to buildSyntheticTrack().bytes))
        val cache = SponsorLandingCache(fetcher)

        cache.prefetch(null, null, 0L)
        cache.prefetch(VIDEO_URL, null, -1L)
        cache.prefetch("   ", "  ", 0L)
        assertTrue(cache.awaitIdle(5_000L))

        assertTrue(fetcher.requests.isEmpty())
        assertEquals(0, cache.cachedBytes())
        cache.close()
    }

    @Test
    fun `normalises cache keys`() {
        assertEquals("https://cdn/a.m4s", SponsorLandingCache.cacheKey("  https://cdn/a.m4s#frag "))
        assertEquals("https://cdn/a.m4s", SponsorLandingCache.cacheKey("https://cdn/a.m4s"))
    }

    private fun entry(cache: SponsorLandingCache, url: String): LandingRangeCache.Entry {
        val key = SponsorLandingCache.cacheKey(url)
        return assertNotNull(
            cache.cacheSnapshot().firstOrNull { it.key == key },
            "没有为 $url 缓存任何字节",
        )
    }

    /** 后台预取线程；线程不存在时返回 null。 */
    private fun prefetchThread(): Thread? =
        Thread.getAllStackTraces().keys
            .firstOrNull { it.isAlive && it.name == "sponsor-landing-prefetch" }

    /** 从内存里按 Range 语义回答，模拟一个「完全正确」的 CDN。 */
    private open class FakeFetcher(sources: Map<String, ByteArray>) : RangeFetcher {

        class Request(
            val url: String,
            val startByte: Long,
            val endByteInclusive: Long,
            val allowShort: Boolean,
        )

        val requests = CopyOnWriteArrayList<Request>()

        private val sources = HashMap(sources)

        @Volatile
        var blockDataFetch = false

        @Volatile
        private var abortDataFetch = false

        val dataFetchEntered = CountDownLatch(1)

        private val dataFetchRelease = CountDownLatch(1)

        @Volatile
        var cancelCount = 0
            private set

        override fun fetch(
            url: String,
            startByte: Long,
            endByteInclusive: Long,
            allowShort: Boolean,
            cancelled: () -> Boolean,
        ): FetchedRange? {
            requests += Request(url, startByte, endByteInclusive, allowShort)
            if (cancelled()) return null
            // 探测请求一定带 allowShort；用「非探测」区分出媒体数据请求。
            if (!allowShort && blockDataFetch) {
                dataFetchEntered.countDown()
                dataFetchRelease.await(5, TimeUnit.SECONDS)
                if (abortDataFetch) return null
            }
            val bytes = sources[url] ?: return null
            if (startByte < 0L || startByte >= bytes.size) return null
            val end = minOf(endByteInclusive, bytes.size - 1L)
            if (end < startByte) return null
            if (!allowShort && end != endByteInclusive) return null
            return FetchedRange(
                startByte = startByte,
                data = bytes.copyOfRange(startByte.toInt(), end.toInt() + 1),
                totalLength = bytes.size.toLong(),
            )
        }

        override fun cancelInFlight() {
            cancelCount++
            abortDataFetch = true
            dataFetchRelease.countDown()
        }
    }

    /** 每次都把起点往后挪一个字节，用来验证门面对返回值的校验。 */
    private class ShiftingFetcher(private val delegate: FakeFetcher) : RangeFetcher {
        override fun fetch(
            url: String,
            startByte: Long,
            endByteInclusive: Long,
            allowShort: Boolean,
            cancelled: () -> Boolean,
        ): FetchedRange? {
            val fetched = delegate.fetch(url, startByte, endByteInclusive, allowShort, cancelled)
                ?: return null
            if (allowShort) return fetched
            return FetchedRange(fetched.startByte + 1L, fetched.data, fetched.totalLength)
        }

        override fun cancelInFlight() = delegate.cancelInFlight()
    }

    private companion object {
        const val VIDEO_URL = "https://cdn.example.test/video.m4s?token=v"
        const val AUDIO_URL = "https://cdn.example.test/audio.m4s?token=a"
        const val BAD_URL = "not a url"
    }
}
