package dev.aaa1115910.biliapi.entity.danmaku

/** 一条弹幕的点赞情况 */
data class DanmakuLikeStat(val count: Int, val liked: Boolean)

/** 弹幕举报理由；[needDetail] 的要写说明 */
enum class DanmakuReportReason(val code: Int, val label: String, val needDetail: Boolean = false) {
    Illegal(1, "违法违禁"),
    Porn(2, "色情低俗"),
    Gambling(3, "赌博诈骗"),
    Abuse(4, "人身攻击"),
    Privacy(5, "侵犯隐私"),
    Ad(6, "垃圾广告"),
    Provoke(7, "引战"),
    Spoiler(8, "剧透"),
    Spam(9, "恶意刷屏"),
    Irrelevant(10, "视频无关"),
    Minor(12, "青少年不良信息"),
    IllegalLink(13, "违法信息外链"),
    Other(11, "其他", needDetail = true),
}

/** 存在 B 站账号里的一条弹幕屏蔽规则。 */
data class AccountDanmakuRule(
    val id: Long,
    /** 0 关键词、1 正则、2 用户（mid 的 CRC32 十六进制） */
    val type: Int,
    val pattern: String,
)
