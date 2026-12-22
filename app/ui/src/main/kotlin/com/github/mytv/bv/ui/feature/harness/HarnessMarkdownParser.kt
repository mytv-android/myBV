package com.github.mytv.bv.ui.feature.harness

internal sealed interface MarkdownBlock {
    data class Paragraph(val inline: MarkdownInline) : MarkdownBlock
    data class Heading(val level: Int, val inline: MarkdownInline) : MarkdownBlock
    data class Code(val language: String, val code: String, val closed: Boolean) : MarkdownBlock
    data class Bullets(val items: List<MarkdownInline>) : MarkdownBlock
    data class Ordered(val items: List<MarkdownInline>) : MarkdownBlock
    data class Quote(val blocks: List<MarkdownBlock>) : MarkdownBlock
    data class Table(val headers: List<MarkdownInline>, val rows: List<List<MarkdownInline>>) : MarkdownBlock
    data object Divider : MarkdownBlock
}

internal data class MarkdownInline(val text: String, val spans: List<MarkdownSpan> = emptyList())
internal data class MarkdownSpan(val start: Int, val end: Int, val style: MarkdownStyle, val url: String = "")
internal enum class MarkdownStyle { Bold, Italic, Code, Strikethrough, Link }

/** 面向流式文本的 GFM 子集：未闭合标记消费到当前末尾，不把 **、`、``` 当正文闪出来。 */
internal object HarnessMarkdownParser {
    private val heading = Regex("^(#{1,6})\\s+(.*)$")
    private val bullet = Regex("^\\s*[-*+]\\s+(.*)$")
    private val ordered = Regex("^\\s*\\d+[.)]\\s+(.*)$")
    private val fence = Regex("^\\s*(`{3,}|~{3,})\\s*([^ ]*)\\s*$")
    private val divider = Regex("^\\s{0,3}([-*_])(?:\\s*\\1){2,}\\s*$")

    fun blocks(source: String): List<MarkdownBlock> {
        val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val result = mutableListOf<MarkdownBlock>()
        val paragraph = mutableListOf<String>()
        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                result += MarkdownBlock.Paragraph(inline(paragraph.joinToString("\n")))
                paragraph.clear()
            }
        }
        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            val openFence = fence.matchEntire(line)
            if (openFence != null) {
                flushParagraph()
                val marker = openFence.groupValues[1]
                val code = mutableListOf<String>()
                var closed = false
                index++
                while (index < lines.size) {
                    val close = fence.matchEntire(lines[index])
                    if (close != null && close.groupValues[1].first() == marker.first() &&
                        close.groupValues[1].length >= marker.length && close.groupValues[2].isEmpty()
                    ) {
                        closed = true
                        break
                    }
                    code += lines[index]
                    index++
                }
                result += MarkdownBlock.Code(openFence.groupValues[2], code.joinToString("\n"), closed)
                index++
                continue
            }
            if (line.isBlank()) {
                flushParagraph(); index++; continue
            }
            val headingMatch = heading.matchEntire(line)
            if (headingMatch != null) {
                flushParagraph()
                result += MarkdownBlock.Heading(headingMatch.groupValues[1].length, inline(headingMatch.groupValues[2]))
                index++
                continue
            }
            if (divider.matches(line)) {
                flushParagraph(); result += MarkdownBlock.Divider; index++; continue
            }
            val bulletMatch = bullet.matchEntire(line)
            if (bulletMatch != null) {
                flushParagraph()
                val items = mutableListOf<MarkdownInline>()
                while (index < lines.size) {
                    val item = bullet.matchEntire(lines[index]) ?: break
                    items += inline(item.groupValues[1]); index++
                }
                result += MarkdownBlock.Bullets(items); continue
            }
            val orderedMatch = ordered.matchEntire(line)
            if (orderedMatch != null) {
                flushParagraph()
                val items = mutableListOf<MarkdownInline>()
                while (index < lines.size) {
                    val item = ordered.matchEntire(lines[index]) ?: break
                    items += inline(item.groupValues[1]); index++
                }
                result += MarkdownBlock.Ordered(items); continue
            }
            if (line.trimStart().startsWith(">")) {
                flushParagraph()
                val quoted = mutableListOf<String>()
                while (index < lines.size && lines[index].trimStart().startsWith(">")) {
                    quoted += lines[index].trimStart().removePrefix(">").removePrefix(" "); index++
                }
                result += MarkdownBlock.Quote(blocks(quoted.joinToString("\n"))); continue
            }
            if (line.contains('|') && index + 1 < lines.size && isTableDivider(lines[index + 1])) {
                flushParagraph()
                val headers = cells(line).map(::inline)
                val rows = mutableListOf<List<MarkdownInline>>()
                index += 2
                while (index < lines.size && lines[index].contains('|') && lines[index].isNotBlank()) {
                    rows += cells(lines[index]).map(::inline); index++
                }
                result += MarkdownBlock.Table(headers, rows); continue
            }
            if (line.startsWith("    ") || line.startsWith("\t")) {
                flushParagraph()
                val code = mutableListOf<String>()
                while (index < lines.size && (lines[index].startsWith("    ") || lines[index].startsWith("\t"))) {
                    code += lines[index].removePrefix("    ").removePrefix("\t"); index++
                }
                result += MarkdownBlock.Code("", code.joinToString("\n"), true); continue
            }
            paragraph += line
            index++
        }
        flushParagraph()
        return result
    }

    fun inline(source: String): MarkdownInline {
        val output = StringBuilder(source.length)
        val spans = mutableListOf<MarkdownSpan>()
        fun styled(start: Int, content: String, style: MarkdownStyle, url: String = "") {
            val from = output.length
            output.append(content)
            if (output.length > from) spans += MarkdownSpan(from, output.length, style, url)
            if (output.length == from) output.append(source.substring(start, start))
        }
        var index = 0
        while (index < source.length) {
            val char = source[index]
            if (char == '\\' && index + 1 < source.length && source[index + 1] in "\\`*_{}[]()#+-.!|~>") {
                output.append(source[index + 1]); index += 2; continue
            }
            if (char == '`') {
                val count = source.drop(index).takeWhile { it == '`' }.length
                val marker = "`".repeat(count)
                val end = source.indexOf(marker, index + count)
                val contentEnd = if (end >= 0) end else source.length
                styled(index, source.substring(index + count, contentEnd).replace('\n', ' '), MarkdownStyle.Code)
                index = if (end >= 0) end + count else source.length
                continue
            }
            val marker = when {
                source.startsWith("**", index) || source.startsWith("__", index) -> source.substring(index, index + 2)
                source.startsWith("~~", index) -> "~~"
                char == '*' || char == '_' -> char.toString()
                else -> ""
            }
            if (marker.isNotEmpty()) {
                val underscore = marker[0] == '_'
                val prev = source.getOrNull(index - 1)
                val next = source.getOrNull(index + marker.length)
                // 下划线强调只在词边界成立，避免把 myharness_config 这类标识符吃掉
                val validOpen = !underscore ||
                    (prev?.isLetterOrDigit() != true && prev != '_' && next != null && !next.isWhitespace())
                var end = source.indexOf(marker, index + marker.length)
                if (underscore) {
                    var candidate = end
                    while (candidate >= 0 && source.getOrNull(candidate + marker.length)?.isLetterOrDigit() == true) {
                        candidate = source.indexOf(marker, candidate + marker.length)
                    }
                    if (!validOpen || (end >= 0 && candidate < 0)) {
                        output.append(char)
                        index++
                        continue
                    }
                    end = candidate
                }
                val contentEnd = if (end >= 0) end else source.length
                val content = source.substring(index + marker.length, contentEnd)
                val style = when (marker) {
                    "**", "__" -> MarkdownStyle.Bold
                    "~~" -> MarkdownStyle.Strikethrough
                    else -> MarkdownStyle.Italic
                }
                val nested = inline(content)
                val from = output.length
                output.append(nested.text)
                spans += nested.spans.map { it.copy(start = it.start + from, end = it.end + from) }
                if (nested.text.isNotEmpty()) spans += MarkdownSpan(from, output.length, style)
                index = if (end >= 0) end + marker.length else source.length
                continue
            }
            val image = char == '!' && source.getOrNull(index + 1) == '['
            val bracket = if (image) index + 1 else index
            if (source.getOrNull(bracket) == '[') {
                val closeLabel = source.indexOf(']', bracket + 1)
                if (closeLabel >= 0 && source.getOrNull(closeLabel + 1) == '(') {
                    val closeUrl = source.indexOf(')', closeLabel + 2)
                    if (closeUrl >= 0) {
                        val label = source.substring(bracket + 1, closeLabel)
                        val url = source.substring(closeLabel + 2, closeUrl).trim()
                        val safe = url.startsWith("https://", true) || url.startsWith("http://", true)
                        val from = output.length
                        output.append(label.ifBlank { url })
                        if (safe) spans += MarkdownSpan(from, output.length, MarkdownStyle.Link, url)
                        index = closeUrl + 1
                        continue
                    }
                }
            }
            output.append(char)
            index++
        }
        return MarkdownInline(output.toString(), spans)
    }

    private fun cells(line: String): List<String> = line.trim().removePrefix("|").removeSuffix("|")
        .split('|').map { it.trim().replace("\\|", "|") }

    private fun isTableDivider(line: String): Boolean {
        val values = cells(line)
        return values.isNotEmpty() && values.all { Regex("^:?-{3,}:?$").matches(it.replace(" ", "")) }
    }
}
