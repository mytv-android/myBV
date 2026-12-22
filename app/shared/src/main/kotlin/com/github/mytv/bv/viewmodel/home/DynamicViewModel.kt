package com.github.mytv.bv.viewmodel.home

import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel
import dev.aaa1115910.biliapi.entity.user.DynamicVideo
import dev.aaa1115910.biliapi.http.entity.AuthFailureException
import dev.aaa1115910.biliapi.http.entity.RiskControlException
import dev.aaa1115910.biliapi.repositories.UserRepository
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.BuildConfig
import com.github.mytv.bv.R
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.addDistinctWithMainContext
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.fWarn
import com.github.mytv.bv.util.toast
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel
import com.github.mytv.bv.repository.UserRepository as BvUserRepository
import com.github.mytv.bv.util.readableMessage

/** 首页「关注」里的视频。动态页在 [DynamicFeedViewModel]。 */
@KoinViewModel
class DynamicViewModel(
    private val bvUserRepository: BvUserRepository,
    private val userRepository: UserRepository
) : ViewModel() {
    companion object {
        private val logger = KotlinLogging.logger {}

        /** 动态分页接口失败后的总尝试次数（含首次）。 */
        private const val DYNAMIC_PAGE_MAX_ATTEMPTS = 2

        /**
         * -352（风控/限流）时的总尝试次数。多半是突发限流，多缓一两次往往就放行了，
         * 所以比普通错误多试一次。
         */
        private const val DYNAMIC_PAGE_RISK_ATTEMPTS = 3

        /** 两次动态分页请求之间的间隔：-352 多半是突发限流，缓一下再试就有了。 */
        private const val DYNAMIC_PAGE_RETRY_DELAY_MS = 1000L
    }

    val dynamicVideoList = mutableStateListOf<DynamicVideo>()

    private var currentVideoPage = 0
    var loadingVideo = false
    var videoHasMore = true
    private var videoHistoryOffset: String? = null
    private var videoUpdateBaseline: String? = null

    val isLogin get() = bvUserRepository.isLogin

    init {
        println("=====init DynamicViewModel")
    }

    suspend fun loadMoreVideo() {
        if (!loadingVideo) loadVideoData()
    }

    /**
     * 执行一次动态分页请求，失败后重试一次，仍失败才抛出最后一次的异常。
     *
     * 动态接口偶发 -352 风控或超时，第二次常常就成功了。第一次失败就弹提示的话，
     * 用户看到的就是「动态已经在眼前，却提示加载动态失败」。
     */
    private suspend fun <T> withDynamicPageRetry(request: suspend () -> T): T {
        var lastError: Throwable? = null
        var retryDelayMs = DYNAMIC_PAGE_RETRY_DELAY_MS
        var attempt = 0
        while (true) {
            attempt++
            try {
                return request()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                logger.fInfo {
                    "Dynamic page request failed [attempt=$attempt]: ${e.message}"
                }
                // 登录态问题重试没有意义，直接失败
                if (e is AuthFailureException) break
                // 限流多试一次、也多缓一会儿：-352 的封锁窗口比普通错误的恢复时间长
                val maxAttempts =
                    if (e is RiskControlException) DYNAMIC_PAGE_RISK_ATTEMPTS else DYNAMIC_PAGE_MAX_ATTEMPTS
                retryDelayMs =
                    if (e is RiskControlException) DYNAMIC_PAGE_RETRY_DELAY_MS * 2 else DYNAMIC_PAGE_RETRY_DELAY_MS
                if (attempt >= maxAttempts) break
            }
            delay(retryDelayMs)
        }
        throw lastError ?: IllegalStateException("dynamic page request failed")
    }

    private suspend fun loadVideoData() {
        if (!videoHasMore || !bvUserRepository.isLogin) return
        loadingVideo = true
        logger.fInfo { "Load more dynamic videos [apiType=${Prefs.apiType}, offset=$videoHistoryOffset, page=${currentVideoPage + 1}]" }
        val nextPage = currentVideoPage + 1
        try {
            runCatching {
                val dynamicVideoData = withDynamicPageRetry {
                    userRepository.getDynamicVideos(
                        page = nextPage,
                        offset = videoHistoryOffset ?: "",
                        updateBaseline = videoUpdateBaseline ?: "",
                        preferApiType = Prefs.apiType
                    )
                }
                currentVideoPage = nextPage
                dynamicVideoList.addDistinctWithMainContext(dynamicVideoData.videos) { it.aid }
                videoHistoryOffset = dynamicVideoData.historyOffset
                videoUpdateBaseline = dynamicVideoData.updateBaseline
                videoHasMore = dynamicVideoData.hasMore

                logger.fInfo { "Load dynamic video list page: ${currentVideoPage},size: ${dynamicVideoData.videos.size}" }
                val avList = dynamicVideoData.videos.map {
                    it.aid
                }
                logger.fInfo { "Load dynamic video size: ${avList.size}" }
                logger.info { "Load dynamic video list ${avList}}" }
            }.onFailure {
                // 取消不是失败，别拿它弹错误提示
                if (it is CancellationException) throw it
                logger.fWarn { "Load dynamic video list failed: ${it.stackTraceToString()}" }
                when (it) {
                    is AuthFailureException -> {
                        withContext(Dispatchers.Main) {
                            BVApp.context.getString(R.string.exception_auth_failure)
                                .toast(BVApp.context)
                        }
                        logger.fInfo { "User auth failure" }
                        if (!BuildConfig.DEBUG) bvUserRepository.logout()
                    }

                    is RiskControlException -> {
                        // 首页那一行已经有视频：这一页失败不影响眼前的内容，别再弹提示
                        if (dynamicVideoList.isNotEmpty()) return@onFailure
                        withContext(Dispatchers.Main) {
                            "动态被风控拦截，请稍后重试".toast(BVApp.context)
                        }
                    }

                    else -> {
                        // 首页那一行已经有视频：这一页失败不影响眼前的内容，别再弹提示
                        if (dynamicVideoList.isNotEmpty()) return@onFailure
                        withContext(Dispatchers.Main) {
                            "加载动态失败：${it.readableMessage()}".toast(BVApp.context)
                        }
                    }
                }
            }
        } finally {
            // 不管成功失败还是被取消，loading 都要落下：停在 true 会让页面永远转圈
            loadingVideo = false
        }
    }

    fun clearVideoData() {
        dynamicVideoList.clear()
        currentVideoPage = 0
        loadingVideo = false
        videoHasMore = true
        videoHistoryOffset = null
    }
}
