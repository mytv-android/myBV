package com.github.mytv.bv.ui.feature.live

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.CinemaScrim
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.focus.BvKey
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.toBvKey
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.message.focusSoon
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.util.LiveSuperChatMode
import com.github.mytv.bv.viewmodel.live.LiveHomeViewModel
import dev.aaa1115910.biliapi.http.entity.live.LiveRoomItem
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel

/** 进房后先把标题和按键提示亮一会儿 */
private const val PEEK_MS = 6_000L
private const val CONTROLS_HIDE_MS = 6_000L

private enum class TvLayer { None, Controls, Channels }

/**
 * 记住这次按下是不是由画面处理的：打开面板后焦点已经换了地方，同一次按住的重复和抬起不能漏给新焦点。
 */
private class TvPress {
    private var owned: BvKey? = null

    /**
     * @param onDown 按下时处理，返回 false 表示不归画面管
     * @param onUp 按下归画面管、又没变成长按时，抬起才触发
     */
    fun handle(
        event: KeyEvent,
        onDown: (BvKey) -> Boolean,
        onUp: (BvKey) -> Unit,
        onLongCenter: () -> Boolean,
    ): Boolean {
        val pressed = event.toBvKey() ?: return false
        val key = if (pressed == BvKey.CenterLong) BvKey.Center else pressed
        if (event.type == KeyEventType.KeyDown) {
            if (pressed == BvKey.CenterLong) {
                if (!onLongCenter()) return false
                owned = null
                return true
            }
            if (event.nativeKeyEvent.repeatCount > 0) return owned == key
            owned = null
            if (!onDown(key)) return false
            owned = key
            return true
        }
        if (event.type != KeyEventType.KeyUp || owned != key) return false
        owned = null
        onUp(key)
        return true
    }
}

/**
 * 电视直播间：左右换线路，上键换台，下键或确认键显示控件，长按确认键打开菜单。
 *
 * @param onSwitchRoom 换到另一个直播间，参数是房间号
 */
@Composable
internal fun LiveTvRoom(
    ui: LiveRoomUi,
    playback: LivePlayback,
    onSwitchRoom: (Int) -> Unit,
    onRetry: () -> Unit,
    onExit: () -> Unit,
) {
    val vm = ui.vm
    val home: LiveHomeViewModel = koinViewModel()
    val login = ui.gate.isLoggedIn
    var layer by remember { mutableStateOf(TvLayer.None) }
    var peek by remember { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }
    var tipFocused by remember { mutableStateOf(false) }
    val press = remember { TvPress() }
    val root = remember { FocusRequester() }
    val tip = remember { FocusRequester() }
    val firstChip = remember { FocusRequester() }
    val idle = layer == TvLayer.None && ui.sheets.isEmpty()
    // 画面中央有按钮要点：没加载出来、没开播、放不了
    val blocked = vm.error != null ||
        (vm.roomInfo != null && !vm.loading && (!vm.playing || playback.error != null))
    val channels = tvChannels(home)

    LaunchedEffect(login) { home.ensureFollowing(login) }
    LaunchedEffect(vm.realRoomId) {
        peek = true
        delay(PEEK_MS)
        peek = false
    }
    LaunchedEffect(idle, blocked) {
        if (idle && !(blocked && tip.focusSoon())) root.focusSoon()
    }
    LaunchedEffect(layer, touched, ui.sheets.isEmpty()) {
        if (layer != TvLayer.Controls) return@LaunchedEffect
        if (touched == 0) firstChip.focusSoon()
        if (!ui.sheets.isEmpty()) return@LaunchedEffect
        delay(CONTROLS_HIDE_MS)
        layer = TvLayer.None
    }
    BackHandler(enabled = layer != TvLayer.None) { layer = TvLayer.None }

    val oneLine = stringResource(R.string.live_tv_one_line)
    val stepLine: (Int) -> Unit = { step ->
        if ((vm.playInfo?.lines?.size ?: 0) > 1) ui.stepLine(step) else ui.show(oneLine)
    }
    val stepRoom: (Int) -> Unit = { step ->
        val at = channels.indexOfFirst { ui.isWatching(it) }
        val next = if (at < 0) channels.firstOrNull() else channels[(at + step + channels.size) % channels.size]
        if (next == null || ui.isWatching(next)) layer = TvLayer.Channels else onSwitchRoom(next.roomId)
    }
    val showControls: () -> Unit = {
        touched = 0
        layer = TvLayer.Controls
    }
    val onDown: (BvKey) -> Boolean = down@{ key ->
        touched++
        when (key) {
            BvKey.Back -> return@down false
            BvKey.Menu -> ui.open(LiveSheet.TvMenu)
            BvKey.ChannelUp -> stepRoom(-1)
            BvKey.ChannelDown -> stepRoom(1)
            BvKey.PlayPause -> if (playback.playing) playback.pause() else vm.refreshStream()
            else -> when (layer) {
                TvLayer.Channels -> {
                    if (key != BvKey.Left) return@down false
                    layer = TvLayer.None
                }

                TvLayer.Controls -> {
                    if (key != BvKey.Up && key != BvKey.Down) return@down false
                    if (key == BvKey.Up) layer = TvLayer.None
                }

                TvLayer.None -> when (key) {
                    BvKey.Up -> layer = TvLayer.Channels
                    BvKey.Down -> showControls()
                    // 焦点在中央的按钮上时，左右和确认归按钮
                    BvKey.Left, BvKey.Rewind -> if (tipFocused) return@down false else stepLine(-1)
                    BvKey.Right, BvKey.FastForward -> if (tipFocused) return@down false else stepLine(1)
                    // 要等抬起才知道是不是长按
                    else -> if (tipFocused) return@down false
                }
            }
        }
        true
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                press.handle(
                    event,
                    onDown = onDown,
                    onUp = { key -> if (key == BvKey.Center && layer == TvLayer.None) showControls() },
                    onLongCenter = {
                        val open = layer == TvLayer.None
                        if (open) ui.open(LiveSheet.TvMenu)
                        open
                    },
                )
            }
            .focusRequester(root)
            .focusable()
    ) {
        LiveVideo(ui, playback, Modifier.fillMaxSize())
        AnimatedVisibility(
            visible = layer == TvLayer.Controls || (peek && layer == TvLayer.None),
            modifier = Modifier.matchParentSize(),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(Modifier.fillMaxSize()) {
                CinemaScrim(Modifier.fillMaxSize())
                TvRoomHeader(ui, Modifier.align(Alignment.TopStart))
            }
        }
        if (ui.superChatMode != LiveSuperChatMode.Hidden) {
            LivePinnedSuperChat(
                ui,
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 48.dp, bottom = if (layer == TvLayer.Controls) 84.dp else 27.dp)
                    .width(420.dp)
                    // 遥控器从菜单的“醒目留言”里选，这里不抢焦点
                    .focusProperties { canFocus = false },
            )
        }
        AnimatedVisibility(
            visible = layer == TvLayer.Controls,
            modifier = Modifier.align(Alignment.BottomStart),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            TvRoomChips(ui, firstChip)
        }
        if (playback.paused && !blocked && !vm.loading) {
            Icon(
                painterResource(R.drawable.ic_pause_24),
                contentDescription = stringResource(R.string.live_pause),
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = .45f))
                    .padding(18.dp)
                    .size(40.dp),
                tint = Color.White,
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .onFocusChanged { tipFocused = it.hasFocus }
                // 换台列表和控件打开时，方向键不会跑到中央的按钮上
                .focusProperties { canFocus = layer == TvLayer.None }
        ) {
            LiveStageTips(ui, playback, onRetry, onExit, buttonModifier = Modifier.focusRequester(tip))
        }
        AnimatedVisibility(
            visible = layer == TvLayer.Channels,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
        ) {
            TvChannelPanel(
                ui = ui,
                home = home,
                channels = channels,
                onPick = { room ->
                    layer = TvLayer.None
                    if (!ui.isWatching(room)) onSwitchRoom(room.roomId)
                },
            )
        }
        if (peek && idle && !blocked) {
            BvTvHints(stringResource(R.string.live_tv_hint_channels), stringResource(R.string.live_tv_hint_menu))
        }
    }
}

/** 关注里正在播的人；一个都没有时用推荐的直播间，纯净模式除外 */
@Composable
private fun tvChannels(home: LiveHomeViewModel): List<LiveRoomItem> {
    val pure = LocalPureMode.current.enabled
    return home.followingList
        .ifEmpty { if (pure) emptyList<LiveRoomItem>() else home.recommendList }
        .filter { it.roomId > 0 }
        .distinctBy { it.roomId }
}

private fun LiveRoomUi.isWatching(room: LiveRoomItem): Boolean =
    room.roomId == vm.realRoomId || (room.uid > 0L && room.uid == vm.anchorId)

@Composable
private fun TvRoomHeader(ui: LiveRoomUi, modifier: Modifier = Modifier) {
    val vm = ui.vm
    if (vm.roomInfo == null) return
    Row(
        modifier.padding(start = 48.dp, top = 27.dp, end = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvAvatar(vm.anchorFace, size = 44.dp, fallbackText = vm.anchorName)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                vm.title,
                style = BvType.Title,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(vm.anchorName, vm.areaName, vm.watchedText).filter { it.isNotBlank() }.joinToString(" · "),
                style = BvType.Label,
                color = Color.White.copy(alpha = .75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TvRoomChips(ui: LiveRoomUi, first: FocusRequester) {
    val vm = ui.vm
    val hidden = ui.superChatMode == LiveSuperChatMode.Hidden
    Row(
        Modifier
            .padding(start = 48.dp, end = 48.dp, bottom = 27.dp)
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StageChip(
            stringResource(if (ui.danmakuOn) R.string.live_player_danmaku_on else R.string.live_player_danmaku_off),
            Modifier.focusRequester(first),
        ) { ui.danmakuOn = !ui.danmakuOn }
        StageChip(stringResource(if (hidden) R.string.live_super_chat_off else R.string.live_super_chat_on)) {
            ui.changeSuperChatMode(if (hidden) LiveSuperChatMode.WhileValid else LiveSuperChatMode.Hidden)
        }
        if (vm.living) {
            StageChip(ui.qualityLabel ?: stringResource(R.string.live_quality_unknown)) { ui.open(LiveSheet.Settings) }
            StageChip(ui.lineLabel) { ui.open(LiveSheet.Settings) }
            StageChip(stringResource(R.string.live_player_refresh)) { vm.refreshStream() }
        }
        StageChip(stringResource(R.string.live_send_title)) { ui.gate.withLogin { ui.open(LiveSheet.Compose) } }
        StageChip(stringResource(R.string.live_controls_more)) { ui.open(LiveSheet.TvMenu) }
    }
}

/** 右侧的换台列表，打开时焦点在正在看的那一个上 */
@Composable
private fun TvChannelPanel(
    ui: LiveRoomUi,
    home: LiveHomeViewModel,
    channels: List<LiveRoomItem>,
    onPick: (LiveRoomItem) -> Unit,
) {
    val login = ui.gate.isLoggedIn
    val pure = LocalPureMode.current.enabled
    val requester = remember { FocusRequester() }
    val loading = home.followingLoading || home.recommendLoading
    // 每次打开都重新看谁在播；没有关注的人在播时拿推荐的来换
    LaunchedEffect(Unit) { home.refreshFollowing(login) }
    LaunchedEffect(home.followingLoading, home.followingList.isEmpty()) {
        if (!home.followingLoading && home.followingList.isEmpty() && !pure) home.ensureRecommend()
    }
    // 列表是空的时候，焦点给“重试”
    LaunchedEffect(channels.isEmpty(), loading) { if (channels.isEmpty() && !loading) requester.focusSoon() }

    Column(
        Modifier
            .width(300.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 16.dp, end = 16.dp, top = 27.dp)
            .focusRequester(requester)
            .focusGroup(),
    ) {
        BvOverlayHeader(
            stringResource(R.string.live_tv_channels),
            subtitle = when {
                home.followingList.isNotEmpty() ->
                    stringResource(R.string.live_tv_channels_following, home.followingList.size)

                channels.isNotEmpty() -> stringResource(R.string.live_tv_channels_recommend)
                else -> null
            },
        )
        when {
            channels.isEmpty() && loading -> FullPageLoading(Modifier.weight(1f))
            channels.isEmpty() -> PageMessage(
                stringResource(R.string.live_tv_channels_empty),
                Modifier.weight(1f),
                onRetry = {
                    if (login) home.refreshFollowing(true) else if (!pure) home.refreshRecommend()
                },
            )

            else -> {
                val at = channels.indexOfFirst { ui.isWatching(it) }.coerceAtLeast(0)
                val state = rememberLazyListState(initialFirstVisibleItemIndex = at)
                val current = remember { FocusRequester() }
                LaunchedEffect(home.followingList.isEmpty()) { current.focusSoon() }
                TvColumnPivot {
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        state = state,
                        contentPadding = PaddingValues(bottom = 27.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(channels, key = { _, room -> room.roomId }) { index, room ->
                            TvChannelRow(
                                room = room,
                                watching = ui.isWatching(room),
                                modifier = if (index == at) Modifier.focusRequester(current) else Modifier,
                                onClick = { onPick(room) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvChannelRow(room: LiveRoomItem, watching: Boolean, modifier: Modifier, onClick: () -> Unit) {
    BvListItem(
        title = room.uname,
        subtitle = room.title,
        modifier = modifier,
        selected = watching,
        onClick = onClick,
        contentPadding = PaddingValues(8.dp),
        focusScale = 1.03f,
        leading = {
            AsyncImage(
                model = room.cover.ifBlank { room.userCover.ifBlank { room.keyframe } },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(82.dp, 46.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )
        },
        trailing = if (watching) {
            {
                Text(
                    stringResource(R.string.live_tv_channel_current),
                    style = BvType.Label,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        } else null,
    )
}
