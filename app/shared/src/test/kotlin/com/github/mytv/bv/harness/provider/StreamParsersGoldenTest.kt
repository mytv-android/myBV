package com.github.mytv.bv.harness.provider

import com.github.mytv.bv.harness.HarnessEndpoint
import com.github.mytv.bv.harness.HarnessRequest
import com.github.mytv.bv.harness.HarnessStreamEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class StreamParsersGoldenTest {
    @Test
    fun openAiToolArgumentsAreAccumulatedAcrossChunksAndDoneIsIdempotent() {
        val wire = events(
            "message" to """{"choices":[{"delta":{"reasoning_content":"thinking"},"finish_reason":null}]}""",
            "message" to """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"weather","arguments":"{\"ci"}}]}}]}""",
            "message" to """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"ty\":\"Paris\"}"}}]},"finish_reason":"tool_calls"}]}""",
            "message" to """{"choices":[],"usage":{"prompt_tokens":12,"completion_tokens":4}}""",
            "message" to "[DONE]",
            "message" to "[DONE]",
        )
        val parser = OpenAiChatStreamParser()
        val actual = decodeSse(parser, wire)

        assertEquals(
            listOf(
                HarnessStreamEvent.ReasoningDelta("thinking"),
                HarnessStreamEvent.ToolCallStarted("call_1", "weather"),
                HarnessStreamEvent.ToolCallArgumentsDelta("call_1", "{\"ci"),
                HarnessStreamEvent.ToolCallArgumentsDelta("call_1", "ty\":\"Paris\"}"),
                HarnessStreamEvent.Usage(12, 4),
                HarnessStreamEvent.ToolCallReady("call_1", "weather", "{\"city\":\"Paris\"}"),
                HarnessStreamEvent.Finished("tool_calls"),
            ),
            actual,
        )
        assertEquals(emptyList(), parser.finish())
    }

    @Test
    fun invalidToolArgumentsFailInsteadOfBecomingReadyOrFinished() {
        val parser = OpenAiChatStreamParser()
        val events = decodeSse(
            parser,
            events(
                "message" to """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"bad","function":{"name":"broken","arguments":"[1]"}}]},"finish_reason":"tool_calls"}]}""",
                "message" to "[DONE]",
            ),
        )
        assertEquals(
            listOf(
                HarnessStreamEvent.ToolCallStarted("bad", "broken"),
                HarnessStreamEvent.ToolCallArgumentsDelta("bad", "[1]"),
                HarnessStreamEvent.Failed(
                    "Tool call 'broken' arguments must be a valid JSON object",
                    "invalid_tool_arguments",
                ),
            ),
            events,
        )
        assertTrue(events.none { it is HarnessStreamEvent.ToolCallReady })
        assertTrue(events.none { it is HarnessStreamEvent.Finished })
    }

    @Test
    fun anthropicToolUseThinkingUsageAndStopFollowGoldenStream() {
        val wire = events(
            "message_start" to """{"type":"message_start","message":{"usage":{"input_tokens":20,"output_tokens":0}}}""",
            "content_block_start" to """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}""",
            "content_block_delta" to """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"check weather"}}""",
            "content_block_stop" to """{"type":"content_block_stop","index":0}""",
            "content_block_start" to """{"type":"content_block_start","index":1,"content_block":{"type":"text","text":""}}""",
            "content_block_delta" to """{"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"Checking."}}""",
            "content_block_stop" to """{"type":"content_block_stop","index":1}""",
            "content_block_start" to """{"type":"content_block_start","index":2,"content_block":{"type":"tool_use","id":"toolu_1","name":"weather","input":{}}}""",
            "content_block_delta" to """{"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"{\"ci"}}""",
            "content_block_delta" to """{"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"ty\":\"Paris\"}"}}""",
            "content_block_stop" to """{"type":"content_block_stop","index":2}""",
            "message_delta" to """{"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":9}}""",
            "message_stop" to """{"type":"message_stop"}""",
        )

        assertEquals(
            listOf(
                HarnessStreamEvent.Usage(20, 0),
                HarnessStreamEvent.ReasoningDelta("check weather"),
                HarnessStreamEvent.TextDelta("Checking."),
                HarnessStreamEvent.ToolCallStarted("toolu_1", "weather"),
                HarnessStreamEvent.ToolCallArgumentsDelta("toolu_1", "{\"ci"),
                HarnessStreamEvent.ToolCallArgumentsDelta("toolu_1", "ty\":\"Paris\"}"),
                HarnessStreamEvent.ToolCallReady("toolu_1", "weather", "{\"city\":\"Paris\"}"),
                HarnessStreamEvent.Usage(20, 9),
                HarnessStreamEvent.Finished("tool_use"),
            ),
            decodeSse(AnthropicStreamParser(), wire),
        )
    }

    @Test
    fun responsesFunctionCallDoneIsReadyOnlyOnceBeforeCompleted() {
        val wire = events(
            "response.reasoning_summary_text.delta" to """{"type":"response.reasoning_summary_text.delta","delta":"reason"}""",
            "response.output_text.delta" to """{"type":"response.output_text.delta","delta":"working"}""",
            "response.output_item.added" to """{"type":"response.output_item.added","item":{"id":"fc_1","type":"function_call","call_id":"call_1","name":"search","arguments":""}}""",
            "response.function_call_arguments.delta" to """{"type":"response.function_call_arguments.delta","item_id":"fc_1","delta":"{\"q\":"}""",
            "response.function_call_arguments.done" to """{"type":"response.function_call_arguments.done","item_id":"fc_1","arguments":"{\"q\":\"bilibili\"}"}""",
            "response.completed" to """{"type":"response.completed","response":{"status":"completed","usage":{"input_tokens":8,"output_tokens":5}}}""",
        )
        val actual = decodeSse(OpenAiResponsesStreamParser(), wire)

        assertEquals(
            listOf(
                HarnessStreamEvent.ReasoningDelta("reason"),
                HarnessStreamEvent.TextDelta("working"),
                HarnessStreamEvent.ToolCallStarted("call_1", "search"),
                HarnessStreamEvent.ToolCallArgumentsDelta("call_1", "{\"q\":"),
                HarnessStreamEvent.ToolCallReady("call_1", "search", "{\"q\":\"bilibili\"}"),
                HarnessStreamEvent.Usage(8, 5),
                HarnessStreamEvent.Finished("completed"),
            ),
            actual,
        )
        assertEquals(1, actual.count { it is HarnessStreamEvent.ToolCallReady })
        assertEquals(1, actual.count { it is HarnessStreamEvent.Finished })
    }

    @Test
    fun streamWithNoUsableEventsFailsInsteadOfFinishingSilently() {
        val events = decodeSse(OpenAiChatStreamParser(), events("message" to "[DONE]"))
        val failed = assertIs<HarnessStreamEvent.Failed>(events.single())
        assertEquals("empty_stream", failed.code)
    }

    @Test
    fun rootBaseUrlDefaultsToV1ForOpenAiCompatibleEndpoints() {
        val endpoint = HarnessEndpoint(baseUrl = "https://example.com/", model = "m")
        val spec = ProviderRequestFactory.create(endpoint, "k", HarnessRequest(endpoint, "", emptyList(), emptyList()))
        assertEquals("https://example.com/v1/chat/completions", spec.url.toString())
    }

    @Test
    fun responsesFailureHasNoFinishedEvent() {
        val events = decodeSse(
            OpenAiResponsesStreamParser(),
            events("response.failed" to """{"type":"response.failed","response":{"error":{"code":"server_error","message":"failed"}}}"""),
        )
        assertEquals(listOf(HarnessStreamEvent.Failed("failed", "server_error")), events)
    }

    @Test
    fun geminiThoughtTextFunctionCallAndUsageFollowGoldenStream() {
        val wire = events(
            "message" to """{"candidates":[{"content":{"role":"model","parts":[{"thought":true,"text":"reason"},{"text":"answer"},{"functionCall":{"name":"weather","args":{"city":"Paris"}}}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":6}}""",
        )
        assertEquals(
            listOf(
                HarnessStreamEvent.Usage(10, 6),
                HarnessStreamEvent.ReasoningDelta("reason"),
                HarnessStreamEvent.TextDelta("answer"),
                HarnessStreamEvent.ToolCallStarted("gemini_call_0", "weather"),
                HarnessStreamEvent.ToolCallArgumentsDelta("gemini_call_0", "{\"city\":\"Paris\"}"),
                HarnessStreamEvent.ToolCallReady("gemini_call_0", "weather", "{\"city\":\"Paris\"}"),
                HarnessStreamEvent.Finished("STOP"),
            ),
            decodeSse(GeminiStreamParser(), wire),
        )
    }

    @Test
    fun ollamaNdjsonThinkingObjectArgumentsAndCountsFollowGoldenStream() {
        val parser = OllamaStreamParser()
        val decoder = NdjsonDecoder()
        val wire = "{\"message\":{\"thinking\":\"think\"},\"done\":false}\r\n" +
            "{\"message\":{\"content\":\"text\"},\"done\":false}\r\n" +
            "{\"message\":{\"tool_calls\":[{\"function\":{\"name\":\"weather\",\"arguments\":{\"city\":\"Paris\"}}}]},\"done\":false}\r\n" +
            "{\"done\":true,\"done_reason\":\"stop\",\"prompt_eval_count\":11,\"eval_count\":7}\r\n"
        val actual = wire.map(Char::toString).flatMap { chunk ->
            decoder.accept(chunk).flatMap(parser::onPayload)
        } + decoder.end().flatMap(parser::onPayload) + parser.finish()

        assertEquals(
            listOf(
                HarnessStreamEvent.ReasoningDelta("think"),
                HarnessStreamEvent.TextDelta("text"),
                HarnessStreamEvent.ToolCallStarted("ollama_call_0", "weather"),
                HarnessStreamEvent.ToolCallArgumentsDelta("ollama_call_0", "{\"city\":\"Paris\"}"),
                HarnessStreamEvent.Usage(11, 7),
                HarnessStreamEvent.ToolCallReady("ollama_call_0", "weather", "{\"city\":\"Paris\"}"),
                HarnessStreamEvent.Finished("stop"),
            ),
            actual,
        )
        assertIs<HarnessStreamEvent.Finished>(actual.last())
    }

    private fun events(vararg values: Pair<String, String>): String = values.joinToString("\n") { (name, data) ->
        "event: $name\ndata: $data\n\n"
    }

    private fun decodeSse(parser: ProviderEventParser, wire: String): List<HarnessStreamEvent> {
        val decoder = SseDecoder()
        val decoded = decoder.accept(wire) + decoder.end()
        val events = decoded.flatMap(parser::onEvent)
        return events + parser.finish()
    }
}
