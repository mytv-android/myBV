package dev.aaa1115910.biliapi.entity.pgc

import dev.aaa1115910.biliapi.http.SeasonIndexType
import dev.aaa1115910.biliapi.http.entity.pgc.PgcWebInitialStateData
import dev.aaa1115910.biliapi.http.entity.pgc.PgcWebInitialStateData.Modules.ExtModule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * 影视页上的一个板块（网页版每个分类页都有好几个：热播榜 / 推荐 / 运营位…）。
 *
 * 数据只从 `https://www.bilibili.com/<分类>` 的 ssr html 里下发：
 * `/pgc/page/web/pop` 那个接口实测返回 `{"code":0,"message":"success"}`，是空的。
 */
data class PgcPageModule(
    val title: String,
    val style: String,
    val items: List<PgcItem>,
) {
    companion object {
        /** 只用来解单个板块：字段按并集声明，解不出来的板块单独丢，不影响别的 */
        private val moduleJson = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        /**
         * 不渲染成海报行的板块：
         * - `web_hot_v2` / `web_hot_v3`（推荐模块 / 新热推荐）：推荐流的预告块，网页版用大卡画，
         *   我们画出来和「热门」行一模一样。实测它和 `/pgc/page/web/feed` 第一页的重叠：
         *   纪录片 8/8、综艺 8/8（完全重复，会出两行同样的海报），电影 2/8、电视剧 1/8。
         * - `web_feed_v2` / `web_feed_v3`（更多推荐 / 猜你喜欢）：就是走分页接口的那一长流，
         *   已经由 [PgcRepository.getFeed] 分页加载，再渲染一遍会重复
         * - `web_timeline_v3`：新番时间表，app 有独立接口
         * - `web_archive` / `web_operation_h_b_v3`：UGC 视频和活动页，不是 PGC 剧集
         * - `web_producer`（厂牌推荐，只有纪录片有）：42 项是 6 个厂牌各 7 项拍平来的，
         *   既丢了网页版按厂牌分组的语义，行内还自带重复；而同样的内容在纪录片索引页的
         *   「出品」筛选里本来就按厂牌列着，那边更完整
         */
        private val skippedStyles = setOf(
            "web_hot_v2",
            "web_hot_v3",
            "web_feed_v2",
            "web_feed_v3",
            "web_timeline_v3",
            "web_archive",
            "web_operation_h_b_v3",
            "web_producer",
        )

        /** link 里的剧集 id：`/bangumi/play/ss215148` / `/bangumi/play/ep1734683` */
        private val playIdRegex = Regex("""/bangumi/play/(ss|ep)(\d+)""")

        fun fromExtModules(
            ext: JsonArray,
            pgcType: PgcType,
        ): List<PgcPageModule> = ext.mapNotNull { element ->
            // 单个板块解不出来只丢这一个，不能把整页板块都搭进去
            runCatching { moduleJson.decodeFromJsonElement<ExtModule>(element) }.getOrNull()
                ?.let { fromExtModule(it, pgcType) }
        }

        fun fromExtModule(
            extModule: PgcWebInitialStateData.Modules.ExtModule,
            pgcType: PgcType,
        ): PgcPageModule? {
            if (extModule.style in skippedStyles) return null
            // 番剧 / 国创的排行榜由 v3 推荐流另外下发（手机 / 电视都渲染那一行），
            // ssr 里这份是另一个榜，再渲染一行会变成上下两个榜
            if (extModule.style == "web_rank_v3" &&
                (pgcType == PgcType.Anime || pgcType == PgcType.GuoChuang)
            ) {
                return null
            }

            // 厂牌推荐（web_producer）的剧集挂在 subItems 里，自己那一层没有 seasonId
            val raw = extModule.items.flatMap { item ->
                if (item.subItems.isNotEmpty()) item.subItems else listOf(item)
            }
            // 同一个片子可能被两个运营位同时推荐，行内去重（保留第一次出现的位置）
            val items = raw.mapNotNull { it.toPgcItem() }
                .distinctBy { it.seasonId }
            // 少于 2 项撑不起一行海报（SectionHeader + 孤零零一张卡），整块丢掉。
            // 实测纪录片「专题」4 项里 3 项指向 blackboard 活动页，只剩 1 项能打开
            if (items.size < 2) return null

            return PgcPageModule(
                title = extModule.title,
                style = extModule.style,
                items = items,
            )
        }

        /**
         * 转成 [PgcItem]；既没有 season_id 也没法从 link 里抠出 ss id 的丢弃——
         * 那种条目点进去没有详情页可开（专题模块里大量指向 blackboard 活动页的就是这类）。
         */
        private fun PgcWebInitialStateData.Modules.ExtItem.toPgcItem(): PgcItem? {
            val sid = resolveSeasonId() ?: return null
            var cover = this.cover
            if (cover.startsWith("//")) cover = "https:$cover"
            return PgcItem(
                cover = cover,
                title = title,
                subTitle = subTitle,
                seasonId = sid,
                episodeId = episodeId ?: 0,
                seasonType = SeasonIndexType.fromId(seasonType ?: -1),
                // 空串表示没有评分：PosterCard 对空白不画角标。运营位（即将上线等）整块没评分
                rating = rating ?: "",
                rank = rank,
            )
        }

        /**
         * 优先用 [PgcWebInitialStateData.Modules.ExtItem.seasonId]；
         * 少数运营位条目没有这个字段，但 link 里带（实测电视剧专题的「长生契」是
         * `/bangumi/play/ss215148`，纪录片「本周精选」的「守护解放西·传承季」是 `ss287467`）。
         * 只认 ss——ep 是单集 id，拿去当 seasonId 打不开详情页。
         */
        private fun PgcWebInitialStateData.Modules.ExtItem.resolveSeasonId(): Int? {
            seasonId?.takeIf { it > 0 }?.let { return it }
            val match = playIdRegex.find(link) ?: return null
            if (match.groupValues[1] != "ss") return null
            return match.groupValues[2].toIntOrNull()?.takeIf { it > 0 }
        }
    }
}
