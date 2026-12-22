package dev.aaa1115910.biliapi.entity.user

/** UP 主资料。读不到的数字是 null，界面上不显示，不当成 0。 */
data class SpaceProfile(
    val mid: Long,
    val name: String,
    val avatar: String,
    val sign: String,
    /** 头图，没设置时为空 */
    val banner: String,
    val level: Int,
    /** 硬核会员 */
    val isSenior: Boolean,
    val isBanned: Boolean,
    val fans: Int?,
    val following: Int?,
    val archives: Int?,
    val likes: Int?,
    /** 认证说明，没认证时为空 */
    val verified: String,
    /** 机构认证（蓝色），否则是个人认证 */
    val isOrganization: Boolean,
    /** 「年度大会员」，没有时为空 */
    val vipLabel: String,
)

/** 哪些内容对外公开。 */
data class SpacePrivacy(
    val bangumi: Boolean = true,
    val favorites: Boolean = true,
)

enum class SpaceVideoSort(val webOrder: String, internal val playlistField: Int) {
    Latest("pubdate", 1),
    Popular("click", 2),
    Favorite("stow", 3),
}

/** 空间、合集、收藏夹里的一个视频。 */
data class SpaceArchive(
    val aid: Long,
    val title: String,
    val cover: String,
    val author: String,
    val authorMid: Long,
    /** 秒 */
    val duration: Int,
    /** 播放量被隐藏时为 null */
    val play: Int?,
    val danmaku: Int?,
    /** 投稿时间，秒 */
    val pubTime: Long,
    /** 已失效，点开也看不了 */
    val isInvalid: Boolean = false,
    /** 合集里才有：0 = 没看过，-1 = 看完了，大于 0 = 看了一部分 */
    val position: Int = 0,
)

data class SpacePartition(val tid: Int, val name: String, val count: Int)

/** 翻页位置：正常按页码翻，被风控换了接口后按上一页最后一个稿件翻。 */
data class SpaceArchiveCursor(val page: Int = 1, val lastAid: Long = 0L, val backup: Boolean = false)

data class SpaceArchivePage(
    val videos: List<SpaceArchive>,
    val total: Int,
    /** 有投稿的分区；备用接口不返回，为空 */
    val partitions: List<SpacePartition>,
    /** null = 没有更多 */
    val next: SpaceArchiveCursor?,
)

/** 合集（season）或列表（series）。 */
data class SpaceCollection(
    val id: Long,
    val isSeason: Boolean,
    val mid: Long,
    val title: String,
    val cover: String,
    val total: Int,
    val description: String = "",
) {
    /** 合集和列表的编号各编各的，可能重复 */
    val key: String get() = if (isSeason) "season-$id" else "series-$id"
}

data class SpaceCollectionPage(val items: List<SpaceCollection>, val hasMore: Boolean)

data class SpaceFolder(val id: Long, val title: String, val count: Int)

data class SpaceFolderPage(
    val title: String,
    val total: Int,
    val videos: List<SpaceArchive>,
    val hasMore: Boolean,
)

/** 追番、追剧里的一部。 */
data class SpaceSeason(
    val seasonId: Int,
    val title: String,
    val cover: String,
    val badge: String,
    /** 「更新至第 12 话」 */
    val progress: String,
    val rating: String,
)

data class SpaceSeasonPage(val items: List<SpaceSeason>, val total: Int, val hasMore: Boolean)

/** 图文或专栏。[id] 可以直接当动态 id 打开。 */
data class SpaceOpus(
    val id: String,
    val text: String,
    val cover: String,
    val coverRatio: Float,
    val likes: String,
)

data class SpaceOpusPage(val items: List<SpaceOpus>, val offset: String, val hasMore: Boolean)

data class SpaceAudio(
    val id: Long,
    val title: String,
    val cover: String,
    val play: Int,
    val duration: Int,
    val pubTime: Long,
)

data class SpaceAudioPage(val items: List<SpaceAudio>, val hasMore: Boolean)

/** 大航海、充电名单里的一个人。 */
data class SpaceSupporter(
    val mid: Long,
    val name: String,
    val avatar: String,
    val rank: Int,
    /** 大航海：1 总督、2 提督、3 舰长；充电为 0 */
    val guardLevel: Int = 0,
    /** 陪伴 / 充电天数，0 = 没给 */
    val days: Int = 0,
)

data class SpaceSupporterPage(val items: List<SpaceSupporter>, val total: Int, val hasMore: Boolean)

/** 连续播放列表里的一集，带 cid，可以直接交给播放器。 */
data class SpacePlaylistItem(
    val aid: Long,
    val cid: Long,
    val title: String,
    val author: String,
    val cover: String,
)

/** 举报用户：哪里有问题。 */
enum class SpaceReportTarget(internal val code: Int) { Avatar(1), Name(2), Sign(3) }

/** 举报用户的原因，可以不选。 */
enum class SpaceReportReason(internal val code: Int) { Vulgar(1), FalseInfo(2), Illegal(3), Attack(4), Gambling(5), Diversion(6) }
