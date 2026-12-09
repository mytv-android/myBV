package com.github.mytv.bv.player.impl.exo.hevc

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 只验证 [HevcInitProbe] 的“最小探查”契约，不验证 [HevcHvcCSanitizer] 的字节改写：
 *
 * - 普通无 VPS、无 PREFIX_SEI(39) 的素材必须逐字节原样透传；
 * - 探查读取不得越过 `moov` 声明范围；
 * - 底层按小块/碎片返回时，拼回的前缀 + 剩余字节与原始流完全一致（总偏移/长度不变）。
 *
 * 测试数据是按 ISO BMFF / HEVCDecoderConfigurationRecord 语法拼出的合法最小结构：
 * 只含 PPS(34) 数组，不含 VPS、不含 3D SEI，也不构造畸形码流或可能触发第三方
 * 解析器的样本。
 */
class HevcInitProbeTest {

    private val ftyp = box("ftyp", "isom".toByteArray())

    @Test
    fun nonMp4PassesThroughAfterEightBytes() {
        val source = "not a media file".toByteArray()
        val (visible, consumed) = probe(source)

        assertEquals(8, consumed)
        assertContentEquals(source, visible)
    }

    @Test
    fun avcMp4IsUntouchedAndStopsAtMoovEnd() {
        val moovBox = moov(entryType = "avc1")
        val source = ftyp + moovBox + box("mdat", ByteArray(4096))
        val moovEnd = ftyp.size + moovBox.size

        val (visible, consumed) = probe(source)

        assertEquals(moovEnd, consumed, "读到 moov 末尾就应停止，不能越界读后面的 mdat")
        assertContentEquals(source, visible)
    }

    @Test
    fun hevcWithoutVpsPassesThroughUnchanged() {
        val moovBox = moov(entryType = "hvc1")
        val source = ftyp + moovBox + box("mdat", ByteArray(200_000))
        val moovEnd = ftyp.size + moovBox.size

        val (visible, consumed) = probe(source)

        assertEquals(moovEnd, consumed, "无 VPS 的普通 hvcC 不应触发额外读取")
        assertTrue(moovEnd < source.size)
        assertContentEquals(source, visible, "没有可净化内容时必须原样透传")
    }

    @Test
    fun moovAfterMdatIsPassedThroughWithoutReadingMdat() {
        val mdatHeader = u32(10_000_000) + "mdat".toByteArray()
        val source = ftyp + mdatHeader + moov(entryType = "hvc1")

        val (visible, consumed) = probe(source)

        assertEquals(ftyp.size + 8, consumed, "不应为了 moov 跳过 mdat")
        assertContentEquals(source, visible)
    }

    @Test
    fun oversizedMoovIsPassedThroughAfterHeader() {
        val header = u32(HevcInitProbe.MAX_MOOV_BYTES + 1) + "moov".toByteArray()
        val source = ftyp + header + ByteArray(64)

        val (visible, consumed) = probe(source)

        assertEquals(ftyp.size + 8, consumed)
        assertContentEquals(source, visible)
    }

    @Test
    fun truncatedMoovIsPassedThrough() {
        val source = ftyp + u32(5000) + "moov".toByteArray() + ByteArray(200)

        val (visible, consumed) = probe(source)

        assertEquals(source.size, consumed)
        assertContentEquals(source, visible)
    }

    @Test
    fun leadingFreeBoxBeforeMoovIsAcceptedWithoutRewriting() {
        val moovBox = moov(entryType = "hvc1")
        val source = ftyp + box("free", ByteArray(32)) + moovBox + box("mdat", ByteArray(1024))
        val moovEnd = ftyp.size + box("free", ByteArray(32)).size + moovBox.size

        val (visible, consumed) = probe(source)

        assertEquals(moovEnd, consumed)
        assertContentEquals(source, visible)
    }

    @Test
    fun partialUpstreamReadsKeepOffsetsAndLength() {
        val moovBox = moov(entryType = "hvc1")
        val source = ftyp + moovBox + box("mdat", ByteArray(64 * 1024))
        val moovEnd = ftyp.size + moovBox.size

        val (visible, consumed) = probe(source, maxChunk = 3)

        assertEquals(source.size, visible.size, "拼回的流长度必须不变")
        assertEquals(moovEnd, consumed, "碎片读不能改变 moov 边界")
        assertContentEquals(source, visible, "碎片读拼回后必须逐字节一致")
    }

    @Test
    fun emptySourceIsSafe() {
        val (visible, consumed) = probe(ByteArray(0))

        assertEquals(0, consumed)
        assertEquals(0, visible.size)
    }

    /** 返回“前缀 + 底层剩余字节”，等价于包装后的可见流；第二个值是已消费字节数。 */
    private fun probe(source: ByteArray, maxChunk: Int = Int.MAX_VALUE): Pair<ByteArray, Int> {
        val fake = FakeSource(source, maxChunk)
        val prefix = HevcInitProbe.probe(fake::read)
        val rest = source.copyOfRange(fake.position, source.size)
        return (prefix + rest) to fake.position
    }

    private class FakeSource(
        val bytes: ByteArray,
        private val maxChunk: Int,
    ) {
        var position = 0
            private set

        fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= bytes.size) return -1
            val count = minOf(length, maxChunk, bytes.size - position)
            bytes.copyInto(buffer, offset, position, position + count)
            position += count
            return count
        }
    }

    /**
     * 只含 PPS(34) 的合法 hvcC：没有 VPS，也没有 PREFIX_SEI，属于“非目标”普通素材。
     */
    private fun moov(entryType: String): ByteArray {
        val hvcC = hvcCPayload(listOf(NalArray(34, listOf(byteArrayOf(0x68, 0x01)))))
        return box(
            "moov",
            box("mvhd", ByteArray(100)) +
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
                                        box(entryType, ByteArray(78) + box("hvcC", hvcC)),
                                ),
                            ),
                        ),
                    ),
                ),
        )
    }

    private data class NalArray(val type: Int, val nalUnits: List<ByteArray>)

    private fun hvcCPayload(arrays: List<NalArray>): ByteArray {
        val payload = ArrayList<Byte>(23)
        repeat(23) { payload += 0 }
        payload[0] = 1
        payload[21] = 0x0F
        payload[22] = arrays.size.toByte()
        arrays.forEach { array ->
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
