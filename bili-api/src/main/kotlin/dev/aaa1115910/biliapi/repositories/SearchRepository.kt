package dev.aaa1115910.biliapi.repositories

import bilibili.app.interfaces.v1.suggestionResult3Req
import bilibili.pagination.pagination
import bilibili.polymer.app.search.v1.Item
import bilibili.polymer.app.search.v1.SearchByTypeRequest
import bilibili.polymer.app.search.v1.searchByTypeRequest
import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.entity.search.Hotword
import dev.aaa1115910.biliapi.entity.search.SearchItem
import dev.aaa1115910.biliapi.grpc.utils.handleGrpcException
import dev.aaa1115910.biliapi.http.BiliHttpApi
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.util.asArray
import dev.aaa1115910.biliapi.util.asObject
import dev.aaa1115910.biliapi.util.asText
import dev.aaa1115910.biliapi.util.child
import dev.aaa1115910.biliapi.util.convertStringTimeToSeconds
import dev.aaa1115910.biliapi.util.imageUrl
import dev.aaa1115910.biliapi.util.int
import dev.aaa1115910.biliapi.util.items
import dev.aaa1115910.biliapi.util.long
import dev.aaa1115910.biliapi.util.text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.koin.core.annotation.Single
import java.net.HttpURLConnection
import java.net.URL

@Single
class SearchRepository(
    private val authRepository: AuthRepository,
    private val channelRepository: ChannelRepository,
    private val session: BiliSessionApi,
) {
    private val searchSuggestStub
        get() = runCatching {
            bilibili.app.interfaces.v1.SearchGrpcKt.SearchCoroutineStub(channelRepository.defaultChannel!!)
        }.getOrNull()

    private val searchResultStub
        get() = runCatching {
            bilibili.polymer.app.search.v1.SearchGrpcKt.SearchCoroutineStub(channelRepository.defaultChannel!!)
        }.getOrNull()

    suspend fun getSearchHotwords(
        limit: Int = 30,
        preferApiType: ApiType = ApiType.Web
    ): List<Hotword> {
        return when (preferApiType) {
            ApiType.Web -> BiliHttpApi.getWebSearchSquare(limit = limit)
                .getResponseData().trending.list
                .map { Hotword.fromHttpWebHotword(it) }

            ApiType.App -> BiliHttpApi.getSearchTrendRank(limit = 50)
                .getResponseData().list
                .map { Hotword.fromHttpAppSearchTrendingHotword(it) }
        }
    }

    suspend fun getSearchSuggest(
        keyword: String,
        preferApiType: ApiType = ApiType.App
    ): List<String> {
        return when (preferApiType) {
            ApiType.Web -> BiliHttpApi.getKeywordSuggest(
                term = keyword,
                buvid = authRepository.buvid ?: "",
                sessData = authRepository.sessionData,
            ).suggests.map { it.value }

            ApiType.App -> searchSuggestStub?.suggest3(suggestionResult3Req {
                this.keyword = keyword
            })?.listList?.map { it.keyword } ?: emptyList()
        }
    }

    /**
     * 按分类搜索。直播和专栏只有 Web 接口，[preferApiType] 对它们不起作用。
     *
     * 被风控拒绝时抛 [BiliApiException]（kind 是 Captcha），不当成没有结果。
     */
    suspend fun search(
        query: SearchQuery,
        cursor: SearchCursor = SearchCursor(),
        preferApiType: ApiType = ApiType.Web,
    ): SearchPage =
        if (preferApiType == ApiType.App && query.type.appType != null) {
            searchWithApp(query, query.type.appType, cursor)
        } else {
            searchWithWeb(query, cursor)
        }

    private suspend fun searchWithWeb(query: SearchQuery, cursor: SearchCursor): SearchPage {
        val filters: Map<String, Any?> = when (query.type) {
            SearchType.Video -> mapOf(
                "order" to query.videoSort.webOrder,
                "duration" to query.duration.ordinal.takeIf { it > 0 },
                "tids" to query.tid.takeIf { it > 0 },
                "pubtime_begin_s" to query.pubFrom.takeIf { it > 0L },
                "pubtime_end_s" to query.pubTo.takeIf { it > 0L },
            )

            SearchType.User -> mapOf(
                "order" to query.userSort.webOrder,
                "order_sort" to (if (query.userSort.ascending) 1 else 0).takeIf { query.userSort.webOrder != null },
                "user_type" to query.userType.ordinal,
            )

            SearchType.Article -> mapOf(
                "order" to query.articleSort.webOrder,
                "category_id" to query.articleCategory,
            )

            else -> emptyMap()
        }
        val data = searchGet(
            "/x/web-interface/wbi/search/type",
            mapOf(
                "search_type" to query.type.webType,
                "keyword" to query.keyword,
                "page" to cursor.webPage,
                "page_size" to WEB_PAGE_SIZE,
                "platform" to "pc",
            ) + filters,
        ).asObject() ?: throw emptyReply()
        val items = data.items("result").mapNotNull { parse(query.type, it) }
        return SearchPage(
            items = items,
            total = data.int("numResults"),
            next = SearchCursor(webPage = cursor.webPage + 1)
                .takeIf { items.isNotEmpty() && cursor.webPage < data.int("numPages") },
        )
    }

    /** 每类各有多少结果，加上第一页视频。 */
    suspend fun getOverview(keyword: String): SearchOverview {
        val data = searchGet(
            "/x/web-interface/wbi/search/all/v2",
            mapOf("keyword" to keyword, "page" to 1, "page_size" to WEB_PAGE_SIZE, "platform" to "pc"),
        ).asObject() ?: throw emptyReply()
        val counts = data.child("pageinfo") ?: JsonObject(emptyMap())
        val videoTotal = counts.child(SearchType.Video.webType)?.int("numResults") ?: 0
        // 别的分类在这里常常是空的，要看的时候再单独搜
        val videos = data.items("result")
            .firstOrNull { it.text("result_type") == SearchType.Video.webType }
            ?.items("data").orEmpty()
            .mapNotNull { parse(SearchType.Video, it) }
        return SearchOverview(
            counts = SearchType.entries.mapNotNull { type ->
                counts.child(type.webType)?.let { type to it.int("numResults") }
            }.toMap(),
            videos = SearchPage(
                items = videos,
                total = videoTotal,
                next = SearchCursor(webPage = 2).takeIf { videos.isNotEmpty() && videoTotal > WEB_PAGE_SIZE },
            ),
        )
    }

    /**
     * 搜索接口对“有设备标识、没登录”的请求直接要求人机验证，什么 Cookie 都不带反而正常
     * （2026-12 用同一签名反复对比过）。所以没登录时不带；登录后被拦也按不带的方式再试一次。
     */
    private suspend fun searchGet(path: String, params: Map<String, Any?>): JsonElement {
        if (session.isLoggedIn) {
            try {
                return session.get(path, params, referer = WEB_REFERER)
            } catch (e: BiliApiException) {
                if (e.kind != BiliErrorKind.Captcha) throw e
            }
        }
        return session.get(path, params, referer = WEB_REFERER, bare = true)
    }

    private fun emptyReply() = BiliApiException(0, "搜索没有返回内容", BiliErrorKind.Server)

    private suspend fun searchWithApp(query: SearchQuery, appType: Int, cursor: SearchCursor): SearchPage {
        val request = searchByTypeRequest {
            keyword = query.keyword
            type = appType
            categorySort = query.videoSort.appSort ?: SearchByTypeRequest.CategorySort.CATEGORY_SORT_DEFAULT
            userType = query.userType.appType
            userSort = query.userSort.appSort
            pagination = pagination { next = cursor.appNext }
        }
        val reply = runCatching {
            val stub = searchResultStub ?: throw IllegalStateException("Search result stub is not initialized")
            stub.searchByType(request)
        }.onFailure { handleGrpcException(it) }.getOrThrow()
        val items = reply.itemsList.mapNotNull { item -> runCatching { parse(item) }.getOrNull() }
        val next = reply.pagination.next
        return SearchPage(
            items = items,
            total = null,
            next = SearchCursor(appNext = next).takeIf { items.isNotEmpty() && next.isNotBlank() },
        )
    }

    /** 专栏号换成动态 id，专栏在动态详情页里看。查不到时为空。 */
    suspend fun getArticleDynamicId(articleId: Long): String =
        session.get(
            "/x/polymer/web-dynamic/v1/detail",
            mapOf("rid" to articleId, "type" to 64, "timezone_offset" to -480, "features" to "itemOpusStyle"),
            referer = "https://t.bilibili.com/",
        ).asObject()?.child("item")?.text("id_str").orEmpty()

    /** b23.tv 短链接指向的地址；打不开或不是跳转时为 null。 */
    suspend fun resolveShortLink(link: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val connection = URL(link).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                connection.getHeaderField("Location")
            } finally {
                connection.disconnect()
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    // ---------- 解析 ----------

    /** 混在结果里的课程、广告没有对应的 id，返回 null 丢掉。 */
    private fun parse(type: SearchType, json: JsonObject): SearchItem? = when (type) {
        SearchType.Video -> SearchItem.Video(
            aid = json.long("aid"),
            title = json.plainText("title"),
            cover = imageUrl(json.text("pic")),
            author = json.text("author"),
            authorMid = json.long("mid"),
            duration = json.text("duration").convertStringTimeToSeconds(),
            play = json.text("play").toIntOrNull(),
            danmaku = (json["danmaku"] ?: json["video_review"]).asText().toIntOrNull(),
            pubTime = json.long("pubdate"),
        ).takeIf { it.aid > 0L }

        SearchType.Bangumi, SearchType.Cinema -> SearchItem.Pgc(
            seasonId = json.int("season_id"),
            title = json.plainText("title"),
            cover = imageUrl(json.text("cover")),
            score = json.child("media_score")?.text("score")?.toFloatOrNull() ?: 0f,
            typeName = json.text("season_type_name"),
            area = json.text("areas"),
            styles = json.text("styles"),
            progress = json.text("index_show"),
        ).takeIf { it.seasonId > 0 }

        SearchType.User -> {
            val official = json.child("official_verify")
            SearchItem.User(
                mid = json.long("mid"),
                name = json.plainText("uname"),
                avatar = imageUrl(json.text("upic")),
                sign = json.text("usign").trim(),
                fans = json.text("fans").toIntOrNull(),
                archives = json.text("videos").toIntOrNull(),
                level = json.int("level"),
                liveRoomId = if (json.int("is_live") == 1) json.long("room_id") else 0L,
                verified = if (official != null && official.int("type") >= 0) official.text("desc") else "",
            ).takeIf { it.mid > 0L }
        }

        SearchType.LiveRoom -> SearchItem.LiveRoom(
            roomId = json.long("roomid"),
            title = json.plainText("title"),
            cover = imageUrl(json.text("user_cover").ifBlank { json.text("cover") }),
            anchor = json.plainText("uname"),
            anchorMid = json.long("uid"),
            avatar = imageUrl(json.text("uface")),
            area = json.plainText("cate_name"),
            online = json.int("online"),
        ).takeIf { it.roomId > 0L }

        SearchType.Anchor -> SearchItem.Anchor(
            mid = json.long("uid"),
            roomId = json.long("roomid"),
            name = json.plainText("uname"),
            avatar = imageUrl(json.text("uface")),
            area = json.plainText("cate_name"),
            fans = json.int("attentions"),
            isLive = json.int("live_status") == 1,
        ).takeIf { it.mid > 0L }

        SearchType.Article -> SearchItem.Article(
            id = json.long("id"),
            title = json.plainText("title"),
            summary = json.plainText("desc"),
            cover = imageUrl(json["image_urls"].asArray()?.firstOrNull().asText()),
            author = json.text("author"),
            authorMid = json.long("mid"),
            category = json.text("category_name"),
            view = json.int("view"),
            like = json.int("like"),
            reply = json.int("reply"),
            pubTime = json.long("pub_time"),
        ).takeIf { it.id > 0L }
    }

    private fun parse(item: Item): SearchItem? = when (item.cardItemCase) {
        Item.CardItemCase.AV -> SearchItem.Video(
            aid = item.param.toLong(),
            title = item.av.title.plain(),
            cover = imageUrl(item.av.cover),
            author = item.av.author,
            authorMid = item.av.mid,
            duration = item.av.duration.convertStringTimeToSeconds(),
            play = item.av.play,
            danmaku = item.av.danmaku,
            pubTime = item.av.ptime.toLong(),
        )

        Item.CardItemCase.BANGUMI -> SearchItem.Pgc(
            seasonId = item.bangumi.seasonId.toInt(),
            title = item.bangumi.title.plain(),
            cover = imageUrl(item.bangumi.cover),
            score = item.bangumi.rating.toFloat(),
            typeName = item.bangumi.seasonTypeName,
            area = item.bangumi.area,
            styles = item.bangumi.styles,
            progress = item.bangumi.label,
        )

        Item.CardItemCase.AUTHOR -> SearchItem.User(
            mid = item.param.toLong(),
            name = item.author.title.plain(),
            avatar = imageUrl(item.author.cover),
            sign = item.author.sign.trim(),
            fans = item.author.fans,
            archives = item.author.archives,
            level = item.author.level,
            liveRoomId = if (item.author.liveStatus == 1) item.author.roomid.toLong() else 0L,
            verified = if (item.author.hasOfficialVerify()) item.author.officialVerify.desc else "",
        )

        else -> null
    }

    private fun JsonObject.plainText(key: String) = text(key).plain()

    /** 去掉命中词的 <em> 标签，还原转义字符 */
    private fun String.plain(): String = replace(HTML_TAG, "")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .trim()

    private companion object {
        const val WEB_PAGE_SIZE = 20
        const val WEB_REFERER = "https://search.bilibili.com/"
        val HTML_TAG = Regex("<[^>]+>")
    }
}

/** 搜索条件。只有 [type] 用得上的才会发出去。 */
data class SearchQuery(
    val keyword: String,
    val type: SearchType,
    val videoSort: SearchVideoSort = SearchVideoSort.Default,
    val duration: SearchDuration = SearchDuration.All,
    /** 0 = 全部分区 */
    val tid: Int = 0,
    /** 发布时间范围，秒，0 = 不限 */
    val pubFrom: Long = 0L,
    val pubTo: Long = 0L,
    val userSort: SearchUserSort = SearchUserSort.Default,
    val userType: SearchUserType = SearchUserType.All,
    val articleSort: SearchArticleSort = SearchArticleSort.Default,
    /** 0 = 全部，见 [SearchArticleCategories] */
    val articleCategory: Int = 0,
)

/** 翻页位置。 */
data class SearchCursor(val webPage: Int = 1, val appNext: String = "")

data class SearchPage(
    val items: List<SearchItem>,
    /** App 接口不给总数，为 null */
    val total: Int?,
    /** null = 没有更多 */
    val next: SearchCursor?,
)

data class SearchOverview(val counts: Map<SearchType, Int>, val videos: SearchPage)

/** @param appType App 接口里的类型号，null = 只能用 Web 接口 */
enum class SearchType(internal val webType: String, internal val appType: Int?) {
    Video("video", 10),
    Bangumi("media_bangumi", 7),
    Cinema("media_ft", 8),
    LiveRoom("live_room", null),
    Anchor("live_user", null),
    User("bili_user", 2),
    Article("article", null),
}

/** 视频排序。[supports] 为 false 的不要给用户选。 */
enum class SearchVideoSort(
    internal val webOrder: String?,
    internal val appSort: SearchByTypeRequest.CategorySort?,
) {
    Default("totalrank", SearchByTypeRequest.CategorySort.CATEGORY_SORT_DEFAULT),
    MostPlayed("click", SearchByTypeRequest.CategorySort.CATEGORY_SORT_CLICK_COUNT),
    Latest("pubdate", SearchByTypeRequest.CategorySort.CATEGORY_SORT_PUBLISH_TIME),
    MostDanmaku("dm", null),
    MostFavorite("stow", null),
    MostComment("scores", SearchByTypeRequest.CategorySort.CATEGORY_SORT_COMMENT_COUNT),
    MostLiked(null, SearchByTypeRequest.CategorySort.CATEGORY_SORT_LIKE_COUNT);

    fun supports(apiType: ApiType): Boolean =
        if (apiType == ApiType.Web) webOrder != null else appSort != null
}

/** 视频时长。只有 Web 接口能筛；顺序就是接口的取值。 */
enum class SearchDuration { All, Under10, From10To30, From30To60, Over60 }

enum class SearchUserSort(
    internal val webOrder: String?,
    internal val ascending: Boolean,
    internal val appSort: SearchByTypeRequest.UserSort,
) {
    Default(null, false, SearchByTypeRequest.UserSort.USER_SORT_DEFAULT),
    FansDescending("fans", false, SearchByTypeRequest.UserSort.USER_SORT_FANS_DESCEND),
    FansAscending("fans", true, SearchByTypeRequest.UserSort.USER_SORT_FANS_ASCEND),
    LevelDescending("level", false, SearchByTypeRequest.UserSort.USER_SORT_LEVEL_DESCEND),
    LevelAscending("level", true, SearchByTypeRequest.UserSort.USER_SORT_LEVEL_ASCEND),
}

/** 顺序就是 Web 接口的取值。 */
enum class SearchUserType(internal val appType: SearchByTypeRequest.UserType) {
    All(SearchByTypeRequest.UserType.ALL),
    Uploader(SearchByTypeRequest.UserType.UP),
    Normal(SearchByTypeRequest.UserType.NORMAL_USER),
    Verified(SearchByTypeRequest.UserType.AUTHENTICATED_USER),
}

enum class SearchArticleSort(internal val webOrder: String) {
    Default("totalrank"),
    Latest("pubdate"),
    MostViewed("click"),
    MostLiked("attention"),
    MostComment("scores"),
}

/** 专栏分区：id 到名字。 */
val SearchArticleCategories: List<Pair<Int, String>> = listOf(
    2 to "动画",
    1 to "游戏",
    28 to "影视",
    3 to "生活",
    29 to "兴趣",
    16 to "轻小说",
    17 to "科技",
    41 to "笔记",
)
