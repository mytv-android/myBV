package dev.aaa1115910.biliapi.entity.pgc

import dev.aaa1115910.biliapi.http.SeasonIndexType

data class PgcItem(
    var cover: String,
    var title: String,
    var subTitle: String,
    var seasonId: Int,
    var episodeId: Int,
    var seasonType: SeasonIndexType,
    var rating: String,
    /** 热播榜排名（从 1 开始），只有榜单板块的条目有；推荐流 / 索引结果没有 */
    val rank: Int? = null,
) {
    companion object {
        fun fromFeedSubItem(feedSubItem: dev.aaa1115910.biliapi.http.entity.pgc.PgcFeedData.FeedSubItem): PgcItem {
            return PgcItem(
                cover = feedSubItem.cover,
                title = feedSubItem.title,
                subTitle = feedSubItem.subTitle,
                seasonId = feedSubItem.seasonId ?: 0,
                episodeId = feedSubItem.episodeId,
                seasonType = SeasonIndexType.fromId(feedSubItem.seasonType ?: -1),
                // 空串表示没有评分：PosterCard 对空白不画角标，PgcFeed.ratingOf 也用 isNotBlank 判断。
                // 之前给 "0"，界面上会把字面 0 当评分角标画出来（实测电影 feed 第一页 14 项里 7 项没评分）
                rating = feedSubItem.rating ?: ""
            )
        }

        fun fromFeedSubItem(feedSubItem: dev.aaa1115910.biliapi.http.entity.pgc.PgcFeedV3Data.FeedItem.FeedSubItem): PgcItem {
            return PgcItem(
                cover = feedSubItem.cover,
                title = feedSubItem.title,
                subTitle = feedSubItem.subTitle,
                seasonId = feedSubItem.seasonId ?: 0,
                episodeId = feedSubItem.episodeId ?: feedSubItem.inline?.epId ?: 0,
                seasonType = SeasonIndexType.fromId(feedSubItem.seasonType ?: -1),
                // 空串表示没有评分：PosterCard 对空白不画角标，PgcFeed.ratingOf 也用 isNotBlank 判断。
                // 之前给 "0"，界面上会把字面 0 当评分角标画出来（实测电影 feed 第一页 14 项里 7 项没评分）
                rating = feedSubItem.rating ?: ""
            )
        }

        fun fromIndexResultItem(indexResultItem: dev.aaa1115910.biliapi.http.entity.index.IndexResultData.IndexResultItem): PgcItem {
            return PgcItem(
                cover = indexResultItem.cover,
                title = indexResultItem.title,
                subTitle = indexResultItem.subTitle,
                seasonId = indexResultItem.seasonId,
                episodeId = indexResultItem.firstEp.epId,
                seasonType = SeasonIndexType.fromId(indexResultItem.seasonType),
                rating = indexResultItem.score
            )
        }
    }
}