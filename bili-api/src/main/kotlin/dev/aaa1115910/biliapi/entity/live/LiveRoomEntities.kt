package dev.aaa1115910.biliapi.entity.live

/** 直播画质的叫法。界面上只写名字，不写编号。 */
object LiveQuality {
    const val ORIGINAL = 10000

    private val names = mapOf(
        30000 to "杜比",
        25000 to "4K 原画",
        20000 to "4K",
        15000 to "2K",
        ORIGINAL to "原画",
        400 to "蓝光",
        250 to "超清",
        150 to "高清",
        80 to "流畅",
    )

    fun name(qn: Int, fallback: String? = null): String? = names[qn] ?: fallback?.takeIf { it.isNotBlank() }
}

/** 直播间里的一张表情图。[width]、[height] 是原图像素，取不到时为 0。 */
data class LiveEmote(
    val text: String,
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
)

/**
 * 粉丝牌。
 *
 * @param guardLevel 1 总督、2 提督、3 舰长，0 表示不是大航海
 */
data class LiveMedal(
    val name: String,
    val level: Int,
    val guardLevel: Int = 0,
)

/** 一条醒目留言，时间都是 Unix 秒。 */
data class LiveSuperChat(
    val id: Long,
    val uid: Long,
    val name: String,
    val face: String,
    /** 元 */
    val price: Int,
    val message: String,
    val startTime: Long,
    val endTime: Long,
    /** 举报时要带回去 */
    val token: String = "",
    val medal: LiveMedal? = null,
)

/** 进房时一次取到的房间资料。 */
data class LiveRoomDetail(
    val roomId: Int,
    val uid: Long,
    val uname: String,
    val face: String,
    val title: String,
    /** 房间简介，可能带 HTML */
    val description: String,
    /** 主播公告 */
    val announcement: String,
    val areaName: String,
    val parentAreaName: String,
    val followers: Long,
    /** 开播时间，Unix 秒；没开播时为 0 */
    val startTime: Long,
    val watchedText: String,
    val likeCount: Long,
    /** 赛事房对应的游戏编号，普通房间为 0 */
    val matchGameId: Int,
)

enum class LiveRankType(internal val type: String, internal val switch: String) {
    Online("online_rank", "contribution_rank"),
    Today("daily_rank", "today_rank"),
    Week("weekly_rank", "current_week_rank"),
    Month("monthly_rank", "current_month_rank"),
}

data class LiveRankUser(
    val rank: Int,
    val uid: Long,
    val name: String,
    val face: String,
    /** 贡献值，服务端没给时为 0 */
    val score: Long,
    val medal: LiveMedal?,
)

data class LiveRankPage(
    val countText: String,
    val users: List<LiveRankUser>,
    /** 自己的名次，没登录或没上榜时为 null */
    val mine: LiveRankUser?,
    val hasMore: Boolean,
)

/** 要回复的那条弹幕。 */
data class LiveReplyTarget(val mid: Long, val name: String, val danmakuId: String)

/** 直播间表情包。 */
data class LiveEmotePack(
    val id: Long,
    val name: String,
    val cover: String,
    val emotes: List<LivePackEmote>,
)

data class LivePackEmote(
    /** 图片型表情发送时用的编号 */
    val key: String,
    /** 文字型表情插进输入框的内容，如 `[dog]` */
    val text: String,
    val image: LiveEmote,
    /** true：点一下直接发出；false：插进输入框 */
    val isSticker: Boolean,
    val locked: Boolean,
    /** 解锁条件 */
    val lockHint: String,
)

data class LiveShieldUser(val uid: Long, val name: String)

/** 账号里的直播屏蔽规则。 */
data class LiveShield(
    val keywords: List<String> = emptyList(),
    val users: List<LiveShieldUser> = emptyList(),
)

/** 常用分区里的一个子分区。 */
data class LiveFavoriteArea(
    val id: Int,
    val name: String,
    val parentId: Int,
    val parentName: String,
)

/** 举报直播弹幕的原因，编号与网页端一致。 */
enum class LiveReportReason(val code: Int, val label: String) {
    Illegal(1, "违法违规"),
    Vulgar(2, "低俗色情"),
    Ad(3, "垃圾广告"),
    Abuse(4, "辱骂引战"),
    Politics(5, "政治敏感"),
    Minor(6, "青少年不良信息"),
    Other(7, "其他"),
}
