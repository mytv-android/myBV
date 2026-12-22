package dev.aaa1115910.biliapi.entity.reply

import dev.aaa1115910.biliapi.entity.Picture
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.decodeFromJsonElement

private val pinnedReplyJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

private val replyCountRegex = Regex("""\d+""")

/** Web 接口 `top` 中的置顶评论可能是对象，也可能是 null / 空对象，解析失败时忽略。 */
private fun JsonElement?.asPinnedReplyOrNull(): dev.aaa1115910.biliapi.http.entity.reply.CommentData.Reply? {
    if (this == null || this is JsonNull) return null
    return runCatching { pinnedReplyJson.decodeFromJsonElement<dev.aaa1115910.biliapi.http.entity.reply.CommentData.Reply>(this) }
        .getOrNull()
}

data class CommentsData(
    val comments: List<Comment> = emptyList(),
    /** 接口单独返回的置顶评论（UP 置顶 / 管理员置顶 / 投票置顶） */
    val topReplies: List<Comment> = emptyList(),
    val nextPage: CommentPage = CommentPage(),
    val hasNext: Boolean,
    /** 评论区总数；接口未下发或为 0 时按未知处理 */
    val totalCount: Int? = null,
    /** 评论区本身的信息：UP 主是谁、能不能发言、输入框提示语 */
    val subject: CommentSubject = CommentSubject(),
) {
    companion object {
        fun fromCommentData(commentData: dev.aaa1115910.biliapi.http.entity.reply.CommentData): CommentsData {
            val nextOffset = commentData.cursor.paginationReply?.nextOffset
            val topReplies = buildList {
                commentData.topReplies.forEach { add(Comment.fromReply(it, isPinned = true)) }
                listOf(commentData.top.admin, commentData.top.upper, commentData.top.vote).forEach { element ->
                    element.asPinnedReplyOrNull()?.let { add(Comment.fromReply(it, isPinned = true)) }
                }
            }.distinctBy { it.rpid }
            return CommentsData(
                comments = commentData.replies.map { Comment.fromReply(it) },
                topReplies = topReplies,
                nextPage = CommentPage(
                    nextWebPage = nextOffset ?: ""
                ),
                hasNext = commentData.cursor.isEnd.not() && !nextOffset.isNullOrBlank(),
                totalCount = commentData.cursor.allCount?.takeIf { it > 0 },
                subject = CommentSubject.fromWeb(
                    commentData.upper.mid, commentData.config.readOnly, commentData.control
                )
            )
        }

        /** @param actionKnown 请求带了登录凭证，回包里的赞 / 踩状态可信 */
        fun fromMainListReply(
            mainListReply: bilibili.main.community.reply.v1.MainListReply,
            actionKnown: Boolean = true
        ): CommentsData {
            val topReplies = buildList {
                mainListReply.topRepliesList.forEach { add(Comment.fromReplyInfo(it, isPinned = true, actionKnown)) }
                if (mainListReply.hasUpTop()) add(Comment.fromReplyInfo(mainListReply.upTop, isPinned = true, actionKnown))
                if (mainListReply.hasAdminTop()) add(Comment.fromReplyInfo(mainListReply.adminTop, isPinned = true, actionKnown))
                if (mainListReply.hasVoteTop()) add(Comment.fromReplyInfo(mainListReply.voteTop, isPinned = true, actionKnown))
            }.distinctBy { it.rpid }
            val nextOffset = mainListReply.paginationReply.nextOffset
            return CommentsData(
                comments = mainListReply.repliesList.map { Comment.fromReplyInfo(it, actionKnown = actionKnown) },
                topReplies = topReplies,
                nextPage = CommentPage(
                    nextAppPage = nextOffset
                ),
                hasNext = mainListReply.cursor.isEnd.not() && nextOffset.isNotBlank(),
                totalCount = mainListReply.subjectControl.count
                    .takeIf { mainListReply.hasSubjectControl() && it > 0 }
                    ?.coerceAtMost(Int.MAX_VALUE.toLong())
                    ?.toInt(),
                subject = CommentSubject.fromApp(mainListReply.subjectControl)
            )
        }
    }
}

/** 评论区信息。字段缺省表示接口没给，不代表「不允许」。 */
data class CommentSubject(
    /** 视频 / 动态作者，0 表示未知 */
    val upMid: Long = 0L,
    /** 关闭评论或只读 */
    val closed: Boolean = false,
    /** 发主评论时输入框里的提示语，关闭评论时是原因 */
    val rootHint: String = "",
    /** 回复别人时输入框里的提示语 */
    val childHint: String = "",
) {
    companion object {
        fun fromWeb(
            upMid: Long,
            readOnly: Boolean,
            control: dev.aaa1115910.biliapi.http.entity.reply.Control
        ) = CommentSubject(
            upMid = upMid,
            closed = readOnly || control.inputDisable,
            rootHint = control.rootInputText,
            childHint = control.childInputText,
        )

        fun fromApp(control: bilibili.main.community.reply.v1.SubjectControl) = CommentSubject(
            upMid = control.upMid,
            closed = control.readOnly || control.inputDisable,
            rootHint = control.rootText,
            childHint = control.childText,
        )
    }
}

data class Comment(
    val rpid: Long,
    val mid: Long,
    val oid: Long,
    val type: Long,
    val parent: Long,
    val content: List<String>,
    val member: Member,
    val timeDesc: String,
    val emotes: List<Emote>,
    val pictures: List<Picture>,
    val replies: List<Comment>,
    val repliesCount: Int,
    /** 是否为置顶评论（UP 置顶 / 管理员置顶 / 投票置顶） */
    val isPinned: Boolean = false,
    val likes: Long = 0L,
    /** 我的态度：[ACTION_NONE] / [ACTION_LIKE] / [ACTION_DISLIKE]；null 表示接口没带登录态，读不到 */
    val action: Int? = null,
    /** 发布时间（秒） */
    val ctime: Long = 0L,
    /** IP 属地，只有地名，没有「IP属地：」前缀 */
    val location: String = "",
    val upLiked: Boolean = false,
    val upReplied: Boolean = false,
    /** 所在楼的根评论，0 表示自己就是根评论 */
    val root: Long = 0L,
    /** 所在对话，0 表示不在对话里 */
    val dialog: Long = 0L,
    /** 正文里 @ 到的人：名字（不带 @）→ mid */
    val mentions: Map<String, Long> = emptyMap(),
    val links: List<Link> = emptyList(),
) {
    /** 正文纯文本（表情是 `[名字]`） */
    val text: String get() = content.joinToString("")

    /** 正文里服务器标出来的可点文字 */
    data class Link(
        /** 正文里的原文 */
        val key: String,
        /** 显示的文字，例如 BV 号对应的视频标题 */
        val title: String,
        val url: String,
        /** 热词搜索，不是真的链接 */
        val isSearch: Boolean = false,
        /** 带货链接 */
        val isGoods: Boolean = false,
    )

    companion object {
        const val ACTION_NONE = 0
        const val ACTION_LIKE = 1
        const val ACTION_DISLIKE = 2

        private fun String?.asLocation() = orEmpty().removePrefix("IP属地：").trim()

        fun fromReply(
            reply: dev.aaa1115910.biliapi.http.entity.reply.CommentData.Reply,
            isPinned: Boolean = false
        ): Comment {
            return Comment(
                rpid = reply.rpid,
                mid = reply.mid,
                oid = reply.oid.toLong(),
                type = reply.type,
                parent = reply.parent,
                content = reply.content.message.splitWithEmotes(*reply.content.emote.keys.toTypedArray()),
                member = Member(
                    mid = reply.mid,
                    avatar = reply.member.avatar,
                    name = reply.member.uname,
                    level = reply.member.levelInfo.currentLevel,
                    officialType = reply.member.officialVerify.type,
                    isVip = reply.member.vip.vipStatus == 1
                ),
                timeDesc = reply.replyControl.timeDesc,
                emotes = reply.content.emote.values.map { Emote.fromEmote(it) },
                pictures = reply.content.pictures.map { Picture.fromPicture(it) },
                replies = reply.replies.map { fromReply(it) },
                repliesCount = reply.count,
                isPinned = isPinned,
                likes = reply.like.toLong(),
                action = reply.action,
                ctime = reply.ctime.toLong(),
                location = reply.replyControl.location.asLocation(),
                upLiked = reply.upAction.like,
                upReplied = reply.upAction.reply,
                root = reply.root,
                dialog = reply.dialog,
                mentions = reply.content.atNameToMid,
                links = reply.content.jumpUrl.map { (key, link) ->
                    Link(
                        key = key,
                        title = link.title,
                        url = link.pcUrl.ifBlank { link.appUrlSchema },
                        isSearch = link.extra?.isWordSearch == true,
                        isGoods = (link.extra?.goodsCmControl ?: 0) > 0
                    )
                }
            )
        }

        fun fromReplyInfo(
            reply: bilibili.main.community.reply.v1.ReplyInfo,
            isPinned: Boolean = false,
            actionKnown: Boolean = true
        ): Comment {
            return Comment(
                rpid = reply.id,
                mid = reply.mid,
                oid = reply.oid,
                type = reply.type,
                parent = reply.parent,
                content = reply.content.message.splitWithEmotes(*reply.content.emoteMap.keys.toTypedArray()),
                member = Member(
                    mid = reply.mid,
                    avatar = reply.member.face,
                    name = reply.member.name,
                    level = reply.member.level.toInt(),
                    officialType = reply.member.officialVerifyType.toInt(),
                    isVip = reply.member.vipStatus == 1L
                ),
                timeDesc = reply.replyControl.timeDesc,
                emotes = reply.content.emoteMap.values.map { Emote.fromEmote(it) },
                pictures = reply.content.picturesList.map { Picture.fromPicture(it) },
                replies = reply.repliesList.map { fromReplyInfo(it, actionKnown = actionKnown) },
                // App 接口直接下发数字，文案只在缺省时兜底
                repliesCount = reply.count
                    .takeIf { it > 0 }
                    ?.coerceAtMost(Int.MAX_VALUE.toLong())
                    ?.toInt()
                    ?: runCatching {
                        replyCountRegex.find(reply.replyControl.subReplyEntryText.orEmpty())?.value?.toInt()
                    }.getOrNull() ?: 0,
                isPinned = isPinned || reply.replyControl.isUpTop ||
                    reply.replyControl.isAdminTop || reply.replyControl.isVoteTop,
                likes = reply.like,
                action = if (actionKnown) reply.replyControl.action.toInt() else null,
                ctime = reply.ctime,
                location = reply.replyControl.location.asLocation(),
                upLiked = reply.replyControl.upLike,
                upReplied = reply.replyControl.upReply,
                root = reply.root,
                dialog = reply.dialog,
                mentions = reply.content.atNameToMidMap,
                links = reply.content.urlMap.map { (key, link) ->
                    Link(
                        key = key,
                        title = link.title,
                        url = link.pcUrl.ifBlank { link.appUrlSchema },
                        isSearch = link.extra.isWordSearch,
                        isGoods = link.extra.goodsItemId > 0 || link.extra.goodsCmControl > 0
                    )
                }
            )
        }
    }

    data class Member(
        val mid: Long,
        val avatar: String,
        val name: String,
        /** 0 表示未知 */
        val level: Int = 0,
        /** 认证：-1 没有、0 个人、1 机构 */
        val officialType: Int = -1,
        val isVip: Boolean = false
    )

    data class Emote(
        val text: String,
        val url: String,
        val size: EmoteSize
    ) {
        companion object {
            fun fromEmote(emote: dev.aaa1115910.biliapi.http.entity.reply.CommentData.Reply.Content.Emote): Emote {
                return Emote(
                    text = emote.text,
                    url = emote.url,
                    size = if (emote.meta.size == 1) EmoteSize.Small else EmoteSize.Large
                )
            }

            fun fromEmote(emote: bilibili.main.community.reply.v1.Emote): Emote {
                return Emote(
                    text = emote.text,
                    url = emote.url,
                    size = if (emote.size == 1L) EmoteSize.Small else EmoteSize.Large
                )
            }
        }
    }
}

enum class EmoteSize(val fontSize: Int) {
    Small(20), Large(20)
}

private fun String.splitWithEmotes(vararg emotes: String): List<String> {
    // 没有表情时空分隔符会把正文切成一个个字
    if (emotes.isEmpty()) return listOf(this)
    val delimiter = emotes.joinToString("|") { Regex.escape(it) }
    val regex = Regex("(?=$delimiter)|(?<=$delimiter)")
    return this.split(regex)
}