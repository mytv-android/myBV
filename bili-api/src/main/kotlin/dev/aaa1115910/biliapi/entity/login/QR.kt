package dev.aaa1115910.biliapi.entity.login

import java.util.Date

/**
 * 获取扫码登录的二维码
 *
 * @param url 二维码内容
 * @param key 用于查询扫码登录结果
 */
data class QrLoginData(
    val url: String,
    val key: String
)

/**
 * 扫码登录结果
 *
 * @param state 登录结果状态
 * @param cookies 登录成功的 cookies
 */
data class QrLoginResult(
    val state: QrLoginState,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    /** access_token 的到期时间戳（毫秒）；Web 扫码没有 App token 时为 null */
    val accessTokenExpiresAt: Long? = null,
    val cookies: WebCookies? = null
) {
    /** 登录成功后的凭证；还没成功或缺少 Cookie 时为 null */
    fun credentials(): LoginCredentials? {
        val cookies = cookies?.takeIf { state == QrLoginState.Success } ?: return null
        return LoginCredentials(
            uid = cookies.dedeUserId,
            uidCkMd5 = cookies.dedeUserIdCkMd5,
            sid = cookies.sid,
            biliJct = cookies.biliJct,
            sessData = cookies.sessData,
            accessToken = accessToken.orEmpty(),
            refreshToken = refreshToken.orEmpty(),
            expiresAt = accessTokenExpiresAt ?: cookies.expiredDate.time,
        )
    }

    /** 凭证不进日志 */
    override fun toString(): String = "QrLoginResult(state=$state)"
}

enum class QrLoginState {
    Ready,
    RequestingQRCode,
    WaitingForScan,
    WaitingForConfirm,
    Expired,
    Success,
    Error,
    Unknown
}

data class WebCookies(
    val dedeUserId: Long,
    val dedeUserIdCkMd5: String,
    val sid: String,
    val biliJct: String,
    val sessData: String,
    val expiredDate: Date
)