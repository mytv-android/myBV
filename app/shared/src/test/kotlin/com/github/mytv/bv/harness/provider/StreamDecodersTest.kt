package com.github.mytv.bv.harness.provider

import kotlin.test.Test
import kotlin.test.assertEquals

class StreamDecodersTest {
    @Test
    fun sseSupportsCrlfMultiLineDataCommentsAndEverySplitPoint() {
        val wire = ": heartbeat\r\n\r\n" +
            "event: message\r\n" +
            "data: {\"first\":1,\r\n" +
            "data:  \"second\":2}\r\n" +
            "id: ignored\r\n\r\n" +
            ": another heartbeat\n\n" +
            "data: [DONE]"
        val expected = listOf(
            SseEvent(event = "message", data = "{\"first\":1,\n \"second\":2}"),
            SseEvent(data = "[DONE]"),
        )

        assertEquals(expected, decodeSse(wire, listOf(wire)))
        for (split in 0..wire.length) {
            val chunks = listOf(wire.substring(0, split), wire.substring(split))
            assertEquals(expected, decodeSse(wire, chunks), "split at $split")
        }
        assertEquals(expected, decodeSse(wire, wire.map(Char::toString)))
    }

    @Test
    fun sseRemovesOnlyOneLeadingSpaceAndHandlesEmptyDataLines() {
        val wire = "data:  leading\n\n" +
            "data:\n\n" +
            "event: custom\n" +
            "data: value\n\n"
        assertEquals(
            listOf(
                SseEvent(data = " leading"),
                SseEvent(data = ""),
                SseEvent(event = "custom", data = "value"),
            ),
            decodeSse(wire, listOf(wire)),
        )
    }

    @Test
    fun ndjsonIsIndependentAndSupportsFragmentedCrlf() {
        val wire = "{\"n\":1}\r\n\r\n {\"n\":2}\n{\"n\":3}"
        val expected = listOf("{\"n\":1}", " {\"n\":2}", "{\"n\":3}")
        for (split in 0..wire.length) {
            val decoder = NdjsonDecoder()
            val actual = decoder.accept(wire.substring(0, split)) +
                decoder.accept(wire.substring(split)) + decoder.end()
            assertEquals(expected, actual, "split at $split")
        }
    }

    private fun decodeSse(wire: String, chunks: List<String>): List<SseEvent> {
        val decoder = SseDecoder()
        return chunks.flatMap(decoder::accept) + decoder.end()
    }
}
