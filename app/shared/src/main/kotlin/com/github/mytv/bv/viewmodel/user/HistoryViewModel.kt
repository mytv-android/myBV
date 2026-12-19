package com.github.mytv.bv.viewmodel.user

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.aaa1115910.biliapi.entity.user.HistoryItemType
import dev.aaa1115910.biliapi.http.entity.AuthFailureException
import dev.aaa1115910.biliapi.repositories.HistoryRepository
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.BuildConfig
import com.github.mytv.bv.R
import com.github.mytv.bv.entity.carddata.VideoCardData
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.addWithMainContext
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.fWarn
import com.github.mytv.bv.util.formatHourMinSec
import com.github.mytv.bv.util.toast
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

@KoinViewModel
class HistoryViewModel(
    private val userRepository: UserRepository,
    private val historyRepository: HistoryRepository,
    private val pureModeRepository: PureModeRepository
) : ViewModel() {
    companion object {
        private val logger = KotlinLogging.logger { }

        /** 纯净模式下最多连取几页：过滤后一条不剩的页不算「已展示」，但也不能无限取下去。 */
        private const val MAX_EMPTY_PAGES = 5
    }

    var histories = mutableStateListOf<VideoCardData>()
    var noMore by mutableStateOf(false)

    private var cursor = 0L
    var updating by mutableStateOf(false)
    var deleting by mutableStateOf(false)
        private set

    fun update() {
        viewModelScope.launch(Dispatchers.IO) {
            updateHistories()
        }
    }

    private suspend fun updateHistories(context: Context = BVApp.context) {
        if (updating || noMore) return
        logger.fInfo { "Updating histories with params [cursor=$cursor, apiType=${Prefs.apiType}]" }
        updating = true
        runCatching {
            var emptyPages = 0
            while (true) {
                val data = historyRepository.getHistories(
                    cursor = cursor,
                    preferApiType = Prefs.apiType
                )
                var shown = 0

                data.data.forEach { historyItem ->
                    // 纯净模式：只留已关注 UP 主的视频，番剧 / 影视的历史一并去掉
                    val ownerMid = historyItem.authorMid.takeIf { historyItem.type == HistoryItemType.Archive }
                    if (!pureModeRepository.allowsVideo(ownerMid)) return@forEach
                    shown++
                    histories.addWithMainContext(
                        VideoCardData(
                            avid = historyItem.oid,
                            title = historyItem.title,
                            cover = historyItem.cover,
                            upName = historyItem.author,
                            upMid = ownerMid,
                            timeString = if (historyItem.progress == -1) context.getString(R.string.play_time_finish)
                            else context.getString(
                                R.string.play_time_history,
                                (historyItem.progress * 1000L).formatHourMinSec(),
                                (historyItem.duration * 1000L).formatHourMinSec()
                            ),
                            historyBusiness = when (historyItem.type) {
                                HistoryItemType.Archive -> "archive"
                                HistoryItemType.Pgc -> "pgc"
                                HistoryItemType.Unknown -> null
                            },
                            historyKid = historyItem.kid
                        )
                    )
                }
                //update cursor
                cursor = data.cursor
                logger.fInfo { "Update history cursor: [cursor=$cursor]" }
                if (cursor == 0L) {
                    withContext(Dispatchers.Main) { noMore = true }
                    logger.fInfo { "No more history" }
                    break
                }
                // 纯净模式过滤后这一页一条不剩：只要还有下一页就接着取，
                // 否则列表为空时界面不会触发「加载更多」，看起来就像没有历史
                if (shown > 0 || !pureModeRepository.enabled || ++emptyPages >= MAX_EMPTY_PAGES) break
            }
            logger.fInfo { "Update histories success" }
        }.onFailure {
            logger.fWarn { "Update histories failed: ${it.stackTraceToString()}" }
            when (it) {
                is AuthFailureException -> {
                    withContext(Dispatchers.Main) {
                        BVApp.context.getString(R.string.exception_auth_failure)
                            .toast(BVApp.context)
                    }
                    logger.fInfo { "User auth failure" }
                    if (!BuildConfig.DEBUG) userRepository.logout()
                }

                else -> {}
            }
        }
        updating = false
    }

    fun deleteHistory(business: String?, kid: Long?) {
        if (deleting || business == null || kid == null) return
        deleting = true
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                historyRepository.deleteHistory(
                    business = business,
                    kid = kid,
                    preferApiType = Prefs.apiType
                )
            }.onSuccess {
                withContext(Dispatchers.Main) {
                    histories.removeAll { it.historyBusiness == business && it.historyKid == kid }
                }
                logger.fInfo { "Delete history success: business=$business, kid=$kid" }
                withContext(Dispatchers.Main) {
                    BVApp.context.getString(R.string.history_delete_success)
                        .toast(BVApp.context)
                }
            }.onFailure {
                logger.fWarn { "Delete history failed: ${it.stackTraceToString()}" }
                withContext(Dispatchers.Main) {
                    BVApp.context.getString(R.string.history_delete_failed)
                        .toast(BVApp.context)
                }
            }
            withContext(Dispatchers.Main) {
                deleting = false
            }
        }
    }

    fun clearHistory() {
        if (deleting) return
        deleting = true
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                historyRepository.clearHistory(
                    preferApiType = Prefs.apiType
                )
            }.onSuccess {
                withContext(Dispatchers.Main) {
                    histories.clear()
                    cursor = 0L
                    noMore = false
                }
                logger.fInfo { "Clear history success" }
                withContext(Dispatchers.Main) {
                    BVApp.context.getString(R.string.history_clear_success)
                        .toast(BVApp.context)
                }
            }.onFailure {
                logger.fWarn { "Clear history failed: ${it.stackTraceToString()}" }
                withContext(Dispatchers.Main) {
                    BVApp.context.getString(R.string.history_clear_failed)
                        .toast(BVApp.context)
                }
            }
            withContext(Dispatchers.Main) {
                deleting = false
            }
        }
    }
}