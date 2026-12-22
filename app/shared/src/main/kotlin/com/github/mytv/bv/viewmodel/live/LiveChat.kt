package com.github.mytv.bv.viewmodel.live

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.aaa1115910.biliapi.entity.live.LiveMedal
import dev.aaa1115910.biliapi.entity.live.LiveRankUser
import dev.aaa1115910.biliapi.entity.live.LiveShield
import dev.aaa1115910.biliapi.http.entity.live.DanmakuEvent
import dev.aaa1115910.biliapi.http.entity.live.InteractType

/** 聊天列表里的一行。[id] 按到达顺序递增，也用来算“几条新消息”。 */
@Immutable
sealed interface LiveChatItem {
    val id: Long

    data class Message(
        override val id: Long,
        val danmaku: DanmakuEvent,
        val isAnchor: Boolean,
        val isMine: Boolean,
    ) : LiveChatItem

    /** 关注、分享。进场太频繁，单独显示在 [LivePlayerViewModel.entryHint] */
    data class Interaction(
        override val id: Long,
        val name: String,
        val type: InteractType,
    ) : LiveChatItem

    data class Guard(
        override val id: Long,
        val name: String,
        val level: Int,
        val count: Int,
    ) : LiveChatItem

    data class Notice(override val id: Long, val kind: LiveNoticeKind, val text: String = "") : LiveChatItem
}

enum class LiveNoticeKind {
    /** 开播 */
    Started,

    /** 下播 */
    Ended,

    /** 直播被管理员切断 */
    CutOff,

    /** 标题改了 */
    TitleChanged,

    /** 有人被禁言 */
    Blocked,

    /** 服务端发来的说明，原样显示 */
    Plain,
}

/** 刚进直播间的人 */
@Immutable
data class LiveEntryHint(val name: String, val medal: LiveMedal?)

/** 贡献榜其中一个页签。 */
@Stable
class LiveRankState {
    var users by mutableStateOf<List<LiveRankUser>>(emptyList())
        internal set
    var mine by mutableStateOf<LiveRankUser?>(null)
        internal set
    var countText by mutableStateOf("")
        internal set
    var loading by mutableStateOf(false)
        internal set
    var loaded by mutableStateOf(false)
        internal set
    var hasMore by mutableStateOf(false)
        internal set
    var error by mutableStateOf<Throwable?>(null)
        internal set
    internal var page = 0
}

/** 按账号里的屏蔽规则过滤弹幕。 */
internal class LiveShieldFilter(shield: LiveShield? = null) {
    private val users = shield?.users.orEmpty().mapTo(HashSet()) { it.uid }
    private val keywords = shield?.keywords.orEmpty().filter { it.isNotBlank() }

    fun blocks(danmaku: DanmakuEvent): Boolean =
        (danmaku.mid > 0L && danmaku.mid in users) ||
            keywords.any { danmaku.content.contains(it, ignoreCase = true) }
}
