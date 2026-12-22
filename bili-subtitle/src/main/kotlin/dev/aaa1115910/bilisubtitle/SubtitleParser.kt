package dev.aaa1115910.bilisubtitle

import dev.aaa1115910.bilisubtitle.entity.BiliSubtitle
import dev.aaa1115910.bilisubtitle.entity.SubtitleItem
import dev.aaa1115910.bilisubtitle.entity.Timestamp
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

object SubtitleParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /** `00:01:02,345`、`00:01:02.345`、`01:02.345`、`0:01:02.34` */
    private val TimeRegex = Regex("""(?:(\d+):)?(\d{1,2}):(\d{1,2})(?:[.,](\d{1,3}))?""")
    private val TimeLineRegex = Regex("""^\s*([\d:.,]+)\s*-->\s*([\d:.,]+)""")
    private val TagRegex = Regex("""</?[a-zA-Z][^>]*>|<\d[\d:.]*>|\{\\[^}]*\}""")

    fun fromBccString(bcc: String): List<SubtitleItem> {
        val parsed = runCatching { json.decodeFromString<BiliSubtitle>(bcc.removeBom()) }.getOrNull()
        return parsed?.body.orEmpty().map { item ->
            SubtitleItem(
                from = Timestamp.fromBccString(item.from),
                to = Timestamp.fromBccString(item.to),
                content = item.content,
            )
        }
    }

    /** 按空行分段，允许多行内容、缺序号、BOM 和 `.` 分隔的毫秒；坏掉的段落跳过。 */
    fun fromSrtString(srt: String): List<SubtitleItem> = parseCueBlocks(srt)

    fun fromVttString(vtt: String): List<SubtitleItem> = parseCueBlocks(vtt)

    /** SRT 和 VTT 的正文结构相同：找到时间行，后面直到空行都是内容。 */
    private fun parseCueBlocks(text: String): List<SubtitleItem> {
        val result = ArrayList<SubtitleItem>()
        val lines = text.removeBom().lines()
        var i = 0
        while (i < lines.size) {
            val match = TimeLineRegex.find(lines[i])
            i++
            if (match == null) continue
            val from = parseTime(match.groupValues[1])
            val to = parseTime(match.groupValues[2])
            val content = StringBuilder()
            while (i < lines.size && lines[i].isNotBlank()) {
                // 上一段漏了空行：序号后面紧跟时间行时，这一段到此为止
                if (TimeLineRegex.containsMatchIn(lines[i])) break
                val next = lines.getOrNull(i + 1)
                if (lines[i].trim().toIntOrNull() != null && next != null && TimeLineRegex.containsMatchIn(next)) break
                if (content.isNotEmpty()) content.append('\n')
                content.append(lines[i])
                i++
            }
            if (from == null || to == null || to < from) continue
            val plain = content.toString().replace(TagRegex, "").decodeEntities().trim()
            if (plain.isEmpty()) continue
            result += SubtitleItem(Timestamp.fromMillis(from), Timestamp.fromMillis(to), plain)
        }
        return result
    }

    /** 毫秒；格式不对返回 null */
    internal fun parseTime(text: String): Long? {
        val match = TimeRegex.matchEntire(text.trim()) ?: return null
        val (h, m, s, f) = match.destructured
        // `.34` 是 340 毫秒
        val fraction = if (f.isEmpty()) 0L else f.padEnd(3, '0').toLong()
        return (h.toLongOrNull() ?: 0L) * 3_600_000L + m.toLong() * 60_000L + s.toLong() * 1_000L + fraction
    }

    internal fun String.removeBom(): String = removePrefix("\uFEFF")

    private fun String.decodeEntities(): String =
        if ('&' !in this) this
        else replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
            .replace("&lrm;", "").replace("&rlm;", "").replace("&amp;", "&")
}
