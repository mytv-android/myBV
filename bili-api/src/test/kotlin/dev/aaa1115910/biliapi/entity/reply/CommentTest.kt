package dev.aaa1115910.biliapi.entity.reply

import bilibili.main.community.reply.v1.Content
import bilibili.main.community.reply.v1.Member
import bilibili.main.community.reply.v1.ReplyControl
import bilibili.main.community.reply.v1.ReplyInfo
import kotlin.test.Test
import kotlin.test.assertEquals

class CommentTest {
    @Test
    fun `app reply uses numeric count before entry text`() {
        val comment = Comment.fromReplyInfo(replyInfo(count = 5L, entryText = "共9条回复"))

        assertEquals(5, comment.repliesCount)
    }

    @Test
    fun `app reply falls back to entry text when count is absent`() {
        val comment = Comment.fromReplyInfo(replyInfo(count = 0L, entryText = "共9条回复"))

        assertEquals(9, comment.repliesCount)
    }

    private fun replyInfo(count: Long, entryText: String) = ReplyInfo.newBuilder()
        .setId(100L)
        .setCount(count)
        .setContent(Content.newBuilder().setMessage("hello").build())
        .setMember(Member.newBuilder().setName("user").setFace("").build())
        .setReplyControl(
            ReplyControl.newBuilder()
                .setSubReplyEntryText(entryText)
                .setTimeDesc("")
                .build()
        )
        .build()
}
