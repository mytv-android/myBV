package com.github.mytv.bv.viewmodel.message

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.aaa1115910.biliapi.entity.message.Notice
import dev.aaa1115910.biliapi.entity.message.NoticeCursor
import dev.aaa1115910.biliapi.entity.message.NoticeType
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.MessageRepository
import com.github.mytv.bv.util.fWarn
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 一类通知的列表：回复我的、提到我的、收到的赞、系统通知。 */
@KoinViewModel
class NoticeViewModel(private val repository: MessageRepository) : ViewModel() {
    private val logger = KotlinLogging.logger { }

    var type by mutableStateOf<NoticeType?>(null)
        private set
    val items = mutableStateListOf<Notice>()
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var hasMore by mutableStateOf(true)
        private set

    private var next: NoticeCursor? = null
    private var job: Job? = null

    /** 换一类、又来了新通知时重新加载，其余情况保留已经翻出来的内容。 */
    fun open(type: NoticeType) {
        val hasNew = repository.unread.value.of(type) > 0
        if (this.type == type && (loading || (items.isNotEmpty() && !hasNew))) return
        this.type = type
        refresh()
    }

    fun refresh() {
        items.clear()
        next = null
        hasMore = true
        load()
    }

    fun loadMore() {
        if (!loading && hasMore && error == null) load()
    }

    fun retry() = load()

    suspend fun requestDelete(account: WriteAccount, notice: Notice) = repository.deleteNotice(account, notice)

    suspend fun requestMute(account: WriteAccount, notice: Notice, muted: Boolean) =
        repository.muteLikeNotice(account, notice.id, muted)

    fun remove(id: Long) {
        items.removeAll { it.id == id }
    }

    fun setMuted(id: Long, muted: Boolean) {
        val index = items.indexOfFirst { it.id == id }
        if (index >= 0) items[index] = items[index].copy(muted = muted)
    }

    private fun load() {
        val type = type ?: return
        val cursor = next
        job?.cancel()
        loading = true
        error = null
        job = viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) { repository.getNotices(type, cursor) }
                val known = items.mapTo(HashSet()) { it.id }
                items += page.items.filter { known.add(it.id) }
                next = page.next
                hasMore = page.next != null
                loading = false
                if (cursor == null) markRead(type, page.items.firstOrNull())
            } catch (e: CancellationException) {
                // 被下一次加载顶掉的，状态归下一次管
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load notices of $type failed: ${e.localizedMessage}" }
                error = e
                loading = false
            }
        }
    }

    private suspend fun markRead(type: NoticeType, latest: Notice?) {
        repository.markNoticeRead(type)
        if (type != NoticeType.System || latest == null) return
        runCatching { withContext(Dispatchers.IO) { repository.markSystemRead(latest.time) } }.onFailure {
            if (it is CancellationException) throw it
            logger.fWarn { "Mark system notices read failed: ${it.localizedMessage}" }
        }
    }
}
