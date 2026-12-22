package com.github.mytv.bv.viewmodel.dynamic

import androidx.compose.runtime.mutableStateMapOf
import dev.aaa1115910.biliapi.entity.user.DynamicAdditional
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** 自己的动态有了变化，列表据此更新。 */
sealed interface DynamicChange {
    /** 发了新的，或者转发了一条 */
    data object Published : DynamicChange

    data class Edited(val id: String) : DynamicChange
    data class Deleted(val id: String) : DynamicChange
}

/**
 * 在这台设备上刚做过的改动，先盖在服务器给的数据上面，各个页面看到的一致；
 * 重新读到这条动态时清掉。App 退出就没了。
 */
object DynamicMarks {
    /** [liked] 为 null = 不知道赞过没有 */
    data class Like(val liked: Boolean?, val count: Int)

    private val likes = mutableStateMapOf<String, Like>()
    private val reserves = mutableStateMapOf<Long, DynamicAdditional.Reserve>()
    private val pinned = mutableStateMapOf<String, Boolean>()
    private val onlySelf = mutableStateMapOf<String, Boolean>()

    /** 这次不想看的人，值是名字。重开 App 就恢复 */
    private val hiddenUps = mutableStateMapOf<Long, String>()

    /** 正在提交点赞的动态，重新读到时先不清 */
    private val sending = mutableStateMapOf<String, Unit>()

    private val _changes = MutableSharedFlow<DynamicChange>(extraBufferCapacity = 8)
    val changes = _changes.asSharedFlow()

    fun changed(change: DynamicChange) {
        _changes.tryEmit(change)
    }

    fun likeOf(item: DynamicItem): Like =
        item.id?.let { likes[it] } ?: Like(item.footer?.liked, item.footer?.like ?: 0)

    fun setLike(id: String, like: Like) {
        likes[id] = like
    }

    fun clearLike(id: String) {
        likes.remove(id)
    }

    fun isSending(id: String): Boolean = sending.containsKey(id)

    fun setSending(id: String, value: Boolean) {
        if (value) sending[id] = Unit else sending.remove(id)
    }

    fun reserveOf(reserve: DynamicAdditional.Reserve): DynamicAdditional.Reserve = reserves[reserve.id] ?: reserve

    fun setReserve(reserve: DynamicAdditional.Reserve) {
        reserves[reserve.id] = reserve
    }

    fun isPinned(item: DynamicItem): Boolean = item.id?.let { pinned[it] } ?: item.pinned

    /** 一个人只能置顶一条，置顶这条后别的就不是了 */
    fun setPinned(id: String, value: Boolean) {
        if (value) pinned.keys.toList().forEach { pinned[it] = false }
        pinned[id] = value
    }

    fun isOnlySelf(item: DynamicItem): Boolean =
        item.id?.let { onlySelf[it] } ?: (ONLY_SELF_BADGE in item.badge)

    fun setOnlySelf(id: String, value: Boolean) {
        onlySelf[id] = value
    }

    fun isHidden(item: DynamicItem): Boolean =
        hiddenUps.isNotEmpty() && listOfNotNull(item, item.orig).any { hiddenUps.containsKey(it.author.mid) }

    fun hideUp(mid: Long, name: String) {
        hiddenUps[mid] = name
    }

    fun showUp(mid: Long) {
        hiddenUps.remove(mid)
    }

    /** 重新读到了这些动态，以服务器的为准。 */
    fun refreshed(items: List<DynamicItem>) {
        items.forEach { item ->
            val id = item.id ?: return@forEach
            if (!sending.containsKey(id)) likes.remove(id)
            pinned.remove(id)
            onlySelf.remove(id)
            (item.additional as? DynamicAdditional.Reserve)?.let { reserves.remove(it.id) }
        }
    }

    private const val ONLY_SELF_BADGE = "仅自己"
}
