package com.github.mytv.bv.entity

import com.github.mytv.bv.security.CredentialCipher
import com.github.mytv.bv.util.Prefs
import dev.aaa1115910.biliapi.entity.login.LoginCredentials
import dev.aaa1115910.biliapi.repositories.RequestIdentity
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Date

@Serializable
data class AuthData(
    @SerialName("DedeUserID")
    val uid: Long,
    @SerialName("DedeUserID__ckMd5")
    val uidCkMd5: String,
    val sid: String,
    @SerialName("bili_jct")
    val biliJct: String,
    @SerialName("SESSDATA")
    val sessData: String,
    @SerialName("expired_date")
    val tokenExpiredData: Long,
    @SerialName("access_token")
    val accessToken: String = "",
    @SerialName("refresh_token")
    val refreshToken: String = ""
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * 读取 [toJson] 存下的文本，没加密过的旧数据也认。
         *
         * @throws IllegalArgumentException 解不开或内容不完整
         */
        fun fromJson(text: String): AuthData =
            json.decodeFromString(CredentialCipher.open(text))

        fun of(credentials: LoginCredentials) = AuthData(
            uid = credentials.uid,
            uidCkMd5 = credentials.uidCkMd5,
            sid = credentials.sid,
            biliJct = credentials.biliJct,
            sessData = credentials.sessData,
            tokenExpiredData = credentials.expiresAt,
            accessToken = credentials.accessToken,
            refreshToken = credentials.refreshToken,
        )

        fun fromPrefs(): AuthData {
            return AuthData(
                Prefs.uid,
                Prefs.uidCkMd5,
                Prefs.sid,
                Prefs.biliJct,
                Prefs.sessData,
                Prefs.tokenExpiredData.time,
                Prefs.accessToken,
                Prefs.refreshToken
            )
        }
    }

    /** 存进数据库用的文本，Keystore 可用时是密文 */
    fun toJson(): String = CredentialCipher.seal(toPlainJson())

    /** 明文，只用来放进二维码和加密备份 */
    fun toPlainJson(): String = json.encodeToString(this)

    fun toCredentials() = LoginCredentials(
        uid = uid,
        uidCkMd5 = uidCkMd5,
        sid = sid,
        biliJct = biliJct,
        sessData = sessData,
        accessToken = accessToken,
        refreshToken = refreshToken,
        expiresAt = tokenExpiredData,
    )

    fun toIdentity() = RequestIdentity(
        sessionData = sessData,
        biliJct = biliJct,
        dedeUserIDCkMd5 = uidCkMd5,
        sid = sid,
        accessToken = accessToken,
        mid = uid,
    )

    /** 凭证不进日志 */
    override fun toString(): String = "AuthData(uid=$uid)"

    fun saveToPrefs() {
        Prefs.uid = uid
        Prefs.uidCkMd5 = uidCkMd5
        Prefs.sid = sid
        Prefs.biliJct = biliJct
        Prefs.sessData = sessData
        Prefs.tokenExpiredData = Date(tokenExpiredData)
        Prefs.accessToken = accessToken
        Prefs.refreshToken = refreshToken
        Prefs.isLogin = true
    }
}
