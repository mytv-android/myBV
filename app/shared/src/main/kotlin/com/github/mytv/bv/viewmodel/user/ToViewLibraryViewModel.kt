package com.github.mytv.bv.viewmodel.user

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.player.entity.VideoListUgcEpisode
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.repository.VideoInfoRepository
import dev.aaa1115910.biliapi.entity.user.ToViewEntry
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.ToViewLibraryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 稍后再看页：搜索、只看没看完的、正倒序、批量移出、清理、连播。 */
@KoinViewModel
class ToViewLibraryViewModel(
    private val repository: ToViewLibraryRepository,
    private val watchLater: WatchLaterAdder,
    private val session: BiliSessionApi,
    private val pureModeRepository: PureModeRepository,
    private val videoInfoRepository: VideoInfoRepository,
) : ViewModel() {
    val list = PagedList<ToViewEntry, Int>(viewModelScope, ToViewEntry::aid) { fetch(it ?: 1) }

    var unfinishedOnly by mutableStateOf(false)
        private set
    var oldestFirst by mutableStateOf(false)
        private set
    var keyword by mutableStateOf("")
        private set

    /** 服务器说一共有多少个，没读到时是 0 */
    var total by mutableIntStateOf(0)
        private set
    var loggedIn by mutableStateOf(session.isLoggedIn)
        private set

    private var owner = 0L

    fun refresh() {
        loggedIn = session.isLoggedIn
        val mid = if (loggedIn) session.mid else 0L
        if (mid != owner) {
            owner = mid
            total = 0
            list.clear()
        }
        if (mid == 0L) return
        // 正序时新加的在最后，刷新第一页会打乱顺序
        if (list.loaded && !oldestFirst) list.refreshHead() else list.ensure()
    }

    fun showUnfinishedOnly(value: Boolean) {
        if (unfinishedOnly == value) return
        unfinishedOnly = value
        list.reload()
    }

    fun showOldestFirst(value: Boolean) {
        if (oldestFirst == value) return
        oldestFirst = value
        list.reload()
    }

    fun search(word: String) {
        val next = word.trim()
        if (next == keyword) return
        keyword = next
        list.reload()
    }

    private suspend fun fetch(page: Int): PagedSlice<ToViewEntry, Int> {
        val data = repository.getPage(page, keyword, unfinishedOnly, oldestFirst)
        withContext(Dispatchers.Main) { total = data.total }
        return PagedSlice(
            // 纯净模式：只留已关注 UP 主的视频，番剧一并去掉
            items = data.items.filter { entry -> pureModeRepository.allowsVideo(entry.authorMid.takeUnless { entry.isPgc }) },
            next = if (data.hasMore) page + 1 else null,
        )
    }

    /** 从 [first] 开始把已经加载出来的连着播。返回要播的那一个，没有能播的返回 null */
    fun preparePlayAll(first: ToViewEntry? = null): ToViewEntry? {
        val playable = list.items.filter { !it.invalid && it.cid > 0L && !it.isPgc }
        val start = first ?: playable.firstOrNull() ?: return null
        videoInfoRepository.clearInteractivePlaybackContext()
        videoInfoRepository.replaceVideoList(
            playable.mapIndexed { index, entry ->
                VideoListUgcEpisode(aid = entry.aid, cid = entry.cid, title = entry.title, index = index)
            }
        )
        return start
    }

    // ---------- 写操作：由界面的 WriteGate 或撤销提示调用 ----------

    suspend fun remove(account: WriteAccount, aids: Collection<Long>) {
        try {
            repository.remove(aids, account) { done ->
                withContext(Dispatchers.Main) {
                    list.remove(done)
                    total = (total - done.size).coerceAtLeast(0)
                }
            }
        } finally {
            watchLater.notifyChanged()
        }
    }

    suspend fun cleanUp(account: WriteAccount, target: ToViewLibraryRepository.CleanUp) {
        repository.cleanUp(target, account)
        withContext(Dispatchers.Main) { list.reload(keepItems = target != ToViewLibraryRepository.CleanUp.All) }
        watchLater.notifyChanged()
    }
}
