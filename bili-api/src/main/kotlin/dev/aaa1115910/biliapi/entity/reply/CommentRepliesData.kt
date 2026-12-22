package dev.aaa1115910.biliapi.entity.reply

data class CommentRepliesData(
    val rootComment: Comment,
    val replies: List<Comment>,
    val nextPage: CommentReplyPage = CommentReplyPage(),
    val hasNext: Boolean,
    val subject: CommentSubject? = null
) {
    companion object {
        fun fromCommentReplyData(commentReplyData: dev.aaa1115910.biliapi.http.entity.reply.CommentReplyData): CommentRepliesData {
            val nextOffset = commentReplyData.page.num * commentReplyData.page.size
            return CommentRepliesData(
                rootComment = Comment.fromReply(commentReplyData.root),
                replies = commentReplyData.replies.map { Comment.fromReply(it) },
                nextPage = CommentReplyPage(
                    nextWebPage = commentReplyData.page.num + 1
                ),
                hasNext = commentReplyData.page.count > nextOffset,
                subject = CommentSubject.fromWeb(
                    commentReplyData.upper.mid,
                    commentReplyData.config.readOnly,
                    commentReplyData.control
                )
            )
        }

        /** @param actionKnown 请求带了登录凭证，回包里的赞 / 踩状态可信 */
        fun fromCommentReplyList(
            detailListReply: bilibili.main.community.reply.v1.DetailListReply,
            actionKnown: Boolean = true
        ): CommentRepliesData {
            val nextOffset = detailListReply.paginationReply.nextOffset
            return CommentRepliesData(
                rootComment = Comment.fromReplyInfo(detailListReply.root, actionKnown = actionKnown),
                replies = detailListReply.root.repliesList.map { Comment.fromReplyInfo(it, actionKnown = actionKnown) },
                nextPage = CommentReplyPage(
                    nextAppPage = nextOffset
                ),
                hasNext = detailListReply.cursor.isEnd.not() && nextOffset.isNotBlank(),
                subject = CommentSubject.fromApp(detailListReply.subjectControl)
            )
        }
    }
}
