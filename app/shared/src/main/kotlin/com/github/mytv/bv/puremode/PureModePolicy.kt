package com.github.mytv.bv.puremode

/**
 * 纯净模式的判定规则。全部是纯函数，不依赖 Android，规则本身由单元测试覆盖。
 *
 * 纯净模式的定义：只看「已关注的 UP 主」投稿的视频。由此得到两条规则：
 * 1. 视频按作者 mid 判定，作者未知（null / 0）一律不放行——宁可漏放，不可错放；
 * 2. 番剧、影视等 PGC 内容没有「UP 主」可以核对，整体不放行
 *    （详情里 redirectToEp 为 true 的稿件即属此类，由 PureModeRepository 判定）。
 *
 * 推荐流、热门、分区这类以陌生内容为主的入口不做逐条过滤（过滤完所剩无几，分页也会空转），
 * 而是在界面层整体隐藏；这里只负责「某条内容能不能看」。
 */
object PureModePolicy {

    /** [pureMode] 关闭时一律放行；开启时只放行 [followed] 里 UP 主的视频。 */
    fun allowsVideo(pureMode: Boolean, followed: Set<Long>, ownerMid: Long?): Boolean =
        !pureMode || (ownerMid != null && ownerMid > 0 && followed.contains(ownerMid))

    /** 按作者过滤一组视频；纯净模式下取不到作者（null）的条目会被丢弃。 */
    fun <T> filterVideos(
        pureMode: Boolean,
        followed: Set<Long>,
        items: List<T>,
        ownerMid: (T) -> Long?,
    ): List<T> {
        if (!pureMode) return items
        return items.filter { allowsVideo(true, followed, ownerMid(it)) }
    }
}

/** 纯净模式拦截了这次加载；文案在 [message] 里，界面直接展示。 */
class PureModeBlockedException(message: String) : Exception(message)

/** mid 集合与 DataStore 字符串之间的编解码：逗号分隔的十进制。 */
internal fun encodeMids(mids: Collection<Long>): String = mids.joinToString(",")

internal fun decodeMids(raw: String): Set<Long> =
    if (raw.isBlank()) emptySet() else raw.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
