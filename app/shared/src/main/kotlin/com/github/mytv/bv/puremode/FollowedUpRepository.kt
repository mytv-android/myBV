package com.github.mytv.bv.puremode

import com.github.mytv.bv.repository.UserRepository as BvUserRepository
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.fWarn
import dev.aaa1115910.biliapi.repositories.UserRepository as BiliUserRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.annotation.Single
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 当前账号已关注 UP 主的集合（mid），纯净模式的判定依据。
 *
 * 服务端的卡片数据里没有可靠的「我是否关注了 TA」字段，所以判定在本地做：整份关注列表拉一次
 * （[BiliUserRepository.getFollowedUsers] 会分页并发取完）放进 [followed]，并落盘缓存，
 * 断网或冷启动时沿用上次的名单。关注 / 取关成功后由界面层调 [onFollowChanged] 做增量修正。
 *
 * 只在纯净模式下维护名单：其余时候不拉列表，也不占网络。
 */
@Single
class FollowedUpRepository(
    private val biliUserRepository: BiliUserRepository,
    private val userRepository: BvUserRepository,
) {
    companion object {
        private val logger = KotlinLogging.logger { }

        /** 后台刷新的最短间隔。 */
        private const val REFRESH_INTERVAL_MS = 10 * 60 * 1000L

        /** 播放兜底等名单就绪的上限；超时就用现有名单判定，不在名单里的一律不放行。 */
        private const val AWAIT_TIMEOUT_MS = 12_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()
    private val refreshing = AtomicBoolean(false)

    /** 当前名单属于哪个账号；与登录账号不一致时名单作废，先清空再重新拉。 */
    @Volatile
    private var activeUid: Long = Prefs.uid

    private val _followed = MutableStateFlow(loadCache())

    /** 当前账号已关注 UP 主的 mid 集合。 */
    val followed: StateFlow<Set<Long>> = _followed.asStateFlow()

    /** 当前名单，可能为空或是尚未刷新完的旧数据。只用于列表过滤这类批量判定。 */
    val snapshot: Set<Long> get() = _followed.value

    /** 名单已对当前账号完整拉取过。 */
    @Volatile
    var loaded: Boolean = false
        private set

    @Volatile
    private var loadedAt: Long = 0L

    private fun loadCache(): Set<Long> =
        if (Prefs.followedMidsCacheUid == Prefs.uid) decodeMids(Prefs.followedMidsCache) else emptySet()

    /** 名单属于当前登录账号，且拉取时间在 [REFRESH_INTERVAL_MS] 之内。 */
    private fun isFresh(): Boolean =
        loaded && activeUid == userRepository.uid &&
            System.currentTimeMillis() - loadedAt < REFRESH_INTERVAL_MS

    private fun isCurrent(): Boolean = loaded && activeUid == userRepository.uid

    /** 账号换了之后旧名单不能再用于判定。 */
    private fun dropStale() {
        if (activeUid == userRepository.uid) return
        _followed.value = emptySet()
        loaded = false
        activeUid = userRepository.uid
    }

    /** 后台确保名单可用：纯净模式 + 已登录 + 名单缺失或过期时刷新；重复调用会合并成一次。 */
    fun ensureLoaded() {
        if (!Prefs.pureMode || !userRepository.isLogin) return
        dropStale()
        if (isFresh()) return
        if (!refreshing.compareAndSet(false, true)) return
        scope.launch {
            try {
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load followed users failed: ${e.stackTraceToString()}" }
            } finally {
                refreshing.set(false)
            }
        }
    }

    /** 等名单对当前账号就绪（播放兜底用）。拉取失败或超时时保留现有名单并返回 false。 */
    suspend fun awaitLoaded(): Boolean {
        if (!userRepository.isLogin) return false
        if (isCurrent()) return true
        dropStale()
        return withTimeoutOrNull(AWAIT_TIMEOUT_MS) {
            try {
                refresh()
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Load followed users failed: ${e.stackTraceToString()}" }
                false
            }
        } ?: false
    }

    suspend fun refresh() = refreshMutex.withLock {
        val uid = userRepository.uid
        if (uid <= 0 || !userRepository.isLogin) return@withLock
        // 排队期间别人已经拉过同一账号的名单
        if (isCurrent()) return@withLock
        val mids = biliUserRepository
            .getFollowedUsers(mid = uid, preferApiType = Prefs.apiType)
            .map { it.mid }
            .toSet()
        activeUid = uid
        _followed.value = mids
        loaded = true
        loadedAt = System.currentTimeMillis()
        persist()
        logger.fInfo { "Loaded ${mids.size} followed users for uid $uid" }
    }

    /**
     * 单个 UP 主是否已关注。在名单里直接算已关注；不在名单里时名单可能过期
     * （例如刚在别的设备上关注），向接口确认一次并写回名单。
     * 未登录或接口失败一律按未关注处理——纯净模式宁可漏放。
     */
    suspend fun isFollowed(mid: Long): Boolean {
        if (mid <= 0) return false
        if (mid in snapshot) return true
        if (!userRepository.isLogin) return false
        val confirmed = try {
            biliUserRepository.checkIsFollowing(mid, Prefs.apiType)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.fWarn { "Check following $mid failed: ${e.stackTraceToString()}" }
            null
        } ?: return false
        if (confirmed) onFollowChanged(mid, true)
        return confirmed
    }

    /** 关注 / 取关成功后同步名单（关注按钮在界面层，各自调用）。 */
    fun onFollowChanged(mid: Long, followed: Boolean) {
        if (mid <= 0 || !Prefs.pureMode) return
        _followed.value = snapshot.let { if (followed) it + mid else it - mid }
        scope.launch { persist() }
    }

    /** Prefs 的读写是阻塞的，放到 IO 线程。 */
    private suspend fun persist() = withContext(Dispatchers.IO) {
        Prefs.followedMidsCacheUid = activeUid
        Prefs.followedMidsCache = encodeMids(snapshot)
    }
}
