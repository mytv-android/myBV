package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.message.ChatContent
import dev.aaa1115910.biliapi.entity.message.ChatMessage
import dev.aaa1115910.biliapi.entity.message.ChatMessagePage
import dev.aaa1115910.biliapi.entity.message.ChatPeer
import dev.aaa1115910.biliapi.entity.message.ChatSent
import dev.aaa1115910.biliapi.entity.message.ChatSession
import dev.aaa1115910.biliapi.entity.message.ChatSessionPage
import dev.aaa1115910.biliapi.entity.message.MessageUnread
import dev.aaa1115910.biliapi.entity.message.Notice
import dev.aaa1115910.biliapi.entity.message.NoticeComment
import dev.aaa1115910.biliapi.entity.message.NoticeCursor
import dev.aaa1115910.biliapi.entity.message.NoticeLink
import dev.aaa1115910.biliapi.entity.message.NoticePage
import dev.aaa1115910.biliapi.entity.message.NoticeType
import dev.aaa1115910.biliapi.entity.message.NoticeUser
import dev.aaa1115910.biliapi.entity.reply.UploadedImage
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.koin.core.annotation.Single
import java.util.UUID

/** 消息中心：四类通知、私信会话和聊天、未读数。 */
@Single
class MessageRepository(private val session: BiliSessionApi) {
    companion object {
        private const val REFERER = "https://message.bilibili.com/"
        private const val SESSION_PATH = "/session_svr/v1/session_svr"
        private const val PAGE_SIZE = 20

        /** 发出后多久内可以撤回 */
        const val RECALL_WINDOW_SECONDS = 120L
        const val MAX_IMAGE_BYTES = 24L * 1024 * 1024

        private val systemLinkRegex = Regex("""#\{([^{}]*)\}\{"?([^"{}]*)"?\}""")
        private val json get() = BiliSessionApi.json
    }

    private val webParams = mapOf<String, Any?>("build" to 0, "mobi_app" to "web")

    /** 每次启动一个设备号，发私信要带 */
    private val deviceId = UUID.randomUUID().toString().uppercase()

    // ---------- 未读数 ----------

    private val _unread = MutableStateFlow(MessageUnread())

    /** 全 App 共用的未读数，[refreshUnread] 之后更新。没登录时全是 0。 */
    val unread: StateFlow<MessageUnread> = _unread.asStateFlow()

    /** 两个接口互不影响：一个失败时保留它原来的数字。都失败才抛异常。 */
    suspend fun refreshUnread() {
        if (!session.isLoggedIn) {
            _unread.value = MessageUnread()
            return
        }
        val mid = session.mid
        coroutineScope {
            val feed = async {
                runCatching {
                    session.fetch<FeedUnread>("/x/msgfeed/unread", webParams, login = true, referer = REFERER)
                }
            }
            val chat = async {
                runCatching {
                    session.fetch<ChatUnread>(
                        "$SESSION_PATH/single_unread",
                        webParams + mapOf("unread_type" to 0, "show_unfollow_list" to 1, "show_dustbin" to 0),
                        host = BiliSessionApi.VC,
                        login = true,
                        referer = REFERER,
                    )
                }
            }
            val feedResult = feed.await()
            val chatResult = chat.await()
            // 途中换了账号，旧账号的数字不能写进来
            if (session.mid != mid) return@coroutineScope
            _unread.update { old ->
                val counts = feedResult.getOrNull()
                old.copy(
                    reply = counts?.reply ?: old.reply,
                    at = counts?.at ?: old.at,
                    like = counts?.like ?: old.like,
                    system = counts?.system ?: old.system,
                    chat = chatResult.getOrNull()?.total ?: old.chat,
                )
            }
            if (feedResult.isFailure && chatResult.isFailure) throw feedResult.exceptionOrNull()!!
        }
    }

    /** 打开某类通知后服务器会清掉它的未读数，本地跟着清。 */
    fun markNoticeRead(type: NoticeType) = _unread.update { it.cleared(type) }

    fun reduceChatUnread(count: Int) = _unread.update { it.copy(chat = (it.chat - count).coerceAtLeast(0)) }

    // ---------- 通知 ----------

    /** 回复我的、@ 我的、收到的赞。第一页的 [NoticePage.items] 里新来的标 [Notice.isNew]。 */
    suspend fun getNotices(type: NoticeType, cursor: NoticeCursor? = null): NoticePage {
        if (type == NoticeType.System) return getSystemNotices(cursor)
        val timeKey = when (type) {
            NoticeType.Reply -> "reply_time"
            NoticeType.At -> "at_time"
            else -> "like_time"
        }
        val params = webParams + mapOf(
            "platform" to "web",
            "id" to cursor?.id,
            timeKey to cursor?.time,
        )
        if (type == NoticeType.Like) {
            val data = session.fetch<LikeFeed>("/x/msgfeed/like", params, login = true, referer = REFERER)
            val latest = data.latest?.items.orEmpty().map { it.toNotice(type, isNew = true) }
            val total = data.total?.items.orEmpty().map { it.toNotice(type) }
            return NoticePage(
                items = (latest + total).distinctBy { it.id },
                next = data.total?.cursor.toCursor(),
            )
        }
        val data = session.fetch<FeedPage>("/x/msgfeed/${type.key}", params, login = true, referer = REFERER)
        return NoticePage(
            items = data.items.orEmpty().map { it.toNotice(type) },
            next = data.cursor.toCursor(),
        )
    }

    private suspend fun getSystemNotices(cursor: NoticeCursor?): NoticePage {
        val data = session.get(
            "/x/sys-msg/query_notify_list",
            webParams + mapOf("page_size" to PAGE_SIZE, "cursor" to cursor?.id),
            host = BiliSessionApi.MESSAGE,
            login = true,
            referer = REFERER,
        )
        // data 通常直接是数组；没有通知时是空对象
        val items = (data as? JsonArray).orEmpty().map { json.decodeFromJsonElement<SystemNotice>(it) }
        return NoticePage(
            items = items.map { it.toNotice() },
            next = items.lastOrNull()?.cursor?.takeIf { it > 0L && items.size >= PAGE_SIZE }
                ?.let { NoticeCursor(it, 0L) },
        )
    }

    /** 系统通知要显式上报看到哪一条，其余三类打开就算已读。 */
    suspend fun markSystemRead(cursor: Long) {
        session.get(
            "/x/sys-msg/update_cursor",
            mapOf("csrf" to session.csrf, "cursor" to cursor),
            host = BiliSessionApi.MESSAGE,
            login = true,
            referer = REFERER,
        )
    }

    suspend fun deleteNotice(account: WriteAccount, notice: Notice) {
        if (notice.type == NoticeType.System) {
            session.postJson(
                "/x/sys-msg/del_notify_list",
                buildJsonObject {
                    put("csrf", session.csrf)
                    putJsonArray("ids") { add(notice.id) }
                    putJsonArray("station_ids") {}
                    put("type", 4)
                    put("mobi_app", "android")
                },
                host = BiliSessionApi.MESSAGE,
                account = account,
                query = mapOf("mobi_app" to "android"),
                referer = REFERER,
            )
        } else {
            session.postForm(
                "/x/msgfeed/del",
                webParams + mapOf("tp" to notice.type.deleteCode, "id" to notice.id),
                account = account,
                referer = REFERER,
            )
        }
    }

    /** 这条内容再有人点赞时要不要提醒。只有点赞通知支持。 */
    suspend fun muteLikeNotice(account: WriteAccount, id: Long, mute: Boolean) {
        session.postForm(
            "/x/msgfeed/notice",
            webParams + mapOf(
                "platform" to "web",
                "tp" to 0,
                "id" to id,
                "notice_state" to if (mute) 1 else 0,
            ),
            account = account,
            referer = REFERER,
        )
    }

    // ---------- 会话 ----------

    /** @param before 上一页最后一条的 [ChatSession.sortTime]，null 表示第一页 */
    suspend fun getSessions(before: Long? = null): ChatSessionPage {
        val data = session.fetch<SessionList>(
            "$SESSION_PATH/get_sessions",
            webParams + mapOf(
                "session_type" to 1,
                "group_fold" to 1,
                "unfollow_fold" to 0,
                "sort_rule" to 2,
                "size" to PAGE_SIZE,
                "end_ts" to before,
            ),
            host = BiliSessionApi.VC,
            login = true,
            wbi = true,
            referer = REFERER,
        )
        val list = data.sessions.orEmpty()
        val users = getUsers(list.filter { it.type == ChatSession.TYPE_USER && it.account == null }.map { it.talkerId })
        return ChatSessionPage(list.map { it.toSession(users[it.talkerId]) }, data.hasMore == 1)
    }

    /** 名字和头像单独一个接口，每次最多问 20 个；问不到时会话里只显示编号。 */
    private suspend fun getUsers(mids: List<Long>): Map<Long, NoticeUser> = coroutineScope {
        mids.distinct().chunked(20).map { part ->
            async {
                runCatching {
                    session.fetch<List<UserCard>>(
                        "/account/v1/user/cards",
                        webParams + ("uids" to part.joinToString(",")),
                        host = BiliSessionApi.VC,
                        login = true,
                        referer = REFERER,
                    )
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten().associate { it.mid to NoticeUser(it.mid, it.name, it.face) }
    }

    suspend fun getPeer(mid: Long): ChatPeer {
        val data = session.fetch<PeerCard>("/x/web-interface/card", mapOf("mid" to mid, "photo" to false))
        return ChatPeer(mid, data.card.name, data.card.face, data.follower, data.following)
    }

    /** @param upTo 看到哪一条；null 表示全部 */
    suspend fun markSessionRead(account: WriteAccount, talkerId: Long, type: Int, upTo: Long?) =
        sessionAction("update_ack", account, talkerId, type, mapOf("ack_seqno" to upTo))

    suspend fun setSessionPinned(account: WriteAccount, talkerId: Long, type: Int, pinned: Boolean) =
        sessionAction("set_top", account, talkerId, type, mapOf("op_type" to if (pinned) 0 else 1))

    /** 只从会话列表里移走，聊天记录还在。 */
    suspend fun removeSession(account: WriteAccount, talkerId: Long, type: Int) =
        sessionAction("remove_session", account, talkerId, type, emptyMap())

    suspend fun setSessionMuted(account: WriteAccount, talkerId: Long, type: Int, muted: Boolean) {
        session.postForm(
            "/link_setting/v1/link_setting/set_msg_dnd",
            webParams + mapOf(
                "uid" to account.mid,
                (if (type == ChatSession.TYPE_GROUP) "dnd_group_id" else "dnd_uid") to talkerId,
                "setting" to if (muted) 1 else 0,
            ),
            host = BiliSessionApi.VC,
            account = account,
            referer = REFERER,
        )
    }

    private suspend fun sessionAction(
        name: String,
        account: WriteAccount,
        talkerId: Long,
        type: Int,
        extra: Map<String, Any?>,
    ) {
        session.postForm(
            "$SESSION_PATH/$name",
            webParams + mapOf("talker_id" to talkerId, "session_type" to type) + extra,
            host = BiliSessionApi.VC,
            account = account,
            referer = REFERER,
        )
    }

    // ---------- 聊天 ----------

    /** 每页 20 条，[before] 是上一页的 [ChatMessagePage.minSeq]，null 表示最新一页。 */
    suspend fun getMessages(talkerId: Long, type: Int, before: Long? = null): ChatMessagePage {
        val data = session.fetch<MessageList>(
            "/svr_sync/v1/svr_sync/fetch_session_msgs",
            webParams + mapOf(
                "talker_id" to talkerId,
                "session_type" to type,
                "size" to PAGE_SIZE,
                "sender_device_id" to 1,
                "end_seqno" to before,
            ),
            host = BiliSessionApi.VC,
            login = true,
            wbi = true,
            referer = REFERER,
        )
        val raw = data.messages.orEmpty()
        return ChatMessagePage(
            messages = raw.asReversed().mapNotNull { it.toMessage() },
            emotes = data.emotes.orEmpty().associate { it.text to it.url.ifBlank { it.uri } },
            hasMore = data.hasMore == 1,
            minSeq = raw.minOfOrNull { it.seq } ?: 0L,
            maxSeq = raw.maxOfOrNull { it.seq } ?: 0L,
        )
    }

    suspend fun sendText(account: WriteAccount, talkerId: Long, text: String): ChatSent =
        send(account, talkerId, 1, buildJsonObject { put("content", text) }.toString())

    suspend fun sendImage(account: WriteAccount, talkerId: Long, image: UploadedImage, format: String): ChatSent =
        send(
            account, talkerId, 2,
            buildJsonObject {
                put("url", image.url)
                put("height", image.height)
                put("width", image.width)
                put("imageType", format)
                put("original", 1)
                put("size", image.size)
            }.toString(),
        )

    /** 撤回自己发的，发出 2 分钟内有效。 */
    suspend fun recall(account: WriteAccount, talkerId: Long, message: ChatMessage) {
        send(account, talkerId, 5, message.key.toString())
    }

    private suspend fun send(account: WriteAccount, talkerId: Long, msgType: Int, content: String): ChatSent {
        val data = session.postForm(
            "/web_im/v1/web_im/send_msg",
            webParams + mapOf(
                "msg[sender_uid]" to account.mid,
                "msg[receiver_id]" to talkerId,
                "msg[receiver_type]" to 1,
                "msg[msg_type]" to msgType,
                "msg[msg_status]" to 0,
                "msg[dev_id]" to deviceId,
                "msg[timestamp]" to System.currentTimeMillis() / 1000,
                "msg[new_face_version]" to 1,
                "msg[content]" to content,
                "from_firework" to 0,
            ),
            host = BiliSessionApi.VC,
            account = account,
            query = mapOf(
                "w_sender_uid" to account.mid,
                "w_receiver_id" to talkerId,
                "w_dev_id" to deviceId,
            ),
            wbi = true,
            referer = REFERER,
        ) as? JsonObject
        val hit = data?.get("key_hit_infos") as? JsonObject
        return ChatSent(
            key = data?.long("msg_key") ?: 0L,
            toast = hit?.string("toast").orEmpty(),
        )
    }

    // ---------- 解析 ----------

    private fun JsonObject.string(key: String): String =
        (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.long(key: String): Long? = (get(key) as? JsonPrimitive)?.longOrNull

    private fun RawCursor?.toCursor(): NoticeCursor? =
        this?.takeIf { !it.isEnd && it.id > 0L }?.let { NoticeCursor(it.id, it.time) }

    private fun FeedItem.toNotice(type: NoticeType, isNew: Boolean = false): Notice {
        val people = (users.orEmpty() + listOfNotNull(user)).map { NoticeUser(it.mid, it.nickname, it.avatar) }
        // 赞的是评论时 item_id 是评论编号，其余两类都带评论区信息
        val comment = if (type != NoticeType.Like && item.subjectId > 0L && item.businessId > 0L && item.sourceId > 0L) {
            NoticeComment(
                oid = item.subjectId,
                type = item.businessId,
                root = item.rootId.takeIf { it > 0L } ?: item.sourceId,
                rpid = item.sourceId,
            )
        } else null
        return Notice(
            id = id,
            type = type,
            users = people,
            userCount = counts.coerceAtLeast(people.size),
            title = item.title,
            text = item.sourceContent,
            quote = item.targetReplyContent.ifBlank { item.rootReplyContent }.ifBlank { item.desc },
            image = item.image,
            business = item.business,
            url = item.uri,
            nativeUrl = item.nativeUri,
            time = maxOf(replyTime, atTime, likeTime),
            muted = noticeState == 1,
            isNew = isNew,
            comment = comment,
        )
    }

    private fun SystemNotice.toNotice(): Notice {
        // 正文可能再包一层 {"web":"…"}；链接写成 #{文字}{"网址"}
        val body = runCatching { (json.parseToJsonElement(content) as? JsonObject)?.string("web") }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: content
        val links = mutableListOf<NoticeLink>()
        val text = systemLinkRegex.replace(body) { match ->
            val (label, url) = match.destructured
            if (url.isNotBlank()) links += NoticeLink(label.ifBlank { url }, url)
            label.ifBlank { url }
        }
        return Notice(
            id = id,
            type = NoticeType.System,
            title = title,
            text = text.trim(),
            links = links,
            // 上报已读用的是 cursor，不是 id
            time = cursor,
            timeText = timeAt,
        )
    }

    private fun RawSession.toSession(user: NoticeUser?): ChatSession {
        val group = type == ChatSession.TYPE_GROUP
        return ChatSession(
            talkerId = talkerId,
            type = type,
            name = when {
                group -> groupName
                account != null -> account.name
                else -> user?.name.orEmpty()
            }.ifBlank { talkerId.toString() },
            avatar = when {
                group -> groupCover
                account != null -> account.avatar
                else -> user?.face.orEmpty()
            },
            summary = lastMessage?.summary().orEmpty(),
            time = lastMessage?.timestamp?.takeIf { it > 0L } ?: (sessionTime / 1_000_000L),
            sortTime = sessionTime,
            unread = unread + notifyUnread,
            pinned = topTime > 0L,
            muted = muted == 1,
            maxSeq = maxSeq,
            isSystem = systemType != 0,
            live = liveStatus == 1,
        )
    }

    private fun RawMessage.summary(): String {
        if (status == 1 || status == 2 || type == 5) return "撤回了一条消息"
        return when (val body = parseContent()) {
            is ChatContent.Text -> body.text
            is ChatContent.Image -> "[图片]"
            is ChatContent.Card -> "[${body.label}] ${body.title}"
            is ChatContent.Notify -> body.title.ifBlank { body.text }
            is ChatContent.Tip -> body.text
            ChatContent.Unsupported -> "[暂不支持的消息]"
        }.replace('\n', ' ')
    }

    /** 撤回指令本身不显示：被撤回的那条已经标了状态。 */
    private fun RawMessage.toMessage(): ChatMessage? {
        if (type == 5 || status == 2) return null
        return ChatMessage(
            seq = seq,
            key = key,
            senderMid = sender,
            time = timestamp,
            content = parseContent(),
            recalled = status == 1,
        )
    }

    private fun RawMessage.parseContent(): ChatContent {
        val body = runCatching { json.parseToJsonElement(content) as? JsonObject }.getOrNull()
            ?: return if (type == 1) ChatContent.Text(content) else ChatContent.Unsupported
        return when (type) {
            1 -> ChatContent.Text(body.string("content"))

            2, 6 -> ChatContent.Image(
                url = body.string("url"),
                width = body.long("width")?.toInt() ?: 0,
                height = body.long("height")?.toInt() ?: 0,
            )

            7 -> {
                val bvid = body.string("bvid")
                val id = body.long("id") ?: 0L
                val source = body.long("source")?.toInt() ?: 0
                ChatContent.Card(
                    label = body.string("source_desc").ifBlank {
                        when (source) {
                            4 -> "直播"
                            5 -> "视频"
                            6 -> "专栏"
                            16 -> "番剧"
                            else -> "分享"
                        }
                    },
                    title = body.string("headline").ifBlank { body.string("title") },
                    desc = body.string("author"),
                    cover = body.string("thumb"),
                    url = body.string("url").ifBlank {
                        when {
                            bvid.isNotBlank() -> "https://www.bilibili.com/video/$bvid"
                            source == 5 && id > 0L -> "https://www.bilibili.com/video/av$id"
                            source == 6 && id > 0L -> "https://www.bilibili.com/read/cv$id"
                            source == 4 && id > 0L -> "https://live.bilibili.com/$id"
                            else -> ""
                        }
                    },
                )
            }

            10 -> ChatContent.Notify(
                title = body.string("title"),
                text = body.string("text"),
                details = (body["modules"] as? JsonArray).orEmpty().mapNotNull { module ->
                    (module as? JsonObject)?.let { it.string("title") to it.string("detail") }
                },
                links = listOf("", "_2", "_3").mapNotNull { suffix ->
                    body.string("jump_uri$suffix").takeIf { it.isNotBlank() }?.let { url ->
                        NoticeLink(body.string("jump_text$suffix").ifBlank { "查看详情" }, url)
                    }
                },
            )

            11 -> ChatContent.Card(
                label = "视频",
                title = body.string("title").ifBlank { "内容已失效" },
                desc = (body["attach_msg"] as? JsonObject)?.string("content").orEmpty(),
                cover = body.string("cover"),
                url = body.string("bvid").takeIf { it.isNotBlank() }
                    ?.let { "https://www.bilibili.com/video/$it" }.orEmpty(),
            )

            12 -> ChatContent.Card(
                label = "专栏",
                title = body.string("title"),
                desc = body.string("summary"),
                cover = ((body["image_urls"] as? JsonArray)?.firstOrNull() as? JsonPrimitive)
                    ?.contentOrNull.orEmpty(),
                url = body.long("rid")?.let { "https://www.bilibili.com/read/cv$it" }.orEmpty(),
            )

            13 -> ChatContent.Card(
                label = "图文",
                title = body.string("title"),
                desc = "",
                cover = body.string("pic_url"),
                url = body.string("jump_url"),
            )

            14 -> ChatContent.Card(
                label = body.string("source").ifBlank { "分享" },
                title = body.string("title"),
                desc = body.string("author"),
                cover = body.string("cover"),
                url = body.string("url"),
            )

            18 -> ChatContent.Tip(tipText(body["content"]))

            else -> ChatContent.Unsupported
        }
    }

    /** 系统提示的正文是一段 JSON 文本：[{"text":"…","color_day":…}] */
    private fun tipText(content: JsonElement?): String {
        val raw = (content as? JsonPrimitive)?.contentOrNull ?: content?.toString().orEmpty()
        val parts = runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return raw
        return parts.joinToString("") { (it as? JsonObject)?.string("text").orEmpty() }
    }

    // ---------- 接口数据 ----------

    @Serializable
    private data class FeedUnread(
        val reply: Int = 0,
        val at: Int = 0,
        val like: Int = 0,
        @SerialName("sys_msg")
        val system: Int = 0,
    )

    @Serializable
    private data class ChatUnread(
        @SerialName("follow_unread")
        val follow: Int = 0,
        @SerialName("unfollow_unread")
        val unfollow: Int = 0,
        @SerialName("biz_msg_follow_unread")
        val notifyFollow: Int = 0,
        @SerialName("biz_msg_unfollow_unread")
        val notifyUnfollow: Int = 0,
    ) {
        val total: Int get() = follow + unfollow + notifyFollow + notifyUnfollow
    }

    @Serializable
    private data class RawCursor(
        @SerialName("is_end")
        val isEnd: Boolean = false,
        val id: Long = 0L,
        val time: Long = 0L,
    )

    @Serializable
    private data class FeedPage(val cursor: RawCursor? = null, val items: List<FeedItem>? = null)

    @Serializable
    private data class LikeFeed(val latest: FeedPage? = null, val total: FeedPage? = null)

    @Serializable
    private data class FeedUser(val mid: Long = 0L, val nickname: String = "", val avatar: String = "")

    @Serializable
    private data class FeedItem(
        val id: Long = 0L,
        val user: FeedUser? = null,
        val users: List<FeedUser>? = null,
        val item: Item = Item(),
        val counts: Int = 0,
        @SerialName("reply_time")
        val replyTime: Long = 0L,
        @SerialName("at_time")
        val atTime: Long = 0L,
        @SerialName("like_time")
        val likeTime: Long = 0L,
        @SerialName("notice_state")
        val noticeState: Int = 0,
    ) {
        @Serializable
        data class Item(
            @SerialName("subject_id")
            val subjectId: Long = 0L,
            @SerialName("root_id")
            val rootId: Long = 0L,
            @SerialName("source_id")
            val sourceId: Long = 0L,
            @SerialName("business_id")
            val businessId: Long = 0L,
            val business: String = "",
            val title: String = "",
            val desc: String = "",
            val image: String = "",
            val uri: String = "",
            @SerialName("native_uri")
            val nativeUri: String = "",
            @SerialName("root_reply_content")
            val rootReplyContent: String = "",
            @SerialName("source_content")
            val sourceContent: String = "",
            @SerialName("target_reply_content")
            val targetReplyContent: String = "",
        )
    }

    @Serializable
    private data class SystemNotice(
        val id: Long = 0L,
        val cursor: Long = 0L,
        val title: String = "",
        val content: String = "",
        @SerialName("time_at")
        val timeAt: String = "",
    )

    @Serializable
    private data class SessionList(
        @SerialName("session_list")
        val sessions: List<RawSession>? = null,
        @SerialName("has_more")
        val hasMore: Int = 0,
    )

    @Serializable
    private data class RawSession(
        @SerialName("talker_id")
        val talkerId: Long = 0L,
        @SerialName("session_type")
        val type: Int = 1,
        @SerialName("top_ts")
        val topTime: Long = 0L,
        @SerialName("group_name")
        val groupName: String = "",
        @SerialName("group_cover")
        val groupCover: String = "",
        @SerialName("is_dnd")
        val muted: Int = 0,
        @SerialName("session_ts")
        val sessionTime: Long = 0L,
        @SerialName("unread_count")
        val unread: Int = 0,
        @SerialName("biz_msg_unread_count")
        val notifyUnread: Int = 0,
        @SerialName("last_msg")
        val lastMessage: RawMessage? = null,
        @SerialName("max_seqno")
        val maxSeq: Long = 0L,
        @SerialName("system_msg_type")
        val systemType: Int = 0,
        @SerialName("account_info")
        val account: Account? = null,
        @SerialName("live_status")
        val liveStatus: Int = 0,
    ) {
        @Serializable
        data class Account(
            val name: String = "",
            @SerialName("pic_url")
            val avatar: String = "",
        )
    }

    @Serializable
    private data class MessageList(
        val messages: List<RawMessage>? = null,
        @SerialName("has_more")
        val hasMore: Int = 0,
        @SerialName("e_infos")
        val emotes: List<RawEmote>? = null,
    )

    @Serializable
    private data class RawEmote(val text: String = "", val url: String = "", val uri: String = "")

    @Serializable
    private data class RawMessage(
        @SerialName("sender_uid")
        val sender: Long = 0L,
        @SerialName("msg_type")
        val type: Int = 0,
        val content: String = "",
        @SerialName("msg_seqno")
        val seq: Long = 0L,
        val timestamp: Long = 0L,
        @SerialName("msg_key")
        val key: Long = 0L,
        @SerialName("msg_status")
        val status: Int = 0,
    )

    @Serializable
    private data class UserCard(val mid: Long = 0L, val name: String = "", val face: String = "")

    @Serializable
    private data class PeerCard(
        val card: Card = Card(),
        val following: Boolean = false,
        val follower: Long = 0L,
    ) {
        @Serializable
        data class Card(val name: String = "", val face: String = "")
    }
}
