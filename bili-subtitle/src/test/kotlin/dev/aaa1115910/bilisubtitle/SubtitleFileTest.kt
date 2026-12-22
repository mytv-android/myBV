package dev.aaa1115910.bilisubtitle

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SubtitleFileTest {
    private fun parse(text: String) = SubtitleFile.parse(text.toByteArray())

    @Test
    fun `srt keeps multi line content and skips broken cues`() {
        val file = parse(
            "\uFEFF1\r\n00:00:01,500 --> 00:00:03,000\r\n<i>第一行</i>\r\n第二行\r\n\r\n" +
                "2\r\nbroken\r\n\r\n3\r\n00:00:04.000 --> 00:00:05.000\r\n第三条\r\n"
        )
        assertEquals(SubtitleFormat.Srt, file.format)
        assertEquals(listOf("第一行\n第二行", "第三条"), file.items.map { it.content })
        assertEquals(1_500L, file.items.first().from.totalMills)
    }

    @Test
    fun `vtt with short timestamps and cue settings`() {
        val file = parse("WEBVTT\n\nNOTE x\n\nintro\n00:01.000 --> 01:02.340 align:start\nHi &amp; <c.a>bye</c>\n")
        assertEquals(SubtitleFormat.Vtt, file.format)
        assertEquals("Hi & bye", file.items.single().content)
        assertEquals(62_340L, file.items.single().to.totalMills)
    }

    @Test
    fun `ass style and inline tags`() {
        val file = parse(
            """
            [Script Info]
            PlayResX: 1920
            PlayResY: 1080
            [V4+ Styles]
            Format: Name, Fontsize, PrimaryColour, OutlineColour, Bold, Outline, Alignment, MarginL, MarginR, MarginV
            Style: Default,54,&H0000FFFF,&H00000000,-1,2,2,10,10,54
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.00,0:00:02.50,Default,,0,0,0,,{\an8}上面,\N第二行
            Dialogue: 0,0:00:01.00,0:00:02.50,Default,,0,0,0,,{\p1}m 0 0 l 1 1
            """.trimIndent()
        )
        val item = file.items.single()
        assertEquals("上面,\n第二行", item.content)
        assertEquals(2_500L, item.to.totalMills)
        assertEquals(8, item.style?.alignment)
        assertEquals(0xFFFFFF00.toInt(), item.style?.color)
        assertEquals(0.05f, item.style?.fontSize)
        assertNull(item.style?.posX)
    }

    @Test
    fun `srt round trip`() {
        val source = parse("1\n00:00:01,005 --> 00:00:02,050\n甲\n乙\n").items
        assertEquals(source, parse(SubtitleEncoder.encodeToSrt(source)).items)
    }

    @Test
    fun `unknown file is rejected`() {
        assertFailsWith<SubtitleFileException> { parse("hello") }
    }
}
