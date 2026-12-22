package com.github.mytv.bv.harness.provider

internal data class SseEvent(
    val event: String = "message",
    val data: String = "",
)

private class TextLineSplitter(
    private val onLine: (String) -> Unit,
) {
    private val line = StringBuilder()
    private var skipLf = false
    private var atStart = true

    fun accept(chunk: String) {
        for (character in chunk) {
            if (atStart) {
                atStart = false
                if (character == '\uFEFF') continue
            }
            if (skipLf) {
                skipLf = false
                if (character == '\n') continue
            }
            when (character) {
                '\r' -> {
                    onLine(line.toString())
                    line.setLength(0)
                    skipLf = true
                }
                '\n' -> {
                    onLine(line.toString())
                    line.setLength(0)
                }
                else -> line.append(character)
            }
        }
    }

    fun end() {
        if (line.isNotEmpty()) {
            onLine(line.toString())
            line.setLength(0)
        }
        skipLf = false
    }
}

internal class SseDecoder {
    private val dataLines = mutableListOf<String>()
    private var eventName = ""
    private val lines = TextLineSplitter(::acceptLine)

    fun accept(chunk: String): List<SseEvent> {
        val events = mutableListOf<SseEvent>()
        pendingEvents = events
        lines.accept(chunk)
        pendingEvents = null
        return events
    }

    fun end(): List<SseEvent> {
        val events = mutableListOf<SseEvent>()
        pendingEvents = events
        lines.end()
        dispatch()
        pendingEvents = null
        return events
    }

    private var pendingEvents: MutableList<SseEvent>? = null

    private fun acceptLine(line: String) {
        if (line.isEmpty()) {
            dispatch()
            return
        }
        if (line.startsWith(':')) return

        val colon = line.indexOf(':')
        val field = if (colon >= 0) line.substring(0, colon) else line
        var value = if (colon >= 0) line.substring(colon + 1) else ""
        if (value.startsWith(' ')) value = value.substring(1)
        when (field) {
            "data" -> dataLines += value
            "event" -> eventName = value
        }
    }

    private fun dispatch() {
        if (dataLines.isNotEmpty()) {
            pendingEvents?.plusAssign(
                SseEvent(
                    event = eventName.ifEmpty { "message" },
                    data = dataLines.joinToString("\n"),
                )
            )
        }
        dataLines.clear()
        eventName = ""
    }
}

internal class NdjsonDecoder {
    private val decoded = mutableListOf<String>()
    private val lines = TextLineSplitter { line ->
        if (line.isNotBlank()) decoded += line
    }

    fun accept(chunk: String): List<String> {
        decoded.clear()
        lines.accept(chunk)
        return decoded.toList()
    }

    fun end(): List<String> {
        decoded.clear()
        lines.end()
        return decoded.toList()
    }
}
