package dev.aaa1115910.biliapi.http.entity.pgc

import dev.aaa1115910.biliapi.http.entity.web.Hover
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

/**
 * PGC 首页 ssr 数据
 */
@Serializable
data class PgcWebInitialStateData(
    val modules: Modules,
) {
    /**
     * @param banner 轮播图
     * @param index 索引
     * @param ext 页面板块（热播榜 / 推荐 / 运营位等）
     */
    @Suppress("KDocUnresolvedReference")
    @Serializable
    data class Modules(
        val banner: Banner,
        /**
         * 网页版每个分类页的板块列表，按页面顺序排列。
         *
         * 之前只解析了 [banner]，其余全丢了——而电影 / 电视剧 / 纪录片 / 综艺的
         * 推荐流（v1 feed）根本没有排行榜模块，页面上就只剩「热门」一行。
         * 这些板块只在 ssr 的 html 里下发，`/pgc/page/web/pop` 那个接口实际返回空。
         *
         * 用 [JsonArray] 而不是 `List<ExtModule>`：板块的字段各 style 差别很大，
         * 单个板块解不出来时只丢那一个（见 [PgcPageModule.fromExtModules]），
         * 不能让它把同一份 decode 里的轮播图一起打掉。
         */
        val ext: JsonArray = JsonArray(emptyList()),
        //val index: Index,
    ) {
        @Serializable
        data class Banner(
            val title: String,
            val spmid: String,
            val size: Int,
            val style: String,
            val headers: JsonArray,
            val items: List<BannerItem>,
            val wids: JsonArray,
            @SerialName("module_id")
            val moduleId: Int
        ) {
            @Serializable
            data class BannerItem(
                val rating: String? = null,
                val title: String,
                val cover: String,
                val link: String,
                val evaluate: String? = null,
                val report: JsonElement? = null,
                val hover: Hover? = null,
                val stat: Stat? = null,
                val values: JsonArray? = null,
                @SerialName("season_id")
                val seasonId: Int? = null,
                @SerialName("season_type")
                val seasonType: Int? = null,
                @SerialName("rating_count")
                val ratingCount: Int? = null,
                @SerialName("episode_id")
                val episodeId: Int? = null,
                @SerialName("big_cover")
                val bigCover: String? = null,
                @SerialName("play_btn")
                val playBtn: Int? = null,
                @SerialName("play_title")
                val playTitle: String? = null,
                @SerialName("rank_id")
                val rankId: Int,
                @SerialName("user_status")
                val userStatus: UserStatus? = null,
                @SerialName("date_ts")
                val dateTs: Int? = null,
                @SerialName("day_of_week")
                val dayOfWeek: Int? = null,
                @SerialName("is_today")
                val isToday: Int? = null,
                @SerialName("is_latest")
                val isLatest: Int? = null,
                val id: String,
                @SerialName("showReportData")
                val showReportData: ShowReportData,
                // 当前获取到的 json 中未包含 webpcover 和 webpbigcover
                //@SerialName("webpcover")
                //val webpCover: String,
                //@SerialName("webpbigcover")
                //val webpBigCover: String
            ) {

                @Serializable
                data class Stat(
                    val view: Long
                )

                @Serializable
                data class UserStatus(
                    val follow: Int
                )

                @Serializable
                data class ShowReportData(
                    @SerialName("module_type")
                    val moduleType: String,
                    @SerialName("module_id")
                    val moduleId: Int,
                    @SerialName("ep_id")
                    val epId: Int? = null,
                    @SerialName("season_id")
                    val seasonId: Int? = null
                )
            }
        }

        /**
         * 页面上的一个板块（`modules.ext` 的一项）。
         *
         * [style] 决定这一行长什么样，实测值：
         * - `web_hot_v2` / `web_hot_v3`：推荐模块 / 新热推荐
         * - `web_rank_v2` / `web_rank_v3`：分类热播榜（[ExtItem.rank] 是排名）
         * - `web_operation_v`：独家热播 / 即将上线 / 高分推荐 / 本周精选 等运营位
         * - `web_column`：专题模块，多数指向 blackboard 活动页而不是剧集
         * - `web_producer`：厂牌推荐，剧集在 [ExtItem.subItems] 里
         * - `web_feed_v2` / `web_feed_v3`：更多推荐 / 猜你喜欢，即走分页接口的那一长流
         * - `web_timeline_v3`：新番时间表，app 有独立接口
         * - `web_archive` / `web_operation_h_b_v3`：UGC 视频或活动页，不是 PGC 剧集
         */
        @Serializable
        data class ExtModule(
            val title: String = "",
            val style: String = "",
            val spmid: String = "",
            val size: Int = 0,
            @SerialName("module_id")
            val moduleId: Int = 0,
            val headers: JsonArray = JsonArray(emptyList()),
            val items: List<ExtItem> = emptyList(),
            /** `web_hot_v2` 的大卡，页面已经有轮播图了，用不上 */
            val hot: ExtItem? = null,
            val wids: JsonArray = JsonArray(emptyList()),
        )

        /**
         * 板块里的一项。字段按并集声明、全部可空：不同 [ExtModule.style] 下发的字段差别很大
         * （`web_producer` 连 cover 都没有），而 [BiliHttpApi] 的 json 开了 ignoreUnknownKeys，
         * 多出来的字段直接忽略。
         */
        @Serializable
        data class ExtItem(
            val title: String = "",
            val cover: String = "",
            @SerialName("sub_title")
            val subTitle: String = "",
            val rating: String? = null,
            /** 热播榜排名，从 1 开始；非榜单板块没有这个字段 */
            val rank: Int? = null,
            @SerialName("rank_tag")
            val rankTag: String? = null,
            val brief: String? = null,
            @SerialName("img_badge")
            val imgBadge: String? = null,
            val link: String = "",
            @SerialName("season_id")
            val seasonId: Int? = null,
            @SerialName("episode_id")
            val episodeId: Int? = null,
            @SerialName("season_type")
            val seasonType: Int? = null,
            /** `web_producer` 的剧集挂在里面 */
            @SerialName("sub_items")
            val subItems: List<ExtItem> = emptyList(),
        )
    }
}