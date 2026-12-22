package com.github.mytv.bv.harness.provider

import com.github.mytv.bv.harness.HarnessException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

internal val ProviderJson: Json = Json {
    ignoreUnknownKeys = true
}

internal fun JsonObject.string(name: String): String? {
    val value = this[name] as? JsonPrimitive ?: return null
    return if (value is JsonNull) null else value.content
}

internal fun JsonObject.int(name: String): Int? =
    (this[name] as? JsonPrimitive)?.intOrNull

internal fun JsonObject.boolean(name: String): Boolean? =
    (this[name] as? JsonPrimitive)?.booleanOrNull

internal fun JsonObject.obj(name: String): JsonObject? = this[name] as? JsonObject

internal fun JsonObject.array(name: String): JsonArray? = this[name] as? JsonArray

internal fun JsonElement?.asObject(): JsonObject? = this as? JsonObject

internal fun toolArgumentsObject(raw: String): JsonObject {
    val parsed = try {
        ProviderJson.parseToJsonElement(raw)
    } catch (error: IllegalArgumentException) {
        throw HarnessException("Tool call arguments must be valid JSON", "invalid_tool_arguments")
    }
    return parsed as? JsonObject
        ?: throw HarnessException("Tool call arguments must be a JSON object", "invalid_tool_arguments")
}

internal fun toolResultText(toolResult: String, text: String): String =
    toolResult.ifEmpty { text }

internal fun openAiTextContent(element: JsonElement?): String? = when (element) {
    is JsonPrimitive -> if (element is JsonNull) null else element.content
    is JsonArray -> element.mapNotNull { part ->
        val obj = part as? JsonObject
        val text = obj?.get("text")
        when (text) {
            is JsonPrimitive -> if (text is JsonNull) null else text.content
            is JsonObject -> text.string("value")
            else -> null
        }
    }.joinToString("").takeIf { it.isNotEmpty() }
    else -> null
}
