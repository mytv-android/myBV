package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.user.ToViewEntry
import dev.aaa1115910.biliapi.entity.user.ToViewPage
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.koin.core.annotation.Single

/** 稍后再看页用的接口：搜索、只看没看完的、正倒序、批量移出、清理。桌面频道和小组件仍用 [ToViewRepository]。 */
@Single
class ToViewLibraryRepository(private val session: BiliSessionApi) {
    companion object {
        const val PAGE_SIZE = 20
        private const val DELETE_BATCH = 50
    }

    /** 清掉哪些，[type] 是接口的 clean_type，空表示全部 */
    enum class CleanUp(internal val type: Int?) { Invalid(1), Finished(2), All(null) }

    suspend fun getPage(page: Int, keyword: String, unfinishedOnly: Boolean, oldestFirst: Boolean): ToViewPage {
        val data = session.fetch<Page>(
            "/x/v2/history/toview/web",
            mapOf(
                "pn" to page,
                "ps" to PAGE_SIZE,
                "viewed" to if (unfinishedOnly) 2 else 0,
                "key" to keyword,
                "asc" to oldestFirst,
                "need_split" to true,
                "web_location" to "333.881",
            ),
            login = true,
            wbi = true,
        )
        return ToViewPage(
            items = data.list.map { it.toEntry() },
            total = data.count,
            // 接口没给 has_more，按总数算
            hasMore = data.list.isNotEmpty() && page * PAGE_SIZE < data.count,
        )
    }

    suspend fun add(aid: Long, account: WriteAccount? = null) {
        session.postForm("/x/v2/history/toview/add", mapOf("aid" to aid), account = account)
    }

    /** 分批移出，每批成功后报一次 */
    suspend fun remove(
        aids: Collection<Long>,
        account: WriteAccount? = null,
        onRemoved: suspend (List<Long>) -> Unit = {},
    ) {
        aids.chunked(DELETE_BATCH).forEach { batch ->
            session.postForm(
                "/x/v2/history/toview/v2/dels",
                mapOf("resources" to batch.joinToString(",")),
                account = account,
            )
            onRemoved(batch)
        }
    }

    suspend fun cleanUp(target: CleanUp, account: WriteAccount? = null) {
        session.postForm(
            "/x/v2/history/toview/clear",
            mapOf("clean_type" to target.type),
            account = account,
        )
    }

    // ---------- 接口数据 ----------

    @Serializable
    private data class Page(val count: Int = 0, val list: List<Item> = emptyList())

    @Serializable
    private data class Item(
        val aid: Long = 0,
        val cid: Long = 0,
        val title: String = "",
        val pic: String = "",
        val duration: Int = 0,
        val progress: Int = 0,
        val state: Int = 0,
        @SerialName("add_at") val addAt: Long = 0,
        @SerialName("is_pgc") val isPgc: Boolean = false,
        val owner: Owner = Owner(),
        val bangumi: Bangumi? = null,
        val dimension: Dimension = Dimension(),
    ) {
        fun toEntry() = ToViewEntry(
            aid = aid,
            cid = cid,
            title = title,
            cover = pic,
            author = owner.name,
            authorMid = owner.mid,
            duration = duration,
            progress = progress,
            addedAt = addAt,
            epId = bangumi?.epId ?: 0,
            isPgc = isPgc || bangumi != null,
            vertical = if (dimension.rotate == 1) dimension.width > dimension.height else dimension.height > dimension.width,
            invalid = state < 0,
        )
    }

    @Serializable
    private data class Owner(val mid: Long = 0, val name: String = "")

    @Serializable
    private data class Bangumi(@SerialName("ep_id") val epId: Int = 0)

    @Serializable
    private data class Dimension(val width: Int = 0, val height: Int = 0, val rotate: Int = 0)
}
