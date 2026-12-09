package com.github.mytv.bv.player.impl.exo.prefetch

/**
 * 在文件头部的字节缓冲区里按 ISO BMFF 的 box 结构逐层跳过，定位顶层的 `sidx`。
 *
 * B 站 DASH 元数据里没有可靠的 `indexRange`（换 CDN、换清晰度后都会变），因此预取器
 * 只能对已知 URL 发一次很小的 `Range` 请求，从这个头部探测结果里扫描 `sidx`。
 *
 * 扫描是严格按 box 长度前进的，不做字节级模式匹配：只有真正的顶层 `sidx` 才会被认出来，
 * 不会把 `mdat` 里碰巧出现的 `'sidx'` 字样当成索引。遇到 `moof` / `mdat` 即说明索引区
 * 已经过去，直接判定为「没有 sidx」。
 */
internal object Mp4BoxScanner {

    /** 单个 box 的最小头长度。 */
    private const val BOX_HEADER_BYTES = 8

    /** 64 位长度字段的 box 头长度。 */
    private const val LARGE_BOX_HEADER_BYTES = 16

    /** 防御性上限：正常 `.m4s` 头部不会超过这么多个 box。 */
    private const val MAX_BOXES = 64

    private const val BOX_TYPE_MOOF = 0x6D6F6F66L // 'moof'
    private const val BOX_TYPE_MDAT = 0x6D646174L // 'mdat'

    /** 扫描结果。 */
    sealed interface Result {
        /**
         * 找到了顶层 `sidx`。
         *
         * @param startByte 在媒体文件中的绝对起始字节
         * @param size box 总长度（含头）
         * @param offset 在传入缓冲区中的起始下标
         */
        class Found(val startByte: Long, val size: Long, val offset: Int) : Result

        /** 缓冲区在 box 中间结束，需要更长的探测区间；不代表文件里没有 `sidx`。 */
        data object Incomplete : Result

        /** 已经走到媒体数据（或结构损坏），可以确定没有可用的 `sidx`。 */
        data object Absent : Result
    }

    /**
     * 从 [from] 开始扫描顶层 box。
     *
     * @param data 头部探测缓冲区
     * @param baseOffset [data] 第 0 字节对应的文件绝对位置（探测请求从 0 开始时为 0）
     */
    fun findSidx(data: ByteArray, from: Int = 0, baseOffset: Long = 0L): Result {
        if (from < 0 || from >= data.size) return Result.Absent
        var position = from
        var visited = 0
        while (position < data.size) {
            if (visited++ >= MAX_BOXES) return Result.Absent
            val remaining = data.size - position
            if (remaining < BOX_HEADER_BYTES) return Result.Incomplete

            val size32 = readU32(data, position)
            val type = readU32(data, position + 4)
            if (type == BOX_TYPE_MOOF || type == BOX_TYPE_MDAT) return Result.Absent

            var headerBytes = BOX_HEADER_BYTES
            var boxSize: Long
            when (size32) {
                1L -> {
                    if (remaining < LARGE_BOX_HEADER_BYTES) return Result.Incomplete
                    boxSize = readI64(data, position + 8)
                    headerBytes = LARGE_BOX_HEADER_BYTES
                    if (boxSize < 0L) return Result.Absent
                }
                0L -> {
                    // 「延伸到文件末尾」：头部探测拿不到完整 box，视为需要更多数据。
                    return if (type == SidxParser.BOX_TYPE_SIDX) Result.Incomplete else Result.Absent
                }
                else -> boxSize = size32
            }

            if (boxSize < headerBytes) return Result.Absent
            if (type == SidxParser.BOX_TYPE_SIDX) {
                return if (boxSize > remaining) {
                    Result.Incomplete
                } else {
                    Result.Found(baseOffset + position, boxSize, position)
                }
            }
            if (boxSize > remaining) return Result.Incomplete
            position += boxSize.toInt()
        }
        return Result.Absent
    }

    private fun readU32(data: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0 until 4) {
            value = (value shl 8) or (data[offset + i].toLong() and 0xFF)
        }
        return value
    }

    private fun readI64(data: ByteArray, offset: Int): Long =
        (readU32(data, offset) shl 32) or readU32(data, offset + 4)
}
