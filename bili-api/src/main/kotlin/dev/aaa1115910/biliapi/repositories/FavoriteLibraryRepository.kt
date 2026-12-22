package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.favorite.FavArticle
import dev.aaa1115910.biliapi.entity.favorite.FavFolder
import dev.aaa1115910.biliapi.entity.favorite.FavNote
import dev.aaa1115910.biliapi.entity.favorite.FavOrder
import dev.aaa1115910.biliapi.entity.favorite.FavPage
import dev.aaa1115910.biliapi.entity.favorite.FavResource
import dev.aaa1115910.biliapi.entity.favorite.FavResourceKind
import dev.aaa1115910.biliapi.entity.favorite.FavResourcePage
import dev.aaa1115910.biliapi.entity.favorite.FavSubscription
import dev.aaa1115910.biliapi.entity.favorite.FavTopic
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.koin.core.annotation.Single

/** 收藏页用的接口：收藏夹管理、夹内整理、专栏、笔记、话题、订阅。 */
@Single
class FavoriteLibraryRepository(private val session: BiliSessionApi) {
    companion object {
        private const val REFERER = "https://space.bilibili.com/"
        private const val PAGE_SIZE = 20
        private const val NOTE_PAGE_SIZE = 10
        private const val TOPIC_PAGE_SIZE = 24

        /** 收藏夹最多取几页，防止服务器一直说还有下一页 */
        private const val MAX_FOLDER_PAGES = 20
        private const val BATCH = 40
        private const val COLLECTED_SEASON = 21

        /** 笔记接口的时间会带到秒，列表里不需要 */
        private val timeTail = Regex(""":\d{2}$""")
    }

    // ---------- 收藏夹 ----------

    /** 自己的全部收藏夹，默认夹在最前 */
    suspend fun getFolders(): List<FavFolder> {
        val result = ArrayList<FavFolder>()
        for (page in 1..MAX_FOLDER_PAGES) {
            val data = session.fetch<FolderList>(
                "/x/v3/fav/folder/created/list",
                mapOf("up_mid" to session.mid, "pn" to page, "ps" to PAGE_SIZE),
                login = true,
                referer = REFERER,
            )
            result += data.list.map { it.toFolder(session.mid) }
            if (!data.hasMore || data.list.isEmpty()) break
        }
        return result.distinctBy { it.id }
    }

    /** 自己的全部收藏夹，并标出视频 [aid] 在哪些夹里。没有封面 */
    suspend fun getFoldersFor(aid: Long): List<FavFolder> = session.fetch<FolderList>(
        "/x/v3/fav/folder/created/list-all",
        mapOf("up_mid" to session.mid, "type" to FavResourceKind.Video.type, "rid" to aid),
        login = true,
        referer = REFERER,
    ).list.map { it.toFolder(session.mid) }

    suspend fun getFolder(id: Long): FavFolder = session.fetch<Folder>(
        "/x/v3/fav/folder/info",
        mapOf("media_id" to id),
        referer = REFERER,
    ).toFolder(session.mid)

    suspend fun createFolder(title: String, intro: String, private: Boolean, account: WriteAccount? = null): FavFolder {
        val data = session.postForm(
            "/x/v3/fav/folder/add",
            mapOf("title" to title, "intro" to intro, "privacy" to if (private) 1 else 0, "cover" to ""),
            account = account,
            referer = REFERER,
        )
        return BiliSessionApi.json.decodeFromJsonElement(Folder.serializer(), data)
            .toFolder(session.mid)
            .copy(title = title, intro = intro, isPrivate = private, isDefault = false)
    }

    /** [folder] 是改好的样子，封面原样带回 */
    suspend fun editFolder(folder: FavFolder, account: WriteAccount? = null) {
        session.postForm(
            "/x/v3/fav/folder/edit",
            mapOf(
                "media_id" to folder.id,
                "title" to folder.title,
                "intro" to folder.intro,
                "privacy" to if (folder.isPrivate) 1 else 0,
                "cover" to folder.cover,
            ),
            account = account,
            referer = REFERER,
        )
    }

    suspend fun deleteFolder(id: Long, account: WriteAccount? = null) {
        session.postForm(
            "/x/v3/fav/folder/del",
            mapOf("media_ids" to id, "platform" to "web"),
            account = account,
            referer = REFERER,
        )
    }

    /** [ids] 是全部收藏夹的新顺序，默认夹仍要在第一个 */
    suspend fun sortFolders(ids: List<Long>, account: WriteAccount? = null) {
        session.postForm(
            "/x/v3/fav/folder/sort",
            mapOf("sort" to ids.joinToString(",")),
            account = account,
            referer = REFERER,
        )
    }

    // ---------- 夹里的内容 ----------

    /** @param everywhere 在全部收藏夹里搜，[folderId] 仍要给一个自己的夹 */
    suspend fun getResources(
        folderId: Long,
        page: Int,
        keyword: String = "",
        order: FavOrder = FavOrder.Recent,
        everywhere: Boolean = false,
    ): FavResourcePage {
        val data = session.fetch<ResourceList>(
            "/x/v3/fav/resource/list",
            mapOf(
                "media_id" to folderId,
                "pn" to page,
                "ps" to PAGE_SIZE,
                "keyword" to keyword,
                "order" to order.order,
                "type" to if (everywhere) 1 else 0,
                "tid" to 0,
                "platform" to "web",
            ),
            referer = REFERER,
        )
        val items = data.medias.mapNotNull { it.toResource() }
        return FavResourcePage(items, data.hasMore && data.medias.isNotEmpty(), data.medias.size - items.size)
    }

    /** 一个视频要收到哪些夹、从哪些夹里拿掉，一次提交 */
    suspend fun setVideoFolders(aid: Long, add: Collection<Long>, remove: Collection<Long>, account: WriteAccount? = null) {
        if (add.isEmpty() && remove.isEmpty()) return
        deal(listOf("$aid:${FavResourceKind.Video.type}"), add, remove, account)
    }

    /** 从一个夹里拿掉，分批提交，每批成功后报一次 */
    suspend fun removeFrom(
        folderId: Long,
        keys: Collection<String>,
        account: WriteAccount? = null,
        onRemoved: suspend (List<String>) -> Unit = {},
    ) = keys.chunked(BATCH).forEach { batch ->
        deal(batch, emptyList(), listOf(folderId), account)
        onRemoved(batch)
    }

    private suspend fun deal(
        keys: List<String>,
        add: Collection<Long>,
        remove: Collection<Long>,
        account: WriteAccount?,
    ) {
        session.postForm(
            "/x/v3/fav/resource/batch-deal",
            mapOf(
                "resources" to keys.joinToString(","),
                "add_media_ids" to add.joinToString(","),
                "del_media_ids" to remove.joinToString(","),
                "platform" to "web",
            ),
            account = account,
            referer = REFERER,
        )
    }

    /** 复制或移动到另一个夹，分批提交，每批成功后报一次 */
    suspend fun transfer(
        move: Boolean,
        fromFolder: Long,
        toFolder: Long,
        keys: Collection<String>,
        account: WriteAccount? = null,
        onDone: suspend (List<String>) -> Unit = {},
    ) = keys.chunked(BATCH).forEach { batch ->
        session.postForm(
            if (move) "/x/v3/fav/resource/move" else "/x/v3/fav/resource/copy",
            mapOf(
                "src_media_id" to fromFolder,
                "tar_media_id" to toFolder,
                "mid" to session.mid,
                "resources" to batch.joinToString(","),
                "platform" to "web",
            ),
            account = account,
            referer = REFERER,
        )
        onDone(batch)
    }

    /** 清掉这个夹里失效的内容 */
    suspend fun cleanInvalid(folderId: Long, account: WriteAccount? = null) {
        session.postForm(
            "/x/v3/fav/resource/clean",
            mapOf("media_id" to folderId, "platform" to "web"),
            account = account,
            referer = REFERER,
        )
    }

    /** [moves] 按先后写每一步：把哪一条挪到哪一条后面，后者为空时放到最前 */
    suspend fun sortResources(folderId: Long, moves: List<Pair<String, String?>>, account: WriteAccount? = null) {
        if (moves.isEmpty()) return
        session.postForm(
            "/x/v3/fav/resource/sort",
            mapOf(
                "media_id" to folderId,
                "sort" to moves.joinToString(",") { (key, after) -> "${after ?: "0:0"}:$key" },
            ),
            account = account,
            referer = REFERER,
        )
    }

    // ---------- 订阅的合集和收藏夹 ----------

    suspend fun getSubscriptions(page: Int): FavPage<FavSubscription> {
        val data = session.fetch<FolderList>(
            "/x/v3/fav/folder/collected/list",
            mapOf("up_mid" to session.mid, "pn" to page, "ps" to PAGE_SIZE, "platform" to "web"),
            login = true,
            referer = REFERER,
        )
        return FavPage(
            items = data.list.map {
                FavSubscription(
                    id = it.id,
                    isSeason = it.type == COLLECTED_SEASON,
                    title = it.title,
                    cover = it.cover,
                    count = it.count,
                    owner = it.upper.name,
                    ownerMid = it.upper.mid.takeIf { mid -> mid > 0 } ?: it.mid,
                    invalid = it.state == 1,
                )
            },
            hasMore = data.hasMore && data.list.isNotEmpty(),
            total = data.count,
        )
    }

    suspend fun setSubscribed(item: FavSubscription, subscribed: Boolean, account: WriteAccount? = null) {
        val action = if (subscribed) "fav" else "unfav"
        session.postForm(
            if (item.isSeason) "/x/v3/fav/season/$action" else "/x/v3/fav/folder/$action",
            mapOf((if (item.isSeason) "season_id" else "media_id") to item.id, "platform" to "web"),
            account = account,
            referer = REFERER,
        )
    }

    // ---------- 专栏 ----------

    suspend fun getArticles(page: Int): FavPage<FavArticle> {
        val data = session.fetch<ArticleList>(
            "/x/polymer/web-dynamic/v1/opus/feed/fav",
            mapOf("page" to page, "page_size" to PAGE_SIZE),
            login = true,
            referer = REFERER,
        )
        return FavPage(
            items = data.items.filter { it.opusId.isNotBlank() }.map {
                FavArticle(it.opusId, it.content, it.cover.url, it.author.name, it.pubTime)
            },
            hasMore = data.hasMore && data.items.isNotEmpty(),
        )
    }

    suspend fun removeArticle(opusId: String, account: WriteAccount? = null) {
        session.postJson(
            "/x/community/cosmo/interface/simple_action",
            buildJsonObject {
                putJsonObject("entity") {
                    put("object_id_str", opusId)
                    putJsonObject("type") { put("biz", 2) }
                }
                // 3 收藏，4 取消
                put("action", 4)
            },
            account = account,
            referer = REFERER,
        )
    }

    // ---------- 笔记 ----------

    suspend fun getNotes(public: Boolean, page: Int): FavPage<FavNote> {
        val data = session.fetch<NoteList>(
            if (public) "/x/note/publish/list/user" else "/x/note/list",
            mapOf("pn" to page, "ps" to NOTE_PAGE_SIZE, "csrf" to session.csrf),
            login = true,
            referer = REFERER,
        )
        return FavPage(
            items = data.list.map {
                FavNote(
                    id = if (public) it.cvid.toString() else it.noteId.toString(),
                    isPublic = public,
                    title = it.title,
                    summary = it.summary,
                    cover = it.arc.pic,
                    time = it.message.replace(timeTail, ""),
                    url = it.webUrl.ifBlank { if (public) "https://www.bilibili.com/read/cv${it.cvid}" else "" },
                )
            },
            hasMore = data.list.size >= NOTE_PAGE_SIZE,
            total = data.page?.total,
        )
    }

    suspend fun deleteNotes(public: Boolean, ids: Collection<String>, account: WriteAccount? = null) {
        session.postForm(
            if (public) "/x/note/publish/del" else "/x/note/del",
            mapOf((if (public) "cvids" else "note_ids") to ids.joinToString(",")),
            account = account,
            referer = REFERER,
        )
    }

    // ---------- 话题 ----------

    suspend fun getTopics(page: Int): FavPage<FavTopic> {
        val data = session.fetch<TopicData>(
            "/x/topic/web/fav/list",
            mapOf("page_size" to TOPIC_PAGE_SIZE, "page_num" to page, "web_location" to "333.1387"),
            login = true,
            referer = REFERER,
        ).topicList
        return FavPage(
            items = data.items.map { FavTopic(it.id, it.name, it.view, it.discuss) },
            hasMore = data.items.isNotEmpty() && page * TOPIC_PAGE_SIZE < data.page.total,
            total = data.page.total,
        )
    }

    suspend fun removeTopic(id: Long, account: WriteAccount? = null) {
        session.postForm("/x/topic/fav/sub/cancel", mapOf("topic_id" to id), account = account, referer = REFERER)
    }

    // ---------- 接口数据 ----------

    @Serializable
    private data class FolderList(
        val count: Int = 0,
        val list: List<Folder> = emptyList(),
        @SerialName("has_more") val hasMore: Boolean = false,
    )

    @Serializable
    private data class Folder(
        val id: Long = 0,
        val mid: Long = 0,
        val attr: Int = 0,
        val title: String = "",
        val intro: String = "",
        val cover: String = "",
        val type: Int = 0,
        val state: Int = 0,
        @SerialName("media_count") val count: Int = 0,
        @SerialName("fav_state") val favState: Int = 0,
        val upper: Upper = Upper(),
    ) {
        /** @param self 当前账号，自己的收藏夹不写是谁的 */
        fun toFolder(self: Long) = FavFolder(
            id = id,
            mid = mid,
            title = title,
            intro = intro,
            cover = cover,
            count = count,
            // 第 0 位：私密；第 1 位：自己新建的，默认夹没有
            isPrivate = (attr and 1) == 1,
            isDefault = (attr and 2) == 0,
            favored = favState == 1,
            owner = if (mid == self) "" else upper.name,
        )
    }

    @Serializable
    private data class Upper(val mid: Long = 0, val name: String = "")

    @Serializable
    private data class ResourceList(
        val medias: List<Media> = emptyList(),
        @SerialName("has_more") val hasMore: Boolean = false,
    )

    @Serializable
    private data class Media(
        val id: Long = 0,
        val type: Int = 0,
        val title: String = "",
        val cover: String = "",
        val page: Int = 0,
        val duration: Int = 0,
        val attr: Int = 0,
        val link: String = "",
        val upper: Upper = Upper(),
        @SerialName("cnt_info") val counts: Counts = Counts(),
        @SerialName("fav_time") val favTime: Long = 0,
        val ugc: Ugc? = null,
    ) {
        fun toResource(): FavResource? {
            val kind = FavResourceKind.of(type) ?: return null
            return FavResource(
                id = id,
                kind = kind,
                title = title,
                cover = cover,
                duration = duration,
                pages = page,
                author = upper.name,
                authorMid = upper.mid,
                plays = counts.play,
                danmaku = counts.danmaku,
                favoredAt = favTime,
                cid = ugc?.firstCid ?: 0L,
                link = link,
                invalid = attr != 0,
            )
        }
    }

    @Serializable
    private data class Counts(val play: Long = 0, val danmaku: Long = 0)

    @Serializable
    private data class Ugc(@SerialName("first_cid") val firstCid: Long = 0)

    @Serializable
    private data class ArticleList(
        val items: List<Article> = emptyList(),
        @SerialName("has_more") val hasMore: Boolean = false,
    )

    @Serializable
    private data class Article(
        @SerialName("opus_id") val opusId: String = "",
        val content: String = "",
        val author: Upper = Upper(),
        val cover: Image = Image(),
        @SerialName("pub_time") val pubTime: String = "",
    )

    @Serializable
    private data class Image(val url: String = "")

    @Serializable
    private data class NoteList(val list: List<Note> = emptyList(), val page: PageInfo? = null)

    @Serializable
    private data class Note(
        val cvid: Long = 0,
        @SerialName("note_id") val noteId: Long = 0,
        val title: String = "",
        val summary: String = "",
        val message: String = "",
        @SerialName("web_url") val webUrl: String = "",
        val arc: Arc = Arc(),
    )

    @Serializable
    private data class Arc(val pic: String = "")

    @Serializable
    private data class PageInfo(val total: Int = 0)

    @Serializable
    private data class TopicData(@SerialName("topic_list") val topicList: TopicList = TopicList())

    @Serializable
    private data class TopicList(
        @SerialName("topic_items") val items: List<Topic> = emptyList(),
        @SerialName("page_info") val page: PageInfo = PageInfo(),
    )

    @Serializable
    private data class Topic(
        val id: Long = 0,
        val name: String = "",
        val view: Long = 0,
        val discuss: Long = 0,
    )
}
