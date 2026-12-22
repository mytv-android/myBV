package com.github.mytv.bv.harness.provider

import com.github.mytv.bv.harness.HarnessStreamEvent
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private class PendingToolCall(
    val id: String,
    var name: String,
    var initialArguments: String = "",
) {
    val fragments = StringBuilder()
    var hasFragments = false
    var ready = false

    fun arguments(override: String?): String = override
        ?: if (hasFragments) fragments.toString() else initialArguments
}

internal class StreamToolCalls {
    private val calls = linkedMapOf<String, PendingToolCall>()

    fun append(
        key: String,
        id: String,
        name: String,
        delta: String = "",
        initialArguments: String? = null,
    ): List<HarnessStreamEvent> {
        val existing = calls[key]
        val call = existing ?: PendingToolCall(id = id, name = name).also { calls[key] = it }
        if (call.name.isEmpty() && name.isNotEmpty()) call.name = name
        if (initialArguments != null && !call.hasFragments) {
            call.initialArguments = initialArguments
        }
        val events = mutableListOf<HarnessStreamEvent>()
        if (existing == null) events += HarnessStreamEvent.ToolCallStarted(call.id, call.name)
        if (delta.isNotEmpty()) {
            call.hasFragments = true
            call.fragments.append(delta)
            events += HarnessStreamEvent.ToolCallArgumentsDelta(call.id, delta)
        }
        return events
    }

    fun complete(key: String, arguments: String? = null): List<HarnessStreamEvent> {
        val call = calls[key] ?: return emptyList()
        if (call.ready) return emptyList()
        call.ready = true
        val raw = call.arguments(arguments)
        val parsed = try {
            ProviderJson.parseToJsonElement(raw)
        } catch (error: IllegalArgumentException) {
            null
        }
        if (parsed !is JsonObject) {
            return listOf(
                HarnessStreamEvent.Failed(
                    message = "Tool call '${call.name}' arguments must be a valid JSON object",
                    code = "invalid_tool_arguments",
                )
            )
        }
        return listOf(HarnessStreamEvent.ToolCallReady(call.id, call.name, raw))
    }

    fun completeAll(): List<HarnessStreamEvent> {
        val events = mutableListOf<HarnessStreamEvent>()
        for (key in calls.keys) {
            val completed = complete(key)
            events += completed
            if (completed.any { it is HarnessStreamEvent.Failed }) break
        }
        return events
    }
}

internal abstract class ProviderEventParser(
    private val protocolName: String,
) {
    protected val toolCalls = StreamToolCalls()
    protected var finishReason = "stop"
    private var receivedUsefulEvent = false
    var terminal: Boolean = false
        private set

    fun onEvent(event: SseEvent): List<HarnessStreamEvent> = onPayload(event.data, event.event)

    fun onPayload(data: String, eventName: String = "message"): List<HarnessStreamEvent> {
        if (terminal) return emptyList()
        if (data.trim() == "[DONE]") return finish()
        val root = try {
            ProviderJson.parseToJsonElement(data) as? JsonObject
        } catch (error: IllegalArgumentException) {
            null
        } ?: return fail("Invalid $protocolName stream event", "invalid_stream")
        val events = onJson(root, eventName)
        if (events.any {
                it is HarnessStreamEvent.TextDelta || it is HarnessStreamEvent.ReasoningDelta ||
                    it is HarnessStreamEvent.ToolCallStarted || it is HarnessStreamEvent.ToolCallReady ||
                    it is HarnessStreamEvent.Usage
            }
        ) receivedUsefulEvent = true
        if (events.any { it is HarnessStreamEvent.Failed }) terminal = true
        return events
    }

    protected abstract fun onJson(root: JsonObject, eventName: String): List<HarnessStreamEvent>

    open fun finish(): List<HarnessStreamEvent> = complete(finishReason)

    protected fun complete(reason: String): List<HarnessStreamEvent> {
        if (terminal) return emptyList()
        val events = toolCalls.completeAll()
        terminal = true
        return when {
            events.any { it is HarnessStreamEvent.Failed } -> events
            !receivedUsefulEvent && events.isEmpty() -> listOf(
                HarnessStreamEvent.Failed(
                    "上游流没有返回任何可解析的事件，请检查 Base URL、模型名与接口类型；OpenAI 兼容端点通常以 /v1 结尾",
                    "empty_stream",
                )
            )
            else -> events + HarnessStreamEvent.Finished(reason)
        }
    }

    protected fun fail(message: String, code: String = ""): List<HarnessStreamEvent> {
        if (terminal) return emptyList()
        terminal = true
        return listOf(HarnessStreamEvent.Failed(message, code))
    }

    protected fun error(root: JsonObject?): Pair<String, String>? {
        root ?: return null
        val message = root.string("message") ?: root.string("type") ?: "Provider stream failed"
        val code = root.string("code") ?: root.string("type").orEmpty()
        return message to code
    }
}

internal class OpenAiChatStreamParser : ProviderEventParser("OpenAI Chat") {
    override fun onJson(root: JsonObject, eventName: String): List<HarnessStreamEvent> {
        error(root.obj("error"))?.let { (message, code) -> return fail(message, code) }
        val events = mutableListOf<HarnessStreamEvent>()
        root.obj("usage")?.let { usage ->
            events += HarnessStreamEvent.Usage(usage.int("prompt_tokens"), usage.int("completion_tokens"))
        }
        root.array("choices")?.forEachIndexed { choicePosition, choiceElement ->
            val choice = choiceElement as? JsonObject ?: return@forEachIndexed
            val delta = choice.obj("delta") ?: JsonObject(emptyMap())
            val reasoning = delta.string("reasoning_content") ?: delta.string("reasoning")
            if (!reasoning.isNullOrEmpty()) events += HarnessStreamEvent.ReasoningDelta(reasoning)
            val text = openAiTextContent(delta["content"])
            if (!text.isNullOrEmpty()) events += HarnessStreamEvent.TextDelta(text)
            delta.array("tool_calls")?.forEachIndexed { callPosition, callElement ->
                val call = callElement as? JsonObject ?: return@forEachIndexed
                val index = call.int("index") ?: callPosition
                val function = call.obj("function") ?: JsonObject(emptyMap())
                val key = index.toString()
                toolCalls.append(
                    key = key,
                    id = call.string("id")?.takeIf { it.isNotEmpty() } ?: "openai_call_$index",
                    name = function.string("name").orEmpty(),
                    delta = function.string("arguments").orEmpty(),
                ).let(events::addAll)
            }
            choice.string("finish_reason")?.let { finishReason = it }
        }
        return events
    }
}

internal class OpenAiResponsesStreamParser : ProviderEventParser("OpenAI Responses") {
    override fun onJson(root: JsonObject, eventName: String): List<HarnessStreamEvent> {
        val type = root.string("type") ?: eventName
        val events = mutableListOf<HarnessStreamEvent>()
        when (type) {
            "response.output_text.delta" -> {
                root.string("delta")?.takeIf { it.isNotEmpty() }
                    ?.let { events += HarnessStreamEvent.TextDelta(it) }
            }
            "response.reasoning_text.delta",
            "response.reasoning_summary_text.delta",
            "response.reasoning.delta",
            -> {
                root.string("delta")?.takeIf { it.isNotEmpty() }
                    ?.let { events += HarnessStreamEvent.ReasoningDelta(it) }
            }
            "response.output_item.added" -> {
                val item = root.obj("item")
                if (item?.string("type") == "function_call") {
                    val itemId = item.string("id") ?: item.string("call_id").orEmpty()
                    toolCalls.append(
                        key = itemId,
                        id = item.string("call_id") ?: itemId,
                        name = item.string("name").orEmpty(),
                    ).let(events::addAll)
                }
            }
            "response.function_call_arguments.delta" -> {
                val itemId = root.string("item_id") ?: root.string("call_id").orEmpty()
                toolCalls.append(
                    key = itemId,
                    id = root.string("call_id") ?: itemId,
                    name = root.string("name").orEmpty(),
                    delta = root.string("delta").orEmpty(),
                ).let(events::addAll)
            }
            "response.function_call_arguments.done" -> {
                val itemId = root.string("item_id") ?: root.string("call_id").orEmpty()
                toolCalls.append(
                    key = itemId,
                    id = root.string("call_id") ?: itemId,
                    name = root.string("name").orEmpty(),
                ).let(events::addAll)
                events += toolCalls.complete(itemId, root.string("arguments"))
            }
            "response.output_item.done" -> {
                val item = root.obj("item")
                if (item?.string("type") == "function_call") {
                    val itemId = item.string("id") ?: item.string("call_id").orEmpty()
                    toolCalls.append(
                        key = itemId,
                        id = item.string("call_id") ?: itemId,
                        name = item.string("name").orEmpty(),
                    ).let(events::addAll)
                    events += toolCalls.complete(itemId, item.string("arguments"))
                }
            }
            "response.completed" -> {
                root.obj("response")?.obj("usage")?.let { usage ->
                    events += HarnessStreamEvent.Usage(usage.int("input_tokens"), usage.int("output_tokens"))
                }
                events += complete("completed")
            }
            "response.failed", "error" -> {
                val response = root.obj("response")
                val failure = error(response?.obj("error") ?: root.obj("error"))
                    ?: ("OpenAI Responses stream failed" to "response_failed")
                events += fail(failure.first, failure.second)
            }
            "response.incomplete" -> {
                val response = root.obj("response")
                val reason = response?.obj("incomplete_details")?.string("reason") ?: "incomplete"
                events += fail("OpenAI Responses stream incomplete: $reason", reason)
            }
        }
        return events
    }
}

internal class AnthropicStreamParser : ProviderEventParser("Anthropic") {
    private var inputTokens: Int? = null

    override fun onJson(root: JsonObject, eventName: String): List<HarnessStreamEvent> {
        val type = root.string("type") ?: eventName
        val events = mutableListOf<HarnessStreamEvent>()
        when (type) {
            "message_start" -> {
                val usage = root.obj("message")?.obj("usage")
                inputTokens = usage?.int("input_tokens")
                if (usage != null) {
                    events += HarnessStreamEvent.Usage(inputTokens, usage.int("output_tokens"))
                }
            }
            "content_block_start" -> {
                val block = root.obj("content_block")
                if (block?.string("type") == "tool_use") {
                    val index = root.int("index") ?: 0
                    toolCalls.append(
                        key = index.toString(),
                        id = block.string("id") ?: "anthropic_call_$index",
                        name = block.string("name").orEmpty(),
                        initialArguments = block["input"]?.takeIf { it !is JsonNull }?.toString() ?: "{}",
                    ).let(events::addAll)
                }
            }
            "content_block_delta" -> {
                val index = root.int("index") ?: 0
                when (root.obj("delta")?.string("type")) {
                    "text_delta" -> root.obj("delta")?.string("text")?.takeIf { it.isNotEmpty() }
                        ?.let { events += HarnessStreamEvent.TextDelta(it) }
                    "thinking_delta" -> root.obj("delta")?.string("thinking")?.takeIf { it.isNotEmpty() }
                        ?.let { events += HarnessStreamEvent.ReasoningDelta(it) }
                    "input_json_delta" -> {
                        val partial = root.obj("delta")?.string("partial_json").orEmpty()
                        toolCalls.append(
                            key = index.toString(),
                            id = "anthropic_call_$index",
                            name = "",
                            delta = partial,
                        ).let(events::addAll)
                    }
                }
            }
            "content_block_stop" -> {
                val index = root.int("index") ?: 0
                events += toolCalls.complete(index.toString())
            }
            "message_delta" -> {
                root.obj("delta")?.string("stop_reason")?.let { finishReason = it }
                root.obj("usage")?.let { usage ->
                    events += HarnessStreamEvent.Usage(inputTokens, usage.int("output_tokens"))
                }
            }
            "message_stop" -> events += complete(finishReason)
            "error" -> {
                val failure = error(root.obj("error")) ?: ("Anthropic stream failed" to "stream_error")
                events += fail(failure.first, failure.second)
            }
        }
        return events
    }
}

internal class GeminiStreamParser : ProviderEventParser("Gemini") {
    private var generatedCallIds = 0

    override fun onJson(root: JsonObject, eventName: String): List<HarnessStreamEvent> {
        error(root.obj("error"))?.let { (message, code) -> return fail(message, code) }
        root.obj("promptFeedback")?.string("blockReason")?.let { reason ->
            return fail("Gemini blocked the prompt: $reason", reason)
        }
        val events = mutableListOf<HarnessStreamEvent>()
        root.obj("usageMetadata")?.let { usage ->
            events += HarnessStreamEvent.Usage(
                inputTokens = usage.int("promptTokenCount"),
                outputTokens = usage.int("candidatesTokenCount"),
            )
        }
        root.array("candidates")?.forEach { candidateElement ->
            val candidate = candidateElement as? JsonObject ?: return@forEach
            candidate.string("finishReason")?.let { finishReason = it }
            candidate.obj("content")?.array("parts")?.forEach { partElement ->
                val part = partElement as? JsonObject ?: return@forEach
                val text = part.string("text")
                if (!text.isNullOrEmpty()) {
                    if (part.boolean("thought") == true) {
                        events += HarnessStreamEvent.ReasoningDelta(text)
                    } else {
                        events += HarnessStreamEvent.TextDelta(text)
                    }
                }
                val function = part.obj("functionCall") ?: return@forEach
                val id = function.string("id")?.takeIf { it.isNotEmpty() }
                    ?: "gemini_call_${generatedCallIds++}"
                val raw = function["args"]?.takeIf { it !is JsonNull }?.toString() ?: "{}"
                toolCalls.append(
                    key = id,
                    id = id,
                    name = function.string("name").orEmpty(),
                    delta = raw,
                ).let(events::addAll)
                events += toolCalls.complete(id)
            }
        }
        return events
    }
}

internal class OllamaStreamParser : ProviderEventParser("Ollama") {
    private var generatedCallIds = 0

    override fun onJson(root: JsonObject, eventName: String): List<HarnessStreamEvent> {
        root.string("error")?.let { return fail(it, "ollama_error") }
        val events = mutableListOf<HarnessStreamEvent>()
        val message = root.obj("message")
        message?.string("thinking")?.takeIf { it.isNotEmpty() }
            ?.let { events += HarnessStreamEvent.ReasoningDelta(it) }
        message?.string("content")?.takeIf { it.isNotEmpty() }
            ?.let { events += HarnessStreamEvent.TextDelta(it) }
        message?.array("tool_calls")?.forEach { callElement ->
            val call = callElement as? JsonObject ?: return@forEach
            val function = call.obj("function") ?: return@forEach
            val id = call.string("id")?.takeIf { it.isNotEmpty() }
                ?: "ollama_call_${generatedCallIds++}"
            val arguments = when (val value = function["arguments"]) {
                null, JsonNull -> "{}"
                is JsonPrimitive -> if (value.isString) value.content else value.toString()
                else -> value.toString()
            }
            toolCalls.append(
                key = id,
                id = id,
                name = function.string("name").orEmpty(),
                delta = arguments,
            ).let(events::addAll)
        }
        if (root.int("eval_count") != null || root.int("prompt_eval_count") != null) {
            events += HarnessStreamEvent.Usage(root.int("prompt_eval_count"), root.int("eval_count"))
        }
        if (root.boolean("done") == true) {
            finishReason = root.string("done_reason") ?: "stop"
            events += complete(finishReason)
        }
        return events
    }
}
