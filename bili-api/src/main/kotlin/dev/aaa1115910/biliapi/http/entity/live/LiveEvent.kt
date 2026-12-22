package dev.aaa1115910.biliapi.http.entity.live

import dev.aaa1115910.biliapi.entity.live.LiveEmote
import dev.aaa1115910.biliapi.entity.live.LiveMedal
import dev.aaa1115910.biliapi.entity.live.LiveSuperChat

interface LiveEvent

data class DanmakuEvent(
    val content: String,
    val mid: Long,
    val username: String,
    val medalName: String? = null,
    val medalLevel: Int? = null,
    /** 发送者用户等级（info[4][0]，0-60），用于按等级过滤直播弹幕 */
    val userLevel: Int = 0,
    /** 弹幕编号，撤回和举报时用 */
    val id: String = "",
    val color: Int = 0xFFFFFF,
    val face: String = "",
    val medal: LiveMedal? = null,
    /** 房管 */
    val isAdmin: Boolean = false,
    /** 整条弹幕就是一张表情图 */
    val sticker: LiveEmote? = null,
    /** 文字里夹着的小表情，键形如 `[dog]` */
    val emotes: Map<String, LiveEmote> = emptyMap(),
    val replyMid: Long = 0L,
    val replyName: String = "",
    val sentByMe: Boolean = false,
    /** 发送时间，Unix 秒 */
    val timestamp: Long = 0L,
    /** 举报时要带回去的校验值 */
    val sign: String = "",
    val dmType: Int = 0,
) : LiveEvent

/** 弹幕被撤回。 */
data class RecallDanmakuEvent(val id: String) : LiveEvent

/** 进入直播间/关注主播事件。 */
data class InteractWordEvent(
    val uid: Long,
    val uname: String,
    val interactType: InteractType,
    val medal: LiveMedal? = null,
) : LiveEvent

enum class InteractType(val code: Int) {
    Enter(1), Follow(2), Share(3);

    companion object {
        fun fromCode(code: Int): InteractType? = entries.find { it.code == code }
    }
}

/** 高能榜在线人数事件。 */
data class OnlineRankCountEvent(
    val count: Int,
    val text: String = "",
) : LiveEvent

/** 看过人数变化事件。 */
data class WatchedChangeEvent(
    val num: Int,
    val textLarge: String,
    val textSmall: String
) : LiveEvent

/** 主播准备中（下播）事件。 */
data class PreparingEvent(
    val roomId: Long
) : LiveEvent

/** 房间人气/粉丝数实时更新事件。 */
data class RoomRealTimeMessageUpdateEvent(
    val roomId: Long,
    val popularity: Int,
    val fans: Int,
    val fansClub: String
) : LiveEvent

/** 开播。 */
data object LiveStartEvent : LiveEvent

/** 标题或分区改了。 */
data class RoomChangeEvent(
    val title: String,
    val areaName: String,
    val parentAreaName: String,
) : LiveEvent

/** 管理员警告、切断直播，以及服务端发来的说明。 */
data class LiveNoticeEvent(
    val message: String,
    /** 直播被切断 */
    val cutOff: Boolean = false,
) : LiveEvent

/** 有人被禁言。 */
data class RoomBlockEvent(val uid: Long, val uname: String) : LiveEvent

data class SuperChatEvent(val superChat: LiveSuperChat) : LiveEvent

data class SuperChatDeleteEvent(val ids: List<Long>) : LiveEvent

/** 开通大航海。[level] 1 总督、2 提督、3 舰长。 */
data class GuardBuyEvent(val uid: Long, val uname: String, val level: Int, val count: Int) : LiveEvent

/** 本场累计点赞数。 */
data class LikeCountEvent(val count: Long) : LiveEvent

/** 聊天服务器连上或断开。断开后会自动重连。 */
data class LiveConnectionEvent(val connected: Boolean) : LiveEvent
