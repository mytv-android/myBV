package com.github.mytv.bv.player.impl.exo.prefetch

/**
 * 单元测试用的合成 ISO BMFF 数据。
 *
 * 不依赖任何真实媒体文件：`sidx` 的字段、分片边界、每个字节的取值都是确定的，
 * 断言才能精确到「预取区间正好等于第几个分片到第几个分片」。
 */

internal class SidxEntry(
    val size: Int,
    val durationTicks: Long,
    val hierarchical: Boolean = false,
)

internal fun putU32(dst: ByteArray, offset: Int, value: Long) {
    dst[offset] = (value ushr 24).toByte()
    dst[offset + 1] = (value ushr 16).toByte()
    dst[offset + 2] = (value ushr 8).toByte()
    dst[offset + 3] = value.toByte()
}

internal fun putU64(dst: ByteArray, offset: Int, value: Long) {
    putU32(dst, offset, value ushr 32)
    putU32(dst, offset + 4, value and 0xFFFFFFFFL)
}

internal fun putU16(dst: ByteArray, offset: Int, value: Int) {
    dst[offset] = (value ushr 8).toByte()
    dst[offset + 1] = value.toByte()
}

internal fun readU32(src: ByteArray, offset: Int): Long =
    ((src[offset].toLong() and 0xFF) shl 24) or
        ((src[offset + 1].toLong() and 0xFF) shl 16) or
        ((src[offset + 2].toLong() and 0xFF) shl 8) or
        (src[offset + 3].toLong() and 0xFF)

internal fun buildSidxBox(
    version: Int = 0,
    timescale: Long = 1_000L,
    earliestTicks: Long = 0L,
    firstOffset: Long = 0L,
    entries: List<SidxEntry>,
): ByteArray {
    val timeFieldBytes = if (version == 1) 16 else 8
    val size = 8 + 4 + 4 + 4 + timeFieldBytes + 4 + entries.size * 12
    val out = ByteArray(size)
    putU32(out, 0, size.toLong())
    putU32(out, 4, SidxParser.BOX_TYPE_SIDX)
    out[8] = version.toByte()
    putU32(out, 12, 1L) // reference_ID
    putU32(out, 16, timescale)
    var position = 20
    if (version == 1) {
        putU64(out, position, earliestTicks)
        position += 8
        putU64(out, position, firstOffset)
        position += 8
    } else {
        putU32(out, position, earliestTicks)
        position += 4
        putU32(out, position, firstOffset)
        position += 4
    }
    putU16(out, position, 0) // reserved
    putU16(out, position + 2, entries.size)
    position += 4
    for (entry in entries) {
        val word0 = if (entry.hierarchical) {
            entry.size.toLong() or 0x80000000L
        } else {
            entry.size.toLong()
        }
        putU32(out, position, word0)
        putU32(out, position + 4, entry.durationTicks)
        putU32(out, position + 8, 0x90000000L) // SAP 位图，解析时忽略
        position += 12
    }
    return out
}

/** 合成一条带 `styp` + `sidx` + 媒体分片的 DASH 轨道。 */
internal class SyntheticTrack(
    val bytes: ByteArray,
    val sidxStart: Long,
    val sidxSize: Int,
    val segmentStarts: List<Long>,
    val segmentSizes: List<Int>,
) {
    /** 第 [index] 个分片的实际字节（0 基），用于和预取结果比对。 */
    fun segmentBytes(index: Int): ByteArray =
        bytes.copyOfRange(segmentStarts[index].toInt(), (segmentStarts[index] + segmentSizes[index]).toInt())

    fun range(startByte: Long, endByteInclusive: Long): ByteArray =
        bytes.copyOfRange(startByte.toInt(), endByteInclusive.toInt() + 1)
}

/**
 * @param leadingPadding 放在 `styp` box 里的填充字节数，用来模拟「sidx 不在文件最前面」
 * @param sidxBeforePadding 把 sidx 往后推的额外空间（再插入一个 `free` box）
 */
internal fun buildSyntheticTrack(
    segmentDurationsMs: List<Long> = List(10) { 5_000L },
    segmentSizes: List<Int> = List(10) { 1_024 },
    leadingPadding: Int = 8,
    sidxOffsetOverride: Int? = null,
): SyntheticTrack {
    val stypPayload = 8 + leadingPadding
    val styp = ByteArray(8 + stypPayload)
    putU32(styp, 0, styp.size.toLong())
    putU32(styp, 4, 0x73747970L) // 'styp'

    val sidx = buildSidxBox(
        timescale = 1_000L,
        entries = segmentDurationsMs.zip(segmentSizes) { durationMs, size ->
            SidxEntry(size, durationMs)
        },
    )

    val padding = if (sidxOffsetOverride == null) {
        ByteArray(0)
    } else {
        val required = sidxOffsetOverride - styp.size - sidx.size
        require(required >= 8) { "sidxOffsetOverride 太小" }
        val freeBox = ByteArray(required)
        putU32(freeBox, 0, required.toLong())
        putU32(freeBox, 4, 0x66726565L) // 'free'
        freeBox
    }

    val media = ByteArray(segmentSizes.sum())
    var cursor = 0
    segmentSizes.forEachIndexed { index, size ->
        media.fill((index + 1).toByte(), cursor, cursor + size)
        cursor += size
    }

    val bytes = styp + padding + sidx + media
    val sidxStart = styp.size + padding.size
    val starts = mutableListOf<Long>()
    var position = sidxStart + sidx.size
    for (size in segmentSizes) {
        starts.add(position.toLong())
        position += size
    }
    return SyntheticTrack(bytes, sidxStart.toLong(), sidx.size, starts, segmentSizes)
}

/** 直接从合成轨道里算出预取期望值，避免测试里重复一遍偏移公式。 */
internal fun SyntheticTrack.expectedRange(
    fromSegment: Int,
    toSegmentInclusive: Int,
): Pair<Long, ByteArray> {
    val start = segmentStarts[fromSegment]
    val endExclusive = segmentStarts[toSegmentInclusive] + segmentSizes[toSegmentInclusive]
    return start to bytes.copyOfRange(start.toInt(), endExclusive.toInt())
}
