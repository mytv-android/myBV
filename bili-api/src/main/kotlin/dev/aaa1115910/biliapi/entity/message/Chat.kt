package dev.aaa1115910.biliapi.entity.message

data class ChatSession(
    /** 用户 mid，或粉丝团 id */
    val talkerId: Long,
    /** 1 用户和系统，2 粉丝团 */
    val type: Int,
    val name: String,
    val avatar: String,
    /** 最近一条消息的摘要 */
    val summary: String,
    /** 秒 */
    val time: Long,
    /** 翻页用的原始时间（微秒） */
    val sortTime: Long,
    val unread: Int,
    val pinned: Boolean,
    val muted: Boolean,
    val maxSeq: Long,
    /** UP 主小助手这类官方会话，不能回复 */
    val isSystem: Boolean,
    val live: Boolean = false,
) {
    val key: String get() = "$type-$talkerId"
    val isGroup: Boolean get() = type == TYPE_GROUP

    companion object {
        const val TYPE_USER = 1
        const val TYPE_GROUP = 2
    }
}

data class ChatSessionPage(val sessions: List<ChatSession>, val hasMore: Boolean)

data class ChatMessage(
    val seq: Long,
    /** 唯一编号，撤回时要用 */
    val key: Long,
    val senderMid: Long,
    /** 秒 */
    val time: Long,
    val content: ChatContent,
    val recalled: Boolean = false,
)

sealed interface ChatContent {
    data class Text(val text: String) : ChatContent
    data class Image(val url: String, val width: Int, val height: Int) : ChatContent

    /** 分享的视频、专栏、直播、图文卡片 */
    data class Card(
        val label: String,
        val title: String,
        val desc: String,
        val cover: String,
        val url: String,
    ) : ChatContent

    /** 官方会话发来的通知 */
    data class Notify(
        val title: String,
        val text: String,
        val details: List<Pair<String, String>>,
        val links: List<NoticeLink>,
    ) : ChatContent

    /** 居中的灰字提示 */
    data class Tip(val text: String) : ChatContent
    data object Unsupported : ChatContent
}

data class ChatMessagePage(
    /** 从旧到新 */
    val messages: List<ChatMessage>,
    /** 表情文字 → 图片 */
    val emotes: Map<String, String>,
    val hasMore: Boolean,
    /** 往前翻从这个序号开始；没有消息时为 0 */
    val minSeq: Long,
    val maxSeq: Long,
)

/** 发送成功。[toast] 是服务器给的提醒，例如「对方关注你之前只能发一条」。 */
data class ChatSent(val key: Long, val toast: String)

data class ChatPeer(
    val mid: Long,
    val name: String,
    val face: String,
    val fans: Long,
    /** 我关注了对方 */
    val following: Boolean,
)
