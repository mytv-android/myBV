package com.github.mytv.bv.viewmodel.message

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.aaa1115910.biliapi.entity.message.ChatSession
import dev.aaa1115910.biliapi.entity.message.MessageUnread
import dev.aaa1115910.biliapi.entity.message.NoticeType
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.MessageRepository
import com.github.mytv.bv.util.fWarn
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 私信会话列表和四类通知的未读数。 */
@KoinViewModel
class ChatListViewModel(
    private val repository: MessageRepository,
    private val session: BiliSessionApi,
) : ViewModel() {
    private val logger = KotlinLogging.logger { }

    val unread: StateFlow<MessageUnread> = repository.unread
    val sessions = mutableStateListOf<ChatSession>()
    /** 一开始就算加载中：界面第一帧还没来得及调 [refresh] */
    var loading by mutableStateOf(session.isLoggedIn)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var hasMore by mutableStateOf(false)
        private set
    var loggedIn by mutableStateOf(session.isLoggedIn)
        private set

    private var owner = 0L
    private var cursor: Long? = null
    private var job: Job? = null

    /** 进页面、回到前台时调用：第一次或换了账号显示整页加载，之后只在后台更新第一页。 */
    fun refresh(byUser: Boolean = false) {
        loggedIn = session.isLoggedIn
        val mid = if (loggedIn) session.mid else 0L
        if (owner != mid) {
            owner = mid
            sessions.clear()
            cursor = null
            hasMore = false
        }
        if (mid == 0L) {
            job?.cancel()
            loading = false
            refreshing = false
            return
        }
        refreshing = byUser
        load(first = true, reset = byUser)
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.refreshUnread() } }.onFailure {
                if (it is CancellationException) throw it
                logger.fWarn { "Refresh unread failed: ${it.localizedMessage}" }
            }
        }
    }

    /** 只更新登录状态，不拉列表：直接打开某个会话时用 */
    fun checkLogin() {
        loggedIn = session.isLoggedIn
    }

    fun loadMore() {
        if (!loading && hasMore && error == null) load(first = false)
    }

    fun retry() = load(first = sessions.isEmpty())

    /** @param reset 丢掉已经翻出来的后面几页，用户手动刷新时用 */
    private fun load(first: Boolean, reset: Boolean = false) {
        val mid = owner
        val before = if (first) null else cursor
        job?.cancel()
        loading = true
        error = null
        job = viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) { repository.getSessions(before) }
                // 途中换了账号，结果不要
                if (session.mid != mid) {
                    loading = false
                    refreshing = false
                    return@launch
                }
                val fresh = page.sessions.associateBy { it.key }
                val merged = if (reset) page.sessions else page.sessions + sessions.filter { it.key !in fresh }
                // 已经翻过后面几页时，刷新第一页不能把翻页位置拉回去
                if (!first || reset || sessions.isEmpty()) {
                    cursor = page.sessions.lastOrNull()?.sortTime
                    hasMore = page.hasMore && page.sessions.isNotEmpty()
                }
                replace(merged)
                loading = false
                refreshing = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load chat sessions failed: ${e.localizedMessage}" }
                error = e
                loading = false
                refreshing = false
            }
        }
    }

    // ---------- 写操作 ----------
    // 请求在界面的 WriteGate 里发，成功后再调用对应的本地更新

    suspend fun requestRead(account: WriteAccount, chat: ChatSession) =
        repository.markSessionRead(account, chat.talkerId, chat.type, chat.maxSeq.takeIf { it > 0L })

    suspend fun requestPin(account: WriteAccount, chat: ChatSession, pinned: Boolean) =
        repository.setSessionPinned(account, chat.talkerId, chat.type, pinned)

    suspend fun requestMute(account: WriteAccount, chat: ChatSession, muted: Boolean) =
        repository.setSessionMuted(account, chat.talkerId, chat.type, muted)

    suspend fun requestRemove(account: WriteAccount, chat: ChatSession) =
        repository.removeSession(account, chat.talkerId, chat.type)

    fun onRead(key: String) = update(key) {
        repository.reduceChatUnread(it.unread)
        it.copy(unread = 0)
    }

    fun onPinned(key: String, pinned: Boolean) = update(key) { it.copy(pinned = pinned) }

    fun onMuted(key: String, muted: Boolean) = update(key) { it.copy(muted = muted) }

    fun onRemoved(key: String) {
        val index = sessions.indexOfFirst { it.key == key }.takeIf { it >= 0 } ?: return
        repository.reduceChatUnread(sessions[index].unread)
        sessions.removeAt(index)
    }

    /** 四类通知和已加载的会话全部标为已读，一项失败不影响其他项。成功的会话由调用方逐个 [onRead]。 */
    suspend fun requestReadAll(account: WriteAccount): ReadAllResult {
        val counts = unread.value
        var failed = 0
        NoticeType.entries.filter { counts.of(it) > 0 }.forEach { type ->
            // 打开列表就算已读，系统通知还要上报看到哪一条
            runCatching {
                val latest = repository.getNotices(type).items.firstOrNull()
                if (type == NoticeType.System && latest != null) repository.markSystemRead(latest.time)
                repository.markNoticeRead(type)
            }.onFailure {
                if (it is CancellationException) throw it
                failed++
            }
        }
        val done = mutableListOf<String>()
        sessions.toList().filter { it.unread > 0 }.forEach { chat ->
            runCatching { requestRead(account, chat) }.onSuccess { done += chat.key }.onFailure {
                if (it is CancellationException) throw it
                failed++
            }
        }
        return ReadAllResult(done, failed)
    }

    class ReadAllResult(val readChats: List<String>, val failed: Int)

    private fun update(key: String, transform: (ChatSession) -> ChatSession) {
        val index = sessions.indexOfFirst { it.key == key }
        if (index < 0) return
        val before = sessions[index]
        val after = transform(before)
        if (after.pinned == before.pinned) sessions[index] = after
        else replace(sessions.map { if (it.key == key) after else it })
    }

    /** 置顶的在前，其余按时间 */
    private fun replace(list: List<ChatSession>) {
        val sorted = list.distinctBy { it.key }
            .sortedWith(compareByDescending<ChatSession> { it.pinned }.thenByDescending { it.sortTime })
        sessions.clear()
        sessions.addAll(sorted)
    }
}
