package dev.aaa1115910.biliapi.http

import dev.aaa1115910.biliapi.entity.login.LoginChallengeResult
import dev.aaa1115910.biliapi.entity.login.PhoneCheckTicket
import dev.aaa1115910.biliapi.http.plugins.BiliUserAgent
import dev.aaa1115910.biliapi.http.util.AppRequestContext
import dev.aaa1115910.biliapi.http.util.BiliAppConf
import dev.aaa1115910.biliapi.http.util.BiliCustomParams
import dev.aaa1115910.biliapi.http.util.BiliDns
import dev.aaa1115910.biliapi.http.util.encApiSign
import dev.aaa1115910.biliapi.http.util.encAppUrl
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.ParametersBuilder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder

/**
 * 登录、二次验证和账号安全接口。
 *
 * 只返回原始 JSON，由 [dev.aaa1115910.biliapi.repositories.LoginRepository] 解析。
 * 请求和响应都带凭证，这里不打印任何内容，也不自动重试。
 */
internal object PassportLoginApi {
    private const val HOST = "https://passport.bilibili.com"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** 表单请求用它：自动补公共参数并签名 */
    private val signedClient: HttpClient by lazy {
        createClient().apply { encApiSign() }
    }

    /** 带 csrf 的查询用它：签名拦截器会把 GET 地址打进日志，这里手动签 */
    private val quietClient: HttpClient by lazy { createClient() }

    private fun createClient() = HttpClient(OkHttp) {
        // 仅 IPv4 时过滤 AAAA 记录
        engine { config { dns(BiliDns) } }
        BiliUserAgent()
        install(ContentEncoding) {
            deflate(1.0F)
            gzip(0.9F)
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 20_000L
            connectTimeoutMillis = 10_000L
            socketTimeoutMillis = 20_000L
        }
    }

    private suspend fun HttpResponse.asJson(): JsonObject =
        json.parseToJsonElement(bodyAsText()) as? JsonObject
            ?: throw IllegalStateException("哔哩哔哩返回了看不懂的内容，请稍后再试")

    private suspend fun getPublic(
        path: String,
        params: Map<String, String> = emptyMap(),
    ): JsonObject = signedClient.get("$HOST$path") {
        params.forEach { (key, value) -> parameter(key, value) }
    }.asJson()

    private suspend fun postForm(
        path: String,
        referer: String? = null,
        cookie: String? = null,
        build: ParametersBuilder.() -> Unit,
    ): JsonObject = signedClient.post("$HOST$path") {
        referer?.let { header(HttpHeaders.Referrer, it) }
        cookie?.let { header(HttpHeaders.Cookie, it) }
        setBody(FormDataContent(Parameters.build(build)))
    }.asJson()

    private val buvid: String get() = AppRequestContext.buvidProvider().orEmpty()

    /** 登录接口要的设备信息 */
    private fun ParametersBuilder.appendDevice() {
        val id = AppRequestContext.deviceId?.takeIf { it.isNotBlank() } ?: buvid
        append("bili_local_id", id)
        append("buvid", buvid)
        append("device", "phone")
        append("device_id", id)
        append("device_name", BiliAppConf.model)
        append("device_platform", "Android${BiliAppConf.osVersion}${BiliAppConf.brand}")
        append("local_id", buvid)
    }

    private fun ParametersBuilder.appendCaptcha(result: LoginChallengeResult?) {
        result ?: return
        append("recaptcha_token", result.token)
        append("gee_challenge", result.challenge)
        append("gee_validate", result.validate)
        append("gee_seccode", result.seccode)
    }

    /** 国家和地区的电话区号 */
    suspend fun countries(): JsonObject = getPublic("/x/passport-login/web/country")

    /** 加密密码用的公钥和盐，盐 20 秒内有效 */
    suspend fun passwordKey(): JsonObject = getPublic("/x/passport-login/web/key")

    suspend fun loginByPassword(
        username: String,
        encryptedPassword: String,
        dt: String,
        captcha: LoginChallengeResult?,
    ): JsonObject = postForm("/x/passport-login/oauth2/login") {
        appendDevice()
        appendCaptcha(captcha)
        append("username", username)
        append("password", encryptedPassword)
        append("dt", encoded(dt))
        append("permission", "ALL")
        append("from_pv", "main.homepage.avatar-nologin.all.click")
        append("from_url", encoded("bilibili://pegasus/promo"))
    }

    suspend fun sendSms(
        countryCode: String,
        phone: String,
        sessionId: String,
        captcha: LoginChallengeResult?,
    ): JsonObject = postForm("/x/passport-login/sms/send") {
        appendCaptcha(captcha)
        append("cid", countryCode)
        append("tel", phone)
        append("login_session_id", sessionId)
        append("channel", BiliAppConf.CHANNEL)
        append("buvid", buvid)
        append("local_id", buvid)
        append("statistics", BiliCustomParams.statistics())
    }

    suspend fun loginBySms(
        countryCode: String,
        phone: String,
        sessionId: String,
        code: String,
        captchaKey: String,
        dt: String?,
        captcha: LoginChallengeResult?,
    ): JsonObject = postForm("/x/passport-login/login/sms") {
        appendDevice()
        appendCaptcha(captcha)
        append("cid", countryCode)
        append("tel", phone)
        append("login_session_id", sessionId)
        append("code", code)
        append("captcha_key", captchaKey)
        dt?.let { append("dt", encoded(it)) }
        append("from_pv", "main.my-information.my-login.0.click")
        append("from_url", encoded("bilibili://user_center/mine"))
    }

    /** 二次验证：打码的手机号和能不能用手机验证 */
    suspend fun phoneCheckInfo(ticket: PhoneCheckTicket): JsonObject =
        getPublic("/x/safecenter/user/info", mapOf("tmp_code" to ticket.tmpToken))

    /** 二次验证：发短信之前要做的极验 */
    suspend fun phoneCheckCaptcha(): JsonObject =
        postForm("/x/safecenter/captcha/pre") { append("disable_rcmd", "0") }

    suspend fun phoneCheckSendSms(
        ticket: PhoneCheckTicket,
        captcha: LoginChallengeResult,
    ): JsonObject = postForm("/x/safecenter/common/sms/send", referer = ticket.url) {
        appendCaptcha(captcha)
        append("sms_type", "loginTelCheck")
        append("tmp_code", ticket.tmpToken)
    }

    suspend fun phoneCheckVerify(
        ticket: PhoneCheckTicket,
        code: String,
        captchaKey: String,
    ): JsonObject = postForm("/x/safecenter/login/tel/verify", referer = ticket.url) {
        append("type", "loginTelCheck")
        append("code", code)
        append("tmp_code", ticket.tmpToken)
        append("request_id", ticket.requestId)
        append("source", ticket.source)
        append("captcha_key", captchaKey)
    }

    /** 二次验证通过后，用授权码换登录凭证 */
    suspend fun exchangeCode(code: String): JsonObject =
        postForm("/x/passport-login/oauth2/access_token") {
            append("code", code)
            append("grant_type", "authorization_code")
            append("buvid", buvid)
            append("local_id", buvid)
        }

    /** 登录过的设备 */
    suspend fun loginDevices(cookie: String, csrf: String, accessToken: String): JsonObject =
        quietClient.get("$HOST/x/safecenter/user_login_devices") {
            header(HttpHeaders.Cookie, cookie)
            parameter("local_id", buvid)
            parameter("buvid", buvid)
            parameter("device_name", BiliAppConf.PLATFORM)
            parameter("device_platform", BiliAppConf.PLATFORM)
            parameter("csrf", csrf)
            if (accessToken.isNotBlank()) parameter("access_key", accessToken)
            encAppUrl()
        }.asJson()

    /** 让网页登录态失效 */
    suspend fun exitWebLogin(cookie: String, csrf: String): JsonObject =
        quietClient.post("$HOST/login/exit/v2") {
            header(HttpHeaders.Cookie, cookie)
            header(HttpHeaders.Referrer, "https://www.bilibili.com/")
            setBody(FormDataContent(Parameters.build { append("biliCSRF", csrf) }))
        }.asJson()

    /** 用一组 Cookie 查登录状态，核对它属于哪个账号 */
    suspend fun nav(cookie: String): JsonObject =
        quietClient.get("https://api.bilibili.com/x/web-interface/nav") {
            header(HttpHeaders.Cookie, cookie)
            header(HttpHeaders.Referrer, "https://www.bilibili.com/")
        }.asJson()

    /** 官方客户端对这几个字段会先编码一次再放进表单 */
    private fun encoded(value: String): String = URLEncoder.encode(value, "UTF-8")
}
