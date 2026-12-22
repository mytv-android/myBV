package dev.aaa1115910.bilisubtitle

import dev.aaa1115910.bilisubtitle.SubtitleParser.removeBom
import dev.aaa1115910.bilisubtitle.entity.SubtitleItem
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

enum class SubtitleFormat(val label: String, val extension: String) {
    Srt("SRT", "srt"),
    Ass("ASS", "ass"),
    Vtt("VTT", "vtt"),
    Bcc("BCC", "bcc"),
}

/** 打开本地字幕失败，[message] 可以直接给用户看 */
class SubtitleFileException(override val message: String) : Exception(message)

/** 本地字幕文件：按内容识别格式，不看扩展名。 */
class SubtitleFile(val format: SubtitleFormat, val items: List<SubtitleItem>) {
    companion object {
        const val MAX_BYTES = 8 * 1024 * 1024
        const val MAX_ITEMS = 50_000

        fun parse(bytes: ByteArray): SubtitleFile {
            if (bytes.size > MAX_BYTES) throw SubtitleFileException("文件超过 8 MB，打不开")
            val text = decode(bytes).removeBom()
            val format = detect(text) ?: throw SubtitleFileException("认不出这个文件，只支持 SRT、ASS、VTT、BCC")
            val items = runCatching {
                when (format) {
                    SubtitleFormat.Bcc -> SubtitleParser.fromBccString(text)
                    SubtitleFormat.Srt -> SubtitleParser.fromSrtString(text)
                    SubtitleFormat.Vtt -> SubtitleParser.fromVttString(text)
                    SubtitleFormat.Ass -> AssParser.parse(text)
                }
            }.getOrDefault(emptyList())
            if (items.isEmpty()) throw SubtitleFileException("文件里没有能显示的字幕")
            if (items.size > MAX_ITEMS) throw SubtitleFileException("字幕超过 $MAX_ITEMS 条，打不开")
            return SubtitleFile(format, items.sortedBy { it.from.totalMills })
        }

        internal fun detect(text: String): SubtitleFormat? {
            val head = text.trimStart()
            return when {
                head.startsWith("{") -> SubtitleFormat.Bcc
                head.startsWith("WEBVTT") -> SubtitleFormat.Vtt
                head.startsWith("[Script Info]", ignoreCase = true) ||
                    text.contains("[Events]", ignoreCase = true) -> SubtitleFormat.Ass

                text.contains("-->") -> SubtitleFormat.Srt
                else -> null
            }
        }

        /** 先看 BOM，再试 UTF-8，不是就按 GB18030 读（常见的中文字幕编码） */
        private fun decode(bytes: ByteArray): String {
            fun starts(vararg head: Int) =
                bytes.size >= head.size && head.indices.all { bytes[it].toInt() and 0xFF == head[it] }
            return when {
                starts(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
                starts(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
                else -> runCatching {
                    Charsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes)).toString()
                }.getOrElse { String(bytes, Charset.forName("GB18030")) }
            }
        }
    }
}
