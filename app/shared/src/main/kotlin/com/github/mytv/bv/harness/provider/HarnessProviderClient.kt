package com.github.mytv.bv.harness.provider

import com.github.mytv.bv.harness.HarnessEndpoint
import com.github.mytv.bv.harness.HarnessException
import com.github.mytv.bv.harness.HarnessRequest
import com.github.mytv.bv.harness.HarnessStreamEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.koin.core.annotation.Single
import java.util.concurrent.TimeUnit

private const val ERROR_BODY_LIMIT = 4_096
private val JsonMediaType = "application/json; charset=utf-8".toMediaType()

@Single
class HarnessProviderClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        // 流式响应的两次事件之间可以相隔很久，取消由协程负责。
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    fun stream(
        endpoint: HarnessEndpoint,
        apiKey: String,
        request: HarnessRequest,
    ): Flow<HarnessStreamEvent> = callbackFlow {
        var call: Call? = null
        val worker = launch(Dispatchers.IO) {
            try {
                send(HarnessStreamEvent.Started)
                val spec = ProviderRequestFactory.create(endpoint, apiKey, request)
                val httpRequest = Request.Builder()
                    .url(spec.url)
                    .apply { spec.headers.forEach(::header) }
                    .post(spec.body.toString().toRequestBody(JsonMediaType))
                    .build()
                val activeCall = client.newCall(httpRequest)
                call = activeCall
                activeCall.execute().use { response ->
                    if (!response.isSuccessful) {
                        throw HarnessException(
                            httpError(response, apiKey),
                            "http_${response.code}",
                        )
                    }
                    val contentType = response.header("Content-Type").orEmpty()
                    if (contentType.contains("text/html", ignoreCase = true)) {
                        throw HarnessException(
                            "端点返回了网页而不是流式 API（HTTP 200，${contentType.substringBefore(';')}）；请检查 Base URL，OpenAI 兼容端点通常以 /v1 结尾",
                            "invalid_content_type",
                        )
                    }
                    when (spec.format) {
                        ProviderStreamFormat.Sse -> consumeSse(response, spec.parser)
                        ProviderStreamFormat.Ndjson -> consumeNdjson(response, spec.parser)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (currentCoroutineContext().isActive) {
                    val message = if (error is HarnessException) {
                        error.message ?: "Provider request failed"
                    } else {
                        "Provider connection failed: ${error.message ?: error.javaClass.simpleName}"
                    }
                    send(
                        HarnessStreamEvent.Failed(
                            message = redactSecrets(message, apiKey),
                            code = (error as? HarnessException)?.code ?: "network",
                        )
                    )
                }
            } finally {
                close()
            }
        }
        awaitClose {
            call?.cancel()
            worker.cancel()
        }
    }
}

private suspend fun ProducerScope<HarnessStreamEvent>.consumeSse(
    response: Response,
    parser: ProviderEventParser,
) {
    val decoder = SseDecoder()
    readCharacters(response) { chunk ->
        decoder.accept(chunk).forEach { event -> dispatch(parser.onEvent(event)) }
        parser.terminal
    }
    if (!parser.terminal) {
        decoder.end().forEach { event -> dispatch(parser.onEvent(event)) }
    }
    if (!parser.terminal) dispatch(parser.finish())
}

private suspend fun ProducerScope<HarnessStreamEvent>.consumeNdjson(
    response: Response,
    parser: ProviderEventParser,
) {
    val decoder = NdjsonDecoder()
    readCharacters(response) { chunk ->
        decoder.accept(chunk).forEach { line -> dispatch(parser.onPayload(line)) }
        parser.terminal
    }
    if (!parser.terminal) {
        decoder.end().forEach { line -> dispatch(parser.onPayload(line)) }
    }
    if (!parser.terminal) dispatch(parser.finish())
}

private suspend fun ProducerScope<HarnessStreamEvent>.dispatch(events: List<HarnessStreamEvent>) {
    events.forEach { send(it) }
}

private suspend fun readCharacters(
    response: Response,
    consume: suspend (String) -> Boolean,
) {
    val body = response.body ?: return
    body.charStream().use { reader ->
        val buffer = CharArray(8_192)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (consume(String(buffer, 0, count))) break
        }
    }
}

private fun httpError(response: Response, apiKey: String): String {
    val raw = response.peekBody((ERROR_BODY_LIMIT + 1).toLong()).string()
    val truncated = raw.take(ERROR_BODY_LIMIT)
    val suffix = if (raw.length > ERROR_BODY_LIMIT) "…" else ""
    val body = redactSecrets(truncated, apiKey)
    return "HTTP ${response.code}" + if (body.isBlank()) "" else ": $body$suffix"
}

private val SecretAssignment = Regex(
    "(?i)([\\\"']?(?:authorization|proxy-authorization|api[-_]?key|apikey|x-api-key|x-goog-api-key|access[_-]?token|refresh[_-]?token|token|key)[\\\"']?\\s*[:=]\\s*)([\\\"'][^\\\"']*[\\\"']|[^\\s,;}]+)"
)

internal fun redactSecrets(value: String, apiKey: String = ""): String {
    val withoutKey = if (apiKey.isEmpty()) value else value.replace(apiKey, "[redacted]")
    return SecretAssignment.replace(withoutKey) { match -> match.groupValues[1] + "[redacted]" }
}
