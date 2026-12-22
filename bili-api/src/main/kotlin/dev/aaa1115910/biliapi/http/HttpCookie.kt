package dev.aaa1115910.biliapi.http

import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders

/**
 * 只附加非空的 Cookie 字段，避免匿名请求带出 `SESSDATA=;`、`buvid3=;`
 * 或 `DedeUserID=null;` 这类无效 Cookie。为空时完全不设置请求头，
 * 交给 [dev.aaa1115910.biliapi.http.util.encApiSign] 按需补充 Web 指纹。
 */
internal fun HttpRequestBuilder.attachCookies(
    sessData: String? = null,
    biliJct: String? = null,
    buvid3: String? = null,
    dedeUserId: Long? = null,
    gaiaVtoken: String? = null,
) {
    val parts = buildList {
        sessData?.takeIf { it.isNotBlank() }?.let { add("SESSDATA=$it") }
        biliJct?.takeIf { it.isNotBlank() }?.let { add("bili_jct=$it") }
        buvid3?.takeIf { it.isNotBlank() }?.let { add("buvid3=$it") }
        dedeUserId?.takeIf { it > 0L }?.let { add("DedeUserID=$it") }
        gaiaVtoken?.takeIf { it.isNotBlank() }?.let { add("x-bili-gaia-vtoken=$it") }
    }
    if (parts.isNotEmpty()) header(HttpHeaders.Cookie, parts.joinToString("; "))
}
