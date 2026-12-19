package com.github.mytv.bv.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import dev.aaa1115910.biliapi.entity.reply.Comment
import dev.aaa1115910.biliapi.entity.reply.CommentPage
import dev.aaa1115910.biliapi.entity.reply.CommentRepliesData
import dev.aaa1115910.biliapi.entity.reply.CommentReplyPage
import dev.aaa1115910.biliapi.entity.reply.CommentSort
import dev.aaa1115910.biliapi.entity.reply.CommentsData
import dev.aaa1115910.biliapi.repositories.CommentRepository
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fException
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.toast
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

@KoinViewModel
class CommentViewModel(
    private val commentRepository: CommentRepository
) : ViewModel() {
    companion object {
        val logger = KotlinLogging.logger {}
    }

    var commentId = 0L
    var commentType = 0L

    val comments = mutableStateListOf<Comment>()
    val replies = mutableStateListOf<Comment>()
    var replyRootComment by mutableStateOf<Comment?>(null)

    var rpid by mutableLongStateOf(0L)
    var rpCount by mutableIntStateOf(0)

    var nextCommentPage = CommentPage()
    var nextCommentReplyPage = CommentReplyPage()

    var commentSort by mutableStateOf(CommentSort.Hot)
    var replySort by mutableStateOf(CommentSort.Time)

    var hasMoreComments by mutableStateOf(true)
    var hasMoreReplies by mutableStateOf(true)
    var refreshingComments by mutableStateOf(false)
    var refreshingReplies by mutableStateOf(false)
    var updatingComments by mutableStateOf(false)
    var updatingReplies by mutableStateOf(false)
    var commentsLoadFailed by mutableStateOf(false)
        private set
    var repliesLoadFailed by mutableStateOf(false)
        private set

    private val commentsLoadMutex = Mutex()
    private val repliesLoadMutex = Mutex()

    internal var commentsRequestOverride: (suspend () -> CommentsData)? = null
    internal var repliesRequestOverride: (suspend () -> CommentRepliesData)? = null

    suspend fun loadMoreComment() {
        commentsLoadMutex.withLock { loadMoreCommentLocked() }
    }

    private suspend fun loadMoreCommentLocked() {
        if (!hasMoreComments) {
            refreshingComments = false
            return
        }
        updatingComments = true
        commentsLoadFailed = false
        logger.fInfo { "Load more comments: [commentId=$commentId, commentType=$commentType, page=$nextCommentPage]" }
        try {
            val commentsData = commentsRequestOverride?.invoke() ?: commentRepository.getComments(
                id = commentId,
                type = commentType,
                page = nextCommentPage,
                sort = commentSort,
                preferApiType = Prefs.apiType
            )
            nextCommentPage = commentsData.nextPage
            hasMoreComments = commentsData.hasNext
            val firstPage = comments.isEmpty()
            // 接口把置顶评论单独返回：只在第一页插到列表最前
            if (firstPage) {
                comments.addAll(commentsData.topReplies)
            }
            // 按 rpid 去重，避免置顶评论同时出现在普通列表 / 分页重复
            val knownIds = comments.mapTo(HashSet()) { it.rpid }
            commentsData.comments.forEach { comment ->
                if (knownIds.add(comment.rpid)) comments.add(comment)
            }
            // 若置顶评论混在普通列表中（接口字段标记），稳定排序把置顶挪到最前，其余顺序不变
            if (firstPage) {
                val ordered = comments.sortedByDescending { it.isPinned }
                comments.clear()
                comments.addAll(ordered)
            }
            delay(300)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            commentsLoadFailed = true
            logger.fException(e) { "Load more comments failed" }
            withContext(Dispatchers.Main) {
                "加载评论失败：${e.localizedMessage}".toast(BVApp.context)
            }
        } finally {
            updatingComments = false
            refreshingComments = false
        }
    }

    suspend fun switchCommentSort(newSort: CommentSort) {
        logger.fInfo { "Switch comment sort to ${newSort.name}" }
        commentSort = newSort
        refreshComments()
    }

    suspend fun refreshComments() {
        commentsLoadMutex.withLock {
            refreshingComments = true
            logger.fInfo { "refresh comments" }
            nextCommentPage = CommentPage()
            hasMoreComments = true
            comments.clear()
            loadMoreCommentLocked()
        }
    }

    suspend fun loadMoreReplies() {
        repliesLoadMutex.withLock { loadMoreRepliesLocked() }
    }

    private suspend fun loadMoreRepliesLocked() {
        if (!hasMoreReplies) {
            refreshingReplies = false
            return
        }
        updatingReplies = true
        repliesLoadFailed = false
        logger.fInfo { "Load more replies, commentId=$commentId, commentType=$commentType, page=$nextCommentReplyPage" }
        try {
            val commentRepliesData = repliesRequestOverride?.invoke() ?: commentRepository.getCommentReplies(
                rpid = rpid,
                type = commentType,
                commentId = commentId,
                page = nextCommentReplyPage,
                sort = replySort,
                preferApiType = Prefs.apiType
            )
            nextCommentReplyPage = commentRepliesData.nextPage
            hasMoreReplies = commentRepliesData.hasNext
            if (replyRootComment == null) replyRootComment = commentRepliesData.rootComment
            replies.addAll(commentRepliesData.replies)
            delay(300)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            repliesLoadFailed = true
            logger.fException(e) { "Load more replies failed" }
            // 首屏就失败时提示：楼中楼此时只有根评论，不提示的话表现为「回复看不到」。
            if (replies.isEmpty()) {
                withContext(Dispatchers.Main) {
                    "加载回复失败：${e.localizedMessage}".toast(BVApp.context)
                }
            }
        } finally {
            updatingReplies = false
            refreshingReplies = false
        }
    }

    suspend fun switchReplySort(newSort: CommentSort) {
        logger.fInfo { "Switch reply sort to ${newSort.name}" }
        replySort = newSort
        refreshReplies()
    }

    suspend fun refreshReplies() {
        repliesLoadMutex.withLock {
            refreshingReplies = true
            logger.fInfo { "refresh replies" }
            nextCommentReplyPage = CommentReplyPage()
            hasMoreReplies = true
            replies.clear()
            loadMoreRepliesLocked()
        }
    }
}
