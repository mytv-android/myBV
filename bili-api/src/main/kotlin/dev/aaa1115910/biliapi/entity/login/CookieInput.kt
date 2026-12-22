package dev.aaa1115910.biliapi.entity.login

import dev.aaa1115910.biliapi.util.asArray
import dev.aaa1115910.biliapi.util.asObject
import dev.aaa1115910.biliapi.util.asText
import dev.aaa1115910.biliapi.util.text
import kotlinx.serialization.json.Json
import java.net.URLDecoder

/** Cookie 属于哪个账号 */
data class CookieOwner(
    val uid: Long,
    val name: String,
    val avatar: String,
)

/**
 * 用户粘贴的 Cookie。只留登录和风控指纹要用的几项，其余丢掉。
 */
class CookieInput private constructor(private val values: Map<String, String>) {
    val sessData: String get() = values[SESSDATA].orEmpty()
    val biliJct: String get() = values[BILI_JCT].orEmpty()
    val uid: Long get() = values[DEDE_USER_ID]?.toLongOrNull() ?: 0L

    val isEmpty: Boolean get() = values.isEmpty()

    /** 登录必需但没找到的项，按 [REQUIRED] 的顺序 */
    val missing: List<String>
        get() = REQUIRED.filter { name ->
            if (name == DEDE_USER_ID) uid <= 0L else values[name].isNullOrBlank()
        }

    /** SESSDATA 第二段是过期时间（秒），读不出来时为 0 */
    val expiresAt: Long
        get() = runCatching { URLDecoder.decode(sessData, "UTF-8") }.getOrDefault("")
            .split(',')
            .getOrNull(1)
            ?.toLongOrNull()
            ?.takeIf { it > 1_000_000_000L }
            ?.times(1000L)
            ?: 0L

    /** 核对身份用的请求头 */
    fun header(): String = values.entries.joinToString("; ") { (name, value) -> "$name=$value" }

    fun toCredentials(): LoginCredentials = LoginCredentials(
        uid = uid,
        uidCkMd5 = values["DedeUserID__ckMd5"].orEmpty(),
        sid = values["sid"].orEmpty(),
        biliJct = biliJct,
        sessData = sessData,
        expiresAt = expiresAt,
    )

    /** 内容不进日志 */
    override fun toString(): String = "CookieInput(${values.size})"

    companion object {
        const val SESSDATA = "SESSDATA"
        const val DEDE_USER_ID = "DedeUserID"
        const val BILI_JCT = "bili_jct"

        val REQUIRED = listOf(SESSDATA, DEDE_USER_ID, BILI_JCT)

        private val KNOWN = (REQUIRED + listOf("DedeUserID__ckMd5", "sid", "buvid3", "buvid4", "b_nut"))
            .associateBy { it.lowercase() }

        private val json = Json { isLenient = true }

        /**
         * 认三种写法：请求头里的 `a=b; c=d`、浏览器插件导出的 JSON、`cookies.txt`。
         * 同一项出现多次时用最后一个。
         */
        fun parse(text: String): CookieInput {
            val source = text.trim()
            val pairs = parseJson(source) ?: parseText(source)
            val values = LinkedHashMap<String, String>()
            pairs.forEach { (name, value) ->
                val known = KNOWN[name.trim().lowercase()] ?: return@forEach
                val clean = value.trim().trim('"', '\'')
                // 换行和分号会拼出额外的请求头
                if (clean.isNotEmpty() && clean.none { it.isISOControl() || it == ';' || it == ' ' }) {
                    values[known] = clean
                }
            }
            return CookieInput(values)
        }

        private fun parseJson(text: String): List<Pair<String, String>>? {
            if (!text.startsWith("[") && !text.startsWith("{")) return null
            val element = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return null
            element.asArray()?.let { array ->
                return array.mapNotNull { it.asObject() }.map { it.text("name") to it.text("value") }
            }
            val root = element.asObject() ?: return null
            root["cookies"].asArray()?.let { array ->
                return array.mapNotNull { it.asObject() }.map { it.text("name") to it.text("value") }
            }
            return root.entries.map { (name, value) -> name to value.asText() }
        }

        private fun parseText(text: String): List<Pair<String, String>> =
            text.lineSequence().flatMap { line ->
                val columns = line.split('\t')
                if (columns.size >= 7) {
                    sequenceOf(columns[5] to columns[6])
                } else {
                    line.removePrefix("Cookie:").removePrefix("cookie:")
                        .splitToSequence(';')
                        .filter { '=' in it }
                        .map { it.substringBefore('=') to it.substringAfter('=') }
                }
            }.toList()
    }
}
