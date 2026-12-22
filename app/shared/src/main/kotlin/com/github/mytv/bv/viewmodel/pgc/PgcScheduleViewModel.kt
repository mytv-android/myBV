package com.github.mytv.bv.viewmodel.pgc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.repository.SeasonFollowStore
import dev.aaa1115910.biliapi.entity.season.FollowedSeason
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonStatus
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonType
import dev.aaa1115910.biliapi.entity.season.TimelineDay
import dev.aaa1115910.biliapi.entity.season.TimelineEpisode
import dev.aaa1115910.biliapi.entity.season.TimelineKind
import dev.aaa1115910.biliapi.repositories.PgcFollowRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel
import java.util.Calendar

/** 时间表里看哪些 */
enum class TimelineScope { All, Bangumi, GuoChuang, Mine }

/** 影视首页和时间表页的数据：在看的里有更新的、前后几天的时间表。 */
@KoinViewModel
class PgcScheduleViewModel(
    private val repository: PgcFollowRepository,
    val follow: SeasonFollowStore,
) : ViewModel() {
    private companion object {
        /** 出了这么久还没看的，不再算有更新 */
        const val UPDATE_DAYS = 30
        const val REFRESH_INTERVAL = 10_000L
    }

    var days by mutableStateOf<List<TimelineDay>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set

    /** 选中的那一天，是 [days] 的序号 */
    var selected by mutableIntStateOf(-1)
    var scope by mutableStateOf(TimelineScope.All)
        private set

    /** 有更新，新的在前 */
    var updates by mutableStateOf<List<FollowedSeason>>(emptyList())
        private set

    /** 在看的一共有几部 */
    var watchingTotal by mutableIntStateOf(0)
        private set
    var loggedIn by mutableStateOf(false)
        private set

    val today: Int get() = days.indexOfFirst { it.isToday }

    private var owner = 0L

    /** 时间表是哪天读的，过了零点要重读 */
    private var loadedOn = 0
    private var wantedDay: Int? = null
    private var updatedAt = 0L
    private var updateJob: Job? = null

    init {
        viewModelScope.launch {
            follow.changes.collect { change ->
                if (!change.state.followed || change.state.status != FollowingSeasonStatus.Watching) {
                    updates = updates.filterNot { it.seasonId in change.seasonIds }
                }
                loadUpdates(force = true)
            }
        }
    }

    /** 进页面、从别的页面回来时调用 */
    fun refresh(withUpdates: Boolean = true) {
        val mid = follow.sync()
        loggedIn = mid != 0L
        if (mid != owner) {
            owner = mid
            updateJob?.cancel()
            updates = emptyList()
            watchingTotal = 0
            updatedAt = 0L
            if (mid == 0L && scope == TimelineScope.Mine) scope = TimelineScope.All
        }
        if (days.isEmpty() || loadedOn != dayNumber()) loadDays()
        if (mid == 0L) return
        follow.ensureLoaded()
        if (withUpdates) loadUpdates(force = false)
    }

    /** 下拉刷新 */
    fun reload() {
        loadDays()
        if (follow.sync() != 0L) loadUpdates(force = true)
    }

    fun show(scope: TimelineScope) {
        this.scope = scope
        if (scope == TimelineScope.Mine) follow.ensureLoaded()
    }

    /** 切到这一周的星期几，1 是周一 */
    fun selectWeekday(dayOfWeek: Int?) {
        if (dayOfWeek == null) return
        val today = today
        if (today < 0) {
            wantedDay = dayOfWeek
            return
        }
        val index = today + dayOfWeek - days[today].dayOfWeek
        if (index in days.indices) selected = index
    }

    /** 这一天要显示的，按现在的筛选 */
    fun episodesOf(day: TimelineDay): List<TimelineEpisode> = when (scope) {
        TimelineScope.All -> day.episodes
        TimelineScope.Bangumi -> day.episodes.filter { it.kind == TimelineKind.Bangumi }
        TimelineScope.GuoChuang -> day.episodes.filter { it.kind == TimelineKind.GuoChuang }
        TimelineScope.Mine -> day.episodes.filter { isFollowed(it) }
    }

    fun isFollowed(episode: TimelineEpisode): Boolean =
        follow.stateOf(episode.seasonId)?.followed ?: (loggedIn && episode.follow)

    private fun dayNumber(): Int = Calendar.getInstance().run { get(Calendar.YEAR) * 1000 + get(Calendar.DAY_OF_YEAR) }

    fun loadDays() {
        if (loading) return
        loading = true
        error = null
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { repository.getTimeline() }
                val first = loadedOn != dayNumber()
                days = result
                loadedOn = dayNumber()
                // 同一天里刷新，保留选中的那天
                if (first || selected !in result.indices) selected = today.coerceAtLeast(0)
                selectWeekday(wantedDay)
                wantedDay = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
            }
            loading = false
        }
    }

    private fun loadUpdates(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - updatedAt < REFRESH_INTERVAL) return
        updatedAt = now
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            try {
                val pages = withContext(Dispatchers.IO) {
                    FollowingSeasonType.entries.map { type ->
                        async { repository.getFollowed(type, FollowingSeasonStatus.Watching, 1) }
                    }.awaitAll()
                }
                val items = pages.flatMap { it.items }
                follow.put(items)
                watchingTotal = pages.sumOf { it.total }
                val since = now / 1000L - UPDATE_DAYS * 24 * 3600L
                updates = items.filter { it.hasUnseen && it.latestAt >= since }.sortedByDescending { it.latestAt }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 首页的这一行读不到就先不动，下次回来再读
                updatedAt = 0L
            }
        }
    }
}
