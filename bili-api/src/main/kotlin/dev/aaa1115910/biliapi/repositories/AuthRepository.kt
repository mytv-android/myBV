package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.http.util.AppRequestContext
import dev.aaa1115910.biliapi.http.util.WebCookieManager
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single

/** 可以单独指定账号的用途。点赞、评论、收藏、关注不在内，永远用当前账号。 */
enum class AccountRole {
    /** 上报观看进度 */
    Record,

    /** 首页推荐和刷刷 */
    Recommend,

    /** 取播放地址 */
    Play,
}

/**
 * 一次请求用谁的身份。
 *
 * 游客的字段是空串和 0，不能写成 null：gRPC 通道把 null 当成「还没设置」，会退回建立通道时的账号。
 */
class RequestIdentity(
    val sessionData: String,
    val biliJct: String,
    val dedeUserIDCkMd5: String,
    val sid: String,
    val accessToken: String,
    val mid: Long,
) {
    companion object {
        val Guest = RequestIdentity("", "", "", "", "", 0L)
    }
}

/**
 * 请求用的登录凭证。平时是当前账号的；在 [withRole]、[withIdentity] 里读到的是指定账号的，
 * 所以仓库里照常读这些字段就行，签名和 gRPC 元数据也跟着变。
 */
@Single
class AuthRepository {
    private val scoped = ThreadLocal<RequestIdentity?>()

    private var mainSessionData: String? = null
    private var mainBiliJct: String? = null
    private var mainCkMd5: String? = null
    private var mainSid: String? = null
    private var mainAccessToken: String? = null
    private var mainMid: Long? = null

    var sessionData: String?
        get() = pick({ it.sessionData }, mainSessionData)
        set(value) {
            mainSessionData = value
        }
    var biliJct: String?
        get() = pick({ it.biliJct }, mainBiliJct)
        set(value) {
            mainBiliJct = value
        }
    var dedeUserIDCkMd5: String?
        get() = pick({ it.dedeUserIDCkMd5 }, mainCkMd5)
        set(value) {
            mainCkMd5 = value
        }
    var sid: String?
        get() = pick({ it.sid }, mainSid)
        set(value) {
            mainSid = value
        }
    var accessToken: String?
        get() = pick({ it.accessToken }, mainAccessToken)
        set(value) {
            mainAccessToken = value
        }
    var mid: Long?
        get() = pick({ it.mid }, mainMid)
        set(value) {
            mainMid = value
        }
    var buvid3: String? = null
    var buvid: String? = null

    /** 风控验证通过后的 gaia_vtoken（来自 grisk_id） */
    var gaiaVtoken: String? = null

    /**
     * 由应用层设置：某个用途指定了哪个账号。返回 null 表示跟随当前账号。
     * 每次请求前都会问一遍，换了设置马上生效。
     */
    var roleIdentity: suspend (AccountRole) -> RequestIdentity? = { null }

    /** 现在的身份没有任何登录凭证 */
    val isGuest: Boolean get() = sessionData.isNullOrBlank() && accessToken.isNullOrBlank()

    private inline fun <T> pick(from: (RequestIdentity) -> T, main: T?): T? {
        val identity = scoped.get()
        return if (identity != null) from(identity) else main
    }

    /** 用 [role] 指定的账号执行 [block]；没有单独指定时就是当前账号。 */
    suspend fun <T> withRole(role: AccountRole, block: suspend () -> T): T {
        // 外层已经定好身份了
        if (scoped.get() != null) return block()
        val identity = roleIdentity(role) ?: return block()
        return withIdentity(identity, block)
    }

    /** 用 [identity] 执行 [block]，里面起的子协程也一样。 */
    suspend fun <T> withIdentity(identity: RequestIdentity, block: suspend () -> T): T =
        withContext(scoped.asContextElement(identity)) { block() }

    /**
     * 把当前会话字段接到 [WebCookieManager]。refresh_token 与 cookie 的持久化
     * 属于应用层，仍由应用层另行设置。
     */
    fun bindWebCookieManager() {
        WebCookieManager.sessDataProvider = { sessionData.orEmpty() }
        WebCookieManager.biliJctProvider = { biliJct.orEmpty() }
        WebCookieManager.midProvider = { mid ?: 0L }
        WebCookieManager.uidCkMd5Provider = { dedeUserIDCkMd5.orEmpty() }
        WebCookieManager.sidProvider = { sid.orEmpty() }
        WebCookieManager.appBuvid3Provider = { buvid3 }
        // bili_ticket 由当前账号的会话签出，借用别的身份时带上会被风控拒绝
        WebCookieManager.ticketUsable = { scoped.get() == null }
        AppRequestContext.accessKeyProvider = { accessToken }
        AppRequestContext.midProvider = { mid }
        AppRequestContext.buvidProvider = { buvid }
    }
}
