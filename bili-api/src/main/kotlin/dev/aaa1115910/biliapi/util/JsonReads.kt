package dev.aaa1115910.biliapi.util

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

// 直播、赛事接口的字段类型经常变（数字写成字符串、对象写成 null），统一在这里宽松读取

internal fun JsonElement?.asObject(): JsonObject? = this as? JsonObject

internal fun JsonElement?.asArray(): JsonArray? = this as? JsonArray

internal fun JsonElement?.asText(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()

internal fun JsonElement?.asLong(): Long {
    val text = asText()
    return text.toLongOrNull() ?: text.toDoubleOrNull()?.toLong() ?: 0L
}

internal fun JsonElement?.asInt(): Int =
    asLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()

/** `true` 或非 0 数字 */
internal fun JsonElement?.asFlag(): Boolean =
    (this as? JsonPrimitive)?.booleanOrNull ?: (asLong() != 0L)

internal fun JsonObject.child(key: String): JsonObject? = get(key).asObject()

internal fun JsonObject.items(key: String): List<JsonObject> =
    get(key).asArray().orEmpty().mapNotNull { it.asObject() }

internal fun JsonObject.text(key: String): String = get(key).asText()

internal fun JsonObject.long(key: String): Long = get(key).asLong()

internal fun JsonObject.int(key: String): Int = get(key).asInt()

internal fun JsonObject.flag(key: String): Boolean = get(key).asFlag()

/** 图片地址补全协议和域名 */
internal fun imageUrl(url: String): String = when {
    url.isBlank() -> ""
    url.startsWith("//") -> "https:$url"
    url.startsWith("http://") -> "https://" + url.removePrefix("http://")
    url.startsWith("/bfs/") -> "https://i0.hdslb.com$url"
    else -> url
}
