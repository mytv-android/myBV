package dev.aaa1115910.biliapi.http.entity.live

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/** 进房前的十来条聊天。没登录时 [room] 可能是空的。 */
@Serializable
data class HistoryDanmaku(
    val room: List<HistoryDanmakuItem> = emptyList()
) {
    @Serializable
    data class HistoryDanmakuItem(
        val text: String = "",
        @SerialName("dm_type")
        val dmType: Int = 0,
        val uid: Long = 0,
        val nickname: String = "",
        /** 形如 `2026-12-22 20:00:00` */
        val timeline: String = "",
        @SerialName("isadmin")
        val isAdmin: Int = 0,
        @SerialName("medal")
        private val _medal: List<JsonElement> = emptyList(),
        @Transient
        var medal: Medal? = null,
        @SerialName("user_level")
        val userLevel: List<JsonElement> = emptyList(),
        @SerialName("guard_level")
        val guardLevel: Int = 0,
        @SerialName("id_str")
        val idStr: String = "",
        @SerialName("check_info")
        val checkInfo: CheckInfo = CheckInfo(),
        val emoticon: Emoticon = Emoticon(),
        /** 文字里夹着的小表情 */
        val emots: Map<String, HistoryEmote>? = null,
        val user: HistoryUser? = null,
        val reply: HistoryReply? = null,
    ) {
        init {
            medal = runCatching {
                Medal(
                    level = _medal[0].jsonPrimitive.int,
                    name = _medal[1].jsonPrimitive.content,
                    up = _medal[2].jsonPrimitive.content,
                    roomId = _medal[3].jsonPrimitive.int
                )
            }.getOrNull()
        }
    }

    @Serializable
    data class HistoryEmote(val url: String = "", val width: Int = 0, val height: Int = 0)

    @Serializable
    data class HistoryUser(val base: Base? = null) {
        @Serializable
        data class Base(val name: String = "", val face: String = "")
    }

    @Serializable
    data class HistoryReply(
        @SerialName("reply_mid")
        val mid: Long = 0,
        @SerialName("reply_uname")
        val name: String = "",
    )
}

/**
 * 粉丝勋章
 *
 * 返回样例
 * ```
 *  [
 *      16,         //level
 *      "迷你鲨",    //name
 *      "hufang360",//up
 *      22739471,   //up room id
 *      12478086,
 *      "",
 *      0,
 *      12478086,   //medal_color_border（可能是）
 *      12478086,   //medal_color_end（可能是）
 *      12478086,   //medal_color_start（可能是）
 *      0,
 *      1,
 *      4328524
 *  ]
 * ```
 *
 * @param level 勋章等级
 * @param name 勋章名称
 * @param up 主播昵称
 * @param roomId 主播房间号
 */
data class Medal(
    val level: Int,
    val name: String,
    val up: String,
    val roomId: Int
)

/*
"medal": [
					16,         //level
					"迷你鲨",    //name
					"hufang360",//up
					22739471,   //up room id
					12478086,
					"",
					0,
					12478086,   //medal_color_border
					12478086,   //medal_color_end
					12478086,   //medal_color_start
					0,
					1,
					4328524
				],
 */

@Serializable
data class CheckInfo(
    val ts: Long = 0,
    val ct: String = ""
)

@Serializable
data class Emoticon(
    @SerialName("emoticon_unique")
    val emoticonUnique: String = "",
    val url: String = "",
    val height: Int = 0,
    val width: Int = 0
)
