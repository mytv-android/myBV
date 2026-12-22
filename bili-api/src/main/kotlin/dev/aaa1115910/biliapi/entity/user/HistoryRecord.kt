package dev.aaa1115910.biliapi.entity.user

/** 观看记录的种类，[business] 是接口里的业务名。不认识的归到 [Other]，用原链接打开，不丢掉 */
enum class HistoryKind(val business: String) {
    Video("archive"),
    Pgc("pgc"),
    Live("live"),
    Article("article"),
    ArticleList("article-list"),
    Other("");

    val isArticle: Boolean get() = this == Article || this == ArticleList

    companion object {
        fun of(business: String): HistoryKind = entries.firstOrNull { it.business == business } ?: Other
    }
}

/** 在哪种设备上看的 */
enum class HistoryDevice {
    Phone, Web, Tablet, Tv, Other;

    companion object {
        fun of(dt: Int): HistoryDevice = when (dt) {
            1, 3, 5, 7 -> Phone
            2 -> Web
            4, 6 -> Tablet
            33 -> Tv
            else -> Other
        }
    }
}

/**
 * 一条观看记录。
 *
 * @param business 业务名，删除时要用原文
 * @param oid 视频 aid、直播间号、专栏 cv 号，按 [kind] 不同
 * @param part 分 P 或分集标题
 * @param viewAt 秒级时间戳
 * @param progress 看到第几秒，-1 是看完
 */
data class HistoryRecord(
    val business: String,
    val kid: Long,
    val oid: Long,
    val cid: Long,
    val epId: Int,
    val title: String,
    val part: String,
    val cover: String,
    val author: String,
    val authorMid: Long,
    val viewAt: Long,
    val progress: Int,
    val duration: Int,
    val device: HistoryDevice,
    val living: Boolean,
    val uri: String,
) {
    val kind: HistoryKind get() = HistoryKind.of(business)
    val key: String get() = "${business}_$kid"

    /** 只有视频和番剧才有“看完”一说 */
    val isPlayable: Boolean get() = kind == HistoryKind.Video || kind == HistoryKind.Pgc
    val finished: Boolean get() = isPlayable && (progress == -1 || (duration > 0 && progress >= duration))
    val fraction: Float?
        get() = when {
            !isPlayable -> null
            finished -> 1f
            duration > 0 && progress > 0 -> (progress.toFloat() / duration).coerceIn(0f, 1f)
            else -> null
        }
}

/** 下一页从哪里接着取 */
data class HistoryCursor(val max: Long, val viewAt: Long, val business: String)

/** [next] 为空表示到底了 */
data class HistoryRecordPage(val items: List<HistoryRecord>, val next: HistoryCursor?)

data class HistorySearchPage(val items: List<HistoryRecord>, val hasMore: Boolean)
