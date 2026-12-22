package com.github.mytv.bv.viewmodel.ugc

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.aaa1115910.biliapi.entity.ugc.UgcItem
import dev.aaa1115910.biliapi.entity.ugc.UgcTypeV2
import dev.aaa1115910.biliapi.entity.ugc.region.UgcFeedPage
import dev.aaa1115910.biliapi.repositories.UgcRepository
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.getDisplayName
import com.github.mytv.bv.util.readableMessage
import com.github.mytv.bv.util.toast
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

abstract class UgcViewModel(
    open val ugcRepository: UgcRepository,
    val ugcType: UgcTypeV2
) : ViewModel() {
    private val logger = KotlinLogging.logger("UgvViewModel[$ugcType]")

    /**
     * UGC数据列表
     */
    val ugcItems = mutableStateListOf<UgcItem>()

    var nextPage by mutableStateOf(UgcFeedPage())
    var hasMore by mutableStateOf(true)
    var updating by mutableStateOf(false)

    /** 首载彻底失败（重试后仍拿不到数据）时为 true，供界面显示「重试」入口。 */
    var loadFailed by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch(Dispatchers.IO) {
            initUgcRegionData()
        }
    }

    private suspend fun initUgcRegionData() {
        // 首载失败就不再跟着 loadMore()：否则失败后会再挂起一次请求，让分区行长时间停在
        // 「失败但还在转圈」的状态，重试按钮出不来。只有首载成功才继续取第二页。
        if (loadUgcRegionData(fromFirstPage = true)) loadMore()
    }

    /**
     * 取一页分区推荐。默认接着 [nextPage] 往后取并追加；[fromFirstPage] 时从第 1 页重新取、
     * 整体替换列表（首载与下拉刷新走这条）。
     *
     * @return true 表示成功拿到数据（调用方可继续 loadMore），false 表示失败或被跳过。
     */
    suspend fun loadUgcRegionData(fromFirstPage: Boolean = false): Boolean {
        if (!hasMore && updating) return false
        updating = true
        logger.fInfo { "load ugc $ugcType region data" }
        var failure: Throwable? = null
        var success = false
        // 失败时回滚页码，刷新才安全：列表是「新数据到达才替换」的，页码若已经被推到第 1 页，
        // 刷新失败后下一次翻页会把第 1 页又追加一遍。
        val pageBefore = nextPage
        val requestPage = if (fromFirstPage) UgcFeedPage() else nextPage
        // 重试总时限的起点：第一次真正发出请求的时刻（拿到信号量许可之后）。
        // 多个分区同时首载只共享 4 个许可，排在后面的分区要等前面几个请求跑完；
        // 把排队时间算进预算，它就恰好拿不到最需要的重试（那个 1ms 的构造阶段竞态）。
        // 单次请求本身的耗时算在内：慢网络上第一次就耗掉大半个 client 超时时，
        // 再叠一次重试就是几十秒转圈，界面迟迟拿不到「重试」入口。
        var firstAttemptAt = 0L
        for (attempt in 1..REGION_LOAD_MAX_ATTEMPTS) {
            val result = runCatching {
                regionLoadLimiter.withPermit {
                    if (attempt == 1) firstAttemptAt = SystemClock.elapsedRealtime()
                    val data = ugcRepository.getRegionFeedRcmd(ugcType, requestPage)
                    ugcItems.clear()
                    ugcItems.addAll(data.items)
                    nextPage = data.nextPage
                }
            }
            if (result.isSuccess) {
                failure = null
                success = true
                break
            }
            failure = result.exceptionOrNull()
            // 协程被取消（离开首页 / 清理 ViewModel）不是加载失败，直接向上抛，别走重试和 toast
            if (failure is CancellationException) throw failure
            logger.fInfo { "load $ugcType data failed (attempt $attempt/$REGION_LOAD_MAX_ATTEMPTS): ${failure?.stackTraceToString()}" }
            if (attempt == REGION_LOAD_MAX_ATTEMPTS) break
            if (SystemClock.elapsedRealtime() - firstAttemptAt >= REGION_LOAD_TOTAL_BUDGET_MS) break
            delay(REGION_LOAD_RETRY_DELAY_MS)
        }
        if (success) {
            loadFailed = false
            hasMore = true
        } else {
            loadFailed = true
            nextPage = pageBefore
            // 只有真的空屏才停掉翻页。刷新失败时旧列表还在，置 false 会让手机/平板/折叠网格的
            // 无限滚动彻底停摆——那些布局没有失败态 UI，loadFailed 只有电视版会消费。
            if (ugcItems.isEmpty()) hasMore = false
            withContext(Dispatchers.Main) {
                "加载${ugcType.getDisplayName(BVApp.context)}分区失败：${failure?.readableMessage().orEmpty()}".toast(BVApp.context)
            }
        }
        updating = false
        return success
    }

    fun reloadAll() {
        logger.fInfo { "reload all $ugcType data" }
        // 同步置 updating：否则从 loadFailed=false 到 IO 上 updating=true 之间有一帧空窗，
        // 那一帧分区行会整行消失再闪回（标题也没了），焦点也跟着抖。
        updating = true
        loadFailed = false
        viewModelScope.launch(Dispatchers.IO) {
            // hasMore 也要在这里置回去：上一次失败会把它置 false，而 loadUgcRegionData 开头的
            // `!hasMore && updating` 守卫会直接跳过，重试就变成空操作。
            nextPage = UgcFeedPage()
            hasMore = true
            ugcItems.clear()
            initUgcRegionData()
        }
    }

    suspend fun loadMore() {
        if (!hasMore && updating) return
        updating = true
        runCatching {
            regionLoadLimiter.withPermit {
                val data = ugcRepository.getRegionFeedRcmd(ugcType, nextPage)
                ugcItems.addAll(data.items)
                nextPage = data.nextPage
                hasMore = data.items.isNotEmpty()
            }
        }.onFailure {
            // 取消（清理 ViewModel / 离开首页）不是失败：别再 toast，也别让 updating 卡住
            if (it is CancellationException) throw it
            logger.fInfo { "load more $ugcType data failed: ${it.stackTraceToString()}" }
            withContext(Dispatchers.Main) {
                "加载更多${ugcType.getDisplayName(BVApp.context)}视频失败：${it.readableMessage()}".toast(BVApp.context)
            }
        }
        updating = false
    }

    companion object {
        /**
         * 进程级分区 feed 并发闸门：把分区推荐的并发请求压到 [REGION_LOAD_CONCURRENCY] 路，
         * 既错峰同时存在的多个分区首载（避开共享 client 首次初始化竞态），也避免同发触发 B 站风控。
         * 电视首页推荐页固定 5 行分区、分区页是 31 行的 LazyColumn（只组合可见 + 快速翻页预取），
         * 手机/平板/折叠同一时刻只有一个分区，所以这里要挡的是「好几个分区同时首次加载」。
         * 所有 UgcViewModel 实例共享同一个信号量。
         */
        private val regionLoadLimiter = Semaphore(REGION_LOAD_CONCURRENCY)

        /**
         * 首载重试次数（不含第一次）。共享 client 自带 `HttpRequestRetry(maxRetries = 2)`，
         * 且它的重试带指数退避（约 1s、2s）——也就是说一次 app 调用本身已经自带几秒的自愈时间，
         * 最坏还可能是 3 个 HTTP 请求。app 层再叠一层只是兜底，叠深了主要是在放大打向风控网关的
         * 请求数，所以只再试一次。
         */
        private const val REGION_LOAD_CONCURRENCY = 4
        private const val REGION_LOAD_MAX_ATTEMPTS = 2
        private const val REGION_LOAD_RETRY_DELAY_MS = 800L

        /**
         * 首载重试的总时限，从第一次真正发出请求起算（等信号量许可的排队时间不计，
         * 单次请求耗时计）。快失败（如冷启动那 1ms 的竞态 NPE）会在窗口内重试到成功；
         * 一旦第一次尝试已经耗掉这么久（多半是超时/断网），就不再重试，让界面尽快给出
         * 「重试」入口。单次请求本身仍由 client 的超时兜底，不会被这个值提前打断。
         */
        private const val REGION_LOAD_TOTAL_BUDGET_MS = 5_000L
    }
}
