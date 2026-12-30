package com.github.mytv.bv.ui.feature.video

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.github.mytv.bv.ui.navigation.userMessage
import dev.aaa1115910.biliapi.entity.video.VideoDetail
import dev.aaa1115910.biliapi.entity.video.VideoPage
import dev.aaa1115910.biliapi.repositories.VideoDetailRepository
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.offline.OfflineTarget
import com.github.mytv.bv.player.entity.VideoListItemData
import com.github.mytv.bv.player.entity.VideoListInteractiveNode
import com.github.mytv.bv.player.entity.VideoListPart
import com.github.mytv.bv.repository.VideoInfoRepository
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.feature.player.PlayRequest
import com.github.mytv.bv.ui.feature.player.PlayerLaunchExtras
import com.github.mytv.bv.ui.feature.player.resumeStartMs
import com.github.mytv.bv.ui.navigation.PlayerRoute
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.navigation.SpaceRoute
import com.github.mytv.bv.ui.navigation.TagRoute
import com.github.mytv.bv.ui.navigation.VideoRoute
import com.github.mytv.bv.ui.navigation.openVideo
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.ui.puremode.PureModeBlockedPage
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.VideoPlayerV3ViewModel
import com.github.mytv.bv.viewmodel.video.VideoActionsViewModel
import com.github.mytv.bv.viewmodel.video.VideoDetailViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * 视频详情（第 9.3 节）。数据照抄旧电视 VideoInfoScreen / 旧手机 VideoPlayerActivity：
 * VideoDetailViewModel 加载详情（失败显示重试），PGC 内容（redirect 到 ep）替换为 SeasonRoute；
 * 评论用 CommentViewModel；点赞 / 投币 / 收藏 / 稍后再看 / 关注用 VideoActionsViewModel。
 * 手机 / 平板内嵌播放器直接播放（有历史记录时从上次的分 P 与进度继续）；电视「播放」进入 PlayerRoute。
 */
@Composable
fun VideoDetailScreen(nav: NavController, route: VideoRoute) {
    val detailVm: VideoDetailViewModel = koinViewModel()
    val commentVm: CommentViewModel = koinViewModel()
    val actionsVm: VideoActionsViewModel = koinViewModel()
    val playerVm: VideoPlayerV3ViewModel = koinViewModel()
    val holder: DetailPlaybackHolder = viewModel { DetailPlaybackHolder() }
    val videoInfoRepository: VideoInfoRepository = koinInject()
    val videoDetailRepository: VideoDetailRepository = koinInject()
    val profile = LocalDeviceProfile.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val messages = LocalBvMessages.current
    var reloadTick by remember { mutableIntStateOf(0) }

    val detail = detailVm.videoDetail
    val pureMode = LocalPureMode.current.enabled

    // ---------------------------------------------------------------- 加载
    LaunchedEffect(route.aid, reloadTick) {
        // launchSingleTop 复用本条目打开了另一条视频：当作重新进入，丢弃上一条视频的起播状态
        if (holder.routeAid != route.aid) {
            val sameVideo = detailVm.videoDetail?.aid == route.aid
            holder.routeAid = route.aid
            if (!sameVideo) {
                holder.loadedKey = null
                holder.resetForNewRoute()
            }
        }
        val currentAid = detailVm.videoDetail?.aid
        if (holder.loadedKey != null && currentAid != null) {
            // 重新进入页面（例如从播放页返回），或已切到合集里的另一个视频：
            // 更新正在看的这条视频的历史记录（旧电视 VideoInfoScreen 的 ON_RESUME 逻辑）
            detailVm.loadDetailOnlyUpdateHistory(currentAid)
            detailVm.videoDetail?.history?.let {
                holder.lastPlayedCid = it.lastPlayedCid
                holder.lastPlayedTimeSec = it.progress
            }
            return@LaunchedEffect
        }
        holder.loadError = null
        runCatching { detailVm.loadDetail(route.aid) }
            .onSuccess { holder.loadedKey = route.aid }
            .onFailure { holder.loadError = it.userMessage() }
    }

    // 合集里切到了另一个视频（点合集选集 / 播放器选集面板 / 自动连播）：
    // 内嵌播放器在播哪个视频，标题、简介、评论、相关推荐就跟着刷新成哪个视频的
    val playingAid = if (profile.isTv) 0L else playerVm.playingAid
    LaunchedEffect(playingAid, holder.routeAid) {
        val d = detailVm.videoDetail ?: return@LaunchedEffect
        if (playingAid <= 0L || playingAid == d.aid) return@LaunchedEffect
        // 本条目的起播请求还没建立（路由刚换了视频，旧播放会话已作废）：不跟
        if (holder.request == null) return@LaunchedEffect
        holder.loadError = null
        try {
            // 选集列表已经是播放器正在用的那一份，不按新视频重新覆盖
            detailVm.loadDetail(playingAid, syncVideoList = false)
            holder.loadedKey = playingAid
            // 自动连播不经过 holder.play：把续播请求同步成正在播的视频，回来后重建播放器不会跳回上一条
            detailVm.videoDetail?.takeIf { it.aid == playingAid }?.let { loaded ->
                holder.syncRequest(
                    PlayRequest(
                        aid = loaded.aid,
                        cid = playerVm.currentCid,
                        title = loaded.ugcSeason?.title ?: loaded.title,
                        partTitle = playerVm.partTitle,
                        playerIconIdle = loaded.playerIcon?.idle ?: "",
                        playerIconMoving = loaded.playerIcon?.moving ?: "",
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val message = e.userMessage()
            holder.loadError = message
            messages.show(message)
        }
    }

    val playVideoList: (VideoDetail, Long) -> Unit = { d, cid -> applyVideoList(d, cid, detailVm, videoInfoRepository) }

    LaunchedEffect(detail) {
        val d = detail ?: return@LaunchedEffect
        // PGC 内容：替换为番剧详情
        if (d.redirectToEp && d.epid != null) {
            nav.navigate(SeasonRoute(epId = d.epid)) {
                popUpTo<VideoRoute> { inclusive = true }
            }
            return@LaunchedEffect
        }
        if (!holder.historyReady) {
            holder.lastPlayedCid = d.history.lastPlayedCid
            holder.lastPlayedTimeSec = d.history.progress
            holder.historyReady = true
        }
        if (commentVm.commentId != d.aid) {
            commentVm.commentType = 1L
            commentVm.commentId = d.aid
            launch { commentVm.refreshComments() }
        }
        actionsVm.load(
            aid = d.aid,
            upMid = d.author.mid,
            initialLiked = d.userActions.like,
            initialFavoured = d.userActions.favorite,
            initialCoined = d.userActions.coin,
        )
        // 手机 / 平板：内嵌播放器直接开始播放（有历史记录时从上次的分 P 与进度继续）
        if (!profile.isTv && holder.request == null) {
            val page = d.pages.firstOrNull { it.cid == d.history.lastPlayedCid } ?: d.pages.firstOrNull()
            if (page != null) {
                val start = if (page.cid == d.history.lastPlayedCid) {
                    resumeStartMs(d.history.progress, page.duration)
                } else 0L
                holder.play(pageRequest(d, page, start))
            }
        }
    }

    val relatedVideos = detailVm.relatedVideos.toList()
    // 详情 UI 的构建包含字符串格式化、日期解析和列表映射，只在输入真正变化时重建
    val ui = remember(
        detail,
        relatedVideos,
        actionsVm.followerCount,
        actionsVm.likeDelta,
        actionsVm.coinDelta,
        holder.lastPlayedCid,
        holder.lastPlayedTimeSec,
        pureMode,
        context,
    ) {
        detail?.takeUnless { it.redirectToEp }?.let { d ->
            buildVideoDetailUi(
                context = context,
                d = d,
                related = relatedVideos,
                followerCount = actionsVm.followerCount,
                likeDelta = actionsVm.likeDelta,
                coinDelta = actionsVm.coinDelta,
                lastPlayedCid = holder.lastPlayedCid,
                lastPlayedTimeSec = holder.lastPlayedTimeSec,
                pureMode = pureMode,
            )
        }
    }

    val navigateToPlayer: (VideoDetail, PlayRequest) -> Unit = { d, request ->
        PlayerLaunchExtras.put(request.aid, d.cover, d.author.name)
        nav.navigate(
            PlayerRoute(
                aid = request.aid,
                cid = request.cid,
                title = request.title,
                partTitle = request.partTitle,
                played = request.startMs.toInt(),
                fromSeason = false,
                isVerticalVideo = d.containsVerticalVideo(),
                playerIconIdle = request.playerIconIdle,
                playerIconMoving = request.playerIconMoving,
            )
        )
    }

    val handlers = remember(detail, actionsVm, nav, lifecycleOwner, holder, profile) {
        DetailHandlers(
        onBack = {
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) nav.popBackStack()
        },
        onUpClick = { detail?.author?.mid?.takeIf { it > 0 }?.let { nav.navigate(SpaceRoute(it)) } },
        onFollowClick = { actionsVm.toggleFollow() },
        onPlay = { row, episode ->
            val d = detail
            if (d != null) {
                playVideoList(d, episode.cid)
                val ugc = d.ugcSeason
                // 互动分支从节点起始位置播；其余保持历史记录 / 从头播
                val nodeStartMs = d.interactiveNodes
                    .firstOrNull { it.cid == episode.cid }?.startPos?.times(1000L)
                val start = if (episode.cid == holder.lastPlayedCid) {
                    resumeStartMs(holder.lastPlayedTimeSec, (episode.durationMs / 1000).toInt())
                } else nodeStartMs ?: 0L
                val request = PlayRequest(
                    aid = episode.aid,
                    cid = episode.cid,
                    title = if (ugc != null && row.key.startsWith(UgcRowPrefix)) ugc.title else d.title,
                    partTitle = episode.title,
                    startMs = start.coerceAtLeast(0L),
                    playerIconIdle = d.playerIcon?.idle ?: "",
                    playerIconMoving = d.playerIcon?.moving ?: "",
                )
                if (profile.isTv) navigateToPlayer(d, request) else holder.play(request)
            }
        },
        onSeasonSelect = {},
        onRelatedClick = { video -> nav.openVideo(video) },
        onTagClick = { tag -> nav.navigate(TagRoute(tag.id)) },
        )
    }

    // 电视「▶ 继续 P{n} · {mm:ss}」/「▶ 播放」
    val lastPageIndex = remember(detail, holder.lastPlayedCid) {
        detail?.pages?.indexOfFirst { it.cid == holder.lastPlayedCid } ?: -1
    }
    val lastPageProgressSec = remember(detail, lastPageIndex, holder.lastPlayedTimeSec) {
        val page = detail?.pages?.getOrNull(lastPageIndex)
        if (page != null) (resumeStartMs(holder.lastPlayedTimeSec, page.duration) / 1000).toInt() else 0
    }
    val tvPlayLabel = if (lastPageIndex >= 0 && lastPageProgressSec > 0) {
        stringResource(
            R.string.video_detail_continue,
            stringResource(R.string.video_detail_part_short, lastPageIndex + 1),
            formatDuration(lastPageProgressSec * 1000L),
        )
    } else {
        stringResource(R.string.video_detail_play)
    }
    val onTvPlay: () -> Unit = {
        val d = detail
        val page = d?.pages?.firstOrNull { it.cid == holder.lastPlayedCid } ?: d?.pages?.firstOrNull()
        if (d != null && page != null) {
            playVideoList(d, page.cid)
            val start = if (page.cid == holder.lastPlayedCid) {
                resumeStartMs(holder.lastPlayedTimeSec, page.duration)
            } else 0L
            navigateToPlayer(d, pageRequest(d, page, start))
        }
    }

    // 纯净模式拦下了这条视频（作者未关注，或属于 PGC）：不进入详情页，内嵌播放器也不会创建
    if (detailVm.blocked) {
        PureModeBlockedPage(message = holder.loadError ?: stringResource(R.string.pure_mode_blocked_message))
        return
    }

    DetailPage(
        ui = ui,
        loadError = holder.loadError,
        onRetry = { reloadTick++ },
        follow = DetailFollow(
            label = stringResource(R.string.video_detail_follow),
            followedLabel = stringResource(R.string.video_detail_followed),
            followed = actionsVm.following,
        ),
        actionsVm = actionsVm,
        likes = detail?.stat?.like,
        coins = detail?.stat?.coin,
        favorites = detail?.stat?.favorite,
        shareTitle = detail?.title.orEmpty(),
        shareUrl = VideoUrlPrefix + detail?.bvid.orEmpty(),
        commentVm = commentVm,
        playerVm = playerVm,
        holder = holder,
        videoDetailRepository = videoDetailRepository,
        handlers = handlers,
        touchCurrentCid = playerVm.currentCid,
        tvCurrentCid = holder.lastPlayedCid,
        tvPlayLabel = tvPlayLabel,
        onTvPlay = onTvPlay,
        tvLastAction = TvDetailAction(
            icon = painterResource(R.drawable.ic_person_outlined_24),
            contentDescription = stringResource(R.string.video_detail_up),
            checked = false,
            onClick = { handlers.onUpClick() },
        ),
        ownerName = detail?.author?.name.orEmpty(),
        onBeforePlay = { request -> detail?.let { playVideoList(it, request.cid) } },
        onPlayerLoadNewVideo = { item -> holder.play(item.toRequest(detail)) },
        offlineTarget = detail?.let { d ->
            OfflineTarget(
                aid = d.aid,
                cid = holder.lastPlayedCid.takeIf { cid -> d.pages.any { it.cid == cid } } ?: d.cid,
                title = d.title,
                cover = d.cover,
                author = d.author.name,
            )
        },
    )
}

private const val UgcRowPrefix = "ugc-"

private fun pageRequest(d: VideoDetail, page: VideoPage, startMs: Long) = PlayRequest(
    aid = d.aid,
    cid = page.cid,
    title = d.title,
    partTitle = page.title,
    startMs = startMs,
    playerIconIdle = d.playerIcon?.idle ?: "",
    playerIconMoving = d.playerIcon?.moving ?: "",
)

/** 播放器选集面板切换到另一项：交给内嵌播放器按新的请求播放。 */
private fun VideoListItemData.toRequest(d: VideoDetail?) = PlayRequest(
    aid = aid,
    cid = cid,
    title = d?.title.orEmpty(),
    partTitle = (this as? VideoListInteractiveNode)?.partTitle?.takeIf { it.isNotBlank() } ?: title,
    epid = epid,
    seasonId = seasonId,
    // 互动分支从节点起始位置播
    startMs = (this as? VideoListInteractiveNode)?.startPos?.times(1000L) ?: 0L,
    playerIconIdle = d?.playerIcon?.idle ?: "",
    playerIconMoving = d?.playerIcon?.moving ?: "",
)

private fun VideoDetail.containsVerticalVideo(): Boolean =
    pages.any { it.dimension.isVertical } ||
            (ugcSeason?.sections?.any { section -> section.episodes.any { it.dimension?.isVertical == true } } ?: false)

/**
 * 设置播放器的选集列表（VideoInfoRepository，旧电视 onClickCover 的逻辑）：
 * 有合集时用包含 [cid] 的合集分组，否则用分 P。
 */
private fun applyVideoList(
    d: VideoDetail,
    cid: Long,
    detailVm: VideoDetailViewModel,
    videoInfoRepository: VideoInfoRepository,
) {
    // 互动视频：选集列表换成节点（初始节点 / 上次走到的路径）
    if (d.isInteractive && d.interactiveNodes.isNotEmpty()) {
        videoInfoRepository.replaceVideoList(
            d.interactiveNodes.mapIndexed { index, node ->
                VideoListInteractiveNode(
                    aid = d.aid,
                    cid = node.cid,
                    title = d.title,
                    partTitle = node.title,
                    index = index,
                    nodeId = node.nodeId,
                    edgeId = node.edgeId,
                    startPos = node.startPos,
                    isCurrent = node.isCurrent,
                )
            }
        )
        return
    }
    val ugc = d.ugcSeason
    if (ugc != null && ugc.sections.isNotEmpty() && detailVm.videoDetail === d) {
        val index = ugc.sections.indexOfFirst { section ->
            section.episodes.any { episode -> episode.cid == cid || episode.pages.any { it.cid == cid } }
        }.takeIf { it >= 0 } ?: 0
        detailVm.updateUgcSeasonSectionVideoList(index)
    } else {
        videoInfoRepository.replaceVideoList(
            d.pages.mapIndexed { index, page ->
                VideoListPart(aid = d.aid, cid = page.cid, title = page.title, index = index)
            }
        )
    }
}

/** 由视频详情构造界面数据。 */
private fun buildVideoDetailUi(
    context: Context,
    d: VideoDetail,
    related: List<com.github.mytv.bv.entity.carddata.VideoCardData>,
    followerCount: Int?,
    likeDelta: Int,
    coinDelta: Int,
    lastPlayedCid: Long,
    lastPlayedTimeSec: Int,
    pureMode: Boolean = false,
): DetailUi {
    val fans = followerCount?.let { context.getString(R.string.video_detail_fans, context.formatCount(it)) }
    val play = context.getString(R.string.video_detail_play_count, context.formatCount(d.stat.view))
    val danmaku = context.getString(R.string.video_detail_danmaku_count, context.formatCount(d.stat.danmaku))
    val likes = context.getString(R.string.video_detail_like_count, context.formatCount(d.stat.like + likeDelta))
    val coins = context.getString(R.string.video_detail_coin_count, context.formatCount(d.stat.coin + coinDelta))
    val watching = if (Prefs.showWatchingCount) {
        // 这个接口经常只回 1（只算自己），和播放器左下角的真实人数对不上，这时不显示
        d.onlineCount
            .takeIf { it > 1 }
            ?.let { context.getString(R.string.video_detail_watching, context.formatCount(it)) }
    } else {
        null
    }
    val date = formatShortDate(d.publishDate)

    val rows = buildList<DetailEpisodeRow> {
        // 互动分支行（fantasy 版同款：节点即分 P，点击从节点起始位置播）
        if (d.isInteractive && d.interactiveNodes.isNotEmpty()) {
            add(
                DetailEpisodeRow(
                    key = "interactive",
                    title = context.getString(R.string.video_detail_interactive_branches),
                    action = null,
                    episodes = d.interactiveNodes.mapIndexed { index, node ->
                        val durationSec = d.pages.firstOrNull { it.cid == node.cid }?.duration ?: 0
                        DetailEpisode(
                            aid = d.aid,
                            cid = node.cid,
                            epid = null,
                            title = node.title,
                            label = context.getString(
                                R.string.video_detail_branch_label,
                                index + 1,
                                node.title.ifBlank { context.getString(R.string.video_detail_branch_unnamed) },
                            ),
                            cover = node.cover?.takeIf { it.isNotBlank() } ?: d.cover,
                            durationMs = durationSec * 1000L,
                            progress = if (node.cid == lastPlayedCid) {
                                watchedFraction(lastPlayedTimeSec, durationSec)
                            } else null,
                        )
                    }.distinctByCid(),
                )
            )
        }
        if (d.pages.size > 1) {
            add(
                DetailEpisodeRow(
                    key = "parts",
                    title = context.getString(R.string.video_detail_parts),
                    action = context.getString(R.string.video_detail_parts_more, d.pages.size),
                    episodes = d.pages.mapIndexed { index, page ->
                        DetailEpisode(
                            aid = d.aid,
                            cid = page.cid,
                            epid = null,
                            title = page.title,
                            label = context.getString(R.string.video_detail_part_label, index + 1, page.title),
                            cover = d.cover,
                            durationMs = page.duration * 1000L,
                            progress = if (page.cid == lastPlayedCid) watchedFraction(lastPlayedTimeSec, page.duration) else null,
                        )
                    }.distinctByCid(),
                )
            )
        }
        d.ugcSeason?.let { ugc ->
            ugc.sections.forEachIndexed { sectionIndex, section ->
                if (section.episodes.isEmpty()) return@forEachIndexed
                add(
                    DetailEpisodeRow(
                        key = "$UgcRowPrefix$sectionIndex",
                        title = if (ugc.sections.size == 1 || section.title.isBlank()) {
                            context.getString(R.string.video_detail_collection, ugc.title)
                        } else {
                            section.title
                        },
                        action = context.getString(R.string.video_detail_all_more),
                        episodes = section.episodes.map { episode ->
                            DetailEpisode(
                                aid = episode.aid,
                                cid = episode.cid,
                                epid = null,
                                title = episode.title,
                                label = episode.title,
                                cover = episode.cover.ifEmpty { d.cover },
                                durationMs = episode.duration * 1000L,
                                progress = if (episode.cid == lastPlayedCid) {
                                    watchedFraction(lastPlayedTimeSec, episode.duration)
                                } else null,
                            )
                        }.distinctByCid(),
                    )
                )
            }
        }
    }

    val eyebrow = buildList<String> {
        if (d.isInteractive) add(context.getString(R.string.video_detail_interactive_badge))
        d.tags.take(2).forEach { add(it.name) }
        if (d.pages.size > 1) add("${d.pages.size}P")
    }.joinToString(" · ")

    return DetailUi(
        cover = d.cover,
        title = d.title,
        eyebrow = eyebrow,
        description = d.description,
        // 标签页在纯净模式下不开放，入口一并去掉
        tags = if (pureMode) emptyList() else d.tags,
        upName = d.author.name,
        upFace = d.author.face,
        upMid = d.author.mid,
        upMeta = fans.orEmpty(),
        metaPhone = listOfNotNull(watching, play, danmaku, date, d.bvid)
            .filter { it.isNotEmpty() }
            .joinToString(" · "),
        metaTablet = listOfNotNull(fans, watching, play, date).joinToString(" · "),
        metaTv = listOfNotNull(fans, watching, play, likes, coins, formatFullDate(d.publishDate)).joinToString(" · "),
        rows = rows,
        // 相关推荐同样用 avid 做 key，重复下发（或 avid 为 0 的占位）会抛重复 key
        related = related.distinctBy { it.avid },
        commentCount = d.stat.reply,
    )
}
