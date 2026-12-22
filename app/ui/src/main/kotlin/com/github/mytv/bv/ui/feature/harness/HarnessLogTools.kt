package com.github.mytv.bv.ui.feature.harness

import com.github.mytv.bv.harness.HarnessException
import com.github.mytv.bv.harness.HarnessRedactor
import com.github.mytv.bv.harness.HarnessToolResult
import com.github.mytv.bv.util.LogCatcherUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

internal class HarnessLogTools {
    private val linePattern = Regex("""^\S+\s+\S+\s+\d+\s+\d+\s+([VDIWEA])\s+([^:]+):.*$""")

    suspend fun execute(name: String, args: JsonObject): HarnessToolResult = withContext(Dispatchers.IO) {
        when (name) {
            "logs.app.query" -> queryFiles(args)
            "logs.logcat.capture" -> capture(args)
            else -> HarnessToolResult("未知日志工具 $name", true)
        }
    }

    private fun queryFiles(args: JsonObject): HarnessToolResult {
        LogCatcherUtil.updateLogFiles()
        val files = (LogCatcherUtil.manualFiles + LogCatcherUtil.crashFiles).sortedByDescending { it.lastModified() }
        if (files.isEmpty()) return HarnessToolResult(buildJsonObject {
            put("files", 0); put("lines", buildJsonArray {})
            put("message", "还没有手动保存或崩溃日志；可用 logs.logcat.capture 读取当前 logcat")
        }.toString())
        val requested = args["file"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val file = if (requested.isBlank()) files.first() else files.firstOrNull {
            it.name == requested && File(requested).name == requested
        } ?: throw HarnessException("日志文件不在允许列表中", "invalid_log_file")
        val keyword = args["keyword"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val level = args["level"]?.jsonPrimitive?.contentOrNull.orEmpty().uppercase()
        val cursor = args["cursor"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0
        val limit = args["limit"]?.jsonPrimitive?.intOrNull?.coerceIn(1, 200) ?: 100
        val matched = file.bufferedReader().useLines { lines ->
            lines.filter { line -> matches(line, keyword, level, "") }.take(cursor + limit + 1).toList()
        }
        val page = matched.drop(cursor).take(limit)
        return linesResult(page, matched.size > cursor + limit, cursor + page.size) {
            put("file", file.name)
            put("availableFiles", buildJsonArray { files.take(10).forEach { add(kotlinx.serialization.json.JsonPrimitive(it.name)) } })
            put("nextCursor", if (matched.size > cursor + limit) cursor + page.size else null)
        }
    }

    private fun capture(args: JsonObject): HarnessToolResult {
        val tail = args["tail"]?.jsonPrimitive?.intOrNull?.coerceIn(1, 2000) ?: 500
        val limit = args["limit"]?.jsonPrimitive?.intOrNull?.coerceIn(1, 300) ?: 150
        val keyword = args["keyword"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val level = args["level"]?.jsonPrimitive?.contentOrNull.orEmpty().uppercase()
        val tag = args["tag"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val pidOnly = args["pidOnly"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: true
        val captured = ArrayDeque<String>()
        LogCatcherUtil.readLogcatLines(tail = tail, pidOnly = pidOnly) { line ->
            if (matches(line, keyword, level, tag)) {
                captured.addLast(line)
                while (captured.size > limit + 1) captured.removeFirst()
            }
        }
        val truncated = captured.size > limit
        val page = captured.toList().takeLast(limit)
        return linesResult(page, truncated, page.size) {
            put("source", if (pidOnly) "当前应用进程 logcat" else "当前应用可见 logcat")
            put("persisted", false)
            put("nextCursor", JsonNull)
        }
    }

    private fun matches(line: String, keyword: String, level: String, tag: String): Boolean {
        val match = linePattern.matchEntire(line)
        if (level.isNotEmpty() && match?.groupValues?.get(1)?.equals(level, true) != true) return false
        if (tag.isNotEmpty() && match?.groupValues?.get(2)?.trim()?.contains(tag, true) != true) return false
        return keyword.isEmpty() || line.contains(keyword, true)
    }

    private fun linesResult(
        lines: List<String>,
        sourceTruncated: Boolean,
        next: Int,
        extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): HarnessToolResult {
        val cleaned = HarnessRedactor.clean(lines.joinToString("\n") { it.take(2_000) }, 24_000)
        return HarnessToolResult(buildJsonObject {
            extra()
            put("lines", buildJsonArray { cleaned.text.lines().forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            put("returned", lines.size)
            put("truncated", sourceTruncated || cleaned.truncated)
            put("redacted", cleaned.redacted)
            put("contentText", cleaned.text)
            put("nextOffset", next)
        }.toString())
    }
}
