package com.github.mytv.bv.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.entity.reply.Comment
import dev.aaa1115910.biliapi.entity.reply.CommentPage
import dev.aaa1115910.biliapi.entity.reply.CommentRepliesData
import dev.aaa1115910.biliapi.entity.reply.CommentReplyPage
import dev.aaa1115910.biliapi.entity.reply.CommentSort
import dev.aaa1115910.biliapi.entity.reply.CommentSubject
import dev.aaa1115910.biliapi.entity.reply.CommentsData
import dev.aaa1115910.biliapi.repositories.CommentRepository
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.util.CommentFilter
import com.github.mytv.bv.util.CommentPrefs
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fException
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.readableMessage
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

    /** 当前评论区的 UP 主、能不能发言、输入框提示语；还没加载时全是缺省值 */
    var subject by mutableStateOf(CommentSubject())
        private set
    private var subjectOwner = 0L

    /** 评论总数（含楼中楼）；接口没给时为 null */
    var commentTotal by mutableStateOf<Int?>(null)
        private set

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
    internal var apiTypeProvider: () -> ApiType = { Prefs.apiType }

    /** 用户设的过滤规则；读不到就当没设 */
    private suspend fun currentFilter(): CommentFilter =
        runCatching { CommentPrefs.filter() }.getOrElse { if (it is CancellationException) throw it else CommentFilter() }

    private var commentsApiType: ApiType? = null
    private var repliesApiType: ApiType? = null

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
        val apiType = apiTypeProvider()
        if (commentsApiType != null && commentsApiType != apiType) {
            // 游标格式随接口不同：旧接口的 offset 不能喂给新接口，切接口后从头拉
            logger.fInfo { "Comment api changed: [$commentsApiType -> $apiType], reset comments" }
            nextCommentPage = CommentPage()
            comments.clear()
            hasMoreComments = true
        }
        commentsApiType = apiType
        val requestedPage = nextCommentPage
        val requestedId = commentId
        val requestedType = commentType
        if (subjectOwner != requestedId) {
            subject = CommentSubject()
            commentTotal = null
            subjectOwner = requestedId
        }
        logger.fInfo { "Load more comments: [apiType=$apiType, commentId=$commentId, commentType=$commentType, page=$requestedPage]" }
        try {
            val commentsData = commentsRequestOverride?.invoke() ?: commentRepository.getComments(
                id = requestedId,
                type = requestedType,
                page = requestedPage,
                sort = commentSort,
                preferApiType = apiType
            )
            if (commentId != requestedId || commentType != requestedType) {
                logger.fInfo { "Discard stale comments: [from=$requestedId/$requestedType, current=$commentId/$commentType]" }
                return
            }
            val nextPage = commentsData.nextPage
            subject = commentsData.subject
            commentsData.totalCount?.takeIf { it > 0 }?.let { commentTotal = it }
            val firstPage = comments.isEmpty()
            // 接口把置顶评论单独返回：只在第一页插到列表最前
            if (firstPage) {
                comments.addAll(commentsData.topReplies)
            }
            // 按 rpid 去重，避免置顶评论同时出现在普通列表 / 分页重复
            val knownIds = comments.mapTo(HashSet()) { it.rpid }
            val filter = currentFilter()
            commentsData.comments.forEach { comment ->
                if (knownIds.add(comment.rpid) && !filter.hides(comment)) comments.add(comment)
            }
            // 若置顶评论混在普通列表中（接口字段标记），稳定排序把置顶挪到最前，其余顺序不变
            if (firstPage) {
                val ordered = comments.sortedByDescending { it.isPinned }
                comments.clear()
                comments.addAll(ordered)
            }
            nextCommentPage = nextPage
            val hasValidCursor = when (apiType) {
                ApiType.Web -> nextPage.nextWebPage.isNotBlank()
                ApiType.App -> nextPage.nextAppPage.isNotBlank()
            }
            val reachedEnd = commentsData.totalCount?.let { comments.size >= it } ?: false
            hasMoreComments = commentsData.hasNext && hasValidCursor &&
                nextPage != requestedPage && !reachedEnd
            delay(300)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            commentsLoadFailed = true
            logger.fException(e) { "Load more comments failed" }
            withContext(Dispatchers.Main) {
                "加载评论失败：${e.readableMessage()}".toast(BVApp.context)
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
        val apiType = apiTypeProvider()
        if (repliesApiType != null && repliesApiType != apiType) {
            logger.fInfo { "Reply api changed: [$repliesApiType -> $apiType], reset replies" }
            nextCommentReplyPage = CommentReplyPage()
            replies.clear()
            hasMoreReplies = true
        }
        repliesApiType = apiType
        val requestedPage = nextCommentReplyPage
        val requestedRpid = rpid
        val requestedCommentId = commentId
        val requestedType = commentType
        if (subjectOwner != requestedCommentId) {
            // 从通知直接打开另一个评论区的楼
            subject = CommentSubject()
            commentTotal = null
            subjectOwner = requestedCommentId
        }
        logger.fInfo { "Load more replies: [apiType=$apiType, commentId=$commentId, commentType=$commentType, rpid=$rpid, page=$requestedPage]" }
        try {
            val commentRepliesData = repliesRequestOverride?.invoke() ?: commentRepository.getCommentReplies(
                rpid = requestedRpid,
                type = requestedType,
                commentId = requestedCommentId,
                page = requestedPage,
                sort = replySort,
                preferApiType = apiType
            )
            if (rpid != requestedRpid || commentId != requestedCommentId || commentType != requestedType) {
                logger.fInfo { "Discard stale replies: [from=$requestedCommentId/$requestedRpid, current=$commentId/$rpid]" }
                return
            }
            val nextPage = commentRepliesData.nextPage
            val root = commentRepliesData.rootComment
            // 从通知直接打开一条评论时没有先加载评论区
            if (subject.upMid == 0L) commentRepliesData.subject?.let { subject = it }
            if (replyRootComment == null) replyRootComment = root
            if (root.repliesCount > 0) rpCount = root.repliesCount
            val knownIds = replies.mapTo(HashSet()) { it.rpid }
            replyRootComment?.let { knownIds.add(it.rpid) }
            val filter = currentFilter()
            commentRepliesData.replies.forEach { reply ->
                if (knownIds.add(reply.rpid) && !filter.hides(reply)) replies.add(reply)
            }
            nextCommentReplyPage = nextPage
            val total = root.repliesCount.takeIf { it > 0 } ?: rpCount.takeIf { it > 0 }
            val reachedEnd = total?.let { replies.size >= it } ?: false
            // 楼中楼走哪个接口由排序决定，游标是否有效由仓库层判断
            hasMoreReplies = commentRepliesData.hasNext && nextPage != requestedPage && !reachedEnd
            delay(300)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            repliesLoadFailed = true
            logger.fException(e) { "Load more replies failed" }
            // 首屏就失败时提示：楼中楼此时只有根评论，不提示的话表现为「回复看不到」。
            if (replies.isEmpty()) {
                withContext(Dispatchers.Main) {
                    "加载回复失败：${e.readableMessage()}".toast(BVApp.context)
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

    // ---------- 写操作之后的本地更新 ----------

    /** 改一条评论（列表、楼中楼、根评论里都改）；找不到时什么也不做。 */
    fun updateComment(rpid: Long, transform: (Comment) -> Comment) {
        comments.indexOfFirst { it.rpid == rpid }.takeIf { it >= 0 }?.let { comments[it] = transform(comments[it]) }
        replies.indexOfFirst { it.rpid == rpid }.takeIf { it >= 0 }?.let { replies[it] = transform(replies[it]) }
        replyRootComment?.takeIf { it.rpid == rpid }?.let { replyRootComment = transform(it) }
    }

    fun removeComment(target: Comment) {
        comments.removeAll { it.rpid == target.rpid }
        if (replies.removeAll { it.rpid == target.rpid }) rpCount = (rpCount - 1).coerceAtLeast(0)
        if (target.root > 0L) changeReplyCount(target.root, -1)
        // 楼中楼界面看到根评论没了会自己关掉
        if (replyRootComment?.rpid == target.rpid) replyRootComment = null
    }

    /** 自己刚发的评论。主评论插到置顶评论后面；回复插到楼中楼最前，并给根评论的回复数加一。 */
    fun insertComment(comment: Comment) {
        if (comment.root == 0L) {
            if (comments.any { it.rpid == comment.rpid }) return
            comments.add(comments.indexOfFirst { !it.isPinned }.takeIf { it >= 0 } ?: comments.size, comment)
            return
        }
        changeReplyCount(comment.root, 1)
        if (rpid == comment.root && replies.none { it.rpid == comment.rpid }) {
            replies.add(0, comment)
            rpCount++
        }
    }

    /** 不看某个人的评论：已经显示的也拿掉 */
    suspend fun hideUser(mid: Long) {
        val filter = CommentPrefs.filter()
        CommentPrefs.save(filter.copy(users = filter.users + mid))
        comments.removeAll { it.mid == mid && !it.isPinned }
        replies.removeAll { it.mid == mid }
    }

    /** 置顶 / 取消置顶：同一评论区只有一条 UP 置顶 */
    fun setPinned(rpid: Long, pinned: Boolean) {
        val updated = comments.map {
            when {
                it.rpid == rpid -> it.copy(isPinned = pinned)
                pinned && it.isPinned -> it.copy(isPinned = false)
                else -> it
            }
        }.sortedByDescending { it.isPinned }
        comments.clear()
        comments.addAll(updated)
    }

    private fun changeReplyCount(root: Long, delta: Int) =
        updateComment(root) { it.copy(repliesCount = (it.repliesCount + delta).coerceAtLeast(0)) }
}
