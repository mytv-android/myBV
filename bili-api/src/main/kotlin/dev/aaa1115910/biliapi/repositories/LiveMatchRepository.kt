package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.live.LiveMatch
import dev.aaa1115910.biliapi.entity.live.LiveMatchGame
import dev.aaa1115910.biliapi.entity.live.LiveMatchGrade
import dev.aaa1115910.biliapi.entity.live.LiveMatchGradeTeam
import dev.aaa1115910.biliapi.entity.live.LiveMatchPage
import dev.aaa1115910.biliapi.entity.live.LiveMatchPlayer
import dev.aaa1115910.biliapi.entity.live.LiveMatchStatus
import dev.aaa1115910.biliapi.entity.live.LiveMatchTeam
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.util.asArray
import dev.aaa1115910.biliapi.util.asObject
import dev.aaa1115910.biliapi.util.child
import dev.aaa1115910.biliapi.util.imageUrl
import dev.aaa1115910.biliapi.util.int
import dev.aaa1115910.biliapi.util.items
import dev.aaa1115910.biliapi.util.long
import dev.aaa1115910.biliapi.util.text
import kotlinx.serialization.json.JsonObject
import org.koin.core.annotation.Single

/** 赛事：赛程、回放和选手评分。除了打分都不用登录。 */
@Single
class LiveMatchRepository(private val session: BiliSessionApi) {
    private companion object {
        const val PAGE_SIZE = 20
        const val DAY = 86_400L
        const val STATUS_NOT_STARTED = 1
        const val STATUS_FINISHED = 3
        const val CODE_NOT_STARTED = 84088
    }

    suspend fun getGames(): List<LiveMatchGame> =
        session.get("/x/esports/match/search/game/list").asArray().orEmpty()
            .mapNotNull { it.asObject() }
            .map { LiveMatchGame(it.int("id"), it.text("name")) }
            .filter { it.id > 0 && it.name.isNotBlank() }

    /** 今天正在打的和接下来 60 天的比赛，从近到远。[gameId] 为 0 表示全部游戏。 */
    suspend fun getSchedule(gameId: Int, page: Int): LiveMatchPage {
        val now = System.currentTimeMillis() / 1000L
        // 起点往前放半天，把已经开打的也算进来
        val result = search(gameId, page, from = now - DAY / 2, to = now + 60 * DAY, newestFirst = false)
        return result.copy(matches = result.matches.filter { it.status != LiveMatchStatus.Finished })
    }

    /** 最近 180 天打完的比赛，从新到旧。 */
    suspend fun getFinished(gameId: Int, page: Int): LiveMatchPage {
        val now = System.currentTimeMillis() / 1000L
        val result = search(gameId, page, from = now - 180 * DAY, to = now, newestFirst = true)
        return result.copy(matches = result.matches.filter { it.status == LiveMatchStatus.Finished })
    }

    private suspend fun search(gameId: Int, page: Int, from: Long, to: Long, newestFirst: Boolean): LiveMatchPage {
        val data = session.get(
            "/x/esports/match/search/list",
            mapOf(
                "gid" to gameId,
                "pn" to page,
                "ps" to PAGE_SIZE,
                "stime" to from,
                "etime" to to,
                "sort" to if (newestFirst) 1 else 0,
            ),
        ).asObject()
        val total = data?.child("page")?.int("total") ?: 0
        return LiveMatchPage(
            matches = data?.items("contests").orEmpty().map { it.toMatch() },
            hasMore = page * PAGE_SIZE < total,
        )
    }

    private fun JsonObject.toMatch() = LiveMatch(
        id = long("id"),
        season = child("season")?.text("title").orEmpty(),
        stage = text("game_stage"),
        startTime = long("start_time"),
        endTime = long("end_time"),
        status = when (int("contest_status")) {
            STATUS_NOT_STARTED -> LiveMatchStatus.NotStarted
            STATUS_FINISHED -> LiveMatchStatus.Finished
            else -> LiveMatchStatus.Live
        },
        home = child("home").toTeam(),
        away = child("away").toTeam(),
        homeScore = int("home_score"),
        awayScore = int("away_score"),
        roomId = int("live_room"),
        playbackUrl = text("play_back").ifBlank { text("collection_url") },
    )

    private fun JsonObject?.toTeam() = LiveMatchTeam(
        id = this?.long("id") ?: 0L,
        name = this?.text("name").orEmpty(),
        icon = imageUrl(this?.text("icon").orEmpty()),
    )

    /** 选手评分。[round] 为 0 时由服务端决定看哪一局。 */
    suspend fun getGrade(matchId: Long, round: Int = 0): LiveMatchGrade {
        val data = session.get(
            "/x/esports/grade/info",
            mapOf("cid" to matchId, "bo" to round.takeIf { it > 0 }),
        ).asObject()
        val current = round.takeIf { it > 0 } ?: data?.int("current_bo")?.takeIf { it > 0 } ?: 1
        val played = (data?.int("home_score") ?: 0) + (data?.int("away_score") ?: 0)
        return LiveMatchGrade(
            round = current,
            rounds = maxOf(played, current),
            teams = data?.items("teams").orEmpty().map { team ->
                LiveMatchGradeTeam(
                    name = team.text("name"),
                    icon = imageUrl(team.text("logo")),
                    players = team.items("player_grade_detail").map { it.toPlayer() },
                )
            }.filter { it.players.isNotEmpty() },
        )
    }

    private fun JsonObject.toPlayer() = LiveMatchPlayer(
        id = long("player_id"),
        name = text("nickname"),
        portrait = imageUrl(text("portrait")),
        position = text("position"),
        kill = int("kill"),
        death = int("death"),
        assist = int("assist"),
        score = text("avg_grade"),
        voters = int("grade_users"),
        myScore = int("user_grade"),
        remark = text("hot_remark"),
    )

    /** 给选手打分，[score] 是 2、4、6、8、10，对应一到五颗星。 */
    suspend fun grade(account: WriteAccount, matchId: Long, round: Int, playerId: Long, score: Int) {
        try {
            session.postForm(
                "/x/esports/grade/player",
                mapOf("cid" to matchId, "bo" to round, "player_id" to playerId, "score" to score),
                account = account,
            )
        } catch (e: BiliApiException) {
            if (e.code == CODE_NOT_STARTED) throw BiliApiException(e.code, "比赛还没开始，现在不能打分", e.kind)
            throw e
        }
    }
}
