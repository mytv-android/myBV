package com.github.mytv.bv.viewmodel

import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.entity.reply.Comment
import dev.aaa1115910.biliapi.entity.reply.CommentPage
import dev.aaa1115910.biliapi.entity.reply.CommentRepliesData
import dev.aaa1115910.biliapi.entity.reply.CommentReplyPage
import dev.aaa1115910.biliapi.entity.reply.CommentsData
import dev.aaa1115910.biliapi.repositories.AuthRepository
import dev.aaa1115910.biliapi.repositories.ChannelRepository
import dev.aaa1115910.biliapi.repositories.CommentRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommentViewModelTest {
    @Test
    fun `cancelled comment request releases state and next request succeeds`() = runBlocking {
        val vm = commentViewModel()
        val started = CompletableDeferred<Unit>()
        val pending = CompletableDeferred<CommentsData>()
        var requestCount = 0
        vm.commentsRequestOverride = {
            requestCount++
            started.complete(Unit)
            pending.await()
        }

        val request = launch(Dispatchers.Unconfined) { vm.refreshComments() }
        started.await()
        assertTrue(vm.updatingComments)
        assertTrue(vm.refreshingComments)

        request.cancelAndJoin()
        assertFalse(vm.updatingComments)
        assertFalse(vm.refreshingComments)
        assertFalse(vm.commentsLoadFailed)

        val comment = comment(1L)
        vm.commentsRequestOverride = {
            requestCount++
            CommentsData(comments = listOf(comment), hasNext = false)
        }
        vm.loadMoreComment()

        assertEquals(2, requestCount)
        assertEquals(listOf(comment), vm.comments)
        assertFalse(vm.updatingComments)
        assertFalse(vm.refreshingComments)
        assertFalse(vm.commentsLoadFailed)
    }

    @Test
    fun `cancelled replies request releases state and next request succeeds`() = runBlocking {
        val vm = commentViewModel()
        val started = CompletableDeferred<Unit>()
        val pending = CompletableDeferred<CommentRepliesData>()
        var requestCount = 0
        vm.repliesRequestOverride = {
            requestCount++
            started.complete(Unit)
            pending.await()
        }

        val request = launch(Dispatchers.Unconfined) { vm.refreshReplies() }
        started.await()
        assertTrue(vm.updatingReplies)
        assertTrue(vm.refreshingReplies)

        request.cancelAndJoin()
        assertFalse(vm.updatingReplies)
        assertFalse(vm.refreshingReplies)
        assertFalse(vm.repliesLoadFailed)

        val root = comment(10L)
        val reply = comment(11L)
        vm.repliesRequestOverride = {
            requestCount++
            CommentRepliesData(rootComment = root, replies = listOf(reply), hasNext = false)
        }
        vm.loadMoreReplies()

        assertEquals(2, requestCount)
        assertEquals(root, vm.replyRootComment)
        assertEquals(listOf(reply), vm.replies)
        assertFalse(vm.updatingReplies)
        assertFalse(vm.refreshingReplies)
        assertFalse(vm.repliesLoadFailed)
    }

    @Test
    fun `comments stop when server repeats cursor`() = runBlocking {
        val vm = commentViewModel()
        var requests = 0
        vm.commentsRequestOverride = {
            requests++
            CommentsData(
                comments = listOf(comment(1L)),
                nextPage = CommentPage(nextWebPage = "same-offset"),
                hasNext = true,
            )
        }

        vm.loadMoreComment()
        assertTrue(vm.hasMoreComments)
        vm.loadMoreComment()
        assertFalse(vm.hasMoreComments)
        assertEquals(2, requests)
        assertEquals(listOf(1L), vm.comments.map { it.rpid })
    }

    @Test
    fun `comments stop when loaded count reaches total`() = runBlocking {
        val vm = commentViewModel()
        vm.commentsRequestOverride = {
            CommentsData(
                comments = listOf(comment(1L), comment(2L)),
                nextPage = CommentPage(nextWebPage = "next-offset"),
                hasNext = true,
                totalCount = 2,
            )
        }

        vm.loadMoreComment()
        assertFalse(vm.hasMoreComments)
        assertEquals(listOf(1L, 2L), vm.comments.map { it.rpid })
    }

    @Test
    fun `switching api type resets comment cursor and list`() = runBlocking {
        val vm = commentViewModel()
        var apiType = ApiType.Web
        vm.apiTypeProvider = { apiType }
        val requestedPages = mutableListOf<CommentPage>()
        vm.commentsRequestOverride = {
            requestedPages += vm.nextCommentPage
            if (apiType == ApiType.Web) {
                CommentsData(
                    comments = listOf(comment(1L)),
                    nextPage = CommentPage(nextWebPage = "web-2"),
                    hasNext = true,
                )
            } else {
                CommentsData(
                    comments = listOf(comment(2L)),
                    nextPage = CommentPage(nextAppPage = "app-2"),
                    hasNext = true,
                )
            }
        }

        vm.loadMoreComment()
        assertEquals(listOf(1L), vm.comments.map { it.rpid })

        apiType = ApiType.App
        vm.loadMoreComment()

        assertEquals(listOf(2L), vm.comments.map { it.rpid })
        assertEquals(CommentPage(), requestedPages[1])
        assertEquals("app-2", vm.nextCommentPage.nextAppPage)
        assertTrue(vm.hasMoreComments)
    }

    @Test
    fun `switching api type resets replies and skips duplicate rpids`() = runBlocking {
        val vm = commentViewModel()
        var apiType = ApiType.Web
        vm.apiTypeProvider = { apiType }
        val requestedPages = mutableListOf<CommentReplyPage>()
        vm.repliesRequestOverride = {
            requestedPages += vm.nextCommentReplyPage
            when {
                apiType == ApiType.Web -> CommentRepliesData(
                    rootComment = comment(10L),
                    replies = listOf(comment(11L)),
                    nextPage = CommentReplyPage(nextWebPage = 2),
                    hasNext = true,
                )
                requestedPages.size == 2 -> CommentRepliesData(
                    rootComment = comment(10L),
                    replies = listOf(comment(12L), comment(12L)),
                    nextPage = CommentReplyPage(nextAppPage = "app-2"),
                    hasNext = true,
                )
                else -> CommentRepliesData(
                    rootComment = comment(10L),
                    replies = listOf(comment(12L), comment(13L)),
                    nextPage = CommentReplyPage(nextAppPage = "app-3"),
                    hasNext = true,
                )
            }
        }

        vm.loadMoreReplies()
        assertEquals(listOf(11L), vm.replies.map { it.rpid })

        apiType = ApiType.App
        vm.loadMoreReplies()
        assertEquals(listOf(12L), vm.replies.map { it.rpid })
        assertEquals(CommentReplyPage(), requestedPages[1])
        assertEquals("app-2", vm.nextCommentReplyPage.nextAppPage)

        vm.loadMoreReplies()
        assertEquals(listOf(12L, 13L), vm.replies.map { it.rpid })
        assertEquals("app-3", vm.nextCommentReplyPage.nextAppPage)
        assertTrue(vm.hasMoreReplies)
    }

    @Test
    fun `stale comment response is discarded when target changes`() = runBlocking {
        val vm = commentViewModel()
        val started = CompletableDeferred<Unit>()
        val pending = CompletableDeferred<CommentsData>()
        vm.commentsRequestOverride = {
            started.complete(Unit)
            pending.await()
        }

        val request = launch(Dispatchers.Unconfined) { vm.loadMoreComment() }
        started.await()
        vm.commentId = 2L
        pending.complete(CommentsData(comments = listOf(comment(1L)), hasNext = false))
        request.join()

        assertTrue(vm.comments.isEmpty())
        assertFalse(vm.updatingComments)
        assertFalse(vm.commentsLoadFailed)
    }

    @Test
    fun `stale replies response is discarded when root changes`() = runBlocking {
        val vm = commentViewModel()
        val started = CompletableDeferred<Unit>()
        val pending = CompletableDeferred<CommentRepliesData>()
        vm.repliesRequestOverride = {
            started.complete(Unit)
            pending.await()
        }

        val request = launch(Dispatchers.Unconfined) { vm.loadMoreReplies() }
        started.await()
        vm.rpid = 20L
        vm.replies.clear()
        pending.complete(
            CommentRepliesData(
                rootComment = comment(10L),
                replies = listOf(comment(11L)),
                hasNext = false,
            )
        )
        request.join()

        assertTrue(vm.replies.isEmpty())
        assertNull(vm.replyRootComment)
        assertFalse(vm.updatingReplies)
        assertFalse(vm.repliesLoadFailed)
    }

    private fun commentViewModel() = CommentViewModel(
        CommentRepository(AuthRepository(), ChannelRepository())
    ).apply {
        commentId = 1L
        commentType = 1L
        rpid = 10L
        apiTypeProvider = { ApiType.Web }
    }

    private fun comment(id: Long) = Comment(
        rpid = id,
        mid = 1L,
        oid = 1L,
        type = 1L,
        parent = 0L,
        content = listOf("comment $id"),
        member = Comment.Member(mid = 1L, avatar = "", name = "user"),
        timeDesc = "",
        emotes = emptyList(),
        pictures = emptyList(),
        replies = emptyList(),
        repliesCount = 0,
    )
}
