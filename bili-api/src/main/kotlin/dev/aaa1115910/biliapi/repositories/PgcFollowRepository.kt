package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.season.FollowedSeason
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonStatus
import dev.aaa1115910.biliapi.entity.season.FollowingSeasonType
import dev.aaa1115910.biliapi.entity.season.SeasonFollowState
import dev.aaa1115910.biliapi.entity.season.TimelineDay
import dev.aaa1115910.biliapi.entity.season.TimelineEpisode
import dev.aaa1115910.biliapi.entity.season.TimelineKind
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.util.asArray
import dev.aaa1115910.biliapi.util.asObject
import dev.aaa1115910.biliapi.util.asText
import dev.aaa1115910.biliapi.util.child
import dev.aaa1115910.biliapi.util.flag
import dev.aaa1115910.biliapi.util.imageUrl
import dev.aaa1115910.biliapi.util.int
import dev.aaa1115910.biliapi.util.items
import dev.aaa1115910.biliapi.util.long
import dev.aaa1115910.biliapi.util.text
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import org.koin.core.annotation.Single
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 一页「我的追番」，[total] 是这一档一共有多少部 */
class FollowedSeasonPage(val items: List<FollowedSeason>, val total: Int, val hasMore: Boolean)

/** 追番三档的读写，以及番剧、国创合在一起的时间表。 */
@Single
class PgcFollowRepository(private val session: BiliSessionApi) {
    companion object {
        /** 一次最多取这么多，再大服务器会拒绝 */
        const val PAGE_SIZE = 30
        private const val TIMELINE_DAYS = 6
        private const val STATUS_BATCH = 50
    }

    /** 当前账号的追番或追剧 */
    suspend fun getFollowed(
        type: FollowingSeasonType,
        status: FollowingSeasonStatus,
        page: Int,
    ): FollowedSeasonPage {
        val data = session.get(
            "/x/space/bangumi/follow/list",
            mapOf(
                "vmid" to session.mid,
                "type" to type.id,
                "follow_status" to status.id,
                "pn" to page,
                "ps" to PAGE_SIZE,
            ),
            login = true,
        ).asObject() ?: return FollowedSeasonPage(emptyList(), 0, hasMore = false)
        val items = data.items("list").map { it.toFollowed() }
        val total = data.int("total")
        return FollowedSeasonPage(items, total, hasMore = items.isNotEmpty() && page * PAGE_SIZE < total)
    }

    suspend fun getState(seasonId: Int): SeasonFollowState {
        val data = session.get(
            "/pgc/view/web/season/user/status",
            mapOf("season_id" to seasonId),
            login = true,
        ).asObject() ?: return SeasonFollowState(followed = false)
        return data.toFollowState()
    }

    suspend fun follow(seasonId: Int, account: WriteAccount) {
        session.postForm("/pgc/web/follow/add", mapOf("season_id" to seasonId), account = account)
    }

    suspend fun unfollow(seasonId: Int, account: WriteAccount) {
        session.postForm("/pgc/web/follow/del", mapOf("season_id" to seasonId), account = account)
    }

    /** 分批改成 [status]，每批成功后报一次 */
    suspend fun changeStatus(
        seasonIds: Collection<Int>,
        status: FollowingSeasonStatus,
        account: WriteAccount,
        onChanged: suspend (List<Int>) -> Unit = {},
    ) {
        seasonIds.chunked(STATUS_BATCH).forEach { batch ->
            session.postForm(
                "/pgc/web/follow/status/update",
                mapOf("season_id" to batch.joinToString(","), "status" to status.id),
                account = account,
            )
            onChanged(batch)
        }
    }

    /** 前后各六天的时间表，番剧和国创按时间排在一起 */
    suspend fun getTimeline(): List<TimelineDay> = coroutineScope {
        val parts = TimelineKind.entries.map { kind ->
            async {
                session.get(
                    "/pgc/web/timeline",
                    mapOf("types" to kind.type, "before" to TIMELINE_DAYS, "after" to TIMELINE_DAYS),
                ).asArray().orEmpty().mapNotNull { it.asObject() }.map { kind to it }
            }
        }.awaitAll()
        parts.flatten()
            .groupBy { (_, day) -> day.long("date_ts") }
            .toSortedMap()
            .map { (seconds, days) ->
                val first = days.first().second
                TimelineDay(
                    date = Date(seconds * 1000L),
                    dateText = first.text("date"),
                    dayOfWeek = first.int("day_of_week"),
                    isToday = first.flag("is_today"),
                    episodes = days
                        .flatMap { (kind, day) -> day.items("episodes").map { it.toEpisode(kind) } }
                        .distinctBy { it.seasonId to it.episodeId }
                        .sortedBy { it.publishAt },
                )
            }
    }

    // ---------- 解析 ----------

    private fun JsonObject.toFollowed(): FollowedSeason {
        val latest = child("new_ep")
        return FollowedSeason(
            seasonId = int("season_id"),
            title = text("title"),
            cover = imageUrl(text("cover")),
            typeName = text("season_type_name"),
            areas = items("areas").map { it.text("name") }.filter { it.isNotBlank() },
            styles = get("styles").asArray().orEmpty().map { it.asText() }.filter { it.isNotBlank() },
            finished = flag("is_finish"),
            latest = latest?.text("title").orEmpty(),
            latestText = latest?.text("index_show").orEmpty(),
            latestAt = parseTime(latest?.text("pub_time").orEmpty()),
            progressText = text("progress"),
            status = statusOf(int("follow_status")),
        )
    }

    private fun JsonObject.toEpisode(kind: TimelineKind) = TimelineEpisode(
        kind = kind,
        seasonId = int("season_id"),
        episodeId = int("episode_id"),
        title = text("title"),
        cover = imageUrl(text("cover")),
        index = text("pub_index"),
        time = text("pub_time"),
        publishAt = long("pub_ts"),
        published = flag("published"),
        delayed = flag("delay"),
        delayReason = text("delay_reason"),
        follow = flag("follow"),
    )

    private fun parseTime(text: String): Long = runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
            .apply { timeZone = TimeZone.getTimeZone("Asia/Shanghai") }
            .parse(text)
            ?.time
    }.getOrNull()?.div(1000L) ?: 0L
}

internal fun statusOf(id: Int): FollowingSeasonStatus =
    FollowingSeasonStatus.entries.firstOrNull { it.id == id } ?: FollowingSeasonStatus.All

/** `user_status` 和单独的状态接口字段一样。没追时服务器也会给一个 follow_status，不能当真 */
internal fun JsonObject.toFollowState(): SeasonFollowState {
    val followed = flag("follow")
    return SeasonFollowState(followed, if (followed) statusOf(int("follow_status")) else FollowingSeasonStatus.All)
}
