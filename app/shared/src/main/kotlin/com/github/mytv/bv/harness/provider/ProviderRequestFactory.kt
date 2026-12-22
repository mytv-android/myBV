package com.github.mytv.bv.harness.provider

import com.github.mytv.bv.harness.HARNESS_USER_AGENT
import com.github.mytv.bv.harness.HarnessEndpoint
import com.github.mytv.bv.harness.HarnessProvider
import com.github.mytv.bv.harness.HarnessReasoning
import com.github.mytv.bv.harness.HarnessRequest
import com.github.mytv.bv.harness.HarnessRole
import com.github.mytv.bv.harness.HarnessToolCall
import com.github.mytv.bv.harness.HarnessToolDefinition
import com.github.mytv.bv.harness.HarnessTurn
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

internal enum class ProviderStreamFormat {
    Sse,
    Ndjson,
}

internal class ProviderRequestSpec(
    val url: HttpUrl,
    val headers: Map<String, String>,
    val body: JsonObject,
    val format: ProviderStreamFormat,
    val parser: ProviderEventParser,
)

internal object ProviderRequestFactory {
    fun create(endpoint: HarnessEndpoint, apiKey: String, request: HarnessRequest): ProviderRequestSpec =
        when (endpoint.provider) {
            HarnessProvider.OpenAiChat -> openAiChat(endpoint, apiKey, request)
            HarnessProvider.OpenAiResponses -> openAiResponses(endpoint, apiKey, request)
            HarnessProvider.Anthropic -> anthropic(endpoint, apiKey, request)
            HarnessProvider.Gemini -> gemini(endpoint, apiKey, request)
            HarnessProvider.AzureOpenAi -> azure(endpoint, apiKey, request)
            HarnessProvider.Ollama -> ollama(endpoint, request)
        }

    private fun openAiChat(
        endpoint: HarnessEndpoint,
        apiKey: String,
        request: HarnessRequest,
    ): ProviderRequestSpec = ProviderRequestSpec(
        url = openAiBase(endpoint).newBuilder()
            .addPathSegment("chat")
            .addPathSegment("completions")
            .build(),
        headers = headers(apiKeyHeader = "Authorization", apiKey = apiKey.takeIf { it.isNotEmpty() }?.let { "Bearer $it" }),
        body = openAiChatBody(endpoint, request),
        format = ProviderStreamFormat.Sse,
        parser = OpenAiChatStreamParser(),
    )

    /** 只填了域名（没有路径）时按 OpenAI 兼容约定补 /v1；带了路径就原样使用。 */
    private fun openAiBase(endpoint: HarnessEndpoint): HttpUrl {
        val base = endpoint.normalizedBaseUrl().toHttpUrl()
        val path = base.encodedPath
        return if (path.isEmpty() || path == "/") {
            base.newBuilder().addPathSegment("v1").build()
        } else base
    }

    private fun azure(
        endpoint: HarnessEndpoint,
        apiKey: String,
        request: HarnessRequest,
    ): ProviderRequestSpec {
        val base = endpoint.normalizedBaseUrl().toHttpUrl()
        val path = base.encodedPath.trimEnd('/')
        val deploymentPath = Regex("/openai/deployments/[^/]+$")
        val withoutVersion = when {
            path.endsWith("/chat/completions") -> base
            deploymentPath.containsMatchIn(path) -> base.newBuilder()
                .addPathSegment("chat")
                .addPathSegment("completions")
                .build()
            else -> base.newBuilder()
                .addPathSegment("openai")
                .addPathSegment("deployments")
                .addPathSegment(endpoint.model)
                .addPathSegment("chat")
                .addPathSegment("completions")
                .build()
        }
        val url = if (withoutVersion.queryParameter("api-version") == null) {
            withoutVersion.newBuilder().addQueryParameter("api-version", endpoint.apiVersion).build()
        } else {
            withoutVersion
        }
        return ProviderRequestSpec(
            url = url,
            headers = headers(apiKeyHeader = "api-key", apiKey = apiKey),
            body = openAiChatBody(endpoint, request),
            format = ProviderStreamFormat.Sse,
            parser = OpenAiChatStreamParser(),
        )
    }

    private fun openAiResponses(
        endpoint: HarnessEndpoint,
        apiKey: String,
        request: HarnessRequest,
    ): ProviderRequestSpec {
        val body = buildJsonObject {
            put("model", endpoint.model)
            put("stream", true)
            if (request.systemPrompt.isNotBlank()) put("instructions", request.systemPrompt)
            put("input", responsesInput(request.turns))
            if (request.tools.isNotEmpty()) put("tools", responsesTools(request.tools))
            openAiReasoningEffort(endpoint.reasoning)?.let { effort ->
                putJsonObject("reasoning") { put("effort", effort) }
            }
        }
        return ProviderRequestSpec(
            url = openAiBase(endpoint).newBuilder().addPathSegment("responses").build(),
            headers = headers(apiKeyHeader = "Authorization", apiKey = apiKey.takeIf { it.isNotEmpty() }?.let { "Bearer $it" }),
            body = body,
            format = ProviderStreamFormat.Sse,
            parser = OpenAiResponsesStreamParser(),
        )
    }

    private fun anthropic(
        endpoint: HarnessEndpoint,
        apiKey: String,
        request: HarnessRequest,
    ): ProviderRequestSpec {
        val base = endpoint.normalizedBaseUrl().toHttpUrl()
        val url = if (base.encodedPath.trimEnd('/').endsWith("/v1")) {
            base.newBuilder().addPathSegment("messages").build()
        } else {
            base.newBuilder().addPathSegment("v1").addPathSegment("messages").build()
        }
        val thinking = anthropicThinking(endpoint.model, endpoint.reasoning)
        val body = buildJsonObject {
            put("model", endpoint.model)
            put("max_tokens", if (thinking is AnthropicThinking.Legacy) 8_192 else 64_000)
            put("stream", true)
            if (request.systemPrompt.isNotBlank()) put("system", request.systemPrompt)
            put("messages", anthropicMessages(request.turns))
            if (request.tools.isNotEmpty()) {
                put("tools", JsonArray(request.tools.map { tool ->
                    buildJsonObject {
                        put("name", tool.name)
                        put("description", tool.description)
                        put("input_schema", tool.parameters)
                    }
                }))
            }
            when (thinking) {
                is AnthropicThinking.Adaptive -> {
                    putJsonObject("thinking") { put("type", "adaptive") }
                    putJsonObject("output_config") { put("effort", thinking.effort) }
                }
                is AnthropicThinking.Legacy -> {
                    putJsonObject("thinking") {
                        put("type", "enabled")
                        put("budget_tokens", thinking.budgetTokens)
                    }
                }
                AnthropicThinking.None -> Unit
            }
        }
        return ProviderRequestSpec(
            url = url,
            headers = headers(
                apiKeyHeader = "x-api-key",
                apiKey = apiKey,
                extra = mapOf("anthropic-version" to "2023-06-01"),
            ),
            body = body,
            format = ProviderStreamFormat.Sse,
            parser = AnthropicStreamParser(),
        )
    }

    private fun gemini(
        endpoint: HarnessEndpoint,
        apiKey: String,
        request: HarnessRequest,
    ): ProviderRequestSpec {
        val model = endpoint.model.trim().removePrefix("models/")
        val geminiBase = endpoint.normalizedBaseUrl().toHttpUrl().let { base ->
            val path = base.encodedPath
            if (path.isEmpty() || path == "/") base.newBuilder().addPathSegment("v1beta").build() else base
        }
        val url = geminiBase.newBuilder()
            .addPathSegment("models")
            .addPathSegment("$model:streamGenerateContent")
            .addQueryParameter("alt", "SSE")
            .build()
        val body = buildJsonObject {
            if (request.systemPrompt.isNotBlank()) {
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", request.systemPrompt) })
                    }
                }
            }
            put("contents", geminiContents(request.turns))
            if (request.tools.isNotEmpty()) {
                putJsonArray("tools") {
                    add(buildJsonObject {
                        put("functionDeclarations", JsonArray(request.tools.map { tool ->
                            buildJsonObject {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", tool.parameters)
                            }
                        }))
                    })
                }
            }
            geminiThinkingConfig(endpoint.model, endpoint.reasoning)?.let { config ->
                putJsonObject("generationConfig") { put("thinkingConfig", config) }
            }
        }
        return ProviderRequestSpec(
            url = url,
            headers = headers(apiKeyHeader = "x-goog-api-key", apiKey = apiKey),
            body = body,
            format = ProviderStreamFormat.Sse,
            parser = GeminiStreamParser(),
        )
    }

    private fun ollama(endpoint: HarnessEndpoint, request: HarnessRequest): ProviderRequestSpec {
        val body = buildJsonObject {
            put("model", endpoint.model)
            put("stream", true)
            put("messages", ollamaMessages(request))
            if (request.tools.isNotEmpty()) put("tools", openAiTools(request.tools))
            if (endpoint.reasoning != HarnessReasoning.Auto) put("think", true)
        }
        return ProviderRequestSpec(
            url = "${endpoint.normalizedBaseUrl()}/api/chat".toHttpUrl(),
            headers = headers(accept = "application/x-ndjson"),
            body = body,
            format = ProviderStreamFormat.Ndjson,
            parser = OllamaStreamParser(),
        )
    }

    private fun headers(
        accept: String = "text/event-stream",
        apiKeyHeader: String? = null,
        apiKey: String? = null,
        extra: Map<String, String> = emptyMap(),
    ): Map<String, String> = buildMap {
        put("User-Agent", HARNESS_USER_AGENT)
        put("Accept", accept)
        put("Content-Type", "application/json")
        if (!apiKeyHeader.isNullOrEmpty() && !apiKey.isNullOrEmpty()) put(apiKeyHeader, apiKey)
        putAll(extra)
    }
}

private fun openAiChatBody(endpoint: HarnessEndpoint, request: HarnessRequest): JsonObject = buildJsonObject {
    put("model", endpoint.model)
    put("stream", true)
    putJsonObject("stream_options") { put("include_usage", true) }
    put("messages", openAiChatMessages(request))
    if (request.tools.isNotEmpty()) put("tools", openAiTools(request.tools))
    openAiReasoningEffort(endpoint.reasoning)?.let { put("reasoning_effort", it) }
}

private fun openAiReasoningEffort(reasoning: HarnessReasoning): String? = when (reasoning) {
    HarnessReasoning.Auto -> null
    HarnessReasoning.Low -> "low"
    HarnessReasoning.Medium -> "medium"
    HarnessReasoning.High -> "high"
    HarnessReasoning.XHigh -> "xhigh"
    // OpenAI 模型没有统一的 max 能力契约，无法确认时最高只发 xhigh。
    HarnessReasoning.Max -> "xhigh"
}

private fun openAiTools(tools: List<HarnessToolDefinition>): JsonArray = JsonArray(tools.map { tool ->
    buildJsonObject {
        put("type", "function")
        putJsonObject("function") {
            put("name", tool.name)
            put("description", tool.description)
            put("parameters", tool.parameters)
        }
    }
})

private fun openAiChatMessages(request: HarnessRequest): JsonArray {
    val messages = buildList<JsonElement> {
        if (request.systemPrompt.isNotBlank()) {
            add(buildJsonObject {
                put("role", "system")
                put("content", request.systemPrompt)
            })
        }
        request.turns.forEach { turn ->
            when (turn.role) {
                HarnessRole.User -> add(buildJsonObject {
                    put("role", "user")
                    put("content", turn.text)
                })
                HarnessRole.Assistant -> add(buildJsonObject {
                    put("role", "assistant")
                    put("content", turn.text)
                    if (turn.toolCalls.isNotEmpty()) {
                        put("tool_calls", JsonArray(turn.toolCalls.map { call ->
                            buildJsonObject {
                                put("id", call.id)
                                put("type", "function")
                                putJsonObject("function") {
                                    put("name", call.name)
                                    put("arguments", call.arguments)
                                }
                            }
                        }))
                    }
                })
                HarnessRole.Tool -> add(buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", turn.toolCallId)
                    if (turn.toolName.isNotBlank()) put("name", turn.toolName)
                    put("content", toolResultText(turn.toolResult, turn.text))
                })
            }
        }
    }
    return JsonArray(messages)
}

private fun responsesTools(tools: List<HarnessToolDefinition>): JsonArray = JsonArray(tools.map { tool ->
    buildJsonObject {
        put("type", "function")
        put("name", tool.name)
        put("description", tool.description)
        put("parameters", tool.parameters)
    }
})

private fun responsesInput(turns: List<HarnessTurn>): JsonArray {
    val input = buildList<JsonElement> {
        turns.forEach { turn ->
            when (turn.role) {
                HarnessRole.User -> add(responseMessage("user", "input_text", turn.text))
                HarnessRole.Assistant -> {
                    if (turn.text.isNotEmpty()) add(responseMessage("assistant", "output_text", turn.text))
                    turn.toolCalls.forEach { call ->
                        add(buildJsonObject {
                            put("type", "function_call")
                            put("call_id", call.id)
                            put("name", call.name)
                            put("arguments", call.arguments)
                        })
                    }
                }
                HarnessRole.Tool -> add(buildJsonObject {
                    put("type", "function_call_output")
                    put("call_id", turn.toolCallId)
                    put("output", toolResultText(turn.toolResult, turn.text))
                })
            }
        }
    }
    return JsonArray(input)
}

private fun responseMessage(role: String, textType: String, text: String): JsonObject = buildJsonObject {
    put("type", "message")
    put("role", role)
    put("content", JsonArray(listOf(buildJsonObject {
        put("type", textType)
        put("text", text)
    })))
}

private sealed interface AnthropicThinking {
    data object None : AnthropicThinking
    data class Adaptive(val effort: String) : AnthropicThinking
    data class Legacy(val budgetTokens: Int) : AnthropicThinking
}

private val LegacyAnthropicModel = Regex(
    "^claude-(?:3-7-sonnet|sonnet-4(?:-[05])?|opus-4(?:-[015])?|haiku-4-5)(?:-(?:\\d{8}|latest))?$"
)

private val AdaptiveAnthropicModel = Regex(
    "^claude-(?:(?:opus|sonnet)-4-[678]|(?:fable|mythos|opus|sonnet|haiku)-5(?:-\\d+)?)(?:-(?:\\d{8}|latest))?$"
)

private fun normalizedAnthropicModel(model: String): String = model.trim()
    .lowercase()
    .substringAfterLast('/')
    .removePrefix("anthropic.")

private fun anthropicThinking(model: String, reasoning: HarnessReasoning): AnthropicThinking {
    if (reasoning == HarnessReasoning.Auto) return AnthropicThinking.None
    val normalized = normalizedAnthropicModel(model)
    if (LegacyAnthropicModel.matches(normalized)) {
        val budget = when (reasoning) {
            HarnessReasoning.Low -> 1_024
            HarnessReasoning.Medium -> 2_048
            HarnessReasoning.High -> 4_096
            HarnessReasoning.XHigh, HarnessReasoning.Max -> 4_096
            HarnessReasoning.Auto -> return AnthropicThinking.None
        }
        return AnthropicThinking.Legacy(budget)
    }
    if (!AdaptiveAnthropicModel.matches(normalized)) return AnthropicThinking.None
    val supportsXHigh = !normalized.startsWith("claude-opus-4-6") &&
        !normalized.startsWith("claude-sonnet-4-6")
    val effort = when (reasoning) {
        HarnessReasoning.Low -> "low"
        HarnessReasoning.Medium -> "medium"
        HarnessReasoning.High -> "high"
        HarnessReasoning.XHigh -> if (supportsXHigh) "xhigh" else "high"
        HarnessReasoning.Max -> "max"
        HarnessReasoning.Auto -> return AnthropicThinking.None
    }
    return AnthropicThinking.Adaptive(effort)
}

private fun anthropicMessages(turns: List<HarnessTurn>): JsonArray {
    val messages = buildList<JsonElement> {
        turns.forEach { turn ->
            when (turn.role) {
                HarnessRole.User -> add(buildJsonObject {
                    put("role", "user")
                    put("content", turn.text)
                })
                HarnessRole.Assistant -> {
                    if (turn.toolCalls.isEmpty()) {
                        add(buildJsonObject {
                            put("role", "assistant")
                            put("content", turn.text)
                        })
                    } else {
                        val content = buildList<JsonElement> {
                            if (turn.text.isNotEmpty()) add(buildJsonObject {
                                put("type", "text")
                                put("text", turn.text)
                            })
                            turn.toolCalls.forEach { call ->
                                add(buildJsonObject {
                                    put("type", "tool_use")
                                    put("id", call.id)
                                    put("name", call.name)
                                    put("input", toolArgumentsObject(call.arguments))
                                })
                            }
                        }
                        add(buildJsonObject {
                            put("role", "assistant")
                            put("content", JsonArray(content))
                        })
                    }
                }
                HarnessRole.Tool -> add(buildJsonObject {
                    put("role", "user")
                    put("content", JsonArray(listOf(buildJsonObject {
                        put("type", "tool_result")
                        put("tool_use_id", turn.toolCallId)
                        put("content", toolResultText(turn.toolResult, turn.text))
                        if (turn.error) put("is_error", true)
                    })))
                })
            }
        }
    }
    return JsonArray(messages)
}

private fun geminiThinkingConfig(model: String, reasoning: HarnessReasoning): JsonObject? {
    if (reasoning == HarnessReasoning.Auto) return null
    val normalized = model.trim().lowercase().removePrefix("models/")
    if (normalized.startsWith("gemini-3-")) {
        val level = when (reasoning) {
            HarnessReasoning.Low, HarnessReasoning.Medium -> "low"
            HarnessReasoning.High, HarnessReasoning.XHigh, HarnessReasoning.Max -> "high"
            HarnessReasoning.Auto -> return null
        }
        return buildJsonObject { put("thinkingLevel", level) }
    }
    if (normalized.startsWith("gemini-2.5-")) {
        val budget = when (reasoning) {
            HarnessReasoning.Low -> 1_024
            HarnessReasoning.Medium -> 4_096
            HarnessReasoning.High -> 8_192
            HarnessReasoning.XHigh, HarnessReasoning.Max -> 16_384
            HarnessReasoning.Auto -> return null
        }
        return buildJsonObject { put("thinkingBudget", budget) }
    }
    return null
}

private fun geminiContents(turns: List<HarnessTurn>): JsonArray {
    val contents = buildList<JsonElement> {
        turns.forEach { turn ->
            val role = if (turn.role == HarnessRole.Assistant) "model" else "user"
            val parts = buildList<JsonElement> {
                when (turn.role) {
                    HarnessRole.User -> add(buildJsonObject { put("text", turn.text) })
                    HarnessRole.Assistant -> {
                        if (turn.text.isNotEmpty()) add(buildJsonObject { put("text", turn.text) })
                        turn.toolCalls.forEach { call -> add(geminiFunctionCall(call)) }
                    }
                    HarnessRole.Tool -> add(buildJsonObject {
                        putJsonObject("functionResponse") {
                            if (turn.toolCallId.isNotBlank()) put("id", turn.toolCallId)
                            put("name", turn.toolName)
                            putJsonObject("response") {
                                put("result", toolResultText(turn.toolResult, turn.text))
                            }
                        }
                    })
                }
            }
            if (parts.isNotEmpty()) add(buildJsonObject {
                put("role", role)
                put("parts", JsonArray(parts))
            })
        }
    }
    return JsonArray(contents)
}

private fun geminiFunctionCall(call: HarnessToolCall): JsonObject = buildJsonObject {
    putJsonObject("functionCall") {
        if (call.id.isNotBlank()) put("id", call.id)
        put("name", call.name)
        put("args", toolArgumentsObject(call.arguments))
    }
}

private fun ollamaMessages(request: HarnessRequest): JsonArray {
    val messages = buildList<JsonElement> {
        if (request.systemPrompt.isNotBlank()) add(buildJsonObject {
            put("role", "system")
            put("content", request.systemPrompt)
        })
        request.turns.forEach { turn ->
            when (turn.role) {
                HarnessRole.User -> add(buildJsonObject {
                    put("role", "user")
                    put("content", turn.text)
                })
                HarnessRole.Assistant -> add(buildJsonObject {
                    put("role", "assistant")
                    put("content", turn.text)
                    if (turn.toolCalls.isNotEmpty()) {
                        put("tool_calls", JsonArray(turn.toolCalls.map { call ->
                            buildJsonObject {
                                putJsonObject("function") {
                                    put("name", call.name)
                                    put("arguments", toolArgumentsObject(call.arguments))
                                }
                            }
                        }))
                    }
                })
                HarnessRole.Tool -> add(buildJsonObject {
                    put("role", "tool")
                    if (turn.toolCallId.isNotBlank()) put("tool_call_id", turn.toolCallId)
                    if (turn.toolName.isNotBlank()) put("name", turn.toolName)
                    put("content", toolResultText(turn.toolResult, turn.text))
                })
            }
        }
    }
    return JsonArray(messages)
}
