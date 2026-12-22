package dev.aaa1115910.biliapi.entity.user

/**
 * 稍后再看里的一条。
 *
 * @param progress 看到第几秒，-1 是看完，0 是没看过
 * @param addedAt 加进来的时间，秒
 * @param epId 番剧才有
 * @param invalid 视频已经失效，打不开
 */
data class ToViewEntry(
    val aid: Long,
    val cid: Long,
    val title: String,
    val cover: String,
    val author: String,
    val authorMid: Long,
    val duration: Int,
    val progress: Int,
    val addedAt: Long,
    val epId: Int,
    val isPgc: Boolean,
    val vertical: Boolean,
    val invalid: Boolean,
) {
    val finished: Boolean get() = progress == -1 || (duration > 0 && progress >= duration)
    val fraction: Float?
        get() = when {
            finished -> 1f
            duration > 0 && progress > 0 -> (progress.toFloat() / duration).coerceIn(0f, 1f)
            else -> null
        }
}

data class ToViewPage(val items: List<ToViewEntry>, val total: Int, val hasMore: Boolean)
