package com.github.mytv.bv.viewmodel.following

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.puremode.FollowedUpRepository
import com.github.mytv.bv.util.fWarn
import com.github.mytv.bv.viewmodel.user.BatchResult
import com.github.mytv.bv.viewmodel.user.PagedList
import com.github.mytv.bv.viewmodel.user.PagedSlice
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.repositories.FollowGroup
import dev.aaa1115910.biliapi.repositories.FollowingOrder
import dev.aaa1115910.biliapi.repositories.FollowingRepository
import dev.aaa1115910.biliapi.repositories.RelationRepository
import dev.aaa1115910.biliapi.repositories.RelationUser
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 「关注的人」：全部或某个分组，排序，搜索，分组管理，批量移动和取关。 */
@KoinViewModel
class FollowGroupsViewModel(
    private val relations: RelationRepository,
    private val followings: FollowingRepository,
    private val followedUps: FollowedUpRepository,
) : ViewModel() {
    private val logger = KotlinLogging.logger { }

    var loggedIn by mutableStateOf(relations.isLoggedIn)
        private set

    /** 「特别关注」在最前，没分组的在最后 */
    var groups by mutableStateOf<List<FollowGroup>>(emptyList())
        private set

    /** 正在看哪个分组，null = 全部关注的人 */
    var groupId by mutableStateOf<Long?>(null)
        private set
    var order by mutableStateOf(FollowingOrder.Recent)
        private set

    /** 正在搜的词。搜的是所有关注的人，不分组 */
    var keyword by mutableStateOf("")
        private set

    /** 一共关注了多少人，还没读到时为 null */
    var total by mutableStateOf<Int?>(null)
        private set

    val list = PagedList<RelationUser, Int>(viewModelScope, { it.mid }) { fetch(it ?: 1) }

    private var owner = 0L
    private var settling: Job? = null

    /** 批量操作时由操作自己更新列表，不逐个去查 */
    @Volatile
    private var batching = false

    init {
        viewModelScope.launch {
            relations.changes.collect { mid ->
                if (!batching && list.items.any { it.mid == mid }) launch { recheck(mid) }
            }
        }
    }

    /** 进页面、从别的页面回来时调用 */
    fun resume() {
        loggedIn = relations.isLoggedIn
        val mid = if (loggedIn) relations.selfMid else 0L
        if (mid != owner) {
            owner = mid
            groups = emptyList()
            groupId = null
            keyword = ""
            total = null
            list.clear()
        }
        if (mid == 0L) return
        list.ensure()
        loadGroups()
    }

    /** @param settleMs 等这么久没再换才开始加载，给电视上焦点划过标签用 */
    fun select(groupId: Long?, settleMs: Long = 0L) {
        if (this.groupId == groupId && keyword.isEmpty()) return
        this.groupId = groupId
        keyword = ""
        list.clear()
        settling?.cancel()
        settling = viewModelScope.launch {
            delay(settleMs)
            list.ensure()
        }
    }

    fun sortBy(order: FollowingOrder) {
        if (this.order == order) return
        this.order = order
        if (groupId == null && keyword.isEmpty()) list.reload()
    }

    fun search(word: String) {
        val next = word.trim()
        if (next == keyword) return
        keyword = next
        list.reload()
    }

    fun loadGroups() {
        viewModelScope.launch {
            try {
                groups = withContext(Dispatchers.IO) { relations.getGroups() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 分组读不到时列表照常能看
                logger.fWarn { "Load follow groups failed: ${e.message}" }
            }
        }
    }

    private suspend fun fetch(page: Int): PagedSlice<RelationUser, Int> {
        val group = groupId
        val word = keyword
        val result = when {
            word.isNotEmpty() -> relations.searchFollowings(word, page)
            group != null -> relations.getGroupMembers(group, page)
            else -> followings.getFollowings(order, page).also { total = it.total }
        }
        return PagedSlice(result.users, if (result.hasMore) page + 1 else null)
    }

    /** 在菜单里改了一个人的关系，看看还该不该留在这个列表里 */
    private suspend fun recheck(mid: Long) {
        delay(800L)
        val relation = try {
            withContext(Dispatchers.IO) { relations.getRelation(mid) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        val group = groupId
        val stays = when {
            !relation.followed -> false
            keyword.isNotEmpty() || group == null -> true
            group == FollowGroup.SPECIAL_ID -> relation.special
            group == FollowGroup.DEFAULT_ID -> relation.groupIds.isEmpty()
            else -> group in relation.groupIds
        }
        if (!stays) list.remove(listOf(mid))
        if (!relation.followed) total = total?.let { (it - 1).coerceAtLeast(0) }
        loadGroups()
    }

    // ---------- 分组 ----------
    // 下面几个在 WriteGate.run 里调用，已经在 IO 线程；成功后由界面调 loadGroups 刷新

    /** 返回新分组的 id */
    suspend fun createGroup(account: WriteAccount, name: String): Long = relations.createGroup(account, name)

    suspend fun renameGroup(account: WriteAccount, id: Long, name: String) = relations.renameGroup(account, id, name)

    suspend fun deleteGroup(account: WriteAccount, id: Long) = relations.deleteGroup(account, id)

    suspend fun sortGroups(account: WriteAccount, ids: List<Long>) = relations.sortGroups(account, ids)

    /** 分组删掉之后：正在看它就回到全部 */
    fun onGroupDeleted(id: Long) {
        if (groupId == id) select(null)
        loadGroups()
    }

    /** 把这些人放进 [target]，原来的分组会被替换。 */
    suspend fun moveAll(account: WriteAccount, mids: List<Long>, target: Set<Long>): BatchResult =
        batch(mids.chunked(MOVE_CHUNK), size = { it.size }) { chunk ->
            relations.setGroups(account, chunk, target)
            withContext(Dispatchers.Main) {
                val group = groupId
                val leaves = keyword.isEmpty() && group != null && group != FollowGroup.SPECIAL_ID &&
                    if (group == FollowGroup.DEFAULT_ID) target.isNotEmpty() else group !in target
                if (leaves) list.remove(chunk)
            }
        }

    /** 逐个取消关注，掉线或者被限流就停下。 */
    suspend fun unfollowAll(account: WriteAccount, mids: List<Long>): BatchResult =
        batch(mids, size = { 1 }) { mid ->
            relations.unfollow(account, mid)
            withContext(Dispatchers.Main) {
                followedUps.onFollowChanged(mid, false)
                list.remove(listOf(mid))
                total = total?.let { (it - 1).coerceAtLeast(0) }
            }
            delay(STEP_DELAY)
        }

    /** 批量操作拿掉了一些人，后面的页码对不上了，重新从第一页取，免得漏掉谁。 */
    fun afterBatch() {
        loadGroups()
        if (!list.hasMore) return
        viewModelScope.launch {
            delay(800L)
            list.reload(keepItems = true)
        }
    }

    private suspend fun <T> batch(steps: List<T>, size: (T) -> Int, run: suspend (T) -> Unit): BatchResult {
        val all = steps.sumOf(size)
        var done = 0
        var error: Throwable? = null
        batching = true
        try {
            for (step in steps) {
                try {
                    run(step)
                    done += size(step)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = error ?: e
                    if (e !is BiliApiException || e.kind in stopKinds) break
                }
            }
        } finally {
            batching = false
        }
        return BatchResult(done, all - done, error)
    }

    private companion object {
        const val MOVE_CHUNK = 50
        const val STEP_DELAY = 300L
        val stopKinds = setOf(
            BiliErrorKind.NotLoggedIn,
            BiliErrorKind.RateLimited,
            BiliErrorKind.Network,
            BiliErrorKind.Captcha,
            BiliErrorKind.Unknown,
        )
    }
}
