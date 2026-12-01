package com.github.mytv.bv.repository

import dev.aaa1115910.biliapi.entity.ApiType
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.R
import com.github.mytv.bv.player.AbstractVideoPlayer
import com.github.mytv.bv.util.CdnSpeedTester
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fInfo
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single

/**
 * 起播 CDN 选源与播放器自动切候选的接入点。
 *
 * [com.github.mytv.bv.viewmodel.VideoPlayerV3ViewModel] 已通过 [play] 接入：拿到完整候选列表后，
 * 按设置测速排序，再交给播放器起播；播放失败 / 频繁缓冲时由播放器内部切到下一个候选。
 * 其他调用方也可只取 [order] 的结果自行起播：
 * ```
 * val candidates = playbackCdnController.order(streams.videoUrls, streams.audioUrls, ua, referer)
 * videoPlayer.playUrl(candidates.videoUrls, candidates.audioUrls)
 * videoPlayer.prepare()
 * ```
 *
 * 行为：
 * - [Prefs.autoSelectCdn]（默认关闭）打开且候选 > 1 时，用 [CdnSpeedTester] 测速后排序；
 *   关闭、候选不足或测速全部失败时保持 [com.github.mytv.bv.repository.PlayUrlResolver] 给出的顺序
 *   （官方 CDN 优先）；
 * - 无论是否测速，都会把完整候选列表交给播放器；[Prefs.enableCdnFailover]（默认开启）控制
 *   播放失败/频繁缓冲时是否自动切下一个地址（切换逻辑在播放器内部，见 ExoMediaPlayer）。
 */
@Single
class PlaybackCdnController {
    companion object {
        private val logger = KotlinLogging.logger("PlaybackCdnController")
    }

    /** 起播候选地址（首个为本次实际起播地址） */
    data class Candidates(
        val videoUrls: List<String>,
        val audioUrls: List<String>
    ) {
        val videoUrl: String? get() = videoUrls.firstOrNull()
        val audioUrl: String? get() = audioUrls.firstOrNull()
    }

    /**
     * 按设置对候选地址排序。挂起函数，内部切 IO，不阻塞主线程。
     *
     * @param userAgent 与播放请求一致的 UA；[userAgent] 与 [referer] 都为 null 时按当前
     *   [Prefs.apiType] 取与播放器相同的默认值
     * @param referer 与播放请求一致的 Referer
     */
    suspend fun order(
        videoUrls: List<String>,
        audioUrls: List<String>,
        userAgent: String? = null,
        referer: String? = null
    ): Candidates = withContext(Dispatchers.IO) {
        val videoCandidates = videoUrls.filter { it.isNotBlank() }.distinct()
        val audioCandidates = audioUrls.filter { it.isNotBlank() }.distinct()
        if (!Prefs.autoSelectCdn || (videoCandidates.size <= 1 && audioCandidates.size <= 1)) {
            return@withContext Candidates(videoCandidates, audioCandidates)
        }

        val (ua, ref) = resolveHeaders(userAgent, referer)
        logger.fInfo {
            "Auto select CDN: video=${videoCandidates.size}, audio=${audioCandidates.size}, apiType=${Prefs.apiType}"
        }
        Candidates(
            videoUrls = CdnSpeedTester.rank(videoCandidates, ua, ref),
            audioUrls = CdnSpeedTester.rank(audioCandidates, ua, ref)
        )
    }

    /**
     * 起播：按设置测速排序后把候选列表交给播放器并 prepare（内部切主线程）。
     * 调用方无需再调用 `playUrl` / `prepare`。
     */
    suspend fun play(
        player: AbstractVideoPlayer,
        videoUrls: List<String>,
        audioUrls: List<String>,
        userAgent: String? = null,
        referer: String? = null
    ) {
        val candidates = order(videoUrls, audioUrls, userAgent, referer)
        val failoverEnabled = withContext(Dispatchers.IO) { Prefs.enableCdnFailover }
        withContext(Dispatchers.Main) {
            player.setCdnFailoverEnabled(failoverEnabled)
            player.playUrl(candidates.videoUrls, candidates.audioUrls)
            player.prepare()
        }
    }

    /** 未显式传入请求头时，回退到与 ExoMediaPlayer 播放请求一致的 UA / Referer */
    private fun resolveHeaders(userAgent: String?, referer: String?): Pair<String?, String?> {
        if (userAgent != null || referer != null) return userAgent to referer
        val context = BVApp.context
        return when (Prefs.apiType) {
            ApiType.Web -> context.getString(R.string.video_player_user_agent_http) to
                context.getString(R.string.video_player_referer)

            ApiType.App -> context.getString(R.string.video_player_user_agent_client) to null
        }
    }
}
