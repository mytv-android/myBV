package com.github.mytv.bv.player.impl.exo.hevc

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.NalUnitUtil

/**
 * 规避 Media3 `HevcConfig.parseImpl` 在特定 HEVC `hvcC` 上的崩溃。
 *
 * 背景：`HevcConfig.parseImpl` 在解析 `hvcC` 时，若同时出现
 * 1. 一个会回退成单层的 VPS（`H265VpsData.layerInfos` 为空 `ImmutableList`），且
 * 2. 一个 `PREFIX_SEI`（NAL 类型 39）数组，且该 SEI 里带
 *    `three_dimensional_reference_displays_info`（payloadType 176）
 *
 * 就会执行 `currentVpsData.layerInfos.get(0)`，对空列表取下标抛
 * `IndexOutOfBoundsException`。media3 把它包成 `Loader$UnexpectedLoaderException`，
 * 最终表现为不可恢复的 `ExoPlaybackException: Source error`。
 * 该缺陷在 media3 1.5.1、1.11.1 以及当前 upstream main 里都还在（只在 `HevcConfig`
 * 的立体模式识别分支里用到 `layerInfos`，单层回退时列表为空）。
 *
 * B 站 HEVC 流的 `hvcC` 里确实会带这类 3D SEI，所以普通电视上也会撞到。
 *
 * 处理办法：不改 NAL 内容，只把「已确证会崩」的那个 `PREFIX_SEI` 数组的 `nal_unit_type`
 * 从 `PREFIX_SEI`(39) 改成 `SUFFIX_SEI`(40)。`HevcConfig` 只对 39 做立体模式解析，改类型
 * 后这一支不再进入；NAL 内容仍作为 codec-specific data 原样交给解码器，因此 HDR 静态
 * 元数据等其它 SEI 一律不受影响（它们的数组类型不动）。改写等长、就地，不会破坏 MP4 里的
 * 绝对偏移。
 *
 * 改写前必须先确认「确实会崩」，判定完全复用 media3 自己的解析器，而不是另写一套：
 * 用 `NalUnitUtil.parseH265VpsNalUnit` 解析 VPS，只有结果 `layerInfos` 为空（即 media3
 * 已回退成单层）才算确认；VPS 缺失、解析失败或多层时一律原样透传。同理，SEI 是否真的
 * 带 176 由 `NalUnitUtil.parseH265Sei3dRefDisplayInfo` 判定，与 `HevcConfig` 的解析入口
 * 保持一致。两处都只看每个数组的**第一个** NAL，因为 `HevcConfig.parseImpl` 只在
 * `j == 0` 时解析 VPS/SPS/SEI。
 *
 * 只在 `impl/exo` 内部使用。调用方在把字节交给 `ProgressiveMediaSource` 之前调用
 * [sanitize]，见 [HevcInitGuardDataSource]。
 */
internal object HevcHvcCSanitizer {

    /** `hvcC` 里 NAL 类型字段的低 6 位。 */
    private const val NAL_TYPE_MASK = 0x3F

    /** `array_completeness` + 保留位，改写时保留。 */
    private const val ARRAY_FLAGS_MASK = 0xC0

    private const val NAL_TYPE_VPS = 32
    private const val NAL_TYPE_PREFIX_SEI = 39
    private const val NAL_TYPE_SUFFIX_SEI = 40

    /** 与 `HevcConfig.parseImpl` 里的 `currentVpsData` 对应：未知即不可能崩，无需改写。 */
    private const val VPS_UNKNOWN = 0

    /** VPS 解析成功且 `layerInfos` 为空：media3 已回退成单层，此时带 176 的 SEI 必崩。 */
    private const val VPS_SINGLE_LAYER = 1

    /** VPS 解析成功且存在真实层信息：media3 不会取空列表下标，不得改写。 */
    private const val VPS_MULTI_LAYER = 2

    /** 固定 23 字节的 HEVCDecoderConfigurationRecord 头。 */
    private const val HVCC_HEADER_SIZE = 23
    private const val HVCC_CONFIGURATION_VERSION = 1

    /** VisualSampleEntry 在 8 字节 box 头之后还有 78 字节固定字段。 */
    private const val VISUAL_SAMPLE_ENTRY_HEADER_SIZE = 78

    /** 需要继续向下遍历的容器 box。 */
    private val CONTAINER_BOXES = setOf(
        "moov", "trak", "mdia", "minf", "stbl", "dinf", "edts", "mvex",
        "moof", "traf", "mfra", "udta",
    )

    /** 承载 `hvcC` 的样例描述类型。 */
    private val HEVC_SAMPLE_ENTRY_BOXES = setOf("hvc1", "hev1")

    /** 防止异常/畸形数据造成过深递归。 */
    private const val MAX_DEPTH = 12

    /**
     * 就地净化 `[start, end)` 里所有 HEVC `hvcC` 的 SEI 数组类型。
     *
     * 只改写「VPS 已确证被 media3 回退成单层，且第一个 SEI NAL 确实能解析出 payloadType
     * 176」的那些 `PREFIX_SEI` 数组。
     *
     * @return 有字节被改写时返回 true；数据不是 MP4、没有 `hvcC`、结构不完整、无法判定是否
     *     单层、或没有需要处理的数组时返回 false，且不会修改任何字节。
     */
    fun sanitize(bytes: ByteArray, start: Int = 0, end: Int = bytes.size): Boolean {
        if (start < 0 || end > bytes.size || end - start < 8) return false
        return sanitizeBoxes(bytes, start, end, 0)
    }

    /**
     * 返回顶层 `moov` box 的结束偏移，用于判断「头部已经读全，可以停」。
     *
     * 渐进式 MP4 的 `moov`（`hvcC` 就在其中）位于文件最前面，按顶层 box 顺序扫描即可
     * 确定它的结束位置，无需真的解析内容。数据还没覆盖到 `moov` 末尾、或根本不是
     * MP4 时返回 -1。
     */
    fun completeMoovEnd(bytes: ByteArray, length: Int = bytes.size): Int {
        if (length <= 0 || length > bytes.size) return -1
        var offset = 0
        while (offset + BOX_HEADER_SIZE <= length) {
            val size32 = readUInt32(bytes, offset)
            val headerSize = if (size32 == 1L) 16 else BOX_HEADER_SIZE
            if (offset + headerSize > length) return -1
            val isMoov = readType(bytes, offset + 4) == "moov"
            val boxSize = when (size32) {
                // 延伸到末尾：窗口内没有 moov（或 moov 自己还没读完），都无从判断。
                0L -> return -1
                1L -> readUInt64(bytes, offset + 8)
                else -> size32
            }
            // 长度非法（含 64 位负值）直接放弃，避免下面转换溢出。
            if (boxSize < headerSize) return -1
            val boxEnd = offset + boxSize
            // 这个 box 还没读全：可能是非 faststart 的巨大 mdat，也可能是任意非 MP4 数据
            // 恰好被读成超大 size。两种情况都只能返回未知，交给读取上限兜底。
            if (boxEnd > length || boxEnd < 0) return -1
            if (isMoov) return boxEnd.toInt()
            offset = boxEnd.toInt()
        }
        return -1
    }

    private fun sanitizeBoxes(bytes: ByteArray, start: Int, end: Int, depth: Int): Boolean {
        if (depth > MAX_DEPTH) return false
        var changed = false
        var offset = start
        while (offset + BOX_HEADER_SIZE <= end) {
            val size32 = readUInt32(bytes, offset)
            val type = readType(bytes, offset + 4)
            val headerSize = if (size32 == 1L) 16 else BOX_HEADER_SIZE
            if (offset + headerSize > end) return changed
            val boxSize = when {
                size32 == 0L -> (end - offset).toLong() // 延伸到末尾
                size32 == 1L -> readUInt64(bytes, offset + 8)
                else -> size32
            }
            if (boxSize < headerSize) return changed // 畸形长度就停，不猜
            val payloadStart = offset + headerSize
            if (payloadStart > end) return changed
            // moov 可能比预读窗口大，但 hvcC 在 moov 靠前的位置：只要求当前 box 的
            // 头部落在窗口内，可遍历部分按窗口截断，而不是整箱都必须读完。
            val declaredEnd = offset + boxSize
            val payloadEnd = minOf(declaredEnd, end.toLong()).toInt()
            changed = when {
                type == "hvcC" -> sanitizeHvcC(bytes, payloadStart, payloadEnd) || changed
                type == "stsd" -> sanitizeBoxes(bytes, payloadStart + 8, payloadEnd, depth + 1) || changed
                type in HEVC_SAMPLE_ENTRY_BOXES ->
                    sanitizeBoxes(bytes, payloadStart + VISUAL_SAMPLE_ENTRY_HEADER_SIZE, payloadEnd, depth + 1) ||
                        changed
                type in CONTAINER_BOXES -> sanitizeBoxes(bytes, payloadStart, payloadEnd, depth + 1) || changed
                else -> false
            }
            if (declaredEnd >= end) return changed
            offset = declaredEnd.toInt()
        }
        return changed
    }

    private fun sanitizeHvcC(bytes: ByteArray, start: Int, end: Int): Boolean {
        if (end - start < HVCC_HEADER_SIZE + 1) return false
        if ((bytes[start].toInt() and 0xFF) != HVCC_CONFIGURATION_VERSION) return false

        val numberOfArrays = bytes[start + 22].toInt() and 0xFF
        val rewriteTargets = ArrayList<Int>(1)
        var currentVps = VPS_UNKNOWN
        var position = start + HVCC_HEADER_SIZE
        repeat(numberOfArrays) {
            if (position + 3 > end) return false
            val typeByte = bytes[position].toInt() and 0xFF
            val nalType = typeByte and NAL_TYPE_MASK
            val numberOfNalUnits = readUInt16(bytes, position + 1)
            val bodyStart = position + 3
            val bodyEnd = nalUnitsEnd(bytes, bodyStart, numberOfNalUnits, end) ?: return false
            // HevcConfig.parseImpl 只解析每个数组的第一个 NAL（j == 0），这里保持一致。
            if (numberOfNalUnits > 0) {
                val firstNalStart = bodyStart + 2
                val firstNalLength = readUInt16(bytes, bodyStart)
                when (nalType) {
                    NAL_TYPE_VPS ->
                        currentVps = vpsState(bytes, firstNalStart, firstNalLength, end)
                    NAL_TYPE_PREFIX_SEI ->
                        if (currentVps == VPS_SINGLE_LAYER &&
                            declares3dRefDisplayInfo(bytes, firstNalStart, firstNalLength, end)
                        ) {
                            rewriteTargets.add(position)
                        }
                }
            }
            position = bodyEnd
        }
        // 所有数组都判定成功后才落笔，保证要么全改、要么一个字节都不动。
        rewriteTargets.forEach { target ->
            bytes[target] =
                ((bytes[target].toInt() and ARRAY_FLAGS_MASK) or NAL_TYPE_SUFFIX_SEI).toByte()
        }
        return rewriteTargets.isNotEmpty()
    }

    /** 跳过 `count` 个 NAL 单元后的结束位置；结构不完整时返回 null。 */
    private fun nalUnitsEnd(bytes: ByteArray, start: Int, count: Int, end: Int): Int? {
        var cursor = start
        repeat(count) {
            if (cursor + 2 > end) return null
            cursor += 2 + readUInt16(bytes, cursor)
            if (cursor > end) return null
        }
        return cursor
    }

    /**
     * 复用 media3 的 VPS 解析判断这条 VPS 是否已被回退成单层。
     *
     * 这是崩溃的充要前提：`HevcConfig.parseImpl` 只有在 `currentVpsData.layerInfos` 为空、
     * 又遇到可解析的 3D 参考显示信息时，才会对空列表取 `get(0)`。VPS 缺失、无法解析或
     * 确实是多层时都返回 [VPS_UNKNOWN]/[VPS_MULTI_LAYER]，一律原样透传。
     */
    @OptIn(UnstableApi::class)
    private fun vpsState(bytes: ByteArray, nalStart: Int, nalLength: Int, end: Int): Int {
        val nalEnd = nalStart + nalLength
        if (nalLength <= 2 || nalEnd > end) return VPS_UNKNOWN
        return try {
            if (NalUnitUtil.parseH265VpsNalUnit(bytes, nalStart, nalEnd).layerInfos.isEmpty()) {
                VPS_SINGLE_LAYER
            } else {
                VPS_MULTI_LAYER
            }
        } catch (e: RuntimeException) {
            // 这份 VPS 媒体自己解析不动，media3 也不会得到一个空 layerInfos 让它去取下标。
            VPS_UNKNOWN
        }
    }

    /**
     * 这个 PREFIX_SEI NAL 是否真的会被 media3 解析成
     * `three_dimensional_reference_displays_info`（payloadType 176）。
     *
     * 直接调用 media3 自己的解析器，避免实现第二套 SEI 扫描而与 `HevcConfig` 产生分歧。
     * 返回 null 表示 media3 拿不到 176 数据，也就不会走到 `layerInfos.get(0)`。
     */
    @OptIn(UnstableApi::class)
    private fun declares3dRefDisplayInfo(
        bytes: ByteArray,
        nalStart: Int,
        nalLength: Int,
        end: Int,
    ): Boolean {
        val nalEnd = nalStart + nalLength
        if (nalLength <= 2 || nalEnd > end) return false
        return try {
            NalUnitUtil.parseH265Sei3dRefDisplayInfo(bytes, nalStart, nalEnd) != null
        } catch (e: RuntimeException) {
            false
        }
    }

    private fun readType(bytes: ByteArray, offset: Int): String =
        String(
            byteArrayOf(bytes[offset], bytes[offset + 1], bytes[offset + 2], bytes[offset + 3]),
            Charsets.US_ASCII,
        )

    private fun readUInt16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun readUInt32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)

    private fun readUInt64(bytes: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0 until 8) {
            value = (value shl 8) or (bytes[offset + i].toLong() and 0xFF)
        }
        return value
    }

    private const val BOX_HEADER_SIZE = 8
}
