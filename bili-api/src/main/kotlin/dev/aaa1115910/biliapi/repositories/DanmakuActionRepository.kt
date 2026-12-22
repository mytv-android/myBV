package dev.aaa1115910.biliapi.repositories

import bilibili.community.service.dm.v1.DmWebViewReply
import dev.aaa1115910.biliapi.entity.danmaku.AccountDanmakuRule
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuLikeStat
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuReportReason
import dev.aaa1115910.biliapi.http.BiliHttpApi
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.util.toBv
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import org.koin.core.annotation.Single

/** 弹幕的写操作：发送、撤回、点赞、举报，以及账号里的屏蔽规则。读弹幕在 [VideoPlayRepository]。 */
@Single
class DanmakuActionRepository(private val session: BiliSessionApi) {
    private companion object {
        /** 已经赞过 / 还没赞过：目标状态已经达到，不算失败 */
        const val CODE_ALREADY_LIKED = 65006
        const val CODE_NOT_LIKED = 65004
    }

    /** 发一条弹幕，返回弹幕 id；服务端没给时是 0。 */
    suspend fun send(
        account: WriteAccount,
        aid: Long,
        cid: Long,
        text: String,
        positionMs: Long,
        mode: Int,
        fontSize: Int,
        color: Int,
    ): Long {
        val data = session.postForm(
            "/x/v2/dm/post",
            mapOf(
                "type" to 1,
                "oid" to cid,
                "bvid" to aid.toBv(),
                "msg" to text,
                "progress" to positionMs,
                "mode" to mode,
                "fontsize" to fontSize,
                "color" to color,
                "pool" to 0,
                "rnd" to System.currentTimeMillis() * 1000L,
                "plat" to 1,
            ),
            account = account,
        )
        val response = runCatching { BiliSessionApi.json.decodeFromJsonElement<SendResponse>(data) }.getOrNull()
        return response?.let { it.idText.toLongOrNull() ?: it.id } ?: 0L
    }

    /** 只能撤回自己刚发的，能不能撤由服务端决定。 */
    suspend fun recall(account: WriteAccount, cid: Long, dmid: Long) {
        session.postForm(
            "/x/dm/recall",
            mapOf("dmid" to dmid, "cid" to cid, "type" to 1),
            account = account,
        )
    }

    suspend fun like(account: WriteAccount, cid: Long, dmid: Long, like: Boolean) {
        try {
            session.postForm(
                "/x/v2/dm/thumbup/add",
                mapOf("oid" to cid, "dmid" to dmid, "op" to if (like) 1 else 2, "platform" to "web_player"),
                account = account,
            )
        } catch (e: BiliApiException) {
            if (e.code != if (like) CODE_ALREADY_LIKED else CODE_NOT_LIKED) throw e
        }
    }

    /** 一次最多查 50 条左右；没登录时 liked 都是 false。 */
    suspend fun getLikes(cid: Long, dmids: List<Long>): Map<Long, DanmakuLikeStat> {
        if (dmids.isEmpty()) return emptyMap()
        val data = session.get(
            "/x/v2/dm/thumbup/stats",
            mapOf("oid" to cid, "ids" to dmids.joinToString(",")),
        )
        val stats = data as? JsonObject ?: return emptyMap()
        return stats.entries.mapNotNull { (id, value) ->
            val dmid = id.toLongOrNull() ?: return@mapNotNull null
            val stat = runCatching { BiliSessionApi.json.decodeFromJsonElement<LikeResponse>(value) }.getOrNull()
                ?: return@mapNotNull null
            dmid to DanmakuLikeStat(stat.likes, stat.userLike == 1)
        }.toMap()
    }

    suspend fun report(
        account: WriteAccount,
        cid: Long,
        dmid: Long,
        reason: DanmakuReportReason,
        detail: String,
        block: Boolean,
    ) {
        session.postForm(
            "/x/dm/report/add",
            mapOf(
                "cid" to cid,
                "dmid" to dmid,
                "reason" to reason.code,
                "block" to block,
                "content" to detail.takeIf { it.isNotBlank() },
            ),
            account = account,
        )
    }

    /** UP 主是不是关掉了弹幕。查不到时抛异常，不猜。 */
    suspend fun isClosed(aid: Long, cid: Long): Boolean {
        val bytes = BiliHttpApi.download(
            "${BiliSessionApi.API}/x/v2/dm/web/view?type=1&oid=$cid&pid=$aid"
        )
        return DmWebViewReply.parseFrom(bytes).state == 1
    }

    // ---------- 账号里的屏蔽规则 ----------

    suspend fun getRules(): List<AccountDanmakuRule> {
        val response: RuleListResponse = session.fetch("/x/dm/filter/user", login = true)
        return response.rules.filter { it.pattern.isNotEmpty() }.map { it.toEntity() }
    }

    /** 返回新规则；服务端没带回内容时返回 null，要重新拉一次列表。 */
    suspend fun addRule(account: WriteAccount, type: Int, pattern: String): AccountDanmakuRule? {
        val data = session.postForm(
            "/x/dm/filter/user/add",
            mapOf("type" to type, "filter" to pattern),
            account = account,
        )
        return runCatching { BiliSessionApi.json.decodeFromJsonElement<RuleResponse>(data) }.getOrNull()
            ?.takeIf { it.id > 0L && it.pattern.isNotEmpty() }
            ?.toEntity()
    }

    suspend fun deleteRule(account: WriteAccount, id: Long) {
        session.postForm("/x/dm/filter/user/del", mapOf("ids" to id), account = account)
    }

    // ---------- 响应 ----------

    @Serializable
    private data class SendResponse(
        @SerialName("dmid") val id: Long = 0L,
        @SerialName("dmid_str") val idText: String = "",
    )

    @Serializable
    private data class LikeResponse(
        val likes: Int = 0,
        @SerialName("user_like") val userLike: Int = 0,
    )

    @Serializable
    private data class RuleListResponse(@SerialName("rule") val rules: List<RuleResponse> = emptyList())

    @Serializable
    private data class RuleResponse(
        val id: Long = 0L,
        val type: Int = 0,
        @SerialName("filter") val pattern: String = "",
    ) {
        fun toEntity() = AccountDanmakuRule(id, type, pattern)
    }
}
