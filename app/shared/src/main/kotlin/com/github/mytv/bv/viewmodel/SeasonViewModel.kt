package com.github.mytv.bv.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.entity.proxy.ProxyArea
import com.github.mytv.bv.repository.SeasonFollowStore
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fInfo
import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.entity.season.SeasonFollowState
import dev.aaa1115910.biliapi.entity.video.season.SeasonDetail
import dev.aaa1115910.biliapi.repositories.PgcSeasonRepository
import dev.aaa1115910.biliapi.repositories.SeasonExtra
import dev.aaa1115910.biliapi.repositories.SeasonUserStatus
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 作品页：剧集、评分和播放数、追番状态、能不能看。 */
@KoinViewModel
class SeasonViewModel(
    private val repository: PgcSeasonRepository,
    private val followStore: SeasonFollowStore,
) : ViewModel() {
    private companion object {
        val logger = KotlinLogging.logger {}
    }

    var seasonId by mutableStateOf<Int?>(null)
    var epId by mutableStateOf<Int?>(null)
    var proxyArea by mutableStateOf(ProxyArea.MainLand)

    var seasonData by mutableStateOf<SeasonDetail?>(null)
        private set

    /** 各集的角标（会员、预告、限免），按 epId 查 */
    var badges by mutableStateOf<Map<Int, String>>(emptyMap())
        private set

    /** 评分、播放数、点评入口，读不到时为 null */
    var extra by mutableStateOf<SeasonExtra?>(null)
        private set
    var userStatus by mutableStateOf<SeasonUserStatus?>(null)
        private set
    var lastPlayProgress by mutableStateOf<SeasonDetail.UserStatus.Progress?>(null)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set

    private var extraJob: Job? = null

    /** 还不知道追没追时为 null */
    val follow: SeasonFollowState? get() = seasonData?.let { followStore.stateOf(it.seasonId) }

    suspend fun updateSeasonData() {
        error = null
        try {
            val page = withContext(Dispatchers.IO) {
                repository.getPage(
                    epId = epId,
                    seasonId = seasonId,
                    preferApiType = if (proxyArea != ProxyArea.MainLand) ApiType.App else Prefs.apiType,
                )
            }
            val data = page.detail
            if (seasonData?.seasonId != data.seasonId) {
                extra = null
                userStatus = null
            }
            badges = page.badges
            seasonData = data
            lastPlayProgress = data.userStatus.progress
            // 换过账号的话，先清掉上一个账号的
            followStore.sync()
            followStore.put(data.seasonId, SeasonFollowState(followed = data.userStatus.follow))
            loadExtras(data.seasonId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
            logger.fInfo { "Get season info failed: ${e.stackTraceToString()}" }
        }
    }

    private fun loadExtras(seasonId: Int) {
        extraJob?.cancel()
        extraJob = viewModelScope.launch {
            launch {
                extra = readOrNull("extra") { repository.getExtra(seasonId) }
            }
            launch {
                val status = readOrNull("user status") { repository.getUserStatus(seasonId) } ?: return@launch
                userStatus = status
                followStore.put(seasonId, status.follow)
            }
        }
    }

    /** 从播放页回来，看到哪里变了 */
    suspend fun updateLastPlayProgress() {
        val seasonId = seasonData?.seasonId ?: return
        if (followStore.sync() == 0L) return
        // 播放记录刚交上去，马上读还是旧的
        delay(200)
        val status = readOrNull("progress") { repository.getUserStatus(seasonId) } ?: return
        userStatus = status
        status.progress?.let { lastPlayProgress = it }
        followStore.put(seasonId, status.follow)
    }

    /** 这几项缺了页面照样能用，读不到就算了 */
    private suspend fun <T> readOrNull(what: String, block: suspend () -> T?): T? = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.fInfo { "Get season $what failed: ${e.message}" }
        null
    }
}
