package dev.aaa1115910.biliapi.repositories

import bilibili.main.community.reply.v1.Mode
import bilibili.main.community.reply.v1.ReplyGrpcKt
import bilibili.main.community.reply.v1.detailListReq
import bilibili.main.community.reply.v1.mainListReq
import bilibili.pagination.feedPagination
import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.entity.reply.Comment
import dev.aaa1115910.biliapi.entity.reply.CommentPage
import dev.aaa1115910.biliapi.entity.reply.CommentRepliesData
import dev.aaa1115910.biliapi.entity.reply.CommentReplyPage
import dev.aaa1115910.biliapi.entity.reply.CommentSort
import dev.aaa1115910.biliapi.entity.reply.CommentsData
import dev.aaa1115910.biliapi.grpc.utils.handleGrpcException
import dev.aaa1115910.biliapi.http.BiliHttpApi
import dev.aaa1115910.biliapi.http.entity.reply.CommentReplyData
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Single

@Single
class CommentRepository(
    private val authRepository: AuthRepository,
    private val channelRepository: ChannelRepository
) {
    private val replyStub
        get() = runCatching {
            ReplyGrpcKt.ReplyCoroutineStub(channelRepository.defaultChannel!!)
        }.getOrNull()

    /** gRPC 只认 access_token：只有网页登录时读不到自己的赞 / 踩状态 */
    private val appActionKnown: Boolean
        get() = !authRepository.accessToken.isNullOrBlank() || authRepository.sessionData.isNullOrBlank()

    suspend fun getComments(
        id: Long,
        type: Long,
        sort: CommentSort = CommentSort.Hot,
        page: CommentPage = CommentPage(),
        preferApiType: ApiType = ApiType.Web
    ): CommentsData {
        when (preferApiType) {
            ApiType.Web -> {
                val webComments = BiliHttpApi.getComments(
                    oid = id,
                    type = type,
                    mode = sort.param,
                    paginationStr = Json.encodeToString(mapOf("offset" to page.nextWebPage)),
                    sessData = authRepository.sessionData ?: "",
                    buvid3 = authRepository.buvid3 ?: ""
                ).getResponseData()
                return CommentsData.fromCommentData(webComments)
            }

            ApiType.App -> {
                runCatching {
                    val appComments = replyStub?.mainList(
                        mainListReq {
                            this.oid = id.toLong()
                            this.type = type.toLong()
                            mode = when (sort) {
                                CommentSort.Hot -> Mode.MAIN_LIST_HOT
                                CommentSort.HotAndTime -> Mode.DEFAULT
                                CommentSort.Time -> Mode.MAIN_LIST_TIME
                            }
                            pagination = feedPagination {
                                pageSize = 20
                                offset = page.nextAppPage
                            }
                        }
                    ) ?: throw IllegalStateException("Reply stub is not initialized")
                    return CommentsData.fromMainListReply(appComments, appActionKnown)
                }.onFailure {
                    handleGrpcException(it)
                }.getOrThrow()
            }
        }
    }

    /**
     * 楼中楼。网页接口不认任何排序参数，永远按时间正序返回，所以按排序选接口：
     * - 最热：App 的 gRPC 接口，按点赞数排；
     * - 最新：gRPC 的时间模式同样是正序，改用网页接口从最后一页往前翻，每页倒过来；
     * - 默认顺序：跟随 [preferApiType]。
     */
    suspend fun getCommentReplies(
        rpid: Long,
        type: Long,
        commentId: Long,
        page: CommentReplyPage = CommentReplyPage(),
        sort: CommentSort = CommentSort.Hot,
        preferApiType: ApiType = ApiType.Web
    ): CommentRepliesData {
        if (sort == CommentSort.Time) return getNewestReplies(rpid, type, commentId, page)
        val apiType = if (sort == CommentSort.Hot) ApiType.App else preferApiType
        when (apiType) {
            ApiType.Web -> return CommentRepliesData.fromCommentReplyData(
                // pn 从 1 开始，夹一下避免 0 页拿到空列表
                getWebReplies(rpid, type, commentId, page.nextWebPage.coerceAtLeast(1))
            )

            ApiType.App -> {
                runCatching {
                    val appReplies = replyStub?.detailList(
                        detailListReq {
                            this.oid = commentId
                            this.type = type
                            root = rpid
                            mode = when (sort) {
                                CommentSort.Hot -> Mode.MAIN_LIST_HOT
                                CommentSort.HotAndTime -> Mode.DEFAULT
                                CommentSort.Time -> Mode.MAIN_LIST_TIME
                            }
                            pagination = feedPagination {
                                pageSize = 20
                                offset = page.nextAppPage
                            }
                        }
                    ) ?: throw IllegalStateException("Reply stub is not initialized")
                    return CommentRepliesData.fromCommentReplyList(appReplies, appActionKnown)
                }.onFailure {
                    handleGrpcException(it)
                }.getOrThrow()
            }
        }
    }

    private suspend fun getWebReplies(rpid: Long, type: Long, commentId: Long, pageNumber: Int): CommentReplyData =
        BiliHttpApi.getCommentReplies(
            oid = commentId,
            type = type,
            root = rpid,
            pageSize = REPLY_PAGE_SIZE,
            pageNumber = pageNumber,
            sessData = authRepository.sessionData,
            buvid3 = authRepository.buvid3,
        ).getResponseData()

    /** 最新在前：先用第 1 页问出总数，再从最后一页往前翻。 */
    private suspend fun getNewestReplies(
        rpid: Long,
        type: Long,
        commentId: Long,
        page: CommentReplyPage
    ): CommentRepliesData {
        var first: CommentReplyData? = null
        val total: Int
        var pageNumber: Int
        if (page.total > 0) {
            total = page.total
            pageNumber = page.nextWebPage.coerceAtLeast(1)
        } else {
            first = getWebReplies(rpid, type, commentId, 1)
            total = first.page.count
            pageNumber = ((total + REPLY_PAGE_SIZE - 1) / REPLY_PAGE_SIZE).coerceAtLeast(1)
        }
        val replies = mutableListOf<Comment>()
        var last: CommentReplyData
        // 最后一页通常不满，删掉的回复也占位置：凑够半页再返回，否则列表撑不满、不会再触发加载
        do {
            last = first?.takeIf { pageNumber == 1 } ?: getWebReplies(rpid, type, commentId, pageNumber)
            replies += last.replies.asReversed().map { Comment.fromReply(it) }
            pageNumber--
        } while (pageNumber >= 1 && replies.size < REPLY_PAGE_SIZE / 2)
        return CommentRepliesData.fromCommentReplyData(last).copy(
            replies = replies,
            nextPage = CommentReplyPage(nextWebPage = pageNumber.coerceAtLeast(1), total = total),
            hasNext = pageNumber >= 1
        )
    }

    private companion object {
        const val REPLY_PAGE_SIZE = 20
    }
}
