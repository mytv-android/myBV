package dev.aaa1115910.biliapi.entity.search

/** 一条搜索结果。读不到的数字是 null，界面上不显示。 */
sealed interface SearchItem {
    /** 去重和列表 key 用 */
    val key: String

    data class Video(
        val aid: Long,
        val title: String,
        val cover: String,
        val author: String,
        /** App 接口可能不给，为 0 */
        val authorMid: Long,
        /** 秒 */
        val duration: Int,
        val play: Int?,
        val danmaku: Int?,
        /** 秒 */
        val pubTime: Long,
    ) : SearchItem {
        override val key get() = "av$aid"
    }

    /** 番剧和影视。 */
    data class Pgc(
        val seasonId: Int,
        val title: String,
        val cover: String,
        /** 0 = 没有评分 */
        val score: Float,
        /** 「番剧」「电影」 */
        val typeName: String,
        val area: String,
        val styles: String,
        /** 「更新至第 12 话」 */
        val progress: String,
    ) : SearchItem {
        override val key get() = "ss$seasonId"
    }

    data class User(
        val mid: Long,
        val name: String,
        val avatar: String,
        val sign: String,
        val fans: Int?,
        val archives: Int?,
        val level: Int,
        /** 正在直播时是房间号，否则为 0 */
        val liveRoomId: Long,
        /** 认证说明，没认证时为空 */
        val verified: String,
    ) : SearchItem {
        override val key get() = "mid$mid"
    }

    data class LiveRoom(
        val roomId: Long,
        val title: String,
        val cover: String,
        val anchor: String,
        val anchorMid: Long,
        val avatar: String,
        val area: String,
        val online: Int,
    ) : SearchItem {
        override val key get() = "room$roomId"
    }

    /** 主播。没开播也能搜到。 */
    data class Anchor(
        val mid: Long,
        val roomId: Long,
        val name: String,
        val avatar: String,
        val area: String,
        val fans: Int,
        val isLive: Boolean,
    ) : SearchItem {
        override val key get() = "anchor$mid"
    }

    data class Article(
        /** 专栏号（cv） */
        val id: Long,
        val title: String,
        val summary: String,
        val cover: String,
        val author: String,
        val authorMid: Long,
        val category: String,
        val view: Int,
        val like: Int,
        val reply: Int,
        /** 秒 */
        val pubTime: Long,
    ) : SearchItem {
        override val key get() = "cv$id"
    }
}
