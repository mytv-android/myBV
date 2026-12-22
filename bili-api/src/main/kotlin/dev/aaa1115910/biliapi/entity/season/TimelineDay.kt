package dev.aaa1115910.biliapi.entity.season

import java.util.Date

/** 时间表的两个来源，[type] 是接口参数 */
enum class TimelineKind(internal val type: Int) { Bangumi(1), GuoChuang(4) }

/** 时间表里的一天。[dateText] 例如 `12-22`；[dayOfWeek] 1 是周一，7 是周日 */
data class TimelineDay(
    val date: Date,
    val dateText: String,
    val dayOfWeek: Int,
    val isToday: Boolean,
    val episodes: List<TimelineEpisode>,
)

/**
 * 时间表里的一话。
 *
 * @param index 例如「第10话」
 * @param time 例如 `22:00`
 * @param publishAt 播出时间，秒
 * @param delayReason 延期的原因，没写是空的
 * @param follow 接口说追了；接口常常不给这一项，false 不代表没追
 */
data class TimelineEpisode(
    val kind: TimelineKind,
    val seasonId: Int,
    val episodeId: Int,
    val title: String,
    val cover: String,
    val index: String,
    val time: String,
    val publishAt: Long,
    val published: Boolean,
    val delayed: Boolean,
    val delayReason: String,
    val follow: Boolean,
)
