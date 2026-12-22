package com.github.mytv.bv.ui.feature.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.LiveSuperChatMode
import com.github.mytv.bv.viewmodel.live.LiveChatItem
import com.github.mytv.bv.viewmodel.live.LiveNoticeKind
import dev.aaa1115910.biliapi.entity.live.LiveEmote
import dev.aaa1115910.biliapi.http.entity.live.DanmakuEvent
import dev.aaa1115910.biliapi.http.entity.live.InteractType
import kotlinx.coroutines.delay

/** 断线超过这么久才提示，网络抖一下不打扰 */
private const val RECONNECT_TIP_DELAY_MS = 5_000L

/** 文字里夹的小表情，形如 `[dog]` */
private val emoteRegex = Regex("""\[[^\[\]]+]""")

/**
 * 聊天：最新的在最下面，跟着往上走；用户往上翻时停住，底部显示有几条新消息。
 * 点一条弹幕打开它的菜单（看主页、回复、复制、屏蔽、举报）。
 */
@Composable
internal fun LiveChatList(ui: LiveRoomUi, modifier: Modifier = Modifier) {
    val vm = ui.vm
    val state = ui.chatList
    val rows by remember(vm) { derivedStateOf { vm.chat.asReversed() } }
    val newestId = rows.firstOrNull()?.id
    val browsing = ui.browsingFrom != null

    // 新的一条插在最前面，不主动滚的话列表会停在原来那条上
    val follow = remember { LongArray(1) }
    SideEffect {
        if (newestId == null || follow[0] == newestId) return@SideEffect
        follow[0] = newestId
        if (!browsing) state.requestScrollToItem(0)
    }
    LaunchedEffect(ui) {
        // canScrollBackward 为 false 就是停在最新处
        snapshotFlow { state.isScrollInProgress to state.canScrollBackward }.collect { (scrolling, away) ->
            if (!away) ui.browseChat(false) else if (scrolling) ui.browseChat(true)
        }
    }

    Column(modifier) {
        if (ui.superChatMode != LiveSuperChatMode.Hidden) {
            LivePinnedSuperChat(ui, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (rows.isEmpty()) {
                PageMessage(stringResource(R.string.live_chat_empty))
            } else {
                TvColumnPivot {
                    LazyColumn(
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                        reverseLayout = true,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        items(rows, key = { it.id }, contentType = { it::class }) { item ->
                            LiveChatRow(item, onClick = { ui.open(LiveSheet.DanmakuMenu(it)) })
                        }
                    }
                }
            }
            LiveNewMessages(ui, Modifier.align(Alignment.BottomCenter))
        }
        if (ui.entryHints) LiveEntryLine(ui)
        LiveReconnectTip(ui)
    }
}

/** 单独一个组合：数字变化时不带着整个列表重组 */
@Composable
private fun LiveNewMessages(ui: LiveRoomUi, modifier: Modifier = Modifier) {
    val count by remember(ui) {
        derivedStateOf {
            val from = ui.browsingFrom ?: return@derivedStateOf 0
            ui.vm.chat.count { it.id > from && it is LiveChatItem.Message }
        }
    }
    AnimatedVisibility(count > 0, modifier = modifier.padding(bottom = 8.dp), enter = fadeIn(), exit = fadeOut()) {
        BvButton(
            text = stringResource(R.string.live_new_messages, count.coerceAtLeast(1)),
            onClick = {
                ui.browseChat(false)
                ui.chatList.requestScrollToItem(0)
            },
            style = BvButtonStyle.Tonal,
            icon = painterResource(R.drawable.ic_keyboard_arrow_down_24),
            height = 34.dp,
            horizontalPadding = 14.dp,
            textStyle = BvType.Label,
        )
    }
}

/** 一直占着一行，不让聊天列表因为有人进来上下跳 */
@Composable
private fun LiveEntryLine(ui: LiveRoomUi) {
    val hint = ui.vm.entryHint
    Text(
        if (hint == null) "" else stringResource(R.string.live_entered, hint.name),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        style = BvType.Label,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun LiveReconnectTip(ui: LiveRoomUi) {
    val broken = ui.vm.roomInfo != null && !ui.vm.chatConnected
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(broken) {
        if (broken) delay(RECONNECT_TIP_DELAY_MS)
        shown = broken
    }
    if (!shown) return
    Text(
        stringResource(R.string.live_chat_reconnecting),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        style = BvType.Label,
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun LiveChatRow(item: LiveChatItem, onClick: (DanmakuEvent) -> Unit) {
    when (item) {
        is LiveChatItem.Message -> LiveMessageRow(item) { onClick(item.danmaku) }
        is LiveChatItem.Interaction -> LiveNoteRow(
            stringResource(
                if (item.type == InteractType.Share) R.string.live_shared else R.string.live_followed,
                item.name,
            )
        )

        is LiveChatItem.Guard -> {
            val guard = stringResource(
                when (item.level) {
                    1 -> R.string.live_guard_1
                    2 -> R.string.live_guard_2
                    else -> R.string.live_guard_3
                }
            )
            LiveNoteRow(
                if (item.count > 1) stringResource(R.string.live_guard_bought_count, item.name, guard, item.count)
                else stringResource(R.string.live_guard_bought, item.name, guard),
                highlight = true,
            )
        }

        is LiveChatItem.Notice -> LiveNoteRow(noticeText(item))
    }
}

@Composable
private fun noticeText(item: LiveChatItem.Notice): String = when (item.kind) {
    LiveNoticeKind.Started -> stringResource(R.string.live_notice_started)
    LiveNoticeKind.Ended -> stringResource(R.string.live_notice_ended)
    LiveNoticeKind.CutOff ->
        if (item.text.isBlank()) stringResource(R.string.live_notice_cut_off)
        else stringResource(R.string.live_notice_cut_off_reason, item.text)

    LiveNoticeKind.TitleChanged -> stringResource(R.string.live_notice_title, item.text)
    LiveNoticeKind.Blocked -> stringResource(
        R.string.live_notice_blocked,
        item.text.ifBlank { stringResource(R.string.live_viewer) },
    )

    LiveNoticeKind.Plain -> item.text
}

@Composable
private fun LiveNoteRow(text: String, highlight: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text,
        modifier = Modifier
            .padding(horizontal = 4.dp, vertical = 3.dp)
            .then(
                if (highlight) Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.tertiaryContainer)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                else Modifier.padding(horizontal = 4.dp)
            ),
        style = BvType.Label,
        color = if (highlight) scheme.onTertiaryContainer else scheme.onSurfaceVariant,
    )
}

@Composable
private fun LiveMessageRow(item: LiveChatItem.Message, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val anchor = stringResource(R.string.live_anchor_badge)
    val admin = stringResource(R.string.live_admin_badge)
    val medal = item.danmaku.medal?.takeIf { it.name.isNotBlank() }?.let {
        stringResource(R.string.live_medal, it.name, it.level)
    }
    val reply = item.danmaku.replyName.takeIf { it.isNotBlank() }?.let { stringResource(R.string.live_reply_prefix, it) }
    val line = remember(item, scheme, anchor, admin, medal, reply) {
        messageLine(item, scheme, anchor, admin, medal, reply)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .bvFocus(scale = 1f, corner = 10.dp)
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(onLongClick = onClick, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(line.text, style = BvType.Small, color = scheme.onSurface, inlineContent = line.inline)
        item.danmaku.sticker?.let { sticker ->
            val ratio = if (sticker.width > 0 && sticker.height > 0) sticker.width.toFloat() / sticker.height else 1f
            AsyncImage(
                model = sticker.url,
                contentDescription = sticker.text,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .height(56.dp)
                    .aspectRatio(ratio.coerceIn(.5f, 3f), matchHeightConstraintsFirst = true),
            )
        }
    }
}

private class MessageLine(val text: AnnotatedString, val inline: Map<String, InlineTextContent>)

private fun messageLine(
    item: LiveChatItem.Message,
    scheme: ColorScheme,
    anchor: String,
    admin: String,
    medal: String?,
    reply: String?,
): MessageLine {
    val danmaku = item.danmaku
    val inline = HashMap<String, InlineTextContent>()
    val text = buildAnnotatedString {
        fun badge(id: String, label: String, container: Color, content: Color) {
            inline[id] = badgeContent(label, container, content)
            appendInlineContent(id, label)
            append(' ')
        }
        when {
            item.isAnchor -> badge("anchor", anchor, scheme.primary, scheme.onPrimary)
            danmaku.isAdmin -> badge("admin", admin, scheme.secondary, scheme.onSecondary)
        }
        if (medal != null) {
            val guard = (danmaku.medal?.guardLevel ?: 0) > 0
            badge(
                "medal", medal,
                if (guard) scheme.tertiaryContainer else scheme.secondaryContainer,
                if (guard) scheme.onTertiaryContainer else scheme.onSecondaryContainer,
            )
        }
        val nameColor = when {
            item.isAnchor -> scheme.primary
            item.isMine -> scheme.tertiary
            else -> scheme.onSurfaceVariant
        }
        withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.SemiBold)) { append(danmaku.username) }
        // 整条是一张图时，图片另起一行
        if (danmaku.sticker != null) return@buildAnnotatedString
        append("  ")
        if (reply != null) withStyle(SpanStyle(color = scheme.primary)) { append(reply) }
        var index = 0
        emoteRegex.findAll(danmaku.content).forEach { match ->
            val emote = danmaku.emotes[match.value] ?: return@forEach
            append(danmaku.content.substring(index, match.range.first))
            inline.getOrPut(match.value) { emoteContent(emote) }
            appendInlineContent(match.value, match.value)
            index = match.range.last + 1
        }
        append(danmaku.content.substring(index))
    }
    return MessageLine(text, inline)
}

private fun emoteContent(emote: LiveEmote) = InlineTextContent(
    Placeholder(width = 20.sp, height = 20.sp, placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter)
) { AsyncImage(model = emote.url, contentDescription = emote.text, modifier = Modifier.fillMaxSize()) }

/** 粉丝牌、主播这类小标签。行内占位要事先给宽度，按字数估。 */
private fun badgeContent(label: String, container: Color, content: Color): InlineTextContent {
    val width = label.sumOf { if (it.code < 0x80) 6.0 else 10.5 } + 9.0
    return InlineTextContent(
        Placeholder(width = width.sp, height = 16.sp, placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter)
    ) {
        Text(
            label,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(5.dp))
                .background(container),
            style = BvType.Badge.copy(fontSize = 10.sp, lineHeight = 16.sp),
            color = content,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
    }
}
