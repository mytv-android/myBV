package com.github.mytv.bv.player.impl.exo.hevc

/**
 * 首包最小探查：只读判断 HEVC init segment 所必需的 MP4 box 头和有界 `moov`，
 * 不再无条件预读固定 256 KiB。
 *
 * 规则（按顺序）：
 * 1. 顶层只允许 `ftyp`/`styp`/`free`/`skip`/`wide`/`uuid`/`pdin` 之类的轻量前导 box，
 *    随后必须紧跟 `moov`；否则按非目标立即透传。
 * 2. `moov` 读取量以自身声明长度为上限，且不超过 [MAX_MOOV_BYTES]；超限即透传。
 * 3. 每读一块就尝试 [HevcHvcCSanitizer.sanitize]；一旦改写成功立即停止，
 *    不再读 `moov` 后面的音频 `trak` 或其它 box。
 * 4. 非 MP4 数据只读 8 字节就返回；`mdat` 在 `moov` 之前（moov 在文件尾）也立即返回。
 * 5. 探查消费的字节由调用方原样返回给上层，净化是等长改写，因此总长度/绝对偏移不变。
 *
 * 非目标（非 MP4、无 HEVC entry、moov 过大或截断）不做任何字节修改。
 */
internal object HevcInitProbe {

    /** `moov` 读取上限。正常 init segment 只有几 KB；超过则不再尝试净化。 */
    const val MAX_MOOV_BYTES = 1024 * 1024

    private const val BOX_HEADER_BYTES = 8
    private const val LARGE_BOX_HEADER_BYTES = 16

    /** 前导 box 的合理上限，超过视为异常数据。 */
    private const val MAX_LEADING_BOX_BYTES = 64 * 1024
    private const val MAX_LEADING_BOXES = 4

    /** 单次向底层请求的读取粒度：尽早发现目标后停读，避免一次大块阻塞。 */
    private const val READ_CHUNK_BYTES = 16 * 1024

    private val LEADING_BOX_TYPES =
        setOf("ftyp", "styp", "free", "skip", "wide", "uuid", "pdin")

    /**
     * @param read 与 `DataSource.read` 同语义：返回读取字节数，`<= 0` 表示 EOF。
     * @return 已经从底层消费的前缀字节；调用方必须先返回这些字节，再继续读底层。
     */
    fun probe(read: (ByteArray, Int, Int) -> Int): ByteArray {
        val buffer = ProbeBuffer(read)
        var offset = 0
        var leading = 0
        while (true) {
            if (!buffer.fillTo(offset + BOX_HEADER_BYTES)) return buffer.prefix()
            val size32 = buffer.u32(offset)
            val type = buffer.type(offset + 4)
            val headerBytes =
                if (size32 == 1L) LARGE_BOX_HEADER_BYTES else BOX_HEADER_BYTES
            if (!buffer.fillTo(offset + headerBytes)) return buffer.prefix()
            val boxSize = when {
                size32 == 0L -> return buffer.prefix() // 延伸到文件尾，长度不可知
                size32 == 1L -> buffer.u64(offset + 8)
                else -> size32
            }
            if (boxSize < headerBytes) return buffer.prefix()
            if (type == "moov") return probeMoov(buffer, offset, boxSize)
            if (type !in LEADING_BOX_TYPES) return buffer.prefix()
            if (boxSize > MAX_LEADING_BOX_BYTES) return buffer.prefix()
            val next = offset + boxSize
            if (next > Int.MAX_VALUE) return buffer.prefix()
            if (!buffer.fillTo(next.toInt())) return buffer.prefix()
            offset = next.toInt()
            if (++leading >= MAX_LEADING_BOXES) return buffer.prefix()
        }
    }

    private fun probeMoov(buffer: ProbeBuffer, offset: Int, moovSize: Long): ByteArray {
        if (moovSize > MAX_MOOV_BYTES) return buffer.prefix()
        val end = offset + moovSize
        if (end > Int.MAX_VALUE) return buffer.prefix()
        val target = end.toInt()
        buffer.ensureCapacity(target)
        var filled = buffer.size
        while (filled < target) {
            if (!buffer.fillTo(minOf(target, filled + READ_CHUNK_BYTES))) {
                return buffer.prefix()
            }
            filled = buffer.size
            if (HevcHvcCSanitizer.sanitize(buffer.data, 0, filled)) {
                return buffer.prefix() // 已改写目标 hvcC，剩余 moov 不必再读
            }
        }
        return buffer.prefix()
    }

    private class ProbeBuffer(private val read: (ByteArray, Int, Int) -> Int) {
        var data: ByteArray = EMPTY
            private set
        var size = 0
            private set
        private var eof = false

        fun ensureCapacity(capacity: Int) {
            if (data.size < capacity) data = data.copyOf(capacity)
        }

        fun fillTo(target: Int): Boolean {
            if (size >= target) return true
            if (eof) return false
            ensureCapacity(target)
            while (size < target) {
                val count = read(data, size, minOf(target - size, READ_CHUNK_BYTES))
                if (count <= 0) {
                    eof = true
                    return false
                }
                size += count
            }
            return true
        }

        fun prefix(): ByteArray = data.copyOf(size)

        fun u32(offset: Int): Long =
            ((data[offset].toLong() and 0xFF) shl 24) or
                ((data[offset + 1].toLong() and 0xFF) shl 16) or
                ((data[offset + 2].toLong() and 0xFF) shl 8) or
                (data[offset + 3].toLong() and 0xFF)

        fun u64(offset: Int): Long {
            var value = 0L
            for (i in 0 until 8) {
                value = (value shl 8) or (data[offset + i].toLong() and 0xFF)
            }
            return value
        }

        fun type(offset: Int): String = String(
            byteArrayOf(data[offset], data[offset + 1], data[offset + 2], data[offset + 3]),
            Charsets.US_ASCII,
        )
    }

    private val EMPTY = ByteArray(0)
}
