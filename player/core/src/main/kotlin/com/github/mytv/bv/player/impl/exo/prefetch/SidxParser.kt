package com.github.mytv.bv.player.impl.exo.prefetch

/**
 * 纯 Kotlin 的 ISO BMFF `sidx`（Segment Index）解析器。
 *
 * B 站 DASH 的 `.m4s` 采用 `segment_base` 布局：文件开头是 `styp` / `moov`，紧接着一个
 * `sidx` 记录后续分片的时长与字节偏移，再往后才是 `moof` + `mdat`。空降（SponsorBlock）
 * 直接 seek 到片段末尾时，解码器要读的第一段字节就由这张索引决定。
 *
 * 偏移一律换算成「文件绝对字节位置」，与 Media3 `FragmentedMp4Extractor` 的 floor search
 * 语义一致：目标时间落在哪个分片，就从那个分片的第一字节开始预取。这样预热的区间正好是
 * seek 之后 `ProgressiveMediaSource` 立刻要读的区间，命中时省掉一次网络往返。
 *
 * 这里只做纯计算，不引用 Android / media3 常量，因此可以直接在 JVM 单元测试里覆盖。
 *
 * 失败语义：任何字段不合法都返回 `null`，调用方（预取器）静默退回正常播放，绝不猜测。
 */
internal object SidxParser {

    /** `sidx` 的 box type，即 ASCII `'sidx'`；与 32 位无符号读取结果（Long）比较。 */
    const val BOX_TYPE_SIDX = 0x73696478L

    /** 头部探测上限：超过这个长度说明文件结构异常，放弃预取而不是把整个头部读完。 */
    const val MAX_INDEX_BYTES = 512 * 1024

    /** 「长度未知」哨兵，对齐 Media3 `C.LENGTH_UNSET`；纯 JVM 层不直接引用 media3。 */
    const val LENGTH_UNSET = -1L

    /** `sidx` box 的最小合法长度：头 12 字节 + 至少一条 reference。 */
    private const val MIN_BOX_BYTES = 32

    /** 闭区间字节范围 `[startByte, endByteInclusive]`。 */
    class ByteRange(val startByte: Long, val endByteInclusive: Long) {
        /** 区间字节数。 */
        val length: Long get() = endByteInclusive - startByte + 1L

        override fun toString(): String = "ByteRange($startByte..$endByteInclusive)"
    }

    /**
     * 单个 `sidx` 解析结果。
     *
     * 四个数组等长，第 i 个分片：
     * - [timesUs] 分片起始展示时间（微秒）
     * - [durationsUs] 分片时长（微秒）
     * - [offsets] 分片在文件中的绝对起始字节
     * - [sizes] 分片字节数
     */
    class SidxIndex(
        val timesUs: LongArray,
        val durationsUs: LongArray,
        val offsets: LongArray,
        val sizes: IntArray,
    ) {
        val count: Int get() = timesUs.size

        /**
         * 返回覆盖 [targetTimeMs] 起 [windowDurationMs] 毫秒的连续字节区间。
         *
         * 从目标时间所在分片（floor search）开始向后合并，直到覆盖窗口或碰到
         * [maxBytes] 上限。合并只接受物理上首尾相接的分片：`sidx` 允许分片不连续，
         * 但一次 Range 请求只能表达一个区间，遇到空洞就停在空洞前。
         *
         * @return 索引为空、首个分片非法或首个分片已超过 [maxBytes] 时返回 `null`。
         */
        fun findPrefetchRange(targetTimeMs: Long, windowDurationMs: Long, maxBytes: Int): ByteRange? {
            if (count == 0 || maxBytes <= 0) return null
            val targetUs = if (targetTimeMs <= 0L) 0L else targetTimeMs * 1000L
            val startIndex = floorIndex(targetUs)
            val firstSize = sizes[startIndex]
            if (firstSize <= 0 || firstSize > maxBytes) return null

            val startByte = offsets[startIndex]
            var totalBytes = firstSize.toLong()
            val endTargetUs = targetUs + (if (windowDurationMs <= 0L) 0L else windowDurationMs * 1000L)
            var coveredEndUs = timesUs[startIndex] + durationsUs[startIndex]
            var index = startIndex + 1
            while (index < count && coveredEndUs < endTargetUs) {
                val nextSize = sizes[index]
                if (nextSize <= 0 || totalBytes + nextSize > maxBytes) break
                // 只有物理上紧接着上一段的分片才能并进同一个 Range，否则宁可不预取。
                if (offsets[index] != startByte + totalBytes) break
                totalBytes += nextSize
                coveredEndUs = timesUs[index] + durationsUs[index]
                index++
            }
            return ByteRange(startByte, startByte + totalBytes - 1L)
        }

        /** 找到最后一个 `timesUs <= target` 的下标；目标早于首分片时返回 0。 */
        private fun floorIndex(targetUs: Long): Int {
            var low = 0
            var high = count - 1
            var answer = 0
            while (low <= high) {
                val mid = (low + high) ushr 1
                if (timesUs[mid] <= targetUs) {
                    answer = mid
                    low = mid + 1
                } else {
                    high = mid - 1
                }
            }
            return answer
        }
    }

    /**
     * 解析从 [dataOffset] 开始、在文件中绝对位置为 [boxStartByte] 的 `sidx` box。
     *
     * @param data 包含 `sidx` 的缓冲区（可以是整个头部探测结果）
     * @param dataOffset `sidx` box 在 [data] 中的起始下标
     * @param boxStartByte `sidx` box 在媒体文件中的绝对起始字节
     */
    fun parse(data: ByteArray, dataOffset: Int, boxStartByte: Long): SidxIndex? {
        if (dataOffset < 0 || boxStartByte < 0L) return null
        val available = data.size - dataOffset
        if (available < MIN_BOX_BYTES) return null

        val size32 = readU32(data, dataOffset)
        if (readU32(data, dataOffset + 4) != BOX_TYPE_SIDX) return null

        var position = dataOffset + 8
        var boxSize: Long
        when {
            size32 == 1L -> {
                if (available < 40) return null
                boxSize = readI64(data, position)
                position += 8
            }
            size32 == 0L -> {
                // size == 0 表示「延伸到文件末尾」，对 `.m4s` 头部索引没有意义。
                return null
            }
            else -> boxSize = size32
        }
        if (boxSize < MIN_BOX_BYTES || boxSize > available) return null

        val boxEnd = dataOffset + boxSize.toInt()
        if (position + 12 > boxEnd) return null

        val version = data[position].toInt() and 0xFF
        position += 4 // version (1) + flags (3)
        position += 4 // reference_ID
        val timescale = readU32(data, position)
        position += 4
        if (timescale <= 0L) return null

        val earliestPresentationTime: Long
        val firstOffset: Long
        when (version) {
            0 -> {
                if (position + 8 > boxEnd) return null
                earliestPresentationTime = readU32(data, position)
                position += 4
                firstOffset = readU32(data, position)
                position += 4
            }
            1 -> {
                if (position + 16 > boxEnd) return null
                earliestPresentationTime = readI64(data, position)
                position += 8
                firstOffset = readI64(data, position)
                position += 8
            }
            else -> return null
        }
        if (earliestPresentationTime < 0L || firstOffset < 0L) return null

        if (position + 4 > boxEnd) return null
        position += 2 // reserved
        val referenceCount = readU16(data, position)
        position += 2
        if (referenceCount <= 0 || position + referenceCount * 12L > boxEnd) return null

        val timesUs = LongArray(referenceCount)
        val durationsUs = LongArray(referenceCount)
        val offsets = LongArray(referenceCount)
        val sizes = IntArray(referenceCount)

        // ISO/IEC 14496-12：首个分片从 sidx box 结束处加上 first_offset 开始。
        var offset = boxStartByte + boxSize + firstOffset
        var time = earliestPresentationTime
        for (i in 0 until referenceCount) {
            val word0 = readI32(data, position)
            val subsegmentDuration = readU32(data, position + 4)
            position += 12 // 12 字节里最后 4 字节是 SAP 位图，这里用不到

            // 最高位为 1 表示层级式 sidx（引用另一个 sidx），播放器不走这条路径，直接放弃。
            if (word0 and Int.MIN_VALUE != 0) return null
            val referencedSize = word0 and Int.MAX_VALUE
            if (referencedSize <= 0) return null

            offsets[i] = offset
            sizes[i] = referencedSize
            timesUs[i] = scaleToMicros(time, timescale)
            durationsUs[i] = scaleToMicros(subsegmentDuration, timescale)
            offset += referencedSize
            time += subsegmentDuration
        }
        return SidxIndex(timesUs, durationsUs, offsets, sizes)
    }

    /** `Content-Range: bytes start-end/total` 的解析结果。 */
    class ContentRange(val startByte: Long, val endByteInclusive: Long, val totalLength: Long)

    /**
     * 解析 `Content-Range` 头。
     *
     * @return 格式不是 `bytes a-b/c`（总数允许为 `*`）、或数值非法时返回 `null`。
     */
    fun parseContentRange(value: String?): ContentRange? {
        if (value == null) return null
        val trimmed = value.trim()
        if (!trimmed.startsWith("bytes ", ignoreCase = true)) return null
        val body = trimmed.substring(6).trim()
        val slash = body.indexOf('/')
        if (slash <= 0 || slash >= body.length - 1) return null
        val rangePart = body.substring(0, slash).trim()
        val totalPart = body.substring(slash + 1).trim()
        val dash = rangePart.indexOf('-')
        if (dash <= 0 || dash >= rangePart.length - 1) return null
        return try {
            val start = rangePart.substring(0, dash).trim().toLong()
            val end = rangePart.substring(dash + 1).trim().toLong()
            val total = if (totalPart == "*") LENGTH_UNSET else totalPart.toLong()
            if (start < 0L || end < start) return null
            if (total != LENGTH_UNSET && total <= 0L) return null
            ContentRange(start, end, total)
        } catch (ignored: NumberFormatException) {
            null
        }
    }

    /** 把 timescale 计数的 ticks 换算成微秒，避免中间量溢出。 */
    private fun scaleToMicros(value: Long, timescale: Long): Long {
        val wholeSeconds = value / timescale
        val remainder = value % timescale
        return wholeSeconds * 1_000_000L + remainder * 1_000_000L / timescale
    }

    private fun readU16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

    private fun readI32(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)

    private fun readU32(data: ByteArray, offset: Int): Long = readI32(data, offset).toLong() and 0xFFFFFFFFL

    private fun readI64(data: ByteArray, offset: Int): Long =
        (readU32(data, offset) shl 32) or readU32(data, offset + 4)
}
