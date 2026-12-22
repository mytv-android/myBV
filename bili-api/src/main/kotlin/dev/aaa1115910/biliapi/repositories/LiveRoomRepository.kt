package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.live.LiveEmote
import dev.aaa1115910.biliapi.entity.live.LiveEmotePack
import dev.aaa1115910.biliapi.entity.live.LiveFavoriteArea
import dev.aaa1115910.biliapi.entity.live.LiveMedal
import dev.aaa1115910.biliapi.entity.live.LivePackEmote
import dev.aaa1115910.biliapi.entity.live.LiveRankPage
import dev.aaa1115910.biliapi.entity.live.LiveRankType
import dev.aaa1115910.biliapi.entity.live.LiveRankUser
import dev.aaa1115910.biliapi.entity.live.LiveReplyTarget
import dev.aaa1115910.biliapi.entity.live.LiveReportReason
import dev.aaa1115910.biliapi.entity.live.LiveRoomDetail
import dev.aaa1115910.biliapi.entity.live.LiveShield
import dev.aaa1115910.biliapi.entity.live.LiveShieldUser
import dev.aaa1115910.biliapi.entity.live.LiveSuperChat
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.http.entity.live.DanmakuEvent
import dev.aaa1115910.biliapi.http.entity.live.HistoryDanmaku
import dev.aaa1115910.biliapi.util.asArray
import dev.aaa1115910.biliapi.util.asInt
import dev.aaa1115910.biliapi.util.asObject
import dev.aaa1115910.biliapi.util.asText
import dev.aaa1115910.biliapi.util.child
import dev.aaa1115910.biliapi.util.flag
import dev.aaa1115910.biliapi.util.imageUrl
import dev.aaa1115910.biliapi.util.int
import dev.aaa1115910.biliapi.util.items
import dev.aaa1115910.biliapi.util.long
import dev.aaa1115910.biliapi.util.text
import dev.aaa1115910.biliapi.websocket.LiveEventParser
import kotlinx.serialization.json.JsonObject
import org.koin.core.annotation.Single

/** 直播间里的资料、互动和屏蔽规则。房间列表和取流在 [LiveRepository]。 */
@Single
class LiveRoomRepository(private val session: BiliSessionApi) {
    private companion object {
        const val REFERER = "https://live.bilibili.com/"
        const val WEB_LOCATION = "444.8"
        const val RANK_PAGE_SIZE = 100

        /** 文字型表情包 */
        const val PACK_TYPE_TEXT = 3

        val gameIdPattern = Regex("""[?&]gid=(\d+)""")
    }

    // ---------- 读取 ----------

    suspend fun getDetail(roomId: Int): LiveRoomDetail {
        val data = try {
            session.get(
                "/xlive/web-room/v1/index/getInfoByRoom",
                mapOf("room_id" to roomId, "web_location" to WEB_LOCATION),
                host = BiliSessionApi.LIVE,
                wbi = true,
                referer = REFERER,
            )
        } catch (e: BiliApiException) {
            if (e.kind != BiliErrorKind.Captcha) throw e
            // 没登录时上面那个约有一半会被风控拒绝。手机网页用的这个不会，只少一份页签开关
            session.get(
                "/xlive/web-room/v1/index/getH5InfoByRoom",
                mapOf("room_id" to roomId),
                host = BiliSessionApi.LIVE,
                referer = REFERER,
            )
        }.asObject() ?: throw noDetail()
        val room = data.child("room_info") ?: throw noDetail()
        val anchor = data.child("anchor_info")
        val base = anchor?.child("base_info")
        val watched = data.child("watched_show")
        return LiveRoomDetail(
            roomId = room.int("room_id").takeIf { it > 0 } ?: roomId,
            uid = room.long("uid"),
            uname = base?.text("uname").orEmpty(),
            face = imageUrl(base?.text("face").orEmpty()),
            title = room.text("title"),
            description = room.text("description"),
            announcement = data.child("news_info")?.text("content").orEmpty(),
            areaName = room.text("area_name"),
            parentAreaName = room.text("parent_area_name"),
            followers = anchor?.child("relation_info")?.long("attention") ?: 0L,
            startTime = room.long("live_start_time"),
            watchedText = watched?.text("text_large").orEmpty().ifBlank { watched?.text("text_small").orEmpty() },
            likeCount = data.child("like_info_v3")?.long("total_likes") ?: 0L,
            matchGameId = data.child("tab_switches")?.let(::matchGameId) ?: 0,
        )
    }

    private fun noDetail() = BiliApiException(0, "没有读到房间资料", BiliErrorKind.Server)

    /** 赛事房会打开“选手评分”页签，地址里带着游戏编号。 */
    private fun matchGameId(tabs: JsonObject): Int = tabs.values
        .mapNotNull { it.asObject() }
        .filter { it.flag("is_enabled") }
        .firstNotNullOfOrNull { gameIdPattern.find(it.text("jump_url"))?.groupValues?.get(1)?.toIntOrNull() }
        ?: 0

    /** 进房前的十来条聊天，按时间从早到晚。没登录时通常是空的。 */
    suspend fun getHistory(roomId: Int): List<DanmakuEvent> {
        val history: HistoryDanmaku = session.fetch(
            "/xlive/web-room/v1/dM/gethistory",
            mapOf("roomid" to roomId),
            host = BiliSessionApi.LIVE,
            referer = REFERER,
        )
        return history.room.map { item ->
            val medal = item.medal?.let { LiveMedal(it.name, it.level, item.guardLevel) }
            val isSticker = item.dmType == 1 && item.emoticon.url.isNotBlank()
            DanmakuEvent(
                content = item.text,
                mid = item.uid,
                username = item.nickname,
                medalName = medal?.name,
                medalLevel = medal?.level,
                userLevel = item.userLevel.getOrNull(0).asInt(),
                id = item.idStr,
                face = imageUrl(item.user?.base?.face.orEmpty()),
                medal = medal,
                isAdmin = item.isAdmin == 1,
                sticker = if (isSticker) {
                    item.emoticon.run { LiveEmote(item.text, imageUrl(url), width, height) }
                } else {
                    null
                },
                emotes = item.emots.orEmpty()
                    .filterValues { it.url.isNotBlank() }
                    .mapValues { (key, value) -> LiveEmote(key, imageUrl(value.url), value.width, value.height) },
                replyMid = item.reply?.mid ?: 0L,
                replyName = item.reply?.name.orEmpty(),
                timestamp = item.checkInfo.ts,
                sign = item.checkInfo.ct,
                dmType = item.dmType,
            )
        }
    }

    suspend fun getSuperChats(roomId: Int): List<LiveSuperChat> {
        val data = session.get(
            "/av/v1/SuperChat/getMessageList",
            mapOf("room_id" to roomId),
            host = BiliSessionApi.LIVE,
            referer = REFERER,
        ).asObject()
        return data?.items("list").orEmpty().mapNotNull(LiveEventParser::parseSuperChat)
    }

    suspend fun getRank(anchorId: Long, roomId: Int, type: LiveRankType, page: Int): LiveRankPage {
        val data = session.get(
            "/xlive/general-interface/v1/rank/queryContributionRank",
            mapOf(
                "ruid" to anchorId,
                "room_id" to roomId,
                "page" to page,
                "page_size" to RANK_PAGE_SIZE,
                "type" to type.type,
                "switch" to type.switch,
                "platform" to "web",
                "web_location" to WEB_LOCATION,
            ),
            host = BiliSessionApi.LIVE,
            wbi = true,
            referer = REFERER,
        ).asObject()
        val users = data?.items("item").orEmpty().map { it.toRankUser() }
        return LiveRankPage(
            countText = data?.text("count_text").orEmpty().ifBlank { data?.text("count").orEmpty() },
            users = users,
            mine = data?.child("own_info")?.toRankUser()?.takeIf { it.uid > 0L && it.rank > 0 },
            hasMore = users.size >= RANK_PAGE_SIZE,
        )
    }

    private fun JsonObject.toRankUser(): LiveRankUser {
        val medal = child("medal_info")
        return LiveRankUser(
            rank = int("rank"),
            uid = long("uid"),
            name = text("name"),
            face = imageUrl(text("face")),
            score = long("score"),
            medal = medal?.text("medal_name")?.takeIf { it.isNotBlank() }
                ?.let { LiveMedal(it, medal.int("level"), int("guard_level")) },
        )
    }

    /** 当前账号在这个房间能看到的表情，锁着的也会列出来。 */
    suspend fun getEmotes(roomId: Int): List<LiveEmotePack> {
        val data = session.get(
            "/xlive/web-ucenter/v2/emoticon/GetEmoticons",
            mapOf("platform" to "pc", "room_id" to roomId),
            host = BiliSessionApi.LIVE,
            login = true,
            referer = REFERER,
        ).asObject()
        return data?.items("data").orEmpty().map { pack ->
            val textPack = pack.int("pkg_type") == PACK_TYPE_TEXT
            LiveEmotePack(
                id = pack.long("pkg_id"),
                name = pack.text("pkg_name"),
                cover = imageUrl(pack.text("current_cover")),
                emotes = pack.items("emoticons").mapNotNull { it.toPackEmote(textPack) },
            )
        }.filter { it.emotes.isNotEmpty() }
    }

    private fun JsonObject.toPackEmote(textPack: Boolean): LivePackEmote? {
        val code = text("emoji")
        val url = imageUrl(text("url"))
        val key = text("emoticon_unique")
        if (url.isBlank() || (code.isBlank() && key.isBlank())) return null
        return LivePackEmote(
            key = key,
            text = code,
            image = LiveEmote(code, url, int("width"), int("height")),
            isSticker = !textPack && key.isNotBlank(),
            locked = int("perm") == 0,
            lockHint = text("unlock_show_text"),
        )
    }

    // ---------- 互动 ----------

    /** 发一条弹幕。样式固定为白色、滚动、25 号。[sticker] 为 true 时 [text] 是表情编号。 */
    suspend fun send(
        account: WriteAccount,
        roomId: Int,
        text: String,
        reply: LiveReplyTarget? = null,
        sticker: Boolean = false,
    ) {
        session.postForm(
            "/msg/send",
            mapOf(
                "msg" to text,
                "roomid" to roomId,
                "color" to 0xFFFFFF,
                "fontsize" to 25,
                "mode" to 1,
                "bubble" to 0,
                "room_type" to 0,
                "jumpfrom" to 0,
                "rnd" to System.currentTimeMillis() / 1000L,
                "reply_mid" to (reply?.mid ?: 0L),
                "reply_attr" to 0,
                "replay_dmid" to reply?.danmakuId.orEmpty(),
                "dm_type" to if (sticker) 1 else null,
                "emoticonOptions" to if (sticker) "[object Object]" else null,
            ),
            host = BiliSessionApi.LIVE,
            account = account,
            query = mapOf("web_location" to WEB_LOCATION),
            wbi = true,
            referer = REFERER,
        )
    }

    /** 上报点赞次数，[count] 是用户真实点击的次数。 */
    suspend fun like(account: WriteAccount, roomId: Int, anchorId: Long, count: Int) {
        session.postForm(
            "/xlive/app-ucenter/v1/like_info_v3/like/likeReportV3",
            host = BiliSessionApi.LIVE,
            account = account,
            query = mapOf(
                "click_time" to count,
                "room_id" to roomId,
                "anchor_id" to anchorId,
                "uid" to account.mid,
                "web_location" to WEB_LOCATION,
            ),
            wbi = true,
            referer = REFERER,
        )
    }

    /** 记一次进房，之后能在历史记录里看到。 */
    suspend fun reportEntry(account: WriteAccount, roomId: Int) {
        session.postForm(
            "/xlive/web-room/v1/index/roomEntryAction",
            mapOf("room_id" to roomId, "platform" to "pc"),
            host = BiliSessionApi.LIVE,
            account = account,
            referer = REFERER,
        )
    }

    suspend fun reportDanmaku(
        account: WriteAccount,
        roomId: Int,
        danmaku: DanmakuEvent,
        reason: LiveReportReason,
    ) {
        session.postForm(
            "/xlive/web-ucenter/v1/dMReport/Report",
            mapOf(
                "id" to 0,
                "roomid" to roomId,
                "tuid" to danmaku.mid,
                "msg" to danmaku.content,
                "reason" to reason.label,
                "reason_id" to reason.code,
                "ts" to danmaku.timestamp,
                "sign" to danmaku.sign,
                "dm_type" to danmaku.dmType,
                "id_str" to danmaku.id,
                "token" to "",
            ),
            host = BiliSessionApi.LIVE,
            account = account,
            referer = REFERER,
        )
    }

    suspend fun reportSuperChat(
        account: WriteAccount,
        roomId: Int,
        superChat: LiveSuperChat,
        reason: LiveReportReason,
    ) {
        session.postForm(
            "/av/v1/SuperChat/report",
            mapOf(
                "id" to superChat.id,
                "roomid" to roomId,
                "uid" to superChat.uid,
                "msg" to superChat.message,
                "reason" to reason.label,
                "ts" to superChat.startTime,
                "token" to superChat.token,
            ),
            host = BiliSessionApi.LIVE,
            account = account,
            referer = REFERER,
        )
    }

    // ---------- 屏蔽 ----------

    /** 账号里的屏蔽词和屏蔽用户。读不到时抛异常，不当成空列表。 */
    suspend fun getShield(roomId: Int): LiveShield {
        val data = session.get(
            "/xlive/web-room/v1/index/getInfoByUser",
            mapOf("room_id" to roomId, "from" to 0, "web_location" to WEB_LOCATION),
            host = BiliSessionApi.LIVE,
            login = true,
            wbi = true,
            referer = REFERER,
        ).asObject()
        val shield = data?.child("shield_info") ?: data?.child("info")?.child("shield_info")
            ?: throw BiliApiException(0, "没有读到屏蔽规则", BiliErrorKind.Server)
        return LiveShield(
            keywords = shield["keyword_list"].asArray().orEmpty().map { it.asText() }.filter { it.isNotBlank() },
            users = shield.items("shield_user_list")
                .map { LiveShieldUser(it.long("uid"), it.text("uname")) }
                .filter { it.uid > 0L },
        )
    }

    suspend fun setUserShielded(account: WriteAccount, roomId: Int, uid: Long, shielded: Boolean) {
        session.postForm(
            "/liveact/shield_user",
            mapOf("uid" to uid, "roomid" to roomId, "type" to if (shielded) 1 else 0),
            host = BiliSessionApi.LIVE,
            account = account,
            referer = REFERER,
        )
    }

    suspend fun setKeywordShielded(account: WriteAccount, keyword: String, shielded: Boolean) {
        session.postForm(
            "/xlive/web-ucenter/v1/banned/" + if (shielded) "AddShieldKeyword" else "DelShieldKeyword",
            mapOf("keyword" to keyword),
            host = BiliSessionApi.LIVE,
            account = account,
            referer = REFERER,
        )
    }

    // ---------- 常用分区 ----------

    /** 账号里的常用分区，按用户排的顺序。读不到时抛异常，不当成空列表。 */
    suspend fun getFavoriteAreas(): List<LiveFavoriteArea> {
        val app = session.hasAccessToken
        val data = session.get(
            "/xlive/app-interface/v2/second/get_fav_tag",
            host = BiliSessionApi.LIVE,
            login = true,
            app = app,
            referer = REFERER,
        ).asObject()
        val tags = data?.get("tags").asArray()
        // 接口按 App 登录来认人，只有网页登录时不会带回列表
        if (tags == null && !app) {
            throw BiliApiException(0, "当前登录方式读不到常用分区，用扫码重新登录后再试", BiliErrorKind.Forbidden)
        }
        return tags.orEmpty().mapNotNull { it.asObject() }.map {
            LiveFavoriteArea(it.int("id"), it.text("name"), it.int("parent_id"), it.text("parent_name"))
        }.filter { it.id > 0 }
    }

    suspend fun setFavoriteAreas(account: WriteAccount, ids: List<Int>) {
        session.postForm(
            "/xlive/app-interface/v2/second/set_fav_tag",
            mapOf("tags" to ids.joinToString(",")),
            host = BiliSessionApi.LIVE,
            account = account,
            app = session.hasAccessToken,
            referer = REFERER,
        )
    }
}
