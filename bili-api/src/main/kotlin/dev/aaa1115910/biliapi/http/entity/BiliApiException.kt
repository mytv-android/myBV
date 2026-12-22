package dev.aaa1115910.biliapi.http.entity

/** 写操作（以及新接口的读取）失败的原因分类，界面据此给出不同的提示。 */
enum class BiliErrorKind {
    /** 没登录，或登录已失效 */
    NotLoggedIn,

    /** 操作太频繁 */
    RateLimited,

    /** 账号被禁言 / 封禁 / 被对方拉黑 */
    Banned,

    /** 内容被拦截（敏感词、重复内容等） */
    ContentBlocked,

    /** 没有权限（评论区关闭、等级不够、只允许粉丝…） */
    Forbidden,

    /** 需要人机验证 */
    Captcha,

    /** 目标不存在或已删除 */
    NotFound,

    /** 请求已发出但没拿到结果：不要自动重发，请用户先核对 */
    Unknown,

    /** 连不上服务器，请求没有发出去 */
    Network,

    /** 其余，直接显示服务端文案 */
    Server,
}

/** 服务端返回非 0 [code]，或请求失败。[message] 是可以直接给用户看的中文。 */
open class BiliApiException(
    val code: Int,
    override val message: String,
    val kind: BiliErrorKind = kindOf(code),
    /** 触发风控时服务端下发的凭证，可用来申请极验 */
    val vVoucher: String? = null,
    cause: Throwable? = null,
) : RuntimeException(message, cause) {
    companion object {
        fun kindOf(code: Int): BiliErrorKind = when (code) {
            -101, -2, -3 -> BiliErrorKind.NotLoggedIn
            -111 -> BiliErrorKind.NotLoggedIn
            -412, 412, 429, -509, -799, 36703, 12051, 61000, 21046, 25001 -> BiliErrorKind.RateLimited
            -102, 12035, 12053, 22120, 36705 -> BiliErrorKind.Banned
            12016, 36701, 36706, 12019, 4126100, 4126101 -> BiliErrorKind.ContentBlocked
            -105, -352, 12015 -> BiliErrorKind.Captcha
            -403, 12002, 12061, 36704, 36700, 61001 -> BiliErrorKind.Forbidden
            -404, 12022, 62002, 62004 -> BiliErrorKind.NotFound
            else -> BiliErrorKind.Server
        }
    }
}

/** 发起操作以后切换了账号：请求没有发出去。 */
class AccountSwitchedException : BiliApiException(
    code = 0,
    message = "账号已切换，这次操作没有执行",
    kind = BiliErrorKind.Forbidden,
)
