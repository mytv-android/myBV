package com.github.mytv.bv.ui.feature.harness

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HarnessMarkdownParserTest {
    @Test
    fun `headings bold inline code and links lose source markers`() {
        val blocks = HarnessMarkdownParser.blocks("### 诊断\n**缓冲** 与 `HTTP 503`，见 [日志](https://example.com/log)")
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        val inline = (blocks[1] as MarkdownBlock.Paragraph).inline
        assertEquals("缓冲 与 HTTP 503，见 日志", inline.text)
        assertFalse(inline.text.contains("**"))
        assertFalse(inline.text.contains('`'))
        assertTrue(inline.spans.any { it.style == MarkdownStyle.Bold })
        assertTrue(inline.spans.any { it.style == MarkdownStyle.Code })
        assertEquals("https://example.com/log", inline.spans.first { it.style == MarkdownStyle.Link }.url)
    }

    @Test
    fun `unterminated streaming markers are styled not exposed`() {
        val bold = HarnessMarkdownParser.inline("已经 **确认")
        assertEquals("已经 确认", bold.text)
        assertTrue(bold.spans.any { it.style == MarkdownStyle.Bold })
        val code = HarnessMarkdownParser.inline("错误 `SocketTimeout")
        assertEquals("错误 SocketTimeout", code.text)
        val fence = HarnessMarkdownParser.blocks("```kotlin\nval ready = true")
        val block = fence.single() as MarkdownBlock.Code
        assertFalse(block.closed)
        assertEquals("val ready = true", block.code)
    }

    @Test
    fun `gfm lists and tables are structured`() {
        val blocks = HarnessMarkdownParser.blocks("- 一项\n- 二项\n\n| 日期 | 数量 |\n| --- | ---: |\n| 今天 | 3 |")
        assertTrue(blocks[0] is MarkdownBlock.Bullets)
        val table = blocks[1] as MarkdownBlock.Table
        assertEquals(listOf("日期", "数量"), table.headers.map { it.text })
        assertEquals("3", table.rows.single()[1].text)
    }

    @Test
    fun `identifiers with underscores keep their underscores`() {
        val identifier = HarnessMarkdownParser.inline("修改 myharness_config 与 auto_picture_in_picture")
        assertEquals("修改 myharness_config 与 auto_picture_in_picture", identifier.text)
        assertTrue(identifier.spans.isEmpty())

        val italic = HarnessMarkdownParser.inline("见 _重点_ 说明")
        assertEquals("见 重点 说明", italic.text)
        assertTrue(italic.spans.single().style == MarkdownStyle.Italic)
    }

    @Test
    fun `javascript links are plain text`() {
        val inline = HarnessMarkdownParser.inline("[不要执行](javascript:alert(1))")
        assertFalse(inline.spans.any { it.style == MarkdownStyle.Link })
    }
}
