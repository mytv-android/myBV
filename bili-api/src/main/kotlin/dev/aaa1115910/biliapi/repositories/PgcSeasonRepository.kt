package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.entity.season.SeasonFollowState
import dev.aaa1115910.biliapi.entity.video.VideoDetail
import dev.aaa1115910.biliapi.entity.video.season.SeasonDetail
import dev.aaa1115910.biliapi.http.BiliHttpApi
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.util.asObject
import dev.aaa1115910.biliapi.util.child
import dev.aaa1115910.biliapi.util.flag
import dev.aaa1115910.biliapi.util.int
import dev.aaa1115910.biliapi.util.long
import dev.aaa1115910.biliapi.util.text
import kotlinx.coroutines.CancellationException
import org.koin.core.annotation.Single

/** 作品详情。[badges] 是各集的角标（会员、预告、限免），按 epId 查；App 接口不给，是空的 */
class SeasonPageData(val detail: SeasonDetail, val badges: Map<Int, String>)

/**
 * 作品页里和账号无关的补充信息。
 *
 * @param score 10 分制，没有评分时是 0
 * @param startText 开播时间，例如「2024年10月27日11:00」
 * @param price 单独购买的价格，元；不用单独买是 0
 * @param vipHint 要大会员时服务器给的一句话，不要时是空的
 */
data class SeasonExtra(
    val mediaId: Long,
    val score: Float,
    val scoreCount: Long,
    val views: Long,
    val followers: Long,
    val allowReview: Boolean,
    val canWatch: Boolean,
    val started: Boolean,
    val startText: String,
    val price: Float,
    val vipHint: String,
)

/** 当前账号和这部作品的关系。没登录时只有 [areaLimited] 有意义 */
data class SeasonUserStatus(
    val follow: SeasonFollowState,
    val areaLimited: Boolean,
    val paid: Boolean,
    val vip: Boolean,
    val progress: SeasonDetail.UserStatus.Progress?,
)

@Single
class PgcSeasonRepository(
    private val authRepository: AuthRepository,
    private val session: BiliSessionApi,
    private val videoDetailRepository: VideoDetailRepository,
) {
    suspend fun getPage(epId: Int?, seasonId: Int?, preferApiType: ApiType): SeasonPageData {
        if (preferApiType == ApiType.App) {
            return SeasonPageData(videoDetailRepository.getPgcVideoDetail(epId, seasonId, ApiType.App), emptyMap())
        }
        val data = BiliHttpApi.getWebSeasonInfo(
            epId = epId,
            seasonId = seasonId,
            sessData = authRepository.sessionData.orEmpty(),
        ).getResponseData()
        val detail = SeasonDetail.fromSeasonData(data)
        data.episodes.firstOrNull()?.let { detail.playerIcon = playerIcon(it.aid, it.cid) }
        val badges = (data.episodes + data.section.flatMap { it.episodes })
            .filter { it.badge.isNotBlank() }
            .associate { it.id to it.badge }
        return SeasonPageData(detail, badges)
    }

    /** 进度条上的小图标，读不到就用默认的 */
    private suspend fun playerIcon(aid: Long, cid: Long): VideoDetail.PlayerIcon? = try {
        VideoDetail.PlayerIcon.fromPlayerIcon(
            BiliHttpApi.getVideoMoreInfo(
                avid = aid,
                cid = cid,
                sessData = authRepository.sessionData.orEmpty(),
                buvid3 = authRepository.buvid3.orEmpty(),
            ).getResponseData().playerIcon
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    suspend fun getExtra(seasonId: Int): SeasonExtra? {
        val data = session.get("/pgc/view/web/simple/season", mapOf("season_id" to seasonId)).asObject() ?: return null
        val rating = data.child("rating")
        val stat = data.child("stat")
        val rights = data.child("rights")
        val publish = data.child("publish")
        val payment = data.child("payment")
        return SeasonExtra(
            mediaId = data.long("media_id"),
            score = rating?.text("score")?.toFloatOrNull() ?: 0f,
            scoreCount = rating?.long("count") ?: 0L,
            views = stat?.long("views") ?: 0L,
            followers = stat?.long("favorites") ?: 0L,
            allowReview = rights?.flag("allow_review") ?: false,
            canWatch = rights?.flag("can_watch") ?: true,
            started = publish?.flag("is_started") ?: true,
            startText = publish?.text("pub_time_show").orEmpty(),
            price = payment?.text("price")?.toFloatOrNull() ?: 0f,
            vipHint = payment?.text("vip_promotion").orEmpty(),
        )
    }

    suspend fun getUserStatus(seasonId: Int): SeasonUserStatus? {
        val data = session.get("/pgc/view/web/season/user/status", mapOf("season_id" to seasonId)).asObject()
            ?: return null
        return SeasonUserStatus(
            follow = data.toFollowState(),
            areaLimited = data.flag("area_limit"),
            paid = data.flag("pay"),
            vip = data.child("vip_info")?.int("status") == 1,
            progress = data.child("progress")?.takeIf { it.int("last_ep_id") > 0 }?.let {
                SeasonDetail.UserStatus.Progress(
                    lastEpId = it.int("last_ep_id"),
                    lastEpIndex = it.text("last_ep_index"),
                    lastTime = it.int("last_time"),
                )
            },
        )
    }
}
