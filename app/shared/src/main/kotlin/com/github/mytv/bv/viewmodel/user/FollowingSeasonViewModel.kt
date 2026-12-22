package com.github.mytv.bv.viewmodel.user

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.repository.SeasonFollowChange
import com.github.mytv.bv.repository.SeasonFollowStore
import dev.aaa1115910.biliapi.entity.season.FollowedSeason
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonStatus
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonType
import dev.aaa1115910.biliapi.repositories.PgcFollowRepository
import dev.aaa1115910.biliapi.repositories.PgcFollowRepository.Companion.PAGE_SIZE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 我的追番：番剧和影视各分想看、在看、看过三档，默认在看。 */
@KoinViewModel
class FollowingSeasonViewModel(
    private val repository: PgcFollowRepository,
    private val store: SeasonFollowStore,
) : ViewModel() {
    companion object {
        /** 页面上的三档，按这个顺序排 */
        val Tiers = listOf(FollowingSeasonStatus.Watching, FollowingSeasonStatus.Want, FollowingSeasonStatus.Watched)
    }

    val list = PagedList<FollowedSeason, Int>(viewModelScope, FollowedSeason::seasonId) { fetch(it ?: 1) }

    var type by mutableStateOf(FollowingSeasonType.Bangumi)
        private set
    var status by mutableStateOf(FollowingSeasonStatus.Watching)
        private set
    var loggedIn by mutableStateOf(store.sync() != 0L)
        private set

    private val counts = mutableStateMapOf<FollowingSeasonStatus, Int>()
    private var owner = 0L
    private var countJob: Job? = null

    /** 上次读完之后又拿掉了几部。服务器那边后面的会往前补，下一页要从前面一点读起 */
    private var shifted = 0

    init {
        viewModelScope.launch { store.changes.collect { onChanged(it) } }
    }

    /** 这一档一共有几部，还没读到时为 null */
    fun countOf(status: FollowingSeasonStatus): Int? = counts[status]

    fun refresh() {
        val mid = store.sync()
        loggedIn = mid != 0L
        if (mid != owner) {
            owner = mid
            countJob?.cancel()
            counts.clear()
            shifted = 0
            list.clear()
        }
        if (mid == 0L) return
        if (list.loaded) list.refreshHead() else list.ensure()
        loadCounts()
    }

    fun show(type: FollowingSeasonType) {
        if (this.type == type) return
        this.type = type
        counts.clear()
        shifted = 0
        list.reload()
        loadCounts()
    }

    fun show(status: FollowingSeasonStatus) {
        if (this.status == status) return
        this.status = status
        shifted = 0
        list.reload()
    }

    private suspend fun fetch(page: Int): PagedSlice<FollowedSeason, Int> {
        val status = status
        val gone = if (page == 1) 0 else shifted
        val first = (page - (gone + PAGE_SIZE - 1) / PAGE_SIZE).coerceAtLeast(1)
        val parts = (first..page).map { repository.getFollowed(type, status, it) }
        val items = parts.flatMap { it.items }
        withContext(Dispatchers.Main) {
            // 只重读第一页时，后面还没翻到的照样往前补过
            if (page > 1) shifted = 0
            counts[status] = parts.last().total
            store.put(items)
        }
        return PagedSlice(items, next = if (parts.last().hasMore) page + 1 else null)
    }

    /** 另外两档只要总数 */
    private fun loadCounts() {
        countJob?.cancel()
        countJob = viewModelScope.launch {
            for (tier in Tiers) {
                if (tier == status) continue
                try {
                    counts[tier] = withContext(Dispatchers.IO) { repository.getFollowed(type, tier, 1) }.total
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // 总数只是参考，读不到就不写
                }
            }
        }
    }

    /** 换了档、取消了追番的从这一档里拿掉 */
    private fun onChanged(change: SeasonFollowChange) {
        val state = change.state
        val moved = list.items.filter { it.seasonId in change.seasonIds }
        when {
            state.followed && state.status == status -> list.refreshHead()
            moved.isNotEmpty() && (!state.followed || state.status != FollowingSeasonStatus.All) -> {
                list.remove(moved.map { it.seasonId })
                shifted += moved.size
                counts[status] = ((counts[status] ?: 0) - moved.size).coerceAtLeast(0)
                if (state.followed) counts[state.status]?.let { counts[state.status] = it + moved.size }
            }
        }
    }
}
