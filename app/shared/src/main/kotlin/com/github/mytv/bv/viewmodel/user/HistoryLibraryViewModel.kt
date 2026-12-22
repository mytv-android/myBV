package com.github.mytv.bv.viewmodel.user

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.player.entity.VideoListUgcEpisode
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.repository.VideoInfoRepository
import com.github.mytv.bv.util.HistoryPrefs
import com.github.mytv.bv.util.WidgetSignals
import com.github.mytv.bv.util.fWarn
import dev.aaa1115910.biliapi.entity.user.HistoryCursor
import dev.aaa1115910.biliapi.entity.user.HistoryDevice
import dev.aaa1115910.biliapi.entity.user.HistoryKind
import dev.aaa1115910.biliapi.entity.user.HistoryRecord
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.HistoryLibraryRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 历史页的分类。服务器没有单独的番剧分类，从视频里挑出来 */
enum class HistoryTab(internal val type: String) {
    All("all"), Video("archive"), Pgc("archive"), Live("live"), Article("article")
}

/** 只在这台设备上筛，不影响接口。[finished] 为空表示不管看没看完 */
data class HistoryNarrow(val finished: Boolean? = null, val device: HistoryDevice? = null) {
    val isActive: Boolean get() = finished != null || device != null
}

/** 历史页：分类、搜索、批量删除、清空、暂停记录。 */
@KoinViewModel
class HistoryLibraryViewModel(
    private val repository: HistoryLibraryRepository,
    private val watchLater: WatchLaterAdder,
    private val session: BiliSessionApi,
    private val pureModeRepository: PureModeRepository,
    private val videoInfoRepository: VideoInfoRepository,
) : ViewModel() {
    private val logger = KotlinLogging.logger { }

    /** 普通列表用 [cursor]，搜索用 [page] */
    private class Step(val cursor: HistoryCursor? = null, val page: Int = 1)

    val list = PagedList<HistoryRecord, Any>(viewModelScope, HistoryRecord::key) { fetch(it as Step?) }

    var tab by mutableStateOf(HistoryTab.All)
        private set
    var narrow by mutableStateOf(HistoryNarrow())
        private set

    /** 正在搜的词，空表示没在搜 */
    var keyword by mutableStateOf("")
        private set
    var loggedIn by mutableStateOf(session.isLoggedIn)
        private set

    /** 账号的观看记录是否暂停，还没读到时为空 */
    var paused by mutableStateOf<Boolean?>(null)
        private set

    val syncProgress: StateFlow<Boolean> =
        HistoryPrefs.syncProgressFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    private var owner = 0L

    /** 进页面、从别的页面回来时调用 */
    fun refresh() {
        loggedIn = session.isLoggedIn
        val mid = if (loggedIn) session.mid else 0L
        if (mid != owner) {
            owner = mid
            paused = null
            list.clear()
        }
        if (mid == 0L) return
        if (list.loaded && keyword.isBlank()) list.refreshHead() else list.ensure()
        loadPaused()
    }

    fun select(tab: HistoryTab) {
        if (this.tab == tab) return
        this.tab = tab
        list.reload()
    }

    fun narrow(value: HistoryNarrow) {
        if (narrow == value) return
        narrow = value
        list.reload()
    }

    fun search(word: String) {
        val next = word.trim()
        if (next == keyword) return
        keyword = next
        list.reload()
    }

    private suspend fun fetch(from: Step?): PagedSlice<HistoryRecord, Any> {
        val tab = tab
        val narrow = narrow
        val word = keyword
        return if (word.isBlank()) {
            val page = repository.getPage(tab.type, from?.cursor)
            PagedSlice(page.items.filter { accepts(it, tab, narrow) }, page.next?.let { Step(cursor = it) })
        } else {
            val number = from?.page ?: 1
            val page = repository.search(word, number)
            PagedSlice(
                page.items.filter { accepts(it, tab, narrow) },
                if (page.hasMore) Step(page = number + 1) else null,
            )
        }
    }

    private fun accepts(record: HistoryRecord, tab: HistoryTab, narrow: HistoryNarrow): Boolean {
        val inTab = when (tab) {
            HistoryTab.All -> true
            HistoryTab.Video -> record.kind == HistoryKind.Video
            HistoryTab.Pgc -> record.kind == HistoryKind.Pgc
            HistoryTab.Live -> record.kind == HistoryKind.Live
            HistoryTab.Article -> record.kind.isArticle
        }
        if (!inTab) return false
        if (narrow.device != null && record.device != narrow.device) return false
        if (narrow.finished != null && (!record.isPlayable || record.finished != narrow.finished)) return false
        // 纯净模式：只留已关注 UP 主的内容，番剧没有 UP 主，一并去掉
        val ownerMid = record.authorMid.takeIf { record.kind != HistoryKind.Pgc && record.kind != HistoryKind.Other }
        return pureModeRepository.allowsVideo(ownerMid)
    }

    /** 从历史直接进播放器前调用：播放列表只放这一个，免得播完接到上次留下的列表里 */
    fun preparePlay(record: HistoryRecord) {
        videoInfoRepository.clearInteractivePlaybackContext()
        videoInfoRepository.replaceVideoList(
            listOf(VideoListUgcEpisode(aid = record.oid, cid = record.cid, title = record.title, index = 0))
        )
    }

    // ---------- 写操作：由界面的 WriteGate 或撤销提示调用 ----------

    suspend fun delete(account: WriteAccount, keys: Collection<String>) {
        repository.delete(keys, account) { done -> withContext(Dispatchers.Main) { list.remove(done) } }
        WidgetSignals.notifyChanged()
    }

    suspend fun clear(account: WriteAccount) {
        repository.clear(account)
        WidgetSignals.notifyChanged()
        withContext(Dispatchers.Main) { list.reload() }
    }

    /** 改完后重新读一次，以服务器的为准 */
    suspend fun setPaused(account: WriteAccount, value: Boolean) {
        repository.setPaused(value, account)
        val now = runCatching { repository.isPaused() }.getOrDefault(value)
        withContext(Dispatchers.Main) { paused = now }
    }

    suspend fun addToView(account: WriteAccount, records: List<HistoryRecord>): BatchResult =
        watchLater.add(account, records.filter { it.isPlayable && it.oid > 0L }.map { it.oid })

    fun setSyncProgress(value: Boolean) {
        viewModelScope.launch { HistoryPrefs.setSyncProgress(value) }
    }

    fun loadPaused() {
        val mid = owner
        viewModelScope.launch {
            try {
                val value = withContext(Dispatchers.IO) { repository.isPaused() }
                if (owner == mid) paused = value
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load history switch failed: ${e.localizedMessage}" }
            }
        }
    }
}
