package dev.aaa1115910.biliapi.entity.favorite

/**
 * 收藏夹。
 *
 * @param cover 选夹弹层用的简表接口不给封面，此时为空
 * @param favored 查某个视频时：它在不在这个夹里
 * @param owner 建夹的人，自己的夹为空
 */
data class FavFolder(
    val id: Long,
    val mid: Long,
    val title: String,
    val intro: String = "",
    val cover: String = "",
    val count: Int = 0,
    val isPrivate: Boolean = false,
    val isDefault: Boolean = false,
    val favored: Boolean = false,
    val owner: String = "",
) {
    val capacity: Int get() = if (isDefault) DEFAULT_CAPACITY else CAPACITY
    val isFull: Boolean get() = count >= capacity

    companion object {
        const val DEFAULT_CAPACITY = 50_000
        const val CAPACITY = 1_000
        const val MAX_TITLE = 20
        const val MAX_INTRO = 200
        /** 超过这个数，服务器不接受手动排序 */
        const val MAX_SORTABLE = 1_000
    }
}

/** 收藏夹里能认出来的类型，其余的跳过 */
enum class FavResourceKind(val type: Int) {
    Video(2),
    Audio(12),
    Collection(21),
    Episode(24);

    companion object {
        fun of(type: Int): FavResourceKind? = entries.firstOrNull { it.type == type }
    }
}

/**
 * 收藏夹里的一条。
 *
 * @param id 视频是 aid，番剧是 epId，合集是 seasonId
 * @param cid 视频第一 P 的 cid，连播时要用，可能为 0
 * @param invalid 已经失效，打不开
 */
data class FavResource(
    val id: Long,
    val kind: FavResourceKind,
    val title: String,
    val cover: String,
    val duration: Int,
    val pages: Int,
    val author: String,
    val authorMid: Long,
    val plays: Long,
    val danmaku: Long,
    val favoredAt: Long,
    val cid: Long,
    val link: String,
    val invalid: Boolean,
) {
    /** 接口认的写法：id:类型 */
    val key: String get() = "$id:${kind.type}"
}

/** [skipped] 是这一页里不认识、没显示的条数 */
data class FavResourcePage(val items: List<FavResource>, val hasMore: Boolean, val skipped: Int)

/** 夹内排序，[order] 是接口参数 */
enum class FavOrder(val order: String) { Recent("mtime"), Plays("view"), Published("pubtime") }

/** 订阅的合集或别人的收藏夹。[invalid] 时原作者已经删掉 */
data class FavSubscription(
    val id: Long,
    val isSeason: Boolean,
    val title: String,
    val cover: String,
    val count: Int,
    val owner: String,
    val ownerMid: Long,
    val invalid: Boolean,
) {
    val key: String get() = if (isSeason) "season:$id" else "folder:$id"
}

data class FavArticle(
    val opusId: String,
    val content: String,
    val cover: String,
    val author: String,
    val time: String,
)

/** 笔记。[isPublic] 时 [id] 是专栏号，否则是笔记号 */
data class FavNote(
    val id: String,
    val isPublic: Boolean,
    val title: String,
    val summary: String,
    val cover: String,
    val time: String,
    val url: String,
)

data class FavTopic(val id: Long, val name: String, val views: Long, val discussions: Long)

/** 一页内容，[hasMore] 表示还有下一页 */
data class FavPage<T>(val items: List<T>, val hasMore: Boolean, val total: Int? = null)
