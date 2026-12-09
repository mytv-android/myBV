package com.github.mytv.bv.player.impl.exo.prefetch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SidxParserTest {

    @Test
    fun `parses version 0 index and computes absolute offsets`() {
        val box = buildSidxBox(
            timescale = 1_000L,
            entries = listOf(SidxEntry(100, 1_000), SidxEntry(200, 1_000)),
        )
        val index = assertNotNull(SidxParser.parse(box, 0, boxStartByte = 5_000L))

        assertEquals(2, index.count)
        assertEquals(listOf(0L, 1_000_000L), index.timesUs.toList())
        assertEquals(listOf(1_000_000L, 1_000_000L), index.durationsUs.toList())
        assertEquals(listOf(5_000L + box.size, 5_000L + box.size + 100L), index.offsets.toList())
        assertEquals(listOf(100, 200), index.sizes.toList())
    }

    @Test
    fun `parses version 1 index with 64 bit timestamps`() {
        val box = buildSidxBox(
            version = 1,
            timescale = 1_000L,
            earliestTicks = 5_000_000_000L,
            entries = listOf(SidxEntry(64, 2_000)),
        )
        val index = assertNotNull(SidxParser.parse(box, 0, 0L))

        assertEquals(5_000_000_000_000L, index.timesUs[0])
        assertEquals(2_000_000L, index.durationsUs[0])
    }

    @Test
    fun `rejects unsupported version`() {
        val box = buildSidxBox(version = 2, entries = listOf(SidxEntry(100, 1_000)))
        assertNull(SidxParser.parse(box, 0, 0L))
    }

    @Test
    fun `rejects zero timescale`() {
        val box = buildSidxBox(timescale = 0L, entries = listOf(SidxEntry(100, 1_000)))
        assertNull(SidxParser.parse(box, 0, 0L))
    }

    @Test
    fun `rejects hierarchical references`() {
        val box = buildSidxBox(entries = listOf(SidxEntry(100, 1_000, hierarchical = true)))
        assertNull(SidxParser.parse(box, 0, 0L))
    }

    @Test
    fun `rejects empty reference list`() {
        val box = buildSidxBox(entries = emptyList())
        assertNull(SidxParser.parse(box, 0, 0L))
    }

    @Test
    fun `rejects truncated box`() {
        val box = buildSidxBox(entries = listOf(SidxEntry(100, 1_000), SidxEntry(100, 1_000)))
        assertNull(SidxParser.parse(box.copyOf(box.size - 8), 0, 0L))
    }

    @Test
    fun `rejects box with wrong type`() {
        val box = buildSidxBox(entries = listOf(SidxEntry(100, 1_000)))
        putU32(box, 4, 0x6D6F6F66L) // 'moof'
        assertNull(SidxParser.parse(box, 0, 0L))
    }

    @Test
    fun `parses box located in the middle of the probe buffer`() {
        val track = buildSyntheticTrack(segmentSizes = List(4) { 128 })
        val index = assertNotNull(SidxParser.parse(track.bytes, track.sidxStart.toInt(), track.sidxStart))

        assertEquals(4, index.count)
        assertEquals(track.segmentStarts, index.offsets.toList())
        assertEquals(track.segmentSizes, index.sizes.toList())
    }

    @Test
    fun `prefetch range starts at the landing segment and covers the window`() {
        val box = buildSidxBox(entries = List(10) { SidxEntry(1_000, 5_000) })
        val index = assertNotNull(SidxParser.parse(box, 0, 0L))

        // 目标 5s 落在第 1 个分片（0..5s / 5..10s），9s 窗口覆盖到 14s。
        val range = assertNotNull(index.findPrefetchRange(targetTimeMs = 5_000, windowDurationMs = 9_000, maxBytes = 1_000_000))
        val firstOffset = index.offsets[1]
        assertEquals(firstOffset, range.startByte)
        // 分片 1 与 2 各 5s，合起来覆盖到 15s，正好容纳 9s 窗口。
        assertEquals(firstOffset + 2_000L - 1L, range.endByteInclusive)
    }

    @Test
    fun `prefetch range stops at byte budget`() {
        val box = buildSidxBox(entries = List(10) { SidxEntry(1_000, 5_000) })
        val index = assertNotNull(SidxParser.parse(box, 0, 0L))

        val range = assertNotNull(index.findPrefetchRange(0, 9_000, maxBytes = 1_500))
        assertEquals(index.offsets[0], range.startByte)
        assertEquals(1_000L, range.length)
    }

    @Test
    fun `prefetch range is null when the landing segment alone exceeds budget`() {
        val box = buildSidxBox(entries = List(4) { SidxEntry(4_000, 1_000) })
        val index = assertNotNull(SidxParser.parse(box, 0, 0L))

        assertNull(index.findPrefetchRange(0, 9_000, maxBytes = 3_000))
    }

    @Test
    fun `prefetch range stops when segments are not physically contiguous`() {
        val index = SidxParser.SidxIndex(
            timesUs = longArrayOf(0L, 1_000_000L),
            durationsUs = longArrayOf(1_000_000L, 1_000_000L),
            offsets = longArrayOf(100L, 900L), // 中间有空洞
            sizes = intArrayOf(100, 100),
        )
        val range = assertNotNull(index.findPrefetchRange(0, 9_000, maxBytes = 10_000))
        assertEquals(100L, range.startByte)
        assertEquals(100L, range.length)
    }

    @Test
    fun `target past the end lands on the last segment`() {
        val box = buildSidxBox(entries = List(3) { SidxEntry(500, 1_000) })
        val index = assertNotNull(SidxParser.parse(box, 0, 0L))

        val range = assertNotNull(index.findPrefetchRange(90_000, 9_000, maxBytes = 10_000))
        assertEquals(index.offsets[2], range.startByte)
        assertEquals(500L, range.length)
    }

    @Test
    fun `zero window only covers the landing segment`() {
        val box = buildSidxBox(entries = List(5) { SidxEntry(700, 1_000) })
        val index = assertNotNull(SidxParser.parse(box, 0, 0L))

        val range = assertNotNull(index.findPrefetchRange(2_500, 0, maxBytes = 10_000))
        assertEquals(index.offsets[2], range.startByte)
        assertEquals(700L, range.length)
    }

    @Test
    fun `negative target clamps to the first segment`() {
        val box = buildSidxBox(entries = List(5) { SidxEntry(700, 1_000) })
        val index = assertNotNull(SidxParser.parse(box, 0, 0L))

        val range = assertNotNull(index.findPrefetchRange(-1_000, 0, maxBytes = 10_000))
        assertEquals(index.offsets[0], range.startByte)
    }

    @Test
    fun `parses content range with total length`() {
        val range = assertNotNull(SidxParser.parseContentRange("bytes 936-2199/49333889"))
        assertEquals(936L, range.startByte)
        assertEquals(2_199L, range.endByteInclusive)
        assertEquals(49_333_889L, range.totalLength)
    }

    @Test
    fun `parses content range with wildcard total`() {
        val range = assertNotNull(SidxParser.parseContentRange("BYTES 0-1023/*"))
        assertEquals(0L, range.startByte)
        assertEquals(SidxParser.LENGTH_UNSET, range.totalLength)
    }

    @Test
    fun `rejects malformed content range`() {
        assertNull(SidxParser.parseContentRange(null))
        assertNull(SidxParser.parseContentRange("bytes 0-"))
        assertNull(SidxParser.parseContentRange("bytes 10-5/100"))
        assertNull(SidxParser.parseContentRange("bytes 0-5/0"))
        assertNull(SidxParser.parseContentRange("items 0-5/100"))
        assertTrue(SidxParser.parseContentRange("bytes 0-5/100") != null)
    }

    @Test
    fun `timescale scaling keeps microsecond precision`() {
        val box = buildSidxBox(
            timescale = 90_000L,
            entries = listOf(SidxEntry(10, 90_000), SidxEntry(10, 45_000)),
        )
        val index = assertNotNull(SidxParser.parse(box, 0, 0L))

        assertEquals(1_000_000L, index.durationsUs[0])
        assertEquals(500_000L, index.durationsUs[1])
    }
}
