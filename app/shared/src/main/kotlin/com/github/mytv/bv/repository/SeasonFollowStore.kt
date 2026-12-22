package com.github.mytv.bv.repository

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.viewmodel.user.BatchResult
import dev.aaa1115910.biliapi.entity.season.FollowedSeason
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonStatus
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonType
import dev.aaa1115910.biliapi.entity.season.SeasonFollowState
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.repositories.PgcFollowRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single

/** 刚改过的追番状态 */
class SeasonFollowChange(val seasonIds: Set<Int>, val state: SeasonFollowState)

/**
 * 哪些作品追了、是哪一档，影视首页、时间表、追番列表、作品页共用一份。
 * 状态只在主线程写；写操作由界面的 WriteGate 调用。
 */
@Single
class SeasonFollowStore(
    private val repository: PgcFollowRepository,
    private val session: BiliSessionApi,
) {
    private companion object {
        /** 最多读这么多页，追得再多就只知道前面的 */
        const val MAX_PAGES = 20
        val stopKinds = setOf(
            BiliErrorKind.NotLoggedIn,
            BiliErrorKind.RateLimited,
            BiliErrorKind.Network,
            BiliErrorKind.Captcha,
            BiliErrorKind.Unknown,
        )
    }

    private val states = mutableStateMapOf<Int, SeasonFollowState>()
    private var owner = 0L
    private var job: Job? = null

    private val mutableChanges = MutableSharedFlow<SeasonFollowChange>(extraBufferCapacity = 32)
    val changes: SharedFlow<SeasonFollowChange> = mutableChanges.asSharedFlow()

    /** 我追的番剧和国创已经读过一遍 */
    var loaded by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set

    /** 还不知道时为 null */
    fun stateOf(seasonId: Int): SeasonFollowState? = states[seasonId]

    fun isFollowed(seasonId: Int): Boolean = states[seasonId]?.followed == true

    /** 换了账号就全部重来。进页面时调用，返回现在的账号，没登录是 0 */
    fun sync(): Long {
        val mid = if (session.isLoggedIn) session.mid else 0L
        if (mid != owner) {
            owner = mid
            job?.cancel()
            states.clear()
            loaded = false
            loading = false
            error = null
        }
        return mid
    }

    /** 记下别的接口顺便给的状态 */
    fun put(seasonId: Int, state: SeasonFollowState) {
        if (seasonId <= 0 || sync() == 0L) return
        val old = states[seasonId]
        // 只知道追了、不知道是哪一档时，不要盖掉已经知道的
        if (old?.followed == true && state.followed && state.status == FollowingSeasonStatus.All) return
        states[seasonId] = state
    }

    fun put(seasons: List<FollowedSeason>) = seasons.forEach { put(it.seasonId, SeasonFollowState(true, it.status)) }

    /** 读出全部追番，时间表靠它知道哪些追了 */
    fun ensureLoaded() {
        val mid = sync()
        if (mid == 0L || loaded || loading) return
        loading = true
        error = null
        job = AppScope.launch(Dispatchers.Main) {
            try {
                var page = 1
                while (page <= MAX_PAGES) {
                    val data = withContext(Dispatchers.IO) {
                        repository.getFollowed(FollowingSeasonType.Bangumi, FollowingSeasonStatus.All, page)
                    }
                    if (mid != owner) return@launch
                    put(data.items)
                    if (!data.hasMore) break
                    page++
                }
                loaded = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
            }
            loading = false
        }
    }

    // ---------- 写操作 ----------

    /** 重新读一次这部作品的状态 */
    suspend fun read(seasonId: Int): SeasonFollowState {
        val state = repository.getState(seasonId)
        withContext(Dispatchers.Main) { states[seasonId] = state }
        return state
    }

    /** 追番，返回服务器放进了哪一档；读不到时只知道追了 */
    suspend fun follow(seasonId: Int, account: WriteAccount): SeasonFollowState {
        repository.follow(seasonId, account)
        val state = try {
            repository.getState(seasonId).takeIf { it.followed }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: SeasonFollowState(followed = true)
        record(setOf(seasonId), state)
        return state
    }

    suspend fun changeStatus(seasonIds: Collection<Int>, status: FollowingSeasonStatus, account: WriteAccount) =
        repository.changeStatus(seasonIds, status, account) { done ->
            record(done.toSet(), SeasonFollowState(followed = true, status = status))
        }

    /** 接口一次只收一部，逐部取消，分别数成功和失败 */
    suspend fun unfollow(seasonIds: Collection<Int>, account: WriteAccount): BatchResult {
        val done = mutableSetOf<Int>()
        var error: Throwable? = null
        try {
            for (seasonId in seasonIds) {
                try {
                    repository.unfollow(seasonId, account)
                    done += seasonId
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = error ?: e
                    // 掉线、限流时后面的也不会成功，不接着发
                    if (e !is BiliApiException || e.kind in stopKinds) break
                }
            }
        } finally {
            if (done.isNotEmpty()) record(done, SeasonFollowState(followed = false))
        }
        return BatchResult(done.size, seasonIds.size - done.size, error)
    }

    private suspend fun record(seasonIds: Set<Int>, state: SeasonFollowState) = withContext(Dispatchers.Main) {
        seasonIds.forEach { states[it] = state }
        mutableChanges.emit(SeasonFollowChange(seasonIds, state))
    }
}
