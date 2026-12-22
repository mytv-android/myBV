package com.github.mytv.bv.viewmodel.message

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.aaa1115910.biliapi.entity.message.ChatContent
import dev.aaa1115910.biliapi.entity.message.ChatMessage
import dev.aaa1115910.biliapi.entity.message.ChatMessagePage
import dev.aaa1115910.biliapi.entity.message.ChatPeer
import dev.aaa1115910.biliapi.entity.message.ChatSession
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.repositories.MessageRepository
import com.github.mytv.bv.util.fWarn
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 和一个人（或粉丝团）的聊天记录。发送由界面的 WriteGate 提交，成功后调用 [onSent]。 */
@KoinViewModel
class ChatViewModel(
    private val repository: MessageRepository,
    private val session: BiliSessionApi,
) : ViewModel() {
    private val logger = KotlinLogging.logger { }

    var talkerId by mutableLongStateOf(0L)
        private set
    var type by mutableIntStateOf(ChatSession.TYPE_USER)
        private set
    var peer by mutableStateOf<ChatPeer?>(null)
        private set

    /** 从旧到新 */
    val messages = mutableStateListOf<ChatMessage>()

    /** 表情文字 → 图片 */
    var emotes by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var loadingOlder by mutableStateOf(false)
        private set
    var olderFailed by mutableStateOf(false)
        private set
    var hasOlder by mutableStateOf(false)
        private set

    /** 用哪个账号打开的，换了账号要重新拉 */
    private var owner = 0L
    private var minSeq = 0L
    private var readSeq = 0L
    private var job: Job? = null

    val myMid: Long get() = session.mid

    fun open(talkerId: Long, type: Int) {
        val same = this.talkerId == talkerId && this.type == type && owner == session.mid
        if (same && (loading || messages.isNotEmpty())) return
        owner = session.mid
        this.talkerId = talkerId
        this.type = type
        job?.cancel()
        messages.clear()
        emotes = emptyMap()
        peer = null
        loadingOlder = false
        olderFailed = false
        hasOlder = false
        minSeq = 0L
        readSeq = 0L
        load()
        if (type == ChatSession.TYPE_USER) loadPeer()
    }

    fun load() {
        loading = true
        error = null
        job = viewModelScope.launch {
            try {
                val page = fetch(before = null)
                messages.clear()
                messages.addAll(page.messages)
                emotes = page.emotes
                minSeq = page.minSeq
                hasOlder = page.hasMore && page.minSeq > 0L
                loading = false
                markRead(page.maxSeq)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load chat with $talkerId failed: ${e.localizedMessage}" }
                error = e
                loading = false
            }
        }
    }

    fun loadOlder() {
        if (loading || loadingOlder || !hasOlder) return
        loadingOlder = true
        olderFailed = false
        val before = minSeq
        job = viewModelScope.launch {
            try {
                val page = fetch(before)
                val known = messages.mapTo(HashSet()) { it.key }
                messages.addAll(0, page.messages.filter { it.key !in known })
                emotes = emotes + page.emotes
                hasOlder = page.hasMore && page.minSeq in 1 until before
                if (page.minSeq > 0L) minSeq = page.minSeq
                loadingOlder = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load older messages with $talkerId failed: ${e.localizedMessage}" }
                olderFailed = true
                loadingOlder = false
            }
        }
    }

    /** 拉最新一页合进来：定时检查新消息、发送和撤回之后用。失败不提示，下次再试。 */
    suspend fun sync() {
        if (loading || error != null || talkerId == 0L) return
        val target = talkerId
        val page = try {
            fetch(before = null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.fWarn { "Sync chat with $target failed: ${e.localizedMessage}" }
            return
        }
        if (talkerId != target || page.messages.isEmpty()) return
        val fresh = page.messages.associateBy { it.key }
        val older = messages.filter { it.key !in fresh && it.seq in 1 until page.minSeq }
        // 刚发出去、服务器列表里还没有的
        val pending = messages.filter { it.key !in fresh && it.seq == LOCAL_SEQ }
        val merged = older + page.messages + pending
        if (merged != messages.toList()) {
            messages.clear()
            messages.addAll(merged)
        }
        emotes = emotes + page.emotes
        if (minSeq == 0L) minSeq = page.minSeq
        markRead(page.maxSeq)
    }

    /** 发送成功：先显示出来，再和服务器对一次 */
    fun onSent(talkerId: Long, key: Long, content: ChatContent) {
        if (this.talkerId != talkerId) return
        // 没给编号就不自己拼，等下面和服务器对完就有了
        if (key != 0L && messages.none { it.key == key }) {
            messages += ChatMessage(
                seq = LOCAL_SEQ,
                key = key,
                senderMid = session.mid,
                time = System.currentTimeMillis() / 1000,
                content = content,
            )
        }
        viewModelScope.launch { sync() }
    }

    fun onRecalled(key: Long) {
        val index = messages.indexOfFirst { it.key == key }
        if (index >= 0) messages[index] = messages[index].copy(recalled = true)
    }

    private suspend fun fetch(before: Long?): ChatMessagePage {
        val (id, kind) = talkerId to type
        return withContext(Dispatchers.IO) { repository.getMessages(id, kind, before) }
    }

    private fun loadPeer() {
        val mid = talkerId
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.getPeer(mid) } }
                .onSuccess { if (talkerId == mid) peer = it }
                .onFailure {
                    if (it is CancellationException) throw it
                    logger.fWarn { "Load chat peer $mid failed: ${it.localizedMessage}" }
                }
        }
    }

    /** 看到了就算已读，失败不打扰用户 */
    private suspend fun markRead(maxSeq: Long) {
        if (maxSeq <= readSeq) return
        val (id, kind) = talkerId to type
        runCatching {
            withContext(Dispatchers.IO) { repository.markSessionRead(session.writeAccount(), id, kind, maxSeq) }
        }.onSuccess {
            if (talkerId == id) readSeq = maxSeq
        }.onFailure {
            if (it is CancellationException) throw it
            logger.fWarn { "Mark chat with $id read failed: ${it.localizedMessage}" }
        }
    }

    private companion object {
        /** 自己刚发、还不知道服务器序号的消息 */
        const val LOCAL_SEQ = 0L
    }
}
