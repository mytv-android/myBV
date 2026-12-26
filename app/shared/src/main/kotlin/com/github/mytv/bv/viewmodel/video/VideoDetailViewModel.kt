package com.github.mytv.bv.viewmodel.video

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import dev.aaa1115910.biliapi.entity.video.VideoDetail
import dev.aaa1115910.biliapi.repositories.VideoDetailRepository
import com.github.mytv.bv.entity.carddata.VideoCardData
import com.github.mytv.bv.player.entity.VideoListItem
import com.github.mytv.bv.player.entity.VideoListInteractiveNode
import com.github.mytv.bv.player.entity.VideoListPart
import com.github.mytv.bv.player.entity.VideoListUgcEpisode
import com.github.mytv.bv.player.entity.VideoListUgcEpisodeTitle
import com.github.mytv.bv.puremode.PureModeBlockedException
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.repository.VideoInfoRepository
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.swapListWithMainContext
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

@KoinViewModel
class VideoDetailViewModel(
    private val videoDetailRepository: VideoDetailRepository,
    private val videoInfoRepository: VideoInfoRepository,
    private val pureModeRepository: PureModeRepository
) : ViewModel() {
    private val logger = KotlinLogging.logger { }
    var state by mutableStateOf(VideoInfoState.Loading)
    var videoDetail: VideoDetail? by mutableStateOf(null)

    /** 最近一次加载被纯净模式拦截（作者未关注，或属于 PGC）；界面据此显示拦截页而不是「重试」。 */
    var blocked by mutableStateOf(false)
        private set

    var relatedVideos = mutableStateListOf<VideoCardData>()

    /**
     * 加载视频详情并写入 [videoDetail]。
     *
     * @param syncVideoList 是否用这条视频的详情重建播放器的选集列表；详情页跟着播放器切到合集里的
     * 另一个视频时传 false：选集列表已经是播放器在用的那一份（含合集所在分组），不能再被覆盖。
     */
    suspend fun loadDetail(aid: Long, fromPgcSeason: Boolean = false, syncVideoList: Boolean = true) {
        logger.fInfo { "Load detail: [avid=$aid, preferApiType=${Prefs.apiType.name}]" }
        state = VideoInfoState.Loading
        blocked = false
        runCatching {
            val videoDetailData = videoDetailRepository.getVideoDetail(
                aid = aid,
                preferApiType = Prefs.apiType
            )
            // 纯净模式：只放行已关注 UP 主的普通视频。判定通过之前不能把详情写进 videoDetail，
            // 手机 / 平板的内嵌播放器就是靠它起播的
            pureModeRepository.blockReason(videoDetailData)?.let { throw PureModeBlockedException(it) }
            withContext(Dispatchers.Main) { videoDetail = videoDetailData }
            if (!fromPgcSeason && syncVideoList) updateVideoList(aid)
        }.onFailure {
            // 拦截时清掉上一条视频的详情，界面才不会停在旧页面上
            if (it is PureModeBlockedException) withContext(Dispatchers.Main) {
                videoDetail = null
                blocked = true
            }
            state = VideoInfoState.Error
            logger.fInfo { "Load video av$aid failed: ${it.stackTraceToString()}" }
        }.onSuccess {
            state = VideoInfoState.Success
            logger.fInfo { "Load video av$aid success" }

            // 纯净模式不展示相关推荐：那都是陌生 UP 主的视频
            if (!pureModeRepository.enabled) updateRelatedVideos()
        }.getOrThrow()
    }

    suspend fun loadDetailOnlyUpdateHistory(aid: Long) {
        logger.fInfo { "Load detail only update history: [avid=$aid, preferApiType=${Prefs.apiType.name}]" }
        runCatching {
            val historyData = videoDetailRepository.getVideoDetail(
                aid = aid,
                preferApiType = Prefs.apiType
            ).history
            withContext(Dispatchers.Main) { videoDetail?.history = historyData }
        }.onFailure {
            logger.fInfo { "Load video av$aid only update history failed: ${it.stackTraceToString()}" }
        }.onSuccess {
            logger.fInfo { "Load video av$aid only update history success: ${videoDetail?.history}" }
        }
    }

    private suspend fun updateRelatedVideos() {
        logger.fInfo { "Start update relate video" }
        val relateVideoCardDataList = videoDetail?.relatedVideos?.map {
            VideoCardData(
                avid = it.aid,
                title = it.title,
                cover = it.cover,
                upName = it.author?.name ?: "",
                time = it.duration * 1000L,
                play = it.view,
                danmaku = it.danmaku,
                jumpToSeason = it.jumpToSeason,
                epId = it.epid
            )
        } ?: emptyList()
        relatedVideos.swapListWithMainContext(relateVideoCardDataList)
        logger.fInfo { "Update ${relateVideoCardDataList.size} relate videos" }
    }

    /** 详情加载后同步互动视频上下文（graph_version），非互动视频清掉残留 */
    private fun syncInteractivePlaybackContext() {
        val detail = videoDetail
        if (
            detail != null &&
            detail.isInteractive &&
            detail.bvid.isNotBlank() &&
            detail.interactiveGraphVersion != null
        ) {
            videoInfoRepository.updateInteractivePlaybackContext(
                aid = detail.aid,
                bvid = detail.bvid,
                graphVersion = detail.interactiveGraphVersion,
            )
        } else {
            videoInfoRepository.clearInteractivePlaybackContext()
        }
    }

    private fun updateVideoList(aid: Long) {
        syncInteractivePlaybackContext()
        if (videoDetail?.interactiveNodes?.isNotEmpty() == true) {
            val interactiveVideoList = videoDetail!!.interactiveNodes.mapIndexed { index, node ->
                VideoListInteractiveNode(
                    aid = aid,
                    cid = node.cid,
                    title = videoDetail!!.title,
                    partTitle = node.title,
                    index = index,
                    nodeId = node.nodeId,
                    edgeId = node.edgeId,
                    startPos = node.startPos,
                    isCurrent = node.isCurrent,
                )
            }
            videoInfoRepository.replaceVideoList(interactiveVideoList)
        } else if (videoDetail?.ugcSeason != null) {
            updateUgcSeasonSectionVideoList(0)
        } else {
            val partVideoList =
                videoDetail!!.pages.mapIndexed { index, videoPage ->
                    VideoListPart(
                        aid = aid,
                        cid = videoPage.cid,
                        title = videoPage.title,
                        index = index,
                    )
                }
            videoInfoRepository.replaceVideoList(partVideoList)
        }
    }

    fun updateUgcSeasonSectionVideoList(sectionIndex: Int) {
        val partVideoList = mutableListOf<VideoListItem>()
        videoDetail!!.ugcSeason!!.sections[sectionIndex].episodes.mapIndexed { epIndex, episode ->
            if (episode.pages.size == 1) {
                episode.pages.mapIndexed { pageInd, videoPage ->
                    partVideoList.add(
                        VideoListUgcEpisode(
                            aid = episode.aid,
                            cid = videoPage.cid,
                            title = videoPage.title,
                            index = epIndex
                        )
                    )
                }
            } else {
                partVideoList.add(
                    VideoListUgcEpisodeTitle(
                        title = episode.title,
                        index = epIndex,
                    )
                )
                episode.pages.mapIndexed { pageIndex, videoPage ->
                    partVideoList.add(
                        VideoListPart(
                            aid = episode.aid,
                            cid = videoPage.cid,
                            title = videoPage.title,
                            index = pageIndex,
                        )
                    )
                }
            }
        }
        videoInfoRepository.replaceVideoList(partVideoList)
    }
}

enum class VideoInfoState {
    Loading,
    Success,
    Error
}