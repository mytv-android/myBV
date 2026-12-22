package dev.aaa1115910.biliapi.entity.user

import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.reply.UploadedImage

/** 动态正文里的一段。[target] 的含义随 [kind] 变：@ 是 mid，投票是投票编号，其余是链接。 */
data class DynamicTextNode(
    val kind: Kind,
    val text: String,
    val target: String = "",
    /** 表情图片 */
    val icon: String = "",
) {
    enum class Kind { Text, At, Emoji, Topic, Link, Vote, Goods }
}

/** 动态带的话题。 */
data class DynamicTopic(val id: Long, val name: String, val detail: String = "")

/** 一张带封面的链接卡：音频、课程、收藏夹、直播间、装扮等都画成它。 */
data class DynamicCardModule(
    val title: String,
    val text: String = "",
    val cover: String = "",
    val url: String = "",
    /** 「课程」「收藏夹」之类的角标 */
    val label: String = "",
    /** 价格 */
    val price: String = "",
)

/** 动态正文下面附带的卡片。 */
sealed interface DynamicAdditional {
    data class Vote(
        val id: Long,
        val title: String,
        val joined: Long,
        /** 截止时间，秒；0 = 不知道 */
        val endTime: Long,
    ) : DynamicAdditional

    data class Reserve(
        val id: Long,
        val title: String,
        /** 时间、多少人预约等说明 */
        val lines: List<String>,
        /** 预约有奖的说明 */
        val prize: String,
        val total: Long,
        /** 按钮文字，服务器给的 */
        val button: String,
        /** 按钮现在的状态，提交时原样带回；1 = 没预约，2 = 已预约，0 = 不知道 */
        val status: Int,
        /** 现在能不能点 */
        val enabled: Boolean,
        /** 点了去别的页面，不是预约 */
        val url: String,
    ) : DynamicAdditional {
        val reserved: Boolean get() = status == STATUS_RESERVED

        companion object {
            const val STATUS_IDLE = 1
            const val STATUS_RESERVED = 2
        }
    }

    data class Card(val card: DynamicCardModule) : DynamicAdditional

    /** 带货 */
    data class Goods(val items: List<DynamicCardModule>) : DynamicAdditional
}

/** 图文、专栏全文里的一段。 */
sealed interface DynamicBlock {
    data class Text(
        val nodes: List<DynamicTextNode>,
        val heading: Boolean = false,
        val quote: Boolean = false,
    ) : DynamicBlock

    data class Pictures(val pictures: List<Picture>) : DynamicBlock

    data class Card(val card: DynamicCardModule) : DynamicBlock

    /** 分隔线 */
    data object Line : DynamicBlock
}

/** 转发列表里的一条。 */
data class DynamicRepost(
    val id: String,
    val mid: Long,
    val name: String,
    val avatar: String,
    val time: String,
    val text: String,
    val nodes: List<DynamicTextNode>,
)

data class DynamicRepostPage(val items: List<DynamicRepost>, val total: Int, val offset: String, val hasMore: Boolean)

/** 赞过、转发过这条动态的人。[action] 是服务器给的「赞了」「转发了」 */
data class DynamicReaction(val mid: Long, val name: String, val avatar: String, val action: String)

data class DynamicReactionPage(
    val items: List<DynamicReaction>,
    val total: Int,
    val offset: String,
    val hasMore: Boolean,
)

/** 动态页顶部的一个头像。 */
data class DynamicUp(
    val mid: Long,
    val name: String,
    val avatar: String,
    /** 有没看过的新动态 */
    val hasUpdate: Boolean = false,
    /** 正在直播时的房间号，0 = 没在直播 */
    val liveRoom: Long = 0L,
)

data class DynamicUpPage(val ups: List<DynamicUp>, val offset: String, val hasMore: Boolean)

/** 投票的完整内容。 */
data class VoteInfo(
    val id: Long,
    val title: String,
    val desc: String,
    val options: List<Option>,
    /** 最多选几项 */
    val maxChoices: Int,
    val joined: Long,
    /** 截止时间，秒 */
    val endTime: Long,
    val finished: Boolean,
    /** 我投过的选项编号，空 = 没投过 */
    val myVotes: Set<Int>,
) {
    data class Option(
        val index: Int,
        val text: String,
        val image: String,
        /** 票数；没投之前服务器不给，为 null */
        val count: Long?,
    )

    val voted: Boolean get() = myVotes.isNotEmpty()
}

/** 新建投票。 */
data class VoteDraft(
    val title: String,
    val desc: String,
    val options: List<String>,
    val maxChoices: Int,
    /** 从现在起多少秒后截止 */
    val durationSeconds: Long,
) {
    companion object {
        const val MAX_TITLE = 32
        const val MAX_DESC = 100
        const val MAX_OPTION = 20
        const val MIN_OPTIONS = 2
        const val MAX_OPTIONS = 20
        const val MAX_DAYS = 90
    }
}

/** 谁能评论。 */
enum class DynamicReplyRule { Open, Closed, Selected }

/** 要发出去的一条动态，或者对已发动态的修改。 */
data class DynamicPost(
    /** 正文，已经拆成一段一段 */
    val nodes: List<DynamicTextNode>,
    val title: String = "",
    val pictures: List<UploadedImage> = emptyList(),
    val topic: DynamicTopic? = null,
    val onlySelf: Boolean = false,
    val reply: DynamicReplyRule = DynamicReplyRule.Open,
    /** 定时发布的时间，秒；null = 现在发 */
    val publishAt: Long? = null,
    /** 转发哪一条动态 */
    val repostId: String? = null,
) {
    companion object {
        const val MAX_TITLE = 20
        const val MAX_PICTURES = 9

        /** 定时发布最早、最晚离现在多少秒 */
        const val MIN_DELAY = 6 * 60L
        const val MAX_DELAY = 7 * 24 * 3600L
    }
}

/** 举报动态的原因，编号由服务器定。 */
enum class DynamicReportReason(val code: Int, val needsDetail: Boolean = false) {
    Advert(4),
    Provoke(8),
    Vulgar(1),
    Attack(5),
    Illegal(3),
    PoliticalRumor(9),
    SocialRumor(10),
    FalseInfo(12),
    IllegalLink(13),
    Other(0, needsDetail = true),
}
