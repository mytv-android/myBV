package com.github.mytv.bv.ui.feature.video

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.offline.OfflineTarget
import com.github.mytv.bv.player.entity.VideoListItemData
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberFoldPanes
import com.github.mytv.bv.ui.designsystem.component.ActionItem
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.horizontalBleed
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.designsystem.theme.CoverTheme
import com.github.mytv.bv.ui.feature.favorite.FavoritePickSheet
import com.github.mytv.bv.ui.feature.pgc.SeasonFollowController
import com.github.mytv.bv.ui.feature.pgc.SeasonFollowDialogs
import com.github.mytv.bv.ui.feature.player.PictureInPicture
import com.github.mytv.bv.ui.feature.player.PlayRequest
import com.github.mytv.bv.ui.feature.player.SendDanmakuSheet
import com.github.mytv.bv.ui.feature.player.VideoDownloadDialog
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.VideoPlayerV3ViewModel
import com.github.mytv.bv.viewmodel.video.VideoActionsViewModel
import dev.aaa1115910.biliapi.repositories.VideoDetailRepository
import kotlinx.coroutines.launch

/**
 * 作品页比普通视频多出来的东西。
 *
 * @param limit 不能看或者只能试看的原因，能看时为空
 * @param score 「9.8 分」，没有评分时为空
 * @param numbers 各集的集数，按 epId 查；没有数字的（SP、正片）不在里面
 * @param badges 各集的角标（会员、预告、限免），按 epId 查
 * @param onReviews 打开点评，这部作品没有点评时为空
 */
@Immutable
internal class SeasonPageInfo(
    val limit: String?,
    val score: String?,
    val numbers: Map<Int, String>,
    val badges: Map<Int, String>,
    val onReviews: (() -> Unit)?,
)

/**
 * 作品页的骨架：版式用视频详情的几套，操作换成作品自己的（追番状态、点评、分段选集）。
 */
@Composable
internal fun SeasonPage(
    ui: DetailUi?,
    info: SeasonPageInfo,
    loadError: String?,
    onRetry: () -> Unit,
    follow: DetailFollow,
    followController: SeasonFollowController,
    actionsVm: VideoActionsViewModel,
    shareUrl: String,
    commentVm: CommentViewModel,
    playerVm: VideoPlayerV3ViewModel,
    holder: DetailPlaybackHolder,
    videoDetailRepository: VideoDetailRepository,
    handlers: DetailHandlers,
    touchCurrentCid: Long,
    tvCurrentCid: Long,
    tvPlayLabel: String,
    onTvPlay: () -> Unit,
    onBeforePlay: (PlayRequest) -> Unit,
    onPlayerLoadNewVideo: (VideoListItemData) -> Unit,
    offlineTarget: OfflineTarget?,
) {
    val profile = LocalDeviceProfile.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val foldPanes = rememberFoldPanes()
    val verticalPanes = foldPanes?.takeIf { it.vertical && it.isUsable(360.dp) }
    val tabletopPanes = foldPanes?.takeIf { !it.vertical && it.isUsable(240.dp) }
    val dialogs = remember { DetailDialogs() }
    val pictures = rememberCommentPictures()
    val commentPlayer = rememberCommentPlayer(playerVm)
    var showReplies by remember { mutableStateOf(false) }
    var showDownload by rememberSaveable { mutableStateOf(false) }
    var sendingDanmaku by remember { mutableStateOf(false) }

    LaunchedEffect(actionsVm) {
        actionsVm.events.collect { event -> context.showActionEvent(event) }
    }

    val onShare: () -> Unit = { shareVideo(context, ui?.title.orEmpty(), shareUrl) }
    val onDownload: () -> Unit = { showDownload = true }
    val callbacks = remember(handlers, dialogs, commentVm, scope, pictures) {
        DetailCallbacks(
            onBack = handlers.onBack,
            onUpClick = handlers.onUpClick,
            onFollowClick = handlers.onFollowClick,
            onPlay = handlers.onPlay,
            onOpenEpisodes = { row -> dialogs.episodesRow = row.key },
            onSeasonSelect = handlers.onSeasonSelect,
            onRelatedClick = handlers.onRelatedClick,
            onTagClick = handlers.onTagClick,
            onShowPictures = { list, index -> scope.launch { pictures.show(list, index) } },
            onOpenReplies = { comment ->
                commentVm.prepareReplies(comment)
                showReplies = true
                scope.launch { commentVm.refreshReplies() }
            },
            onSendDanmaku = { sendingDanmaku = true },
        )
    }

    CoverTheme(ui?.cover, forceDark = profile.isTv) {
        CommentPicturePreviewerHost(state = pictures, modifier = Modifier.fillMaxSize(), player = commentPlayer) {
            when {
                ui == null && loadError != null -> DetailEmptyBox { PageMessage(message = loadError, onRetry = onRetry) }
                ui == null -> DetailEmptyBox { FullPageLoading() }
                profile.isTv -> VideoDetailTv(
                    ui = remember(ui, info.badges, info.numbers, info.limit, tvCurrentCid) {
                        ui.forTv(context, info, tvCurrentCid)
                    },
                    playLabel = tvPlayLabel,
                    onPlayDefault = onTvPlay,
                    actions = tvActions(ui, info, follow, actionsVm, dialogs, callbacks),
                    currentCid = tvCurrentCid,
                    callbacks = callbacks,
                    onShowDescription = { dialogs.description = true },
                )

                else -> {
                    val shown = remember(ui, info.badges) { ui.withBadges(info.badges) { label, badge -> "$label · $badge" } }
                    val actionItems = seasonActionItems(info, actionsVm, dialogs, onShare)
                    val touchLayout = if (verticalPanes != null) DeviceLayout.Tablet else profile.layout
                    TouchDetailHost(
                        layout = touchLayout,
                        holder = holder,
                        playerVm = playerVm,
                        args = EmbeddedPlayerArgs(
                            cover = ui.cover,
                            ownerName = "",
                            isTablet = touchLayout == DeviceLayout.Tablet,
                        ),
                        videoDetailRepository = videoDetailRepository,
                        onBeforePlay = onBeforePlay,
                        onPlayerLoadNewVideo = onPlayerLoadNewVideo,
                        onExit = handlers.onBack,
                        onEmbeddedMore = { dialogs.more = true },
                        onShare = onShare,
                        onDownload = onDownload,
                        tabletopPanes = tabletopPanes,
                        phone = { slot ->
                            VideoDetailPhone(
                                ui = shown,
                                follow = follow,
                                actionItems = actionItems,
                                currentCid = touchCurrentCid,
                                commentVm = commentVm,
                                callbacks = callbacks,
                                // 播放器和下面这一条都排在版式的那一列里
                                playerSlot = { modifier ->
                                    slot(modifier)
                                    LimitStrip(info.limit, corner = 0.dp)
                                },
                            )
                        },
                        tablet = { slot ->
                            VideoDetailTablet(
                                ui = shown,
                                follow = follow,
                                actionItems = actionItems,
                                currentCid = touchCurrentCid,
                                commentVm = commentVm,
                                callbacks = callbacks,
                                foldPanes = verticalPanes,
                                playerSlot = { modifier ->
                                    slot(modifier)
                                    LimitStrip(info.limit, corner = 14.dp)
                                },
                            )
                        },
                        tabletop = { slot, onEnterFullScreen ->
                            if (tabletopPanes != null) {
                                VideoDetailTabletop(
                                    // 上半屏只放画面，原因写到下半屏的信息行里
                                    ui = if (info.limit == null) shown else shown.copy(metaTablet = info.limit),
                                    follow = follow,
                                    actionItems = actionItems,
                                    currentCid = touchCurrentCid,
                                    commentVm = commentVm,
                                    callbacks = callbacks,
                                    panes = tabletopPanes,
                                    playerVm = playerVm,
                                    onEnterFullScreen = onEnterFullScreen,
                                    playerSlot = slot,
                                )
                            }
                        },
                    )
                }
            }

            // ---------- 弹层 ----------
            if (dialogs.coin) CoinDialog(actionsVm) { dialogs.coin = false }
            if (dialogs.triple) {
                BvConfirmDialog(
                    title = stringResource(R.string.triple_label),
                    text = stringResource(R.string.triple_confirm),
                    confirmText = stringResource(R.string.triple_label),
                    onConfirm = { actionsVm.triple() },
                    onDismiss = { dialogs.triple = false },
                    danger = false,
                )
            }
            if (dialogs.favorite) {
                val aid = actionsVm.aid
                FavoritePickSheet(
                    aid = aid,
                    onDismiss = { dialogs.favorite = false },
                    onChanged = { actionsVm.onFavoriteChanged(aid, it) },
                )
            }
            val rowKey = dialogs.episodesRow
            if (ui != null && rowKey != null && ui.rows.isNotEmpty()) {
                SeasonEpisodeSheet(
                    rows = ui.rows,
                    info = info,
                    initialRowKey = rowKey,
                    currentCid = if (profile.isTv) tvCurrentCid else touchCurrentCid,
                    onPlay = handlers.onPlay,
                    onDismiss = { dialogs.episodesRow = null },
                )
            }
            if (ui != null && dialogs.description && profile.isTv) {
                TvDescriptionDialog(
                    title = ui.title,
                    description = ui.description,
                    onDismiss = { dialogs.description = false },
                )
            }
            if (dialogs.more) {
                if (profile.isTv) {
                    TvMoreMenu(ui?.title.orEmpty(), actionsVm, dialogs, onDownload)
                } else {
                    DetailMoreSheet(
                        actionsVm,
                        onShare = onShare,
                        onDownload = onDownload,
                        onDismiss = { dialogs.more = false },
                        onEnterPictureInPicture = PictureInPicture.enterAction,
                    )
                }
            }
            if (showDownload && ui != null) {
                // 弹层开着时不跟着连播换视频
                val target = remember {
                    val base = offlineTarget ?: OfflineTarget(aid = 0L, cid = 0L)
                    if (playerVm.playingAid == 0L || playerVm.currentCid == 0L) base else base.copy(
                        aid = playerVm.playingAid,
                        cid = playerVm.currentCid,
                        epid = playerVm.playingEpid,
                        proxyArea = playerVm.proxyArea,
                    )
                }
                VideoDownloadDialog(target = target, onDismiss = { showDownload = false })
            }
            if (sendingDanmaku) SendDanmakuSheet(playerVm) { sendingDanmaku = false }
            if (showReplies) {
                RepliesSheet(
                    commentVm = commentVm,
                    onShowPictures = callbacks.onShowPictures,
                    onDismiss = { showReplies = false },
                )
            }
            SeasonFollowDialogs(followController)
        }
    }
}

/** 各集的标签带上角标，[join] 决定怎么拼 */
private fun DetailUi.withBadges(badges: Map<Int, String>, join: (label: String, badge: String) -> String): DetailUi =
    if (badges.isEmpty()) this else copy(
        rows = rows.map { row ->
            row.copy(
                episodes = row.episodes.map { episode ->
                    badges[episode.epid]?.let { episode.copy(label = join(episode.label, it)) } ?: episode
                },
            )
        },
    )

/** 电视：集数多的只排正在看的那一段，其余从「选集」进；不能看的原因写在最上面那一行 */
private fun DetailUi.forTv(context: Context, info: SeasonPageInfo, currentCid: Long): DetailUi {
    val short = rows.map { row ->
        if (row.episodes.size <= EPISODES_PER_SEGMENT) return@map row
        val segments = row.episodes.chunked(EPISODES_PER_SEGMENT)
        val part = segments.firstOrNull { part -> currentCid != 0L && part.any { it.cid == currentCid } }
            ?: segments.first()
        row.copy(
            title = context.getString(
                R.string.pgc2_tv_segment,
                row.title,
                segmentName(part, row.episodes, info.numbers),
                row.episodes.size,
            ),
            episodes = part,
        )
    }
    // 卡片标题只有一行，角标放前面才看得到
    return copy(eyebrow = info.limit ?: eyebrow, rows = short)
        .withBadges(info.badges) { label, badge -> "$badge · $label" }
}

/** 点赞、投币、收藏、稍后、点评、分享。点评那一格直接写分数 */
@Composable
private fun seasonActionItems(
    info: SeasonPageInfo,
    actionsVm: VideoActionsViewModel,
    dialogs: DetailDialogs,
    onShare: () -> Unit,
): List<ActionItem> {
    val common = rememberDetailActionItems(
        vm = actionsVm,
        likes = null,
        coins = null,
        favorites = null,
        dialogs = dialogs,
        onShare = onShare,
    )
    val onReviews = info.onReviews ?: return common
    val review = ActionItem(
        icon = painterResource(R.drawable.ic_rate_review_24),
        label = info.score ?: stringResource(R.string.pgc2_review),
        onClick = onReviews,
    )
    return common.dropLast(1) + review + common.last()
}

/** 电视一行放不下太多图标，投币、收藏、稍后再看、缓存收进「更多」 */
@Composable
private fun tvActions(
    ui: DetailUi,
    info: SeasonPageInfo,
    follow: DetailFollow,
    actionsVm: VideoActionsViewModel,
    dialogs: DetailDialogs,
    callbacks: DetailCallbacks,
): List<TvDetailAction> {
    val followed = follow.followed == true
    val actions = mutableListOf(
        TvDetailAction(
            icon = painterResource(if (followed) R.drawable.ic_favorite_24 else R.drawable.ic_favorite_outlined_24),
            contentDescription = if (followed) follow.followedLabel else follow.label,
            checked = followed,
            onClick = callbacks.onFollowClick,
        ),
    )
    ui.rows.firstOrNull()?.let { row ->
        actions += TvDetailAction(
            icon = painterResource(R.drawable.ic_list_24),
            contentDescription = stringResource(R.string.pgc2_episodes),
            checked = false,
            onClick = { callbacks.onOpenEpisodes(row) },
        )
    }
    info.onReviews?.let { onReviews ->
        actions += TvDetailAction(
            icon = painterResource(R.drawable.ic_rate_review_24),
            contentDescription = stringResource(R.string.pgc2_review),
            checked = false,
            onClick = onReviews,
        )
    }
    actions += TvDetailAction(
        icon = painterResource(if (actionsVm.liked) R.drawable.ic_thumb_up_24 else R.drawable.ic_thumb_up_outlined_24),
        contentDescription = stringResource(R.string.video_detail_like),
        checked = actionsVm.liked,
        onClick = { actionsVm.toggleLike() },
        hold = rememberTripleHold(actionsVm, dialogs),
    )
    actions += TvDetailAction(
        icon = painterResource(R.drawable.ic_more_horiz_24),
        contentDescription = stringResource(R.string.pgc2_more),
        checked = false,
        onClick = { dialogs.more = true },
    )
    return actions
}

@Composable
private fun TvMoreMenu(
    title: String,
    actionsVm: VideoActionsViewModel,
    dialogs: DetailDialogs,
    onDownload: () -> Unit,
) {
    BvActionMenu(
        actions = listOf(
            BvAction(
                label = stringResource(R.string.video_detail_coin),
                icon = R.drawable.ic_coin_24,
                checked = actionsVm.coinCount > 0,
                onClick = { onCoinClick(actionsVm, dialogs) },
            ),
            BvAction(
                label = stringResource(R.string.video_detail_favorite),
                icon = if (actionsVm.favoured) R.drawable.ic_star_24 else R.drawable.ic_star_outlined_24,
                checked = actionsVm.favoured,
                onClick = { onFavoriteClick(actionsVm, dialogs) },
            ),
            BvAction(
                label = stringResource(R.string.video_detail_to_view),
                icon = R.drawable.ic_watch_later_outlined_24,
                checked = actionsVm.inToView,
                onClick = { actionsVm.toggleToView() },
            ),
            BvAction(
                label = stringResource(R.string.offline_cache),
                icon = R.drawable.ic_download_outlined_24,
                onClick = onDownload,
            ),
        ),
        onDismiss = { dialogs.more = false },
        title = title,
    )
}

/** 播放器下面的一条：为什么不能看，或者只能试看 */
@Composable
private fun LimitStrip(text: String?, corner: Dp) {
    if (text == null) return
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(scheme.tertiaryContainer, RoundedCornerShape(corner))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_info_24),
            contentDescription = null,
            tint = scheme.onTertiaryContainer,
            modifier = Modifier.size(18.dp),
        )
        Text(text, style = BvType.Label, color = scheme.onTertiaryContainer, modifier = Modifier.weight(1f))
    }
}

// ---------- 选集 ----------

internal const val EPISODES_PER_SEGMENT = 50

/** 「51-100」。没有集数的用排第几 */
internal fun segmentName(
    episodes: List<DetailEpisode>,
    all: List<DetailEpisode>,
    numbers: Map<Int, String>,
): String {
    fun name(episode: DetailEpisode) = numbers[episode.epid] ?: (all.indexOf(episode) + 1).toString()
    val first = name(episodes.first())
    val last = name(episodes.last())
    return if (first == last) first else "$first-$last"
}

/** 选集：几组之间切换，超过 50 集分段，可以倒序；打开时停在正在看的那一集 */
@Composable
private fun SeasonEpisodeSheet(
    rows: List<DetailEpisodeRow>,
    info: SeasonPageInfo,
    initialRowKey: String,
    currentCid: Long,
    onPlay: (DetailEpisodeRow, DetailEpisode) -> Unit,
    onDismiss: () -> Unit,
) {
    val currentRow = rows.firstOrNull { row -> currentCid != 0L && row.episodes.any { it.cid == currentCid } }
    var rowKey by remember { mutableStateOf(initialRowKey) }
    var reversed by rememberSaveable { mutableStateOf(false) }
    val row = rows.firstOrNull { it.key == rowKey } ?: rows.first()
    val segments = remember(row, reversed) {
        (if (reversed) row.episodes.asReversed() else row.episodes).chunked(EPISODES_PER_SEGMENT)
    }
    val currentSegment = segments.indexOfFirst { part -> currentCid != 0L && part.any { it.cid == currentCid } }
    var picked by remember(segments) { mutableIntStateOf(currentSegment.coerceAtLeast(0)) }
    val shown = segments.getOrElse(picked) { emptyList() }
    val currentIndex = shown.indexOfFirst { currentCid != 0L && it.cid == currentCid }

    val listState = rememberLazyListState()
    val segmentState = rememberLazyListState()
    val focus = remember { FocusRequester() }
    // 点「正在看」时，已经在那一段也要滚过去
    var locate by remember { mutableIntStateOf(0) }
    LaunchedEffect(segments, picked, locate) {
        listState.scrollToItem((currentIndex - 2).coerceAtLeast(0))
        segmentState.scrollToItem((picked - 1).coerceAtLeast(0))
    }
    val isTv = LocalDeviceProfile.current.isTv
    LaunchedEffect(locate) {
        if (!isTv) return@LaunchedEffect
        repeat(3) { withFrameNanos { } }
        focus.tryRequestFocus()
    }

    BvOverlay(onDismiss = onDismiss, maxWidth = 560.dp, tvWidth = 440.dp, autoFocus = false) {
        BvOverlayHeader(
            title = row.title,
            subtitle = stringResource(R.string.pgc2_episode_total, row.episodes.size),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (currentRow != null) {
                    BvButton(
                        text = stringResource(R.string.pgc2_locate),
                        onClick = {
                            rowKey = currentRow.key
                            if (currentRow.key == row.key) picked = currentSegment.coerceAtLeast(0)
                            locate++
                        },
                        style = BvButtonStyle.Tonal,
                        height = 36.dp,
                        horizontalPadding = 14.dp,
                    )
                }
                BvButton(
                    text = stringResource(if (reversed) R.string.pgc2_order_normal else R.string.pgc2_order_reversed),
                    onClick = { reversed = !reversed },
                    style = BvButtonStyle.Tonal,
                    height = 36.dp,
                    horizontalPadding = 14.dp,
                )
            }
        }
        if (rows.size > 1) {
            LazyRow(
                Modifier
                    .padding(bottom = 8.dp)
                    .horizontalBleed(16.dp)
                    .focusGroup(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(rows, key = { _, it -> it.key }) { _, item ->
                    BvChip(item.title, selected = item.key == row.key, onClick = { rowKey = item.key })
                }
            }
        }
        if (segments.size > 1) {
            LazyRow(
                Modifier
                    .padding(bottom = 8.dp)
                    .horizontalBleed(16.dp)
                    .focusGroup(),
                state = segmentState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(segments) { index, part ->
                    BvChip(
                        segmentName(part, row.episodes, info.numbers),
                        selected = index == picked,
                        onClick = { picked = index },
                    )
                }
            }
        }
        TvColumnPivot {
            LazyColumn(
                Modifier
                    .weight(1f, fill = false)
                    .focusGroup(),
                state = listState,
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(shown, key = { index, it -> safeLazyKey(it.cid, index) }) { index, episode ->
                    val playing = index == currentIndex
                    val focused = index == currentIndex.coerceAtLeast(0)
                    BvListItem(
                        title = episode.title,
                        subtitle = info.badges[episode.epid],
                        selected = playing,
                        icon = if (playing) painterResource(R.drawable.ic_play_arrow_24) else null,
                        iconContainerColor = MaterialTheme.colorScheme.primary,
                        iconContentColor = MaterialTheme.colorScheme.onPrimary,
                        onClick = {
                            onDismiss()
                            onPlay(row, episode)
                        },
                        trailing = if (episode.durationMs > 0) {
                            { Text(formatDuration(episode.durationMs), style = BvType.Label) }
                        } else null,
                        focusScale = 1.02f,
                        modifier = if (focused) Modifier.focusRequester(focus) else Modifier,
                    )
                }
            }
        }
    }
}
