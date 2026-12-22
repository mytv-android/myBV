package com.github.mytv.bv.ui.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.reply.Comment
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.compactCount
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.comment.CommentActionHost
import com.github.mytv.bv.ui.feature.comment.CommentCard
import com.github.mytv.bv.ui.feature.comment.rememberCommentActions
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.ui.feature.video.CommentLoadRetry
import com.github.mytv.bv.ui.feature.video.CommentSortChips
import com.github.mytv.bv.ui.feature.video.SortChips
import com.github.mytv.bv.ui.feature.video.prepareReplies
import com.github.mytv.bv.ui.feature.video.rememberCommentPlayer
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.VideoPlayerV3ViewModel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/**
 * 电视播放器的评论面板（控制栏「评论」按钮）：右侧面板（top/end/bottom 16，圆角 28，surfaceContainer），
 * 排序、过滤、写评论 + 评论列表。确认键看回复，长按确认键出操作菜单，返回键逐层退出。
 */
@Composable
internal fun TvCommentsPanel(
    commentVm: CommentViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onPictureClick: ((List<Picture>, Int) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val firstRequester = remember { FocusRequester() }
    val backRequester = remember { FocusRequester() }
    // 长评论展开状态：按 rpid 记录，切换排序 / 加载更多后保持
    val expandedComments = remember { mutableStateMapOf<Long, Boolean>() }
    // 和播放页是同一个实例：评论里的时间点直接控制正在放的视频
    val playerVm: VideoPlayerV3ViewModel = koinViewModel()
    val actions = rememberCommentActions(commentVm, onPictureClick, rememberCommentPlayer(playerVm))
    // 楼中楼：非空时列表切换为「根评论 + 回复」，返回键先退回评论列表
    var replyRoot by remember { mutableStateOf<Comment?>(null) }
    // 打开楼中楼的那条一级评论：返回时把焦点还给它
    var replyRootSource by remember { mutableStateOf<Comment?>(null) }
    val restoreRequester = remember { FocusRequester() }

    fun openReplies(comment: Comment) {
        // 记下来源，从楼中楼返回时焦点回到这条
        replyRootSource = comment
        commentVm.prepareReplies(comment)
        replyRoot = comment
        scope.launch { commentVm.refreshReplies() }
    }

    BackHandler {
        if (replyRoot != null) replyRoot = null else onDismiss()
    }

    LaunchedEffect(commentVm.replyRootComment) {
        // 根评论被删掉了
        if (replyRoot != null && commentVm.replyRootComment == null) replyRoot = null
    }

    LaunchedEffect(Unit) {
        runCatching { firstRequester.requestFocus() }
    }

    LaunchedEffect(replyRoot) {
        if (replyRoot != null) {
            listState.scrollToItem(0)
            runCatching { backRequester.requestFocus() }
        } else {
            // 楼中楼的「返回」按钮和整个楼中楼列表是一起离开组合的，焦点不显式交回去
            // 就会掉到播放器控制栏（暂停键）上，一级评论接着往下翻不动。回到打开时的那条，
            // 不在当前列表里（切换过排序 / 被移出视野）就退回排序栏。
            val source = replyRootSource ?: return@LaunchedEffect
            val index = commentVm.comments.indexOfFirst { it.rpid == source.rpid }
            if (index >= 0) {
                runCatching { listState.scrollToItem(index) }
                // 列表要把这条重新组合出来，FocusRequester 才挂得上节点；最多等几帧
                var focused = false
                var frames = 0
                while (!focused && frames < 4) {
                    withFrameNanos { }
                    focused = restoreRequester.tryRequestFocus()
                    frames++
                }
                if (!focused) firstRequester.tryRequestFocus()
            } else {
                firstRequester.tryRequestFocus()
            }
        }
    }

    LaunchedEffect(commentVm.commentId, replyRoot) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            (info.totalItemsCount > 0 && last > info.totalItemsCount - 6) to info.totalItemsCount
        }.distinctUntilChanged().collect { (nearEnd, _) ->
            if (!nearEnd) return@collect
            if (replyRoot == null) {
                if (commentVm.hasMoreComments && !commentVm.updatingComments && !commentVm.commentsLoadFailed) {
                    commentVm.loadMoreComment()
                }
            } else if (commentVm.hasMoreReplies && !commentVm.updatingReplies &&
                !commentVm.refreshingReplies && !commentVm.repliesLoadFailed
            ) {
                commentVm.loadMoreReplies()
            }
        }
    }

    Box(
        modifier
            .fillMaxHeight()
            .padding(16.dp)
            .width(430.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = 22.dp, start = 22.dp, end = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .focusRestorer()
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val root = replyRoot
                if (root != null) {
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_arrow_back_24),
                        contentDescription = stringResource(R.string.ds_back),
                        onClick = { replyRoot = null },
                        modifier = Modifier.focusRequester(backRequester),
                        size = 36.dp,
                        iconSize = 20.dp,
                    )
                }
                Text(
                    text = if (root != null) {
                        stringResource(R.string.comment_reply_total, commentVm.rpCount)
                    } else {
                        val label = stringResource(R.string.player_screen_comments)
                        commentVm.commentTotal?.let { "$label ${compactCount(it.toLong())}" } ?: label
                    },
                    modifier = Modifier.weight(1f),
                    style = BvType.Section,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (root != null) {
                    SortChips(selected = commentVm.replySort) { sort ->
                        scope.launch { commentVm.switchReplySort(sort) }
                    }
                } else {
                    CommentSortChips(commentVm, Modifier.focusRequester(firstRequester))
                }
                BvIconButton(
                    icon = painterResource(R.drawable.ic_edit_24),
                    contentDescription = stringResource(R.string.comment_write),
                    onClick = { actions.write(root) },
                    style = BvIconButtonStyle.Tonal,
                    size = 36.dp,
                    iconSize = 20.dp,
                )
            }
            TvColumnPivot {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val root = replyRoot
                    if (root != null) {
                        val rootComment = commentVm.replyRootComment ?: root
                        item(key = "replyRoot", contentType = "replyRoot") {
                            CommentCard(rootComment, actions, maxLines = Int.MAX_VALUE)
                        }
                        itemsIndexed(
                            items = commentVm.replies,
                            key = { index, reply -> safeLazyKey(reply.rpid, index) },
                            contentType = { _, _ -> "reply" },
                        ) { _, reply ->
                            CommentCard(reply, actions, maxLines = Int.MAX_VALUE)
                        }
                        if (commentVm.updatingReplies || commentVm.refreshingReplies) {
                            item(contentType = "loading") { LoadMoreIndicator() }
                        } else if (commentVm.repliesLoadFailed) {
                            item(key = "retry") {
                                CommentLoadRetry { scope.launch { commentVm.loadMoreReplies() } }
                            }
                        } else if (commentVm.replies.isEmpty()) {
                            item(key = "empty") {
                                Text(
                                    stringResource(R.string.player_screen_comments_empty),
                                    modifier = Modifier.padding(8.dp),
                                    style = BvType.Small,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = commentVm.comments,
                            key = { index, comment -> safeLazyKey(comment.rpid, index) },
                            contentType = { _, _ -> "comment" },
                        ) { _, comment ->
                            CommentCard(
                                comment = comment,
                                actions = actions,
                                // 楼中楼返回时的焦点落点
                                modifier = if (replyRootSource?.rpid == comment.rpid) {
                                    Modifier.focusRequester(restoreRequester)
                                } else {
                                    Modifier
                                },
                                maxLines = 8,
                                onOpenReplies = if (comment.repliesCount > 0) {
                                    { openReplies(comment) }
                                } else null,
                                // 没有回复也没有图片时，确认键展开 / 收起长评论
                                textExpanded = expandedComments[comment.rpid] == true,
                                onToggleTextExpand = {
                                    expandedComments[comment.rpid] = expandedComments[comment.rpid] != true
                                },
                            )
                        }
                        if (commentVm.updatingComments) {
                            item(contentType = "loading") { LoadMoreIndicator() }
                        } else if (commentVm.commentsLoadFailed) {
                            item(key = "retry") {
                                CommentLoadRetry { scope.launch { commentVm.loadMoreComment() } }
                            }
                        } else if (commentVm.comments.isEmpty()) {
                            item(key = "empty") {
                                Text(
                                    stringResource(R.string.player_screen_comments_empty),
                                    modifier = Modifier.padding(8.dp),
                                    style = BvType.Small,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    CommentActionHost(actions, onOpenReplies = ::openReplies)
}
