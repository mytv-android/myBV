package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.user.HistoryCursor
import dev.aaa1115910.biliapi.entity.user.HistoryDevice
import dev.aaa1115910.biliapi.entity.user.HistoryRecord
import dev.aaa1115910.biliapi.entity.user.HistoryRecordPage
import dev.aaa1115910.biliapi.entity.user.HistorySearchPage
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import org.koin.core.annotation.Single

/** 历史页用的接口：分类、搜索、批量删除、清空、暂停记录。首页的“继续看”仍用 [HistoryRepository]。 */
@Single
class HistoryLibraryRepository(private val session: BiliSessionApi) {
    companion object {
        private const val PAGE_SIZE = 30

        /** 一次请求最多带几条，太长会被服务器拒绝 */
        private const val DELETE_BATCH = 50
    }

    /** @param type all / archive（含番剧）/ live / article */
    suspend fun getPage(type: String, cursor: HistoryCursor?): HistoryRecordPage {
        val data = session.fetch<Page>(
            "/x/web-interface/history/cursor",
            mapOf(
                "type" to type,
                "ps" to PAGE_SIZE,
                "max" to (cursor?.max ?: 0),
                "view_at" to (cursor?.viewAt ?: 0),
                "business" to cursor?.business.orEmpty(),
            ),
            login = true,
        )
        val next = data.cursor
            ?.takeIf { data.list.isNotEmpty() && (it.max != 0L || it.viewAt != 0L) }
            ?.let { HistoryCursor(it.max, it.viewAt, it.business) }
        return HistoryRecordPage(data.list.map { it.toRecord() }, next)
    }

    suspend fun search(keyword: String, page: Int): HistorySearchPage {
        val data = session.fetch<Page>(
            "/x/web-interface/history/search",
            mapOf("business" to "all", "pn" to page, "keyword" to keyword),
            login = true,
        )
        return HistorySearchPage(data.list.map { it.toRecord() }, data.hasMore && data.list.isNotEmpty())
    }

    /** 分批删。中途失败时抛出异常，[onDeleted] 已经报过的那些是真删掉了 */
    suspend fun delete(
        keys: Collection<String>,
        account: WriteAccount? = null,
        onDeleted: suspend (List<String>) -> Unit = {},
    ) {
        keys.chunked(DELETE_BATCH).forEach { batch ->
            session.postForm(
                "/x/v2/history/delete",
                mapOf("kid" to batch.joinToString(",")),
                account = account,
            )
            onDeleted(batch)
        }
    }

    suspend fun clear(account: WriteAccount? = null) {
        session.postForm("/x/v2/history/clear", account = account)
    }

    /** 这个账号的观看记录是不是暂停了 */
    suspend fun isPaused(): Boolean {
        val data = session.get("/x/v2/history/shadow", login = true)
        return (data as? JsonPrimitive)?.booleanOrNull
            ?: throw BiliApiException(0, "没有读到记录状态", BiliErrorKind.Server)
    }

    suspend fun setPaused(paused: Boolean, account: WriteAccount? = null) {
        session.postForm(
            "/x/v2/history/shadow/set",
            mapOf("switch" to paused, "jsonp" to "jsonp"),
            account = account,
        )
    }

    // ---------- 接口数据 ----------

    @Serializable
    private data class Page(
        val cursor: Cursor? = null,
        @SerialName("has_more") val hasMore: Boolean = false,
        val list: List<Item> = emptyList(),
    )

    @Serializable
    private data class Cursor(
        val max: Long = 0,
        @SerialName("view_at") val viewAt: Long = 0,
        val business: String = "",
    )

    @Serializable
    private data class Item(
        val title: String = "",
        @SerialName("long_title") val longTitle: String = "",
        @SerialName("show_title") val showTitle: String = "",
        val cover: String = "",
        val covers: List<String> = emptyList(),
        val uri: String = "",
        val history: Target = Target(),
        @SerialName("author_name") val authorName: String = "",
        @SerialName("author_mid") val authorMid: Long = 0,
        @SerialName("view_at") val viewAt: Long = 0,
        val progress: Int = 0,
        val duration: Int = 0,
        val kid: Long = 0,
        val videos: Int = 0,
        @SerialName("live_status") val liveStatus: Int = 0,
    ) {
        fun toRecord() = HistoryRecord(
            business = history.business,
            // 直播、专栏的 kid 和 oid 相同，接口没给时用 oid
            kid = kid.takeIf { it != 0L } ?: history.oid,
            oid = history.oid,
            cid = history.cid,
            epId = history.epid,
            title = title,
            part = showTitle.ifBlank { longTitle }.ifBlank { if (videos > 1) history.part else "" },
            cover = cover.ifBlank { covers.firstOrNull().orEmpty() },
            author = authorName,
            authorMid = authorMid,
            viewAt = viewAt,
            progress = progress,
            duration = duration,
            device = HistoryDevice.of(history.dt),
            living = liveStatus == 1,
            uri = uri,
        )
    }

    @Serializable
    private data class Target(
        val oid: Long = 0,
        val epid: Int = 0,
        val cid: Long = 0,
        val part: String = "",
        val business: String = "",
        val dt: Int = 0,
    )
}
