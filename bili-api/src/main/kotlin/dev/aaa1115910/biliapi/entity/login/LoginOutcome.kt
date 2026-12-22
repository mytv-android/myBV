package dev.aaa1115910.biliapi.entity.login

/**
 * 一次登录拿到的凭证。
 *
 * [accessToken] 为空表示没有 App 授权：网页二维码、Cookie、网页登录都是这种情况。
 *
 * @param expiresAt 凭证过期的毫秒时间戳，未知为 0
 */
data class LoginCredentials(
    val uid: Long,
    val uidCkMd5: String,
    val sid: String,
    val biliJct: String,
    val sessData: String,
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresAt: Long = 0L,
) {
    /** 以这个账号发网页请求用的 Cookie */
    fun cookieHeader(): String = buildList {
        add("SESSDATA=$sessData")
        add("bili_jct=$biliJct")
        add("DedeUserID=$uid")
        if (uidCkMd5.isNotBlank()) add("DedeUserID__ckMd5=$uidCkMd5")
        if (sid.isNotBlank()) add("sid=$sid")
    }.joinToString("; ")

    /** 凭证不进日志 */
    override fun toString(): String = "LoginCredentials(app=${accessToken.isNotBlank()})"
}

/** 登录接口的三种走向 */
sealed interface LoginOutcome {
    data class Success(val credentials: LoginCredentials) : LoginOutcome

    /** 先做人机验证，再带着结果重试 */
    data class NeedCaptcha(val challenge: LoginChallenge) : LoginOutcome

    /** 登录环境有风险，要用绑定的手机号再验证一次 */
    data class NeedPhone(val ticket: PhoneCheckTicket) : LoginOutcome
}

/** 极验参数 */
data class LoginChallenge(
    val token: String,
    val gt: String,
    val challenge: String,
)

/** 极验结果，重试时一起提交 */
data class LoginChallengeResult(
    val token: String,
    val challenge: String,
    val validate: String,
    val seccode: String,
) {
    override fun toString(): String = "LoginChallengeResult"
}

/** 二次验证要用的参数，来自登录接口返回的网页地址 */
data class PhoneCheckTicket(
    val url: String,
    val tmpToken: String,
    val requestId: String,
    val source: String,
) {
    override fun toString(): String = "PhoneCheckTicket"
}

/** @param maskedPhone 打码的手机号 */
data class PhoneCheckInfo(
    val maskedPhone: String,
    val supported: Boolean,
)

/** 发短信的结果 */
sealed interface SmsSendOutcome {
    data class Sent(val captchaKey: String) : SmsSendOutcome
    data class NeedCaptcha(val challenge: LoginChallenge) : SmsSendOutcome
}

/**
 * 国家和地区的电话区号
 *
 * @param code 区号，例如 86；登录接口的 `cid` 也传它
 */
data class CountryCode(
    val id: Int,
    val code: String,
    val name: String,
)

/** 登录过的设备 */
data class LoginDevice(
    val name: String,
    val lastLogin: String,
    val source: String,
    val current: Boolean,
)
