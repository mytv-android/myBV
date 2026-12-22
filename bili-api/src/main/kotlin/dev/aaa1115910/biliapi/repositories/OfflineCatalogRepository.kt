package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.http.BiliSessionApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.koin.core.annotation.Single

/** 一个作品里能缓存的全部条目，供选集弹层使用。 */
data class OfflineCatalog(
    val title: String,
    val cover: String,
    val author: String,
    val sections: List<OfflineCatalogSection>,
)

/** 选集弹层里的一段：分 P、合集的一个小节、正片、花絮…… */
data class OfflineCatalogSection(
    val kind: OfflineCatalogKind,
    /** 缓存后归到哪个作品：稿件的 aid，或合集 / 剧集的 season_id */
    val groupKey: Long,
    val groupTitle: String,
    val groupCover: String,
    val title: String,
    val entries: List<OfflineCatalogEntry>,
)

enum class OfflineCatalogKind { Parts, UgcSeason, Pgc }

data class OfflineCatalogEntry(
    val aid: Long,
    val cid: Long,
    /** 0 = 不是剧集 */
    val epid: Int,
    val seasonId: Int,
    /** 剧集类型（番剧 1、电影 2……），离线播放不需要，上报历史时用 */
    val subType: Int,
    /** 「P3」「第 7 话」，没有序号时为空 */
    val label: String,
    val title: String,
    val cover: String,
    val durationMs: Long,
    /** 角标：「会员」「付费」「预告」 */
    val badge: String = "",
)

/** 离线缓存用的目录：分 P、合集、整季。 */
@Single
class OfflineCatalogRepository(private val api: BiliSessionApi) {

    /** 普通视频：先是分 P（只有一 P 时省掉），再是所属合集的各小节。 */
    suspend fun getUgcCatalog(aid: Long): OfflineCatalog {
        val view = api.fetch<ViewDto>("/x/web-interface/view", mapOf("aid" to aid))
        val season = view.season?.takeIf { it.id != 0L }
        val seasonSections = season?.sections.orEmpty().mapNotNull { section ->
            val entries = section.episodes.flatMap { it.toEntries() }
            if (entries.isEmpty()) null else OfflineCatalogSection(
                kind = OfflineCatalogKind.UgcSeason,
                groupKey = season!!.id,
                groupTitle = season.title.ifBlank { view.title },
                groupCover = season.cover.httpsUrl().ifBlank { view.pic.httpsUrl() },
                title = section.title.ifBlank { season.title },
                entries = entries,
            )
        }
        val multiPart = view.pages.size > 1
        val parts = OfflineCatalogSection(
            kind = OfflineCatalogKind.Parts,
            groupKey = view.aid,
            groupTitle = view.title,
            groupCover = view.pic.httpsUrl(),
            title = "",
            entries = view.pages.map { page ->
                OfflineCatalogEntry(
                    aid = view.aid,
                    cid = page.cid,
                    epid = 0,
                    seasonId = 0,
                    subType = 0,
                    label = if (multiPart) "P${page.page}" else "",
                    title = if (multiPart) page.part.ifBlank { view.title } else view.title,
                    cover = view.pic.httpsUrl(),
                    durationMs = page.duration * 1000L,
                )
            },
        )
        return OfflineCatalog(
            title = view.title,
            cover = view.pic.httpsUrl(),
            author = view.owner?.name.orEmpty(),
            sections = if (multiPart || seasonSections.isEmpty()) listOf(parts) + seasonSections else seasonSections,
        )
    }

    /** 番剧、影视：正片在前，其余小节照服务端顺序。[seasonId] 和 [epid] 给一个就行。 */
    suspend fun getPgcCatalog(seasonId: Int, epid: Int): OfflineCatalog {
        val query = if (seasonId > 0) mapOf("season_id" to seasonId) else mapOf("ep_id" to epid)
        val season = api.fetch<PgcSeasonDto>("/pgc/view/web/season", query)
        fun section(title: String, episodes: List<PgcEpisodeDto>, main: Boolean) = OfflineCatalogSection(
            kind = OfflineCatalogKind.Pgc,
            groupKey = season.seasonId.toLong(),
            groupTitle = season.title,
            groupCover = season.cover.httpsUrl(),
            title = title,
            entries = episodes.filter { it.cid != 0L }.map { it.toEntry(season, main) },
        )
        return OfflineCatalog(
            title = season.title,
            cover = season.cover.httpsUrl(),
            author = season.upInfo?.uname.orEmpty(),
            sections = buildList {
                add(section("", season.episodes, main = true))
                season.section.forEach { add(section(it.title, it.episodes, main = false)) }
            }.filter { it.entries.isNotEmpty() },
        )
    }

    private fun UgcEpisodeDto.toEntries(): List<OfflineCatalogEntry> {
        val name = title.ifBlank { arc?.title.orEmpty() }
        val image = arc?.pic.orEmpty().httpsUrl()
        val multiPart = pages.size > 1
        if (!multiPart) {
            return listOf(
                OfflineCatalogEntry(
                    aid = aid, cid = cid, epid = 0, seasonId = 0, subType = 0,
                    label = "", title = name, cover = image,
                    durationMs = (page?.duration ?: arc?.duration ?: 0L) * 1000L,
                )
            ).filter { it.cid != 0L }
        }
        return pages.map { part ->
            OfflineCatalogEntry(
                aid = aid, cid = part.cid, epid = 0, seasonId = 0, subType = 0,
                label = "P${part.page}",
                title = if (part.part.isBlank() || part.part == name) name else "$name ${part.part}",
                cover = image,
                durationMs = part.duration * 1000L,
            )
        }
    }

    private fun PgcEpisodeDto.toEntry(season: PgcSeasonDto, main: Boolean) = OfflineCatalogEntry(
        aid = aid,
        cid = cid,
        epid = id.takeIf { it != 0 } ?: epId,
        seasonId = season.seasonId,
        subType = season.type,
        // 纯数字的才是集数，「SP」「预告」原样显示
        label = if (main && title.toFloatOrNull() != null) "第 $title 话" else title,
        title = longTitle.ifBlank { showTitle.ifBlank { title } },
        cover = cover.httpsUrl(),
        durationMs = duration,
        badge = badge,
    )

    private fun String.httpsUrl(): String = when {
        startsWith("//") -> "https:$this"
        startsWith("http://") -> "https://" + removePrefix("http://")
        else -> this
    }

    @Serializable
    private data class ViewDto(
        val aid: Long = 0,
        val title: String = "",
        val pic: String = "",
        val owner: OwnerDto? = null,
        val pages: List<PageDto> = emptyList(),
        @SerialName("ugc_season") val season: UgcSeasonDto? = null,
    )

    @Serializable
    private data class OwnerDto(val mid: Long = 0, val name: String = "")

    @Serializable
    private data class PageDto(
        val cid: Long = 0,
        val page: Int = 1,
        val part: String = "",
        val duration: Long = 0,
    )

    @Serializable
    private data class UgcSeasonDto(
        val id: Long = 0,
        val title: String = "",
        val cover: String = "",
        val sections: List<UgcSectionDto> = emptyList(),
    )

    @Serializable
    private data class UgcSectionDto(val title: String = "", val episodes: List<UgcEpisodeDto> = emptyList())

    @Serializable
    private data class UgcEpisodeDto(
        val aid: Long = 0,
        val cid: Long = 0,
        val title: String = "",
        val arc: ArcDto? = null,
        val page: PageDto? = null,
        val pages: List<PageDto> = emptyList(),
    )

    @Serializable
    private data class ArcDto(val pic: String = "", val title: String = "", val duration: Long = 0)

    @Serializable
    private data class PgcSeasonDto(
        @SerialName("season_id") val seasonId: Int = 0,
        val title: String = "",
        val cover: String = "",
        val type: Int = 0,
        val episodes: List<PgcEpisodeDto> = emptyList(),
        val section: List<PgcSectionDto> = emptyList(),
        @SerialName("up_info") val upInfo: PgcUpDto? = null,
    )

    @Serializable
    private data class PgcUpDto(val uname: String = "")

    @Serializable
    private data class PgcSectionDto(val title: String = "", val episodes: List<PgcEpisodeDto> = emptyList())

    @Serializable
    private data class PgcEpisodeDto(
        val aid: Long = 0,
        val cid: Long = 0,
        val id: Int = 0,
        @SerialName("ep_id") val epId: Int = 0,
        val title: String = "",
        @SerialName("long_title") val longTitle: String = "",
        @SerialName("show_title") val showTitle: String = "",
        val cover: String = "",
        val duration: Long = 0,
        val badge: String = "",
    )
}
