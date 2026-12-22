package dev.aaa1115910.biliapi.entity.live

/** 有赛事资料的游戏，编号来自赛事接口。 */
data class LiveMatchGame(val id: Int, val name: String)

enum class LiveMatchStatus { NotStarted, Live, Finished }

data class LiveMatchTeam(val id: Long, val name: String, val icon: String)

/** 一场比赛，时间都是 Unix 秒。 */
data class LiveMatch(
    val id: Long,
    val season: String,
    /** 赛程阶段，如“淘汰赛” */
    val stage: String,
    val startTime: Long,
    val endTime: Long,
    val status: LiveMatchStatus,
    val home: LiveMatchTeam,
    val away: LiveMatchTeam,
    val homeScore: Int,
    val awayScore: Int,
    val roomId: Int,
    /** 回放视频地址，没有时为空 */
    val playbackUrl: String,
)

data class LiveMatchPage(val matches: List<LiveMatch>, val hasMore: Boolean)

data class LiveMatchPlayer(
    val id: Long,
    val name: String,
    val portrait: String,
    val position: String,
    val kill: Int,
    val death: Int,
    val assist: Int,
    /** 平均分，还没人评时为空 */
    val score: String,
    val voters: Int,
    /** 自己打的分，没打过为 0 */
    val myScore: Int,
    /** 热评 */
    val remark: String,
)

data class LiveMatchGradeTeam(val name: String, val icon: String, val players: List<LiveMatchPlayer>)

/** 一局比赛的选手评分。[teams] 为空表示这一局没有开放评分。 */
data class LiveMatchGrade(
    val round: Int,
    val rounds: Int,
    val teams: List<LiveMatchGradeTeam>,
)
