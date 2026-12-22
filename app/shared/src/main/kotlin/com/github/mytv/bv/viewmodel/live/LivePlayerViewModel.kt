package com.github.mytv.bv.viewmodel.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.puremode.FollowedUpRepository
import com.github.mytv.bv.puremode.PureModeBlockedException
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.Incognito
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fError
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.fWarn
import dev.aaa1115910.biliapi.entity.live.LiveEmotePack
import dev.aaa1115910.biliapi.entity.live.LiveRankType
import dev.aaa1115910.biliapi.entity.live.LiveReplyTarget
import dev.aaa1115910.biliapi.entity.live.LiveReportReason
import dev.aaa1115910.biliapi.entity.live.LiveRoomDetail
import dev.aaa1115910.biliapi.entity.live.LiveShield
import dev.aaa1115910.biliapi.entity.live.LiveShieldUser
import dev.aaa1115910.biliapi.entity.live.LiveSuperChat
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.http.entity.live.DanmakuEvent
import dev.aaa1115910.biliapi.http.entity.live.GuardBuyEvent
import dev.aaa1115910.biliapi.http.entity.live.InteractType
import dev.aaa1115910.biliapi.http.entity.live.InteractWordEvent
import dev.aaa1115910.biliapi.http.entity.live.LikeCountEvent
import dev.aaa1115910.biliapi.http.entity.live.LiveConnectionEvent
import dev.aaa1115910.biliapi.http.entity.live.LiveEvent
import dev.aaa1115910.biliapi.http.entity.live.LiveNoticeEvent
import dev.aaa1115910.biliapi.http.entity.live.LiveStartEvent
import dev.aaa1115910.biliapi.http.entity.live.OnlineRankCountEvent
import dev.aaa1115910.biliapi.http.entity.live.PreparingEvent
import dev.aaa1115910.biliapi.http.entity.live.RecallDanmakuEvent
import dev.aaa1115910.biliapi.http.entity.live.RoomBlockEvent
import dev.aaa1115910.biliapi.http.entity.live.RoomChangeEvent
import dev.aaa1115910.biliapi.http.entity.live.RoomInfoData
import dev.aaa1115910.biliapi.http.entity.live.RoomRealTimeMessageUpdateEvent
import dev.aaa1115910.biliapi.http.entity.live.SuperChatDeleteEvent
import dev.aaa1115910.biliapi.http.entity.live.SuperChatEvent
import dev.aaa1115910.biliapi.http.entity.live.WatchedChangeEvent
import dev.aaa1115910.biliapi.repositories.LivePlayInfo
import dev.aaa1115910.biliapi.repositories.LiveRepository
import dev.aaa1115910.biliapi.repositories.LiveRoomRepository
import dev.aaa1115910.biliapi.repositories.VideoActionRepository
import dev.aaa1115910.biliapi.websocket.LiveDataWebSocket
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/**
 * 直播间：房间资料、播放地址、聊天、醒目留言、贡献榜和屏蔽规则。
 *
 * [load] 换房间；长连接推来的事件在 [onEvent] 里分发：弹幕同时进 [danmaku]（画面上飘的）和
 * [chat]（聊天列表，每 [CHAT_FLUSH_MS] 合并一次，避免热门房间一秒重组几十次）。
 * 所有状态都在主线程改。
 */
@KoinViewModel
class LivePlayerViewModel(
    private val liveRepository: LiveRepository,
    private val roomRepository: LiveRoomRepository,
    private val videoActionRepository: VideoActionRepository,
    private val followedUpRepository: FollowedUpRepository,
    private val pureModeRepository: PureModeRepository,
    private val session: BiliSessionApi,
) : ViewModel() {
    companion object {
        private val logger = KotlinLogging.logger { }
        private const val CHAT_FLUSH_MS = 200L

        /** 聊天列表留多少条；往上翻着看的时候多留一些 */
        private const val CHAT_LIMIT = 300
        private const val CHAT_LIMIT_BROWSING = 1_000
        private const val SUPER_CHAT_LIMIT = 200
        private const val ENTRY_HINT_MS = 3_000L
        private const val ENTRY_THROTTLE_MS = 500L

        /** 连着点赞时多久上报一次 */
        private const val LIKE_MERGE_MS = 800L

        /** 发出去的弹幕这么久还没从服务器推回来，就当被拦下了 */
        private const val ECHO_TIMEOUT_MS = 8_000L
    }

    /** 发出去、还没从服务器推回来的弹幕 */
    private class PendingEcho(val text: String) {
        var timeout: Job? = null
    }

    // ---------- 播放 ----------

    var roomInfo by mutableStateOf<RoomInfoData?>(null)
        private set
    var playInfo by mutableStateOf<LivePlayInfo?>(null)
        private set

    /** 每拿到一次新地址加一。地址相同也要重新起播，所以界面以它为准。 */
    var streamVersion by mutableIntStateOf(0)
        private set

    /** 当前选中的线路下标（playInfo.lines 中的位置）。 */
    var currentLineIndex by mutableIntStateOf(0)
        private set

    /** 当前画质 qn（加载结果里的实际画质）。 */
    var currentQn by mutableIntStateOf(0)
        private set

    var audioOnly by mutableStateOf(false)
        private set

    /** 加载 / 切换线路画质中（重入保护）。 */
    var loading by mutableStateOf(false)
        private set

    /** 主播正在播 */
    var living by mutableStateOf(false)
        private set

    /** 正在直播且有可用线路。 */
    val playing: Boolean get() = living && playInfo?.lines?.isNotEmpty() == true

    /** 加载失败的原因；null 表示没有出错。 */
    var error by mutableStateOf<Throwable?>(null)
        private set

    // ---------- 房间资料 ----------

    var detail by mutableStateOf<LiveRoomDetail?>(null)
        private set
    var title by mutableStateOf("")
        private set
    var areaName by mutableStateOf("")
        private set
    var watchedText by mutableStateOf("")
        private set

    /** 正在看的人数 */
    var onlineText by mutableStateOf("")
        private set
    var likeCount by mutableLongStateOf(0L)
        private set

    /** 有没有关注主播；没登录或没查到时为 null */
    var following by mutableStateOf<Boolean?>(null)
        private set

    val anchorId: Long get() = roomInfo?.uid ?: 0L
    val anchorName: String get() = detail?.uname.orEmpty().ifBlank { roomInfo?.uname.orEmpty() }
    val anchorFace: String get() = detail?.face.orEmpty().ifBlank { roomInfo?.face.orEmpty() }

    /** 长号，接口都用它；还没加载完时是进来时的房间号 */
    val realRoomId: Int get() = roomInfo?.roomId?.takeIf { it > 0 } ?: roomId

    // ---------- 聊天 ----------

    /** 从旧到新 */
    var chat by mutableStateOf<List<LiveChatItem>>(emptyList())
        private set
    var entryHint by mutableStateOf<LiveEntryHint?>(null)
        private set
    var chatConnected by mutableStateOf(false)
        private set

    /** 进房后收到的醒目留言，从新到旧；过没过期由界面判断 */
    var superChats by mutableStateOf<List<LiveSuperChat>>(emptyList())
        private set

    /** 用户正在往上翻聊天 */
    var browsingChat = false

    private val _danmaku = MutableSharedFlow<DanmakuEvent>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** 画面上飘的弹幕 */
    val danmaku: SharedFlow<DanmakuEvent> = _danmaku.asSharedFlow()

    private val _tips = MutableSharedFlow<String>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** 要让用户看到的一次性提示 */
    val tips: SharedFlow<String> = _tips.asSharedFlow()

    private val _swallowed = MutableSharedFlow<String>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** 接口说发成功了，但一直没有出现在聊天里的弹幕原文 */
    val swallowed: SharedFlow<String> = _swallowed.asSharedFlow()

    // ---------- 贡献榜、屏蔽、表情 ----------

    val ranks: Map<LiveRankType, LiveRankState> = LiveRankType.entries.associateWith { LiveRankState() }

    /** 账号里的屏蔽规则；没登录或还没读到时为 null */
    var shield by mutableStateOf<LiveShield?>(null)
        private set
    var shieldError by mutableStateOf<Throwable?>(null)
        private set
    var emotes by mutableStateOf<List<LiveEmotePack>?>(null)
        private set
    var emotesError by mutableStateOf<Throwable?>(null)
        private set

    private var roomId = 0
    private var loadedMid = 0L
    private var generation = 0
    private var loadJob: Job? = null
    private var roomJob: Job? = null
    private var nextChatId = 1L
    private val pendingChat = ArrayList<LiveChatItem>()
    private var flushJob: Job? = null
    private var entryJob: Job? = null
    private var lastEntryAt = 0L
    private var shieldFilter = LiveShieldFilter()
    private val waitingEcho = ArrayList<PendingEcho>()
    private var pendingLikes = 0
    private var likeJob: Job? = null

    /**
     * 加载直播间。同一直播间已加载成功或正在加载时跳过（重进 / 重组合安全），失败后可重试。
     * 中途登录或换了账号时重新加载，否则关注、屏蔽和聊天用的还是原来的身份。
     */
    fun load(roomId: Int) {
        val mid = if (session.isLoggedIn) session.mid else 0L
        val same = this.roomId == roomId && loadedMid == mid
        if (same && (loading || (roomInfo != null && error == null))) return
        this.roomId = roomId
        if (loadedMid != mid) {
            // 屏蔽规则跟着账号走
            shield = null
            shieldFilter = LiveShieldFilter()
            loadedMid = mid
        }
        loadJob?.cancel()
        roomJob?.cancel()
        reset()
        loading = true
        val current = ++generation
        loadJob = viewModelScope.launch {
            try {
                logger.fInfo { "Load live room [roomId=$roomId]" }
                val info = withContext(Dispatchers.IO) { liveRepository.getRoomInfo(roomId) }
                // 纯净模式兜底：只放行已关注主播的直播间（深链直达也一样）
                pureModeRepository.requireLiveAllowed(info.uid)
                val play = withContext(Dispatchers.IO) { liveRepository.getRoomPlayInfo(roomId) }
                roomInfo = info
                title = info.title
                areaName = info.areaName.ifBlank { info.areaV2Name }
                watchedText = info.watchedShow?.run { textLarge.ifBlank { textSmall } }.orEmpty()
                living = info.liveStatus == 1
                playInfo = play
                currentQn = play.currentQn
                streamVersion++
                roomJob = viewModelScope.launch { openRoom(info) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: PureModeBlockedException) {
                logger.fInfo { "Pure mode blocked live room $roomId" }
                error = e
            } catch (e: Exception) {
                logger.fError { "Load live room failed: ${e.stackTraceToString()}" }
                error = e
            } finally {
                if (current == generation) loading = false
            }
        }
    }

    private fun reset() {
        flushLikes()
        waitingEcho.forEach { it.timeout?.cancel() }
        waitingEcho.clear()
        roomInfo = null
        playInfo = null
        currentLineIndex = 0
        currentQn = 0
        audioOnly = false
        living = false
        error = null
        detail = null
        title = ""
        areaName = ""
        watchedText = ""
        onlineText = ""
        likeCount = 0L
        following = null
        chat = emptyList()
        pendingChat.clear()
        flushJob?.cancel()
        entryJob?.cancel()
        entryHint = null
        chatConnected = false
        superChats = emptyList()
        emotes = null
        emotesError = null
        ranks.values.forEach {
            it.users = emptyList()
            it.mine = null
            it.countText = ""
            it.loaded = false
            it.hasMore = false
            it.error = null
            it.page = 0
        }
    }

    /** 播放起来以后再取其余资料，互不影响，取不到就不显示。 */
    private fun CoroutineScope.openRoom(info: RoomInfoData) {
        val room = realRoomId
        launch {
            quietly("detail") { roomRepository.getDetail(room) }?.let { result ->
                detail = result
                if (result.title.isNotBlank()) title = result.title
                if (result.areaName.isNotBlank()) areaName = result.areaName
                if (watchedText.isBlank()) watchedText = result.watchedText
                if (result.likeCount > likeCount) likeCount = result.likeCount
            }
        }
        launch {
            if (session.isLoggedIn) loadShieldNow()
            quietly("history") { roomRepository.getHistory(room) }?.let { onHistory(it) }
        }
        launch {
            quietly("super chat") { roomRepository.getSuperChats(room) }?.let { list ->
                superChats = (superChats + list).distinctBy { it.id }.sortedByDescending { it.startTime }
            }
        }
        if (session.isLoggedIn) {
            launch {
                following = quietly("following") { videoActionRepository.checkFollowing(info.uid, Prefs.apiType) }
            }
            launch {
                // 无痕时不留进房记录
                val incognito = withContext(Dispatchers.IO) { Incognito.enabled }
                if (!incognito) quietly("room entry") { roomRepository.reportEntry(session.writeAccount(), room) }
            }
        }
        launch {
            logger.fInfo { "Connect live danmaku [roomId=$room]" }
            LiveDataWebSocket.connectLiveEvent(room).collect { onEvent(it) }
        }
    }

    private suspend fun <T> quietly(name: String, block: suspend () -> T): T? = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.fWarn { "Load live $name failed: ${e.message}" }
        null
    }

    // ---------- 画质、线路、只听声音 ----------

    /** 切换线路，画质不变。加载中忽略。 */
    fun switchLine(index: Int) {
        val lines = playInfo?.lines ?: return
        if (index !in lines.indices || index == currentLineIndex) return
        reloadStream("切换线路失败", line = index)
    }

    /** 切换画质（保持当前线路），实际画质以返回的 currentQn 为准。加载中忽略。 */
    fun switchQuality(qn: Int) {
        if (qn != currentQn) reloadStream("切换画质失败", qn = qn)
    }

    fun playAudioOnly(enabled: Boolean) {
        if (enabled != audioOnly) reloadStream("切换失败", onlyAudio = enabled)
    }

    /** 重新请求当前画质 / 线路的流地址（刷新按钮、播放出错重试用）。加载中忽略。 */
    fun refreshStream() = reloadStream("刷新失败")

    private fun reloadStream(
        failure: String,
        qn: Int = currentQn,
        line: Int = currentLineIndex,
        onlyAudio: Boolean = audioOnly,
    ) {
        if (loading || roomInfo == null) return
        loading = true
        val current = ++generation
        loadJob = viewModelScope.launch {
            try {
                logger.fInfo { "Reload live stream [roomId=$roomId, qn=$qn, line=$line, onlyAudio=$onlyAudio]" }
                val play = withContext(Dispatchers.IO) { liveRepository.getRoomPlayInfo(roomId, qn, onlyAudio) }
                playInfo = play
                currentQn = play.currentQn
                currentLineIndex = line.coerceAtMost((play.lines.size - 1).coerceAtLeast(0))
                audioOnly = onlyAudio
                streamVersion++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fError { "Reload live stream failed: ${e.stackTraceToString()}" }
                _tips.tryEmit(listOfNotNull(failure, e.localizedMessage).joinToString("："))
            } finally {
                if (current == generation) loading = false
            }
        }
    }

    // ---------- 长连接事件 ----------

    private fun onEvent(event: LiveEvent) {
        when (event) {
            is DanmakuEvent -> onDanmaku(event)
            is RecallDanmakuEvent -> {
                pendingChat.removeAll { it.isDanmaku(event.id) }
                if (chat.any { it.isDanmaku(event.id) }) chat = chat.filterNot { it.isDanmaku(event.id) }
            }

            is InteractWordEvent -> onInteract(event)
            is SuperChatEvent -> superChats = (listOf(event.superChat) + superChats)
                .distinctBy { it.id }
                .take(SUPER_CHAT_LIMIT)

            is SuperChatDeleteEvent -> superChats = superChats.filterNot { it.id in event.ids }
            is GuardBuyEvent -> addChat(LiveChatItem.Guard(nextChatId++, event.uname, event.level, event.count))
            is WatchedChangeEvent -> watchedText = event.textLarge.ifBlank { event.textSmall }
            is OnlineRankCountEvent -> onlineText = event.text.ifBlank { event.count.toString() }
            // 自己刚点的还没算进来时，不让数字往回跳
            is LikeCountEvent -> if (event.count > likeCount) likeCount = event.count
            is RoomRealTimeMessageUpdateEvent ->
                if (event.fans > 0) detail = detail?.copy(followers = event.fans.toLong())

            is RoomChangeEvent -> {
                if (event.title.isNotBlank() && event.title != title) {
                    title = event.title
                    addNotice(LiveNoticeKind.TitleChanged, event.title)
                }
                if (event.areaName.isNotBlank()) areaName = event.areaName
            }

            is LiveStartEvent -> if (!living) {
                living = true
                addNotice(LiveNoticeKind.Started)
                refreshStream()
            }

            is PreparingEvent -> onEnded(LiveNoticeKind.Ended)
            is LiveNoticeEvent -> when {
                event.cutOff -> onEnded(LiveNoticeKind.CutOff, event.message)
                // 每次重连都会再说一遍
                (chat + pendingChat).none { it is LiveChatItem.Notice && it.text == event.message } ->
                    addNotice(LiveNoticeKind.Plain, event.message)
            }

            is RoomBlockEvent -> addNotice(LiveNoticeKind.Blocked, event.uname)
            is LiveConnectionEvent -> chatConnected = event.connected
        }
    }

    private fun onEnded(kind: LiveNoticeKind, text: String = "") {
        if (!living) return
        living = false
        addNotice(kind, text)
    }

    private fun onDanmaku(event: DanmakuEvent) {
        val mine = isMine(event)
        // 按先后顺序对上就行，只用来判断有没有被拦
        if (mine) waitingEcho.removeFirstOrNull()?.timeout?.cancel()
        if (!mine && shieldFilter.blocks(event)) return
        _danmaku.tryEmit(event)
        addChat(event.toChatItem())
    }

    private fun onHistory(history: List<DanmakuEvent>) {
        val known = (chat + pendingChat).mapNotNullTo(HashSet<String>()) {
            (it as? LiveChatItem.Message)?.danmaku?.id?.takeIf { id -> id.isNotBlank() }
        }
        val fresh = history.filter { it.id !in known && (isMine(it) || !shieldFilter.blocks(it)) }
        if (fresh.isEmpty()) return
        // 历史排在已经收到的前面，编号用负数保持递增
        chat = fresh.mapIndexed { index, event ->
            event.toChatItem((index - fresh.size).toLong())
        } + chat
        fresh.forEach { _danmaku.tryEmit(it) }
    }

    private fun isMine(event: DanmakuEvent): Boolean =
        event.sentByMe || (session.isLoggedIn && event.mid > 0L && event.mid == session.mid)

    private fun DanmakuEvent.toChatItem(id: Long = nextChatId++) = LiveChatItem.Message(
        id = id,
        danmaku = this,
        isAnchor = mid > 0L && mid == anchorId,
        isMine = isMine(this),
    )

    private fun LiveChatItem.isDanmaku(id: String): Boolean =
        id.isNotBlank() && (this as? LiveChatItem.Message)?.danmaku?.id == id

    private fun onInteract(event: InteractWordEvent) {
        if (event.uname.isBlank()) return
        if (event.interactType != InteractType.Enter) {
            addChat(LiveChatItem.Interaction(nextChatId++, event.uname, event.interactType))
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastEntryAt < ENTRY_THROTTLE_MS) return
        lastEntryAt = now
        entryHint = LiveEntryHint(event.uname, event.medal)
        entryJob?.cancel()
        entryJob = viewModelScope.launch {
            delay(ENTRY_HINT_MS)
            entryHint = null
        }
    }

    private fun addNotice(kind: LiveNoticeKind, text: String = "") {
        addChat(LiveChatItem.Notice(nextChatId++, kind, text))
    }

    private fun addChat(item: LiveChatItem) {
        pendingChat += item
        if (flushJob?.isActive == true) return
        flushJob = viewModelScope.launch {
            delay(CHAT_FLUSH_MS)
            val items = pendingChat.toList()
            pendingChat.clear()
            chat = (chat + items).takeLast(if (browsingChat) CHAT_LIMIT_BROWSING else CHAT_LIMIT)
        }
    }

    // ---------- 发弹幕、点赞、关注、举报 ----------

    /** 在 IO 线程调用。[text] 是文字，或 [sticker] 为 true 时的表情编号。 */
    suspend fun send(account: WriteAccount, text: String, reply: LiveReplyTarget?, sticker: Boolean) {
        val room = realRoomId
        // 推送有时比接口的回应先到，所以发之前就记下
        val echo = PendingEcho(text)
        withContext(Dispatchers.Main) { if (chatConnected) waitingEcho.add(echo) }
        try {
            roomRepository.send(account, room, text, reply, sticker)
        } catch (e: Throwable) {
            withContext(NonCancellable + Dispatchers.Main) { waitingEcho.remove(echo) }
            throw e
        }
        withContext(Dispatchers.Main) {
            if (echo !in waitingEcho) return@withContext
            echo.timeout = viewModelScope.launch {
                delay(ECHO_TIMEOUT_MS)
                if (waitingEcho.remove(echo) && chatConnected && !sticker) _swallowed.tryEmit(text)
            }
        }
    }

    /** 点了一下赞。连着点会合并上报，次数就是用户点的次数。 */
    fun tapLike() {
        if (!session.isLoggedIn || roomInfo == null) return
        pendingLikes++
        likeCount++
        if (likeJob?.isActive == true) return
        likeJob = viewModelScope.launch {
            delay(LIKE_MERGE_MS)
            flushLikes()
        }
    }

    /** 离开房间时也要报完，所以放在应用级协程里 */
    private fun flushLikes() {
        val count = pendingLikes
        val info = roomInfo ?: return
        if (count <= 0) return
        pendingLikes = 0
        val room = realRoomId
        AppScope.launch {
            try {
                val account = session.writeAccount()
                withContext(Dispatchers.IO) { roomRepository.like(account, room, info.uid, count) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Report live like failed: ${e.message}" }
                if (room == realRoomId) likeCount = (likeCount - count).coerceAtLeast(0L)
                _tips.tryEmit(listOfNotNull("点赞没有成功", e.localizedMessage).joinToString("："))
            }
        }
    }

    /** 关注或取消关注主播，在 IO 线程调用。 */
    suspend fun changeFollowing(follow: Boolean) {
        val uid = anchorId
        val ok = if (follow) videoActionRepository.followUser(uid, Prefs.apiType)
        else videoActionRepository.unfollowUser(uid, Prefs.apiType)
        if (!ok) throw BiliApiException(0, if (follow) "没有关注成功" else "没有取消成功", BiliErrorKind.Server)
        withContext(Dispatchers.Main) {
            if (uid == anchorId) following = follow
            followedUpRepository.onFollowChanged(uid, follow)
        }
    }

    suspend fun reportDanmaku(account: WriteAccount, danmaku: DanmakuEvent, reason: LiveReportReason) =
        roomRepository.reportDanmaku(account, realRoomId, danmaku, reason)

    suspend fun reportSuperChat(account: WriteAccount, superChat: LiveSuperChat, reason: LiveReportReason) =
        roomRepository.reportSuperChat(account, realRoomId, superChat, reason)

    // ---------- 贡献榜、表情 ----------

    fun loadRank(type: LiveRankType, refresh: Boolean = false) {
        val state = ranks.getValue(type)
        val anchor = anchorId
        if (state.loading || anchor <= 0L) return
        if (!refresh && state.loaded && !state.hasMore) return
        val room = realRoomId
        val page = if (refresh) 1 else state.page + 1
        state.loading = true
        state.error = null
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { roomRepository.getRank(anchor, room, type, page) }
                if (room != realRoomId) return@launch
                state.users = if (page == 1) result.users else state.users + result.users
                state.mine = result.mine
                state.countText = result.countText
                state.hasMore = result.hasMore
                state.page = page
                state.loaded = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load live rank failed: ${e.message}" }
                if (room == realRoomId) state.error = e
            } finally {
                state.loading = false
            }
        }
    }

    fun loadEmotes() {
        if (emotes != null) return
        emotesError = null
        val room = realRoomId
        viewModelScope.launch {
            try {
                val packs = withContext(Dispatchers.IO) { roomRepository.getEmotes(room) }
                if (room == realRoomId) emotes = packs
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (room == realRoomId) emotesError = e
            }
        }
    }

    // ---------- 屏蔽 ----------

    fun loadShield() {
        if (!session.isLoggedIn) return
        viewModelScope.launch { loadShieldNow() }
    }

    private suspend fun loadShieldNow() {
        shieldError = null
        try {
            applyShield(withContext(Dispatchers.IO) { roomRepository.getShield(realRoomId) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.fWarn { "Load live shield failed: ${e.message}" }
            shieldError = e
        }
    }

    suspend fun setKeywordShielded(account: WriteAccount, keyword: String, shielded: Boolean) {
        roomRepository.setKeywordShielded(account, keyword, shielded)
        updateShield { rules ->
            val rest = rules.keywords - keyword
            rules.copy(keywords = if (shielded) listOf(keyword) + rest else rest)
        }
    }

    suspend fun setUserShielded(account: WriteAccount, user: LiveShieldUser, shielded: Boolean) {
        roomRepository.setUserShielded(account, realRoomId, user.uid, shielded)
        updateShield { rules ->
            val rest = rules.users.filterNot { it.uid == user.uid }
            rules.copy(users = if (shielded) listOf(user) + rest else rest)
        }
    }

    /** 列表还没读到时不能拿这一条当全部，重新读一次 */
    private suspend fun updateShield(change: (LiveShield) -> LiveShield) = withContext(Dispatchers.Main) {
        val rules = shield
        if (rules == null) loadShieldNow() else applyShield(change(rules))
    }

    private fun applyShield(rules: LiveShield) {
        shield = rules
        shieldFilter = LiveShieldFilter(rules)
        chat = chat.filterNot { it is LiveChatItem.Message && !it.isMine && shieldFilter.blocks(it.danmaku) }
    }

    override fun onCleared() {
        flushLikes()
        super.onCleared()
    }
}
