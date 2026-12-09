package com.github.mytv.bv.player.impl.exo.prefetch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class Mp4BoxScannerTest {

    @Test
    fun `finds top level sidx after a styp box`() {
        val track = buildSyntheticTrack()
        val result = assertIs<Mp4BoxScanner.Result.Found>(Mp4BoxScanner.findSidx(track.bytes))

        assertEquals(track.sidxStart, result.startByte)
        assertEquals(track.sidxSize.toLong(), result.size)
        assertEquals(track.sidxStart.toInt(), result.offset)
    }

    @Test
    fun `reports incomplete when the probe ends inside the sidx box`() {
        val track = buildSyntheticTrack()
        val truncated = track.bytes.copyOf(track.sidxStart.toInt() + 20)

        assertEquals(Mp4BoxScanner.Result.Incomplete, Mp4BoxScanner.findSidx(truncated))
    }

    @Test
    fun `reports incomplete when the probe ends inside a box header`() {
        val track = buildSyntheticTrack()
        val truncated = track.bytes.copyOf(track.sidxStart.toInt() + 4)

        assertEquals(Mp4BoxScanner.Result.Incomplete, Mp4BoxScanner.findSidx(truncated))
    }

    @Test
    fun `reports absent when media data comes before any sidx`() {
        val mdat = ByteArray(8 + 64)
        putU32(mdat, 0, mdat.size.toLong())
        putU32(mdat, 4, 0x6D646174L) // 'mdat'

        assertEquals(Mp4BoxScanner.Result.Absent, Mp4BoxScanner.findSidx(mdat))
    }

    @Test
    fun `does not mistake sidx bytes inside mdat for an index`() {
        val sidx = buildSidxBox(entries = listOf(SidxEntry(100, 1_000)))
        val mdatHeader = ByteArray(8)
        putU32(mdatHeader, 0, (8 + sidx.size).toLong())
        putU32(mdatHeader, 4, 0x6D646174L) // 'mdat'

        assertEquals(Mp4BoxScanner.Result.Absent, Mp4BoxScanner.findSidx(mdatHeader + sidx))
    }

    @Test
    fun `skips boxes with 64 bit sizes`() {
        val payload = ByteArray(24)
        val largeFree = ByteArray(16 + payload.size)
        putU32(largeFree, 0, 1L)
        putU32(largeFree, 4, 0x66726565L) // 'free'
        putU64(largeFree, 8, largeFree.size.toLong())

        val sidx = buildSidxBox(entries = listOf(SidxEntry(10, 1_000)))
        val result = assertIs<Mp4BoxScanner.Result.Found>(Mp4BoxScanner.findSidx(largeFree + sidx))

        assertEquals(largeFree.size.toLong(), result.startByte)
        assertEquals(largeFree.size, result.offset)
    }

    @Test
    fun `honours the base offset of the probe window`() {
        val track = buildSyntheticTrack()
        val result = assertIs<Mp4BoxScanner.Result.Found>(
            Mp4BoxScanner.findSidx(track.bytes, baseOffset = 1_000_000L),
        )

        assertEquals(1_000_000L + track.sidxStart, result.startByte)
    }

    @Test
    fun `reports absent for a box with an impossible size`() {
        val broken = ByteArray(16)
        putU32(broken, 0, 4L) // 小于最小 box 头
        putU32(broken, 4, 0x73747970L) // 'styp'

        assertEquals(Mp4BoxScanner.Result.Absent, Mp4BoxScanner.findSidx(broken))
    }
}
