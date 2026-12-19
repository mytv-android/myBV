package com.github.mytv.bv.puremode

import com.github.mytv.bv.BVApp
import com.github.mytv.bv.R
import com.github.mytv.bv.repository.UserRepository as BvUserRepository
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fInfo
import dev.aaa1115910.biliapi.entity.video.VideoDetail
import dev.aaa1115910.biliapi.repositories.VideoDetailRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.Flow
import org.koin.core.annotation.Single

/**
 * 纯净模式的状态与拦截。规则见 [PureModePolicy]，已关注名单见 [FollowedUpRepository]。
 *
 * 拦截分两层：界面层隐藏以陌生内容为主的入口（推荐 / 热门 / 分区 / 刷刷 / 影视 / 搜索视频 …），
 * 这里的 [requireVideoAllowed] 是兜底——深链、桌面小组件、电视桌面频道都能绕过界面直达播放，
 * 所以详情页和播放页取数时都要过这一道。PGC 内容没有 UP 主可核对，纯净模式下一律拦截。
 *
 * 开关受用户锁保护：开启要求当前账号设有用户锁，那把锁就是纯净模式的密码（[guardLock]）；
 * 关闭、退出或删除守护账号（[guardUid]）都要输入它。验证在界面层完成，这里只落盘。
 */
@Single
class PureModeRepository(
    private val followedUps: FollowedUpRepository,
    private val videoDetailRepository: VideoDetailRepository,
    private val userRepository: BvUserRepository,
) {
    companion object {
        private val logger = KotlinLogging.logger { }
        private const val OWNER_CACHE_LIMIT = 500

        /** aid → 作者 mid；同一个合集连播时各集不必重复取详情。访问时持有它自己的监视器。 */
        private val ownerMids = LinkedHashMap<Long, Long>(64, 0.75f, true)
    }

    /** 纯净模式是否开启；与 [Prefs.pureMode] 同步，读取不阻塞。 */
    @Volatile
    var enabled: Boolean = Prefs.pureMode
        private set

    /** 与 [enabled] 同步的开关流，界面订阅用。 */
    val enabledFlow: Flow<Boolean> get() = Prefs.pureModeFlow

    /** 守护账号的 uid：退出或删除这个账号，都要先验证 [guardLock]。 */
    @Volatile
    var guardUid: Long = Prefs.pureModeGuardUid
        private set

    /**
     * 纯净模式的密码 = 开启时守护账号的用户锁。单独存一份，不以账号记录为准：
     * 登录态失效被自动退出会连账号记录和锁一起删掉，之后重新登录的记录没有锁，
     * 那样就能「重新设一把锁」绕过去。
     */
    @Volatile
    var guardLock: String = Prefs.pureModeGuardLock
        private set

    fun allowsVideo(ownerMid: Long?): Boolean =
        PureModePolicy.allowsVideo(enabled, followedUps.snapshot, ownerMid)

    /** [uid] 是否就是守护账号。 */
    fun isGuardUser(uid: Long): Boolean = enabled && uid > 0 && uid == guardUid

    /**
     * 纯净模式下这条视频详情为什么不能看；可以看（或纯净模式未开启）时为 null。
     * 走 [FollowedUpRepository.isFollowed] 而不是直接查名单：名单刚被清空（刚启动、刚登录、
     * 换号）时已关注的 UP 主也会被误拦。
     */
    suspend fun blockReason(detail: VideoDetail): String? {
        if (!enabled) return null
        // 跳转到番剧剧集的稿件属于 PGC，没有 UP 主
        if (detail.redirectToEp) return blockedPgcMessage()
        return if (followedUps.isFollowed(detail.author.mid)) null else blockedVideoMessage()
    }

    /**
     * 开启纯净模式：守护账号 = 当前账号，密码 = 它当前的用户锁 [lock]。
     * 调用方已确认当前账号已登录且设有用户锁。
     */
    fun enable(lock: String) {
        val uid = userRepository.uid
        // 先记守护账号和密码再开开关：纯净模式不会处于「已开启但没有密码」的状态
        Prefs.pureModeGuardUid = uid
        Prefs.pureModeGuardLock = lock
        Prefs.pureMode = true
        guardUid = uid
        guardLock = lock
        enabled = true
        followedUps.ensureLoaded()
        logger.fInfo { "Pure mode enabled, guard uid $uid" }
    }

    fun disable() {
        Prefs.pureMode = false
        enabled = false
        logger.fInfo { "Pure mode disabled" }
    }

    /**
     * 守护账号的用户锁被修改之后调用（修改本身要先输对旧锁），纯净模式的密码跟着换。
     * 只有 [oldLock] 就是当前密码时才跟：账号记录丢了以后重新设的锁没有验证过它，不算。
     */
    fun onGuardLockChanged(oldLock: String, newLock: String) {
        if (!enabled || newLock.isBlank() || oldLock != guardLock) return
        Prefs.pureModeGuardLock = newLock
        guardLock = newLock
    }

    /**
     * 播放兜底：纯净模式下确认 [aid] 是已关注 UP 主的视频，否则抛 [PureModeBlockedException]。
     * 详情页、播放页、深链、小组件和电视桌面频道的播放最终都经过这里或
     * `VideoDetailViewModel.loadDetail`；判定依赖的详情请求失败时原样抛出，同样不会起播。
     */
    suspend fun requireVideoAllowed(aid: Long) {
        if (!enabled) return
        followedUps.awaitLoaded()
        val ownerMid = ownerMidOf(aid) ?: throw PureModeBlockedException(blockedPgcMessage())
        requireFollowed(aid, ownerMid)
    }

    /** 直播间兜底：纯净模式下只放行已关注主播的直播间。 */
    suspend fun requireLiveAllowed(uid: Long) {
        if (!enabled) return
        requireFollowed(uid, uid)
    }

    private suspend fun requireFollowed(targetId: Long, ownerMid: Long) {
        if (followedUps.isFollowed(ownerMid)) return
        logger.fInfo { "Pure mode blocked $targetId: owner $ownerMid not followed" }
        throw PureModeBlockedException(blockedVideoMessage())
    }

    /** 视频作者；属于 PGC（跳转到番剧剧集的稿件）时为 null。 */
    private suspend fun ownerMidOf(aid: Long): Long? {
        synchronized(ownerMids) { ownerMids[aid] }?.let { return it }
        val detail = videoDetailRepository.getVideoDetail(aid = aid, preferApiType = Prefs.apiType)
        if (detail.redirectToEp) return null
        val mid = detail.author.mid
        synchronized(ownerMids) {
            ownerMids[aid] = mid
            if (ownerMids.size > OWNER_CACHE_LIMIT) {
                val eldest = ownerMids.entries.iterator()
                if (eldest.hasNext()) {
                    eldest.next()
                    eldest.remove()
                }
            }
        }
        return mid
    }

    fun blockedVideoMessage(): String = BVApp.context.getString(R.string.pure_mode_blocked_video)

    fun blockedPgcMessage(): String = BVApp.context.getString(R.string.pure_mode_blocked_pgc)
}
