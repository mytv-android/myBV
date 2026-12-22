package dev.aaa1115910.biliapi.entity.pgc

/**
 * 一条短评或长评。
 *
 * @param stars 1–5 星
 * @param title 长评的标题，短评没有
 * @param url 长评的官方网页，短评没有
 * @param progress 写的时候看到哪里，例如「看到第2话」
 */
data class SeasonReview(
    val id: Long,
    val mid: Long,
    val author: String,
    val avatar: String,
    val stars: Int,
    val title: String,
    val content: String,
    val url: String,
    val timeText: String,
    val progress: String,
    val modifiedAt: Long,
    val likes: Long,
    val replies: Long,
    val liked: Boolean,
    val disliked: Boolean,
    val spoiler: Boolean,
)

/** 一页点评。[next] 为空表示到底了 */
class SeasonReviewPage(val items: List<SeasonReview>, val total: Int, val next: String?)

/** 点评页顶部的作品信息 */
data class SeasonReviewMedia(
    val seasonId: Int,
    val title: String,
    val cover: String,
    val typeName: String,
    val newEpisode: String,
    val score: Float,
    val scoreCount: Long,
    val shareUrl: String,
)

/** [mine] 是自己写过的短评；服务器没给时为空，不代表没写过 */
class SeasonReviewHead(val media: SeasonReviewMedia, val mine: SeasonReview?)

enum class SeasonReviewSort(internal val param: Int) { Default(0), Newest(1) }
