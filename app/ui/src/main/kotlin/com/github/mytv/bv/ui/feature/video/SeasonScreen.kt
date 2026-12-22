package com.github.mytv.bv.ui.feature.video

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.offline.OfflineTarget
import com.github.mytv.bv.player.entity.VideoListPgcEpisode
import com.github.mytv.bv.repository.VideoInfoRepository
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.feature.pgc.rememberSeasonFollowController
import com.github.mytv.bv.ui.feature.player.PlayRequest
import com.github.mytv.bv.ui.feature.player.PlayerLaunchExtras
import com.github.mytv.bv.ui.feature.player.resumeStartMs
import com.github.mytv.bv.ui.navigation.PgcReviewRoute
import com.github.mytv.bv.ui.navigation.PlayerRoute
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.navigation.TagRoute
import com.github.mytv.bv.ui.navigation.openVideo
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.getDisplayName
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.SeasonViewModel
import com.github.mytv.bv.viewmodel.VideoPlayerV3ViewModel
import com.github.mytv.bv.viewmodel.video.VideoActionsViewModel
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonStatus
import dev.aaa1115910.biliapi.entity.season.SeasonFollowState
import dev.aaa1115910.biliapi.entity.video.season.Episode
import dev.aaa1115910.biliapi.entity.video.season.SeasonDetail
import dev.aaa1115910.biliapi.repositories.SeasonExtra
import dev.aaa1115910.biliapi.repositories.SeasonUserStatus
import dev.aaa1115910.biliapi.repositories.VideoDetailRepository
import java.util.Locale
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * 作品页：版式套用视频详情，分 P 行换成剧集行（「第 N 话 {标题}」），多季时标题下加季度选择行。
 * 信息行写评分、播放数、追番数；不能看或者只能试看时写明原因。
 * 点赞、投币、收藏、稍后再看、评论针对当前剧集（aid）。
 */
@Composable
fun SeasonScreen(nav: NavController, route: SeasonRoute) {
    val seasonVm: SeasonViewModel = koinViewModel()
    val commentVm: CommentViewModel = koinViewModel()
    val actionsVm: VideoActionsViewModel = koinViewModel()
    val playerVm: VideoPlayerV3ViewModel = koinViewModel()
    val holder: DetailPlaybackHolder = viewModel { DetailPlaybackHolder() }
    val videoInfoRepository: VideoInfoRepository = koinInject()
    val videoDetailRepository: VideoDetailRepository = koinInject()
    val profile = LocalDeviceProfile.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val messages = LocalBvMessages.current
    val followController = rememberSeasonFollowController()
    var reloadTick by remember { mutableIntStateOf(0) }

    val season = seasonVm.seasonData
    val routeKey = "season:${route.seasonId}:${route.epId}"

    LaunchedEffect(routeKey, reloadTick) {
        if (holder.loadedKey == routeKey && seasonVm.seasonData != null) {
            // 从播放页返回：看到哪里变了
            seasonVm.updateLastPlayProgress()
            return@LaunchedEffect
        }
        if (route.seasonId == null && route.epId == null) {
            nav.popBackStack()
            return@LaunchedEffect
        }
        holder.loadError = null
        seasonVm.epId = route.epId
        seasonVm.seasonId = route.seasonId
        seasonVm.updateSeasonData()
        if (seasonVm.seasonData != null) {
            holder.loadedKey = routeKey
        } else {
            holder.loadError = seasonVm.error?.userMessage()
        }
    }

    // 播放某一集：手机 / 平板交给内嵌播放器，电视进入 PlayerRoute
    val playEpisode: (SeasonDetail, List<Episode>, Episode, Long) -> Unit = { data, list, episode, startMs ->
        applySeasonVideoList(data, list, videoInfoRepository)
        val request = episodeRequest(context, data, episode, startMs)
        if (profile.isTv) {
            PlayerLaunchExtras.put(request.aid, data.cover, "")
            nav.navigate(
                PlayerRoute(
                    aid = request.aid,
                    cid = request.cid,
                    title = request.title,
                    partTitle = request.partTitle,
                    played = request.startMs.toInt(),
                    fromSeason = true,
                    subType = data.subType,
                    epid = episode.id,
                    seasonId = data.seasonId,
                    proxyArea = seasonVm.proxyArea.ordinal,
                    playerIconIdle = request.playerIconIdle,
                    playerIconMoving = request.playerIconMoving,
                )
            )
        } else {
            holder.play(request)
        }
    }

    // 从哪一集开始：[epId]，没指定时接着上次的，都没有就从第一集正片开始
    val playFrom: (SeasonDetail, Int?) -> Unit = { data, epId ->
        val progress = seasonVm.lastPlayProgress
        val target = findEpisode(data, epId) ?: findEpisode(data, progress?.lastEpId)
        when {
            target != null -> playEpisode(
                data, target.first, target.second,
                if (target.second.id == progress?.lastEpId) resumeMs(progress, target.second) else 0L,
            )

            data.episodes.isNotEmpty() -> playEpisode(data, data.episodes, data.episodes.first(), 0L)
            else -> Toast.makeText(context, R.string.video_detail_no_episode, Toast.LENGTH_SHORT).show()
        }
    }

    // 当前剧集（评论、操作按钮针对它）
    val currentEpisodeAid = holder.request?.aid
        ?: findEpisode(season, seasonVm.lastPlayProgress?.lastEpId)?.second?.aid
        ?: season?.episodes?.firstOrNull()?.aid
        ?: 0L

    LaunchedEffect(season?.seasonId) {
        val data = season ?: return@LaunchedEffect
        // 手机 / 平板：内嵌播放器直接开始播放；切换季度后播放新季度
        if (!profile.isTv) {
            val playing = holder.request
            val playingInSeason = playing != null && allEpisodes(data).any { it.cid == playing.cid }
            if (!playingInSeason) playFrom(data, route.epId)
        }
    }

    LaunchedEffect(currentEpisodeAid) {
        if (currentEpisodeAid == 0L) return@LaunchedEffect
        actionsVm.load(aid = currentEpisodeAid, upMid = null)
        if (commentVm.commentId != currentEpisodeAid) {
            commentVm.commentType = 1L
            commentVm.commentId = currentEpisodeAid
            launch { commentVm.refreshComments() }
        }
    }

    val progress = seasonVm.lastPlayProgress
    val extra = seasonVm.extra
    val ui = remember(season, progress, extra, context) {
        season?.let { data ->
            buildSeasonUi(
                context = context,
                data = data,
                extra = extra,
                lastEpId = progress?.lastEpId,
                lastTimeSec = progress?.lastTime ?: 0,
            )
        }
    }

    val handlers = remember(season, progress, seasonVm, followController, scope, lifecycleOwner, nav, playEpisode) {
        DetailHandlers(
            onBack = {
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) nav.popBackStack()
            },
            onUpClick = {},
            onFollowClick = { season?.let { followController.click(it.seasonId, it.title, it.isDrama) } },
            onPlay = { row, episode ->
                val data = season
                if (data != null) {
                    val list = rowEpisodes(data, row.key)
                    val target = list.firstOrNull { it.cid == episode.cid && it.id == episode.epid }
                        ?: list.firstOrNull { it.cid == episode.cid }
                    if (target != null) {
                        playEpisode(
                            data, list, target,
                            if (target.id == progress?.lastEpId) resumeMs(progress, target) else 0L,
                        )
                    }
                }
            },
            onSeasonSelect = { seasonId ->
                if ((seasonVm.seasonData?.seasonId ?: 0) != seasonId) {
                    // 不清空当前数据：手机 / 平板的内嵌播放器继续播放，新季度加载完成后切换
                    seasonVm.seasonId = seasonId
                    seasonVm.epId = null
                    scope.launch {
                        seasonVm.updateSeasonData()
                        seasonVm.error?.let { messages.show(it.userMessage()) }
                    }
                }
            },
            onRelatedClick = { video -> nav.openVideo(video) },
            onTagClick = { tag -> nav.navigate(TagRoute(tag.id)) },
        )
    }

    // 电视「▶ 继续第 N 话 {mm:ss}」/「▶ 播放」
    val lastEpisode = findEpisode(season, progress?.lastEpId)?.second
    val resumeAt = if (lastEpisode != null) resumeMs(progress, lastEpisode) else 0L
    val tvPlayLabel = if (lastEpisode != null && resumeAt > 0L) {
        stringResource(R.string.pgc2_continue, episodeNumber(context, lastEpisode), formatDuration(resumeAt))
    } else {
        stringResource(R.string.video_detail_play)
    }

    val currentEpid = holder.request?.epid ?: lastEpisode?.id
    val drama = season?.isDrama == true
    val badges = seasonVm.badges
    val limit = season?.let { data ->
        limitText(context, extra, seasonVm.userStatus, badges, currentEpid ?: data.episodes.firstOrNull()?.id)
    }
    val info = remember(season, badges, extra, limit) {
        SeasonPageInfo(
            limit = limit,
            score = extra?.let { context.scoreText(it.score) },
            numbers = season?.let(::episodeNumbers).orEmpty(),
            badges = badges,
            onReviews = extra?.mediaId?.takeIf { it > 0L }?.let { mediaId ->
                { nav.navigate(PgcReviewRoute(mediaId, season?.title.orEmpty())) }
            },
        )
    }
    SeasonPage(
        ui = ui,
        info = info,
        loadError = holder.loadError,
        onRetry = { reloadTick++ },
        follow = followLabels(context, seasonVm.follow, drama),
        followController = followController,
        actionsVm = actionsVm,
        shareUrl = currentEpid?.let { EpisodeUrlPrefix + it } ?: (SeasonUrlPrefix + (season?.seasonId ?: 0)),
        commentVm = commentVm,
        playerVm = playerVm,
        holder = holder,
        videoDetailRepository = videoDetailRepository,
        handlers = handlers,
        touchCurrentCid = playerVm.currentCid,
        tvCurrentCid = lastEpisode?.cid ?: 0L,
        tvPlayLabel = tvPlayLabel,
        onTvPlay = { season?.let { playFrom(it, null) } },
        onBeforePlay = { request ->
            val data = season
            if (data != null) {
                val list = if (data.episodes.any { it.cid == request.cid }) {
                    data.episodes
                } else {
                    data.sections.map { it.episodes }.firstOrNull { list -> list.any { it.cid == request.cid } }
                        ?: data.episodes
                }
                applySeasonVideoList(data, list, videoInfoRepository)
            }
        },
        onPlayerLoadNewVideo = { item ->
            val data = season
            holder.play(
                PlayRequest(
                    aid = item.aid,
                    cid = item.cid,
                    title = data?.title.orEmpty(),
                    partTitle = item.title,
                    epid = item.epid,
                    seasonId = item.seasonId ?: data?.seasonId,
                    fromSeason = true,
                    subType = data?.subType ?: 0,
                    playerIconIdle = data?.playerIcon?.idle ?: "",
                    playerIconMoving = data?.playerIcon?.moving ?: "",
                )
            )
        },
        offlineTarget = season?.let { data ->
            val episode = lastEpisode ?: data.episodes.firstOrNull()
            OfflineTarget(
                aid = episode?.aid ?: 0L,
                cid = episode?.cid ?: 0L,
                epid = episode?.id ?: 0,
                seasonId = data.seasonId,
                title = data.title,
                cover = data.cover,
                proxyArea = seasonVm.proxyArea,
            )
        },
    )
}

/** 番剧和国创叫「追番」，其余叫「追剧」 */
private val SeasonDetail.isDrama: Boolean get() = subType != 1 && subType != 4

/** 接着看的位置。剧集时长是毫秒 */
private fun resumeMs(progress: SeasonDetail.UserStatus.Progress?, episode: Episode): Long =
    resumeStartMs(progress?.lastTime ?: 0, episode.duration / 1000)

/** 追番按钮上写的字：追了的写在哪一档 */
private fun followLabels(context: Context, state: SeasonFollowState?, drama: Boolean): DetailFollow {
    val status = state?.status ?: FollowingSeasonStatus.All
    return DetailFollow(
        label = context.getString(if (drama) R.string.pgc2_label_follow_drama else R.string.pgc_follow),
        followedLabel = when {
            status != FollowingSeasonStatus.All -> status.getDisplayName(context)
            drama -> context.getString(R.string.pgc2_label_followed_drama)
            else -> context.getString(R.string.pgc_followed)
        },
        followed = state?.followed ?: false,
    )
}

/** 为什么不能看，或者为什么只能试看。[epId] 是正在看或者将要看的那一集；能看、还没读到时为空 */
private fun limitText(
    context: Context,
    extra: SeasonExtra?,
    status: SeasonUserStatus?,
    badges: Map<Int, String>,
    epId: Int?,
): String? {
    if (status?.areaLimited == true && !Prefs.enableProxy) return context.getString(R.string.pgc2_limit_area)
    if (extra == null) return null
    if (!extra.started) {
        return if (extra.startText.isBlank()) context.getString(R.string.pgc2_limit_not_started)
        else context.getString(R.string.pgc2_limit_start_at, extra.startText)
    }
    if (!extra.canWatch) return context.getString(R.string.pgc2_limit_offline)
    if (status == null) return null
    if (extra.price > 0f && !status.paid) {
        return context.getString(R.string.pgc2_limit_pay, extra.price.toString().removeSuffix(".0"))
    }
    // App 接口不给角标，只能看整部要不要大会员
    val vipOnly = if (badges.isEmpty()) extra.vipHint.isNotBlank() else badges[epId]?.contains("会员") == true
    return if (vipOnly && !status.vip) context.getString(R.string.pgc2_limit_vip) else null
}

/** 「9.8 分」，没有评分时为空 */
private fun Context.scoreText(score: Float): String? =
    if (score > 0f) getString(R.string.pgc2_score, String.format(Locale.US, "%.1f", score)) else null

/** 「3.2亿」。播放数可能超过 Int */
private fun Context.bigCount(value: Long): String =
    if (value < Int.MAX_VALUE) formatCount(value.toInt())
    else getString(R.string.video_detail_count_yi, (value / 100_000_000L).toString())

/** 各集的集数，标题不是数字的（SP、正片）不算 */
private fun episodeNumbers(data: SeasonDetail): Map<Int, String> =
    allEpisodes(data).filter { it.title.toFloatOrNull() != null }.associate { it.id to it.title }

/** 「第 N 话」（标题不是数字时原样使用，如 SP）。 */
private fun episodeNumber(context: Context, episode: Episode): String =
    episode.title.toIntOrNull()?.let { context.getString(R.string.video_detail_episode_number, it.toString()) }
        ?: episode.title

/** 剧集标签「第 N 话 {标题}」。 */
private fun episodeLabel(context: Context, episode: Episode): String =
    listOf(episodeNumber(context, episode), episode.longTitle).filter { it.isNotBlank() }.joinToString(" ")

private fun allEpisodes(data: SeasonDetail): List<Episode> =
    data.episodes + data.sections.flatMap { it.episodes }

/** 在正片与其他分组里找剧集 [epId]，返回（所在列表, 剧集）。 */
private fun findEpisode(data: SeasonDetail?, epId: Int?): Pair<List<Episode>, Episode>? {
    if (data == null || epId == null) return null
    data.episodes.firstOrNull { it.id == epId }?.let { return data.episodes to it }
    data.sections.forEach { section ->
        section.episodes.firstOrNull { it.id == epId }?.let { return section.episodes to it }
    }
    return null
}

private const val FeatureRowKey = "episodes"
private const val SectionRowPrefix = "section-"

private fun rowEpisodes(data: SeasonDetail, rowKey: String): List<Episode> = when {
    rowKey == FeatureRowKey -> data.episodes
    rowKey.startsWith(SectionRowPrefix) ->
        data.sections.getOrNull(rowKey.removePrefix(SectionRowPrefix).toIntOrNull() ?: -1)?.episodes ?: emptyList()

    else -> emptyList()
}

private fun episodeRequest(context: Context, data: SeasonDetail, episode: Episode, startMs: Long) = PlayRequest(
    aid = episode.aid,
    cid = episode.cid,
    title = data.title,
    partTitle = episodeLabel(context, episode),
    epid = episode.id,
    seasonId = data.seasonId,
    fromSeason = true,
    subType = data.subType,
    startMs = startMs,
    playerIconIdle = data.playerIcon?.idle ?: "",
    playerIconMoving = data.playerIcon?.moving ?: "",
)

/** 播放器的选集列表 */
private fun applySeasonVideoList(
    data: SeasonDetail,
    episodes: List<Episode>,
    videoInfoRepository: VideoInfoRepository,
) {
    // 选集面板同样按 cid 取 key，接口重复下发 / cid 为 0 的占位要去掉，否则重复 key 崩溃
    val list = episodes.distinctBy { it.cid }.mapIndexed { index, episode ->
        VideoListPgcEpisode(
            aid = episode.aid,
            cid = episode.cid,
            epid = episode.id,
            seasonId = data.seasonId,
            title = listOf(episode.title, episode.longTitle).filter { it.isNotBlank() }.joinToString(" "),
            index = index,
        )
    }
    videoInfoRepository.replaceVideoList(list)
}

private fun buildSeasonUi(
    context: Context,
    data: SeasonDetail,
    extra: SeasonExtra?,
    lastEpId: Int?,
    lastTimeSec: Int,
): DetailUi {
    fun Episode.toDetail() = DetailEpisode(
        aid = aid,
        cid = cid,
        epid = id,
        title = episodeLabel(context, this),
        label = episodeLabel(context, this),
        cover = cover.ifEmpty { data.cover },
        durationMs = duration.toLong(),
        progress = if (id == lastEpId) watchedFraction(lastTimeSec, duration / 1000) else null,
    )

    val rows = buildList<DetailEpisodeRow> {
        if (data.episodes.isNotEmpty()) {
            add(
                DetailEpisodeRow(
                    key = FeatureRowKey,
                    title = context.getString(R.string.video_detail_season_feature),
                    action = context.getString(R.string.video_detail_all_more),
                    episodes = data.episodes.map { it.toDetail() }.distinctByCid(),
                )
            )
        }
        data.sections.forEachIndexed { index, section ->
            if (section.episodes.isNotEmpty()) {
                add(
                    DetailEpisodeRow(
                        key = "$SectionRowPrefix$index",
                        title = section.title,
                        action = context.getString(R.string.video_detail_all_more),
                        episodes = section.episodes.map { it.toDetail() }.distinctByCid(),
                    )
                )
            }
        }
    }
    val styles = data.styles.joinToString(" · ")
    val latest = data.newEpDesc.takeIf { it.isNotBlank() }
    val publish = data.publish.publishDate.takeIf { it.isNotBlank() }
    val score = extra?.let { context.scoreText(it.score) }
    val counts = listOfNotNull(
        extra?.views?.takeIf { it > 0L }?.let { context.getString(R.string.pgc2_count_views, context.bigCount(it)) },
        extra?.followers?.takeIf { it > 0L }?.let {
            val text = if (data.isDrama) R.string.pgc2_count_follow_drama else R.string.pgc2_count_follow
            context.getString(text, context.bigCount(it))
        },
    )
    return DetailUi(
        cover = data.cover,
        title = data.title,
        eyebrow = listOfNotNull(styles.takeIf { it.isNotBlank() }, latest).joinToString(" · "),
        description = data.description,
        tags = emptyList(),
        upName = styles.ifEmpty { data.title },
        upFace = data.cover,
        upMid = 0L,
        upMeta = data.newEpDesc,
        metaPhone = (listOfNotNull(score) + counts + listOfNotNull(publish, data.originTitle?.takeIf { it.isNotBlank() }))
            .joinToString(" · "),
        metaTablet = (listOfNotNull(score) + counts + listOfNotNull(latest)).joinToString(" · "),
        metaTv = (listOfNotNull(score) + counts + listOfNotNull(publish)).joinToString(" · "),
        rows = rows,
        // 季度行同样用 seasonId 做 key，重复下发同名季度也会抛重复 key
        seasons = data.seasons.distinctBy { it.seasonId }
            .map { DetailSeasonChip(it.seasonId, it.title?.takeIf { t -> t.isNotBlank() } ?: it.shortTitle) },
        currentSeasonId = data.seasonId,
    )
}
