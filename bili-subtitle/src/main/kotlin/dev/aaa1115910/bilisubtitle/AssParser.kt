package dev.aaa1115910.bilisubtitle

import dev.aaa1115910.bilisubtitle.SubtitleParser.removeBom
import dev.aaa1115910.bilisubtitle.entity.SubtitleItem
import dev.aaa1115910.bilisubtitle.entity.SubtitleItemStyle
import dev.aaa1115910.bilisubtitle.entity.Timestamp

/**
 * ASS / SSA 字幕。支持样式表里的字号、颜色、粗斜体、描边、对齐和边距，
 * 以及行内的 `\an` `\pos` `\move`（取起点）`\fs` `\c` `\1c` `\b` `\i` `\u`；
 * 其余特效标签忽略，矢量绘图（`\p1`）整条跳过。
 */
internal object AssParser {
    private data class Style(
        val fontSize: Float = 0f,
        val primary: Int = -1,
        val outlineColor: Int = 0xFF000000.toInt(),
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val outline: Float = 0f,
        val alignment: Int = 2,
        val marginL: Float = 0f,
        val marginR: Float = 0f,
        val marginV: Float = 0f,
    )

    private val OverrideRegex = Regex("""\{([^}]*)\}""")
    private val DrawingRegex = Regex("""\\p[1-9]""")
    private val PosRegex = Regex("""\\(?:pos|move)\(\s*(-?[\d.]+)\s*,\s*(-?[\d.]+)""")
    private val AnRegex = Regex("""\\an([1-9])""")
    private val LegacyAlignRegex = Regex("""\\a(\d{1,2})(?!\d)""")
    private val FontSizeRegex = Regex("""\\fs(\d+(?:\.\d+)?)""")
    private val ColorRegex = Regex("""\\1?c(&H[0-9A-Fa-f]+&?)""")
    private val BoldRegex = Regex("""\\b(\d+)""")
    private val ItalicRegex = Regex("""\\i([01])""")
    private val UnderlineRegex = Regex("""\\u([01])""")

    fun parse(text: String): List<SubtitleItem> {
        var section = ""
        var resX = 384f
        var resY = 288f
        var styleFormat = emptyList<String>()
        var eventFormat = emptyList<String>()
        val styles = HashMap<String, Style>()
        val events = ArrayList<String>()
        text.removeBom().lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith(";")) return@forEach
            if (line.startsWith("[")) {
                section = line.lowercase()
                return@forEach
            }
            val colon = line.indexOf(':')
            if (colon <= 0) return@forEach
            val key = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            when {
                key == "playresx" -> value.toFloatOrNull()?.takeIf { it > 0f }?.let { resX = it }
                key == "playresy" -> value.toFloatOrNull()?.takeIf { it > 0f }?.let { resY = it }
                section.contains("styles") && key == "format" -> styleFormat = value.columns()
                section.contains("styles") && key == "style" -> parseStyle(value, styleFormat, legacy = "+" !in section)
                    ?.let { (name, style) -> styles[name] = style }

                section == "[events]" && key == "format" -> eventFormat = value.columns()
                section == "[events]" && key == "dialogue" -> events += value
            }
        }
        if (eventFormat.isEmpty()) {
            eventFormat = listOf("layer", "start", "end", "style", "name", "marginl", "marginr", "marginv", "effect", "text")
        }
        return events.mapNotNull { parseEvent(it, eventFormat, styles, resX, resY) }
            .sortedBy { it.from.totalMills }
    }

    private fun String.columns() = split(',').map { it.trim().lowercase() }

    private fun parseStyle(value: String, format: List<String>, legacy: Boolean): Pair<String, Style>? {
        val fields = value.split(',')
        fun field(name: String) = fields.getOrNull(format.indexOf(name))?.trim()
        val name = field("name") ?: return null
        val alignment = field("alignment")?.toIntOrNull() ?: 2
        return name.removePrefix("*") to Style(
            fontSize = field("fontsize")?.toFloatOrNull() ?: 0f,
            primary = field("primarycolour")?.let(::parseColor) ?: -1,
            outlineColor = (field("outlinecolour") ?: field("tertiarycolour"))?.let(::parseColor) ?: 0xFF000000.toInt(),
            bold = field("bold")?.toIntOrNull()?.let { it != 0 } ?: false,
            italic = field("italic")?.toIntOrNull()?.let { it != 0 } ?: false,
            underline = field("underline")?.toIntOrNull()?.let { it != 0 } ?: false,
            outline = field("outline")?.toFloatOrNull() ?: 0f,
            alignment = if (legacy) legacyAlignment(alignment) else alignment.coerceIn(1, 9),
            marginL = field("marginl")?.toFloatOrNull() ?: 0f,
            marginR = field("marginr")?.toFloatOrNull() ?: 0f,
            marginV = field("marginv")?.toFloatOrNull() ?: 0f,
        )
    }

    private fun parseEvent(
        value: String,
        format: List<String>,
        styles: Map<String, Style>,
        resX: Float,
        resY: Float,
    ): SubtitleItem? {
        // 正文是最后一列，里面可以有逗号
        val fields = value.split(',', limit = format.size)
        fun field(name: String) = fields.getOrNull(format.indexOf(name))?.trim()
        val from = field("start")?.let(SubtitleParser::parseTime) ?: return null
        val to = field("end")?.let(SubtitleParser::parseTime) ?: return null
        val raw = field("text") ?: return null
        if (to <= from) return null
        val tags = OverrideRegex.findAll(raw).joinToString("") { it.groupValues[1] }
        if (DrawingRegex.containsMatchIn(tags)) return null
        val content = raw.replace(OverrideRegex, "")
            .replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ").trim()
        if (content.isEmpty()) return null

        val base = styles[field("style")?.removePrefix("*")] ?: styles["Default"] ?: Style()
        fun margin(name: String, fallback: Float) =
            field(name)?.toFloatOrNull()?.takeIf { it > 0f } ?: fallback
        val pos = PosRegex.find(tags)
        val fontSize = FontSizeRegex.find(tags)?.groupValues?.get(1)?.toFloatOrNull() ?: base.fontSize
        return SubtitleItem(
            from = Timestamp.fromMillis(from),
            to = Timestamp.fromMillis(to),
            content = content,
            style = SubtitleItemStyle(
                fontSize = fontSize.takeIf { it > 0f }?.div(resY),
                color = ColorRegex.find(tags)?.groupValues?.get(1)?.let(::parseColor) ?: base.primary,
                outlineColor = base.outlineColor,
                outlineWidth = base.outline / resY,
                bold = BoldRegex.find(tags)?.groupValues?.get(1)?.toIntOrNull()?.let { it != 0 } ?: base.bold,
                italic = ItalicRegex.find(tags)?.groupValues?.get(1)?.let { it == "1" } ?: base.italic,
                underline = UnderlineRegex.find(tags)?.groupValues?.get(1)?.let { it == "1" } ?: base.underline,
                alignment = AnRegex.find(tags)?.groupValues?.get(1)?.toIntOrNull()
                    ?: LegacyAlignRegex.find(tags)?.groupValues?.get(1)?.toIntOrNull()?.let(::legacyAlignment)
                    ?: base.alignment,
                marginLeft = margin("marginl", base.marginL) / resX,
                marginRight = margin("marginr", base.marginR) / resX,
                marginVertical = margin("marginv", base.marginV) / resY,
                posX = pos?.groupValues?.get(1)?.toFloatOrNull()?.div(resX),
                posY = pos?.groupValues?.get(2)?.toFloatOrNull()?.div(resY),
            ),
        )
    }

    /** SSA 的对齐：1/2/3 下、5/6/7 上、9/10/11 中，换成小键盘位置 */
    private fun legacyAlignment(value: Int): Int = when (value) {
        in 1..3 -> value
        in 5..7 -> value + 2
        in 9..11 -> value - 5
        else -> 2
    }

    /** `&HAABBGGRR`，AA 是透明度（00 不透明）；SSA 里也可能是十进制 */
    private fun parseColor(text: String): Int? {
        val clean = text.trim().removeSuffix("&")
        val value = if (clean.startsWith("&H", ignoreCase = true)) {
            clean.substring(2).toLongOrNull(16)
        } else {
            clean.toLongOrNull()
        } ?: return null
        val alpha = 0xFF - ((value shr 24) and 0xFF).toInt()
        val blue = ((value shr 16) and 0xFF).toInt()
        val green = ((value shr 8) and 0xFF).toInt()
        val red = (value and 0xFF).toInt()
        return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
    }
}
