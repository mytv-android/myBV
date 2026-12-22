package com.github.mytv.bv.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.github.mytv.bv.player.danmaku.model.Danmaku
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 弹幕点赞数：看到哪几条查哪几条，查过的不再查。换集后重新来。 */
@Stable
internal class DanmakuLikes(private val actions: PlayerExtraActions) {
    private val known = mutableStateMapOf<Long, DanmakuLikeInfo>()
    private val requested = HashSet<Long>()
    private val toggling = HashSet<Long>()

    operator fun get(danmaku: Danmaku): DanmakuLikeInfo? = known[danmaku.dmid]

    suspend fun load(danmakus: List<Danmaku>) {
        if (!actions.danmakuInteractive) return
        val ids = danmakus.map { it.dmid }.filter { it > 0 && it !in requested }.distinct().take(MaxBatch)
        if (ids.isEmpty()) return
        requested += ids
        val result = actions.loadDanmakuLikes(ids)
        // 没查到就下次再看到时重试
        if (result.isEmpty()) requested -= ids.toSet() else known.putAll(result)
    }

    suspend fun toggle(danmaku: Danmaku) {
        // 数量没查到时只记住「赞过」，不猜一个数出来
        val before = known[danmaku.dmid]
        val like = before?.liked != true
        if (!toggling.add(danmaku.dmid)) return
        try {
            if (actions.likeDanmaku(danmaku, like)) {
                val count = before?.let { (it.count + if (like) 1 else -1).coerceAtLeast(0) } ?: 0
                known[danmaku.dmid] = DanmakuLikeInfo(count, like)
            }
        } finally {
            toggling -= danmaku.dmid
        }
    }

    private companion object {
        const val MaxBatch = 50
    }
}

@Composable
internal fun rememberDanmakuLikes(actions: PlayerExtraActions, cid: Long): DanmakuLikes =
    remember(actions, cid) { DanmakuLikes(actions) }

/** 弹幕列表的内容：去掉被屏蔽的，再按关键字找。大列表放到后台算。 */
@Composable
internal fun rememberDanmakuList(menuState: PlayerMenuState, query: String): List<Danmaku> {
    val config = menuState.config
    val source = config.danmakuList
    val filter = config.danmakuFilter
    return produceState(emptyList<Danmaku>(), source, filter, query) {
        val key = query.trim()
        value = withContext(Dispatchers.Default) {
            source.filter {
                it.text.isNotBlank() && it.type != Danmaku.MODE_ADVANCED && !filter.blocks(it) &&
                    (key.isEmpty() || it.text.contains(key, ignoreCase = true))
            }
        }
    }.value
}

/** 第一条不早于 [positionMs] 的弹幕 */
internal fun List<Danmaku>.indexAt(positionMs: Long): Int {
    val index = binarySearch { if (it.positionMs < positionMs) -1 else 1 }
    return (-index - 1).coerceIn(0, (size - 1).coerceAtLeast(0))
}
