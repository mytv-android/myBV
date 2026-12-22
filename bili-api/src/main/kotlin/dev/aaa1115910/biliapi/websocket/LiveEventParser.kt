package dev.aaa1115910.biliapi.websocket

import dev.aaa1115910.biliapi.entity.live.LiveEmote
import dev.aaa1115910.biliapi.entity.live.LiveMedal
import dev.aaa1115910.biliapi.entity.live.LiveSuperChat
import dev.aaa1115910.biliapi.http.entity.live.DanmakuEvent
import dev.aaa1115910.biliapi.http.entity.live.GuardBuyEvent
import dev.aaa1115910.biliapi.http.entity.live.InteractType
import dev.aaa1115910.biliapi.http.entity.live.InteractWordEvent
import dev.aaa1115910.biliapi.http.entity.live.LikeCountEvent
import dev.aaa1115910.biliapi.http.entity.live.LiveEvent
import dev.aaa1115910.biliapi.http.entity.live.LiveNoticeEvent
import dev.aaa1115910.biliapi.http.entity.live.LiveStartEvent
import dev.aaa1115910.biliapi.http.entity.live.OnlineRankCountEvent
import dev.aaa1115910.biliapi.http.entity.live.PreparingEvent
import dev.aaa1115910.biliapi.http.entity.live.RecallDanmakuEvent
import dev.aaa1115910.biliapi.http.entity.live.RoomBlockEvent
import dev.aaa1115910.biliapi.http.entity.live.RoomChangeEvent
import dev.aaa1115910.biliapi.http.entity.live.RoomRealTimeMessageUpdateEvent
import dev.aaa1115910.biliapi.http.entity.live.SuperChatDeleteEvent
import dev.aaa1115910.biliapi.http.entity.live.SuperChatEvent
import dev.aaa1115910.biliapi.http.entity.live.WatchedChangeEvent
import dev.aaa1115910.biliapi.util.asArray
import dev.aaa1115910.biliapi.util.asFlag
import dev.aaa1115910.biliapi.util.asInt
import dev.aaa1115910.biliapi.util.asLong
import dev.aaa1115910.biliapi.util.asObject
import dev.aaa1115910.biliapi.util.asText
import dev.aaa1115910.biliapi.util.child
import dev.aaa1115910.biliapi.util.flag
import dev.aaa1115910.biliapi.util.imageUrl
import dev.aaa1115910.biliapi.util.int
import dev.aaa1115910.biliapi.util.long
import dev.aaa1115910.biliapi.util.text
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** 把直播长连接推来的一条 JSON 消息翻译成 [LiveEvent]，用不上的命令返回 null。 */
internal object LiveEventParser {
    private const val DM_TYPE_STICKER = 1

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(message: JsonObject): LiveEvent? {
        val cmd = message.text("cmd")
        // 弹幕命令后面有时带版本后缀，如 DANMU_MSG:4:0:2:2:2:0
        if (cmd.startsWith("DANMU_MSG")) return parseDanmaku(message["info"].asArray() ?: return null)
        val data = message.child("data")
        return when (cmd) {
            "INTERACT_WORD" -> data?.let(::parseInteractJson)
            "INTERACT_WORD_V2" -> data?.let { parseInteractProto(it.text("pb")) }
            "ONLINE_RANK_COUNT" -> data?.let {
                OnlineRankCountEvent(
                    count = if (it.int("online_count") > 0) it.int("online_count") else it.int("count"),
                    text = it.text("online_count_text").ifBlank { it.text("count_text") },
                )
            }

            "WATCHED_CHANGE" -> data?.let {
                WatchedChangeEvent(
                    num = it.int("num"),
                    textLarge = it.text("text_large"),
                    textSmall = it.text("text_small"),
                )
            }

            "ROOM_REAL_TIME_MESSAGE_UPDATE" -> data?.let {
                RoomRealTimeMessageUpdateEvent(
                    roomId = it.long("roomid"),
                    popularity = it.int("popularity"),
                    fans = it.int("fans"),
                    fansClub = it.text("fans_club"),
                )
            }

            "LIKE_INFO_V3_UPDATE" -> data?.let { LikeCountEvent(it.long("click_count")) }
            "SUPER_CHAT_MESSAGE" -> data?.let(::parseSuperChat)?.let(::SuperChatEvent)
            "SUPER_CHAT_MESSAGE_DELETE" -> data?.get("ids").asArray()
                ?.map { it.asLong() }
                ?.let(::SuperChatDeleteEvent)

            "LIVE" -> LiveStartEvent
            "PREPARING" -> PreparingEvent(roomId = message.long("roomid"))
            "ROOM_CHANGE" -> data?.let {
                RoomChangeEvent(it.text("title"), it.text("area_name"), it.text("parent_area_name"))
            }

            "WARNING", "CUT_OFF", "CUT_OFF_V2" -> LiveNoticeEvent(
                message = message.text("msg").ifBlank { data?.text("msg").orEmpty() },
                cutOff = cmd != "WARNING",
            )

            "LOG_IN_NOTICE" -> data?.text("notice_msg")?.takeIf { it.isNotBlank() }?.let { LiveNoticeEvent(it) }
            "ROOM_BLOCK_MSG" -> RoomBlockEvent(
                uid = message.long("uid").takeIf { it > 0L } ?: data?.long("uid") ?: 0L,
                uname = message.text("uname").ifBlank { data?.text("uname").orEmpty() },
            )

            "GUARD_BUY" -> data?.let {
                GuardBuyEvent(it.long("uid"), it.text("username"), it.int("guard_level"), it.int("num"))
            }

            "RECALL_DANMU_MSG" -> data?.let {
                val id = it.text("target_id").ifBlank { it.text("id_str") }
                if (id.isBlank()) null else RecallDanmakuEvent(id)
            }

            else -> null
        }
    }

    // ---------- 弹幕 ----------

    private fun parseDanmaku(info: JsonArray): DanmakuEvent? {
        val sender = info.getOrNull(2).asArray() ?: return null
        val head = info.getOrNull(0).asArray()
        val more = head?.getOrNull(15).asObject()
        val extra = more?.text("extra")
            ?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() }
            .asObject()
        val base = more?.child("user")?.child("base")
        val content = info.getOrNull(1).asText()
        val dmType = head?.getOrNull(12).asInt()
        val check = info.getOrNull(9).asObject()
        val medal = parseMedal(info.getOrNull(3).asArray())
        return DanmakuEvent(
            content = content,
            mid = sender.getOrNull(0).asLong(),
            username = sender.getOrNull(1).asText().ifBlank { base?.text("name").orEmpty() },
            medalName = medal?.name,
            medalLevel = medal?.level,
            userLevel = info.getOrNull(4).asArray()?.getOrNull(0).asInt(),
            id = extra?.text("id_str").orEmpty(),
            color = head?.getOrNull(3).asInt().takeIf { it > 0 } ?: 0xFFFFFF,
            face = imageUrl(base?.text("face").orEmpty()),
            medal = medal,
            isAdmin = sender.getOrNull(2).asFlag(),
            sticker = if (dmType == DM_TYPE_STICKER) parseEmote(content, head?.getOrNull(13).asObject()) else null,
            emotes = extra?.child("emots").orEmpty().mapNotNull { (key, value) ->
                parseEmote(key, value.asObject())?.let { key to it }
            }.toMap(),
            replyMid = extra?.long("reply_mid") ?: 0L,
            replyName = extra?.text("reply_uname").orEmpty(),
            sentByMe = extra?.flag("send_from_me") ?: false,
            timestamp = check?.long("ts") ?: 0L,
            sign = check?.text("ct").orEmpty(),
            dmType = dmType,
        )
    }

    /** 粉丝牌数组：[等级, 名称, 主播, 房间号, …, 大航海等级, …] */
    private fun parseMedal(medal: JsonArray?): LiveMedal? {
        val name = medal?.getOrNull(1).asText()
        if (name.isBlank()) return null
        return LiveMedal(name, medal?.getOrNull(0).asInt(), medal?.getOrNull(10).asInt())
    }

    private fun parseEmote(text: String, emote: JsonObject?): LiveEmote? {
        val url = imageUrl(emote?.text("url").orEmpty())
        if (emote == null || url.isBlank()) return null
        return LiveEmote(text, url, emote.int("width"), emote.int("height"))
    }

    /** 醒目留言，长连接推送和列表接口的结构一样。 */
    fun parseSuperChat(data: JsonObject): LiveSuperChat? {
        val id = data.long("id")
        if (id <= 0L) return null
        val user = data.child("user_info")
        val base = data.child("uinfo")?.child("base")
        val medal = data.child("medal_info")
        val start = data.long("start_time")
        return LiveSuperChat(
            id = id,
            uid = data.long("uid"),
            name = user?.text("uname").orEmpty().ifBlank { base?.text("name").orEmpty() },
            face = imageUrl(user?.text("face").orEmpty().ifBlank { base?.text("face").orEmpty() }),
            price = data.int("price"),
            message = data.text("message"),
            startTime = start,
            endTime = data.long("end_time").takeIf { it > 0L } ?: (start + data.long("time")),
            token = data.text("token"),
            medal = medal?.text("medal_name")?.takeIf { it.isNotBlank() }?.let {
                LiveMedal(it, medal.int("medal_level"), user?.int("guard_level") ?: 0)
            },
        )
    }

    // ---------- 进场、关注、分享 ----------

    private fun parseInteractJson(data: JsonObject): InteractWordEvent? {
        val type = InteractType.fromCode(data.int("msg_type")) ?: return null
        val medal = data.child("fans_medal")
        return InteractWordEvent(
            uid = data.long("uid"),
            uname = data.text("uname"),
            interactType = type,
            medal = medal?.text("medal_name")?.takeIf { it.isNotBlank() }?.let {
                LiveMedal(it, medal.int("medal_level"), medal.int("guard_level"))
            },
        )
    }

    /** 新版进场消息只给一段 protobuf，用到的字段很少，直接按编号读。 */
    @OptIn(ExperimentalEncodingApi::class)
    private fun parseInteractProto(encoded: String): InteractWordEvent? {
        if (encoded.isBlank()) return null
        val bytes = runCatching { Base64.decode(encoded) }.getOrNull() ?: return null
        var uid = 0L
        var name = ""
        var type = 0
        var medal: LiveMedal? = null
        ProtoFields(bytes).forEach { field ->
            when (field.number) {
                1 -> uid = field.number64
                2 -> name = field.string
                5 -> type = field.number64.toInt()
                9 -> medal = parseMedalProto(field.bytes)
            }
        }
        return InteractWordEvent(uid, name, InteractType.fromCode(type) ?: return null, medal)
    }

    private fun parseMedalProto(bytes: ByteArray): LiveMedal? {
        var level = 0
        var name = ""
        var guard = 0
        ProtoFields(bytes).forEach { field ->
            when (field.number) {
                2 -> level = field.number64.toInt()
                3 -> name = field.string
                9 -> guard = field.number64.toInt()
            }
        }
        return if (name.isBlank()) null else LiveMedal(name, level, guard.coerceIn(0, 3))
    }

    private class ProtoField(val number: Int, val number64: Long, val bytes: ByteArray) {
        val string: String get() = bytes.toString(Charsets.UTF_8)
    }

    /** 最小的 protobuf 读取器：只认变长整数、定长整数和字节段，遇到坏数据就停。 */
    private class ProtoFields(private val source: ByteArray) {
        private var position = 0

        fun forEach(action: (ProtoField) -> Unit) {
            while (position < source.size) {
                val tag = readVarint() ?: return
                val number = (tag ushr 3).toInt()
                val field = when ((tag and 7L).toInt()) {
                    0 -> ProtoField(number, readVarint() ?: return, EMPTY)
                    1 -> ProtoField(number, 0L, readBytes(8) ?: return)
                    2 -> ProtoField(number, 0L, readBytes(readVarint() ?: return) ?: return)
                    5 -> ProtoField(number, 0L, readBytes(4) ?: return)
                    else -> return
                }
                action(field)
            }
        }

        private fun readVarint(): Long? {
            var result = 0L
            var shift = 0
            while (position < source.size && shift < 64) {
                val byte = source[position++].toInt()
                result = result or ((byte and 0x7F).toLong() shl shift)
                if (byte and 0x80 == 0) return result
                shift += 7
            }
            return null
        }

        private fun readBytes(length: Long): ByteArray? {
            if (length < 0L || length > source.size - position) return null
            val end = position + length.toInt()
            return source.copyOfRange(position, end).also { position = end }
        }

        private companion object {
            val EMPTY = ByteArray(0)
        }
    }
}
