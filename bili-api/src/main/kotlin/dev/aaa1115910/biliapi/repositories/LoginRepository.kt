package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.login.CookieInput
import dev.aaa1115910.biliapi.entity.login.CookieOwner
import dev.aaa1115910.biliapi.entity.login.CountryCode
import dev.aaa1115910.biliapi.entity.login.LoginChallenge
import dev.aaa1115910.biliapi.entity.login.LoginChallengeResult
import dev.aaa1115910.biliapi.entity.login.LoginCredentials
import dev.aaa1115910.biliapi.entity.login.LoginDevice
import dev.aaa1115910.biliapi.entity.login.LoginOutcome
import dev.aaa1115910.biliapi.entity.login.PhoneCheckInfo
import dev.aaa1115910.biliapi.entity.login.PhoneCheckTicket
import dev.aaa1115910.biliapi.entity.login.QrLoginData
import dev.aaa1115910.biliapi.entity.login.QrLoginResult
import dev.aaa1115910.biliapi.entity.login.QrLoginState
import dev.aaa1115910.biliapi.entity.login.SmsSendOutcome
import dev.aaa1115910.biliapi.entity.login.WebCookies
import dev.aaa1115910.biliapi.http.BiliPassportHttpApi
import dev.aaa1115910.biliapi.http.PassportLoginApi
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.util.BiliAppConf
import dev.aaa1115910.biliapi.util.child
import dev.aaa1115910.biliapi.util.flag
import dev.aaa1115910.biliapi.util.imageUrl
import dev.aaa1115910.biliapi.util.int
import dev.aaa1115910.biliapi.util.items
import dev.aaa1115910.biliapi.util.long
import dev.aaa1115910.biliapi.util.text
import io.ktor.util.date.toJvmDate
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import org.koin.core.annotation.Single
import java.net.URLDecoder
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Date
import java.util.UUID
import javax.crypto.Cipher
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Single
class LoginRepository {
    /**
     * 请求扫码登录的二维码，仅支持 Http 接口使用
     */
    suspend fun requestWebQrLogin(): QrLoginData {
        val response = BiliPassportHttpApi.getWebQRUrl().getResponseData()
        return QrLoginData(
            url = response.url,
            key = response.qrcodeKey
        )
    }

    /**
     * 检查扫码登录情况
     *
     * @param qrcodeKey 二维码内容
     */
    suspend fun checkWebQrLoginState(qrcodeKey: String): QrLoginResult {
        val (response, cookies) = BiliPassportHttpApi.loginWithWebQR(qrcodeKey)
        val responseData = response.getResponseData()
        var resultCookies: WebCookies? = null
        val resultState = when (responseData.code) {
            0 -> {
                resultCookies = WebCookies(
                    dedeUserId = cookies.find { it.name == "DedeUserID" }?.value?.toLong()
                        ?: throw IllegalArgumentException("Cookie DedeUserID not found"),
                    dedeUserIdCkMd5 = cookies.find { it.name == "DedeUserID__ckMd5" }?.value
                        .orEmpty(),
                    sid = cookies.find { it.name == "sid" }?.value.orEmpty(),
                    biliJct = cookies.find { it.name == "bili_jct" }?.value
                        ?: throw IllegalArgumentException("Cookie bili_jct not found"),
                    sessData = cookies.find { it.name == "SESSDATA" }?.value
                        ?: throw IllegalArgumentException("Cookie SESSDATA not found"),
                    expiredDate = cookies.find { it.name == "SESSDATA" }?.expires?.toJvmDate()
                        ?: Date(0L)
                )
                QrLoginState.Success
            }

            86101 -> QrLoginState.WaitingForScan
            86090 -> QrLoginState.WaitingForConfirm
            86038 -> QrLoginState.Expired
            else -> QrLoginState.Unknown
        }
        return QrLoginResult(
            state = resultState,
            accessToken = null,
            refreshToken = null,
            cookies = resultCookies
        )
    }

    /**
     * 请求扫码登录的二维码，支持 Http+gRPC 接口使用
     */
    suspend fun requestAppQrLogin(buvid: String = ""): QrLoginData {
        val localId = buvid.ifBlank { "0" }
        val response = BiliPassportHttpApi.getAppQRUrl(
            localId = localId,
            ts = (System.currentTimeMillis() / 1000).toInt(),
            mobiApp = BiliAppConf.MOBI_APP,
            buvid = buvid
        ).getResponseData()
        return QrLoginData(
            url = response.url,
            key = response.authCode
        )
    }

    /**
     * 检查扫码登录情况
     *
     * @param authCode 二维码内容
     */
    suspend fun checkAppQrLoginState(authCode: String, buvid: String = ""): QrLoginResult {
        val localId = buvid.ifBlank { "0" }
        val response = BiliPassportHttpApi.loginWithAppQR(
            authCode = authCode,
            localId = localId,
            ts = (System.currentTimeMillis() / 1000).toInt(),
            buvid = buvid
        )
        var resultCookies: WebCookies? = null
        var accessTokenExpiresAt: Long? = null
        val resultState = when (response.code) {
            0 -> {
                val data = response.getResponseData()
                resultCookies = WebCookies(
                    dedeUserId = data.cookieInfo.cookies.find { it.name == "DedeUserID" }?.value?.toLong()
                        ?: throw IllegalArgumentException("Cookie DedeUserID not found"),
                    dedeUserIdCkMd5 = data.cookieInfo.cookies.find { it.name == "DedeUserID__ckMd5" }?.value
                        ?: throw IllegalArgumentException("Cookie DedeUserID__ckMd5 not found"),
                    sid = data.cookieInfo.cookies.find { it.name == "sid" }?.value
                        ?: throw IllegalArgumentException("Cookie sid not found"),
                    biliJct = data.cookieInfo.cookies.find { it.name == "bili_jct" }?.value
                        ?: throw IllegalArgumentException("Cookie bili_jct not found"),
                    sessData = data.cookieInfo.cookies.find { it.name == "SESSDATA" }?.value
                        ?: throw IllegalArgumentException("Cookie SESSDATA not found"),
                    expiredDate = Date(data.cookieInfo.cookies.first().expires * 1000L)
                )
                val expiresIn = data.tokenInfo?.expiresIn?.takeIf { it > 0 }
                    ?: data.expiresIn.takeIf { it > 0 }
                if (expiresIn != null) {
                    accessTokenExpiresAt = System.currentTimeMillis() + expiresIn * 1000L
                }
                QrLoginState.Success
            }

            86039 -> QrLoginState.WaitingForScan
            86090 -> QrLoginState.WaitingForConfirm
            86038 -> QrLoginState.Expired
            else -> QrLoginState.Unknown
        }
        return QrLoginResult(
            state = resultState,
            accessToken = response.data?.accessToken ?: response.data?.tokenInfo?.accessToken,
            refreshToken = response.data?.refreshToken ?: response.data?.tokenInfo?.refreshToken,
            accessTokenExpiresAt = accessTokenExpiresAt,
            cookies = resultCookies
        )
    }

    /** 国家和地区的电话区号，常用的排在前面 */
    suspend fun countries(): List<CountryCode> {
        val data = PassportLoginApi.countries().data()
        val default = data.child("default")?.toCountry()
        val all = data.items("list").mapNotNull { it.toCountry() }
        return (listOfNotNull(default) + all).distinctBy { it.id }
    }

    fun generateLoginSessionId() = UUID.randomUUID().toString().replace("-", "")

    /**
     * 发送登录验证码
     *
     * @param captcha 上一次返回 [SmsSendOutcome.NeedCaptcha] 之后做完的极验结果
     */
    suspend fun sendSms(
        countryCode: String,
        phone: String,
        sessionId: String,
        captcha: LoginChallengeResult? = null,
    ): SmsSendOutcome {
        val response = PassportLoginApi.sendSms(countryCode, phone, sessionId, captcha)
        val data = response.child("data")
        challengeOf(response)?.let { return SmsSendOutcome.NeedCaptcha(it) }
        response.requireOk()
        val key = data?.text("captcha_key").orEmpty()
        if (key.isBlank()) throw IllegalStateException("哔哩哔哩没有发出验证码，请稍后再试")
        return SmsSendOutcome.Sent(key)
    }

    suspend fun loginBySms(
        countryCode: String,
        phone: String,
        sessionId: String,
        code: String,
        captchaKey: String,
        captcha: LoginChallengeResult? = null,
    ): LoginOutcome {
        // dt 只是一段随机串的密文，拿不到公钥时不带它也能登录
        val dt = runCatching { encrypt(passwordKey().second, randomText()) }.getOrNull()
        return PassportLoginApi.loginBySms(
            countryCode = countryCode,
            phone = phone,
            sessionId = sessionId,
            code = code,
            captchaKey = captchaKey,
            dt = dt,
            captcha = captcha,
        ).toOutcome()
    }

    /** 密码只在这里用服务端给的公钥加密一次，不保存也不打印 */
    suspend fun loginByPassword(
        username: String,
        password: String,
        captcha: LoginChallengeResult? = null,
    ): LoginOutcome {
        val (salt, publicKey) = passwordKey()
        return PassportLoginApi.loginByPassword(
            username = username,
            encryptedPassword = encrypt(publicKey, salt + password),
            dt = encrypt(publicKey, randomText()),
            captcha = captcha,
        ).toOutcome()
    }

    /** 返回密码要加的盐和公钥 */
    private suspend fun passwordKey(): Pair<String, String> {
        val data = PassportLoginApi.passwordKey().data()
        val key = data.text("key")
        if (key.isBlank()) throw IllegalStateException("没有拿到登录公钥，请稍后再试")
        return data.text("hash") to key
    }

    suspend fun phoneCheckInfo(ticket: PhoneCheckTicket): PhoneCheckInfo {
        val info = PassportLoginApi.phoneCheckInfo(ticket).data().child("account_info")
        return PhoneCheckInfo(
            maskedPhone = info?.text("hide_tel").orEmpty(),
            supported = info?.flag("tel_verify") == true,
        )
    }

    suspend fun phoneCheckCaptcha(): LoginChallenge {
        val data = PassportLoginApi.phoneCheckCaptcha().data()
        return LoginChallenge(
            token = data.text("recaptcha_token"),
            gt = data.text("gee_gt"),
            challenge = data.text("gee_challenge"),
        ).also {
            if (it.gt.isBlank() || it.challenge.isBlank()) {
                throw IllegalStateException("没有拿到人机验证，请换一种登录方式")
            }
        }
    }

    /** @return 提交验证码时要带的 captcha_key */
    suspend fun phoneCheckSendSms(
        ticket: PhoneCheckTicket,
        captcha: LoginChallengeResult,
    ): String = PassportLoginApi.phoneCheckSendSms(ticket, captcha).data()
        .text("captcha_key")
        .ifBlank { throw IllegalStateException("哔哩哔哩没有发出验证码，请稍后再试") }

    suspend fun phoneCheckLogin(
        ticket: PhoneCheckTicket,
        code: String,
        captchaKey: String,
    ): LoginOutcome {
        val authCode = PassportLoginApi.phoneCheckVerify(ticket, code, captchaKey).data()
            .text("code")
            .ifBlank { throw IllegalStateException("验证没有通过，请重新获取验证码") }
        return PassportLoginApi.exchangeCode(authCode).toOutcome()
    }

    /**
     * 核对一组 Cookie 是不是有效，返回它属于谁。
     *
     * 返回 null 表示哔哩哔哩认为没有登录。
     */
    suspend fun checkCookie(input: CookieInput): CookieOwner? {
        val response = PassportLoginApi.nav(input.header())
        if (response.int("code") == -101) return null
        val data = response.data()
        if (!data.flag("isLogin")) return null
        return CookieOwner(
            uid = data.long("mid"),
            name = data.text("uname"),
            avatar = imageUrl(data.text("face")),
        )
    }

    suspend fun loginDevices(credentials: LoginCredentials): List<LoginDevice> {
        val data = PassportLoginApi.loginDevices(
            cookie = credentials.cookieHeader(),
            csrf = credentials.biliJct,
            accessToken = credentials.accessToken,
        ).data()
        return data.items("devices").ifEmpty { data.items("list") }.map { item ->
            LoginDevice(
                name = item.text("device_name"),
                lastLogin = item.text("latest_login_at"),
                source = item.text("source"),
                current = item.flag("is_current_device"),
            )
        }
    }

    /** 退出服务端登录：App 授权和网页登录态都注销，任意一个失败都会抛出 */
    suspend fun signOut(credentials: LoginCredentials) {
        var failure: Throwable? = null
        if (credentials.accessToken.isNotBlank()) {
            runCatching {
                val response = BiliPassportHttpApi.revoke(
                    accessKey = credentials.accessToken,
                    mid = credentials.uid,
                    session = credentials.sessData,
                )
                // -101 表示这份授权本来就已经失效
                if (response.code != 0 && response.code != -101) {
                    throw BiliApiException(response.code, response.message)
                }
            }.onFailure {
                if (it is CancellationException) throw it
                failure = it
            }
        }
        if (credentials.sessData.isNotBlank() && credentials.biliJct.isNotBlank()) {
            runCatching {
                val response =
                    PassportLoginApi.exitWebLogin(credentials.cookieHeader(), credentials.biliJct)
                if (response.int("code") != -101) response.requireOk()
            }.onFailure {
                if (it is CancellationException) throw it
                failure = failure ?: it
            }
        }
        failure?.let { throw it }
    }

    private fun JsonObject.requireOk() {
        val code = int("code")
        if (code != 0) {
            throw BiliApiException(
                code = code,
                message = text("message").ifBlank { "哔哩哔哩返回错误 $code" },
            )
        }
    }

    private fun JsonObject.data(): JsonObject {
        requireOk()
        return child("data") ?: throw IllegalStateException("哔哩哔哩没有返回数据，请稍后再试")
    }

    private fun JsonObject.toCountry(): CountryCode? {
        val code = text("country_code").ifBlank { text("country_id") }
        val name = text("cname")
        return if (code.isBlank() || name.isBlank()) null else CountryCode(int("id"), code, name)
    }

    private fun JsonObject.toOutcome(): LoginOutcome {
        challengeOf(this)?.let { return LoginOutcome.NeedCaptcha(it) }
        val data = data()
        if (data.int("status") == 2) {
            val url = data.text("url")
            val query = queryOf(url)
            val token = query["tmp_token"].orEmpty()
            if (token.isBlank()) {
                throw IllegalStateException(
                    data.text("message").ifBlank { "这次登录有风险，请换一种登录方式" }
                )
            }
            return LoginOutcome.NeedPhone(
                PhoneCheckTicket(
                    url = url,
                    tmpToken = token,
                    requestId = query["request_id"].orEmpty(),
                    source = query["source"].orEmpty().ifBlank { "risk" },
                )
            )
        }
        return LoginOutcome.Success(credentialsOf(data))
    }

    /** 文档 §6.4：access_key 续期；返回新的 token 对和可选的到期时间。 */
    suspend fun refreshAccessToken(
        accessKey: String,
        refreshToken: String
    ): RefreshedToken? {
        if (accessKey.isBlank() || refreshToken.isBlank()) return null
        val data = BiliPassportHttpApi.refreshToken(
            accessKey = accessKey,
            refreshToken = refreshToken
        ).getResponseData()
        val tokenInfo = data.tokenInfo
        val newAccess = data.accessToken ?: tokenInfo?.accessToken ?: return null
        val newRefresh = data.refreshToken ?: tokenInfo?.refreshToken ?: refreshToken
        val expiresIn = tokenInfo?.expiresIn?.takeIf { it > 0 } ?: data.expiresIn?.takeIf { it > 0 }
        return RefreshedToken(
            accessKey = newAccess,
            refreshToken = newRefresh,
            expiresAt = expiresIn?.let { System.currentTimeMillis() + it * 1000L },
        )
    }

    companion object {
        /** 从登录接口的 data 里取出凭证；缺关键字段或两处 UID 对不上时抛出 */
        internal fun credentialsOf(data: JsonObject): LoginCredentials {
            val token = data.child("token_info")
            val cookies = data.child("cookie_info")?.items("cookies").orEmpty()
                .associateBy { it.text("name") }

            fun cookie(name: String) = cookies[name]?.text("value").orEmpty()

            val uid = cookie("DedeUserID").toLongOrNull() ?: 0L
            val tokenUid = token?.long("mid") ?: 0L
            val sessData = cookie("SESSDATA")
            val biliJct = cookie("bili_jct")
            if (uid <= 0L || sessData.isBlank() || biliJct.isBlank()) {
                throw IllegalStateException("哔哩哔哩没有返回登录信息，请换一种登录方式")
            }
            if (tokenUid > 0L && tokenUid != uid) {
                throw IllegalStateException("返回的登录信息前后不一致，没有保存，请重新登录")
            }
            val expiresIn = token?.long("expires_in") ?: 0L
            val now = System.currentTimeMillis()
            return LoginCredentials(
                uid = uid,
                uidCkMd5 = cookie("DedeUserID__ckMd5"),
                sid = cookie("sid"),
                biliJct = biliJct,
                sessData = sessData,
                accessToken = token?.text("access_token").orEmpty(),
                refreshToken = token?.text("refresh_token").orEmpty(),
                expiresAt = when {
                    expiresIn > 0L -> now + expiresIn * 1000L
                    else -> (cookies["SESSDATA"]?.long("expires") ?: 0L) * 1000L
                },
            )
        }

        /** 需要极验时，参数藏在返回的地址里：短信是 recaptcha_url，密码是 -105 的 url */
        internal fun challengeOf(response: JsonObject): LoginChallenge? {
            val data = response.child("data") ?: return null
            val url = data.text("recaptcha_url").ifBlank {
                if (response.int("code") == -105) data.text("url") else ""
            }
            if (url.isBlank()) return null
            val query = queryOf(url)
            val gt = query["gee_gt"].orEmpty()
            val challenge = query["gee_challenge"].orEmpty()
            if (gt.isBlank() || challenge.isBlank()) return null
            return LoginChallenge(query["recaptcha_token"].orEmpty(), gt, challenge)
        }

        private fun queryOf(url: String): Map<String, String> = url
            .substringAfter('?', "")
            .substringBefore('#')
            .split('&')
            .filter { '=' in it }
            .associate {
                it.substringBefore('=') to
                    runCatching { URLDecoder.decode(it.substringAfter('='), "UTF-8") }
                        .getOrDefault("")
            }

        /** @param pem 服务端给的 PEM 公钥 */
        @OptIn(ExperimentalEncodingApi::class)
        internal fun encrypt(pem: String, text: String): String {
            val body = pem.lineSequence()
                .filterNot { it.startsWith("-----") }
                .joinToString("") { it.trim() }
            val key = KeyFactory.getInstance("RSA")
                .generatePublic(X509EncodedKeySpec(Base64.decode(body)))
            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            return Base64.encode(cipher.doFinal(text.toByteArray()))
        }

        private fun randomText(): String {
            val pool = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
            val random = SecureRandom()
            return (1..16).map { pool[random.nextInt(pool.length)] }.joinToString("")
        }
    }
}

data class RefreshedToken(
    val accessKey: String,
    val refreshToken: String,
    val expiresAt: Long?,
)
