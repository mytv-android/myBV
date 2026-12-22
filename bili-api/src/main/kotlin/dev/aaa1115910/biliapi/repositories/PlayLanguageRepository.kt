package dev.aaa1115910.biliapi.repositories

import dev.aaa1115910.biliapi.entity.PlayData
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.entity.video.PlayUrlData
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromJsonElement
import org.koin.core.annotation.Single

/** 一种配音 */
data class PlayLanguage(val code: String, val title: String, val isAi: Boolean)

/** 带配音信息的播放地址；[languages] 不含原声 */
class LocalizedPlayData(val playData: PlayData, val languages: List<PlayLanguage>)

/** 视频的配音：先问有哪些，再按选中的语言重新取播放地址。 */
@Single
class PlayLanguageRepository(
    private val session: BiliSessionApi,
    private val authRepository: AuthRepository,
) {
    /**
     * @param language 空字符串是原声
     * @param app 按 App 规则取地址；要和播放内核用的请求头一致，否则 CDN 会拒绝
     */
    suspend fun load(aid: Long, cid: Long, language: String, app: Boolean): LocalizedPlayData =
        authRepository.withRole(AccountRole.Play) { request(aid, cid, language, app) }

    private suspend fun request(aid: Long, cid: Long, language: String, app: Boolean): LocalizedPlayData {
        val data = session.get(
            path = if (app) "/x/player/playurl" else "/x/player/wbi/playurl",
            params = mapOf(
                "avid" to aid,
                "cid" to cid,
                "qn" to VideoPlayRepository.REQUEST_TOP_QN,
                "fnver" to 0,
                "fnval" to VideoPlayRepository.HTTP_FNVAL,
                "fourk" to 1,
                "voice_balance" to 1,
                "cur_language" to language.ifEmpty { null },
                // 没登录时默认只给 480P
                "try_look" to if (session.isLoggedIn) null else 1,
            ),
            app = app,
        )
        val languages = runCatching {
            BiliSessionApi.json.decodeFromJsonElement<LanguageResponse>(data)
        }.getOrNull()?.language?.items.orEmpty()
        return LocalizedPlayData(
            playData = PlayData.fromPlayUrlData(BiliSessionApi.json.decodeFromJsonElement<PlayUrlData>(data)),
            languages = languages.filter { it.code.isNotBlank() }.map {
                PlayLanguage(code = it.code, title = it.title.ifBlank { it.code }, isAi = it.productionType == 2)
            },
        )
    }

    @Serializable
    private data class LanguageResponse(val language: Languages? = null)

    @Serializable
    private data class Languages(val items: List<Item> = emptyList())

    @Serializable
    private data class Item(
        @SerialName("lang") val code: String = "",
        val title: String = "",
        /** 2 是 AI 配音 */
        @SerialName("production_type") val productionType: Int = 0,
    )
}
