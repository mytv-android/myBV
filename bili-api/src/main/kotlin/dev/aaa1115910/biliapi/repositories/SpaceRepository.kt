package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.user.SpaceArchive
import dev.aaa1115910.biliapi.entity.user.SpaceArchiveCursor
import dev.aaa1115910.biliapi.entity.user.SpaceArchivePage
import dev.aaa1115910.biliapi.entity.user.SpaceAudio
import dev.aaa1115910.biliapi.entity.user.SpaceAudioPage
import dev.aaa1115910.biliapi.entity.user.SpaceCollection
import dev.aaa1115910.biliapi.entity.user.SpaceCollectionPage
import dev.aaa1115910.biliapi.entity.user.SpaceFolder
import dev.aaa1115910.biliapi.entity.user.SpaceFolderPage
import dev.aaa1115910.biliapi.entity.user.SpaceOpus
import dev.aaa1115910.biliapi.entity.user.SpaceOpusPage
import dev.aaa1115910.biliapi.entity.user.SpacePartition
import dev.aaa1115910.biliapi.entity.user.SpacePlaylistItem
import dev.aaa1115910.biliapi.entity.user.SpacePrivacy
import dev.aaa1115910.biliapi.entity.user.SpaceProfile
import dev.aaa1115910.biliapi.entity.user.SpaceReportReason
import dev.aaa1115910.biliapi.entity.user.SpaceReportTarget
import dev.aaa1115910.biliapi.entity.user.SpaceSeason
import dev.aaa1115910.biliapi.entity.user.SpaceSeasonPage
import dev.aaa1115910.biliapi.entity.user.SpaceSupporter
import dev.aaa1115910.biliapi.entity.user.SpaceSupporterPage
import dev.aaa1115910.biliapi.entity.user.SpaceVideoSort
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.util.convertStringTimeToSeconds
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import org.koin.core.annotation.Single

/** UP 主空间里的内容：资料、投稿、合集与列表、收藏夹、追番、图文、音频、大航海、充电。 */
@Single
class SpaceRepository(private val session: BiliSessionApi) {

    // ---------- 资料 ----------

    suspend fun getProfile(mid: Long): SpaceProfile {
        val dto = session.fetch<CardDto>("/x/web-interface/card", mapOf("mid" to mid, "photo" to true))
        val card = dto.card
        return SpaceProfile(
            mid = mid,
            name = card.name,
            avatar = card.face.https(),
            sign = card.sign.trim(),
            banner = dto.space?.large.orEmpty().ifBlank { dto.space?.small.orEmpty() }.https(),
            level = card.level?.current ?: 0,
            isSenior = card.isSenior == 1,
            isBanned = card.state == -2,
            fans = dto.follower,
            following = card.attention,
            archives = dto.archives,
            likes = dto.likes,
            verified = card.official?.takeIf { it.role != 0 }
                ?.let { it.title.ifBlank { it.desc } }.orEmpty(),
            isOrganization = card.official?.type == 1,
            vipLabel = card.vip?.takeIf { it.status == 1 }?.label?.text.orEmpty(),
        )
    }

    /** 空间公告，没有时为空。 */
    suspend fun getNotice(mid: Long): String =
        (session.get("/x/space/notice", mapOf("mid" to mid)) as? JsonPrimitive)?.contentOrNull.orEmpty().trim()

    suspend fun getPrivacy(mid: Long): SpacePrivacy {
        val privacy = session.fetch<SettingDto>("/x/space/setting", mapOf("mid" to mid)).privacy
        return SpacePrivacy(
            bangumi = privacy.bangumi != 0,
            favorites = privacy.favorites != 0,
        )
    }

    // ---------- 投稿 ----------

    /**
     * 投稿列表。被风控拒绝、又没有搜索词时，换「播放全部」用的接口接着取，界面不用管。
     *
     * @param tid 0 = 全部分区
     */
    suspend fun getArchives(
        mid: Long,
        sort: SpaceVideoSort,
        tid: Int = 0,
        keyword: String = "",
        cursor: SpaceArchiveCursor = SpaceArchiveCursor(),
    ): SpaceArchivePage {
        if (cursor.backup) return getArchivesFromPlaylist(mid, sort, tid, cursor)
        return try {
            searchArchives(mid, sort, tid, keyword.trim(), cursor)
        } catch (e: BiliApiException) {
            val blocked = e.kind == BiliErrorKind.Captcha || e.kind == BiliErrorKind.RateLimited
            if (!blocked || keyword.isNotBlank()) throw e
            getArchivesFromPlaylist(mid, sort, tid, cursor)
        }
    }

    private suspend fun searchArchives(
        mid: Long,
        sort: SpaceVideoSort,
        tid: Int,
        keyword: String,
        cursor: SpaceArchiveCursor,
    ): SpaceArchivePage {
        val dto = session.fetch<ArchiveSearchDto>(
            "/x/space/wbi/arc/search",
            mapOf(
                "mid" to mid,
                "order" to sort.webOrder,
                "tid" to tid,
                "keyword" to keyword.ifEmpty { null },
                "pn" to cursor.page,
                "ps" to ARCHIVE_PAGE_SIZE,
                "platform" to "web",
                // 风控参数，和 BiliHttpApi.getWebUserSpaceVideos 保持一致
                "dm_img_list" to "[]",
                "dm_img_str" to "V2ViR0wgMS4wIChPcGVuR0wgRVMgMi4wIENocm9taXVtKQ",
                "dm_cover_img_str" to "QU5HTEUgKEFNRCwgQU1EIFJhZGVvbiA3ODBNIEdyYXBoaWNzICgweDAwMDAxNUJGKSBEaXJlY3QzRDExIHZzXzVfMCBwc181XzAsIEQzRDExKUdvb2dsZSBJbmMuIChBTU",
                "dm_img_inter" to "{\"ds\":[],\"wh\":[4769,2793,43],\"of\":[285,570,285]}",
            ),
            referer = "https://space.bilibili.com",
        )
        val videos = dto.list?.videos.orEmpty().map {
            SpaceArchive(
                aid = it.aid,
                title = it.title,
                cover = it.pic.https(),
                author = it.author,
                authorMid = it.mid,
                duration = it.length.convertStringTimeToSeconds(),
                play = (it.play as? JsonPrimitive)?.intOrNull,
                danmaku = it.danmaku,
                pubTime = it.created,
            )
        }
        val total = dto.page?.count ?: 0
        val more = videos.isNotEmpty() && cursor.page * ARCHIVE_PAGE_SIZE < total
        return SpaceArchivePage(
            videos = videos,
            total = total,
            partitions = dto.list?.partitions.orEmpty().values
                .map { SpacePartition(it.tid, it.name, it.count) }
                .sortedByDescending { it.count },
            next = if (more) SpaceArchiveCursor(page = cursor.page + 1, lastAid = videos.last().aid) else null,
        )
    }

    private suspend fun getArchivesFromPlaylist(
        mid: Long,
        sort: SpaceVideoSort,
        tid: Int,
        cursor: SpaceArchiveCursor,
    ): SpaceArchivePage {
        val dto = fetchPlaylist(
            type = PLAYLIST_SPACE,
            id = mid,
            startAid = cursor.lastAid,
            withStart = false,
            newestFirst = true,
            sortField = sort.playlistField,
            tid = tid,
            pageSize = ARCHIVE_PAGE_SIZE,
        )
        val videos = dto.items.orEmpty().map {
            SpaceArchive(
                aid = it.aid,
                title = it.title,
                cover = it.cover.https(),
                author = it.upper?.name.orEmpty(),
                authorMid = it.upper?.mid ?: 0L,
                duration = it.duration,
                play = it.counts?.play,
                danmaku = it.counts?.danmaku,
                pubTime = it.pubTime,
            )
        }
        return SpaceArchivePage(
            videos = videos,
            total = dto.total,
            partitions = emptyList(),
            next = videos.lastOrNull()?.takeIf { dto.hasMore }?.let {
                SpaceArchiveCursor(page = cursor.page + 1, lastAid = it.aid, backup = true)
            },
        )
    }

    // ---------- 合集与列表 ----------

    suspend fun getCollections(mid: Long, page: Int): SpaceCollectionPage {
        val lists = session.fetch<CollectionsDto>(
            "/x/polymer/web-space/seasons_series_list",
            mapOf("mid" to mid, "page_num" to page, "page_size" to COLLECTION_PAGE_SIZE),
        ).lists
        val seasons = lists?.seasons.orEmpty().map { it.toCollection(mid) }
        // 系统自动建的「直播回放」常常是空的
        val series = lists?.series.orEmpty().map { it.toCollection(mid) }.filter { it.total > 0 }
        return SpaceCollectionPage(
            items = seasons + series,
            hasMore = page * COLLECTION_PAGE_SIZE < (lists?.page?.total ?: 0),
        )
    }

    /**
     * 合集的标题、封面、总数和其中一页视频。[page] 从 1 开始。
     *
     * @param reversed 倒序；正序是 UP 主排的顺序，一般从旧到新
     */
    suspend fun getCollectionVideos(
        collection: SpaceCollection,
        reversed: Boolean,
        page: Int,
    ): Pair<SpaceCollection, SpaceArchivePage> {
        val dto: CollectionArchivesDto = if (collection.isSeason) {
            session.fetch(
                "/x/polymer/web-space/seasons_archives_list",
                mapOf(
                    "mid" to collection.mid,
                    "season_id" to collection.id,
                    "sort_reverse" to reversed,
                    "page_num" to page,
                    "page_size" to ARCHIVE_PAGE_SIZE,
                ),
            )
        } else {
            session.fetch(
                "/x/series/archives",
                mapOf(
                    "mid" to collection.mid,
                    "series_id" to collection.id,
                    "only_normal" to true,
                    "sort" to if (reversed) "desc" else "asc",
                    "pn" to page,
                    "ps" to ARCHIVE_PAGE_SIZE,
                ),
            )
        }
        val videos = dto.archives.orEmpty().map {
            SpaceArchive(
                aid = it.aid,
                title = it.title,
                cover = it.pic.https(),
                author = "",
                authorMid = collection.mid,
                duration = it.duration,
                play = it.stat?.view,
                danmaku = it.stat?.danmaku,
                pubTime = it.pubTime,
                position = it.position,
            )
        }
        val total = dto.page?.total ?: collection.total
        val info = collection.copy(
            title = dto.meta?.displayTitle?.ifBlank { null } ?: collection.title,
            cover = dto.meta?.cover?.https()?.ifBlank { null }
                ?: collection.cover.ifBlank { videos.firstOrNull()?.cover.orEmpty() },
            description = dto.meta?.description?.ifBlank { null } ?: collection.description,
            total = total,
        )
        return info to SpaceArchivePage(
            videos = videos,
            total = total,
            partitions = emptyList(),
            next = if (videos.isNotEmpty() && page * ARCHIVE_PAGE_SIZE < total) SpaceArchiveCursor(page + 1) else null,
        )
    }

    // ---------- 连续播放 ----------

    /** 从 [startAid] 开始连着播放整个空间的投稿；0 = 从第一个开始。最多 [PLAYLIST_SIZE] 个。 */
    suspend fun getSpacePlaylist(mid: Long, sort: SpaceVideoSort, tid: Int = 0, startAid: Long = 0L) =
        playlist(PLAYLIST_SPACE, mid, startAid, newestFirst = true, sort.playlistField, tid)

    /** 从 [startAid] 开始连着播放一个合集；0 = 从第一个开始。 */
    suspend fun getCollectionPlaylist(collection: SpaceCollection, reversed: Boolean, startAid: Long = 0L) =
        playlist(
            type = if (collection.isSeason) PLAYLIST_SEASON else PLAYLIST_SERIES,
            id = collection.id,
            startAid = startAid,
            newestFirst = reversed,
            sortField = SpaceVideoSort.Latest.playlistField,
        )

    private suspend fun playlist(
        type: Int,
        id: Long,
        startAid: Long,
        newestFirst: Boolean,
        sortField: Int,
        tid: Int = 0,
    ): List<SpacePlaylistItem> = fetchPlaylist(
        type, id, startAid, withStart = true, newestFirst, sortField, tid, PLAYLIST_SIZE,
    ).items.orEmpty().flatMap { item ->
        val pages = item.pages.orEmpty().filter { it.cid > 0L }
        pages.map { page ->
            SpacePlaylistItem(
                aid = item.aid,
                cid = page.cid,
                title = if (pages.size > 1) "${item.title} ${page.title}" else item.title,
                author = item.upper?.name.orEmpty(),
                cover = item.cover.https(),
            )
        }
    }

    private suspend fun fetchPlaylist(
        type: Int,
        id: Long,
        startAid: Long,
        withStart: Boolean,
        newestFirst: Boolean,
        sortField: Int,
        tid: Int,
        pageSize: Int,
    ): PlaylistDto = session.fetch(
        "/x/v2/medialist/resource/list",
        mapOf(
            "mobi_app" to "web",
            "type" to type,
            "biz_id" to id,
            "oid" to startAid.takeIf { it > 0L },
            "otype" to 2,
            "ps" to pageSize,
            "direction" to false,
            "desc" to newestFirst,
            "sort_field" to sortField,
            "tid" to tid,
            "with_current" to (withStart && startAid > 0L),
        ),
    )

    // ---------- 收藏夹、追番 ----------

    /** 公开的收藏夹。 */
    suspend fun getFolders(mid: Long): List<SpaceFolder> =
        session.fetch<FoldersDto>("/x/v3/fav/folder/created/list-all", mapOf("up_mid" to mid))
            .list.orEmpty().map { SpaceFolder(it.id, it.title, it.count) }

    suspend fun getFolderVideos(folderId: Long, page: Int): SpaceFolderPage {
        val dto = session.fetch<FolderDto>(
            "/x/v3/fav/resource/list",
            mapOf("media_id" to folderId, "pn" to page, "ps" to 20, "platform" to "web"),
        )
        return SpaceFolderPage(
            title = dto.info?.title.orEmpty(),
            total = dto.info?.count ?: 0,
            // 2 = 视频；音频、合集在这里打不开
            videos = dto.items.orEmpty().filter { it.type == 2 }.map {
                SpaceArchive(
                    aid = it.id,
                    title = it.title,
                    cover = it.cover.https(),
                    author = it.upper?.name.orEmpty(),
                    authorMid = it.upper?.mid ?: 0L,
                    duration = it.duration,
                    play = it.counts?.play,
                    danmaku = it.counts?.danmaku,
                    pubTime = it.pubTime,
                    isInvalid = it.attr != 0,
                )
            },
            hasMore = dto.hasMore,
        )
    }

    /** 追番（[cinema] = false）或追剧。对方没公开时抛异常，文案由服务器给。 */
    suspend fun getSeasons(mid: Long, cinema: Boolean, page: Int): SpaceSeasonPage {
        val dto = session.fetch<SeasonsDto>(
            "/x/space/bangumi/follow/list",
            mapOf("vmid" to mid, "type" to if (cinema) 2 else 1, "pn" to page, "ps" to SEASON_PAGE_SIZE),
        )
        return SpaceSeasonPage(
            items = dto.list.orEmpty().map {
                SpaceSeason(
                    seasonId = it.seasonId,
                    title = it.title,
                    cover = it.cover.https(),
                    badge = it.badge,
                    progress = it.newEpisode?.text.orEmpty(),
                    rating = it.rating?.score?.takeIf { score -> score > 0f }?.toString().orEmpty(),
                )
            },
            total = dto.total,
            hasMore = page * SEASON_PAGE_SIZE < dto.total,
        )
    }

    // ---------- 图文、专栏、音频 ----------

    /** 图文；[articleOnly] 时只看专栏。[offset] 用上一页返回的。 */
    suspend fun getOpus(mid: Long, articleOnly: Boolean, page: Int, offset: String): SpaceOpusPage {
        val dto = session.fetch<OpusPageDto>(
            "/x/polymer/web-dynamic/v1/opus/feed/space",
            mapOf(
                "host_mid" to mid,
                "page" to page,
                "offset" to offset,
                "type" to if (articleOnly) "article" else "all",
            ),
            referer = "https://space.bilibili.com/$mid",
        )
        return SpaceOpusPage(
            items = dto.items.orEmpty().filter { it.id.isNotBlank() }.map {
                val width = it.cover?.width ?: 0
                val height = it.cover?.height ?: 0
                SpaceOpus(
                    id = it.id,
                    text = it.content,
                    cover = it.cover?.url.orEmpty().https(),
                    coverRatio = if (width > 0 && height > 0) width.toFloat() / height else 1f,
                    likes = it.stat?.like.orEmpty(),
                )
            },
            offset = dto.offset,
            hasMore = dto.hasMore,
        )
    }

    suspend fun getAudios(mid: Long, page: Int): SpaceAudioPage {
        val dto = session.fetch<AudiosDto>(
            "/audio/music-service/web/song/upper",
            mapOf("uid" to mid, "pn" to page, "ps" to 30, "order" to 1),
        )
        return SpaceAudioPage(
            items = dto.items.orEmpty().map {
                SpaceAudio(it.id, it.title, it.cover.https(), it.stat?.play ?: 0, it.duration, it.time)
            },
            hasMore = dto.page < dto.pageCount,
        )
    }

    // ---------- 大航海、充电 ----------

    suspend fun getGuards(mid: Long, roomId: Long, page: Int): SpaceSupporterPage {
        val dto = session.fetch<GuardsDto>(
            "/xlive/app-room/v2/guardTab/topListNew",
            mapOf("roomid" to roomId, "ruid" to mid, "page" to page, "page_size" to 20, "typ" to 5),
            host = BiliSessionApi.LIVE,
            referer = "https://live.bilibili.com/",
        )
        // 前三名单独放在 top3，只在第一页给
        val items = (if (page == 1) dto.top.orEmpty() else emptyList()) + dto.list.orEmpty()
        return SpaceSupporterPage(
            items = items.map {
                SpaceSupporter(
                    mid = it.user?.mid ?: 0L,
                    name = it.user?.base?.name.orEmpty(),
                    avatar = it.user?.base?.face.orEmpty().https(),
                    rank = it.rank,
                    guardLevel = it.user?.guard?.level ?: 0,
                    days = it.days,
                )
            },
            total = dto.info?.total ?: 0,
            hasMore = page < (dto.info?.pages ?: 0),
        )
    }

    suspend fun getChargers(mid: Long, page: Int): SpaceSupporterPage {
        val dto = session.fetch<ChargersDto>(
            "/x/upower/up/member/rank/v2",
            mapOf("up_mid" to mid, "pn" to page, "ps" to 50),
        )
        val items = dto.list.orEmpty().map {
            SpaceSupporter(it.mid, it.name, it.avatar.https(), it.rank, days = it.days)
        }
        return SpaceSupporterPage(items, dto.total, hasMore = items.isNotEmpty() && page * 50 < dto.total)
    }

    // ---------- 举报 ----------

    suspend fun report(
        account: WriteAccount,
        mid: Long,
        targets: Set<SpaceReportTarget>,
        reason: SpaceReportReason?,
    ) {
        val result: JsonElement = session.postForm(
            "/ajax/report/add",
            mapOf(
                "mid" to mid,
                "reason" to targets.sorted().joinToString(",") { it.code.toString() },
                "reason_v2" to reason?.code,
            ),
            host = BiliSessionApi.SPACE,
            account = account,
            referer = "https://space.bilibili.com/$mid",
        )
        // 老接口没有错误码，失败时 data 是一句原因
        (result as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
            throw BiliApiException(0, it, BiliErrorKind.Server)
        }
    }

    private companion object {
        const val ARCHIVE_PAGE_SIZE = 30
        const val COLLECTION_PAGE_SIZE = 20
        const val SEASON_PAGE_SIZE = 20
        const val PLAYLIST_SIZE = 100

        const val PLAYLIST_SPACE = 1
        const val PLAYLIST_SERIES = 5
        const val PLAYLIST_SEASON = 8

        fun String.https(): String = when {
            startsWith("//") -> "https:$this"
            startsWith("http://") -> "https://" + removePrefix("http://")
            else -> this
        }
    }

    private fun CollectionDto.toCollection(mid: Long) = SpaceCollection(
        id = meta.seasonId.takeIf { it > 0L } ?: meta.seriesId,
        isSeason = meta.seasonId > 0L,
        mid = mid,
        title = meta.displayTitle,
        cover = meta.cover.orEmpty().ifBlank { archives?.firstOrNull()?.pic.orEmpty() }.https(),
        total = meta.total,
        description = meta.description.orEmpty(),
    )

    // ---------- 接口数据 ----------

    @Serializable
    private class CardDto(
        val card: UserDto,
        val space: BannerDto? = null,
        val follower: Int? = null,
        @SerialName("archive_count") val archives: Int? = null,
        @SerialName("like_num") val likes: Int? = null,
    ) {
        @Serializable
        class UserDto(
            val name: String = "",
            val face: String = "",
            val sign: String = "",
            val attention: Int? = null,
            @SerialName("spacesta") val state: Int = 0,
            @SerialName("is_senior_member") val isSenior: Int = 0,
            @SerialName("level_info") val level: LevelDto? = null,
            @SerialName("Official") val official: OfficialDto? = null,
            val vip: VipDto? = null,
        )

        @Serializable
        class LevelDto(@SerialName("current_level") val current: Int = 0)

        @Serializable
        class OfficialDto(val role: Int = 0, val title: String = "", val desc: String = "", val type: Int = -1)

        @Serializable
        class VipDto(val status: Int = 0, val label: LabelDto? = null)

        @Serializable
        class LabelDto(val text: String = "")

        @Serializable
        class BannerDto(
            @SerialName("s_img") val small: String = "",
            @SerialName("l_img") val large: String = "",
        )
    }

    @Serializable
    private class SettingDto(val privacy: PrivacyDto = PrivacyDto())

    @Serializable
    private class PrivacyDto(
        val bangumi: Int = 1,
        @SerialName("fav_video") val favorites: Int = 1,
    )

    @Serializable
    private class ArchiveSearchDto(val list: ListDto? = null, val page: PageDto? = null) {
        @Serializable
        class ListDto(
            @SerialName("tlist") val partitions: Map<String, PartitionDto>? = null,
            @SerialName("vlist") val videos: List<VideoDto>? = null,
        )

        @Serializable
        class PartitionDto(val tid: Int, val name: String = "", val count: Int = 0)

        @Serializable
        class PageDto(val count: Int = 0)

        @Serializable
        class VideoDto(
            val aid: Long,
            val title: String = "",
            val pic: String = "",
            val author: String = "",
            val mid: Long = 0L,
            val length: String = "",
            // 播放量被隐藏时是 "--"
            val play: JsonElement? = null,
            @SerialName("video_review") val danmaku: Int? = null,
            val created: Long = 0L,
        )
    }

    @Serializable
    private class CollectionsDto(@SerialName("items_lists") val lists: ListsDto? = null) {
        @Serializable
        class ListsDto(
            val page: TotalDto? = null,
            @SerialName("seasons_list") val seasons: List<CollectionDto>? = null,
            @SerialName("series_list") val series: List<CollectionDto>? = null,
        )
    }

    @Serializable
    private class TotalDto(val total: Int = 0)

    @Serializable
    private class CollectionDto(val meta: MetaDto, val archives: List<ArchiveDto>? = null)

    @Serializable
    private class MetaDto(
        @SerialName("season_id") val seasonId: Long = 0L,
        @SerialName("series_id") val seriesId: Long = 0L,
        val title: String? = null,
        val name: String? = null,
        val cover: String? = null,
        val total: Int = 0,
        val description: String? = null,
    ) {
        /** 合集的 name 带「合集·」前缀，title 不带；列表只有 name */
        val displayTitle: String get() = title?.ifBlank { null } ?: name.orEmpty()
    }

    @Serializable
    private class ArchiveDto(
        val aid: Long,
        val title: String = "",
        val pic: String = "",
        val duration: Int = 0,
        @SerialName("pubdate") val pubTime: Long = 0L,
        // 没登录时一直是 0
        @SerialName("playback_position") val position: Int = 0,
        val stat: StatDto? = null,
    )

    @Serializable
    private class StatDto(val view: Int? = null, val danmaku: Int? = null)

    @Serializable
    private class CollectionArchivesDto(
        val archives: List<ArchiveDto>? = null,
        val meta: MetaDto? = null,
        val page: TotalDto? = null,
    )

    @Serializable
    private class PlaylistDto(
        @SerialName("media_list") val items: List<ItemDto>? = null,
        @SerialName("has_more") val hasMore: Boolean = false,
        @SerialName("total_count") val total: Int = 0,
    ) {
        @Serializable
        class ItemDto(
            @SerialName("id") val aid: Long,
            val title: String = "",
            val cover: String = "",
            val duration: Int = 0,
            @SerialName("pubtime") val pubTime: Long = 0L,
            val pages: List<PartDto>? = null,
            val upper: UpperDto? = null,
            @SerialName("cnt_info") val counts: CountsDto? = null,
        )

        @Serializable
        class PartDto(@SerialName("id") val cid: Long = 0L, val title: String = "")
    }

    @Serializable
    private class UpperDto(val mid: Long = 0L, val name: String = "")

    @Serializable
    private class CountsDto(val play: Int? = null, val danmaku: Int? = null)

    @Serializable
    private class FoldersDto(val list: List<FolderMetaDto>? = null)

    @Serializable
    private class FolderMetaDto(
        val id: Long = 0L,
        val title: String = "",
        @SerialName("media_count") val count: Int = 0,
    )

    @Serializable
    private class FolderDto(
        val info: FolderMetaDto? = null,
        @SerialName("medias") val items: List<MediaDto>? = null,
        @SerialName("has_more") val hasMore: Boolean = false,
    ) {
        @Serializable
        class MediaDto(
            val id: Long,
            val type: Int = 0,
            val title: String = "",
            val cover: String = "",
            val duration: Int = 0,
            val attr: Int = 0,
            @SerialName("pubtime") val pubTime: Long = 0L,
            val upper: UpperDto? = null,
            @SerialName("cnt_info") val counts: CountsDto? = null,
        )
    }

    @Serializable
    private class SeasonsDto(val list: List<SeasonDto>? = null, val total: Int = 0) {
        @Serializable
        class SeasonDto(
            @SerialName("season_id") val seasonId: Int,
            val title: String = "",
            val cover: String = "",
            val badge: String = "",
            @SerialName("new_ep") val newEpisode: EpisodeDto? = null,
            val rating: RatingDto? = null,
        )

        @Serializable
        class EpisodeDto(@SerialName("index_show") val text: String = "")

        @Serializable
        class RatingDto(val score: Float = 0f)
    }

    @Serializable
    private class OpusPageDto(
        val items: List<OpusDto>? = null,
        val offset: String = "",
        @SerialName("has_more") val hasMore: Boolean = false,
    ) {
        @Serializable
        class OpusDto(
            @SerialName("opus_id") val id: String = "",
            val content: String = "",
            val cover: CoverDto? = null,
            val stat: LikeDto? = null,
        )

        @Serializable
        class CoverDto(val url: String = "", val width: Int = 0, val height: Int = 0)

        @Serializable
        class LikeDto(val like: String = "")
    }

    @Serializable
    private class AudiosDto(
        @SerialName("data") val items: List<SongDto>? = null,
        @SerialName("curPage") val page: Int = 1,
        val pageCount: Int = 1,
    ) {
        @Serializable
        class SongDto(
            val id: Long,
            val title: String = "",
            val cover: String = "",
            val duration: Int = 0,
            @SerialName("passtime") val time: Long = 0L,
            @SerialName("statistic") val stat: PlayDto? = null,
        )

        @Serializable
        class PlayDto(val play: Int = 0)
    }

    @Serializable
    private class GuardsDto(
        val info: InfoDto? = null,
        val list: List<GuardDto>? = null,
        @SerialName("top3") val top: List<GuardDto>? = null,
    ) {
        @Serializable
        class InfoDto(@SerialName("num") val total: Int = 0, @SerialName("page") val pages: Int = 0)

        @Serializable
        class GuardDto(
            val rank: Int = 0,
            @SerialName("accompany") val days: Int = 0,
            @SerialName("uinfo") val user: GuardUserDto? = null,
        )

        @Serializable
        class GuardUserDto(
            @SerialName("uid") val mid: Long = 0L,
            val base: BaseDto? = null,
            val guard: LevelDto? = null,
        )

        @Serializable
        class BaseDto(val name: String = "", val face: String = "")

        @Serializable
        class LevelDto(val level: Int = 0)
    }

    @Serializable
    private class ChargersDto(
        @SerialName("member_total") val total: Int = 0,
        @SerialName("rank_info") val list: List<ChargerDto>? = null,
    ) {
        @Serializable
        class ChargerDto(
            val mid: Long = 0L,
            @SerialName("nickname") val name: String = "",
            val avatar: String = "",
            val rank: Int = 0,
            @SerialName("day") val days: Int = 0,
        )
    }
}
