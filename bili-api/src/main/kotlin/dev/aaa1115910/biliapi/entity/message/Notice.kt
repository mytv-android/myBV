package dev.aaa1115910.biliapi.entity.message

/** 四类未读通知和私信的未读数。 */
data class MessageUnread(
    val reply: Int = 0,
    val at: Int = 0,
    val like: Int = 0,
    val system: Int = 0,
    val chat: Int = 0,
) {
    val total: Int get() = reply + at + like + system + chat

    fun of(type: NoticeType): Int = when (type) {
        NoticeType.Reply -> reply
        NoticeType.At -> at
        NoticeType.Like -> like
        NoticeType.System -> system
    }

    fun cleared(type: NoticeType): MessageUnread = when (type) {
        NoticeType.Reply -> copy(reply = 0)
        NoticeType.At -> copy(at = 0)
        NoticeType.Like -> copy(like = 0)
        NoticeType.System -> copy(system = 0)
    }
}

/** [key] 是导航路由里用的名字；[deleteCode] 是删除接口的 `tp`。 */
enum class NoticeType(val key: String, val deleteCode: Int) {
    Reply("reply", 1),
    At("at", 2),
    Like("like", 0),
    System("system", -1);

    companion object {
        fun of(key: String): NoticeType = entries.firstOrNull { it.key == key } ?: Reply
    }
}

data class NoticeUser(val mid: Long, val name: String, val face: String)

data class NoticeLink(val text: String, val url: String)

data class Notice(
    val id: Long,
    val type: NoticeType,
    /** 系统通知为空 */
    val users: List<NoticeUser> = emptyList(),
    /** 一共多少人（点赞会合并） */
    val userCount: Int = 0,
    /** 系统通知的标题，或者相关稿件 / 动态的标题 */
    val title: String = "",
    /** 对方写的话，或系统通知正文 */
    val text: String = "",
    /** 我原来写的话 */
    val quote: String = "",
    val image: String = "",
    /** 「视频」「评论」「动态」这类说法 */
    val business: String = "",
    /** 相关内容的网页链接 */
    val url: String = "",
    /** App 内链接，里面可能带评论编号 */
    val nativeUrl: String = "",
    /** 正文里的链接（系统通知） */
    val links: List<NoticeLink> = emptyList(),
    /** 秒；系统通知只有文字时间，见 [timeText] */
    val time: Long = 0L,
    val timeText: String = "",
    /** 点赞通知已设为不再提醒 */
    val muted: Boolean = false,
    /** 上次看过之后新来的 */
    val isNew: Boolean = false,
    /** 对应的评论，能直接回复；不是评论时为 null */
    val comment: NoticeComment? = null,
)

/** 通知对应的那条评论在哪里。 */
data class NoticeComment(
    val oid: Long,
    val type: Long,
    /** 楼的根评论 */
    val root: Long,
    /** 对方写的那条 */
    val rpid: Long,
)

data class NoticeCursor(val id: Long, val time: Long)

data class NoticePage(
    val items: List<Notice>,
    /** null 表示没有更多 */
    val next: NoticeCursor?,
)
