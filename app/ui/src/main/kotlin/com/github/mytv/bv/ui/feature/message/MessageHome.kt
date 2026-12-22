package com.github.mytv.bv.ui.feature.message

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aaa1115910.biliapi.entity.message.ChatSession
import dev.aaa1115910.biliapi.entity.message.NoticeType
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.AvatarShape
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvTvHints
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.comment.rememberBvLinkOpener
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.feature.timeline.SubPagePhone
import com.github.mytv.bv.ui.feature.timeline.SubPageTabletHeader
import com.github.mytv.bv.ui.feature.timeline.SubPageTvTitle
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.bvClickable
import com.github.mytv.bv.viewmodel.message.ChatListViewModel

/**
 * 消息首页：四类通知入口 + 私信会话。
 *
 * @param selected 右栏正打开的那一项（[MessageDetail.key]），单栏时为 null
 * @param focusKey 电视进页面时焦点放在哪一项
 */
@Composable
internal fun MessageHome(
    vm: ChatListViewModel,
    listState: LazyListState,
    selected: String?,
    focusKey: String?,
    onOpen: (MessageDetail) -> Unit,
    onBack: () -> Unit,
    onLogin: () -> Unit,
) {
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val layout = LocalDeviceProfile.current.layout
    val title = stringResource(R.string.message_title)
    val menu = remember { ChatMenuState() }
    var askReadAll by remember { mutableStateOf(false) }
    val readAllDone = stringResource(R.string.message_read_all_done)
    val readAllPartial = stringResource(R.string.message_read_all_partial)

    val actions: @Composable RowScope.() -> Unit = {
        if (vm.loggedIn) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_check_24),
                contentDescription = stringResource(R.string.message_read_all),
                onClick = { askReadAll = true },
            )
        }
    }
    val list: @Composable (PaddingValues) -> Unit = { padding ->
        when {
            !vm.loggedIn -> LoginHint(onLogin)
            layout == DeviceLayout.Tv -> TvColumnPivot {
                MessageHomeList(vm, listState, selected, focusKey, padding, onOpen, menu)
            }

            else -> PullToRefreshBox(
                isRefreshing = vm.refreshing,
                onRefresh = { vm.refresh(byUser = true) },
                modifier = Modifier.fillMaxSize(),
            ) {
                MessageHomeList(vm, listState, selected, focusKey, padding, onOpen, menu)
            }
        }
    }
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    when (layout) {
        DeviceLayout.Phone -> SubPagePhone(title = title, onBack = onBack, actions = actions) { bottom ->
            list(PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = bottom))
        }

        DeviceLayout.Tablet -> Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
        ) {
            SubPageTabletHeader(title = title, onBack = onBack, trailing = actions)
            list(PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp + bottomInset))
        }

        DeviceLayout.Tv -> Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
        ) {
            SubPageTvTitle(title = title, trailing = actions)
            Box(Modifier.fillMaxSize()) {
                list(PaddingValues(start = 40.dp, end = 40.dp, top = 16.dp, bottom = 27.dp))
                if (vm.sessions.isNotEmpty()) BvTvHints(stringResource(R.string.message_hint_menu))
            }
        }
    }

    ChatMenuHost(menu, vm)
    if (askReadAll) {
        BvConfirmDialog(
            title = stringResource(R.string.message_read_all_title),
            text = stringResource(R.string.message_read_all_text),
            confirmText = stringResource(R.string.message_read_all),
            danger = false,
            onConfirm = {
                var result: ChatListViewModel.ReadAllResult? = null
                gate.run(
                    onResult = { error ->
                        val done = result
                        if (error == null && done != null) {
                            done.readChats.forEach(vm::onRead)
                            messages.show(if (done.failed == 0) readAllDone else readAllPartial.format(done.failed))
                        }
                    },
                ) { account -> result = vm.requestReadAll(account) }
            },
            onDismiss = { askReadAll = false },
        )
    }
}

/** 没登录时的整页提示。 */
@Composable
internal fun LoginHint(onLogin: () -> Unit) {
    val requester = remember { FocusRequester() }
    val isTv = LocalDeviceProfile.current.isTv
    if (isTv) LaunchedEffect(Unit) { requester.focusSoon() }
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        Text(
            stringResource(R.string.message_need_login),
            style = BvType.Body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BvButton(
            stringResource(R.string.common_login_confirm),
            onClick = onLogin,
            modifier = Modifier.focusRequester(requester),
        )
    }
}

/** 内容可能还没布局好，最多等几帧。等不到时返回 false。 */
internal suspend fun FocusRequester.focusSoon(): Boolean {
    repeat(10) {
        withFrameNanos { }
        if (tryRequestFocus()) return true
    }
    return false
}

@Composable
private fun MessageHomeList(
    vm: ChatListViewModel,
    listState: LazyListState,
    selected: String?,
    focusKey: String?,
    padding: PaddingValues,
    onOpen: (MessageDetail) -> Unit,
    menu: ChatMenuState,
) {
    val isTv = LocalDeviceProfile.current.isTv
    val requester = remember { FocusRequester() }
    val firstKey = remember { MessageDetail.Notices(NoticeType.Reply).key }
    // 上次点开的会话已经不在了就回到第一个入口
    val target = remember {
        focusKey?.takeIf { key -> key.startsWith("notice-") || vm.sessions.any { it.key == key } } ?: firstKey
    }
    if (isTv) LaunchedEffect(Unit) { requester.focusSoon() }
    listState.LoadMoreEffect { vm.loadMore() }

    fun Modifier.entryFocus(key: String) = if (isTv && key == target) focusRequester(requester) else this

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "entries", contentType = "entries") {
            val unread by vm.unread.collectAsStateWithLifecycle()
            Row(
                Modifier
                    .then(if (isTv) Modifier.widthIn(max = 480.dp) else Modifier)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NoticeType.entries.forEach { type ->
                    val detail = MessageDetail.Notices(type)
                    NoticeEntry(
                        type = type,
                        count = unread.of(type),
                        selected = detail.key == selected,
                        onClick = { onOpen(detail) },
                        modifier = Modifier
                            .weight(1f)
                            .entryFocus(detail.key),
                    )
                }
            }
        }
        item(key = "chatsTitle", contentType = "title") {
            Text(
                stringResource(R.string.message_chats),
                modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 6.dp),
                style = BvType.Label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        itemsIndexed(
            items = vm.sessions,
            key = { _, chat -> "chat-${chat.key}" },
            contentType = { _, _ -> "chat" },
        ) { _, chat ->
            ChatRow(
                chat = chat,
                selected = chat.key == selected,
                onClick = {
                    onOpen(MessageDetail.Chat(chat.talkerId, chat.type, chat.name, chat.avatar, chat.isSystem))
                },
                onLongClick = { menu.open = chat },
                modifier = Modifier.entryFocus(chat.key),
            )
        }
        when {
            vm.error != null -> item(key = "error") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        vm.error?.userMessage().orEmpty(),
                        style = BvType.Small,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    BvButton(stringResource(R.string.ds_retry), onClick = { vm.retry() })
                }
            }

            vm.loading && vm.sessions.isEmpty() -> item(key = "firstLoading") {
                FullPageLoading(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp)
                )
            }

            vm.loading && vm.hasMore -> item(contentType = "loading") { LoadMoreIndicator() }

            vm.sessions.isEmpty() -> item(key = "empty") {
                Text(
                    stringResource(R.string.message_no_chats),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 24.dp),
                    style = BvType.Body,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NoticeEntry(
    type: NoticeType,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val unreadText = stringResource(R.string.message_unread, count)
    Column(
        modifier
            .bvFocus(scale = 1.05f, corner = 20.dp)
            .clip(RoundedCornerShape(20.dp))
            .bvClickable(onClick = onClick)
            .semantics { if (count > 0) stateDescription = unreadText }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (selected) scheme.primary else scheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(type.icon()),
                    contentDescription = null,
                    tint = if (selected) scheme.onPrimary else scheme.onSecondaryContainer,
                )
            }
            UnreadBadge(
                count,
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 6.dp, y = (-4).dp),
            )
        }
        Text(type.label(), style = BvType.Label, color = scheme.onSurface, maxLines = 1)
    }
}

private fun NoticeType.icon(): Int = when (this) {
    NoticeType.Reply -> R.drawable.ic_comment_outlined_24
    NoticeType.At -> R.drawable.ic_alternate_email_24
    NoticeType.Like -> R.drawable.ic_thumb_up_24
    NoticeType.System -> R.drawable.ic_notifications_24
}

@Composable
internal fun NoticeType.label(): String = stringResource(
    when (this) {
        NoticeType.Reply -> R.string.message_reply
        NoticeType.At -> R.string.message_at
        NoticeType.Like -> R.string.message_like
        NoticeType.System -> R.string.message_system
    }
)

@Composable
private fun ChatRow(
    chat: ChatSession,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val content = if (selected) scheme.onSecondaryContainer else scheme.onSurface
    val muted = if (selected) scheme.onSecondaryContainer.copy(alpha = .8f) else scheme.onSurfaceVariant
    Row(
        modifier
            .fillMaxWidth()
            .messageItem(onClick, onLongClick)
            .then(
                when {
                    selected -> Modifier.background(scheme.secondaryContainer)
                    chat.pinned -> Modifier.background(scheme.surfaceContainerLow)
                    else -> Modifier
                }
            )
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvAvatar(chat.avatar, size = 48.dp, fallbackText = chat.name, shape = AvatarShape.Sunny)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    chat.name,
                    modifier = Modifier.weight(1f, fill = false),
                    style = BvType.BodyBold,
                    color = content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (chat.live) {
                    Text(stringResource(R.string.message_live), style = BvType.Badge, color = scheme.primary)
                }
                if (chat.pinned) {
                    Icon(
                        painterResource(R.drawable.ic_push_pin_filled_24),
                        contentDescription = stringResource(R.string.ds_pinned),
                        modifier = Modifier.size(14.dp),
                        tint = muted,
                    )
                }
                if (chat.muted) {
                    Icon(
                        painterResource(R.drawable.ic_notifications_off_24),
                        contentDescription = stringResource(R.string.message_mute),
                        modifier = Modifier.size(14.dp),
                        tint = muted,
                    )
                }
            }
            Text(
                chat.summary,
                style = BvType.Label,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(shortTime(chat.time), style = BvType.Meta, color = muted, maxLines = 1)
            UnreadBadge(chat.unread, muted = chat.muted)
        }
    }
}

/** 会话的操作菜单和删除确认，列表长按、聊天页右上角共用。 */
@Stable
internal class ChatMenuState {
    var open by mutableStateOf<ChatSession?>(null)
    var removing by mutableStateOf<ChatSession?>(null)
}

@Composable
internal fun ChatMenuHost(state: ChatMenuState, vm: ChatListViewModel, onRemoved: (ChatSession) -> Unit = {}) {
    val gate = LocalWriteGate.current
    val links = rememberBvLinkOpener()
    state.open?.let { chat ->
        val markRead = stringResource(R.string.message_mark_read)
        val pin = stringResource(if (chat.pinned) R.string.message_unpin else R.string.message_pin)
        val mute = stringResource(if (chat.muted) R.string.message_unmute else R.string.message_mute)
        val space = stringResource(R.string.message_open_space)
        val remove = stringResource(R.string.message_remove)
        BvActionMenu(
            title = chat.name,
            onDismiss = { state.open = null },
            actions = buildList {
                if (chat.unread > 0) {
                    add(BvAction(markRead, R.drawable.ic_check_24) {
                        gate.run(onResult = { if (it == null) vm.onRead(chat.key) }) { account ->
                            vm.requestRead(account, chat)
                        }
                    })
                }
                add(BvAction(pin, if (chat.pinned) R.drawable.ic_push_pin_filled_24 else R.drawable.ic_push_pin_24) {
                    gate.run(onResult = { if (it == null) vm.onPinned(chat.key, !chat.pinned) }) { account ->
                        vm.requestPin(account, chat, !chat.pinned)
                    }
                })
                add(BvAction(
                    mute, if (chat.muted) R.drawable.ic_notifications_24 else R.drawable.ic_notifications_off_24
                ) {
                    gate.run(onResult = { if (it == null) vm.onMuted(chat.key, !chat.muted) }) { account ->
                        vm.requestMute(account, chat, !chat.muted)
                    }
                })
                if (!chat.isGroup && !chat.isSystem) {
                    add(BvAction(space, R.drawable.ic_person_outlined_24) { links.openUser(chat.talkerId) })
                }
                add(BvAction(remove, R.drawable.ic_delete_24, danger = true) { state.removing = chat })
            },
        )
    }
    state.removing?.let { chat ->
        val removed = stringResource(R.string.message_removed)
        BvConfirmDialog(
            title = stringResource(R.string.message_remove_title, chat.name),
            text = stringResource(R.string.message_remove_text),
            confirmText = stringResource(R.string.ds_delete),
            onConfirm = {
                gate.run(
                    success = removed,
                    onResult = {
                        if (it == null) {
                            vm.onRemoved(chat.key)
                            onRemoved(chat)
                        }
                    },
                ) { account -> vm.requestRemove(account, chat) }
            },
            onDismiss = { state.removing = null },
        )
    }
}
