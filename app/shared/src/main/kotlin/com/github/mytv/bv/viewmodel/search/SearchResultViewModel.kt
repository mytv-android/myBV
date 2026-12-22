package com.github.mytv.bv.viewmodel.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.util.Partition
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fWarn
import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.entity.search.SearchItem
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.repositories.SearchArticleSort
import dev.aaa1115910.biliapi.repositories.SearchCursor
import dev.aaa1115910.biliapi.repositories.SearchDuration
import dev.aaa1115910.biliapi.repositories.SearchPage
import dev.aaa1115910.biliapi.repositories.SearchQuery
import dev.aaa1115910.biliapi.repositories.SearchRepository
import dev.aaa1115910.biliapi.repositories.SearchType
import dev.aaa1115910.biliapi.repositories.SearchUserSort
import dev.aaa1115910.biliapi.repositories.SearchUserType
import dev.aaa1115910.biliapi.repositories.SearchVideoSort
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 发布时间。[days] 从现在往前算；Custom 用自己选的起止日期。 */
enum class SearchPeriod(val days: Int) { Any(0), Day(1), Week(7), HalfYear(180), Custom(0) }

/** 三类结果各自的筛选条件，换关键词时全部清空。 */
data class SearchFilters(
    val videoSort: SearchVideoSort = SearchVideoSort.Default,
    val duration: SearchDuration = SearchDuration.All,
    val period: SearchPeriod = SearchPeriod.Any,
    /** 自选日期的头一天和最后一天的零点，毫秒 */
    val customFrom: Long = 0L,
    val customTo: Long = 0L,
    val partition: Partition? = null,
    val childPartition: Partition? = null,
    val userSort: SearchUserSort = SearchUserSort.Default,
    val userType: SearchUserType = SearchUserType.All,
    val articleSort: SearchArticleSort = SearchArticleSort.Default,
    /** 0 = 全部 */
    val articleCategory: Int = 0,
) {
    internal fun toQuery(keyword: String, type: SearchType): SearchQuery {
        val now = System.currentTimeMillis() / 1000
        return SearchQuery(
            keyword = keyword,
            type = type,
            videoSort = videoSort,
            duration = duration,
            tid = (childPartition ?: partition)?.tid ?: 0,
            pubFrom = when (period) {
                SearchPeriod.Any -> 0L
                SearchPeriod.Custom -> customFrom / 1000
                else -> now - period.days * DAY_SECONDS
            },
            pubTo = when (period) {
                SearchPeriod.Any -> 0L
                // 最后一天算到 23:59:59
                SearchPeriod.Custom -> customTo / 1000 + DAY_SECONDS - 1
                else -> now
            },
            userSort = userSort,
            userType = userType,
            articleSort = articleSort,
            articleCategory = articleCategory,
        )
    }

    private companion object {
        const val DAY_SECONDS = 86_400L
    }
}

/** 一类结果目前取到了哪里。 */
data class SearchSection(
    val items: List<SearchItem> = emptyList(),
    /** 一共多少条，App 接口不给 */
    val total: Int? = null,
    /** null = 没有更多 */
    val next: SearchCursor? = SearchCursor(),
    val loading: Boolean = false,
    /** 最近一次请求失败的原因；已经取到的 [items] 还在 */
    val error: Throwable? = null,
)

/**
 * 搜索结果。每类结果点到才取，不一次全发：B 站把短时间内的多次搜索当成风控，
 * 会返回没有内容的响应。
 */
@KoinViewModel
class SearchResultViewModel(
    private val searchRepository: SearchRepository
) : ViewModel() {
    private val logger = KotlinLogging.logger { }

    val apiType: ApiType = Prefs.apiType

    /** 当前结果对应的关键词，空 = 还没搜过 */
    var keyword by mutableStateOf("")
        private set
    var filters by mutableStateOf(SearchFilters())
        private set

    private val sections = mutableStateMapOf<SearchType, SearchSection>()
    private var counts by mutableStateOf<Map<SearchType, Int>>(emptyMap())
    private val jobs = mutableMapOf<SearchType, Job>()
    private var overviewJob: Job? = null

    /** 总览的第一页视频还能不能用：视频已经按别的条件重新搜过就不能了 */
    private var overviewFillsVideo = false

    /** 正在看「综合」，要把 UP 主、番剧、影视一起带出来 */
    private var showingAll = false

    fun section(type: SearchType): SearchSection = sections[type] ?: SearchSection()

    /** 这一类有多少条，还不知道时为 null。 */
    fun countOf(type: SearchType): Int? = section(type).total ?: counts[type]

    /** 搜一个新的词。[userOnly]：纯净模式只搜 UP 主。 */
    fun open(keyword: String, userOnly: Boolean = false) {
        overviewJob?.cancel()
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        sections.clear()
        counts = emptyMap()
        filters = SearchFilters()
        showingAll = false
        this.keyword = keyword
        if (userOnly) load(SearchType.User) else loadOverview()
    }

    /** 打开了某一类，没取过就去取。 */
    fun ensure(type: SearchType) {
        if (section(type) == SearchSection()) load(type)
    }

    /** 打开了「综合」。 */
    fun ensureAll() {
        ensure(SearchType.Video)
        showingAll = true
        loadExtras()
    }

    fun loadMore(type: SearchType) {
        if (section(type).error == null) load(type)
    }

    /** 失败后用户点了「重试」。 */
    fun retry(type: SearchType) {
        val needsOverview = type == SearchType.Video && counts.isEmpty() &&
            apiType == ApiType.Web && filters == SearchFilters()
        if (needsOverview) loadOverview() else load(type)
    }

    /** 换筛选条件，重新搜 [type] 这一类。 */
    fun applyFilters(type: SearchType, value: SearchFilters) {
        if (value == filters) return
        filters = value
        if (type == SearchType.Video) overviewFillsVideo = false
        jobs.remove(type)?.cancel()
        sections[type] = SearchSection()
        load(type)
    }

    /** 各类的数量，Web 接口顺便带回第一页视频。 */
    private fun loadOverview() {
        overviewFillsVideo = apiType == ApiType.Web
        if (overviewFillsVideo) {
            sections[SearchType.Video] = SearchSection(loading = true)
        } else {
            load(SearchType.Video)
        }
        val word = keyword
        overviewJob = viewModelScope.launch {
            try {
                val overview = request { searchRepository.getOverview(word) }
                counts = overview.counts
                if (overviewFillsVideo) sections[SearchType.Video] = SearchSection().plus(overview.videos)
                if (showingAll) loadExtras()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load search overview failed: ${e.message}" }
                if (overviewFillsVideo) sections[SearchType.Video] = SearchSection(error = e)
            }
        }
    }

    private fun loadExtras() {
        // Web 接口先等总览：没有结果的分类不用再搜
        if (counts.isEmpty() && apiType == ApiType.Web) return
        listOf(SearchType.User, SearchType.Bangumi, SearchType.Cinema).forEach { type ->
            if (counts[type] != 0) ensure(type)
        }
    }

    private fun load(type: SearchType) {
        val section = section(type)
        val cursor = section.next ?: return
        if (keyword.isEmpty() || section.loading) return
        sections[type] = section.copy(loading = true, error = null)
        val query = filters.toQuery(keyword, type)
        jobs[type] = viewModelScope.launch {
            sections[type] = try {
                section.plus(request { searchRepository.search(query, cursor, apiType) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Search failed: [type=$type, cursor=$cursor] ${e.message}" }
                section.copy(error = e)
            }
        }
    }

    private fun SearchSection.plus(page: SearchPage) = SearchSection(
        items = (items + page.items).distinctBy { it.key },
        total = page.total ?: total,
        next = page.next,
    )

    /** 被风控时（只返回一个凭证）隔一会儿再试，通常就能拿到结果。 */
    private suspend fun <T> request(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        repeat(RISK_CONTROL_RETRIES) {
            try {
                return@withContext block()
            } catch (e: BiliApiException) {
                if (e.vVoucher == null) throw e
                logger.fWarn { "Search request risk controlled, retry later" }
            }
            delay(RISK_CONTROL_DELAY_MS)
        }
        block()
    }

    private companion object {
        const val RISK_CONTROL_RETRIES = 2
        const val RISK_CONTROL_DELAY_MS = 1_000L
    }
}
