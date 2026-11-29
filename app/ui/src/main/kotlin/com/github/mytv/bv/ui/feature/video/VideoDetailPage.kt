package com.github.mytv.bv.ui.feature.video

import android.widget.Toast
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
import dev.aaa1115910.biliapi.repositories.VideoDetailRepository
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.download.VideoDownloader
import com.github.mytv.bv.player.entity.VideoListItemData
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberFoldPanes
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.theme.CoverTheme
import com.github.mytv.bv.ui.feature.player.PlayRequest
import com.github.mytv.bv.ui.feature.player.VideoDownloadDialog
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.VideoPlayerV3ViewModel
import com.github.mytv.bv.viewmodel.video.VideoActionsViewModel
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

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
) {
    val profile = LocalDeviceProfile.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloader: VideoDownloader = koinInject()
    // 折叠分区：竖向分隔把画面与评论分成左右逻辑页；横向分隔把画面放上半屏、控制放下半屏
    val foldPanes = rememberFoldPanes()
    val verticalPanes = foldPanes?.takeIf { it.vertical && it.isUsable(360.dp) }
    val tabletopPanes = foldPanes?.takeIf { !it.vertical && it.isUsable(240.dp) }
    val dialogs = remember { DetailDialogs() }
    val pictures = rememberCommentPictures()
    var showReplies by remember { mutableStateOf(false) }
    var showDownload by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(actionsVm) {
        actionsVm.events.collect { event -> context.showActionEvent(event) }
    }

    val onShare: () -> Unit = { shareVideo(context, shareTitle, shareUrl) }
    val noQualityText = stringResource(R.string.video_detail_download_no_quality)
    val onDownload: () -> Unit = {
        // 清晰度列表为空时没有可选档位，直接提示，别弹一个空列表
        if (playerVm.availableQuality.isEmpty()) {
            Toast.makeText(context, noQualityText, Toast.LENGTH_SHORT).show()
        } else {
            showDownload = true
        }
    }
    val sendDanmakuUnsupported = stringResource(R.string.video_detail_send_danmaku_unsupported)
    val callbacks = remember(handlers, dialogs, commentVm, scope, pictures, context, sendDanmakuUnsupported) {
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
            onSendDanmaku = { Toast.makeText(context, sendDanmakuUnsupported, Toast.LENGTH_SHORT).show() },
        )
    }

    CoverTheme(ui?.cover, forceDark = profile.isTv) {
        CommentPicturePreviewerHost(state = pictures, modifier = Modifier.fillMaxSize()) {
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
                            ),
                            TvDetailAction(
                                icon = if (actionsVm.inToView) painterResource(R.drawable.ic_watch_later_24) else painterResource(R.drawable.ic_watch_later_outlined_24),
                                contentDescription = toViewLabel,
                                checked = actionsVm.inToView,
                                onClick = { actionsVm.toggleToView() },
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
            if (dialogs.favorite) {
                FavoriteDialog(actionsVm) { dialogs.favorite = false }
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
                )
            }
            if (showDownload) {
                VideoDownloadDialog(
                    qualities = playerVm.availableQuality,
                    currentQuality = playerVm.currentQuality,
                    onConfirm = { quality ->
                        showDownload = false
                        scope.launch {
                            val result = downloader.download(
                                context = context,
                                request = VideoDownloader.Request(
                                    aid = playerVm.playingAid,
                                    cid = playerVm.currentCid,
                                    epid = playerVm.playingEpid.takeIf { it != 0 },
                                    title = playerVm.title,
                                    partTitle = playerVm.partTitle,
                                    quality = quality,
                                    // 港台番剧必须跟着播放时的区域，否则解析到大陆 CDN 会 403
                                    proxyArea = playerVm.proxyArea,
                                ),
                            )
                            val text = when (result) {
                                is VideoDownloader.Result.Started ->
                                    context.getString(R.string.video_detail_download_started)
                                // 下载器给的是可操作原因（需要购买 / 没有流 / 系统服务不可用）
                                is VideoDownloader.Result.Failed ->
                                    result.message.ifBlank {
                                        context.getString(R.string.video_detail_download_failed)
                                    }
                            }
                            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDismiss = { showDownload = false },
                )
            }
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
