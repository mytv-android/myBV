package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.pgc.SeasonReview
import dev.aaa1115910.biliapi.entity.pgc.SeasonReviewHead
import dev.aaa1115910.biliapi.entity.pgc.SeasonReviewMedia
import dev.aaa1115910.biliapi.entity.pgc.SeasonReviewPage
import dev.aaa1115910.biliapi.entity.pgc.SeasonReviewSort
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.util.asObject
import dev.aaa1115910.biliapi.util.child
import dev.aaa1115910.biliapi.util.flag
import dev.aaa1115910.biliapi.util.imageUrl
import dev.aaa1115910.biliapi.util.int
import dev.aaa1115910.biliapi.util.items
import dev.aaa1115910.biliapi.util.long
import dev.aaa1115910.biliapi.util.text
import kotlinx.serialization.json.JsonObject
import org.koin.core.annotation.Single

/** 番剧、影视的点评：短评和长评的读取，自己的短评的写、改、删，以及赞和踩。 */
@Single
class PgcReviewRepository(private val session: BiliSessionApi) {
    companion object {
        const val MAX_LENGTH = 100
        private const val PAGE_SIZE = 20
        private const val SHORT_REVIEW = 2
    }

    suspend fun getHead(mediaId: Long): SeasonReviewHead? {
        val data = session.get("/pgc/review/user", mapOf("media_id" to mediaId)).asObject() ?: return null
        val media = data.child("media") ?: return null
        val rating = media.child("rating")
        // 登录后才有 review，写过短评时在 short_review 里
        val mine = data.child("review")?.let { it.child("short_review") ?: it }
        return SeasonReviewHead(
            media = SeasonReviewMedia(
                seasonId = media.int("season_id"),
                title = media.text("title"),
                cover = imageUrl(media.text("cover")),
                typeName = media.text("type_name"),
                newEpisode = media.child("new_ep")?.text("index_show").orEmpty(),
                score = rating?.text("score")?.toFloatOrNull() ?: 0f,
                scoreCount = rating?.long("count") ?: 0L,
                shareUrl = media.text("share_url"),
            ),
            mine = mine?.takeIf { it.long("review_id") > 0L && it.int("score") > 0 }?.toReview(),
        )
    }

    suspend fun getShort(mediaId: Long, sort: SeasonReviewSort, cursor: String?): SeasonReviewPage =
        getPage("/pgc/review/short/list", mediaId, sort, cursor)

    suspend fun getLong(mediaId: Long, sort: SeasonReviewSort, cursor: String?): SeasonReviewPage =
        getPage("/pgc/review/long/list", mediaId, sort, cursor)

    private suspend fun getPage(
        path: String,
        mediaId: Long,
        sort: SeasonReviewSort,
        cursor: String?,
    ): SeasonReviewPage {
        val data = session.get(
            path,
            mapOf("media_id" to mediaId, "ps" to PAGE_SIZE, "sort" to sort.param, "cursor" to cursor),
        ).asObject() ?: return SeasonReviewPage(emptyList(), 0, null)
        val items = data.items("list").map { it.toReview() }.filter { it.id > 0L }
        val next = data.text("next").takeIf { items.isNotEmpty() && it.isNotBlank() && it != "0" && it != cursor }
        return SeasonReviewPage(items, data.int("total"), next)
    }

    /**
     * 发一条短评。
     *
     * @param stars 1–5 星
     * @param share 同时分享到动态
     */
    suspend fun post(mediaId: Long, stars: Int, content: String, share: Boolean, account: WriteAccount) {
        session.postForm(
            "/pgc/review/short/post",
            mapOf(
                "media_id" to mediaId,
                "score" to stars * 2,
                "content" to content,
                "share_feed" to if (share) 1 else null,
            ),
            account = account,
        )
    }

    suspend fun modify(mediaId: Long, reviewId: Long, stars: Int, content: String, account: WriteAccount) {
        session.postForm(
            "/pgc/review/short/modify",
            mapOf("media_id" to mediaId, "review_id" to reviewId, "score" to stars * 2, "content" to content),
            account = account,
        )
    }

    suspend fun delete(mediaId: Long, reviewId: Long, account: WriteAccount) {
        session.postForm(
            "/pgc/review/short/del",
            mapOf("media_id" to mediaId, "review_id" to reviewId),
            account = account,
        )
    }

    /** 赞短评；已经赞过时再调一次是取消 */
    suspend fun toggleLike(mediaId: Long, reviewId: Long, account: WriteAccount) =
        react("/pgc/review/action/like", mediaId, reviewId, account)

    /** 踩短评；已经踩过时再调一次是取消 */
    suspend fun toggleDislike(mediaId: Long, reviewId: Long, account: WriteAccount) =
        react("/pgc/review/action/dislike", mediaId, reviewId, account)

    private suspend fun react(path: String, mediaId: Long, reviewId: Long, account: WriteAccount) {
        session.postForm(
            path,
            mapOf("media_id" to mediaId, "review_type" to SHORT_REVIEW, "review_id" to reviewId),
            account = account,
        )
    }

    private fun JsonObject.toReview(): SeasonReview {
        val author = child("author")
        val stat = child("stat")
        return SeasonReview(
            id = long("review_id"),
            mid = author?.long("mid")?.takeIf { it > 0L } ?: long("mid"),
            author = author?.text("uname").orEmpty(),
            avatar = imageUrl(author?.text("avatar").orEmpty()),
            // 接口是 10 分制，两分一颗星
            stars = ((int("score") + 1) / 2).coerceIn(0, 5),
            title = text("title"),
            content = text("content"),
            url = text("url"),
            timeText = text("push_time_str"),
            progress = text("progress"),
            modifiedAt = long("mtime"),
            likes = stat?.long("likes") ?: 0L,
            replies = stat?.long("reply") ?: 0L,
            liked = stat?.flag("liked") ?: false,
            disliked = stat?.flag("disliked") ?: false,
            spoiler = flag("is_spoiler"),
        )
    }
}
