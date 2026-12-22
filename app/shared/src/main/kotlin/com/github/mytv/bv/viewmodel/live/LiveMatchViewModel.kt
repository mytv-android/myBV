package com.github.mytv.bv.viewmodel.live

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.util.fWarn
import dev.aaa1115910.biliapi.entity.live.LiveMatch
import dev.aaa1115910.biliapi.entity.live.LiveMatchGame
import dev.aaa1115910.biliapi.entity.live.LiveMatchGrade
import dev.aaa1115910.biliapi.entity.live.LiveMatchPage
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.LiveMatchRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 赛程或回放的一页页列表。 */
@Stable
class LiveMatchListState {
    var matches by mutableStateOf<List<LiveMatch>>(emptyList())
        internal set
    var loading by mutableStateOf(false)
        internal set
    var loaded by mutableStateOf(false)
        internal set
    var hasMore by mutableStateOf(false)
        internal set
    var error by mutableStateOf<Throwable?>(null)
        internal set
    internal var page = 0
    internal var job: Job? = null

    internal fun clear() {
        job?.cancel()
        matches = emptyList()
        loading = false
        loaded = false
        hasMore = false
        error = null
        page = 0
    }
}

/** 赛事：直播首页的“赛事”页签和赛事房里的赛程、回放、评分共用。 */
@KoinViewModel
class LiveMatchViewModel(private val repository: LiveMatchRepository) : ViewModel() {
    companion object {
        private val logger = KotlinLogging.logger { }

        /** 按状态筛完可能一条不剩，最多接着翻这么多页 */
        private const val MAX_EMPTY_PAGES = 4
    }

    var games by mutableStateOf<List<LiveMatchGame>>(emptyList())
        private set

    /** 0 表示全部游戏 */
    var gameId by mutableIntStateOf(0)
        private set
    val schedule = LiveMatchListState()
    val finished = LiveMatchListState()

    /** 正在看哪场的评分 */
    var gradeMatch by mutableStateOf<LiveMatch?>(null)
        private set
    var grade by mutableStateOf<LiveMatchGrade?>(null)
        private set
    var gradeLoading by mutableStateOf(false)
        private set
    var gradeError by mutableStateOf<Throwable?>(null)
        private set
    private var gamesJob: Job? = null
    private var gradeJob: Job? = null

    fun selectGame(id: Int) {
        if (id == gameId) return
        gameId = id
        schedule.clear()
        finished.clear()
    }

    /** 读不到时只显示“全部”，不影响下面的赛程 */
    fun loadGames() {
        if (games.isNotEmpty() || gamesJob?.isActive == true) return
        gamesJob = viewModelScope.launch {
            try {
                games = withContext(Dispatchers.IO) { repository.getGames() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load match games failed: ${e.message}" }
            }
        }
    }

    fun loadSchedule(refresh: Boolean = false) = load(schedule, refresh, repository::getSchedule)

    fun loadFinished(refresh: Boolean = false) = load(finished, refresh, repository::getFinished)

    private fun load(
        state: LiveMatchListState,
        refresh: Boolean,
        request: suspend (Int, Int) -> LiveMatchPage,
    ) {
        if (state.loading || (!refresh && state.loaded && !state.hasMore)) return
        state.loading = true
        state.error = null
        val game = gameId
        state.job = viewModelScope.launch {
            try {
                var page = if (refresh) 0 else state.page
                var found = emptyList<LiveMatch>()
                var more = true
                var tries = 0
                while (found.isEmpty() && more && tries < MAX_EMPTY_PAGES) {
                    page++
                    tries++
                    val result = withContext(Dispatchers.IO) { request(game, page) }
                    found = result.matches
                    more = result.hasMore
                }
                state.matches = (if (refresh) found else state.matches + found).distinctBy { it.id }
                state.page = page
                state.hasMore = more
                state.loaded = true
                state.loading = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load matches failed: ${e.message}" }
                state.error = e
                state.loading = false
            }
        }
    }

    /** [round] 为 0 时由服务端决定先看哪一局 */
    fun openGrade(match: LiveMatch, round: Int = 0) {
        gradeJob?.cancel()
        if (gradeMatch?.id != match.id) grade = null
        gradeMatch = match
        gradeError = null
        gradeLoading = true
        gradeJob = viewModelScope.launch {
            try {
                grade = withContext(Dispatchers.IO) { repository.getGrade(match.id, round) }
                gradeLoading = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                gradeError = e
                gradeLoading = false
            }
        }
    }

    fun closeGrade() {
        gradeJob?.cancel()
        gradeMatch = null
        grade = null
        gradeLoading = false
        gradeError = null
    }

    /** 打分，在 IO 线程调用。成功后只改自己那一栏，平均分等下次刷新。 */
    suspend fun submitScore(account: WriteAccount, matchId: Long, round: Int, playerId: Long, score: Int) {
        repository.grade(account, matchId, round, playerId, score)
        withContext(Dispatchers.Main) {
            val current = grade?.takeIf { gradeMatch?.id == matchId && it.round == round } ?: return@withContext
            grade = current.copy(teams = current.teams.map { team ->
                team.copy(players = team.players.map { if (it.id == playerId) it.copy(myScore = score) else it })
            })
        }
    }
}
