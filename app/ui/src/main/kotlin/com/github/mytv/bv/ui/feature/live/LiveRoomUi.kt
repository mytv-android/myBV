package com.github.mytv.bv.ui.feature.live

import android.content.Context
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.PreferenceWrites
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.feature.comment.CommentDraftState
import com.github.mytv.bv.ui.feature.message.copyText
import com.github.mytv.bv.ui.feature.video.shareVideo
import com.github.mytv.bv.ui.navigation.LivePlayerRoute
import com.github.mytv.bv.ui.navigation.SpaceRoute
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.LivePrefs
import com.github.mytv.bv.util.LiveSuperChatMode
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.viewmodel.live.LivePlayerViewModel
import dev.aaa1115910.biliapi.entity.live.LiveQuality
import dev.aaa1115910.biliapi.entity.live.LiveReplyTarget
import dev.aaa1115910.biliapi.entity.live.LiveReportReason
import dev.aaa1115910.biliapi.entity.live.LiveShieldUser
import dev.aaa1115910.biliapi.entity.live.LiveSuperChat
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.entity.live.DanmakuEvent
import kotlinx.coroutines.delay

/** 右栏或画面下方的页签 */
internal enum class LiveTab { Chat, SuperChat, Rank, Match, Intro }

/** 直播间里能打开的弹层。可以一层叠一层，返回时逐层关。 */
internal sealed interface LiveSheet {
    /** 画质、线路、弹幕、醒目留言、屏蔽、定时都在这里 */
    data object Settings : LiveSheet
    data object Shield : LiveSheet

    /** 全屏和电视上发弹幕 */
    data object Compose : LiveSheet

    /** 电视长按确认键 */
    data object TvMenu : LiveSheet
    data object Unfollow : LiveSheet

    /** 把某个页签放进弹层，全屏和电视上用 */
    data class Tab(val tab: LiveTab) : LiveSheet
    data class DanmakuMenu(val danmaku: DanmakuEvent) : LiveSheet
    data class SuperChatMenu(val superChat: LiveSuperChat) : LiveSheet
    data class BlockUser(val user: LiveShieldUser) : LiveSheet
    data class ReportDanmaku(val danmaku: DanmakuEvent) : LiveSheet
    data class ReportSuperChat(val superChat: LiveSuperChat) : LiveSheet
}

/** 没发出去的弹幕按账号和房间分开放，App 没退出就一直在。 */
internal object LiveDrafts {
    private val drafts = HashMap<Pair<Long, Int>, CommentDraftState>()

    fun of(mid: Long, roomId: Int): CommentDraftState = drafts.getOrPut(mid to roomId) { CommentDraftState() }
}

/** 直播间界面共用的状态和动作，竖屏、全屏、分栏、电视切换时都不丢。 */
@Stable
internal class LiveRoomUi(
    val vm: LivePlayerViewModel,
    val gate: WriteGate,
    private val session: BiliSessionApi,
    private val messages: BvMessages,
    private val nav: NavController,
    private val context: Context,
) {
    val sheets = mutableStateListOf<LiveSheet>()
    val chatList = LazyListState()
    var tab by mutableStateOf(LiveTab.Chat)

    /** 正在往上翻聊天时，翻上去那一刻最新一条的编号；停在最新处时为 null */
    var browsingFrom by mutableStateOf<Long?>(null)
        private set
    var reply by mutableStateOf<LiveReplyTarget?>(null)
    var composeError by mutableStateOf<String?>(null)
    var danmakuOn by mutableStateOf(Prefs.defaultDanmakuEnabled)

    /** 低于这个用户等级的人发的弹幕不在画面上飘 */
    var minLevel by mutableIntStateOf(Prefs.defaultLiveDanmakuFilterLevel)
        private set
    var superChatMode by mutableStateOf(LivePrefs.superChatMode)
        private set
    var entryHints by mutableStateOf(LivePrefs.entryHints)
        private set

    /** 换画质、线路后要提示一句，等新地址到了再说 */
    private var streamTip: (() -> String?)? = null

    val myMid: Long get() = session.mid
    val roomUrl: String get() = "https://live.bilibili.com/${vm.realRoomId}"

    fun text(id: Int, vararg args: Any): String = context.getString(id, *args)
    fun show(message: String, durationMs: Long = 3_000L) = messages.show(message, durationMs = durationMs)

    fun open(sheet: LiveSheet) {
        if (sheet !in sheets) sheets.add(sheet)
    }

    fun close(sheet: LiveSheet) {
        sheets.remove(sheet)
    }

    // ---------- 聊天 ----------

    fun browseChat(browsing: Boolean) {
        if (browsing == (browsingFrom != null)) return
        browsingFrom = if (browsing) vm.chat.lastOrNull()?.id ?: 0L else null
        vm.browsingChat = browsing
    }

    fun draft(): CommentDraftState = LiveDrafts.of(myMid, vm.realRoomId)

    /** 接口说成功、但一直没出现的弹幕：原文放回输入框 */
    fun onSwallowed(content: String) {
        val draft = draft()
        if (draft.isEmpty) draft.field = TextFieldValue(content, TextRange(content.length))
        composeError = text(R.string.live_send_swallowed)
        show(text(R.string.live_send_swallowed), durationMs = 6_000L)
    }

    /** 点聊天里的一条回复它：有输入栏时直接用，全屏和电视上打开发弹幕的弹层 */
    fun replyTo(danmaku: DanmakuEvent, inPage: Boolean) = gate.withLogin {
        reply = LiveReplyTarget(danmaku.mid, danmaku.username, danmaku.id)
        if (!inPage) open(LiveSheet.Compose)
    }

    fun like() = gate.withLogin { vm.tapLike() }

    // ---------- 主播、分享 ----------

    fun openUser(mid: Long) {
        if (mid <= 0L) return
        sheets.clear()
        nav.navigate(SpaceRoute(mid)) { launchSingleTop = true }
    }

    /** 从赛程里点进另一场的直播间 */
    fun openRoom(roomId: Int) {
        sheets.clear()
        if (roomId > 0 && roomId != vm.realRoomId) nav.navigate(LivePlayerRoute(roomId))
    }

    fun follow() = gate.run(success = text(R.string.live_follow_done)) { vm.changeFollowing(true) }

    fun unfollow() = gate.run(success = text(R.string.live_unfollow_done)) { vm.changeFollowing(false) }

    fun copy(content: String) {
        context.copyText(content)
        show(text(R.string.common_copied))
    }

    fun share() = shareVideo(context, vm.title, roomUrl)

    // ---------- 屏蔽、举报 ----------

    fun shieldUser(user: LiveShieldUser, shielded: Boolean) = gate.run(
        success = text(if (shielded) R.string.live_shield_added else R.string.live_shield_removed),
    ) { vm.setUserShielded(it, user, shielded) }

    fun report(sheet: LiveSheet, reason: LiveReportReason) = gate.run(
        success = text(R.string.live_report_done),
    ) { account ->
        when (sheet) {
            is LiveSheet.ReportDanmaku -> vm.reportDanmaku(account, sheet.danmaku, reason)
            is LiveSheet.ReportSuperChat -> vm.reportSuperChat(account, sheet.superChat, reason)
            else -> Unit
        }
    }

    // ---------- 播放设置 ----------

    val lineLabel: String get() = text(R.string.live_player_line_label, vm.currentLineIndex + 1)
    val qualityLabel: String?
        get() = vm.playInfo?.qualities?.firstOrNull { it.first == vm.currentQn }?.second
            ?: LiveQuality.name(vm.currentQn)

    fun switchQuality(qn: Int) {
        if (vm.loading || qn == vm.currentQn) return
        streamTip = { qualityLabel?.let { text(R.string.live_player_switched_quality, it) } }
        vm.switchQuality(qn)
    }

    fun switchLine(index: Int) {
        if (vm.loading || index == vm.currentLineIndex) return
        streamTip = { text(R.string.live_player_switched_line, lineLabel) }
        vm.switchLine(index)
    }

    /** 电视左右键：换到前一条或后一条线路，到头后回到另一端 */
    fun stepLine(step: Int) {
        val count = vm.playInfo?.lines?.size ?: 0
        if (count > 1) switchLine((vm.currentLineIndex + step + count) % count)
    }

    fun setAudioOnly(enabled: Boolean) {
        if (vm.loading) return
        streamTip = { text(if (enabled) R.string.live_audio_only_done else R.string.live_video_back) }
        vm.playAudioOnly(enabled)
    }

    fun onStreamChanged() {
        streamTip?.invoke()?.let { show(it) }
        streamTip = null
    }

    fun onStreamFailed(message: String) {
        streamTip = null
        show(message, durationMs = 5_000L)
    }

    fun changeMinLevel(level: Int) {
        minLevel = level
        PreferenceWrites.enqueueLatest("live-danmaku-filter-level") { Prefs.defaultLiveDanmakuFilterLevel = level }
    }

    fun changeSuperChatMode(mode: LiveSuperChatMode) {
        superChatMode = mode
        PreferenceWrites.enqueueLatest("live-super-chat-mode") { LivePrefs.superChatMode = mode }
    }

    fun changeEntryHints(enabled: Boolean) {
        entryHints = enabled
        PreferenceWrites.enqueueLatest("live-entry-hints") { LivePrefs.entryHints = enabled }
    }

    /** 换到另一个直播间，只清掉属于上一个房间的东西 */
    fun onRoomChanged() {
        reply = null
        composeError = null
        streamTip = null
        browseChat(false)
        sheets.clear()
    }
}

/** 把一次性提示接到底部提示上。 */
@Composable
internal fun LiveRoomTips(ui: LiveRoomUi) {
    val vm = ui.vm
    LaunchedEffect(vm.streamVersion) { ui.onStreamChanged() }
    LaunchedEffect(ui) { vm.tips.collect { ui.onStreamFailed(it) } }
    LaunchedEffect(ui) { vm.swallowed.collect { ui.onSwallowed(it) } }
}

/** 当前时间，Unix 秒。[everySeconds] 为 0 时不走。 */
@Composable
internal fun rememberNowSeconds(everySeconds: Int): State<Long> =
    produceState(System.currentTimeMillis() / 1000L, everySeconds) {
        value = System.currentTimeMillis() / 1000L
        while (everySeconds > 0) {
            delay(everySeconds * 1000L)
            value = System.currentTimeMillis() / 1000L
        }
    }

/** “刚刚开播”“已播 2 小时 5 分”；没开播时为空 */
@Composable
internal fun liveDuration(startTime: Long, living: Boolean): String {
    if (!living || startTime <= 0L) return ""
    val now by rememberNowSeconds(60)
    val minutes = ((now - startTime) / 60L).coerceAtLeast(0L).toInt()
    val hours = minutes / 60
    return when {
        minutes < 1 -> stringResource(R.string.live_just_started)
        hours == 0 -> stringResource(R.string.live_on_minutes, minutes)
        minutes % 60 == 0 -> stringResource(R.string.live_on_hours, hours)
        else -> stringResource(R.string.live_on_hours_minutes, hours, minutes % 60)
    }
}

private val responseCode = Regex("""Response code: (\d+)""")

/** 播放失败的原因 */
@Composable
internal fun livePlaybackError(error: Throwable): String {
    val code = generateSequence(error) { it.cause }
        .take(8)
        .firstNotNullOfOrNull { cause -> cause.message?.let { responseCode.find(it) } }
        ?.groupValues?.get(1)?.toIntOrNull()
    return when (code) {
        403 -> stringResource(R.string.live_error_forbidden)
        412 -> stringResource(R.string.live_error_rejected)
        429 -> stringResource(R.string.live_error_busy)
        else -> stringResource(R.string.live_player_play_failed)
    }
}

/** 房间资料读不到的原因 */
@Composable
internal fun liveLoadError(error: Throwable): String = stringResource(R.string.live_player_load_failed, error.userMessage())
