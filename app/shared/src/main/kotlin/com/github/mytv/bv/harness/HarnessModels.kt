package com.github.mytv.bv.harness

import com.github.mytv.bv.BuildConfig
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.util.UUID

const val HARNESS_USER_AGENT = "myHarness/${BuildConfig.VERSION_NAME}(myBV)"

@Serializable
enum class HarnessProvider(val displayName: String, val defaultBaseUrl: String, val keyRequired: Boolean = true) {
    @SerialName("openai_chat") OpenAiChat("OpenAI Chat Completions", "https://api.openai.com/v1"),
    @SerialName("openai_responses") OpenAiResponses("OpenAI Responses", "https://api.openai.com/v1"),
    @SerialName("anthropic") Anthropic("Anthropic Messages", "https://api.anthropic.com"),
    @SerialName("gemini") Gemini("Gemini", "https://generativelanguage.googleapis.com/v1beta"),
    @SerialName("azure") AzureOpenAi("Azure OpenAI", "",),
    @SerialName("ollama") Ollama("Ollama", "http://127.0.0.1:11434", keyRequired = false),
}

@Serializable
enum class HarnessReasoning(val displayName: String) {
    @SerialName("auto") Auto("自动"),
    @SerialName("low") Low("低"),
    @SerialName("medium") Medium("中"),
    @SerialName("high") High("高"),
    @SerialName("xhigh") XHigh("很高"),
    @SerialName("max") Max("最高"),
}

@Serializable
data class HarnessEndpoint(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val provider: HarnessProvider = HarnessProvider.OpenAiChat,
    val baseUrl: String = provider.defaultBaseUrl,
    val model: String = "",
    val enabled: Boolean = true,
    val reasoning: HarnessReasoning = HarnessReasoning.Auto,
    /** Azure 的 api-version；其他端点保留为空。 */
    val apiVersion: String = "2025-04-01-preview",
) {
    val displayName: String get() = name.ifBlank { "${provider.displayName} · $model" }

    fun hasRequiredFields(): Boolean = baseUrl.isNotBlank() && model.isNotBlank() &&
        (provider != HarnessProvider.AzureOpenAi || apiVersion.isNotBlank())

    fun normalizedBaseUrl(): String = baseUrl.trim().trimEnd('/')
}

@Serializable
data class HarnessConfig(
    val endpoints: List<HarnessEndpoint> = emptyList(),
    val activeEndpointId: String = "",
    val selectedAgent: HarnessAgent = HarnessAgent.Auto,
)

@Serializable
enum class HarnessAgent(val id: String, val displayName: String, val summary: String) {
    @SerialName("auto") Auto("auto", "自动选择", "让模型先选择最合适的 Agent"),
    @SerialName("app_guide") AppGuide("app-guide", "应用助手", "回答 myBV 的功能与使用方法"),
    @SerialName("playback_doctor") PlaybackDoctor("playback-doctor", "播放诊断", "结合播放状态、日志与解码器排查问题"),
    @SerialName("settings_guide") SettingsGuide("settings-guide", "设置向导", "查找设置，预览并确认修改"),
    @SerialName("history_lens") HistoryLens("history-lens", "浏览记录", "分析服务端观看记录并说明估算边界"),
    @SerialName("video_scout") VideoScout("video-scout", "视频发现", "搜索视频并在确认后打开详情"),
}

@Serializable
enum class HarnessRole {
    @SerialName("user") User,
    @SerialName("assistant") Assistant,
    @SerialName("tool") Tool,
}

@Serializable
enum class HarnessToolStatus {
    Running, WaitingApproval, Done, Denied, Failed,
}

@Serializable
data class HarnessToolCall(
    val id: String,
    val name: String,
    /** NDJSON 提供方可能直接返回对象；这里统一保存 JSON 文本。 */
    val arguments: String = "",
    val status: HarnessToolStatus = HarnessToolStatus.Running,
    val result: String = "",
)

@Serializable
data class HarnessTurn(
    val id: String = UUID.randomUUID().toString(),
    val role: HarnessRole,
    val text: String = "",
    val reasoning: String = "",
    val toolCalls: List<HarnessToolCall> = emptyList(),
    val toolCallId: String = "",
    val toolName: String = "",
    val toolResult: String = "",
    val error: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
data class HarnessSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "新会话",
    val endpointId: String = "",
    val selectedAgent: HarnessAgent = HarnessAgent.Auto,
    val routedAgent: HarnessAgent = HarnessAgent.Auto,
    val turns: List<HarnessTurn> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class HarnessSessionArchive(
    val version: Int = 1,
    val sessions: List<HarnessSession> = emptyList(),
)

data class HarnessRequest(
    val endpoint: HarnessEndpoint,
    val systemPrompt: String,
    val turns: List<HarnessTurn>,
    val tools: List<HarnessToolDefinition>,
)

sealed interface HarnessStreamEvent {
    data object Started : HarnessStreamEvent
    data class ReasoningDelta(val text: String) : HarnessStreamEvent
    data class TextDelta(val text: String) : HarnessStreamEvent
    data class ToolCallStarted(val id: String, val name: String) : HarnessStreamEvent
    data class ToolCallArgumentsDelta(val id: String, val delta: String) : HarnessStreamEvent
    data class ToolCallReady(val id: String, val name: String, val arguments: String) : HarnessStreamEvent
    data class Usage(val inputTokens: Int?, val outputTokens: Int?) : HarnessStreamEvent
    data class Finished(val reason: String = "stop") : HarnessStreamEvent
    data class Failed(val message: String, val code: String = "") : HarnessStreamEvent
}

enum class HarnessAccess {
    /** 不含隐私、不改变状态的查询。 */
    Public,
    /** 历史、日志等隐私读取；每个会话需授权一次同类工具。 */
    SensitiveRead,
    /** 主动网络测速；每个会话需授权一次。 */
    ActiveProbe,
    /** 播放、打开详情；播放控制每个会话授权一次，跳转每次确认。 */
    Navigate,
    /** 设置写入、清缓存等，每次都要确认。 */
    Write,
}

data class HarnessToolDefinition(
    val name: String,
    val description: String,
    val parameters: JsonObject,
    val access: HarnessAccess = HarnessAccess.Public,
)

data class HarnessToolResult(
    val content: String,
    val isError: Boolean = false,
)

fun interface HarnessToolExecutor {
    suspend fun execute(name: String, arguments: JsonObject): HarnessToolResult
}

data class HarnessApprovalRequest(
    val id: String = UUID.randomUUID().toString(),
    val tool: HarnessToolDefinition,
    val arguments: JsonObject,
    val callId: String,
)

fun interface HarnessApprovalGate {
    /** 在 UI 线程之外挂起等待；true 表示允许本次或本会话执行。 */
    suspend fun approve(request: HarnessApprovalRequest): Boolean
}

class HarnessException(message: String, val code: String = "") : IllegalStateException(message)

object HarnessToolSchemas {
    val Empty: JsonObject = JsonObject(emptyMap())

    fun string(description: String) = JsonObject(
        mapOf(
            "type" to kotlinx.serialization.json.JsonPrimitive("string"),
            "description" to kotlinx.serialization.json.JsonPrimitive(description),
        )
    )
}
