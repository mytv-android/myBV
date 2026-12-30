package com.github.mytv.bv.harness.mcp

import com.github.mytv.bv.BuildConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 无状态 Streamable HTTP MCP 协议处理器（JSON-RPC 2.0）。
 *
 * 支持方法：
 * - `initialize`
 * - `notifications/initialized`
 * - `ping`
 * - `server/discover`
 * - `tools/list`
 * - `tools/call`
 */
class BvMcpProtocol(
    private val permissionProvider: () -> BvMcpPermission,
    private val toolProvider: () -> BvMcpToolProvider?,
    private val serverName: String = "myBV",
    private val serverVersion: String = BuildConfig.VERSION_NAME,
) {
    companion object {
        const val PROTOCOL_VERSION = "2025-03-26"
        private const val ERR_PARSE = -32700
        private const val ERR_INVALID_REQUEST = -32600
        private const val ERR_METHOD_NOT_FOUND = -32601
        private const val ERR_INVALID_PARAMS = -32602
        private const val ERR_INTERNAL = -32603

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    /**
     * 处理单条 JSON-RPC 请求；通知（无 id）返回 null（HTTP 层应返回 202 Accepted）。
     */
    suspend fun handleMessage(rawBody: String): String? {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) {
            return errorResponse(JsonNull, ERR_PARSE, "Empty request body")
        }
        val element = runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
            ?: return errorResponse(JsonNull, ERR_PARSE, "Invalid JSON")

        if (element is JsonArray) {
            if (element.isEmpty()) {
                return errorResponse(JsonNull, ERR_INVALID_REQUEST, "Empty JSON-RPC batch")
            }
            val responses = element.mapNotNull { item ->
                if (item is JsonObject) handleObject(item)
                else errorObject(JsonNull, ERR_INVALID_REQUEST, "Invalid JSON-RPC request object")
            }
            return if (responses.isEmpty()) null else JsonArray(responses).toString()
        }

        if (element !is JsonObject) {
            return errorResponse(JsonNull, ERR_INVALID_REQUEST, "JSON-RPC payload must be an object")
        }
        return handleObject(element)?.toString()
    }

    private suspend fun handleObject(req: JsonObject): JsonObject? {
        val jsonrpc = req["jsonrpc"]?.jsonPrimitive?.contentOrNull
        val id = req["id"]
        val method = req["method"]?.jsonPrimitive?.contentOrNull

        if (jsonrpc != "2.0" || method.isNullOrBlank()) {
            return errorObject(id ?: JsonNull, ERR_INVALID_REQUEST, "Invalid JSON-RPC 2.0 request")
        }

        // 通知类消息（无 id）直接消费不回包
        if (id == null) {
            return null
        }

        val params = (req["params"] as? JsonObject) ?: JsonObject(emptyMap())
        return try {
            when (method) {
                "initialize" -> okObject(id, handleInitialize())
                "notifications/initialized" -> okObject(id, JsonObject(emptyMap()))
                "ping" -> okObject(id, JsonObject(emptyMap()))
                "server/discover" -> okObject(id, handleDiscover())
                "tools/list" -> okObject(id, handleToolsList())
                "tools/call" -> okObject(id, handleToolsCall(params))
                else -> errorObject(id, ERR_METHOD_NOT_FOUND, "Method not found: $method")
            }
        } catch (e: InvalidParamsException) {
            errorObject(id, ERR_INVALID_PARAMS, e.message ?: "Invalid params")
        } catch (e: Throwable) {
            errorObject(id, ERR_INTERNAL, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun handleInitialize(): JsonObject = buildJsonObject {
        put("protocolVersion", PROTOCOL_VERSION)
        put("capabilities", buildJsonObject {
            put("tools", buildJsonObject { put("listChanged", false) })
        })
        put("serverInfo", buildJsonObject {
            put("name", serverName)
            put("version", serverVersion)
        })
    }

    private fun handleDiscover(): JsonObject {
        val permission = permissionProvider()
        val tools = toolProvider()?.listTools(permission).orEmpty()
        return buildJsonObject {
            put("server", serverName)
            put("version", serverVersion)
            put("protocolVersion", PROTOCOL_VERSION)
            put("permission", permission.name.lowercase())
            put("toolCount", tools.size)
        }
    }

    private fun handleToolsList(): JsonObject {
        val permission = permissionProvider()
        val provider = toolProvider()
        val definitions = provider?.listTools(permission).orEmpty()
        return buildJsonObject {
            put("tools", buildJsonArray {
                definitions.forEach { def ->
                    add(buildJsonObject {
                        put("name", def.name)
                        put("description", def.description)
                        put("inputSchema", def.parameters)
                    })
                }
            })
        }
    }

    private suspend fun handleToolsCall(params: JsonObject): JsonObject {
        val name = params["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (name.isEmpty()) {
            throw InvalidParamsException("Missing required parameter: name")
        }
        val arguments = when (val raw = params["arguments"]) {
            null, JsonNull -> JsonObject(emptyMap())
            is JsonObject -> raw
            else -> throw InvalidParamsException("Tool arguments must be a JSON object")
        }
        val provider = toolProvider()
            ?: return toolResultPayload("myBV 界面尚未就绪，请先打开应用后再试。", isError = true)

        val result = provider.callTool(name, arguments, permissionProvider())
        return toolResultPayload(result.content, result.isError)
    }

    private fun toolResultPayload(text: String, isError: Boolean): JsonObject = buildJsonObject {
        put("content", buildJsonArray {
            add(buildJsonObject {
                put("type", "text")
                put("text", text)
            })
        })
        put("isError", isError)
    }

    private fun okObject(id: JsonElement, result: JsonObject): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("result", result)
    }

    private fun errorObject(id: JsonElement, code: Int, message: String): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("error", buildJsonObject {
            put("code", code)
            put("message", message)
        })
    }

    private fun errorResponse(id: JsonElement, code: Int, message: String): String =
        errorObject(id, code, message).toString()

    private class InvalidParamsException(message: String) : IllegalArgumentException(message)
}
