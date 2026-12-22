package com.github.mytv.bv.ui.feature.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.player.AbstractVideoPlayer
import com.github.mytv.bv.player.danmaku.model.Danmaku
import com.github.mytv.bv.player.entity.AudioLanguage
import com.github.mytv.bv.player.entity.SleepTimerAction
import com.github.mytv.bv.player.entity.SleepTimerState
import com.github.mytv.bv.player.ui.DanmakuComposer
import com.github.mytv.bv.player.ui.DanmakuDraft
import com.github.mytv.bv.player.ui.DanmakuLikeInfo
import com.github.mytv.bv.player.ui.PlayerExtraActions
import com.github.mytv.bv.player.ui.rememberDanmakuComposerState
import com.github.mytv.bv.repository.DanmakuRuleStore
import com.github.mytv.bv.repository.DanmakuRulesState
import com.github.mytv.bv.repository.danmakuUserHash
import com.github.mytv.bv.ui.PreferenceWrites
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvOverlayStyle
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.feature.danmaku.DanmakuBlockOverlay
import com.github.mytv.bv.ui.feature.danmaku.DanmakuReportOverlay
import com.github.mytv.bv.ui.feature.danmaku.DanmakuRulesOverlay
import com.github.mytv.bv.ui.feature.files.LocalFile
import com.github.mytv.bv.ui.feature.files.OpenLocalFile
import com.github.mytv.bv.ui.feature.files.SaveLocalFile
import com.github.mytv.bv.ui.feature.files.safeFileName
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.PlayerPanelPrefs
import com.github.mytv.bv.util.SleepTimer
import com.github.mytv.bv.util.formatHourMinSec
import com.github.mytv.bv.viewmodel.VideoPlayerV3ViewModel
import dev.aaa1115910.biliapi.entity.video.Subtitle
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.repositories.DanmakuActionRepository
import dev.aaa1115910.bilisubtitle.SubtitleEncoder
import dev.aaa1115910.bilisubtitle.SubtitleFile
import dev.aaa1115910.bilisubtitle.SubtitleFileException
import dev.aaa1115910.bilisubtitle.SubtitleFormat
import dev.aaa1115910.bilisubtitle.entity.SubtitleItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** 本地字幕能打开的扩展名 */
private val SubtitleExtensions = linkedSetOf("srt", "ass", "ssa", "vtt", "bcc", "json")

/**
 * 播放器里跟账号、文件有关的动作：弹幕操作、字幕文件、配音、睡眠定时。
 * 需要弹层的先记在状态里，由 [PlayerExtrasHost] 显示。
 */
@Stable
internal class PlayerExtras(
    private val playerVm: VideoPlayerV3ViewModel,
    private val videoPlayer: AbstractVideoPlayer,
    private val repository: DanmakuActionRepository,
    private val session: BiliSessionApi,
    private val gate: WriteGate,
    private val messages: BvMessages,
    private val scope: CoroutineScope,
    private val context: Context,
    private val rules: State<DanmakuRulesState>,
    private val sleep: State<SleepTimerState>,
) : PlayerExtraActions() {
    /** 记住弹幕属于哪个视频：弹层开着时可能已经连播到下一集 */
    class Target(val cid: Long, val danmaku: Danmaku, val seekTo: (() -> Unit)? = null)

    class SubtitleExport(val fileName: String, val content: () -> String)

    var blocking by mutableStateOf<Target?>(null)
    var reporting by mutableStateOf<Target?>(null)
    var recalling by mutableStateOf<Target?>(null)
    var menu by mutableStateOf<Target?>(null)

    /** 电视发弹幕窗口打开时的播放进度 */
    var composingAt by mutableStateOf<Long?>(null)
    var showRules by mutableStateOf(false)
    var openingSubtitle by mutableStateOf(false)
    var choosingExport by mutableStateOf(false)
    var exportingSubtitle by mutableStateOf<SubtitleExport?>(null)
    private var resumeAfterFile = false

    // ---------- 弹幕 ----------

    override val danmakuInteractive: Boolean get() = true
    override val isLoggedIn: Boolean get() = session.isLoggedIn
    override val danmakuClosedReason: String?
        get() = if (playerVm.danmakuClosed) context.getString(R.string.player2_danmaku_closed) else null

    override fun openLogin() = gate.withLogin { }

    override suspend fun sendDanmaku(draft: DanmakuDraft, positionMs: Long): String? {
        val aid = playerVm.playingAid
        val cid = playerVm.currentCid
        return attempt {
            val account = session.writeAccount()
            val dmid = write {
                repository.send(account, aid, cid, draft.text, positionMs, draft.mode, draft.fontSize, draft.color)
            }
            playerVm.addSentDanmaku(
                cid,
                Danmaku(
                    dmid = dmid,
                    positionMs = positionMs.toInt(),
                    text = draft.text,
                    type = draft.mode,
                    textSize = draft.fontSize,
                    color = 0xFF000000.toInt() or draft.color,
                    midHash = danmakuUserHash(account.mid),
                    isSelf = true,
                ),
            )
        }?.userMessage()
    }

    override suspend fun loadDanmakuLikes(dmids: List<Long>): Map<Long, DanmakuLikeInfo> {
        val cid = playerVm.currentCid
        var result = emptyMap<Long, DanmakuLikeInfo>()
        attempt {
            result = withContext(Dispatchers.IO) { repository.getLikes(cid, dmids) }
                .mapValues { (_, stat) -> DanmakuLikeInfo(stat.count, stat.liked) }
        }
        return result
    }

    override suspend fun likeDanmaku(danmaku: Danmaku, like: Boolean): Boolean {
        val cid = playerVm.currentCid
        val error = attempt {
            val account = session.writeAccount()
            write { repository.like(account, cid, danmaku.dmid, like) }
        }
        error?.let { messages.show(it.userMessage(), durationMs = 5_000L) }
        return error == null
    }

    override fun copyDanmaku(danmaku: Danmaku) {
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("danmaku", danmaku.text))
        messages.show(context.getString(R.string.common_copied))
    }

    override fun openDanmakuBlock(danmaku: Danmaku) {
        blocking = target(danmaku)
    }

    override fun openDanmakuReport(danmaku: Danmaku) {
        reporting = target(danmaku)
    }

    override fun openDanmakuRecall(danmaku: Danmaku) {
        if (danmaku.dmid <= 0L) {
            messages.show(context.getString(R.string.player2_danmaku_no_id))
        } else {
            recalling = target(danmaku)
        }
    }

    override fun openDanmakuMenu(danmaku: Danmaku, seekTo: () -> Unit) {
        menu = Target(playerVm.currentCid, danmaku, seekTo)
    }

    override fun openDanmakuComposer(positionMs: Long) {
        val closed = danmakuClosedReason
        if (closed != null) messages.show(closed) else gate.withLogin { composingAt = positionMs }
    }

    fun recall(target: Target) = gate.run(
        success = context.getString(R.string.player2_danmaku_recalled),
        onResult = { if (it == null) playerVm.removeDanmaku(target.cid, target.danmaku.dmid) },
    ) { repository.recall(it, target.cid, target.danmaku.dmid) }

    private fun target(danmaku: Danmaku) = Target(playerVm.currentCid, danmaku)

    override val danmakuRuleCount: Int? get() = rules.value.rules.size

    /** 在弹层里改，不离开视频 */
    override fun openDanmakuRules() {
        showRules = true
    }

    // ---------- 字幕 ----------

    override val subtitleTools: Boolean get() = true

    override fun selectSecondarySubtitle(subtitle: Subtitle?) = playerVm.loadSecondarySubtitle(subtitle?.id)

    override fun retrySubtitle() = playerVm.retrySubtitle()

    override fun setSubtitleOffset(offsetMs: Long) {
        playerVm.subtitleOffsetMs = offsetMs
    }

    override fun openLocalSubtitle() {
        resumeAfterFile = videoPlayer.isPlaying
        openingSubtitle = true
    }

    override fun exportSubtitle() {
        if (subtitlesToExport().isEmpty()) {
            messages.show(context.getString(R.string.player2_subtitle_nothing))
        } else {
            choosingExport = true
        }
    }

    /** 正在显示的字幕：名字和内容 */
    fun subtitlesToExport(): List<Pair<String, List<SubtitleItem>>> = listOf(
        playerVm.currentSubtitleId to playerVm.currentSubtitleData,
        playerVm.currentSecondarySubtitleId to playerVm.currentSecondarySubtitleData,
    ).mapNotNull { (id, items) ->
        val track = playerVm.availableSubtitle.find { it.id == id }
        if (track == null || items.isEmpty()) null else track.langDoc to items
    }

    fun export(name: String, items: List<SubtitleItem>, format: SubtitleFormat) {
        resumeAfterFile = videoPlayer.isPlaying
        exportingSubtitle = SubtitleExport(
            fileName = safeFileName("${playerVm.title} $name") + ".${format.extension}",
            content = {
                if (format == SubtitleFormat.Bcc) SubtitleEncoder.encodeToBcc(items) else SubtitleEncoder.encodeToSrt(items)
            },
        )
    }

    fun openSubtitleFile(file: LocalFile) {
        val cid = playerVm.currentCid
        file.folder?.let { folder -> PreferenceWrites.enqueue { PlayerPanelPrefs.subtitleFolder = folder } }
        scope.launch {
            try {
                val subtitle = withContext(Dispatchers.Default) { SubtitleFile.parse(file.bytes) }
                if (playerVm.currentCid == cid) playerVm.addLocalSubtitle(file.name.substringBeforeLast('.'), subtitle)
            } catch (e: SubtitleFileException) {
                messages.show(e.message, durationMs = 5_000L)
            }
        }
    }

    fun show(text: String) = messages.show(text, durationMs = 5_000L)

    /** 系统的文件选择器会让播放器暂停，选完接着放 */
    fun fileDone() {
        openingSubtitle = false
        exportingSubtitle = null
        if (resumeAfterFile && !videoPlayer.isPlaying) videoPlayer.start()
        resumeAfterFile = false
    }

    // ---------- 声音、睡眠定时 ----------

    override fun selectAudioLanguage(language: AudioLanguage, afterChange: suspend () -> Unit) {
        scope.launch {
            val error = playerVm.selectAudioLanguage(language)
            afterChange()
            error?.let { messages.show(it.userMessage(), durationMs = 5_000L) }
        }
    }

    override val sleepTimer: SleepTimerState get() = sleep.value

    override fun setSleepTimer(minutes: Int, waitForEnd: Boolean, action: SleepTimerAction) =
        SleepTimer.set(minutes, waitForEnd, action)

    fun onSleepTimer(action: SleepTimerAction) {
        videoPlayer.pause()
        when (action) {
            SleepTimerAction.Pause -> messages.show(context.getString(R.string.player2_sleep_paused), durationMs = 5_000L)
            SleepTimerAction.Home -> {
                val manager = context.packageManager
                val home = manager.getLaunchIntentForPackage(context.packageName)
                    ?: manager.getLeanbackLaunchIntentForPackage(context.packageName)
                home?.let {
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    runCatching { context.startActivity(it) }
                }
            }

            SleepTimerAction.Exit -> context.findActivity()?.finishAndRemoveTask()
        }
    }

    /** 已经发出去的请求不因为离开页面而中断 */
    private suspend fun <T> write(block: suspend () -> T): T =
        withContext(Dispatchers.IO + NonCancellable) { block() }

    /** 返回失败原因，null 表示成功 */
    private inline fun attempt(block: () -> Unit): Exception? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e
    }
}

@Composable
internal fun rememberPlayerExtras(
    playerVm: VideoPlayerV3ViewModel,
    videoPlayer: AbstractVideoPlayer,
): PlayerExtras {
    val repository: DanmakuActionRepository = koinInject()
    val session: BiliSessionApi = koinInject()
    val ruleStore: DanmakuRuleStore = koinInject()
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rules = ruleStore.state.collectAsState()
    val sleep = SleepTimer.state.collectAsState()
    LaunchedEffect(ruleStore) { ruleStore.refresh() }

    return remember(playerVm, videoPlayer, gate, messages, context) {
        PlayerExtras(playerVm, videoPlayer, repository, session, gate, messages, scope, context, rules, sleep)
    }
}

/** 发弹幕的弹层。没登录、UP 主关了弹幕时，输入框的位置写明原因。 */
@Composable
private fun ComposerOverlay(
    extras: PlayerExtras,
    currentPositionMs: () -> Long,
    onDismiss: () -> Unit,
    isTv: Boolean = false,
    subtitle: String? = null,
) {
    BvOverlay(
        onDismiss = onDismiss,
        style = if (isTv) BvOverlayStyle.Center else BvOverlayStyle.Auto,
        maxWidth = 640.dp,
        autoFocus = false,
    ) {
        BvOverlayHeader(stringResource(R.string.player2_danmaku_send), subtitle = subtitle)
        DanmakuComposer(
            state = rememberDanmakuComposerState(),
            actions = extras,
            currentPositionMs = currentPositionMs,
            isTv = isTv,
            autoFocus = true,
            onSent = onDismiss,
        )
    }
}

/** 视频页上的「发弹幕」：发在正在播放的位置。 */
@Composable
internal fun SendDanmakuSheet(playerVm: VideoPlayerV3ViewModel, onDismiss: () -> Unit) {
    val player = playerVm.videoPlayer ?: return
    ComposerOverlay(rememberPlayerExtras(playerVm, player), { player.currentPosition }, onDismiss)
}

/** [PlayerExtras] 打开的弹层，以及睡眠定时到点时的动作。 */
@Composable
internal fun PlayerExtrasHost(extras: PlayerExtras, isTv: Boolean) {
    DisposableEffect(extras) {
        val onFire = extras::onSleepTimer
        SleepTimer.loadChoices()
        SleepTimer.attach(onFire)
        onDispose { SleepTimer.detach(onFire) }
    }
    extras.blocking?.let { target ->
        val done = stringResource(R.string.player2_danmaku_blocked)
        DanmakuBlockOverlay(
            text = target.danmaku.text,
            userHash = target.danmaku.midHash,
            onDone = {
                extras.blocking = null
                extras.show(done)
            },
            onDismiss = { extras.blocking = null },
        )
    }
    extras.reporting?.let { target ->
        val repository: DanmakuActionRepository = koinInject()
        val done = stringResource(R.string.player2_danmaku_reported)
        DanmakuReportOverlay(
            text = target.danmaku.text,
            onSubmit = { account, reason, detail, block ->
                withContext(Dispatchers.IO) {
                    repository.report(account, target.cid, target.danmaku.dmid, reason, detail, block)
                }
            },
            onDone = {
                extras.reporting = null
                extras.show(done)
            },
            onDismiss = { extras.reporting = null },
        )
    }
    extras.recalling?.let { target ->
        BvConfirmDialog(
            title = stringResource(R.string.player2_danmaku_recall_title),
            text = target.danmaku.text,
            confirmText = stringResource(R.string.player2_danmaku_recall),
            onConfirm = { extras.recall(target) },
            onDismiss = { extras.recalling = null },
        )
    }
    extras.menu?.let { target -> DanmakuMenu(extras, target) }
    extras.composingAt?.let { positionMs ->
        ComposerOverlay(
            extras = extras,
            currentPositionMs = { positionMs },
            onDismiss = { extras.composingAt = null },
            isTv = isTv,
            subtitle = stringResource(R.string.player2_danmaku_send_at, positionMs.formatHourMinSec()),
        )
    }
    if (extras.showRules) DanmakuRulesOverlay(onDismiss = { extras.showRules = false })

    if (extras.openingSubtitle) {
        val folder = remember { PlayerPanelPrefs.subtitleFolder }
        OpenLocalFile(
            title = stringResource(R.string.player2_subtitle_open),
            extensions = SubtitleExtensions,
            maxBytes = SubtitleFile.MAX_BYTES,
            onOpen = extras::openSubtitleFile,
            onFail = extras::show,
            onDismiss = extras::fileDone,
            startFolder = folder,
        )
    }
    if (extras.choosingExport) {
        val tracks = remember { extras.subtitlesToExport() }
        BvActionMenu(
            title = stringResource(R.string.player2_subtitle_save),
            onDismiss = { extras.choosingExport = false },
            actions = tracks.flatMap { (name, items) ->
                listOf(SubtitleFormat.Srt, SubtitleFormat.Bcc).map { format ->
                    BvAction("$name · ${format.label}", R.drawable.ic_save_24) { extras.export(name, items, format) }
                }
            },
        )
    }
    extras.exportingSubtitle?.let { export ->
        SaveLocalFile(
            fileName = export.fileName,
            content = export.content,
            onResult = extras::show,
            onDismiss = extras::fileDone,
        )
    }
}

/** 电视：弹幕列表里按确认键打开的菜单。 */
@Composable
private fun DanmakuMenu(extras: PlayerExtras, target: PlayerExtras.Target) {
    val danmaku = target.danmaku
    val scope = rememberCoroutineScope()
    var like by remember(target) { mutableStateOf<DanmakuLikeInfo?>(null) }
    var liking by remember(target) { mutableStateOf(false) }
    if (danmaku.dmid > 0L) {
        LaunchedEffect(target) { like = extras.loadDanmakuLikes(listOf(danmaku.dmid))[danmaku.dmid] }
    }
    val time = danmaku.positionMs.toLong().formatHourMinSec()
    val subtitle = like?.takeIf { it.count > 0 }?.let { stringResource(R.string.player2_danmaku_time_likes, time, it.count) }
        ?: time
    val seek = stringResource(R.string.player2_danmaku_seek)
    val likeText = stringResource(if (like?.liked == true) R.string.player2_danmaku_unlike else R.string.player2_danmaku_like)
    val block = stringResource(R.string.player2_danmaku_block)
    val report = stringResource(R.string.player2_danmaku_report)
    val recall = stringResource(R.string.player2_danmaku_recall)
    BvActionMenu(
        title = danmaku.text,
        subtitle = subtitle,
        onDismiss = { extras.menu = null },
        actions = buildList {
            target.seekTo?.let { add(BvAction(seek, R.drawable.ic_play_arrow_24, onClick = it)) }
            if (danmaku.dmid > 0L) {
                add(
                    BvAction(
                        likeText,
                        if (like?.liked == true) R.drawable.ic_thumb_up_24 else R.drawable.ic_thumb_up_outlined_24,
                        // 没登录时要弹登录窗口，菜单先关掉
                        closeOnClick = !extras.isLoggedIn,
                    ) {
                        if (!extras.isLoggedIn) {
                            extras.openLogin()
                        } else if (!liking) {
                            liking = true
                            scope.launch {
                                val before = like
                                val on = before?.liked != true
                                if (extras.likeDanmaku(danmaku, on)) {
                                    // 数量没查到时只记住赞过，不猜一个数出来
                                    val count = before?.let { (it.count + if (on) 1 else -1).coerceAtLeast(0) } ?: 0
                                    like = DanmakuLikeInfo(count, on)
                                }
                                liking = false
                            }
                        }
                    }
                )
            }
            if (danmaku.isSelf) {
                add(BvAction(recall, R.drawable.ic_undo_24, danger = true) { extras.openDanmakuRecall(danmaku) })
            } else {
                add(BvAction(block, R.drawable.ic_block_24) { extras.openDanmakuBlock(danmaku) })
                if (danmaku.dmid > 0L) {
                    add(BvAction(report, R.drawable.ic_flag_24, danger = true) { extras.openDanmakuReport(danmaku) })
                }
            }
        },
    )
}
