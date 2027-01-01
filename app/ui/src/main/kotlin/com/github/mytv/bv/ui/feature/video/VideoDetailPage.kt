package com.github.mytv.bv.ui.feature.video

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.ui.feature.player.SendDanmakuSheet
import dev.aaa1115910.biliapi.repositories.VideoDetailRepository
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.offline.OfflineTarget
import com.github.mytv.bv.player.entity.VideoListItemData
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberFoldPanes
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.theme.CoverTheme
import com.github.mytv.bv.ui.feature.favorite.FavoritePickSheet
import com.github.mytv.bv.ui.feature.player.PictureInPicture
import com.github.mytv.bv.ui.feature.player.PlayRequest
import com.github.mytv.bv.ui.feature.player.VideoDownloadDialog
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.VideoPlayerV3ViewModel
import com.github.mytv.bv.viewmodel.video.VideoActionsViewModel
import kotlinx.coroutines.launch

/**
 * 视频详情与番剧详情共用的页面骨架：CoverTheme、加载 / 失败占位、三种布局分派、
 * 投币 / 收藏 / 分 P 抽屉 / 回复 / 图片预览 / 简介等弹出层，以及操作结果提示。
 *
 * @param ui 界面数据，null 表示还在加载
 * @param likes / coins / favorites 视频统计数（番剧传 null）
 * @param tvPlayLabel / onTvPlay 电视「▶ 继续 … / ▶ 播放」按钮
 * @param tvLastAction 电视第 5 个图标按钮（视频：UP 主；番剧：追番）
 */
@Composable
internal fun DetailPage(
    ui: DetailUi?,
    loadError: String?,
    onRetry: () -> Unit,
    follow: DetailFollow?,
    actionsVm: VideoActionsViewModel,
    likes: Int?,
    coins: Int?,
    favorites: Int?,
    shareTitle: String,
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
    tvLastAction: TvDetailAction,
    ownerName: String,
    onBeforePlay: (PlayRequest) -> Unit,
    onPlayerLoadNewVideo: (VideoListItemData) -> Unit,
    /** 打开「缓存到这台设备」时默认选中的视频；内嵌播放器在放时以正在放的为准 */
    offlineTarget: OfflineTarget? = null,
) {
    val profile = LocalDeviceProfile.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 折叠分区：竖向分隔把画面与评论分成左右逻辑页；横向分隔把画面放上半屏、控制放下半屏
    val foldPanes = rememberFoldPanes()
    val verticalPanes = foldPanes?.takeIf { it.vertical && it.isUsable(360.dp) }
    val tabletopPanes = foldPanes?.takeIf { !it.vertical && it.isUsable(240.dp) }
    val dialogs = remember { DetailDialogs() }
    val pictures = rememberCommentPictures()
    val commentPlayer = rememberCommentPlayer(playerVm)
    var showReplies by remember { mutableStateOf(false) }
    var showDownload by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(actionsVm) {
        actionsVm.events.collect { event -> context.showActionEvent(event) }
    }

    val onShare: () -> Unit = { shareVideo(context, shareTitle, shareUrl) }
    val onDownload: () -> Unit = { showDownload = true }
    var sendingDanmaku by remember { mutableStateOf(false) }
    val callbacks = remember(handlers, dialogs, commentVm, scope, pictures, context) {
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
                ui == null && loadError != null -> DetailEmptyBox {
                    PageMessage(message = loadError, onRetry = onRetry)
                }

                ui == null -> DetailEmptyBox { FullPageLoading() }

                profile.isTv -> {
                    val likeLabel = stringResource(R.string.video_detail_like)
                    val coinLabel = stringResource(R.string.video_detail_coin)
                    val favoriteLabel = stringResource(R.string.video_detail_favorite)
                    val toViewLabel = stringResource(R.string.video_detail_to_view)
                    val triple = rememberTripleHold(actionsVm, dialogs)
                    VideoDetailTv(
                        ui = ui,
                        playLabel = tvPlayLabel,
                        onPlayDefault = onTvPlay,
                        actions = listOf(
                            TvDetailAction(
                                icon = if (actionsVm.liked) painterResource(R.drawable.ic_thumb_up_24) else painterResource(R.drawable.ic_thumb_up_outlined_24),
                                contentDescription = likeLabel,
                                checked = actionsVm.liked,
                                onClick = { actionsVm.toggleLike() },
                                hold = triple,
                            ),
                            TvDetailAction(
                                icon = painterResource(R.drawable.ic_coin_24),
                                contentDescription = coinLabel,
                                checked = actionsVm.coinCount > 0,
                                onClick = { onCoinClick(actionsVm, dialogs) },
                            ),
                            TvDetailAction(
                                icon = if (actionsVm.favoured) painterResource(R.drawable.ic_star_24) else painterResource(R.drawable.ic_star_outlined_24),
                                contentDescription = favoriteLabel,
                                checked = actionsVm.favoured,
                                onClick = { onFavoriteClick(actionsVm, dialogs) },
                                hold = rememberFavoriteHold(actionsVm, dialogs),
                            ),
                            TvDetailAction(
                                icon = if (actionsVm.inToView) painterResource(R.drawable.ic_watch_later_24) else painterResource(R.drawable.ic_watch_later_outlined_24),
                                contentDescription = toViewLabel,
                                checked = actionsVm.inToView,
                                onClick = { actionsVm.toggleToView() },
                            ),
                            TvDetailAction(
                                icon = painterResource(R.drawable.ic_download_outlined_24),
                                contentDescription = stringResource(R.string.offline_cache),
                                checked = false,
                                onClick = onDownload,
                            ),
                            tvLastAction,
                        ),
                        currentCid = tvCurrentCid,
                        callbacks = callbacks,
                        onShowDescription = { dialogs.description = true },
                    )
                }

                else -> {
                    val actionItems = rememberDetailActionItems(
                        vm = actionsVm,
                        likes = likes,
                        coins = coins,
                        favorites = favorites,
                        dialogs = dialogs,
                        onShare = onShare,
                    )
                    val touchLayout = if (verticalPanes != null) DeviceLayout.Tablet else profile.layout
                    TouchDetailHost(
                        layout = touchLayout,
                        holder = holder,
                        playerVm = playerVm,
                        args = EmbeddedPlayerArgs(
                            cover = ui.cover,
                            ownerName = ownerName,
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
                                ui = ui,
                                follow = follow,
                                actionItems = actionItems,
                                currentCid = touchCurrentCid,
                                commentVm = commentVm,
                                callbacks = callbacks,
                                playerSlot = slot,
                            )
                        },
                        tablet = { slot ->
                            VideoDetailTablet(
                                ui = ui,
                                follow = follow,
                                actionItems = actionItems,
                                currentCid = touchCurrentCid,
                                commentVm = commentVm,
                                callbacks = callbacks,
                                foldPanes = verticalPanes,
                                playerSlot = slot,
                            )
                        },
                        tabletop = { slot, onEnterFullScreen ->
                            val panes = tabletopPanes
                            if (panes != null) {
                                VideoDetailTabletop(
                                    ui = ui,
                                    follow = follow,
                                    actionItems = actionItems,
                                    currentCid = touchCurrentCid,
                                    commentVm = commentVm,
                                    callbacks = callbacks,
                                    panes = panes,
                                    playerVm = playerVm,
                                    onEnterFullScreen = onEnterFullScreen,
                                    playerSlot = slot,
                                )
                            }
                        },
                    )
                }
            }

            // ---------------------------------------------------------------- 弹出层
            if (dialogs.coin) {
                CoinDialog(actionsVm) { dialogs.coin = false }
            }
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
            if (ui != null) {
                val rowKey = dialogs.episodesRow
                if (rowKey != null && ui.rows.isNotEmpty()) {
                    EpisodeSheet(
                        rows = ui.rows,
                        initialRowKey = rowKey,
                        currentCid = touchCurrentCid,
                        onPlay = { row, episode -> handlers.onPlay(row, episode) },
                        onDismiss = { dialogs.episodesRow = null },
                    )
                }
                if (dialogs.description && profile.isTv) {
                    TvDescriptionDialog(
                        title = ui.title,
                        description = ui.description,
                        onDismiss = { dialogs.description = false },
                    )
                }
            }
            if (dialogs.more) {
                DetailMoreSheet(
                    actionsVm,
                    onShare = onShare,
                    onDownload = onDownload,
                    onDismiss = { dialogs.more = false },
                    onEnterPictureInPicture = PictureInPicture.enterAction,
                )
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
        }
    }
}
