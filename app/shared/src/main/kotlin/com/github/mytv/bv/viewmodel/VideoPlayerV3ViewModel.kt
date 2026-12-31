package com.github.mytv.bv.viewmodel

import android.media.AudioManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.aaa1115910.biliapi.entity.ApiType
import dev.aaa1115910.biliapi.entity.PlayData
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuMaskSegment
import dev.aaa1115910.biliapi.entity.video.HeartbeatVideoType
import dev.aaa1115910.biliapi.entity.video.InteractiveNode
import dev.aaa1115910.biliapi.entity.video.Subtitle
import dev.aaa1115910.biliapi.entity.video.SubtitleAiStatus
import dev.aaa1115910.biliapi.entity.video.SubtitleAiType
import dev.aaa1115910.biliapi.entity.video.SubtitleType
import dev.aaa1115910.biliapi.entity.video.VideoShot
import dev.aaa1115910.biliapi.http.BiliHttpApi
import dev.aaa1115910.biliapi.http.entity.RiskControlException
import dev.aaa1115910.biliapi.http.entity.video.ClipInfo
import dev.aaa1115910.biliapi.repositories.AuthRepository
import dev.aaa1115910.biliapi.repositories.DanmakuActionRepository
import dev.aaa1115910.biliapi.repositories.PlayLanguageRepository
import dev.aaa1115910.biliapi.repositories.PlayerOnlineRepository
import dev.aaa1115910.biliapi.repositories.VideoPlayRepository
import dev.aaa1115910.biliapi.util.toBv
import dev.aaa1115910.bilisubtitle.SubtitleFile
import dev.aaa1115910.bilisubtitle.SubtitleParser
import dev.aaa1115910.bilisubtitle.entity.SubtitleItem
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.R
import com.github.mytv.bv.entity.proxy.ProxyArea
import com.github.mytv.bv.network.PbpApi
import com.github.mytv.bv.network.SponsorBlockApi
import com.github.mytv.bv.network.SponsorBlockConfig
import com.github.mytv.bv.player.AbstractVideoPlayer
import com.github.mytv.bv.player.danmaku.DanmakuView
import com.github.mytv.bv.player.danmaku.model.Danmaku
import com.github.mytv.bv.player.entity.Audio
import com.github.mytv.bv.player.entity.AudioLanguage
import com.github.mytv.bv.player.entity.DanmakuType
import com.github.mytv.bv.player.entity.PlayMode
import com.github.mytv.bv.player.entity.RequestState
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.player.entity.SponsorSegment
import com.github.mytv.bv.player.entity.SponsorSegmentCategory
import com.github.mytv.bv.player.entity.VideoAspectRatio
import com.github.mytv.bv.player.entity.VideoCodec
import com.github.mytv.bv.player.entity.VideoListItemData
import com.github.mytv.bv.player.entity.VideoListInteractiveNode
import com.github.mytv.bv.player.entity.toAudioLoudness
import com.github.mytv.bv.player.highenergy.HighEnergyCurveLoader
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.repository.loadEngineDanmakus
import com.github.mytv.bv.repository.PlayUrlResolver
import com.github.mytv.bv.repository.PlaybackCdnController
import com.github.mytv.bv.repository.VideoInfoRepository
import com.github.mytv.bv.util.CdnSpeedTester
import com.github.mytv.bv.util.GeetestSession
import com.github.mytv.bv.util.GeetestSubmitResult
import com.github.mytv.bv.util.HistoryPrefs
import com.github.mytv.bv.util.PlayerPanelPrefs
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.SubtitlePolicy
import com.github.mytv.bv.util.VVoucherAlreadyAttemptedException
import com.github.mytv.bv.util.WidgetSignals
import com.github.mytv.bv.util.fException
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.fWarn
import com.github.mytv.bv.util.readableMessage
import com.github.mytv.bv.util.swapListWithMainContext
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel
import java.net.URI

/**
 * [runCatching] 会把协程取消也当成失败，进了 `onFailure` 就会留下"xxx 失败"的假日志/假错误状态。
 * 这里让 [CancellationException] 照常向上抛，只把真正的失败包成 [Result]。
 */
private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

private const val SUBTITLE_OFF = -1L

/** 本地字幕的 id 从这里往下排，不和接口给的重复 */
private const val LOCAL_SUBTITLE_ID = -100L

private val Subtitle.isAi: Boolean get() = type == SubtitleType.AI || lang.startsWith("ai-")

/** 去掉 AI 字幕的前缀，这样人工和 AI 的同一种语言能对上 */
private val Subtitle.language: String get() = lang.removePrefix("ai-")

/** 先找完全一样的语言，再放宽到同一个语种（zh-Hans 和 zh-CN） */
private fun List<Subtitle>.findLanguage(language: String): Subtitle? {
    if (language.isEmpty()) return null
    val base = language.substringBefore('-')
    return find { it.language == language } ?: find { it.language.substringBefore('-') == base }
}

/** 播放地址响应自带的片长，和它属于哪一次选集绑定。 */
private data class HighEnergyDurationHint(
    val aid: Long,
    val cid: Long,
    val durationMs: Long,
)

@KoinViewModel
class VideoPlayerV3ViewModel(
    private val videoInfoRepository: VideoInfoRepository,
    private val videoPlayRepository: VideoPlayRepository,
    private val authRepository: AuthRepository,
    private val playbackCdnController: PlaybackCdnController,
    private val playerOnlineRepository: PlayerOnlineRepository,
    private val pureModeRepository: PureModeRepository,
    private val danmakuActionRepository: DanmakuActionRepository,
    private val playLanguageRepository: PlayLanguageRepository,
) : ViewModel() {
    private val logger = KotlinLogging.logger { }
    private val playUrlResolver = PlayUrlResolver(videoPlayRepository)

    var videoPlayer: AbstractVideoPlayer? by mutableStateOf(null)

    /**
     * 自研弹幕引擎的渲染 View：由播放页组合创建并赋值（离开页面时 release），
     * ViewModel 只往里喂数据 / 清空，不负责其生命周期。
     */
    var danmakuView: DanmakuView? by mutableStateOf(null)
    var show by mutableStateOf(false)

    var loadState by mutableStateOf(RequestState.Ready)
    var errorMessage by mutableStateOf("")

    private var playData: PlayData? by mutableStateOf(null)

    /** 当前视频的弹幕，按时间排好序 */
    var danmakuList by mutableStateOf(emptyList<Danmaku>())
        private set

    /** UP 主关掉了弹幕 */
    var danmakuClosed by mutableStateOf(false)
        private set
    val danmakuMasks = mutableStateListOf<DanmakuMaskSegment>()
    var videoShot: VideoShot? by mutableStateOf(null)

    /** 当前剧集的片头/片尾配置；换集时先清空，拿到新播放数据后再更新 */
    var clipInfoList: List<ClipInfo>? by mutableStateOf(null)

    /** 空降助手标注的推广片段；换集时先清空，异步拉到后更新 */
    var sponsorSegments by mutableStateOf(emptyList<SponsorSegment>())

    /**
     * 高能进度条曲线（0..1，峰值 1）；空列表表示没有可信数据，不画。
     * 换集时先清空，异步拉到后更新。
     */
    var highEnergyCurve by mutableStateOf(emptyList<Float>())

    var availableQuality = mutableStateListOf<Resolution>()
    var availableVideoCodec = mutableStateListOf<VideoCodec>()
    var availableSubtitle = mutableStateListOf<Subtitle>()
    var availableAudio = mutableStateListOf<Audio>()
    val availableVideoList get() = videoInfoRepository.videoList

    var currentVideoHeight by mutableIntStateOf(0)
    var currentVideoWidth by mutableIntStateOf(0)

    var currentQuality by mutableStateOf(Prefs.defaultQuality)
    var currentVideoCodec by mutableStateOf(Prefs.defaultVideoCodec)
    var currentPlaySpeed by mutableFloatStateOf(Prefs.defaultPlaySpeed)
    var currentVideoAspectRatio by mutableStateOf(VideoAspectRatio.Default)
    var currentAudio by mutableStateOf(Prefs.defaultAudio)

    /** 能选的配音，第一项是原声；没有配音时为空 */
    var availableAudioLanguages by mutableStateOf(emptyList<AudioLanguage>())
        private set

    /** 空字符串是原声 */
    var currentAudioLanguage by mutableStateOf("")
        private set
    var currentDanmakuScale by mutableFloatStateOf(Prefs.defaultDanmakuScale)
    var currentDanmakuOpacity by mutableFloatStateOf(Prefs.defaultDanmakuOpacity)
    var currentDanmakuEnabled by mutableStateOf(Prefs.defaultDanmakuEnabled)
    val currentDanmakuTypes = mutableStateListOf<DanmakuType>().apply {
        addAll(Prefs.defaultDanmakuTypes)
    }
    var currentDanmakuArea by mutableFloatStateOf(Prefs.defaultDanmakuArea)
    var currentDanmakuMask by mutableStateOf(Prefs.defaultDanmakuMask)
    var currentDanmakuLaneDensity by mutableStateOf(Prefs.defaultDanmakuLaneDensity)
    var currentDanmakuRollingDurationFactor by mutableFloatStateOf(Prefs.defaultDanmakuRollingDurationFactor)
    var currentDanmakuFilterLevel by mutableIntStateOf(Prefs.defaultDanmakuFilterLevel)
    var currentSubtitleId by mutableLongStateOf(-1L)
    var currentSubtitleData by mutableStateOf(emptyList<SubtitleItem>())
        private set

    /** 第二字幕，-1 表示不显示 */
    var currentSecondarySubtitleId by mutableLongStateOf(-1L)
        private set
    var currentSecondarySubtitleData by mutableStateOf(emptyList<SubtitleItem>())
        private set

    /** 字幕时间偏移（毫秒），正数表示晚出现；只管当前视频 */
    var subtitleOffsetMs by mutableLongStateOf(0L)

    /** 字幕加载失败的原因，不影响播放 */
    var subtitleError by mutableStateOf<String?>(null)
        private set
    var currentSubtitleFontSize by mutableStateOf(Prefs.defaultSubtitleFontSize)
    var currentSubtitleBackgroundOpacity by mutableFloatStateOf(Prefs.defaultSubtitleBackgroundOpacity)
    var currentSubtitleBottomPadding by mutableStateOf(Prefs.defaultSubtitleBottomPadding)

    var currentPlayMode by mutableStateOf(Prefs.defaultPlayMode)

    var title by mutableStateOf("")
    var partTitle by mutableStateOf("")
    var lastPlayed by mutableIntStateOf(0)
    var fromSeason by mutableStateOf(false)
    var subType by mutableIntStateOf(0)
    var epid by mutableIntStateOf(0)
    var seasonId by mutableIntStateOf(0)
    var isVerticalVideo by mutableStateOf(false)
    var proxyArea by mutableStateOf(ProxyArea.MainLand)

    var needPay by mutableStateOf(false)

    /** 当前播放的是试看片段（needPay 且仍有可播放流） */
    var isPreviewPlayback by mutableStateOf(false)

    /** 触发 Geetest 验证时的播放请求快照，验证通过后按快照重试原请求 */
    private data class GeetestRetryRequest(
        val avid: Long,
        val cid: Long,
        val epid: Int,
        val proxyArea: ProxyArea,
    )

    // 风控 Geetest 验证状态
    var showGeetestDialog by mutableStateOf(false)
    var geetestGt by mutableStateOf("")
    var geetestChallenge by mutableStateOf("")
    private var pendingRetryRequest: GeetestRetryRequest? = null
    // v_voucher 是一次性凭证，会话内部保证同一个 voucher 只注册一次，避免重复弹窗死循环
    private val geetestSession = GeetestSession(authRepository)

    /** 试看提示在起播后短暂显示 */
    var showPreviewTip by mutableStateOf(false)

    private var previewTipJob: Job? = null

    /**
     * 高能进度条加载器：选集时立刻接管所有权并发出官方请求，
     * 晚到的旧结果既不会取消也不会覆盖新的选集。
     */
    private val highEnergyLoader: HighEnergyCurveLoader by lazy {
        HighEnergyCurveLoader(
            scope = viewModelScope,
            fetchOfficial = { aid, cid ->
                runCatchingCancellable { PbpApi.getCurve(aid = aid, cid = cid, bvid = aid.toBv()) }
                    .getOrNull()
            },
            readDurationMs = { aid, cid -> awaitPlaybackDurationMs(aid, cid) },
            publish = { selection, curve ->
                highEnergyCurve = curve
                logger.fInfo { "High energy curve ready: av=${selection.aid} size=${curve.size}" }
                viewModelScope.launch { addLogs("已加载高能进度条") }
            },
        )
    }

    /** 播放地址响应里解析出的真实片长（毫秒），按本次选集身份记录；0 表示接口没给 */
    @Volatile
    private var highEnergyDurationHint: HighEnergyDurationHint? = null

    /** 播放器当前挂载的媒体源属于哪一次选集；读播放器时长前先比对，避免拿到上一集的时长 */
    private var playerSourceAid by mutableLongStateOf(0L)
    private var playerSourceCid by mutableLongStateOf(0L)

    val currentPlayerSponsorSegments: List<SponsorSegment>
        get() = if (currentAid == playerSourceAid && currentCid == playerSourceCid) sponsorSegments else emptyList()

    var logs by mutableStateOf("")
    var lastChangedLog by mutableLongStateOf(System.currentTimeMillis())
    var showBuffering by mutableStateOf(false)

    var playerIconIdle by mutableStateOf("")
    var playerIconMoving by mutableStateOf("")

    var currentAid by mutableLongStateOf(0L)
        private set
    var currentCid by mutableLongStateOf(0L)
    private var currentEpid = 0

    /** 当前在播的 aid；分享链接、下载与详情页跟随正在播的视频用（播放中切集会跟着变） */
    val playingAid: Long get() = currentAid

    /** 当前在播的 epid；非 PGC 为 0 */
    val playingEpid: Int get() = currentEpid

    // ---------------------------------------------------------------- 在线观看人数

    /** 播放器左下角「N人正在看」；空字符串表示不显示 */
    var onlineWatchingText by mutableStateOf("")
        private set

    private var onlineWatchingJob: Job? = null

    /** 换集 / 起播时按 aid+cid 重新轮询；服务端给了 sec_next 就按它来，否则 60 秒一次。 */
    private fun restartOnlineWatching(avid: Long, cid: Long) {
        onlineWatchingJob?.cancel()
        onlineWatchingText = ""
        if (!Prefs.showWatchingCount) return
        if (avid <= 0L || cid <= 0L) return
        onlineWatchingJob = viewModelScope.launch {
            while (isActive) {
                val info = runCatchingCancellable {
                    playerOnlineRepository.getPlayerOnline(aid = avid, cid = cid)
                }.getOrNull()
                // 期间已经换到别的选集：这次结果作废，轮询也结束
                if (currentAid != avid || currentCid != cid) return@launch
                if (info != null) {
                    onlineWatchingText = if (info.bottomShow) info.text else ""
                }
                val interval = info?.secNext?.takeIf { it in 10..600 }?.times(1000L) ?: 60_000L
                delay(interval)
            }
        }
    }

    // ---------------------------------------------------------------- 互动视频（stein gate）

    /** 当前播放的是互动视频（节点图上下文已加载且 aid 匹配，避免残留上下文污染普通视频） */
    val isInteractivePlayback
        get() = videoInfoRepository.interactivePlaybackContext?.let { it.aid == currentAid } == true

    /** 当前节点的选项：待选分支，或已走过的节点路径（叶子节点时，可回退） */
    val interactiveOptions get() = availableVideoList.filterIsInstance<VideoListInteractiveNode>()

    var showInteractiveOptionDialog by mutableStateOf(false)

    /** 当前选项是否来自 question choices（false 表示是节点路径，不能作为「待选项」弹出） */
    var interactiveOptionsFromQuestions by mutableStateOf(false)
    private var pendingInteractiveOptionDialogRequest by mutableStateOf(false)

    var currentInteractiveNodeId by mutableLongStateOf(0L)
    var currentInteractiveEdgeId by mutableLongStateOf(0L)

    /** 互动分支切换 / 回退时，新媒体准备完成后要跳到的位置（毫秒）；普通播放为 null */
    private var pendingInitialSeekPositionMs: Long? = null

    /** 换集前清空上一集的弹幕数据（引擎保留，View 生命周期由播放页管理）。 */
    private suspend fun clearDanmakuView() = withContext(Dispatchers.Main) {
        danmakuList = emptyList()
        danmakuView?.clearDanmakus()
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { danmakuView?.release() }
        danmakuView = null
        if (subtitleClient.isInitialized()) subtitleClient.value.close()
    }

    fun loadPlayUrl(
        avid: Long,
        cid: Long,
        epid: Int? = null,
        seasonId: Int? = null,
        continuePlayNext: Boolean = false,
        initialSeekPositionMs: Long? = null,
    ) {
        videoPlayer?.resetSourceRefreshState()
        showInteractiveOptionDialog = false
        pendingInitialSeekPositionMs = initialSeekPositionMs
        if (continuePlayNext) {
            lastPlayed = 0
        }
        currentAid = avid
        currentCid = cid
        currentEpid = epid ?: 0
        restartOnlineWatching(avid, cid)
        syncCurrentInteractivePointersFromList()
        if (!isInteractivePlayback && availableVideoList.none { it is VideoListInteractiveNode }) {
            currentInteractiveNodeId = 0L
            currentInteractiveEdgeId = 0L
        }
        // 换集后先清空上一集的片头片尾与推广片段，避免新数据返回前用旧配置误跳
        clipInfoList = null
        sponsorSegments = emptyList()
        availableAudioLanguages = emptyList()
        currentAudioLanguage = ""
        danmakuClosed = false
        // 高能进度条按本次选集身份接管：这里就取消上一集并开始拉官方数据，
        // 不等弹幕下载完——否则慢弹幕的旧协程会反过来取消新选集。
        highEnergyCurve = emptyList()
        val highEnergySelection = if (currentEpid == 0 && !isInteractivePlayback &&
            avid > 0L && cid > 0L
        ) {
            highEnergyLoader.start(avid, cid)
        } else {
            highEnergyLoader.cancel()
            null
        }
        epid?.let { this.epid = it }
        seasonId?.let { this.seasonId = it }
        viewModelScope.launch(Dispatchers.Default) {
            // 纯净模式兜底：深链、小组件、电视桌面频道都能直达这里。是不是 PGC、作者是否已关注
            // 都按详情判定（不看路由参数：epid / seasonId 传 0 和传 null 的调用都有）；
            // 判定本身失败（比如详情请求失败）同样不起播。
            if (pureModeRepository.enabled) {
                val reason: String? = runCatchingCancellable<String?> {
                    pureModeRepository.requireVideoAllowed(avid)
                    null
                }.getOrElse { it.localizedMessage ?: it.javaClass.simpleName }
                if (reason != null) {
                    addLogs("纯净模式已拦截：$reason")
                    logger.fInfo { "Pure mode blocked playback: av$avid" }
                    withContext(Dispatchers.Main) {
                        errorMessage = reason
                        loadState = RequestState.Failed
                    }
                    return@launch
                }
            }
            addLogs("加载视频中")
            clearDanmakuView()
            addLogs("初始化弹幕引擎")
            if (epid != null || seasonId != null) {
                addLogs("av$avid，cid:$cid, epid:$epid, seasonId:$seasonId")
            } else {
                addLogs("av$avid，cid:$cid")
            }

            updateSubtitle(continuePlayNext)
            loadPlayUrl(avid, cid, epid ?: 0, preferApi = Prefs.apiType, proxyArea = proxyArea)
            if (isInteractivePlayback && (!interactiveOptionsFromQuestions || interactiveOptions.isEmpty())) {
                refreshInteractiveBranches(currentInteractiveEdgeId.takeIf { it > 0L })
            }
            loadAudioLanguages(avid, cid)
            loadDanmakuClosed(avid, cid)
            addLogs("加载弹幕中")
            val loadedDanmaku = loadDanmaku(cid)
            // 只把「本次选集」加载到的弹幕交给对应加载器；旧选集晚到的这条调用会被忽略
            highEnergySelection?.let { selection ->
                highEnergyLoader.provideDanmaku(selection, loadedDanmaku?.map { it.positionMs })
            }
            updateDanmakuMask()

            updateVideoShot()
        }
    }

    /** 候选 CDN 全部卡死时重新获取播放地址，并续播到卡死位置。 */
    fun refreshCurrentPlayUrl(positionMs: Long) {
        val aid = currentAid
        val cid = currentCid
        val epid = currentEpid
        if (aid <= 0L || cid <= 0L) {
            videoPlayer?.onSourceRefreshFailed()
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            addLogs("缓冲卡死，重新获取播放地址")
            val success = loadPlayUrl(
                avid = aid,
                cid = cid,
                epid = epid,
                preferApi = Prefs.apiType,
                preferCodec = currentVideoCodec,
                proxyArea = proxyArea,
                resumePositionMs = positionMs,
                reportFailure = false,
            )
            if (!success && currentAid == aid && currentCid == cid) {
                withContext(Dispatchers.Main) { videoPlayer?.onSourceRefreshFailed() }
            }
        }
    }

    private suspend fun loadPlayUrl(
        avid: Long,
        cid: Long,
        epid: Int = 0,
        preferApi: ApiType = Prefs.apiType,
        preferCodec: VideoCodec = Prefs.defaultVideoCodec,
        proxyArea: ProxyArea = ProxyArea.MainLand,
        resumePositionMs: Long? = null,
        reportFailure: Boolean = true,
    ): Boolean {
        logger.fInfo { "Load play url: [av=$avid, cid=$cid, preferApi=$preferApi, proxyArea=$proxyArea]" }
        withContext(Dispatchers.Main) { loadState = RequestState.Ready }
        logger.fInfo { "Set request state: ready" }
        logger.fInfo { "fromSeason: $fromSeason" }
        var success = false
        var staleSession = false
        runCatching {
            // 卡死后重取地址时，正在听的配音不能变回原声
            val language = if (resumePositionMs != null) currentAudioLanguage else ""
            val playData = if (language.isNotEmpty()) {
                playLanguageRepository.load(avid, cid, language, app = Prefs.apiType == ApiType.App).playData
            } else {
                playUrlResolver.fetchPlayData(
                    aid = avid,
                    cid = cid,
                    epid = epid,
                    isPgc = fromSeason,
                    preferApiType = Prefs.apiType,
                    preferCodec = preferCodec,
                    proxyArea = proxyArea
                )
            }

            // 刷新地址期间用户可能已经切集：旧请求不能覆盖新会话。
            if (resumePositionMs != null && (currentAid != avid || currentCid != cid)) {
                staleSession = true
                logger.warn { "Skip stale play url refresh: expected av=$avid cid=$cid, current av=$currentAid cid=$currentCid" }
                return@runCatching
            }

            // 付费/充电视频未购买时接口会下发试看片段：有可播放流就继续播并给出提示
            val previewPlayback = playData.needPay && playData.dashVideos.isNotEmpty()
            withContext(Dispatchers.Main) {
                needPay = playData.needPay
                isPreviewPlayback = previewPlayback
            }
            if (playData.needPay && !previewPlayback) return@runCatching

            withContext(Dispatchers.Main) {
                this@VideoPlayerV3ViewModel.playData = playData
                this@VideoPlayerV3ViewModel.clipInfoList = playData.clipInfoList
                // 这次响应属于哪一集 + 它声明的片长，供高能进度条校验时间轴
                highEnergyDurationHint = HighEnergyDurationHint(avid, cid, playData.durationMs)
            }
            loadSponsorSegments(avid, cid)
            logger.fInfo { "Load play data response success" }
            //logger.info { "Play data: $playData" }

            // 刷新地址时保留用户当前选择的编码，不退回默认编码
            applyPlayData(
                playData = playData,
                preferredCodec = if (resumePositionMs != null) currentVideoCodec else preferCodec,
            )

            resumePositionMs?.let { target ->
                withContext(Dispatchers.Main) { pendingInitialSeekPositionMs = target }
            }
            playQuality(
                qn = currentQuality.code,
                codec = currentVideoCodec,
                sourceAid = avid,
                sourceCid = cid,
            )
            success = true

            if (previewPlayback) startShowPreviewTipCountdown()

        }.onFailure {
            val voucher = (it as? RiskControlException)?.vVoucher
            if (voucher != null) {
                logger.fWarn { "Risk control v_voucher detected" }
                addLogs("触发风控，正在申请验证…")
                handleVVoucher(
                    vVoucher = voucher,
                    retryRequest = GeetestRetryRequest(
                        avid = avid,
                        cid = cid,
                        epid = epid,
                        proxyArea = proxyArea,
                    )
                )
                return@onFailure
            }
            addLogs("加载视频地址失败：${it.localizedMessage}")
            if (reportFailure) {
                errorMessage = it.readableMessage()
                loadState = RequestState.Failed
            }
            logger.fException(it) { "Load video failed" }
        }.onSuccess {
            if (!staleSession) {
                addLogs("加载视频地址成功")
                loadState = RequestState.Success
                logger.fInfo { "Load play url success" }
            }
        }
        return success
    }

    /** 更新能选的清晰度、音质和编码，并定下这次用哪一档。 */
    private suspend fun applyPlayData(playData: PlayData, preferredCodec: VideoCodec) {
        //读取清晰度
        val resolutionList = playUrlResolver.getAvailableQualities(playData)
        availableQuality.swapListWithMainContext(resolutionList)

        //读取音频
        val audioList = playUrlResolver.getAvailableAudios(playData)
        availableAudio.swapListWithMainContext(audioList)

        //先确认最终所选清晰度和音质
        val selectedQuality = playUrlResolver.selectQuality(
            available = resolutionList,
            preferred = Prefs.defaultQuality,
            current = currentQuality
        )
        val selectedAudio = playUrlResolver.selectAudio(
            available = audioList,
            preferred = Prefs.defaultAudio,
            current = currentAudio
        )
        withContext(Dispatchers.Main) {
            currentQuality = selectedQuality
            currentAudio = selectedAudio
        }

        //再确认最终所选视频编码
        updateAvailableCodec(preferred = preferredCodec)
    }

    // ---------------------------------------------------------------- 配音

    /** 问一下这个视频有没有配音；没有或没问到时不显示入口。 */
    private fun loadAudioLanguages(aid: Long, cid: Long) {
        // 剧集的配音是单独的分集，互动视频换节点就换 cid
        if (fromSeason || currentEpid != 0 || isInteractivePlayback || aid <= 0L || cid <= 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            val languages = runCatchingCancellable {
                playLanguageRepository.load(aid, cid, language = "", app = Prefs.apiType == ApiType.App).languages
            }.onFailure {
                logger.fWarn { "Load audio languages failed: $it" }
            }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                if (currentAid == aid && currentCid == cid && languages.isNotEmpty()) {
                    availableAudioLanguages = listOf(AudioLanguage("", BVApp.context.getString(R.string.player_original_sound))) +
                        languages.map { AudioLanguage(it.code, it.title, it.isAi) }
                }
            }
        }
    }

    /**
     * 切换配音：重新取一份播放地址。返回失败原因，null 表示换好了。
     * 失败时原来的声音还在，调用方接着播就行。
     */
    suspend fun selectAudioLanguage(language: AudioLanguage): Throwable? = withContext(Dispatchers.Default) {
        val aid = currentAid
        val cid = currentCid
        try {
            val data = if (language.code.isEmpty()) {
                playUrlResolver.fetchPlayData(aid = aid, cid = cid, proxyArea = proxyArea)
            } else {
                playLanguageRepository.load(aid, cid, language.code, app = Prefs.apiType == ApiType.App).playData
            }
            if (currentAid != aid || currentCid != cid) return@withContext null
            check(data.dashVideos.isNotEmpty()) { "这条配音没有可播放的地址" }
            withContext(Dispatchers.Main) { playData = data }
            applyPlayData(data, currentVideoCodec)
            videoPlayer?.resetSourceRefreshState()
            playQuality(qn = currentQuality.code, codec = currentVideoCodec, audio = currentAudio)
            withContext(Dispatchers.Main) { currentAudioLanguage = language.code }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.fWarn { "Select audio language ${language.code} failed: ${e.stackTraceToString()}" }
            e
        }
    }

    /** 普通视频（有 bvid）才查空降助手；失败或未开启时静默返回，不影响起播。 */
    private fun loadSponsorSegments(aid: Long, cid: Long) {
        // PGC 没有 bvid，空降助手只对普通 UGC 视频有效
        if (!SponsorBlockConfig.AVAILABLE || !Prefs.skipSponsorSegments ||
            currentEpid != 0 || aid <= 0L || cid <= 0L
        ) {
            sponsorSegments = emptyList()
            return
        }
        val bvid = aid.toBv()
        viewModelScope.launch(Dispatchers.IO) {
            val segments = SponsorBlockApi.getSegments(bvid, cid)
            withContext(Dispatchers.Main) {
                // 换集后旧请求可能晚到，只在仍然是同一集时写入
                if (currentAid == aid && currentCid == cid) {
                    sponsorSegments = segments
                }
            }
        }
    }

    /** 提交当前普通视频的一段空降标注；提交成功后按需刷新自动跳过数据。 */
    suspend fun submitSponsorSegment(
        start: Double,
        end: Double,
        category: SponsorSegmentCategory,
        videoDuration: Double,
    ): SponsorBlockApi.SubmissionResult = withContext(Dispatchers.IO) {
        val aid = currentAid
        val cid = currentCid
        if (!SponsorBlockConfig.SUBMISSION_AVAILABLE || currentEpid != 0 ||
            aid <= 0L || cid <= 0L || isPreviewPlayback || isInteractivePlayback
        ) {
            return@withContext SponsorBlockApi.SubmissionResult.Failure("当前视频不支持提交空降片段")
        }

        val result = SponsorBlockApi.submitSegment(
            bvid = aid.toBv(),
            cid = cid,
            start = start,
            end = end,
            category = category,
            userID = Prefs.sponsorBlockUserId,
            videoDuration = videoDuration,
        )
        if (result is SponsorBlockApi.SubmissionResult.Success && Prefs.skipSponsorSegments) {
            withContext(Dispatchers.Main) {
                if (currentAid == aid && currentCid == cid) loadSponsorSegments(aid, cid)
            }
        }
        result
    }

    // ---------------------------------------------------------------- 互动视频状态机

    /**
     * 刷新当前节点的互动分支（edgeinfo_v2）：普通节点取 question choices 作为待选项，
     * 叶子节点没有待选项，取 story_list（已走过的节点路径）用于回退到上一节点。
     * 拉到待选项后替换选集列表，同时处理挂起的选项弹窗请求。
     */
    fun refreshInteractiveBranches(edgeId: Long? = null) {
        val interactiveContext = videoInfoRepository.interactivePlaybackContext ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                BiliHttpApi.getInteractiveEdgeInfo(
                    bvid = interactiveContext.bvid,
                    graphVersion = interactiveContext.graphVersion,
                    edgeId = edgeId,
                    sessData = Prefs.sessData.ifBlank { null },
                ).getResponseData().let { response ->
                    val questionNodes = response.edges?.questions
                        ?.flatMap { question -> question.choices }
                        ?.mapIndexed { index, choice ->
                            InteractiveNode.fromChoice(choice, fallbackTitle = "")
                        }
                        .orEmpty()
                    Triple(
                        response.edgeId,
                        if (questionNodes.isNotEmpty()) {
                            questionNodes
                        } else {
                            response.storyList.map(InteractiveNode::fromStoryNode)
                        },
                        questionNodes.isNotEmpty(),
                    )
                }
            }.onSuccess { (responseEdgeId, nodes, fromQuestionChoices) ->
                if (nodes.isEmpty()) {
                    logger.fWarn { "Refresh interactive branches returned empty nodes, edgeId=$edgeId" }
                    withContext(Dispatchers.Main) {
                        pendingInteractiveOptionDialogRequest = false
                    }
                    return@onSuccess
                }

                val interactiveVideoList = nodes.mapIndexed { index, node ->
                    VideoListInteractiveNode(
                        aid = currentAid,
                        cid = node.cid,
                        title = title,
                        partTitle = node.title,
                        index = index,
                        nodeId = node.nodeId,
                        edgeId = node.edgeId,
                        startPos = node.startPos,
                        isCurrent = node.isCurrent,
                    )
                }

                withContext(Dispatchers.Main) {
                    interactiveOptionsFromQuestions = fromQuestionChoices
                    videoInfoRepository.replaceVideoList(interactiveVideoList)
                    currentInteractiveNodeId = nodes.firstOrNull { it.isCurrent }?.nodeId
                        ?: currentInteractiveNodeId
                    currentInteractiveEdgeId = responseEdgeId
                        ?: nodes.firstOrNull { it.isCurrent }?.edgeId
                        ?: edgeId
                        ?: currentInteractiveEdgeId

                    if (pendingInteractiveOptionDialogRequest && fromQuestionChoices) {
                        showInteractiveOptionDialog = true
                    } else if (pendingInteractiveOptionDialogRequest) {
                        showInteractiveOptionDialog = false
                    }
                    pendingInteractiveOptionDialogRequest = false
                }
            }.onFailure {
                pendingInteractiveOptionDialogRequest = false
                logger.fWarn { "Refresh interactive branches failed: ${it.stackTraceToString()}" }
            }
        }
    }

    /**
     * 播完当前节点后请求弹出选项弹窗：待选项已就绪时立即弹出，
     * 否则先刷新分支，拉到待选项后自动弹出；没有待选项（叶子节点）则不弹。
     */
    fun requestInteractiveOptionDialog(): Boolean {
        if (!isInteractivePlayback) return false

        pendingInteractiveOptionDialogRequest = true
        syncCurrentInteractivePointersFromList()
        val hasQuestionOptions = interactiveOptionsFromQuestions && interactiveOptions.isNotEmpty()
        if (hasQuestionOptions) {
            showInteractiveOptionDialog = true
            pendingInteractiveOptionDialogRequest = false
            return true
        }

        refreshInteractiveBranches(currentInteractiveEdgeId.takeIf { it > 0L })
        return false
    }

    fun dismissInteractiveOptionDialog() {
        showInteractiveOptionDialog = false
        pendingInteractiveOptionDialogRequest = false
    }

    fun selectInteractiveNode(nodeId: Long) {
        currentInteractiveNodeId = nodeId
    }

    /** 选择一个分支：切到对应 cid（播放地址 / 弹幕随之刷新），记录节点路径 */
    fun playInteractiveOption(option: VideoListInteractiveNode) {
        showInteractiveOptionDialog = false
        pendingInteractiveOptionDialogRequest = false
        interactiveOptionsFromQuestions = false
        title = option.title
        partTitle = option.partTitle
        currentInteractiveEdgeId = option.edgeId ?: currentInteractiveEdgeId
        selectInteractiveNode(option.nodeId)
        loadPlayUrl(
            avid = option.aid,
            cid = option.cid,
            epid = option.epid,
            seasonId = option.seasonId,
            continuePlayNext = true,
            initialSeekPositionMs = option.startPos?.times(1000L),
        )
    }

    /** 从选集列表同步当前节点的 id / edgeId（选集项可能被 UI 直接播放） */
    private fun syncCurrentInteractivePointersFromList() {
        val currentInteractiveOption = interactiveOptions.firstOrNull {
            it.isCurrent || it.cid == currentCid || it.nodeId == currentInteractiveNodeId
        } ?: return
        currentInteractiveNodeId = currentInteractiveOption.nodeId
        currentInteractiveEdgeId = currentInteractiveOption.edgeId ?: currentInteractiveEdgeId
    }

    private fun startShowPreviewTipCountdown() {
        previewTipJob?.cancel()
        previewTipJob = viewModelScope.launch {
            showPreviewTip = true
            delay(5000)
            showPreviewTip = false
        }
    }

    private suspend fun handleVVoucher(
        vVoucher: String,
        retryRequest: GeetestRetryRequest,
    ) {
        runCatchingCancellable {
            val challenge = geetestSession.start(vVoucher)
            pendingRetryRequest = retryRequest
            geetestGt = challenge.gt
            geetestChallenge = challenge.challenge
            showGeetestDialog = true
            addLogs("请完成人机验证")
        }.onFailure {
            if (it is VVoucherAlreadyAttemptedException) {
                logger.fWarn { "Skip duplicated Geetest verification: ${it.message}" }
                addLogs("风控验证已申请过，跳过重复弹窗")
                errorMessage = "风控验证已申请，请稍后重试"
                loadState = RequestState.Failed
                return@onFailure
            }
            addLogs("风控验证申请失败：${it.localizedMessage}")
            errorMessage = "风控验证申请失败：${it.readableMessage()}"
            loadState = RequestState.Failed
            logger.fException(it) { "gaiaVgateRegister failed" }
        }
    }

    fun onGeetestResult(challenge: String, validate: String, seccode: String) {
        val retryRequest = pendingRetryRequest ?: return
        viewModelScope.launch(Dispatchers.IO) {
            when (val result = geetestSession.submit(challenge, validate, seccode)) {
                is GeetestSubmitResult.StaleChallenge -> {
                    // 失败重试后极验会回传另一个 challenge，其 token 已被服务端丢弃，提交必然失败
                    logger.fWarn {
                        "Ignore stale Geetest result: expected=${result.expected.take(8)} actual=${result.actual.take(8)}"
                    }
                    addLogs("人机验证信息已失效，请重新验证")
                    errorMessage = "人机验证信息已失效，请重新验证"
                    loadState = RequestState.Failed
                    clearGeetestState()
                }

                is GeetestSubmitResult.Failure -> {
                    addLogs("风控验证失败：${result.message}")
                    logger.fException(result.cause) { "gaiaVgateValidate failed" }
                    errorMessage = "风控验证失败：${result.message}"
                    loadState = RequestState.Failed
                    clearGeetestState()
                }

                GeetestSubmitResult.Success -> {
                    clearGeetestState()
                    addLogs("风控验证通过")
                    logger.fInfo { "Gaia vgate validate success, retrying play url" }
                    if (!isCurrentGeetestPlaybackSession(retryRequest)) {
                        logger.fWarn { "Skip Geetest retry: playback session changed" }
                        return@launch
                    }
                    // 验证通过后按快照重试原请求：成功后沿用原有 playQuality 流程自动起播
                    loadPlayUrl(
                        avid = retryRequest.avid,
                        cid = retryRequest.cid,
                        epid = retryRequest.epid,
                        proxyArea = retryRequest.proxyArea,
                    )
                }
            }
        }
    }

    fun onGeetestCancelled() {
        clearGeetestState()
        viewModelScope.launch(Dispatchers.IO) { addLogs("用户取消了风控验证") }
        errorMessage = "验证已取消"
        loadState = RequestState.Failed
    }

    private fun clearGeetestState() {
        showGeetestDialog = false
        pendingRetryRequest = null
        geetestSession.clear()
    }

    /** 校验触发风控的播放会话是否仍是当前会话，避免验证结果作用于已切换的视频 */
    private fun isCurrentGeetestPlaybackSession(retryRequest: GeetestRetryRequest): Boolean =
        currentAid == retryRequest.avid && currentCid == retryRequest.cid

    private suspend fun updateAvailableCodec(
        preferred: VideoCodec = Prefs.defaultVideoCodec,
    ) {
        val codecSelection = playUrlResolver.selectCodec(
            playData = playData!!,
            quality = currentQuality,
            preferred = preferred,
            apiType = Prefs.apiType
        )
        // App 接口没有编码列表时只纠正当前实际播放的编码，不更新可选编码
        codecSelection.available?.let { availableVideoCodec.swapListWithMainContext(it) }
        withContext(Dispatchers.Main) {
            this@VideoPlayerV3ViewModel.currentVideoCodec = codecSelection.selected
        }
    }

    suspend fun measureCurrentCdns(): List<CdnSpeedTester.Measurement> {
        val data = playData ?: throw IllegalStateException("当前还没有可测速的播放地址")
        val streams = playUrlResolver.selectStreams(
            playData = data,
            qn = currentQuality.code,
            codec = currentVideoCodec,
            audio = currentAudio,
            apiType = Prefs.apiType,
            proxyArea = proxyArea,
        )
        val context = BVApp.context
        val (ua, referer) = when (Prefs.apiType) {
            ApiType.Web -> context.getString(com.github.mytv.bv.R.string.video_player_user_agent_http) to
                context.getString(com.github.mytv.bv.R.string.video_player_referer)
            ApiType.App -> context.getString(com.github.mytv.bv.R.string.video_player_user_agent_client) to null
        }
        return CdnSpeedTester.rankWithScores(streams.videoUrls, ua, referer)
    }

    suspend fun playQuality(
        qn: Resolution = currentQuality,
        codec: VideoCodec = currentVideoCodec,
        audio: Audio = currentAudio
    ) {
        videoPlayer?.resetSourceRefreshState()
        if (qn != currentQuality) {
            // 更新清晰度后需要先设置清晰度再更新编码列表
            withContext(Dispatchers.Main) { currentQuality = qn }
            updateAvailableCodec()
            playQuality(qn.code, currentVideoCodec, audio)
        } else {
            playQuality(qn.code, codec, audio)
        }
    }

    private suspend fun playQuality(
        qn: Int = currentQuality.code,
        codec: VideoCodec = currentVideoCodec,
        audio: Audio = currentAudio,
        sourceAid: Long = currentAid,
        sourceCid: Long = currentCid,
    ) {
        logger.fInfo { "Select resolution: $qn, codec: $codec, audio: $audio" }
        addLogs(
            "播放清晰度：${availableQuality.firstOrNull { it.code == qn }}, " +
                    "视频编码：${codec.getDisplayName(BVApp.context)}"
        )

        val streams = playUrlResolver.selectStreams(
            playData = playData!!,
            qn = qn,
            codec = codec,
            audio = audio,
            apiType = Prefs.apiType,
            proxyArea = proxyArea
        )
        val videoUrl = streams.videoUrl
        val audioUrl = streams.audioUrl

        addLogs("video host: ${with(URI(videoUrl)) { "$scheme://$authority" }}")
        addLogs("audio host: ${audioUrl?.let { with(URI(it)) { "$scheme://$authority" } } ?: "无音频流"}")

        addLogs("音频编码：${(Audio.fromCode(streams.audio?.codecId ?: 0))?.getDisplayName(BVApp.context) ?: "未知"}")

        withContext(Dispatchers.Main) {
            // 换源期间先让「媒体源身份」失效：播放器此刻可能仍挂着上一集的媒体，
            // 这期间读到的时长一律不能算到新选集头上。
            playerSourceAid = 0L
            playerSourceCid = 0L
            currentVideoHeight = streams.video?.height ?: 0
            currentVideoWidth = streams.video?.width ?: 0
            logger.info { "Video url: $videoUrl" }
            logger.info { "Audio url: $audioUrl" }
            // 换集/换源后重新推一次：null（如 gRPC PGC）表示保持原音量
            videoPlayer!!.setAudioLoudness(playData?.volume?.toAudioLoudness())
            videoPlayer!!.setSourceRefreshHandler { position -> refreshCurrentPlayUrl(position) }
            playbackCdnController.play(
                player = videoPlayer!!,
                videoUrls = streams.videoUrls,
                audioUrls = streams.audioUrls,
            )
            // 新源已交给播放器，现在这份播放器时长才属于本次选集
            playerSourceAid = sourceAid
            playerSourceCid = sourceCid
            showBuffering = true
            // 互动分支切换 / 回退：新媒体从节点起始位置播（ExoPlayer 在准备完成后生效）
            pendingInitialSeekPositionMs?.let { target ->
                pendingInitialSeekPositionMs = null
                if (target > 0L) {
                    logger.info { "Set initial seek position: ${target}ms" }
                    videoPlayer!!.seekTo(target)
                    danmakuView?.notifySeek(target)
                }
            }
        }
    }

    /**
     * 本次选集可用的真实片长（毫秒）。
     *
     * 优先用播放地址响应里解析出的时长（`PlayData.durationMs`），
     * 没有时再读播放器——但读播放器必须在主线程，并且播放器当前挂的媒体源
     * 必须就是这次选集，避免把上一集的时长拿来校验新数据。
     */
    private suspend fun awaitPlaybackDurationMs(
        aid: Long,
        cid: Long,
        timeoutMs: Long = 8_000L,
    ): Long {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            highEnergyDurationHint
                ?.takeIf { it.aid == aid && it.cid == cid && it.durationMs > 0L }
                ?.let { return it.durationMs }
            val playerDuration = withContext(Dispatchers.Main) {
                if (playerSourceAid == aid && playerSourceCid == cid) {
                    videoPlayer?.duration?.takeIf { it > 0L } ?: 0L
                } else {
                    0L
                }
            }
            if (playerDuration > 0L) return playerDuration
            if (System.currentTimeMillis() >= deadline) return 0L
            delay(100)
        }
    }

    suspend fun loadDanmaku(cid: Long): List<Danmaku>? {
        var loaded: List<Danmaku>? = null
        runCatching {
            // App 模式走 gRPC 分段弹幕，Web 模式走 XML；与刷刷共用同一个加载器
            val danmakuList = videoPlayRepository.loadEngineDanmakus(aid = currentAid, cid = cid)
            // 换得快时，上一个视频的弹幕可能晚到
            if (currentCid == cid) {
                withContext(Dispatchers.Main) {
                    this@VideoPlayerV3ViewModel.danmakuList = danmakuList
                    danmakuView?.setDanmakus(danmakuList)
                    // 连播 / 换集后弹幕引擎还停在上一个视频的时间轴上，按当前播放位置重新对齐
                    danmakuView?.notifySeek(videoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L)
                }
            }
            loaded = danmakuList
        }.onFailure {
            addLogs("加载弹幕失败：${it.localizedMessage}")
            logger.fWarn { "Load danmaku filed: ${it.stackTraceToString()}" }
        }.onSuccess {
            addLogs("已加载 ${loaded.orEmpty().size} 条弹幕")
            logger.fInfo { "Load danmaku success, size=${loaded.orEmpty().size}" }
        }
        return loaded
    }

    private fun loadDanmakuClosed(aid: Long, cid: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val closed = runCatchingCancellable { danmakuActionRepository.isClosed(aid, cid) }
                .onFailure { logger.fWarn { "Load danmaku state failed: $it" } }
                // 没查到就当能发，发不了时服务端会给原因
                .getOrDefault(false)
            withContext(Dispatchers.Main) {
                if (currentAid == aid && currentCid == cid) danmakuClosed = closed
            }
        }
    }

    /** 自己刚发出去的：马上飘出来，也加进列表 */
    fun addSentDanmaku(cid: Long, danmaku: Danmaku) {
        if (cid != currentCid) return
        danmakuList = (danmakuList + danmaku).sorted()
        // 输入时画面没停，弹幕的时间已经过去了；画面上从现在开始飘
        val now = (videoPlayer?.currentPosition ?: 0L).toInt() + 100
        danmakuView?.appendDanmakus(listOf(danmaku.copy(positionMs = maxOf(danmaku.positionMs, now))))
    }

    /** 撤回成功后从画面和列表里拿掉 */
    fun removeDanmaku(cid: Long, dmid: Long) {
        if (cid != currentCid) return
        danmakuList = danmakuList.filterNot { it.dmid == dmid }
        danmakuView?.setDanmakus(danmakuList)
    }

    // ---------------------------------------------------------------- 字幕

    private val subtitleClient = lazy { HttpClient(OkHttp) }

    /** 本地打开的字幕，只在这个视频里有效；id 从 [LOCAL_SUBTITLE_ID] 往下排 */
    private val localSubtitles = HashMap<Long, List<SubtitleItem>>()
    private var subtitleJob: Job? = null
    private var secondarySubtitleJob: Job? = null
    private var subtitleListFailed = false

    /** 加载失败、等着重试的字幕 */
    private var failedSubtitleId = SUBTITLE_OFF
    private var failedSecondarySubtitleId = SUBTITLE_OFF

    /** 用户自己关掉了字幕：连播下一集时也不自动打开 */
    private var subtitleTurnedOff = false

    /** 上一个视频开着的第二字幕语言，连播时沿用 */
    private var secondarySubtitleLanguage = ""

    /** 换视频：拉字幕列表，再按设置决定要不要打开 */
    private suspend fun updateSubtitle(continuePlayNext: Boolean) {
        val wasOn = currentSubtitleId != SUBTITLE_OFF
        withContext(Dispatchers.Main) {
            subtitleJob?.cancel()
            secondarySubtitleJob?.cancel()
            if (!continuePlayNext) {
                subtitleTurnedOff = false
                secondarySubtitleLanguage = ""
            }
            currentSubtitleId = SUBTITLE_OFF
            currentSubtitleData = emptyList()
            currentSecondarySubtitleId = SUBTITLE_OFF
            currentSecondarySubtitleData = emptyList()
            subtitleOffsetMs = 0L
            subtitleError = null
            failedSubtitleId = SUBTITLE_OFF
            failedSecondarySubtitleId = SUBTITLE_OFF
            localSubtitles.clear()
            availableSubtitle.clear()
        }
        loadSubtitleList()
        if (!subtitleTurnedOff) autoSelectSubtitle(keepOn = continuePlayNext && wasOn)
    }

    private suspend fun loadSubtitleList() {
        val aid = currentAid
        val cid = currentCid
        runCatchingCancellable {
            videoPlayRepository.getSubtitle(aid = aid, cid = cid, preferApiType = Prefs.apiType)
        }.onSuccess { subtitles ->
            withContext(Dispatchers.Main) {
                if (currentAid == aid && currentCid == cid) {
                    subtitleListFailed = false
                    val locals = availableSubtitle.filter { it.id in localSubtitles }
                    availableSubtitle.clear()
                    if (subtitles.isNotEmpty() || locals.isNotEmpty()) availableSubtitle.add(subtitleOffItem())
                    // 中文在前，同一种语言人工字幕在前
                    availableSubtitle.addAll(
                        subtitles.sortedWith(
                            compareBy({ !it.language.startsWith("zh") }, { it.isAi }, { it.id })
                        )
                    )
                    availableSubtitle.addAll(locals)
                }
            }
            addLogs("获取到 ${subtitles.size} 条字幕: ${subtitles.map { it.langDoc }}")
            logger.fInfo { "Update subtitle size: ${subtitles.size}" }
        }.onFailure {
            withContext(Dispatchers.Main) {
                if (currentAid == aid && currentCid == cid) {
                    subtitleListFailed = true
                    subtitleError = "字幕列表没取到"
                }
            }
            addLogs("获取字幕失败：${it.localizedMessage}")
            logger.fWarn { "Update subtitle failed: ${it.stackTraceToString()}" }
        }
    }

    /** @param keepOn 上一集开着字幕，这一集接着开 */
    private suspend fun autoSelectSubtitle(keepOn: Boolean) {
        val tracks = availableSubtitle.filter { it.id != SUBTITLE_OFF }
        if (tracks.isEmpty()) return
        val manual = tracks.filterNot { it.isAi }
        val language = PlayerPanelPrefs.subtitleLanguage
        val candidates = when (PlayerPanelPrefs.subtitlePolicy) {
            SubtitlePolicy.Off -> if (keepOn) tracks else emptyList()
            SubtitlePolicy.PreferManual -> manual.ifEmpty { tracks }
            SubtitlePolicy.NoAi -> manual
            SubtitlePolicy.AiWhenMuted -> manual.ifEmpty { if (isMuted()) tracks else emptyList() }
        }
        val main = candidates.findLanguage(language) ?: candidates.firstOrNull() ?: return
        withContext(Dispatchers.Main) {
            loadSubtitle(main.id, byUser = false)
            tracks.filter { it.id != main.id }.findLanguage(secondarySubtitleLanguage)
                ?.let { loadSecondarySubtitle(it.id) }
        }
    }

    private fun isMuted(): Boolean =
        Prefs.playerVolume <= 0f ||
            BVApp.context.getSystemService(AudioManager::class.java)
                ?.getStreamVolume(AudioManager.STREAM_MUSIC) == 0

    /** 选主字幕；-1 是关闭。 */
    fun loadSubtitle(id: Long, byUser: Boolean = true) {
        subtitleJob?.cancel()
        failedSubtitleId = SUBTITLE_OFF
        subtitleError = null
        if (byUser) subtitleTurnedOff = id == SUBTITLE_OFF
        if (id == SUBTITLE_OFF) {
            currentSubtitleData = emptyList()
            currentSubtitleId = SUBTITLE_OFF
            // 第二字幕不单独显示
            loadSecondarySubtitle(null)
            return
        }
        // 两条不能选成一样的
        if (id == currentSecondarySubtitleId) loadSecondarySubtitle(null)
        subtitleJob = viewModelScope.launch {
            val items = loadSubtitleItems(id)
            if (items == null) {
                failedSubtitleId = id
                return@launch
            }
            currentSubtitleData = items
            currentSubtitleId = id
        }
        val language = availableSubtitle.find { it.id == id }?.language
        if (byUser && id > SUBTITLE_OFF && !language.isNullOrEmpty()) {
            viewModelScope.launch(Dispatchers.IO) { PlayerPanelPrefs.subtitleLanguage = language }
        }
    }

    /** 选第二字幕；null 是不显示。 */
    fun loadSecondarySubtitle(id: Long?) {
        secondarySubtitleJob?.cancel()
        failedSecondarySubtitleId = SUBTITLE_OFF
        if (id == null || id == SUBTITLE_OFF) {
            currentSecondarySubtitleId = SUBTITLE_OFF
            currentSecondarySubtitleData = emptyList()
            secondarySubtitleLanguage = ""
            return
        }
        secondarySubtitleLanguage = availableSubtitle.find { it.id == id }?.language.orEmpty()
        secondarySubtitleJob = viewModelScope.launch {
            val items = loadSubtitleItems(id)
            if (items == null) {
                failedSecondarySubtitleId = id
                return@launch
            }
            currentSecondarySubtitleData = items
            currentSecondarySubtitleId = id
        }
    }

    /** 在主线程调用；失败时返回 null 并写明原因。 */
    private suspend fun loadSubtitleItems(id: Long): List<SubtitleItem>? {
        localSubtitles[id]?.let { return it }
        val subtitle = availableSubtitle.find { it.id == id } ?: return null
        return try {
            val items = withContext(Dispatchers.IO) {
                val url = when {
                    subtitle.url.startsWith("//") -> "https:${subtitle.url}"
                    subtitle.url.startsWith("http://") -> "https://${subtitle.url.removePrefix("http://")}"
                    else -> subtitle.url
                }
                SubtitleParser.fromBccString(subtitleClient.value.get(url).bodyAsText())
            }
            check(items.isNotEmpty()) { "empty subtitle" }
            addLogs("加载字幕 ${subtitle.langDoc} 成功，数量: ${items.size}")
            items
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.fWarn { "Load subtitle failed: ${e.stackTraceToString()}" }
            addLogs("加载字幕 ${subtitle.langDoc} 失败: ${e.localizedMessage}")
            subtitleError = "“${subtitle.langDoc}”没加载出来"
            null
        }
    }

    /** 面板里的「重试」：没取到列表就重新取，没加载出来的重新加载。 */
    fun retrySubtitle() {
        val main = failedSubtitleId
        val secondary = failedSecondarySubtitleId
        subtitleError = null
        if (subtitleListFailed) {
            viewModelScope.launch {
                loadSubtitleList()
                if (!subtitleListFailed && currentSubtitleId == SUBTITLE_OFF) autoSelectSubtitle(keepOn = false)
            }
            return
        }
        if (main != SUBTITLE_OFF) loadSubtitle(main, byUser = false)
        if (secondary != SUBTITLE_OFF) loadSecondarySubtitle(secondary)
    }

    /** 打开本地字幕并设为主字幕。 */
    fun addLocalSubtitle(name: String, file: SubtitleFile) {
        val id = LOCAL_SUBTITLE_ID - localSubtitles.size
        localSubtitles[id] = file.items
        if (availableSubtitle.none { it.id == SUBTITLE_OFF }) availableSubtitle.add(0, subtitleOffItem())
        availableSubtitle.add(
            Subtitle(
                id = id,
                lang = "local",
                langDoc = name,
                url = "",
                type = SubtitleType.CC,
                aiType = SubtitleAiType.Normal,
                aiStatus = SubtitleAiStatus.None,
            )
        )
        loadSubtitle(id)
    }

    private fun subtitleOffItem() = Subtitle(
        id = SUBTITLE_OFF,
        lang = "",
        langDoc = "关闭",
        url = "",
        type = SubtitleType.CC,
        aiType = SubtitleAiType.Normal,
        aiStatus = SubtitleAiStatus.None,
    )

    private suspend fun addLogs(text: String) {
        logger.fInfo { text }
        val lines = logs.lines().toMutableList()
        lines.add(text)
        while (lines.size > 8) {
            lines.removeAt(0)
        }
        var newTip = ""
        lines.forEach {
            newTip += if (newTip == "") it else "\n$it"
        }
        withContext(Dispatchers.Main) {
            logs = newTip
            lastChangedLog = System.currentTimeMillis()
        }
    }

    suspend fun uploadHistory(time: Int) {
        // 历史页里关掉了“这台设备同步进度”
        if (!HistoryPrefs.syncProgress()) return
        runCatching {
            if (!fromSeason) {
                logger.info { "Send heartbeat: [avid=$currentAid, cid=$currentCid, time=$time]" }
                videoPlayRepository.sendHeartbeat(
                    aid = currentAid,
                    cid = currentCid,
                    time = time,
                    preferApiType = Prefs.apiType
                )
            } else {
                logger.info { "Send heartbeat: [avid=$currentAid, cid=$currentCid, epid=$epid, sid=$seasonId, time=$time]" }
                videoPlayRepository.sendHeartbeat(
                    aid = currentAid,
                    cid = currentCid,
                    time = time,
                    type = HeartbeatVideoType.Season,
                    subType = subType,
                    epid = epid,
                    seasonId = seasonId,
                    preferApiType = Prefs.apiType
                )
            }
        }.onSuccess {
            logger.info { "Send heartbeat success" }
            WidgetSignals.notifyChanged()
        }.onFailure {
            logger.warn { "Send heartbeat failed: ${it.stackTraceToString()}" }
        }
    }

    private suspend fun updateDanmakuMask() {
        runCatching {
            val masks = videoPlayRepository.getDanmakuMask(
                aid = currentAid,
                cid = currentCid,
                preferApiType = Prefs.apiType
            )
            danmakuMasks.swapListWithMainContext(masks)
            logger.fInfo { "Load danmaku mask size: ${danmakuMasks.size}" }
        }.onFailure {
            logger.fWarn { "Load danmaku mask failed: ${it.stackTraceToString()}" }
        }
    }

    private suspend fun updateVideoShot() {
        withContext(Dispatchers.Main) { videoShot = null }
        runCatching {
            val videoShot = videoPlayRepository.getVideoShot(
                aid = currentAid,
                cid = currentCid,
                preferApiType = Prefs.apiType
            )
            withContext(Dispatchers.Main) { this@VideoPlayerV3ViewModel.videoShot = videoShot }
            logger.fInfo { "Load video shot success" }
        }.onFailure {
            logger.fWarn { "Load video shot failed: ${it.stackTraceToString()}" }
        }
    }

    fun playNextVideo() {
        logger.fInfo { "Video finished" }
        // 互动视频播完不自动连播：弹出选项（没有待选项的叶子节点不弹，等用户回退）
        if (isInteractivePlayback) {
            logger.info { "Interactive video finished, request option dialog" }
            requestInteractiveOptionDialog()
            return
        }
        when (currentPlayMode) {
            PlayMode.Single -> {
                logger.info { "Play mode: $currentPlayMode, do nothing" }
            }

            PlayMode.Sequential -> {
                logger.info { "Play mode: $currentPlayMode, play next video in list" }
                playNextVideoInList()
            }

            PlayMode.SingleLoop -> {
                logger.info { "Play mode: $currentPlayMode, replay current video" }
                danmakuView?.notifySeek(0L)
                videoPlayer?.seekTo(0L)
            }

            PlayMode.ListLoop -> {
                logger.info { "Play mode: $currentPlayMode, play next video in list or loop to first" }
                playNextVideoInList(loop = true)
            }
        }
    }

    private fun playNextVideoInList(loop: Boolean = false) {
        if (isInteractivePlayback || availableVideoList.any { it is VideoListInteractiveNode }) {
            logger.info { "Interactive branches detected, skip auto playing next branch" }
            return
        }

        val currentIndex = availableVideoList
            .indexOfFirst {
                when (it) {
                    is VideoListItemData -> it.cid == currentCid
                    else -> false
                }
            }
        if (currentIndex + 1 < availableVideoList.size) {
            val nextVideos = availableVideoList.subList(
                currentIndex + 1,
                availableVideoList.size
            )
            val nextVideo =
                nextVideos.firstOrNull { it is VideoListItemData }!! as VideoListItemData
            logger.info { "Play next video: $nextVideo" }
            partTitle = nextVideo.title
            loadPlayUrl(
                avid = nextVideo.aid,
                cid = nextVideo.cid,
                epid = nextVideo.epid,
                seasonId = nextVideo.seasonId,
                continuePlayNext = true
            )
        } else if (loop) {
            //loop to first
            val firstVideo =
                availableVideoList.firstOrNull { it is VideoListItemData }!! as VideoListItemData
            logger.info { "Loop to first video: $firstVideo" }
            partTitle = firstVideo.title
            loadPlayUrl(
                avid = firstVideo.aid,
                cid = firstVideo.cid,
                epid = firstVideo.epid,
                seasonId = firstVideo.seasonId,
                continuePlayNext = true
            )
        }
    }
}
