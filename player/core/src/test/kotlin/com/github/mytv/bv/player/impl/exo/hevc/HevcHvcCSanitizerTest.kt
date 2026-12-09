package com.github.mytv.bv.player.impl.exo.hevc

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 覆盖 [HevcHvcCSanitizer] 的纯字节行为：只有当 `hvcC` 里的 VPS 确实被 media3 回退成
 * 单层、且 SEI 确实带 3D 参考显示信息时，才等长改写该 `PREFIX_SEI` 数组的类型；其他
 * 结构一律不动。
 *
 * MP4 容器按 ISO BMFF 语法拼装；VPS / SEI 的 NAL 内容直接取自 media3 自带
 * `NalUnitUtilTest` 里公开的真实码流片段，因此判定结果与 media3 自己的解析完全一致。
 * 不构造畸形码流，也不包含特制的崩溃样本。
 */
class HevcHvcCSanitizerTest {

    /**
     * media3 自带 `NalUnitUtilTest` 里的真实单层 HEVC VPS：`parseH265VpsNalUnit`
     * 解析后 `layerInfos` 为空，正是 `HevcConfig.parseImpl` 会回退成单层的情形。
     */
    private val singleLayerVps = hex(
        "40 01 0C 01 FF FF 22 20 00 00 03 00 B0 00 00 03 00 00 03 00 99 2C 09"
    )

    /** media3 自带测试里的真实 MV-HEVC 双视角 VPS：`layerInfos` 有两条真实层信息。 */
    private val multiLayerVps = hex(
        "40 01 0C 11 FF FF 01 60 00 00 03 00 B0 00 00 03 00 00 03 00 78 15 C1 5B " +
            "00 20 00 28 24 C1 97 06 02 00 00 03 00 BF 80 00 00 03 00 00 78 8D 07 80 " +
            "04 40 A0 1E 5C 52 BF 48"
    )

    /**
     * media3 自带测试里的真实 3D 参考显示信息 SEI（PREFIX_SEI + payloadType 176），
     * 能被 `parseH265Sei3dRefDisplayInfo` 完整解析出来。
     */
    private val sei3dRefDisplay = hex("4E 01 B0 04 04 0A 80 20 80")

    /** 普通 PREFIX_SEI NAL：payloadType 5 = user_data_unregistered。 */
    private val seiPlain = hex("4E 01 05 02 AA BB 80")

    private fun hex(text: String): ByteArray =
        text.split(' ')
            .filter { it.isNotEmpty() }
            .map { it.toInt(16).toByte() }
            .toByteArray()

    @Test
    fun singleLayerVpsPlus3dSeiIsRewrittenInPlace() {
        val original = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 32, nalUnits = listOf(singleLayerVps)),
                    NalArray(type = 39, nalUnits = listOf(sei3dRefDisplay)),
                )
            )
        )
        val expected = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 32, nalUnits = listOf(singleLayerVps)),
                    NalArray(type = 40, nalUnits = listOf(sei3dRefDisplay)),
                )
            )
        )

        assertTrue(HevcHvcCSanitizer.sanitize(original))

        assertEquals(expected.size, original.size, "净化必须等长，否则 MP4 绝对偏移会错位")
        assertContentEquals(expected, original)
    }

    /** 多层（真双视角）VPS 下 media3 不会取空列表下标，禁止改写。 */
    @Test
    fun multiLayerVpsPlus3dSeiIsUntouched() {
        val bytes = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 32, nalUnits = listOf(multiLayerVps)),
                    NalArray(type = 39, nalUnits = listOf(sei3dRefDisplay)),
                )
            )
        )
        val original = bytes.copyOf()

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))

        assertContentEquals(original, bytes)
    }

    /** 没有 VPS 时 `currentVpsData` 仍是 null，media3 根本走不到取值那一步。 */
    @Test
    fun missingVpsIsUntouched() {
        val bytes = mp4With(hvcCPayload(listOf(NalArray(type = 39, nalUnits = listOf(sei3dRefDisplay)))))
        val original = bytes.copyOf()

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))

        assertContentEquals(original, bytes)
    }

    /** VPS 解析不动就无法判定单层，按不可判定一律透传。 */
    @Test
    fun unparseableVpsIsUntouched() {
        val bytes = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 32, nalUnits = listOf(byteArrayOf(1, 2, 3, 4))),
                    NalArray(type = 39, nalUnits = listOf(sei3dRefDisplay)),
                )
            )
        )
        val original = bytes.copyOf()

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))

        assertContentEquals(original, bytes)
    }

    /** SEI 排在 VPS 之前时，media3 解析到 SEI 还没有 VPS 数据，同样不会崩。 */
    @Test
    fun seiBeforeVpsIsUntouched() {
        val bytes = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 39, nalUnits = listOf(sei3dRefDisplay)),
                    NalArray(type = 32, nalUnits = listOf(singleLayerVps)),
                )
            )
        )
        val original = bytes.copyOf()

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))

        assertContentEquals(original, bytes)
    }

    @Test
    fun secondRunIsNoOp() {
        val bytes = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 32, nalUnits = listOf(singleLayerVps)),
                    NalArray(type = 39, nalUnits = listOf(sei3dRefDisplay)),
                )
            )
        )

        assertTrue(HevcHvcCSanitizer.sanitize(bytes))
        val once = bytes.copyOf()

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))
        assertContentEquals(once, bytes)
    }

    /** 关键的安全性约束：普通 PREFIX SEI（HDR 元数据等）不能被顺手改类型。 */
    @Test
    fun prefixSeiWithout3dReferenceInfoIsUntouched() {
        val bytes = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 32, nalUnits = listOf(singleLayerVps)),
                    NalArray(type = 39, nalUnits = listOf(seiPlain)),
                )
            )
        )
        val original = bytes.copyOf()

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))

        assertContentEquals(original, bytes)
    }

    @Test
    fun threeDReferenceInfoIsFoundAfterAnotherSeiMessage() {
        // 同一个 SEI NAL 里先是一条 user_data_unregistered，再是 3D 参考显示信息。
        val combined = hex("4E 01 05 02 AA BB B0 04 04 0A 80 20 80")
        val bytes = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 32, nalUnits = listOf(singleLayerVps)),
                    NalArray(type = 39, nalUnits = listOf(combined)),
                )
            )
        )

        assertTrue(HevcHvcCSanitizer.sanitize(bytes))
        assertEquals(40, bytes.firstSeiArrayType())
    }

    /**
     * `HevcConfig.parseImpl` 只解析每个数组的第一个 NAL（`j == 0`），第二个 NAL 里的
     * 3D SEI 不会触发崩溃，因此不改写，避免做没有必要的类型变更。
     */
    @Test
    fun threeDReferenceInfoInSecondNalUnitIsNotRewritten() {
        val bytes = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 32, nalUnits = listOf(singleLayerVps)),
                    NalArray(type = 39, nalUnits = listOf(seiPlain, sei3dRefDisplay)),
                )
            )
        )
        val original = bytes.copyOf()

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))

        assertContentEquals(original, bytes)
    }

    @Test
    fun recordWithoutPrefixSeiIsUntouched() {
        val bytes = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 32, nalUnits = listOf(singleLayerVps)),
                    NalArray(type = 33, nalUnits = listOf(byteArrayOf(3, 4))),
                    NalArray(type = 34, nalUnits = listOf(byteArrayOf(5, 6))),
                )
            )
        )
        val original = bytes.copyOf()

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))

        assertContentEquals(original, bytes)
    }

    @Test
    fun suffixSeiIsAlreadySafe() {
        val bytes = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 32, nalUnits = listOf(singleLayerVps)),
                    NalArray(type = 40, nalUnits = listOf(sei3dRefDisplay)),
                )
            )
        )
        val original = bytes.copyOf()

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))

        assertContentEquals(original, bytes)
    }

    @Test
    fun emptySeiArrayIsLeftAlone() {
        val bytes = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 32, nalUnits = listOf(singleLayerVps)),
                    NalArray(type = 39, nalUnits = emptyList()),
                )
            )
        )
        val original = bytes.copyOf()

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))

        assertContentEquals(original, bytes)
    }

    @Test
    fun nonMp4BytesAreIgnored() {
        val bytes = "not a media file".toByteArray()
        val original = bytes.copyOf()

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))

        assertContentEquals(original, bytes)
    }

    @Test
    fun truncatedHeaderDoesNotThrow() {
        val bytes = mp4With(hvcCPayload(listOf(NalArray(type = 39, nalUnits = listOf(sei3dRefDisplay)))))
            .copyOfRange(0, 40)

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))
    }

    @Test
    fun hvcCNestedUnderAvcEntryIsIgnored() {
        val bytes = mp4With(
            hvcCPayload(
                listOf(
                    NalArray(type = 32, nalUnits = listOf(singleLayerVps)),
                    NalArray(type = 39, nalUnits = listOf(sei3dRefDisplay)),
                )
            ),
            entryType = "avc1",
        )
        val original = bytes.copyOf()

        assertFalse(HevcHvcCSanitizer.sanitize(bytes))

        assertContentEquals(original, bytes)
    }

    @Test
    fun completeMoovEndIsReportedOnceMoovIsFullyBuffered() {
        val bytes = mp4With(hvcCPayload(listOf(NalArray(type = 39, nalUnits = listOf(sei3dRefDisplay)))))

        // ftyp 在前，moov 紧随其后：读全时 moov 结束位置就是数据长度。
        assertEquals(bytes.size, HevcHvcCSanitizer.completeMoovEnd(bytes))

        // 少一个字节就无法定论，必须继续读。
        assertEquals(-1, HevcHvcCSanitizer.completeMoovEnd(bytes, bytes.size - 1))
    }

    @Test
    fun completeMoovEndIsFoundBeforeTrailingMediaData() {
        val header = mp4With(hvcCPayload(listOf(NalArray(type = 39, nalUnits = listOf(sei3dRefDisplay)))))
        val bytes = header + box("mdat", ByteArray(16))

        assertEquals(header.size, HevcHvcCSanitizer.completeMoovEnd(bytes))
    }

    @Test
    fun completeMoovEndIsUnknownForNonMp4() {
        assertEquals(-1, HevcHvcCSanitizer.completeMoovEnd("not a media file".toByteArray()))
    }

    /** 非 MP4 数据的第一 "box" 常被读成 0xFFFFFFFF，不能被当成超大偏移继续跳。 */
    @Test
    fun completeMoovEndSurvivesAbsurdBoxSize() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()) +
            "mdat".toByteArray() + ByteArray(16)

        assertEquals(-1, HevcHvcCSanitizer.completeMoovEnd(bytes))
    }

    @Test
    fun completeMoovEndIsUnknownWhenMoovIsNotFullyBuffered() {
        // 只有 moov 的头部，声明长度远超已读窗口。
        val header = u32(4096) + "moov".toByteArray() + ByteArray(16)

        assertEquals(-1, HevcHvcCSanitizer.completeMoovEnd(header))
    }

    private data class NalArray(val type: Int, val nalUnits: List<ByteArray>)

    /** 找到 `hvcC` 里第一个 SEI 数组（39/40）的 `nal_unit_type`（仅用于断言）。 */
    private fun ByteArray.firstSeiArrayType(): Int {
        val record = indexOfAscii("hvcC") + 4
        val arrayCount = this[record + 22].toInt() and 0xFF
        var position = record + 23
        repeat(arrayCount) {
            val type = this[position].toInt() and 0x3F
            if (type == 39 || type == 40) return type
            val nalCount =
                ((this[position + 1].toInt() and 0xFF) shl 8) or (this[position + 2].toInt() and 0xFF)
            var cursor = position + 3
            repeat(nalCount) {
                val length = ((this[cursor].toInt() and 0xFF) shl 8) or
                    (this[cursor + 1].toInt() and 0xFF)
                cursor += 2 + length
            }
            position = cursor
        }
        return -1
    }

    private fun ByteArray.indexOfAscii(text: String): Int {
        val needle = text.toByteArray(Charsets.US_ASCII)
        for (i in 0..size - needle.size) {
            if (needle.indices.all { this[i + it] == needle[it] }) return i
        }
        return -1
    }

    /**
     * 拼一个 `ftyp + moov(trak(mdia(minf(stbl(stsd(entry(hvcC)))))))` 的最小合法结构。
     */
    private fun mp4With(hvcCPayload: ByteArray, entryType: String = "hvc1"): ByteArray =
        box("ftyp", "isom".toByteArray()) +
            box(
                "moov",
                box(
                    "trak",
                    box(
                        "mdia",
                        box(
                            "minf",
                            box(
                                "stbl",
                                box(
                                    "stsd",
                                    ByteArray(4) + u32(1) +
                                        box(entryType, ByteArray(78) + box("hvcC", hvcCPayload)),
                                ),
                            )
                        )
                    )
                )
            )

    /** 只拼 `hvcC` 的 payload（不含 8 字节 box 头）。 */
    private fun hvcCPayload(arrays: List<NalArray>): ByteArray {
        val payload = ArrayList<Byte>()
        repeat(23) { payload += 0 }
        payload[0] = 1 // configurationVersion
        payload[21] = 0x0F // lengthSizeMinusOne = 3
        payload[22] = arrays.size.toByte()
        arrays.forEach { array ->
            assertEquals(array.type, array.type and 0xFF, "nal_unit_type 必须在一个字节内")
            payload += array.type.toByte()
            payload += ((array.nalUnits.size shr 8) and 0xFF).toByte()
            payload += (array.nalUnits.size and 0xFF).toByte()
            array.nalUnits.forEach { nal ->
                payload += ((nal.size shr 8) and 0xFF).toByte()
                payload += (nal.size and 0xFF).toByte()
                nal.forEach { payload += it }
            }
        }
        return payload.toByteArray()
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val size = 8 + payload.size
        return u32(size) + type.toByteArray(Charsets.US_ASCII) + payload
    }

    private fun u32(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte(),
    )
}
