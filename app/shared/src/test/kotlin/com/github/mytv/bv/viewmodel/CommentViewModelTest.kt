package com.github.mytv.bv.viewmodel

import dev.aaa1115910.biliapi.entity.reply.Comment
import dev.aaa1115910.biliapi.entity.reply.CommentRepliesData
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

    private fun commentViewModel() = CommentViewModel(
        CommentRepository(AuthRepository(), ChannelRepository())
    ).apply {
        commentId = 1L
        commentType = 1L
        rpid = 10L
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
