package com.github.mytv.bv.ui.navigation

import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data class ShortsRoute(val startAid: Long? = null)
@Serializable data object PgcRoute
@Serializable data object LiveRoute

/** [roomId] 支持短号（load 时先经 room_init 换成长号）。 */
@Serializable data class LivePlayerRoute(val roomId: Int)
@Serializable data object DynamicRoute
@Serializable data object MeRoute
/** "" = 会话；"settings" = LLM 端点；"agents" = Agent 与 Skill。 */
@Serializable data class HarnessRoute(val section: String = "")
@Serializable data class SearchRoute(val query: String = "")
@Serializable data class VideoRoute(val aid: Long)
@Serializable data class SeasonRoute(val seasonId: Int? = null, val epId: Int? = null)

/** 参数照抄旧 VideoPlayerV3Activity（电视）/ VideoPlayerActivity（手机）的 Intent extras。 */
@Serializable
data class PlayerRoute(
    val aid: Long,
    val cid: Long = 0,
    val title: String = "",
    val partTitle: String = "",
    val played: Int = 0,
    val fromSeason: Boolean = false,
    val subType: Int = 0,
    val epid: Int = 0,
    val seasonId: Int = 0,
    val isVerticalVideo: Boolean = false,
    val proxyArea: Int = 0,
    val playerIconIdle: String = "",
    val playerIconMoving: String = "",
)

@Serializable data class SpaceRoute(val mid: Long)
@Serializable data class TagRoute(val tagId: Int)
@Serializable data class DynamicDetailRoute(val id: String)
@Serializable data class PgcIndexRoute(val type: Int)
/** [dayOfWeek] 为 1..7（周一..周日），null 表示默认定位到今天。 */
@Serializable data class PgcTimelineRoute(val dayOfWeek: Int? = null)
@Serializable data object HistoryRoute
@Serializable data object FavoriteRoute
@Serializable data object ToViewRoute
@Serializable data object FollowingSeasonRoute
@Serializable data object FollowingRoute
@Serializable data object AccountsRoute
@Serializable data object UserLockRoute
/** 关闭纯净模式：验证守护账号的用户锁密码。 */
@Serializable data object PureModeDisableRoute
@Serializable data object LoginRoute

/** "" = 分类列表；"appearance" "play" "danmaku" "subtitle" "network" "account" "storage" "about" */
@Serializable data class SettingsRoute(val category: String = "")
@Serializable data object LogsRoute
@Serializable data object MediaCodecRoute
@Serializable data object SpeedTestRoute

/** 开源声明。[project] 非空时直接打开那一份许可证全文。 */
@Serializable data class LicensesRoute(val project: String = "")

/** 离线缓存 */
@Serializable data object OfflineRoute
/** 离线缓存里的一组（一个稿件、合集或一季），[groupId] 见 OfflineGroup.id */
@Serializable data class OfflineGroupRoute(val groupId: String)
/** 播放一条离线缓存，[itemId] 是 offline_item 表主键 */
@Serializable data class OfflinePlayerRoute(val itemId: Long)

/** 消息：四类通知 + 私信会话 */
@Serializable data object MessagesRoute
/** 一类通知，[type]：reply / at / like / system */
@Serializable data class NoticeRoute(val type: String)
@Serializable data class ChatRoute(val mid: Long, val name: String = "")

/** 发动态；[repostId] 非空时是转发 */
@Serializable data class ComposeDynamicRoute(val repostId: String = "")
/** 关注分组 */
@Serializable data object FollowGroupsRoute
/** 黑名单 */
@Serializable data object BlacklistRoute

/** 番剧点评（短评 / 长评） */
@Serializable data class PgcReviewRoute(val mediaId: Long, val title: String = "")
/** 合集（[seasonId]）或列表（[seriesId]）里的视频 */
@Serializable data class CollectionRoute(
    val mid: Long,
    val seasonId: Long = 0,
    val seriesId: Long = 0,
    val title: String = "",
)

/** 弹幕屏蔽规则 */
@Serializable data object DanmakuRulesRoute
/** 按用途分开用账号 */
@Serializable data object AccountRolesRoute
/** 备份与恢复（本机文件、WebDAV） */
@Serializable data object BackupRoute
