package com.github.mytv.bv.viewmodel.following

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.viewmodel.user.PagedList
import com.github.mytv.bv.viewmodel.user.PagedSlice
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.FollowingRepository
import dev.aaa1115910.biliapi.repositories.RelationRepository
import dev.aaa1115910.biliapi.repositories.RelationUser
import org.koin.android.annotation.KoinViewModel

enum class PeopleTab { Blocked, Fans }

/** 黑名单和粉丝：移出黑名单、移除粉丝。 */
@KoinViewModel
class BlacklistViewModel(
    private val relations: RelationRepository,
    private val followings: FollowingRepository,
) : ViewModel() {
    var loggedIn by mutableStateOf(relations.isLoggedIn)
        private set
    var tab by mutableStateOf(PeopleTab.Blocked)
        private set

    private val blocked = PagedList<RelationUser, Int>(viewModelScope, { it.mid }) { from ->
        val page = from ?: 1
        val result = relations.getBlacklist(page)
        PagedSlice(result.users, if (result.hasMore) page + 1 else null)
    }
    private val fans = PagedList<RelationUser, Int>(viewModelScope, { it.mid }) { from ->
        val page = from ?: 1
        val result = followings.getFans(page)
        PagedSlice(result.users, if (result.hasMore) page + 1 else null)
    }

    val list: PagedList<RelationUser, Int> get() = if (tab == PeopleTab.Blocked) blocked else fans

    private var owner = 0L

    fun resume() {
        loggedIn = relations.isLoggedIn
        val mid = if (loggedIn) relations.selfMid else 0L
        if (mid != owner) {
            owner = mid
            blocked.clear()
            fans.clear()
        }
        if (mid == 0L) return
        // 在别的页面可能刚拉黑了谁
        if (list.loaded) list.refreshHead() else list.ensure()
    }

    fun select(tab: PeopleTab) {
        if (this.tab == tab) return
        this.tab = tab
        list.ensure()
    }

    /** 移出黑名单，或者移除粉丝。在 WriteGate.run 里调用，成功后再调 [onRemoved]。 */
    suspend fun remove(account: WriteAccount, tab: PeopleTab, mid: Long) = when (tab) {
        PeopleTab.Blocked -> relations.setBlocked(account, mid, false)
        PeopleTab.Fans -> relations.removeFan(account, mid)
    }

    fun onRemoved(tab: PeopleTab, mid: Long) {
        (if (tab == PeopleTab.Blocked) blocked else fans).remove(listOf(mid))
    }
}
