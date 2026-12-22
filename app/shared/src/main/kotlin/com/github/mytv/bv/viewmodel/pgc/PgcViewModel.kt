package com.github.mytv.bv.viewmodel.pgc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.aaa1115910.biliapi.entity.CarouselData
import dev.aaa1115910.biliapi.entity.pgc.PgcFeedData
import dev.aaa1115910.biliapi.entity.pgc.PgcItem
import dev.aaa1115910.biliapi.entity.pgc.PgcPageModule
import dev.aaa1115910.biliapi.entity.pgc.PgcType
import dev.aaa1115910.biliapi.repositories.PgcRepository
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.BuildConfig
import com.github.mytv.bv.util.addWithMainContext
import com.github.mytv.bv.util.fDebug
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.fWarn
import com.github.mytv.bv.util.getDisplayName
import com.github.mytv.bv.util.readableMessage
import com.github.mytv.bv.util.toast
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

abstract class PgcViewModel(
    open val pgcRepository: PgcRepository,
    val pgcType: PgcType,
) : ViewModel() {
    private val logger = KotlinLogging.logger("PgcViewModel[$pgcType]")

    /**
     * 轮播图
     */
    val carouselItems = mutableStateListOf<CarouselData.CarouselItem>()

    /**
     * 页面板块（热播榜 / 推荐 / 运营位等），来自分类页的 ssr 数据，不随分页变化
     */
    val pageModules = mutableStateListOf<PgcPageModule>()

    /**
     * 猜你喜欢
     */
    val feedItems = mutableStateListOf<FeedListItem>()

    /**
     * 推荐数据中会穿插排行榜，为了避免出现某一行仅出现单独几个剧集，因此将不满一行的剧集单独存起来
     */
    private val restSubItems = mutableListOf<PgcItem>()

    var updating by mutableStateOf(false)
    var hasNext by mutableStateOf(true)
    private var cursor = 0

    /**
     * 首页 SSR（轮播 + 板块）请求是否已结束，成功或失败都算。
     * 推荐流可能先到，界面要等这个状态变为 true 后才做切分类回顶，
     * 否则先按「热门」回顶，随后插入的轮播 / 板块又会把顶部顶出屏幕。
     */
    var pageLoadFinished by mutableStateOf(false)
        private set

    @Volatile private var updatingCarousel = false

    init {
        loadMore()
        viewModelScope.launch(Dispatchers.IO) {
            updateCarousel()
        }
    }

    /**
     * 加载更多推荐数据
     */
    fun loadMore() {
        if (hasNext) {
            viewModelScope.launch(Dispatchers.IO) {
                updateFeed()
            }
        }
    }

    /**
     * 重新加载所有数据，点击界面顶部 Tab 时使用
     */
    fun reloadAll() {
        logger.fInfo { "Reload all $pgcType data" }
        pageLoadFinished = false
        clearAll()
        viewModelScope.launch(Dispatchers.IO) {
            updateCarousel()
            updateFeed()
        }
    }

    /** 作品更新到哪了，海报角标用。推荐和板块下发时已经记下 */
    fun latestOf(seasonId: Int): String? = pgcRepository.latestOf(seasonId)

    /** 只重试轮播（TV 精选区无数据时用），不影响已加载的推荐流。 */
    fun retryCarousel() {
        if (updatingCarousel) return
        pageLoadFinished = false
        viewModelScope.launch(Dispatchers.IO) { updateCarousel() }
    }

    /**
     * 清理所有数据
     */
    fun clearAll() {
        logger.fInfo { "Clear all data" }
        carouselItems.clear()
        pageModules.clear()
        feedItems.clear()
        restSubItems.clear()
        cursor = 0
        hasNext = true
    }

    /**
     * 更新轮播图与页面板块
     */
    private suspend fun updateCarousel() {
        if (updatingCarousel) return
        updatingCarousel = true
        logger.fInfo { "Updating $pgcType carousel" }
        try {
            runCatching {
                // 由于未知原因，注入的 PgcRepository 可能获取到的对象为 null
                var maxRetry = 10
                while (pgcRepository == null && maxRetry > 0) {
                    delay(10)
                    maxRetry--
                }
                if (BuildConfig.DEBUG && maxRetry != 10) {
                    logger.fWarn { "Retry ${10 - maxRetry} times to get pgcRepository" }
                    withContext(Dispatchers.Main) {
                        "Retry ${10 - maxRetry} times to get pgcRepository($pgcType)".toast(BVApp.context)
                    }
                }

                // 轮播图和板块在同一份 ssr html 里，一次拉掉
                val page = pgcRepository.getPgcPage(pgcType)
                logger.fInfo {
                    "Find $pgcType carousels, size: ${page.carousel.items.size}, " +
                        "page modules: ${page.modules.map { module -> "${module.title}(${module.items.size})" }}"
                }
                // 重试时替换而不是追加，避免重复项
                withContext(Dispatchers.Main) {
                    carouselItems.clear()
                    carouselItems.addAll(page.carousel.items)
                    pageModules.clear()
                    pageModules.addAll(page.modules)
                }
                logger.debug { "carouselItems: $carouselItems" }
            }.onFailure {
                logger.fInfo { "Update $pgcType carousel failed: ${it.stackTraceToString()}" }
                withContext(Dispatchers.Main) {
                    "加载${pgcType.getDisplayName(BVApp.context)}失败：${it.readableMessage()}".toast(BVApp.context)
                }
            }
        } finally {
            pageLoadFinished = true
            updatingCarousel = false
        }
    }

    /**
     * 获取推荐数据
     */
    private suspend fun updateFeed() {
        if (updating) return
        withContext(Dispatchers.Main) { updating = true }
        logger.fInfo { "Update anime feed" }
        try {
            runCatching {
                val pgcFeedData = pgcRepository.getFeed(
                    pgcType = pgcType,
                    cursor = cursor
                )
                cursor = pgcFeedData.cursor
                withContext(Dispatchers.Main) { hasNext = pgcFeedData.hasNext }
                updateFeedItems(pgcFeedData)
            }.onFailure {
                logger.fInfo { "Update $pgcType feeds failed: ${it.stackTraceToString()}" }
            }
        } finally {
            // 被取消（切页面）时也要落下，否则 updating 停在 true，之后再也不会加载。
            // 这里直接写而不 withContext(Main)：协程已取消时切不回主线程，状态会永远停在 true
            updating = false
        }
    }

    /**
     * 对 [updateFeed] 获取到得数据进行二次整理并更新到 feedItems
     */
    private suspend fun updateFeedItems(data: PgcFeedData) {
        logger.fInfo { "update $pgcType feed items: [items: ${data.items.size}, ranks: ${data.ranks.size}]" }
        val epList = mutableStateListOf<PgcItem>()
        epList.addAll(restSubItems)
        epList.addAll(data.items)

        epList.chunked(5).forEach { chunkedVCardList ->
            if (chunkedVCardList.size == 5) {
                feedItems.addWithMainContext(
                    FeedListItem(
                        type = FeedListType.Ep,
                        items = chunkedVCardList
                    )
                )
            } else {
                restSubItems.clear()
                restSubItems.addAll(chunkedVCardList)
            }
        }

        // 接口每一页都会下发排行榜模块，且翻页后会重复下发同一个榜单（标题相同），
        // 只保留第一次出现的那个：否则界面会出现多行同名榜单，
        // 而 LazyColumn 用标题做 key，重复 key 会直接抛 IllegalArgumentException 崩溃
        withContext(Dispatchers.Main) {
            val loadedTitles = feedItems
                .filter { it.type == FeedListType.Rank }
                .mapNotNullTo(mutableSetOf<String>()) { it.rank?.title }
            data.ranks.forEach { rank ->
                if (loadedTitles.add(rank.title)) {
                    feedItems.add(
                        FeedListItem(
                            type = FeedListType.Rank,
                            rank = rank
                        )
                    )
                } else {
                    logger.fDebug { "skip duplicated $pgcType rank: ${rank.title}" }
                }
            }
        }
    }
}

data class FeedListItem(
    val type: FeedListType,
    val items: List<PgcItem>? = emptyList(),
    val rank: PgcFeedData.FeedRank? = null
)

enum class FeedListType {
    Ep, Rank
}