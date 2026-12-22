package com.github.mytv.bv.viewmodel.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.util.DynamicMute
import com.github.mytv.bv.util.DynamicPrefs
import com.github.mytv.bv.util.fWarn
import com.github.mytv.bv.viewmodel.dynamic.DynamicChange
import com.github.mytv.bv.viewmodel.dynamic.DynamicMarks
import com.github.mytv.bv.viewmodel.user.PagedList
import com.github.mytv.bv.viewmodel.user.PagedSlice
import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.entity.user.DynamicData
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicType
import dev.aaa1115910.biliapi.entity.user.DynamicUp
import dev.aaa1115910.biliapi.entity.user.DynamicUpPage
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.repositories.DynamicFeedType
import dev.aaa1115910.biliapi.repositories.DynamicRepository
import dev.aaa1115910.biliapi.repositories.UserRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel
import java.util.concurrent.ConcurrentHashMap

/** 动态页的标签。图文没有对应的接口参数，从全部里挑。 */
enum class DynamicKind(val type: DynamicFeedType) {
    All(DynamicFeedType.All),
    Video(DynamicFeedType.Video),
    Pgc(DynamicFeedType.Pgc),
    Article(DynamicFeedType.Article),
    Image(DynamicFeedType.All);

    /** 转发的只算在「全部」里，和服务器分类的结果一致 */
    fun matches(item: DynamicItem): Boolean = when (this) {
        All -> true
        Video -> item.type == DynamicType.Av || item.type == DynamicType.UgcSeason
        Pgc -> item.type == DynamicType.Pgc
        Article -> item.type == DynamicType.Article
        Image -> item.type == DynamicType.Draw || item.type == DynamicType.Word
    }
}

/** [up] 为 0 时看所有关注的人 */
data class DynamicFilter(val kind: DynamicKind = DynamicKind.All, val up: Long = 0L)

/** 下一页从哪里取。[app] = 这份列表从 App 接口来，两边的 [offset] 不通用 */
data class DynamicCursor(
    val page: Int = 1,
    val offset: String = "",
    val baseline: String = "",
    val app: Boolean = false,
)

typealias DynamicFeed = PagedList<DynamicItem, DynamicCursor>

/** 动态页：按类型、按 UP 主看关注的动态，顶部的头像栏，有没有新动态。 */
@KoinViewModel
class DynamicFeedViewModel(
    private val repository: DynamicRepository,
    private val userRepository: UserRepository,
) : ViewModel() {
    private val logger = KotlinLogging.logger { }

    /** 看过的标签留着，切回来不用重新加载；UP 主只留当前这位 */
    private val feeds = HashMap<DynamicFilter, DynamicFeed>()
    private val baselines = ConcurrentHashMap<DynamicFilter, String>()
    private var settling: Job? = null
    private var owner = 0L

    var filter by mutableStateOf(DynamicFilter())
        private set
    var feed: DynamicFeed by mutableStateOf(feedOf(DynamicFilter()))
        private set
    var loggedIn by mutableStateOf(repository.isLoggedIn)
        private set

    /** 列表加载之后又来了几条 */
    var newCount by mutableIntStateOf(0)
        private set

    var ups by mutableStateOf<List<DynamicUp>>(emptyList())
        private set
    private var upOffset = ""
    private var upsHasMore = false
    private var upsLoading = false

    val mute: StateFlow<DynamicMute> =
        DynamicPrefs.muteFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DynamicMute())

    init {
        viewModelScope.launch {
            DynamicMarks.changes.collect { change ->
                when (change) {
                    is DynamicChange.Deleted -> feeds.values.forEach { it.remove(listOf(change.id)) }
                    // 刚发完马上读，新的那条多半还没出来
                    is DynamicChange.Edited, DynamicChange.Published -> launch {
                        delay(1_500)
                        feed.refreshHead()
                    }
                }
            }
        }
    }

    private fun feedOf(filter: DynamicFilter): DynamicFeed = feeds.getOrPut(filter) {
        PagedList(viewModelScope, { it.id ?: "comment-${it.commentId}" }) { fetch(filter, it) }
    }

    /** 进页面、从别的页面回来时调用。换了账号就从头来 */
    fun resume() {
        loggedIn = repository.isLoggedIn
        val mid = if (loggedIn) repository.selfMid else 0L
        if (mid != owner) {
            owner = mid
            feeds.values.forEach { it.clear() }
            feeds.clear()
            baselines.clear()
            ups = emptyList()
            newCount = 0
            filter = DynamicFilter(filter.kind)
            feed = feedOf(filter)
        }
        if (mid == 0L) return
        feed.ensure()
        if (ups.isEmpty()) loadUps()
    }

    /** @param settleMs 等这么久没再换才开始加载，电视上焦点划过一排标签时不会每个都请求 */
    fun select(kind: DynamicKind = filter.kind, up: Long = filter.up, settleMs: Long = 0L) {
        val next = DynamicFilter(kind, up)
        if (next == filter) return
        filter = next
        newCount = 0
        feeds.keys.filter { it.up != 0L && it.up != up }.forEach { feeds.remove(it)?.clear() }
        feed = feedOf(next)
        if (up != 0L && ups.any { it.mid == up && it.hasUpdate }) {
            ups = ups.map { if (it.mid == up) it.copy(hasUpdate = false) else it }
        }
        settling?.cancel()
        settling = viewModelScope.launch {
            delay(settleMs)
            if (loggedIn) feed.ensure()
        }
    }

    /** 从头加载，新的回来之前旧的还在 */
    fun refresh() {
        if (!loggedIn) return
        newCount = 0
        feed.reload(keepItems = true)
        loadUps()
    }

    /** 过滤条件放宽之后，之前被拦下的要重新取。 */
    fun reloadAll() {
        feeds.keys.filter { it != filter }.forEach { feeds.remove(it)?.clear() }
        feed.reload(keepItems = true)
    }

    /** 有没有新动态。读不到就当没有，不打扰 */
    suspend fun checkNew() {
        val current = filter
        val baseline = baselines[current].orEmpty()
        if (!loggedIn || current.up != 0L || baseline.isEmpty()) return
        val count = try {
            withContext(Dispatchers.IO) { repository.getNewCount(current.kind.type, baseline) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        if (filter == current && baselines[current] == baseline) newCount = count
    }

    // ---------- 头像栏 ----------

    private fun loadUps() {
        if (upsLoading) return
        upsLoading = true
        viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) { portal() }
                ups = page.ups
                upOffset = page.offset
                upsHasMore = page.hasMore && page.offset.isNotEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load dynamic ups failed: ${e.message}" }
            } finally {
                upsLoading = false
            }
        }
    }

    /** 读不到最近更新的，就用关注列表顶上 */
    private suspend fun portal(): DynamicUpPage {
        val page = try {
            repository.getPortal()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.fWarn { "Load dynamic portal failed: ${e.message}" }
            null
        }
        if (page != null && page.ups.isNotEmpty()) return page
        val followed = userRepository.getFollowedUsers(repository.selfMid, ApiType.App)
        return DynamicUpPage(followed.take(UP_LIMIT).map { DynamicUp(it.mid, it.name, it.avatar) }, "", false)
    }

    fun loadMoreUps() {
        if (!upsHasMore || upsLoading) return
        upsLoading = true
        viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) { repository.getMoreUps(upOffset) }
                ups = (ups + page.ups).distinctBy { it.mid }
                upsHasMore = page.hasMore && page.offset.isNotEmpty() && page.offset != upOffset
                upOffset = page.offset
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 后面的看不到不影响用，下次刷新再来
                upsHasMore = false
            } finally {
                upsLoading = false
            }
        }
    }

    // ---------- 取数据 ----------

    private suspend fun fetch(filter: DynamicFilter, from: DynamicCursor?): PagedSlice<DynamicItem, DynamicCursor> {
        val cursor = from ?: DynamicCursor()
        val (data, app) = load(filter, cursor)
        if (from == null) {
            if (!app && data.updateBaseline.isNotEmpty()) baselines[filter] = data.updateBaseline
            else baselines.remove(filter)
        }
        DynamicMarks.refreshed(data.dynamics)
        val mute = DynamicPrefs.mute()
        // 服务器已经按类型挑过的不用再挑
        val picked = !app && filter.up == 0L && filter.kind.type != DynamicFeedType.All
        return PagedSlice(
            data.dynamics.filter { (picked || filter.kind.matches(it)) && !mute.hides(it) },
            if (data.hasMore && data.historyOffset.isNotEmpty()) {
                DynamicCursor(cursor.page + 1, data.historyOffset, data.updateBaseline.ifEmpty { cursor.baseline }, app)
            } else null,
        )
    }

    /** 网页接口被风控拦下时换成 App 接口，换了就一直用到这份列表重新加载。 */
    private suspend fun load(filter: DynamicFilter, cursor: DynamicCursor): Pair<DynamicData, Boolean> {
        if (cursor.app) return withRetry { fromApp(filter, cursor) } to true
        return try {
            withRetry { fromWeb(filter, cursor) } to false
        } catch (e: BiliApiException) {
            if (e.kind != BiliErrorKind.Captcha || cursor.page > 1) throw e
            logger.fWarn { "Web dynamic feed is blocked, try app api" }
            try {
                fromApp(filter, cursor) to true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                throw e
            }
        }
    }

    private suspend fun fromWeb(filter: DynamicFilter, cursor: DynamicCursor): DynamicData =
        if (filter.up == 0L) {
            repository.getFeed(filter.kind.type, cursor.page, cursor.offset, cursor.baseline)
        } else {
            repository.getUserFeed(filter.up, followed = true, cursor.page, cursor.offset)
        }

    private suspend fun fromApp(filter: DynamicFilter, cursor: DynamicCursor): DynamicData =
        if (filter.up == 0L) {
            userRepository.getDynamics(cursor.page, cursor.offset, cursor.baseline, ApiType.App)
        } else {
            userRepository.getSpaceDynamics(filter.up, cursor.page, cursor.offset, ApiType.App)
        }

    /** 动态接口偶尔会 -352 或超时，缓一下多半就好了 */
    private suspend fun <T> withRetry(request: suspend () -> T): T = try {
        request()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val kind = (e as? BiliApiException)?.kind
        if (kind == BiliErrorKind.NotLoggedIn || kind == BiliErrorKind.RateLimited) throw e
        delay(if (kind == BiliErrorKind.Captcha) 2_000L else 1_000L)
        request()
    }

    private companion object {
        const val UP_LIMIT = 30
    }
}
