package com.github.mytv.bv.player.impl.exo.prefetch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LandingRangeCacheTest {

    @Test
    fun `finds entries that cover the requested position`() {
        val cache = LandingRangeCache(maxTotalBytes = 1_000)
        assertTrue(cache.put("video", 100L, ByteArray(50) { 7 }, 5_000L))

        assertNotNull(cache.find("video", 100L))
        assertNotNull(cache.find("video", 149L))
        assertNull(cache.find("video", 150L))
        assertNull(cache.find("video", 99L))
        assertNull(cache.find("audio", 120L))
    }

    @Test
    fun `replaces an entry that starts at the same offset`() {
        val cache = LandingRangeCache(maxTotalBytes = 1_000)
        cache.put("video", 100L, ByteArray(50), 5_000L)
        cache.put("video", 100L, ByteArray(80), 5_000L)

        assertEquals(80, cache.totalBytes())
        assertEquals(1, cache.entryCount())
        assertEquals(80, assertNotNull(cache.find("video", 100L)).length)
    }

    @Test
    fun `evicts least recently used entries when over budget`() {
        val cache = LandingRangeCache(maxTotalBytes = 300)
        cache.put("a", 0L, ByteArray(100), SidxParser.LENGTH_UNSET)
        cache.put("b", 0L, ByteArray(100), SidxParser.LENGTH_UNSET)
        cache.put("c", 0L, ByteArray(100), SidxParser.LENGTH_UNSET)
        // 命中 a，把它移到队尾。
        assertNotNull(cache.find("a", 0L))
        cache.put("d", 0L, ByteArray(100), SidxParser.LENGTH_UNSET)

        assertEquals(300, cache.totalBytes())
        assertNotNull(cache.find("a", 0L))
        assertNull(cache.find("b", 0L))
        assertNotNull(cache.find("c", 0L))
        assertNotNull(cache.find("d", 0L))
    }

    @Test
    fun `refuses a single entry larger than the whole budget`() {
        val cache = LandingRangeCache(maxTotalBytes = 100)
        assertFalse(cache.put("video", 0L, ByteArray(101), SidxParser.LENGTH_UNSET))
        assertNull(cache.find("video", 0L))
    }

    @Test
    fun `keeps at most three entries per key`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        repeat(5) { index ->
            cache.put("video", index * 1_000L, ByteArray(100), 100_000L)
        }

        assertEquals(LandingRangeCache.MAX_ENTRIES_PER_KEY, cache.entryCount())
        assertNull(cache.find("video", 0L))
        assertNull(cache.find("video", 1_000L))
        assertNotNull(cache.find("video", 2_000L))
        assertNotNull(cache.find("video", 4_000L))
    }

    @Test
    fun `drops an existing entry fully covered by the new one`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        cache.put("video", 100L, ByteArray(100), 100_000L)
        cache.put("video", 50L, ByteArray(300), 100_000L)

        assertEquals(1, cache.entryCount())
        assertEquals(300, cache.totalBytes())
    }

    @Test
    fun `clear releases every entry`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        cache.put("video", 0L, ByteArray(100), 100_000L)
        cache.put("audio", 0L, ByteArray(100), 100_000L)

        cache.clear()

        assertEquals(0, cache.entryCount())
        assertEquals(0, cache.totalBytes())
        assertNull(cache.find("video", 0L))
    }

    @Test
    fun `normalises unknown total length`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        cache.put("video", 0L, ByteArray(10), 0L)

        val entry = assertNotNull(cache.find("video", 0L))
        assertEquals(SidxParser.LENGTH_UNSET, entry.totalLength)
    }

    @Test
    fun `rejects invalid arguments`() {
        val cache = LandingRangeCache(maxTotalBytes = 10_000)
        assertFalse(cache.put("", 0L, ByteArray(10), 10L))
        assertFalse(cache.put("video", -1L, ByteArray(10), 10L))
        assertFalse(cache.put("video", 0L, ByteArray(0), 10L))
        assertTrue(cache.contains("video", 0L).not())
    }
}
