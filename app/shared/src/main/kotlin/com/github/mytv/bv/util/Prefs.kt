@file:Suppress("SpellCheckingInspection")

package com.github.mytv.bv.util

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.materialkolor.PaletteStyle
import de.schnettler.datastore.manager.PreferenceRequest
import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.http.util.generateBuvid
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.BuildConfig
import com.github.mytv.bv.entity.DarkMode
import com.github.mytv.bv.entity.LayoutMode
import com.github.mytv.bv.entity.PlayerType
import com.github.mytv.bv.entity.ShortsAfterEnd
import com.github.mytv.bv.entity.ShortsDanmakuArea
import com.github.mytv.bv.entity.ThemePrefs
import com.github.mytv.bv.entity.ThemeSource
import com.github.mytv.bv.entity.ThemeType
import com.github.mytv.bv.network.GithubMirror
import com.github.mytv.bv.network.SponsorBlockConfig
import com.github.mytv.bv.player.danmaku.DanmakuLaneDensity
import com.github.mytv.bv.player.entity.Audio
import com.github.mytv.bv.player.entity.AudioBalanceLevel
import com.github.mytv.bv.player.entity.DanmakuType
import com.github.mytv.bv.player.entity.PlayMode
import com.github.mytv.bv.player.entity.PlaybackBufferProfile
import com.github.mytv.bv.player.entity.PlayerLongPressAction
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.player.entity.VideoCodec
import com.github.mytv.bv.player.entity.VideoRenderMode
import com.github.mytv.bv.player.playback.deviceDefaultsToSurfaceRecreateCompat
import com.github.mytv.bv.security.CredentialCipher
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.runBlocking
import java.util.Date
import java.util.UUID
import kotlin.math.roundToInt

object Prefs {
    private val dsm = BVApp.dataStoreManager
    val logger = KotlinLogging.logger { }

    var isLogin: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefIsLoginRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefIsLoginKey, value) }

    var uid: Long
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefUidRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefUidKey, value) }

    var sid: String
        get() = CredentialCipher.open(runBlocking { dsm.getPreferenceFlow(PrefKeys.prefSidRequest).first() })
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefSidKey, CredentialCipher.seal(value)) }

    var sessData: String
        get() = CredentialCipher.open(runBlocking { dsm.getPreferenceFlow(PrefKeys.prefSessDataRequest).first() })
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefSessDataKey, CredentialCipher.seal(value)) }

    var biliJct: String
        get() = CredentialCipher.open(runBlocking { dsm.getPreferenceFlow(PrefKeys.prefBiliJctRequest).first() })
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefBiliJctKey, CredentialCipher.seal(value)) }

    var uidCkMd5: String
        get() = CredentialCipher.open(runBlocking { dsm.getPreferenceFlow(PrefKeys.prefUidCkMd5Request).first() })
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefUidCkMd5Key, CredentialCipher.seal(value)) }

    var tokenExpiredData: Date
        get() = Date(runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefTokenExpiredDateRequest).first()
        })
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefTokenExpiredDateKey, value.time)
        }

    var defaultQuality: Resolution
        get() = runBlocking {
            Resolution.fromCode(dsm.getPreferenceFlow(PrefKeys.prefDefaultQualityRequest).first())
                ?: Resolution.R1080P
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefDefaultQualityKey, value.code)
        }

    var defaultPlaySpeed: Float
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefDefaultPlaySpeedRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefDefaultPlaySpeedKey, value) }

    var defaultAudio: Audio
        get() = runBlocking {
            Audio.fromCode(dsm.getPreferenceFlow(PrefKeys.prefDefaultAudioRequest).first())
                ?: Audio.A192K
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefDefaultAudioKey, value.code) }

    var defaultDanmakuSize: Int
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultDanmakuSizeRequest).first()
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefDefaultDanmakuSizeKey, value) }

    var defaultDanmakuScale: Float
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultDanmakuScaleRequest).first()
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefDefaultDanmakuScaleKey, value) }

    var defaultDanmakuTransparency: Int
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultDanmakuTransparencyRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefDefaultDanmakuTransparencyKey, value)
        }

    var defaultDanmakuOpacity: Float
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultDanmakuOpacityRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefDefaultDanmakuOpacityKey, value)
        }

    var defaultDanmakuEnabled: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultDanmakuEnabledRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefDefaultDanmakuEnabledKey, value)
        }

    var defaultDanmakuTypes: List<DanmakuType>
        get() = runBlocking {
            val danmakuTypeIdsString =
                dsm.getPreferenceFlow(PrefKeys.prefDefaultDanmakuTypesRequest).first()
            if (danmakuTypeIdsString == "") {
                emptyList()
            } else {
                danmakuTypeIdsString.split(",").map { DanmakuType.entries[it.toInt()] }
            }
        }
        set(value) = runBlocking {
            dsm.editPreference(
                PrefKeys.prefDefaultDanmakuTypesKey,
                value.map { it.ordinal }.joinToString(",")
            )
        }

    var defaultDanmakuArea: Float
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultDanmakuAreaRequest).first()
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefDefaultDanmakuAreaKey, value) }

    /** 用户是否显式设置过全局弹幕区域；未设置过时返回 null，供刷刷区分「继承全局」与「按设备兜底」。 */
    val configuredDefaultDanmakuArea: Float?
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultDanmakuAreaRawRequest).first()
                .takeIf { it >= 0f }
        }

    var defaultDanmakuLaneDensity: DanmakuLaneDensity
        get() = runBlocking {
            val name = dsm.getPreferenceFlow(PrefKeys.prefDefaultDanmakuLaneDensityRequest).first()
            DanmakuLaneDensity.entries.firstOrNull { it.name == name } ?: DanmakuLaneDensity.Standard
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefDefaultDanmakuLaneDensityKey, value.name)
        }

    var defaultDanmakuRollingDurationFactor: Float
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultDanmakuRollingDurationFactorRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefDefaultDanmakuRollingDurationFactorKey, value)
        }

    var defaultDanmakuFilterLevel: Int
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultDanmakuFilterLevelRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefDefaultDanmakuFilterLevelKey, value)
        }

    var defaultLiveDanmakuFilterLevel: Int
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultLiveDanmakuFilterLevelRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefDefaultLiveDanmakuFilterLevelKey, value)
        }

    var defaultVideoCodec: com.github.mytv.bv.player.entity.VideoCodec
        get() = com.github.mytv.bv.player.entity.VideoCodec.Companion.fromCode(
            runBlocking { dsm.getPreferenceFlow(PrefKeys.prefDefaultVideoCodecRequest).first() }
        )
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefDefaultVideoCodecKey, value.ordinal)
        }

    var enableFirebaseCollection: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefEnabledFirebaseCollectionRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefEnabledFirebaseCollectionKey, value)
        }

    var incognitoMode: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefIncognitoModeRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefIncognitoModeKey, value) }

    /**
     * 纯净模式：只看已关注 UP 主的视频。这里只存开关状态；开启要求当前账号设有用户锁，
     * 关闭要验证 [pureModeGuardLock]，两步都在界面层完成。
     */
    var pureMode: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefPureModeRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefPureModeKey, value) }

    val pureModeFlow: Flow<Boolean> by lazy { dsm.getPreferenceFlow(PrefKeys.prefPureModeRequest) }

    /** 纯净模式的守护账号：退出或删除这个账号，都要先验证 [pureModeGuardLock]。 */
    var pureModeGuardUid: Long
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefPureModeGuardUidRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefPureModeGuardUidKey, value) }

    /**
     * 纯净模式的密码：开启时守护账号的用户锁。单独存一份，不跟着账号记录走——
     * 从本机移除账号会连锁一起删掉，重新登录的记录没有锁，否则就能绕过去。
     * 和 UserDB.lock 是同一份文本，格式见 [com.github.mytv.bv.security.LockHasher]。
     */
    var pureModeGuardLock: String
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefPureModeGuardLockRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefPureModeGuardLockKey, value) }

    /** 已关注 UP 主 mid 的本地缓存（逗号分隔）及其对应的账号；断网时沿用上次的名单。 */
    var followedMidsCache: String
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefFollowedMidsCacheRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefFollowedMidsCacheKey, value) }

    var followedMidsCacheUid: Long
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefFollowedMidsCacheUidRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefFollowedMidsCacheUidKey, value) }

    var defaultSubtitleFontSize: TextUnit
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultSubtitleFontSizeRequest).first().sp
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefDefaultSubtitleFontSizeKey, value.value.roundToInt())
        }

    var defaultSubtitleBackgroundOpacity: Float
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultSubtitleBackgroundOpacityRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefDefaultSubtitleBackgroundOpacityKey, value)
        }

    var defaultSubtitleBottomPadding: Dp
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultSubtitleBottomPaddingRequest).first().dp
        }
        set(value) = runBlocking {
            dsm.editPreference(
                PrefKeys.prefDefaultSubtitleBottomPaddingKey, value.value.roundToInt()
            )
        }

    var showFps: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefShowFpsRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefShowFpsKey, value) }

    var buvid: String
        get() = runBlocking {
            val id = dsm.getPreferenceFlow(PrefKeys.prefBuvidRequest).first()
            if (id != "") {
                id
            } else {
                // App 侧 Buvid 必须自己持久化；Web 侧 buvid3/buvid4 由 finger/spi 成对签发，
                // 两者是独立边界，不能互相覆盖。
                val randomBuvid = generateBuvid()
                buvid = randomBuvid
                randomBuvid
            }
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefBuvidKey, value) }

    var buvid3: String
        get() = runBlocking {
            val id = dsm.getPreferenceFlow(PrefKeys.prefBuvid3Request).first()
            if (id != "") {
                id
            } else {
                //random buvid3
                val randomBuvid3 = "${UUID.randomUUID()}${(0..9).random()}infoc"
                buvid3 = randomBuvid3
                randomBuvid3
            }
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefBuvid3Key, value) }

    /** 本地设备指纹 fp_local；首次读取时生成并持久化。 */
    var fpLocal: String
        get() = runBlocking {
            val id = dsm.getPreferenceFlow(PrefKeys.prefFpLocalRequest).first()
            if (id != "") {
                id
            } else {
                val random = generateBuvid()
                fpLocal = random
                random
            }
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefFpLocalKey, value) }

    /** 服务端指纹 fp_remote（/x/resource/fingerprint 返回）。 */
    var fpRemote: String
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefFpRemoteRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefFpRemoteKey, value) }

    /** 未登录游客 ID。 */
    var guestId: String
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefGuestIdRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefGuestIdKey, value) }

    /** 大屏展示/投屏标识。 */
    var displayId: String
        get() = runBlocking {
            val id = dsm.getPreferenceFlow(PrefKeys.prefDisplayIdRequest).first()
            if (id != "") {
                id
            } else {
                val random = UUID.randomUUID().toString().replace("-", "")
                displayId = random
                random
            }
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefDisplayIdKey, value) }

    /** 设备 ID；首次读取时生成并持久化。 */
    var deviceId: String
        get() = runBlocking {
            val id = dsm.getPreferenceFlow(PrefKeys.prefDeviceIdRequest).first()
            if (id != "") {
                id
            } else {
                val random = UUID.randomUUID().toString().replace("-", "")
                deviceId = random
                random
            }
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefDeviceIdKey, value) }

    /** 首次启动时间戳（毫秒）。 */
    var firstLaunchTime: Long
        get() = runBlocking {
            val value = dsm.getPreferenceFlow(PrefKeys.prefFirstLaunchTimeRequest).first()
            if (value > 0) {
                value
            } else {
                val now = System.currentTimeMillis()
                firstLaunchTime = now
                now
            }
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefFirstLaunchTimeKey, value) }

    /** 关闭个性化推荐。 */
    var disableRcmd: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefDisableRcmdRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefDisableRcmdKey, value) }

    /** 青少年模式。 */
    var teenagersMode: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefTeenagersModeRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefTeenagersModeKey, value) }

    /** 青少年年龄档。 */
    var teenagersAge: Int
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefTeenagersAgeRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefTeenagersAgeKey, value) }

    /**
     * Web 指纹/票据 cookie（buvid3、buvid4、b_nut、bili_ticket 等），
     * 以 "name=value;name=value;" 格式存储。账号级 cookie 不放这里，避免登出后仍被注入。
     */
    var webExtraCookies: String
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefWebExtraCookiesRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefWebExtraCookiesKey, value)
        }

    fun getWebCookie(name: String): String? = webCookieMap(webExtraCookies)[name]

    fun setWebCookies(map: Map<String, String>) {
        webExtraCookies = buildString {
            (webCookieMap(webExtraCookies) + map).forEach { (key, value) ->
                if (value.isNotBlank()) append("$key=$value;")
            }
        }
    }

    /** 丢弃指定 Web cookie，用于换号后作废上一个会话签发的账号级票据 */
    fun removeWebCookies(names: Set<String>) {
        val kept = webCookieMap(webExtraCookies).filterKeys { it !in names }
        webExtraCookies = buildString {
            kept.forEach { (key, value) -> if (value.isNotBlank()) append("$key=$value;") }
        }
    }

    private fun webCookieMap(raw: String): Map<String, String> =
        raw.split(";").mapNotNull { part ->
            val index = part.indexOf("=")
            if (index <= 0) return@mapNotNull null
            part.substring(0, index).trim() to part.substring(index + 1).trim()
        }.toMap()

    var playerType: PlayerType
        get() = runBlocking {
            runCatching {
                PlayerType.entries[dsm.getPreferenceFlow(PrefKeys.prefPlayerTypeRequest).first()]
            }.getOrDefault(PlayerType.Media3)
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefPlayerTypeKey, value.ordinal) }

    /**
     * 视频画面渲染方式，默认 [VideoRenderMode.SurfaceView]。
     * 只在进入播放页时读一次；GLSurfaceView 用于绕开部分盒子 SurfaceView 下发白的合成问题，
     * 多一次 GPU 拷贝且不做 HDR 色调映射，所以不是默认。见 [VideoRenderMode]。
     */
    var videoRenderMode: VideoRenderMode
        get() = runBlocking {
            VideoRenderMode.entries.getOrElse(
                dsm.getPreferenceFlow(PrefKeys.prefVideoRenderModeRequest).first()
            ) { VideoRenderMode.SurfaceView }
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefVideoRenderModeKey, value.ordinal)
        }

    val densityFlow: Flow<Float> by lazy { dsm.getPreferenceFlow(PrefKeys.prefDensityRequest) }
    var density: Float
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefDensityRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefDensityKey, value) }

    /** 界面布局：默认 [LayoutMode.Auto] 按设备与宽度自动判断，其余三项强制指定布局 */
    val layoutModeFlow: Flow<LayoutMode> by lazy {
        dsm.getPreferenceFlow(PrefKeys.prefLayoutModeRequest)
            .transform { ordinal -> emit(LayoutMode.entries.getOrElse(ordinal) { LayoutMode.Auto }) }
    }

    var layoutMode: LayoutMode
        get() = runBlocking {
            LayoutMode.entries.getOrElse(
                dsm.getPreferenceFlow(PrefKeys.prefLayoutModeRequest).first()
            ) { LayoutMode.Auto }
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefLayoutModeKey, value.ordinal) }

    var updateAlpha: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefAlphaRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefAlphaKey, value) }

    var accessToken: String
        get() = CredentialCipher.open(runBlocking { dsm.getPreferenceFlow(PrefKeys.prefAccessTokenRequest).first() })
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefAccessTokenKey, CredentialCipher.seal(value)) }

    var refreshToken: String
        get() = CredentialCipher.open(runBlocking { dsm.getPreferenceFlow(PrefKeys.prefRefreshTokenRequest).first() })
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefRefreshTokenKey, CredentialCipher.seal(value)) }

    var apiType: ApiType
        get() = runBlocking {
            ApiType.entries[dsm.getPreferenceFlow(PrefKeys.prefApiTypeRequest).first()]
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefApiTypeKey, value.ordinal) }

    /** 电视桌面频道的 channelId / programId / 墓碑，JSON 串 */
    var tvChannelsState: String
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefTvChannelsStateRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefTvChannelsStateKey, value)
        }

    var enableProxy: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefEnabelProxyRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefEnableProxyKey, value) }

    /** 仅使用 IPv4：过滤 AAAA 解析，规避部分盒子 IPv6 路由异常 */
    var ipv4Only: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefIpv4OnlyRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefIpv4OnlyKey, value) }

    var proxyHttpServer: String
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefProxyHttpServerRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefProxyHttpServerKey, value) }

    var proxyGRPCServer: String
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefProxyGRPCServerRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefProxyGRPCServerKey, value) }

    var lastVersionCode: Int
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefLastVersionCodeRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefLastVersionCodeKey, value) }

    var showedRemoteControllerPanelDemo: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefShowedRemoteControllerPanelDemoRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefShowedRemoteControllerPanelDemoKey, value)
        }

    var preferOfficialCdn: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefPreferOfficialCdnRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefPreferOfficialCdn, value) }

    /** GitHub 更新线路（检查更新与下载），见 [GithubMirror]。 */
    var githubMirror: GithubMirror
        get() = runBlocking { GithubMirror.fromName(dsm.getPreferenceFlow(PrefKeys.prefGithubMirrorRequest).first()) }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefGithubMirrorKey, value.name) }

    /** 起播时对候选 CDN 地址测速并按吞吐排序；默认关闭 */
    var autoSelectCdn: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefAutoSelectCdnRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefAutoSelectCdnKey, value) }

    /** 播放失败/频繁缓冲时自动切到下一个候选 CDN 地址；默认开启 */
    var enableCdnFailover: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefEnableCdnFailoverRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefEnableCdnFailoverKey, value) }

    var defaultDanmakuMask: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDefaultDanmakuMaskRequest).first()
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefDefaultDanmakuMask, value) }

    var enableFfmpegAudioRenderer: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefEnableFfmpegEndererRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(
                PrefKeys.prefEnableFfmpegAudioRenderer,
                value
            )
        }

    /** 音量均衡挡位，默认关闭；只在新播放器创建时读取 */
    var playerAudioBalanceLevel: AudioBalanceLevel
        get() = runBlocking {
            AudioBalanceLevel.entries.getOrElse(
                dsm.getPreferenceFlow(PrefKeys.prefPlayerAudioBalanceLevelRequest).first()
            ) { AudioBalanceLevel.Off }
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefPlayerAudioBalanceLevelKey, value.ordinal)
        }

    /** 起播与恢复缓冲档位，默认均衡；只在新播放器创建时读取 */
    var playerBufferProfile: PlaybackBufferProfile
        get() = runBlocking {
            PlaybackBufferProfile.entries.getOrElse(
                dsm.getPreferenceFlow(PrefKeys.prefPlayerBufferProfileRequest).first()
            ) { PlaybackBufferProfile.Balanced }
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefPlayerBufferProfileKey, value.ordinal)
        }

    /** 跳过静音段，默认关闭；只在新播放器创建时读取（2.5 倍速及以上才真正生效） */
    var playerSkipSilence: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefPlayerSkipSilenceRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefPlayerSkipSilenceKey, value)
        }

    /**
     * 「换面重建解码器」：Surface 变化即释放并重建视频解码器，
     * 规避部分 SoC 硬解不支持运行期 setOutputSurface 的黑屏 / 播放失败。
     * 没设置过时按设备解码器自动判定默认值，见 [deviceDefaultsToSurfaceRecreateCompat]；
     * 只在新播放器创建时读取。
     */
    var surfaceRecreateCompat: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefSurfaceRecreateCompatRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefSurfaceRecreateCompatKey, value)
        }

    /**
     * 播放器自身的音量（0..1），默认 1（满音量）。
     * 与系统音量相互独立：改它不动系统媒体音量，只作用于 App 内播放内核。
     * 新播放器创建时读取；播放过程中在播放菜单里调节会立即生效并回写这里。
     */
    var playerVolume: Float
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefPlayerVolumeRequest).first()
                .coerceIn(0f, 1f)
        }
        set(value) = runBlocking {
            dsm.editPreference(
                PrefKeys.prefPlayerVolumeKey,
                value.coerceIn(0f, 1f)
            )
        }

    /**
     * 刷刷弹幕开关。没设置过（-1）时沿用主播放器的默认开关。
     */
    var shortsDanmakuEnabled: Boolean
        get() = runBlocking {
            when (dsm.getPreferenceFlow(PrefKeys.prefShortsDanmakuEnabledRequest).first()) {
                0 -> false
                1 -> true
                else -> defaultDanmakuEnabled
            }
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefShortsDanmakuEnabledKey, if (value) 1 else 0)
        }

    /** 刷刷弹幕区域；没设置过时返回 null，由界面优先继承全局弹幕区域，未设全局时再按设备兜底 */
    var shortsDanmakuArea: ShortsDanmakuArea?
        get() = runBlocking {
            ShortsDanmakuArea.entries.getOrNull(
                dsm.getPreferenceFlow(PrefKeys.prefShortsDanmakuAreaRequest).first()
            )
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefShortsDanmakuAreaKey, value?.ordinal ?: -1)
        }

    /** 刷刷播完后：循环本条（默认）/ 自动下一条 */
    var shortsAfterEnd: ShortsAfterEnd
        get() = runBlocking {
            ShortsAfterEnd.entries.getOrNull(
                dsm.getPreferenceFlow(PrefKeys.prefShortsAfterEndRequest).first()
            ) ?: ShortsAfterEnd.Loop
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefShortsAfterEndKey, value.ordinal)
        }

    /** 电视刷刷的按键提示是否已经显示过 */
    var shortsTvHintShown: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefShortsTvHintShownRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefShortsTvHintShownKey, value) }

    /** 手机刷刷「UP 主页改为点头像」的提示是否已经显示过 */
    var shortsSwipeHintShown: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefShortsSwipeHintShownRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefShortsSwipeHintShownKey, value) }

    /** 旧版「自动跳过 PGC 片头片尾」开关，只用来决定没选过新选项时的默认值 */
    val skipPgcIntroOutro: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefSkipPgcIntroOutroRequest).first()
        }

    /** 显示播放器左下角的加载日志，默认开启 */
    var showPlayerLogs: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefShowPlayerLogsRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefShowPlayerLogsKey, value)
        }

    /** 播放器左下角显示调试信息（时间 / 分辨率 / 码率 / 编码），默认关闭 */
    var showDebugInfo: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefShowDebugInfoRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefShowDebugInfoKey, value)
        }

    /** 播放器左下角与详情页显示在线观看人数（「N人正在看」），默认开启 */
    var showWatchingCount: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefShowWatchingCountRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefShowWatchingCountKey, value)
        }

    /** 播放中在屏幕底部显示细进度条，默认关闭 */
    var playerProgressBarEnabled: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefPlayerProgressBarRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefPlayerProgressBarKey, value)
        }

    /** 播放中按 Home 离开 App 时自动进入画中画，默认开启；关闭后离开即暂停 */
    var autoPictureInPicture: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefAutoPictureInPictureRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefAutoPictureInPictureKey, value)
        }

    /** 后台听：开启后切后台或熄屏时继续输出音频，并通过媒体通知提供播放控制，默认关闭 */
    var backgroundAudio: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefBackgroundAudioRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefBackgroundAudioKey, value)
        }

    /** 详情页自动全屏：进入视频详情页后自动全屏播放视频，默认关闭（仅触屏端内嵌播放器生效） */
    var detailAutoFullscreen: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefDetailAutoFullscreenRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefDetailAutoFullscreenKey, value)
        }

    /** 使用空降助手标注自动跳过 UP 推广/赞助片段；上游服务停止后强制关闭 */
    var skipSponsorSegments: Boolean
        get() = SponsorBlockConfig.AVAILABLE && runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefSkipSponsorSegmentsRequest).first()
        }
        set(value) {
            if (SponsorBlockConfig.AVAILABLE) {
                runBlocking { dsm.editPreference(PrefKeys.prefSkipSponsorSegmentsKey, value) }
            }
        }

    /** 空降助手匿名用户 ID；首次提交时生成并持久化，不随 B 站账号变化。 */
    var sponsorBlockUserId: String
        get() = runBlocking {
            val id = dsm.getPreferenceFlow(PrefKeys.prefSponsorBlockUserIdRequest).first()
            if (id.length >= 30) {
                id
            } else {
                val random = UUID.randomUUID().toString().replace("-", "")
                sponsorBlockUserId = random
                random
            }
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefSponsorBlockUserIdKey, value) }

    /** 电视端长按确认键行为，默认加速播放（照搬 fantasy） */
    var playerLongPressAction: PlayerLongPressAction
        get() = runBlocking {
            PlayerLongPressAction.entries.getOrElse(
                dsm.getPreferenceFlow(PrefKeys.prefPlayerLongPressActionRequest).first()
            ) { PlayerLongPressAction.SpeedUp }
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefPlayerLongPressActionKey, value.ordinal)
        }

    /** 长按确认键加速播放时的倍速，默认 2× */
    var playerLongPressSpeed: Float
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefPlayerLongPressSpeedRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefPlayerLongPressSpeedKey, value)
        }

    var blacklistUser: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefBlacklistUserRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefBlacklistUserKey, value) }

    var themeType: ThemeType
        get() = runBlocking {
            ThemeType.entries[dsm.getPreferenceFlow(PrefKeys.prefThemeTypeRequest).first()]
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefThemeTypeKey, value.ordinal) }

    val themeTypeFlow: Flow<ThemeType> by lazy {
        dsm.getPreferenceFlow(PrefKeys.prefThemeTypeRequest)
            .transform { ordinal -> emit(ThemeType.entries[ordinal]) }
    }

    var defaultPlayMode: PlayMode
        get() = runBlocking {
            PlayMode.entries[dsm.getPreferenceFlow(PrefKeys.prefPlayModeRequest).first()]
        }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefPlayModeKey, value.ordinal) }

    /** 缓存阈值（MB，0 = 不限制，默认不限制）。 */
    var cacheThreshold: Int
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefCacheThresholdRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefCacheThresholdKey, value)
        }

    /** 缓存自动清理开关（默认开启，但阈值为「不限制」时不会清理）。 */
    var cacheAutoClean: Boolean
        get() = runBlocking {
            dsm.getPreferenceFlow(PrefKeys.prefCacheAutoCleanRequest).first()
        }
        set(value) = runBlocking {
            dsm.editPreference(PrefKeys.prefCacheAutoCleanKey, value)
        }

    /** 触控反馈开关，默认开启；仅触屏输入模式生效。 */
    var hapticFeedbackEnabled: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PrefKeys.prefHapticFeedbackRequest).first() }
        set(value) = runBlocking { dsm.editPreference(PrefKeys.prefHapticFeedbackKey, value) }

    val hapticFeedbackFlow: Flow<Boolean> by lazy {
        dsm.getPreferenceFlow(PrefKeys.prefHapticFeedbackRequest)
    }

    val themePrefsFlow: Flow<ThemePrefs> by lazy {
        combine(
            dsm.getPreferenceFlow(PrefKeys.prefThemeSourceRequest),
            dsm.getPreferenceFlow(PrefKeys.prefSeedColorRequest),
            dsm.getPreferenceFlow(PrefKeys.prefPaletteStyleRequest),
            dsm.getPreferenceFlow(PrefKeys.prefContrastRequest),
            dsm.getPreferenceFlow(PrefKeys.prefDarkModeRequest),
        ) { source, seed, style, contrast, dark ->
            ThemePrefs(
                source = ThemeSource.entries[source],
                seed = Color(seed),
                style = PaletteStyle.entries[style],
                contrast = contrast.toDouble(),
                darkMode = DarkMode.entries[dark],
            )
        }
            .combine(dsm.getPreferenceFlow(PrefKeys.prefContentSeedRequest)) { p, c -> p.copy(contentSeed = if (c == 0) null else Color(c)) }
            .combine(dsm.getPreferenceFlow(PrefKeys.prefCoverThemeRequest)) { p, v -> p.copy(coverTheme = v) }
            .combine(dsm.getPreferenceFlow(PrefKeys.prefReduceMotionRequest)) { p, v -> p.copy(reduceMotion = v) }
    }

    suspend fun setThemeSource(v: ThemeSource) = dsm.editPreference(PrefKeys.prefThemeSourceKey, v.ordinal)
    suspend fun setSeedColor(v: Color) = dsm.editPreference(PrefKeys.prefSeedColorKey, v.toArgb())
    suspend fun setContentSeed(v: Color) = dsm.editPreference(PrefKeys.prefContentSeedKey, v.toArgb())
    suspend fun setPaletteStyle(v: PaletteStyle) = dsm.editPreference(PrefKeys.prefPaletteStyleKey, v.ordinal)
    suspend fun setContrast(v: Float) = dsm.editPreference(PrefKeys.prefContrastKey, v)
    suspend fun setDarkMode(v: DarkMode) = dsm.editPreference(PrefKeys.prefDarkModeKey, v.ordinal)
    suspend fun setCoverTheme(v: Boolean) = dsm.editPreference(PrefKeys.prefCoverThemeKey, v)
    suspend fun setReduceMotion(v: Boolean) = dsm.editPreference(PrefKeys.prefReduceMotionKey, v)
    suspend fun setHapticFeedbackEnabled(v: Boolean) = dsm.editPreference(PrefKeys.prefHapticFeedbackKey, v)
}

object PrefKeys {
    val prefIsLoginKey = booleanPreferencesKey("il")
    val prefUidKey = longPreferencesKey("uid")
    val prefSidKey = stringPreferencesKey("sid")
    val prefSessDataKey = stringPreferencesKey("sd")
    val prefBiliJctKey = stringPreferencesKey("bj")
    val prefUidCkMd5Key = stringPreferencesKey("ucm")
    val prefTokenExpiredDateKey = longPreferencesKey("ted")
    val prefDefaultQualityKey = intPreferencesKey("dq")
    val prefDefaultAudioKey = intPreferencesKey("da")
    val prefDefaultPlaySpeedKey = floatPreferencesKey("dps")
    val prefDefaultDanmakuSizeKey = intPreferencesKey("dds")
    val prefDefaultDanmakuScaleKey = floatPreferencesKey("dds2")
    val prefDefaultDanmakuTransparencyKey = intPreferencesKey("ddt")
    val prefDefaultDanmakuOpacityKey = floatPreferencesKey("ddo")
    val prefDefaultDanmakuEnabledKey = booleanPreferencesKey("dde")
    val prefDefaultDanmakuTypesKey = stringPreferencesKey("ddts")
    val prefDefaultDanmakuAreaKey = floatPreferencesKey("dda")
    val prefDefaultDanmakuLaneDensityKey = stringPreferencesKey("ddld")
    val prefDefaultDanmakuRollingDurationFactorKey = floatPreferencesKey("ddrdf")
    val prefDefaultDanmakuFilterLevelKey = intPreferencesKey("default_danmaku_filter_level")
    val prefDefaultLiveDanmakuFilterLevelKey = intPreferencesKey("default_live_danmaku_filter_level")
    val prefDefaultVideoCodecKey = intPreferencesKey("dvc")
    val prefEnabledFirebaseCollectionKey = booleanPreferencesKey("efc")
    val prefIncognitoModeKey = booleanPreferencesKey("im")
    val prefDefaultSubtitleFontSizeKey = intPreferencesKey("dsfs")
    val prefDefaultSubtitleBackgroundOpacityKey = floatPreferencesKey("dsbo")
    val prefDefaultSubtitleBottomPaddingKey = intPreferencesKey("dsbp")
    val prefShowFpsKey = booleanPreferencesKey("sf")
    val prefBuvidKey = stringPreferencesKey("random_buvid")
    val prefBuvid3Key = stringPreferencesKey("random_buvid3")
    val prefFpLocalKey = stringPreferencesKey("fp_local")
    val prefFpRemoteKey = stringPreferencesKey("fp_remote")
    val prefGuestIdKey = stringPreferencesKey("guest_id")
    val prefDisplayIdKey = stringPreferencesKey("display_id")
    val prefDeviceIdKey = stringPreferencesKey("device_id")
    val prefFirstLaunchTimeKey = longPreferencesKey("first_launch_time")
    val prefDisableRcmdKey = booleanPreferencesKey("disable_rcmd")
    val prefTeenagersModeKey = booleanPreferencesKey("teenagers_mode")
    val prefTeenagersAgeKey = intPreferencesKey("teenagers_age")
    val prefPureModeKey = booleanPreferencesKey("pure_mode")
    val prefPureModeGuardUidKey = longPreferencesKey("pure_mode_guard_uid")
    val prefPureModeGuardLockKey = stringPreferencesKey("pure_mode_guard_lock")
    val prefFollowedMidsCacheKey = stringPreferencesKey("pure_followed_mids")
    val prefFollowedMidsCacheUidKey = longPreferencesKey("pure_followed_mids_uid")
    val prefWebExtraCookiesKey = stringPreferencesKey("web_extra_cookies")
    val prefPlayerTypeKey = intPreferencesKey("pt")
    val prefVideoRenderModeKey = intPreferencesKey("video_render_mode")
    val prefDensityKey = floatPreferencesKey("density")
    val prefLayoutModeKey = intPreferencesKey("bv_layout_mode")
    val prefAlphaKey = booleanPreferencesKey("alpha")
    val prefAccessTokenKey = stringPreferencesKey("access_token")
    val prefRefreshTokenKey = stringPreferencesKey("refresh_token")
    val prefApiTypeKey = intPreferencesKey("api_type")
    val prefEnableProxyKey = booleanPreferencesKey("enable_proxy")
    val prefIpv4OnlyKey = booleanPreferencesKey("ipv4_only")
    val prefProxyHttpServerKey = stringPreferencesKey("proxy_http_server")
    val prefProxyGRPCServerKey = stringPreferencesKey("proxy_grpc_server")
    val prefGithubMirrorKey = stringPreferencesKey("github_mirror")
    val prefGithubMirrorRequest = PreferenceRequest(prefGithubMirrorKey, "")
    val prefLastVersionCodeKey = intPreferencesKey("last_version_code")
    val prefShowedRemoteControllerPanelDemoKey = booleanPreferencesKey("showed_rcpd")
    val prefPreferOfficialCdn = booleanPreferencesKey("prefer_official_cdn")
    val prefAutoSelectCdnKey = booleanPreferencesKey("auto_select_cdn")
    val prefEnableCdnFailoverKey = booleanPreferencesKey("enable_cdn_failover")
    val prefDefaultDanmakuMask = booleanPreferencesKey("prefer_enable_webmark")
    val prefEnableFfmpegAudioRenderer = booleanPreferencesKey("enable_ffmpeg_audio_renderer")
    val prefPlayerAudioBalanceLevelKey = intPreferencesKey("player_audio_balance_level")
    val prefPlayerBufferProfileKey = intPreferencesKey("player_buffer_profile")
    val prefPlayerSkipSilenceKey = booleanPreferencesKey("player_skip_silence")
    val prefSurfaceRecreateCompatKey = booleanPreferencesKey("surface_recreate_compat")
    val prefPlayerVolumeKey = floatPreferencesKey("player_volume")
    val prefShortsDanmakuEnabledKey = intPreferencesKey("shorts_danmaku_enabled")
    val prefShortsDanmakuAreaKey = intPreferencesKey("shorts_danmaku_area")
    val prefShortsAfterEndKey = intPreferencesKey("shorts_after_end")
    val prefShortsTvHintShownKey = booleanPreferencesKey("shorts_tv_hint_shown")
    val prefShortsSwipeHintShownKey = booleanPreferencesKey("shorts_swipe_hint_shown")
    val prefSkipPgcIntroOutroKey = booleanPreferencesKey("skip_pgc_intro_outro")
    val prefShowPlayerLogsKey = booleanPreferencesKey("show_player_logs")
    val prefShowDebugInfoKey = booleanPreferencesKey("show_debug_info")
    val prefShowWatchingCountKey = booleanPreferencesKey("show_watching_count")
    val prefPlayerProgressBarKey = booleanPreferencesKey("player_progress_bar")
    val prefAutoPictureInPictureKey = booleanPreferencesKey("auto_picture_in_picture")
    val prefBackgroundAudioKey = booleanPreferencesKey("background_audio")
    val prefDetailAutoFullscreenKey = booleanPreferencesKey("detail_auto_fullscreen")
    val prefSkipSponsorSegmentsKey = booleanPreferencesKey("skip_sponsor_segments")
    val prefSponsorBlockUserIdKey = stringPreferencesKey("sponsor_block_user_id")
    val prefPlayerLongPressActionKey = intPreferencesKey("player_long_press_action")
    val prefPlayerLongPressSpeedKey = floatPreferencesKey("player_long_press_speed")
    val prefBlacklistUserKey = booleanPreferencesKey("blacklist_user")
    val prefThemeTypeKey = intPreferencesKey("theme_type")
    val prefPlayModeKey = intPreferencesKey("play_mode")
    val prefCacheThresholdKey = intPreferencesKey("cache_threshold")
    val prefCacheAutoCleanKey = booleanPreferencesKey("cache_auto_clean")
    val prefTvChannelsStateKey = stringPreferencesKey("tv_channels_state")

    val prefIsLoginRequest = PreferenceRequest(prefIsLoginKey, false)
    val prefUidRequest = PreferenceRequest(prefUidKey, 0)
    val prefSidRequest = PreferenceRequest(prefSidKey, "")
    val prefSessDataRequest = PreferenceRequest(prefSessDataKey, "")
    val prefBiliJctRequest = PreferenceRequest(prefBiliJctKey, "")
    val prefUidCkMd5Request = PreferenceRequest(prefUidCkMd5Key, "")
    val prefTokenExpiredDateRequest = PreferenceRequest(prefTokenExpiredDateKey, 0)
    val prefDefaultPlaySpeedRequest = PreferenceRequest(prefDefaultPlaySpeedKey, 1f)
    val prefDefaultQualityRequest = PreferenceRequest(prefDefaultQualityKey, Resolution.R1080P.code)
    val prefDefaultAudioRequest = PreferenceRequest(prefDefaultAudioKey, Audio.A192K.code)
    val prefDefaultDanmakuSizeRequest = PreferenceRequest(prefDefaultDanmakuSizeKey, 6)
    val prefDefaultDanmakuScaleRequest = PreferenceRequest(prefDefaultDanmakuScaleKey, 1f)
    val prefDefaultDanmakuTransparencyRequest =
        PreferenceRequest(prefDefaultDanmakuTransparencyKey, 0)
    val prefDefaultDanmakuOpacityRequest = PreferenceRequest(prefDefaultDanmakuOpacityKey, 1f)
    val prefDefaultDanmakuEnabledRequest = PreferenceRequest(prefDefaultDanmakuEnabledKey, true)
    val prefDefaultDanmakuTypesRequest =
        PreferenceRequest(prefDefaultDanmakuTypesKey, "0,1,2,3")
    val prefDefaultDanmakuAreaRequest = PreferenceRequest(prefDefaultDanmakuAreaKey, 1f)
    val prefDefaultDanmakuAreaRawRequest = PreferenceRequest(prefDefaultDanmakuAreaKey, -1f)
    val prefDefaultDanmakuLaneDensityRequest =
        PreferenceRequest(prefDefaultDanmakuLaneDensityKey, DanmakuLaneDensity.Standard.name)
    val prefDefaultDanmakuRollingDurationFactorRequest =
        PreferenceRequest(prefDefaultDanmakuRollingDurationFactorKey, 1f)
    val prefDefaultDanmakuFilterLevelRequest = PreferenceRequest(prefDefaultDanmakuFilterLevelKey, 0)
    val prefDefaultLiveDanmakuFilterLevelRequest =
        PreferenceRequest(prefDefaultLiveDanmakuFilterLevelKey, 0)
    val prefDefaultVideoCodecRequest =
        PreferenceRequest(prefDefaultVideoCodecKey, VideoCodec.AVC.ordinal)
    val prefEnabledFirebaseCollectionRequest =
        PreferenceRequest(prefEnabledFirebaseCollectionKey, true)
    val prefIncognitoModeRequest = PreferenceRequest(prefIncognitoModeKey, false)
    val prefDefaultSubtitleFontSizeRequest = PreferenceRequest(prefDefaultSubtitleFontSizeKey, 24)
    val prefDefaultSubtitleBackgroundOpacityRequest =
        PreferenceRequest(prefDefaultSubtitleBackgroundOpacityKey, 0.4f)
    val prefDefaultSubtitleBottomPaddingRequest =
        PreferenceRequest(prefDefaultSubtitleBottomPaddingKey, 12)
    val prefShowFpsRequest = PreferenceRequest(prefShowFpsKey, false)
    val prefBuvidRequest = PreferenceRequest(prefBuvidKey, "")
    val prefBuvid3Request = PreferenceRequest(prefBuvid3Key, "")
    val prefFpLocalRequest = PreferenceRequest(prefFpLocalKey, "")
    val prefFpRemoteRequest = PreferenceRequest(prefFpRemoteKey, "")
    val prefGuestIdRequest = PreferenceRequest(prefGuestIdKey, "")
    val prefDisplayIdRequest = PreferenceRequest(prefDisplayIdKey, "")
    val prefDeviceIdRequest = PreferenceRequest(prefDeviceIdKey, "")
    val prefFirstLaunchTimeRequest = PreferenceRequest(prefFirstLaunchTimeKey, 0L)
    val prefDisableRcmdRequest = PreferenceRequest(prefDisableRcmdKey, false)
    val prefTeenagersModeRequest = PreferenceRequest(prefTeenagersModeKey, false)
    val prefTeenagersAgeRequest = PreferenceRequest(prefTeenagersAgeKey, 16)
    val prefPureModeRequest = PreferenceRequest(prefPureModeKey, false)
    val prefPureModeGuardUidRequest = PreferenceRequest(prefPureModeGuardUidKey, 0L)
    val prefPureModeGuardLockRequest = PreferenceRequest(prefPureModeGuardLockKey, "")
    val prefFollowedMidsCacheRequest = PreferenceRequest(prefFollowedMidsCacheKey, "")
    val prefFollowedMidsCacheUidRequest = PreferenceRequest(prefFollowedMidsCacheUidKey, 0L)
    val prefWebExtraCookiesRequest = PreferenceRequest(prefWebExtraCookiesKey, "")
    val prefPlayerTypeRequest = PreferenceRequest(prefPlayerTypeKey, PlayerType.Media3.ordinal)
    val prefVideoRenderModeRequest =
        PreferenceRequest(prefVideoRenderModeKey, VideoRenderMode.SurfaceView.ordinal)
    val prefDensityRequest =
        PreferenceRequest(
            prefDensityKey,
            runCatching { BVApp.context.resources.displayMetrics.widthPixels / 960f }
                .getOrDefault(2f)
        )
    val prefLayoutModeRequest =
        PreferenceRequest(prefLayoutModeKey, LayoutMode.Auto.ordinal)

    @Suppress("KotlinConstantConditions")
    val prefAlphaRequest = PreferenceRequest(prefAlphaKey, BuildConfig.BUILD_TYPE == "alpha")
    val prefAccessTokenRequest = PreferenceRequest(prefAccessTokenKey, "")
    val prefRefreshTokenRequest = PreferenceRequest(prefRefreshTokenKey, "")
    val prefApiTypeRequest = PreferenceRequest(prefApiTypeKey, 0)
    val prefEnabelProxyRequest = PreferenceRequest(prefEnableProxyKey, false)
    val prefIpv4OnlyRequest = PreferenceRequest(prefIpv4OnlyKey, false)
    val prefProxyHttpServerRequest = PreferenceRequest(prefProxyHttpServerKey, "")
    val prefProxyGRPCServerRequest = PreferenceRequest(prefProxyGRPCServerKey, "")
    val prefLastVersionCodeRequest = PreferenceRequest(prefLastVersionCodeKey, 0)
    val prefShowedRemoteControllerPanelDemoRequest =
        PreferenceRequest(prefShowedRemoteControllerPanelDemoKey, false)
    val prefPreferOfficialCdnRequest = PreferenceRequest(prefPreferOfficialCdn, false)
    val prefAutoSelectCdnRequest = PreferenceRequest(prefAutoSelectCdnKey, false)
    val prefEnableCdnFailoverRequest = PreferenceRequest(prefEnableCdnFailoverKey, true)
    val prefDefaultDanmakuMaskRequest = PreferenceRequest(prefDefaultDanmakuMask, false)
    val prefEnableFfmpegEndererRequest = PreferenceRequest(prefEnableFfmpegAudioRenderer, false)
    val prefPlayerAudioBalanceLevelRequest =
        PreferenceRequest(prefPlayerAudioBalanceLevelKey, AudioBalanceLevel.Off.ordinal)
    val prefPlayerBufferProfileRequest =
        PreferenceRequest(prefPlayerBufferProfileKey, PlaybackBufferProfile.Balanced.ordinal)
    val prefPlayerSkipSilenceRequest = PreferenceRequest(prefPlayerSkipSilenceKey, false)
    // 没设置过时按设备解码器自动判定：命中已知问题解码器 / 厂商缺陷机型默认开启，其余关闭
    val prefSurfaceRecreateCompatRequest =
        PreferenceRequest(prefSurfaceRecreateCompatKey, deviceDefaultsToSurfaceRecreateCompat)
    val prefPlayerVolumeRequest = PreferenceRequest(prefPlayerVolumeKey, 1f)
    val prefShortsDanmakuEnabledRequest = PreferenceRequest(prefShortsDanmakuEnabledKey, -1)
    val prefShortsDanmakuAreaRequest = PreferenceRequest(prefShortsDanmakuAreaKey, -1)
    val prefShortsAfterEndRequest = PreferenceRequest(prefShortsAfterEndKey, 0)
    val prefShortsTvHintShownRequest = PreferenceRequest(prefShortsTvHintShownKey, false)
    val prefShortsSwipeHintShownRequest = PreferenceRequest(prefShortsSwipeHintShownKey, false)
    val prefSkipPgcIntroOutroRequest = PreferenceRequest(prefSkipPgcIntroOutroKey, false)
    val prefShowPlayerLogsRequest = PreferenceRequest(prefShowPlayerLogsKey, true)
    val prefShowDebugInfoRequest = PreferenceRequest(prefShowDebugInfoKey, false)
    val prefShowWatchingCountRequest = PreferenceRequest(prefShowWatchingCountKey, true)
    val prefPlayerProgressBarRequest = PreferenceRequest(prefPlayerProgressBarKey, false)
    val prefAutoPictureInPictureRequest = PreferenceRequest(prefAutoPictureInPictureKey, true)
    val prefBackgroundAudioRequest = PreferenceRequest(prefBackgroundAudioKey, false)
    val prefDetailAutoFullscreenRequest = PreferenceRequest(prefDetailAutoFullscreenKey, false)
    val prefSkipSponsorSegmentsRequest = PreferenceRequest(prefSkipSponsorSegmentsKey, false)
    val prefSponsorBlockUserIdRequest = PreferenceRequest(prefSponsorBlockUserIdKey, "")
    val prefPlayerLongPressActionRequest =
        PreferenceRequest(prefPlayerLongPressActionKey, PlayerLongPressAction.SpeedUp.ordinal)
    val prefPlayerLongPressSpeedRequest = PreferenceRequest(prefPlayerLongPressSpeedKey, 2f)
    val prefBlacklistUserRequest = PreferenceRequest(prefBlacklistUserKey, false)
    val prefThemeTypeRequest = PreferenceRequest(prefThemeTypeKey, ThemeType.Auto.ordinal)
    val prefPlayModeRequest = PreferenceRequest(prefPlayModeKey, PlayMode.Sequential.ordinal)
    val prefCacheThresholdRequest = PreferenceRequest(prefCacheThresholdKey, 0)
    val prefCacheAutoCleanRequest = PreferenceRequest(prefCacheAutoCleanKey, true)
    val prefTvChannelsStateRequest = PreferenceRequest(prefTvChannelsStateKey, "")

    val prefThemeSourceKey = intPreferencesKey("bv_theme_source")
    val prefSeedColorKey = intPreferencesKey("bv_seed_color")
    val prefContentSeedKey = intPreferencesKey("bv_content_seed")          // 0 表示没有
    val prefPaletteStyleKey = intPreferencesKey("bv_palette_style")
    val prefContrastKey = floatPreferencesKey("bv_contrast")
    val prefDarkModeKey = intPreferencesKey("bv_dark_mode")
    val prefCoverThemeKey = booleanPreferencesKey("bv_cover_theme")
    val prefReduceMotionKey = booleanPreferencesKey("bv_reduce_motion")
    val prefHapticFeedbackKey = booleanPreferencesKey("bv_haptic_feedback")

    val prefThemeSourceRequest = PreferenceRequest(prefThemeSourceKey, ThemeSource.Content.ordinal)
    val prefSeedColorRequest = PreferenceRequest(prefSeedColorKey, 0xFF23ADE5.toInt())
    val prefContentSeedRequest = PreferenceRequest(prefContentSeedKey, 0)
    val prefPaletteStyleRequest = PreferenceRequest(prefPaletteStyleKey, PaletteStyle.Vibrant.ordinal)
    val prefContrastRequest = PreferenceRequest(prefContrastKey, 0f)
    val prefDarkModeRequest = PreferenceRequest(prefDarkModeKey, DarkMode.System.ordinal)
    val prefCoverThemeRequest = PreferenceRequest(prefCoverThemeKey, true)
    val prefReduceMotionRequest = PreferenceRequest(prefReduceMotionKey, false)
    val prefHapticFeedbackRequest = PreferenceRequest(prefHapticFeedbackKey, true)
}