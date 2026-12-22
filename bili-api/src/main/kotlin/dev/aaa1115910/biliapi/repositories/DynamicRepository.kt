package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.user.DynamicAdditional
import dev.aaa1115910.biliapi.entity.user.DynamicBlock
import dev.aaa1115910.biliapi.entity.user.DynamicData
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicParser
import dev.aaa1115910.biliapi.entity.user.DynamicPost
import dev.aaa1115910.biliapi.entity.user.DynamicReaction
import dev.aaa1115910.biliapi.entity.user.DynamicReactionPage
import dev.aaa1115910.biliapi.entity.user.DynamicReplyRule
import dev.aaa1115910.biliapi.entity.user.DynamicReportReason
import dev.aaa1115910.biliapi.entity.user.DynamicRepost
import dev.aaa1115910.biliapi.entity.user.DynamicRepostPage
import dev.aaa1115910.biliapi.entity.user.DynamicTextNode
import dev.aaa1115910.biliapi.entity.user.DynamicTopic
import dev.aaa1115910.biliapi.entity.user.DynamicUp
import dev.aaa1115910.biliapi.entity.user.DynamicUpPage
import dev.aaa1115910.biliapi.entity.user.VoteDraft
import dev.aaa1115910.biliapi.entity.user.VoteInfo
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.util.asArray
import dev.aaa1115910.biliapi.util.asInt
import dev.aaa1115910.biliapi.util.asObject
import dev.aaa1115910.biliapi.util.child
import dev.aaa1115910.biliapi.util.flag
import dev.aaa1115910.biliapi.util.imageUrl
import dev.aaa1115910.biliapi.util.int
import dev.aaa1115910.biliapi.util.items
import dev.aaa1115910.biliapi.util.long
import dev.aaa1115910.biliapi.util.text
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.koin.core.annotation.Single
import kotlin.random.Random

/** 动态流按类型看。图文没有对应的接口参数，由调用方从「全部」里挑。 */
enum class DynamicFeedType(val value: String) {
    All("all"),
    Video("video"),
    Pgc("pgc"),
    Article("article"),
}

/**
 * 动态的读写。读的都走网页接口：App 接口不给点赞状态，也不能按类型筛。
 *
 * 写操作不自动重发；[WriteAccount] 是用户按下按钮、打开输入框时的账号，中途换号会取消。
 */
@Single
class DynamicRepository(private val session: BiliSessionApi) {

    val isLoggedIn: Boolean get() = session.isLoggedIn

    /** 自己的 mid，没登录时为 0。 */
    val selfMid: Long get() = session.mid

    // ---------- 读 ----------

    /** 关注的人的动态。 */
    suspend fun getFeed(
        type: DynamicFeedType,
        page: Int,
        offset: String,
        updateBaseline: String,
    ): DynamicData = feed(
        "/x/polymer/web-dynamic/v1/feed/all",
        mapOf(
            "type" to type.value,
            "page" to page,
            "offset" to offset.ifEmpty { null },
            "update_baseline" to updateBaseline.ifEmpty { null },
        ),
        referer = HOME,
    )

    /**
     * 某个人的动态。关注了的人从关注流里按人取；没关注的（包括自己）从他的空间取，
     * 空间接口更容易被风控拦。
     */
    suspend fun getUserFeed(mid: Long, followed: Boolean, page: Int, offset: String): DynamicData {
        val params = mapOf(
            "host_mid" to mid,
            "page" to page,
            "offset" to offset.ifEmpty { null },
        )
        if (followed && mid != selfMid) return feed("/x/polymer/web-dynamic/v1/feed/all", params, HOME)
        // 不带 WBI 签名几乎每次都是 -352
        suspend fun fromSpace() = feed(
            "/x/polymer/web-dynamic/v1/feed/space",
            params + SPACE,
            "https://space.bilibili.com/$mid/dynamic",
            wbi = true,
            // 空间动态没登录也能看
            login = false,
        )

        var data = fromSpace()
        // 没登录时约有一半次数返回成功但什么都没有，再要几次通常就有了；一直是空的才当成真没有
        for (wait in EMPTY_RETRY_MS) {
            if (offset.isNotEmpty() || data.dynamics.isNotEmpty() || data.historyOffset.isNotEmpty()) break
            delay(wait)
            data = fromSpace()
        }
        return data
    }

    private suspend fun feed(
        path: String,
        params: Map<String, Any?>,
        referer: String,
        wbi: Boolean = false,
        login: Boolean = true,
    ): DynamicData {
        val data = session.get(
            path,
            COMMON + params + ("features" to DynamicParser.LIST_FEATURES),
            login = login,
            wbi = wbi,
            referer = referer,
        ).asObject() ?: throw emptyResponse()
        return DynamicData(
            dynamics = data["items"].asArray().orEmpty().mapNotNull { DynamicItem.fromWebJson(it) },
            hasMore = data.flag("has_more"),
            historyOffset = data.text("offset"),
            updateBaseline = data.text("update_baseline"),
            newCount = data.int("update_num"),
        )
    }

    /** 从 [baseline] 之后又来了几条新动态。 */
    suspend fun getNewCount(type: DynamicFeedType, baseline: String): Int = session.get(
        "/x/polymer/web-dynamic/v1/feed/all/update",
        mapOf("type" to type.value, "update_baseline" to baseline),
        login = true,
        referer = HOME,
    ).asObject()?.int("update_num") ?: 0

    suspend fun getDetail(id: String): DynamicItem {
        val data = session.get(
            "/x/polymer/web-dynamic/v1/detail",
            COMMON + DETAIL + mapOf("id" to id, "features" to DynamicParser.DETAIL_FEATURES),
            wbi = true,
            referer = HOME,
        )
        val item = data.asObject()?.get("item") ?: throw emptyResponse()
        return DynamicItem.fromWebJson(item)
            ?: throw BiliApiException(0, "这条动态在 App 里显示不了", BiliErrorKind.Server)
    }

    /** 图文、专栏的全文，列表和详情接口里的正文可能只有开头。 */
    suspend fun getContent(id: String): List<DynamicBlock> {
        val data = session.get(
            "/x/polymer/web-dynamic/v1/opus/detail",
            mapOf("timezone_offset" to -480, "id" to id, "features" to CONTENT_FEATURES),
            referer = HOME,
        )
        val item = data.asObject()?.child("item") ?: throw emptyResponse()
        return DynamicParser.parseBlocks(item)
    }

    /** 顶部的头像栏：正在直播的在前，然后按最近更新排。 */
    suspend fun getPortal(): DynamicUpPage {
        val data = session.get(
            "/x/polymer/web-dynamic/v1/portal", mapOf("up_list_more" to 1), login = true, referer = HOME,
        ).asObject() ?: throw emptyResponse()
        // 不带 up_list_more 时直接是数组
        val list = data["up_list"]
        val page = list.asObject()
        val ups = (page?.items("items") ?: list.asArray().orEmpty().mapNotNull { it.asObject() }).map { it.toUp() }
        val live = data.child("live_users")?.items("items").orEmpty().map { user ->
            user.toUp().copy(liveRoom = user.long("room_id"))
        }
        val rooms = live.associate { it.mid to it.liveRoom }
        val updated = ups.filter { it.hasUpdate }.mapTo(HashSet()) { it.mid }
        return DynamicUpPage(
            ups = (live.map { it.copy(hasUpdate = it.mid in updated) } +
                ups.map { it.copy(liveRoom = rooms[it.mid] ?: 0L) }).distinctBy { it.mid },
            offset = page?.text("offset").orEmpty(),
            hasMore = page?.flag("has_more") == true,
        )
    }

    /** 头像栏接着往后翻。 */
    suspend fun getMoreUps(offset: String): DynamicUpPage {
        val data = session.get(
            "/x/polymer/web-dynamic/v1/uplist",
            mapOf("offset" to offset, "platform" to "web"),
            login = true,
            referer = HOME,
        ).asObject() ?: throw emptyResponse()
        return DynamicUpPage(data.items("items").map { it.toUp() }, data.text("offset"), data.flag("has_more"))
    }

    private fun JsonObject.toUp() = DynamicUp(
        mid = long("mid"),
        name = text("uname"),
        avatar = imageUrl(text("face")),
        hasUpdate = flag("has_update"),
    )

    /** 谁转发了，写了什么。 */
    suspend fun getReposts(id: String, offset: String): DynamicRepostPage {
        val data = session.get(
            "/x/polymer/web-dynamic/v1/detail/forward",
            mapOf("id" to id, "offset" to offset.ifEmpty { null }),
            referer = HOME,
        ).asObject() ?: throw emptyResponse()
        return DynamicRepostPage(
            items = data.items("items").mapNotNull { it.toRepost() },
            total = data.int("total"),
            offset = data.text("offset"),
            hasMore = data.flag("has_more"),
        )
    }

    private fun JsonObject.toRepost(): DynamicRepost? {
        // 有的返回精简格式，有的返回完整的动态
        val modules = child("modules")
        val author = child("user") ?: modules?.child("module_author") ?: return null
        val body = child("desc") ?: modules?.child("module_dynamic")?.child("desc")
        return DynamicRepost(
            id = text("id_str"),
            mid = author.long("mid"),
            name = author.text("name").ifEmpty { author.text("uname") },
            avatar = imageUrl(author.text("face")),
            time = text("pub_time").ifEmpty { author.text("pub_time") },
            text = body?.text("text").orEmpty(),
            nodes = body?.let { DynamicParser.parseNodes(it) }.orEmpty(),
        )
    }

    /** 谁点了赞、转发了。 */
    suspend fun getReactions(id: String, offset: String): DynamicReactionPage {
        val data = session.get(
            "/x/polymer/web-dynamic/v1/detail/reaction",
            mapOf("id" to id, "offset" to offset.ifEmpty { null }),
            referer = HOME,
        ).asObject() ?: throw emptyResponse()
        return DynamicReactionPage(
            items = data.items("items").map {
                DynamicReaction(it.long("mid"), it.text("name"), imageUrl(it.text("face")), it.text("action"))
            },
            total = data.int("total"),
            offset = data.text("offset"),
            hasMore = data.flag("has_more"),
        )
    }

    // ---------- 互动 ----------

    suspend fun setLike(account: WriteAccount, id: String, like: Boolean) {
        session.postJson(
            "/x/dynamic/feed/dyn/thumb",
            buildJsonObject {
                put("dyn_id_str", id)
                put("up", if (like) 1 else 2)
                put("spmid", "333.1365.0.0")
            },
            account = account,
            referer = HOME,
        )
    }

    /** 预约或取消预约，返回服务器给的新状态；没给时返回 null。 */
    suspend fun toggleReserve(account: WriteAccount, dynamicId: String, reserve: DynamicAdditional.Reserve): Int? {
        val data = session.postJson(
            "/x/dynamic/feed/reserve/click",
            buildJsonObject {
                put("reserve_id", reserve.id)
                put("cur_btn_status", reserve.status)
                put("dynamic_id_str", dynamicId)
                put("reserve_total", reserve.total)
            },
            account = account,
            referer = HOME,
        ).asObject()
        return data?.get("final_btn_status")?.asInt()
    }

    suspend fun report(
        account: WriteAccount,
        id: String,
        authorMid: Long,
        reason: DynamicReportReason,
        detail: String,
    ) {
        session.postJson(
            "/x/dynamic/feed/dynamic_report/add",
            buildJsonObject {
                put("accused_uid", authorMid)
                put("dynamic_id", id)
                put("reason_type", reason.code)
                put("reason_desc", if (reason.needsDetail) detail.trim() else null)
            },
            account = account,
            referer = HOME,
        )
    }

    // ---------- 投票 ----------

    suspend fun getVote(voteId: Long): VoteInfo {
        val data = session.get("/x/vote/vote_info", mapOf("vote_id" to voteId), referer = HOME).asObject()
            ?: throw emptyResponse()
        val info = data.child("vote_info") ?: throw BiliApiException(-404, "投票不存在", BiliErrorKind.NotFound)
        val mine = data["my_votes"].asArray() ?: info["my_votes"].asArray()
        return info.toVote(mine.orEmpty().mapTo(HashSet()) { it.asInt() })
    }

    suspend fun vote(
        account: WriteAccount,
        vote: VoteInfo,
        choices: Set<Int>,
        anonymous: Boolean,
        dynamicId: String,
    ): VoteInfo {
        val data = session.postJson(
            "/x/vote/do_vote",
            buildJsonObject {
                put("vote_id", vote.id)
                putJsonArray("votes") { choices.sorted().forEach { add(it) } }
                put("voter_uid", account.mid)
                put("status", if (anonymous) 1 else 0)
                put("op_bit", 0)
                put("dynamic_id", dynamicId.toLongOrNull() ?: 0L)
            },
            account = account,
            referer = HOME,
        ).asObject()
        return data?.child("vote_info")?.toVote(choices)
            ?: vote.copy(myVotes = choices, joined = vote.joined + 1)
    }

    /** 返回投票编号，发动态时放进正文。 */
    suspend fun createVote(account: WriteAccount, draft: VoteDraft): Long {
        val data = session.postJson(
            "/x/vote/create",
            buildJsonObject {
                putJsonObject("vote_info") {
                    put("title", draft.title.trim())
                    put("desc", draft.desc.trim())
                    put("type", 0)
                    put("choice_cnt", draft.maxChoices)
                    put("duration", draft.durationSeconds)
                    put("only_fans_level", 0)
                    put("vote_publisher", account.mid)
                    putJsonArray("options") {
                        draft.options.forEach { option ->
                            add(buildJsonObject {
                                put("opt_desc", option.trim())
                                put("img_url", "")
                            })
                        }
                    }
                }
            },
            account = account,
            referer = HOME,
        ).asObject()
        return data?.long("vote_id")?.takeIf { it > 0L }
            ?: throw BiliApiException(0, "没有拿到投票编号，请稍后再试", BiliErrorKind.Unknown)
    }

    private fun JsonObject.toVote(myVotes: Set<Int>): VoteInfo {
        val end = long("end_time")
        return VoteInfo(
            id = long("vote_id"),
            title = text("title"),
            desc = text("desc"),
            options = items("options").map {
                VoteInfo.Option(
                    index = it.int("opt_idx"),
                    text = it.text("opt_desc"),
                    image = imageUrl(it.text("img_url")),
                    count = if ("cnt" in it) it.long("cnt") else null,
                )
            },
            maxChoices = int("choice_cnt").coerceAtLeast(1),
            joined = long("join_num").takeIf { it > 0L } ?: long("cnt"),
            endTime = end,
            finished = int("status") == VOTE_FINISHED || (end > 0L && end * 1000L < System.currentTimeMillis()),
            myVotes = myVotes,
        )
    }

    // ---------- 话题 ----------

    suspend fun searchTopics(keyword: String): List<DynamicTopic> = session.get(
        "/x/topic/pub/search",
        mapOf("keywords" to keyword, "page_size" to 20, "page_num" to 1),
        host = BiliSessionApi.APP,
        referer = HOME,
    ).asObject()?.items("topic_items").orEmpty().mapNotNull { it.toTopic() }

    /** 推荐的话题，没登录时是空的。 */
    suspend fun getHotTopics(): List<DynamicTopic> = session.get(
        "/x/topic/web/dynamic/rcmd",
        mapOf("source" to "Web", "page_size" to 25),
        referer = HOME,
    ).asObject()?.items("topic_items").orEmpty().mapNotNull { it.toTopic() }

    private fun JsonObject.toTopic(): DynamicTopic? =
        DynamicTopic(long("id"), text("name"), text("stat_desc")).takeIf { it.id > 0L && it.name.isNotBlank() }

    // ---------- 发布 ----------

    /** 发布或转发，返回新动态的编号；定时发布的可能没有，为空。 */
    suspend fun publish(account: WriteAccount, post: DynamicPost): String {
        val data = session.postJson(
            "/x/dynamic/feed/create/dyn",
            buildJsonObject {
                put("dyn_req", post.toJson(uploadId(account)))
                if (post.repostId != null) putJsonObject("web_repost_src") { put("dyn_id_str", post.repostId) }
            },
            account = account,
            query = mapOf(
                "platform" to "web",
                "x-bili-device-req-json" to """{"platform":"web","device":"pc"}""",
                "x-bili-web-req-json" to """{"spm_id":"333.999"}""",
            ),
            referer = HOME,
        ).asObject()
        return data?.text("dyn_id_str").orEmpty()
    }

    /** 改一条已经发出去的动态。调用前要自己确认线上的内容没有变过。 */
    suspend fun edit(account: WriteAccount, id: String, post: DynamicPost) {
        val uploadId = uploadId(account)
        session.postJson(
            "/x/dynamic/feed/edit/dyn",
            buildJsonObject {
                put("dyn_req", post.toJson(uploadId))
                put("dyn_id_str", id)
                if (post.repostId != null) putJsonObject("web_repost_src") { put("dyn_id_str", post.repostId) }
            },
            account = account,
            query = mapOf(
                "platform" to "web",
                "x-bili-device-req-json" to """{"platform":"web","device":"pc","spmid":"333.1368"}""",
                "w_dyn_req.upload_id" to uploadId,
                "w_dyn_req.meta" to """{"app_meta":{"from":"create.dynamic.web","mobi_app":"web"}}""",
            ),
            wbi = true,
            referer = HOME,
        )
    }

    private fun uploadId(account: WriteAccount): String =
        "${account.mid}_${System.currentTimeMillis() / 1000}_${Random.nextInt(1000, 10_000)}"

    private fun DynamicPost.toJson(uploadId: String) = buildJsonObject {
        putJsonObject("content") {
            putJsonArray("contents") {
                nodes.ifEmpty { listOf(DynamicTextNode(DynamicTextNode.Kind.Text, "")) }.forEach { node ->
                    add(buildJsonObject {
                        put("raw_text", node.text)
                        put(
                            "type",
                            when (node.kind) {
                                DynamicTextNode.Kind.At -> 2
                                DynamicTextNode.Kind.Vote -> 4
                                DynamicTextNode.Kind.Emoji -> 9
                                else -> 1
                            }
                        )
                        put(
                            "biz_id",
                            if (node.kind == DynamicTextNode.Kind.At || node.kind == DynamicTextNode.Kind.Vote) node.target
                            else ""
                        )
                    })
                }
            }
            if (title.isNotBlank()) put("title", title.trim())
        }
        if (onlySelf || publishAt != null || reply != DynamicReplyRule.Open) {
            putJsonObject("option") {
                if (onlySelf) put("private_pub", 1)
                if (publishAt != null) put("timer_pub_time", publishAt)
                when (reply) {
                    DynamicReplyRule.Open -> Unit
                    DynamicReplyRule.Closed -> put("close_comment", 1)
                    DynamicReplyRule.Selected -> put("up_choose_comment", 1)
                }
            }
        }
        put(
            "scene",
            when {
                repostId != null -> 4
                pictures.isNotEmpty() -> 2
                else -> 1
            }
        )
        if (pictures.isNotEmpty()) {
            put("pics", buildJsonArray {
                pictures.forEach { picture ->
                    add(buildJsonObject {
                        put("img_src", picture.url)
                        put("img_width", picture.width)
                        put("img_height", picture.height)
                        put("img_size", picture.size)
                    })
                }
            })
        }
        put("attach_card", JsonNull)
        put("upload_id", uploadId)
        putJsonObject("meta") {
            putJsonObject("app_meta") {
                put("from", "create.dynamic.web")
                put("mobi_app", "web")
            }
        }
        topic?.let { topic ->
            putJsonObject("topic") {
                put("id", topic.id)
                put("name", topic.name)
                put("from_source", "dyn.web.list")
                put("from_topic_id", 0)
            }
        }
    }

    // ---------- 管理自己的动态 ----------

    suspend fun delete(account: WriteAccount, id: String) {
        session.postJson(
            "/x/dynamic/feed/operate/remove",
            buildJsonObject { put("dyn_id_str", id) },
            account = account,
            query = mapOf("platform" to "web"),
            referer = HOME,
        )
    }

    suspend fun setPinned(account: WriteAccount, id: String, pinned: Boolean) {
        session.postJson(
            if (pinned) "/x/dynamic/feed/space/set_top" else "/x/dynamic/feed/space/rm_top",
            buildJsonObject { put("dyn_str", id) },
            account = account,
            referer = HOME,
        )
    }

    suspend fun setOnlySelf(account: WriteAccount, id: String, onlySelf: Boolean) {
        session.postJson(
            "/x/dynamic/feed/dyn/private_pub_setting",
            buildJsonObject {
                put("object_id", buildJsonObject { put("dyn_id", id) }.toString())
                put("action", if (onlySelf) "private_pub" else "public_pub")
            },
            account = account,
            query = mapOf("platform" to "web"),
            referer = HOME,
        )
    }

    private fun emptyResponse() = BiliApiException(0, "服务器没有返回内容，请重试", BiliErrorKind.Server)

    private companion object {
        const val HOME = "https://t.bilibili.com/"
        const val VOTE_FINISHED = 4
        val COMMON = mapOf<String, Any?>("timezone_offset" to -480, "platform" to "web")

        const val CONTENT_FEATURES =
            "onlyfansVote,decorationCard,htmlNewStyle,ugcDelete,editable,opusPrivateVisible"
        val EMPTY_RETRY_MS = longArrayOf(500L, 1_000L, 1_500L)
        val DETAIL = mapOf<String, Any?>(
            "web_location" to "333.1330",
            "x-bili-device-req-json" to """{"platform":"web","device":"pc"}""",
            "x-bili-web-req-json" to """{"spm_id":"333.1330"}""",
        )
        val SPACE = mapOf<String, Any?>(
            "web_location" to "333.1387",
            "x-bili-device-req-json" to """{"platform":"web","device":"pc","spmid":"333.1387"}""",
            "x-bili-web-req-json" to """{"spm_id":"333.1387"}""",
        )
    }
}
