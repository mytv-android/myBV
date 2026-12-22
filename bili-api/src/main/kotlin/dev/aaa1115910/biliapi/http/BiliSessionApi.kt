package dev.aaa1115910.biliapi.http

import dev.aaa1115910.biliapi.http.entity.AccountSwitchedException
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.http.plugins.BiliUserAgent
import dev.aaa1115910.biliapi.http.util.BiliDns
import dev.aaa1115910.biliapi.http.util.encApiSign
import dev.aaa1115910.biliapi.http.util.encAppUrl
import dev.aaa1115910.biliapi.http.util.encWbi
import dev.aaa1115910.biliapi.http.util.markAppRequest
import dev.aaa1115910.biliapi.http.util.skipAddBuvid3Cookie
import dev.aaa1115910.biliapi.repositories.AuthRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Parameters
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.core.annotation.Single
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException

/**
 * 新接口统一走这里：带登录态的读取、表单写入、JSON 写入和上传。
 *
 * 写操作的规矩（设计稿「写操作的规矩」一节）：
 * - 没登录直接抛 [BiliErrorKind.NotLoggedIn]，请求不发出；
 * - [WriteAccount] 记住发起时的账号，发出前再核对一次，不一致抛 [AccountSwitchedException]；
 * - 写请求从不自动重试；发出后没拿到结果归为 [BiliErrorKind.Unknown]，由界面请用户先核对；
 * - 服务端错误码归类成 [BiliErrorKind]。
 */
@Single
class BiliSessionApi(private val authRepository: AuthRepository) {
    companion object {
        const val API = "https://api.bilibili.com"
        const val APP = "https://app.bilibili.com"
        const val LIVE = "https://api.live.bilibili.com"
        const val VC = "https://api.vc.bilibili.com"
        const val PASSPORT = "https://passport.bilibili.com"
        const val MESSAGE = "https://message.bilibili.com"
        const val SPACE = "https://space.bilibili.com"

        val json = Json {
            coerceInputValues = true
            ignoreUnknownKeys = true
            isLenient = true
            explicitNulls = false
        }
    }

    private val client: HttpClient by lazy {
        HttpClient(OkHttp) {
            expectSuccess = false
            engine { config { dns(BiliDns) } }
            BiliUserAgent()
            install(ContentEncoding) {
                deflate(1.0F)
                gzip(0.9F)
            }
            install(HttpRequestRetry) {
                // 只重试读取；写请求重放会造成重复评论、重复投币
                retryOnExceptionIf(maxRetries = 2) { request, _ -> request.method == HttpMethod.Get }
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 20_000L
                connectTimeoutMillis = 10_000L
                socketTimeoutMillis = 20_000L
            }
        }.apply { encApiSign() }
    }

    val isLoggedIn: Boolean get() = !authRepository.sessionData.isNullOrBlank()

    val mid: Long get() = authRepository.mid ?: 0L

    val hasAccessToken: Boolean get() = !authRepository.accessToken.isNullOrBlank()

    val csrf: String get() = authRepository.biliJct.orEmpty()

    /** 记住当前账号。没登录时抛 [BiliErrorKind.NotLoggedIn]。 */
    fun writeAccount(): WriteAccount {
        if (!isLoggedIn || csrf.isBlank()) throw notLoggedIn()
        return WriteAccount(mid)
    }

    private fun notLoggedIn() = BiliApiException(-101, "请先登录", BiliErrorKind.NotLoggedIn)

    private fun checkAccount(account: WriteAccount?) {
        if (!isLoggedIn || csrf.isBlank()) throw notLoggedIn()
        if (account != null && account.mid != mid) throw AccountSwitchedException()
    }

    // ---------- 读取 ----------

    /**
     * GET，返回 `data`（或 `result`）。
     *
     * @param login 需要登录：没登录直接抛异常
     * @param anonymous 不带登录 Cookie（核对评论是否公开时用）
     * @param wbi 路径里没有 wbi 字样但需要 WBI 签名时传 true
     * @param app 按 App 端规则签名（自动带 access_key 和公共参数）
     * @param bare 不带任何 Cookie，连自动附加的设备标识也不带（未登录搜索带上它反而会被风控）
     */
    suspend fun get(
        path: String,
        params: Map<String, Any?> = emptyMap(),
        host: String = API,
        login: Boolean = false,
        anonymous: Boolean = false,
        wbi: Boolean = false,
        app: Boolean = false,
        referer: String = "https://www.bilibili.com/",
        bare: Boolean = false,
    ): JsonElement {
        if (login && !isLoggedIn) throw notLoggedIn()
        return execute(write = false) {
            method = HttpMethod.Get
            url(host + path)
            params.forEach { (key, value) -> value?.let { parameter(key, it.toString()) } }
            header(HttpHeaders.Referrer, referer)
            if (bare) {
                skipAddBuvid3Cookie()
            } else if (app) {
                markAppRequest()
            } else if (!anonymous) {
                attachSession()
            }
            if (wbi && !path.contains("wbi")) encWbi()
        }
    }

    /** 同 [get]，直接解析成 [T]。 */
    suspend inline fun <reified T> fetch(
        path: String,
        params: Map<String, Any?> = emptyMap(),
        host: String = API,
        login: Boolean = false,
        anonymous: Boolean = false,
        wbi: Boolean = false,
        app: Boolean = false,
        referer: String = "https://www.bilibili.com/",
    ): T = json.decodeFromJsonElement(get(path, params, host, login, anonymous, wbi, app, referer))

    // ---------- 写入 ----------

    /**
     * POST 表单。自动带 Cookie 和 csrf；[host] 是直播域时同时带 csrf_token。
     *
     * @param account 用户打开输入框 / 按下按钮时的账号，中途换号会取消
     * @param query 放在 URL 上的参数
     * @param wbi 给 [query] 加 WBI 签名
     */
    suspend fun postForm(
        path: String,
        form: Map<String, Any?> = emptyMap(),
        host: String = API,
        account: WriteAccount? = null,
        query: Map<String, Any?> = emptyMap(),
        wbi: Boolean = false,
        app: Boolean = false,
        referer: String = "https://www.bilibili.com/",
    ): JsonElement {
        checkAccount(account)
        return execute(write = true) {
            method = HttpMethod.Post
            url(host + path)
            query.forEach { (key, value) -> value?.let { parameter(key, it.toString()) } }
            header(HttpHeaders.Referrer, referer)
            header(HttpHeaders.Origin, referer.trimEnd('/'))
            if (app) markAppRequest() else attachSession()
            setBody(FormDataContent(Parameters.build {
                form.forEach { (key, value) -> value?.let { append(key, it.toString()) } }
                if (!app) {
                    append("csrf", csrf)
                    if (host == LIVE || host == VC) append("csrf_token", csrf)
                }
            }))
            if (wbi && !path.contains("wbi")) encWbi()
        }
    }

    /** POST JSON，csrf 放在 query（动态类写接口）。 */
    suspend fun postJson(
        path: String,
        body: JsonElement,
        host: String = API,
        account: WriteAccount? = null,
        query: Map<String, Any?> = emptyMap(),
        wbi: Boolean = false,
        app: Boolean = false,
        referer: String = "https://www.bilibili.com/",
    ): JsonElement {
        checkAccount(account)
        return execute(write = true) {
            method = HttpMethod.Post
            url(host + path)
            query.forEach { (key, value) -> value?.let { parameter(key, it.toString()) } }
            header(HttpHeaders.Referrer, referer)
            header(HttpHeaders.Origin, referer.trimEnd('/'))
            if (app) {
                markAppRequest()
                encAppUrl()
            } else {
                parameter("csrf", csrf)
                attachSession()
            }
            setBody(TextContent(body.toString(), ContentType.Application.Json))
            if (wbi) encWbi()
        }
    }

    /** 上传一个文件（multipart）。[fileField] 是文件字段名，其余字段放 [form]。 */
    suspend fun upload(
        path: String,
        fileField: String,
        fileName: String,
        bytes: ByteArray,
        mimeType: String,
        form: Map<String, Any?> = emptyMap(),
        host: String = API,
        account: WriteAccount? = null,
        referer: String = "https://www.bilibili.com/",
    ): JsonElement {
        checkAccount(account)
        return execute(write = true) {
            method = HttpMethod.Post
            url(host + path)
            header(HttpHeaders.Referrer, referer)
            header(HttpHeaders.Origin, referer.trimEnd('/'))
            attachSession()
            setBody(MultiPartFormDataContent(formData {
                append(fileField, bytes, Headers.build {
                    append(HttpHeaders.ContentType, mimeType)
                    append(HttpHeaders.ContentDisposition, "filename=\"${fileName.replace("\"", "")}\"")
                })
                form.forEach { (key, value) -> value?.let { append(key, it.toString()) } }
                append("csrf", csrf)
            }))
        }
    }

    // ---------- 内部 ----------

    private fun HttpRequestBuilder.attachSession() = attachCookies(
        sessData = authRepository.sessionData,
        biliJct = authRepository.biliJct,
        buvid3 = authRepository.buvid3,
        dedeUserId = authRepository.mid,
        gaiaVtoken = authRepository.gaiaVtoken,
    )

    private suspend fun execute(
        write: Boolean,
        block: suspend HttpRequestBuilder.() -> Unit,
    ): JsonElement {
        val builder = HttpRequestBuilder().apply { block() }
        val response: HttpResponse
        val text: String
        try {
            response = client.request(builder)
            text = response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw networkError(e, write)
        }
        return parse(response.status.value, text, write)
    }

    private fun networkError(e: Exception, write: Boolean): BiliApiException {
        val notSent = generateSequence<Throwable>(e) { it.cause }.any {
            it is UnknownHostException || it is ConnectException || it is NoRouteToHostException
        }
        return when {
            notSent -> BiliApiException(0, "网络连不上，请检查后再试", BiliErrorKind.Network, cause = e)
            write -> BiliApiException(
                0, "没有收到结果，请先核对有没有成功，再决定要不要重发", BiliErrorKind.Unknown, cause = e
            )
            else -> BiliApiException(0, "网络超时，请重试", BiliErrorKind.Network, cause = e)
        }
    }

    private fun parse(status: Int, text: String, write: Boolean): JsonElement {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
        if (root == null) {
            if (status == 412 || status == 429) {
                throw BiliApiException(status, "请求太频繁，请稍后再试", BiliErrorKind.RateLimited)
            }
            throw BiliApiException(
                status,
                if (write) "没有收到结果，请先核对有没有成功，再决定要不要重发" else "服务器返回异常（$status）",
                if (write) BiliErrorKind.Unknown else BiliErrorKind.Server,
            )
        }
        val code = root["code"]?.jsonPrimitive?.intOrNull ?: 0
        val message = sequenceOf("message", "msg")
            .mapNotNull { key -> runCatching { root[key]?.jsonPrimitive?.contentOrNull }.getOrNull() }
            // 有的错误只把错误码又写了一遍（“-352”），给人看没有意义
            .firstOrNull { it.isNotBlank() && it.toIntOrNull() == null && it != "ok" }
            .orEmpty()
        val data = root["data"]?.takeUnless { it is JsonNull }
            ?: root["result"]?.takeUnless { it is JsonNull }
        val voucher = (data as? JsonObject)?.get("v_voucher")
            ?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
        if (voucher != null) {
            throw BiliApiException(code, "需要完成人机验证", BiliErrorKind.Captcha, vVoucher = voucher)
        }
        if (code != 0) {
            val kind = BiliApiException.kindOf(code)
            throw BiliApiException(code, message.ifBlank { defaultMessage(kind, code) }, kind)
        }
        // 直播弹幕被拦时 code 仍是 0，只在 message 里写 f（平台过滤）或 k（主播设的屏蔽词）
        if (write && (message == "f" || message == "k")) {
            throw BiliApiException(
                0,
                if (message == "f") "内容被系统拦截，请修改后再发" else "内容含有主播设置的屏蔽词",
                BiliErrorKind.ContentBlocked,
            )
        }
        return data ?: JsonObject(emptyMap())
    }

    private fun defaultMessage(kind: BiliErrorKind, code: Int): String = when (kind) {
        BiliErrorKind.NotLoggedIn -> "登录已失效，请重新登录"
        BiliErrorKind.RateLimited -> "操作太频繁，请稍后再试"
        BiliErrorKind.Banned -> "账号被限制，暂时不能这样做"
        BiliErrorKind.ContentBlocked -> "内容被拦截，请修改后再发"
        BiliErrorKind.Forbidden -> "没有权限"
        BiliErrorKind.Captcha -> "服务器要求验证，请稍后再试"
        BiliErrorKind.NotFound -> "内容不存在或已删除"
        else -> "操作失败（$code）"
    }
}

/** 发起写操作时的账号，由 [BiliSessionApi.writeAccount] 取得，随草稿一起保存。 */
@JvmInline
value class WriteAccount(val mid: Long)
