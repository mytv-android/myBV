package com.github.mytv.bv.ui.feature.message

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil.compose.AsyncImage
import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.message.ChatContent
import dev.aaa1115910.biliapi.entity.message.ChatMessage
import dev.aaa1115910.biliapi.entity.message.NoticeLink
import dev.aaa1115910.biliapi.repositories.MessageRepository
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.CommentTarget
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.plainRichText
import com.github.mytv.bv.ui.designsystem.component.plainTargets
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.comment.BvLinkOpener
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.viewmodel.message.ChatViewModel
import org.koin.compose.koinInject
import java.util.UUID

private val MineShape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
private val OtherShape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)

/** 一条消息：自己的靠右、主题色，对方的靠左。撤回和系统提示是居中的灰字。 */
@Composable
internal fun ChatMessageItem(
    message: ChatMessage,
    mine: Boolean,
    emotes: Map<String, String>,
    links: BvLinkOpener,
    onShowPicture: (ChatContent.Image) -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val content = message.content
    if (message.recalled) {
        CenterNote(stringResource(if (mine) R.string.message_recalled_mine else R.string.message_recalled_other))
        return
    }
    if (content is ChatContent.Tip) {
        CenterNote(content.text)
        return
    }
    val scheme = MaterialTheme.colorScheme
    val isTv = LocalDeviceProfile.current.isTv
    val shape = if (mine) MineShape else OtherShape
    // 图片和卡片没有主题色底
    val onPrimary = mine && content is ChatContent.Text
    val onClick: () -> Unit = {
        val target = content.openLinks().singleOrNull()
        when {
            content is ChatContent.Image -> onShowPicture(content)
            // 触屏直接点正文里的链接，点气泡空白处不做事
            content is ChatContent.Text -> if (isTv) onMenu()
            target != null -> links.open(target.url)
            else -> onMenu()
        }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(
            Modifier.fillMaxWidth(.76f),
            contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                modifier
                    .messageItem(onClick = onClick, onLongClick = onMenu, corner = 20.dp, shape = shape)
                    .background(if (onPrimary) scheme.primary else scheme.surfaceContainerHighest)
            ) {
                when (content) {
                    is ChatContent.Text -> RichText(
                        text = content.text,
                        emotes = emotes,
                        links = links,
                        onPrimary = onPrimary,
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                    )

                    is ChatContent.Image -> ImageBubble(content)
                    is ChatContent.Card -> CardBubble(content)
                    is ChatContent.Notify -> NotifyBubble(content, links)
                    is ChatContent.Tip, ChatContent.Unsupported -> Text(
                        stringResource(R.string.message_unsupported),
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        style = BvType.Body,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 消息里能打开的链接 */
private fun ChatContent.openLinks(): List<NoticeLink> {
    fun inText(text: String) =
        plainTargets(text).filterIsInstance<CommentTarget.Link>().map { NoticeLink(it.label, it.url) }
    return when (this) {
        is ChatContent.Text -> inText(text)
        is ChatContent.Card -> if (url.isBlank()) emptyList() else listOf(NoticeLink(title.ifBlank { label }, url))
        is ChatContent.Notify -> (links + inText(text)).distinctBy { it.url }
        else -> emptyList()
    }
}

/** 能复制的文字，没有时为空 */
private fun ChatContent.copyableText(): String = when (this) {
    is ChatContent.Text -> text
    is ChatContent.Notify -> listOf(title, text).filter { it.isNotBlank() }.joinToString("\n")
    is ChatContent.Card -> listOf(title, url).filter { it.isNotBlank() }.joinToString("\n")
    else -> ""
}

@Composable
private fun RichText(
    text: String,
    emotes: Map<String, String>,
    links: BvLinkOpener,
    onPrimary: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isTv = LocalDeviceProfile.current.isTv
    val linkStyle = SpanStyle(
        color = if (onPrimary) scheme.onPrimary else scheme.primary,
        textDecoration = TextDecoration.Underline,
    )
    val used = remember(text, emotes) { emotes.filterKeys { it.isNotEmpty() && it in text } }
    val openLink: (CommentTarget) -> Unit = { target ->
        if (target is CommentTarget.Link) links.open(target.url)
    }
    val rich = remember(text, used, linkStyle, links, isTv) {
        // 电视焦点进不了正文，链接放在确认键菜单里
        plainRichText(text, used.keys, linkStyle, openLink.takeIf { !isTv })
    }
    val inline = remember(used) {
        used.mapValues { (label, url) ->
            InlineTextContent(Placeholder(1.6.em, 1.6.em, PlaceholderVerticalAlign.TextCenter)) {
                AsyncImage(model = url, contentDescription = label)
            }
        }
    }
    Text(
        rich,
        modifier = modifier,
        style = BvType.Body,
        color = if (onPrimary) scheme.onPrimary else scheme.onSurface,
        inlineContent = inline,
    )
}

@Composable
private fun ImageBubble(image: ChatContent.Image) {
    // 长图、宽图都裁成合适的比例，点开看完整的
    val ratio = if (image.width > 0 && image.height > 0) image.width.toFloat() / image.height else 1f
    AsyncImage(
        model = image.url,
        contentDescription = stringResource(R.string.message_picture),
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .widthIn(max = 220.dp)
            .fillMaxWidth()
            .aspectRatio(ratio.coerceIn(.6f, 2.4f)),
    )
}

@Composable
private fun CardBubble(card: ChatContent.Card) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.widthIn(max = 260.dp).fillMaxWidth()) {
        if (card.cover.isNotBlank()) {
            AsyncImage(
                model = card.cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(scheme.surfaceContainerHigh),
            )
        }
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (card.label.isNotBlank()) Text(card.label, style = BvType.Meta, color = scheme.primary)
            Text(
                card.title,
                style = BvType.BodyBold,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (card.desc.isNotBlank()) {
                Text(
                    card.desc,
                    style = BvType.Label,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun NotifyBubble(notify: ChatContent.Notify, links: BvLinkOpener) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.padding(horizontal = 15.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (notify.title.isNotBlank()) Text(notify.title, style = BvType.BodyBold, color = scheme.onSurface)
        if (notify.text.isNotBlank()) RichText(notify.text, emptyMap(), links, onPrimary = false)
        notify.details.forEach { (label, value) ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (label.isNotBlank()) Text(label, style = BvType.Small, color = scheme.onSurfaceVariant)
                Text(value, style = BvType.Small, color = scheme.onSurface)
            }
        }
        if (!LocalDeviceProfile.current.isTv) {
            notify.links.distinctBy { it.url }.forEach { link ->
                BvButton(link.text, onClick = { links.open(link.url) }, style = BvButtonStyle.Tonal)
            }
        }
    }
}

/** 单条消息的操作菜单和撤回确认。 */
@Stable
internal class MessageMenuState {
    var open by mutableStateOf<ChatMessage?>(null)
    var recalling by mutableStateOf<ChatMessage?>(null)
}

@Composable
internal fun MessageMenuHost(
    state: MessageMenuState,
    vm: ChatViewModel,
    links: BvLinkOpener,
    onShowPictures: (List<Picture>, Int) -> Unit,
) {
    val context = LocalContext.current
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val repository: MessageRepository = koinInject()
    val isTv = LocalDeviceProfile.current.isTv
    val copied = stringResource(R.string.common_copied)
    val recalled = stringResource(R.string.message_recall_done)
    val tooLate = stringResource(R.string.message_recall_late)

    state.open?.let { message ->
        val content = message.content
        val text = content.copyableText()
        val actions = mutableListOf<BvAction>()
        if (content is ChatContent.Image) {
            actions += BvAction(stringResource(R.string.message_view_picture), R.drawable.ic_image_24) {
                onShowPictures(
                    listOf(Picture(content.url, content.width, content.height, UUID.randomUUID().toString())), 0
                )
            }
        }
        content.openLinks().take(6).forEach { link ->
            actions += BvAction(stringResource(R.string.message_open_link, link.text), R.drawable.ic_link_24) {
                links.open(link.url)
            }
        }
        if (!isTv && text.isNotBlank()) {
            actions += BvAction(stringResource(R.string.message_copy), R.drawable.ic_content_copy_24) {
                context.copyText(text)
                messages.show(copied)
            }
        }
        if (message.senderMid == vm.myMid && message.canRecall()) {
            actions += BvAction(stringResource(R.string.message_recall), R.drawable.ic_undo_24, danger = true) {
                state.recalling = message
            }
        }
        if (actions.isEmpty()) {
            // 没有能做的事就不弹空菜单
            SideEffect { state.open = null }
        } else {
            BvActionMenu(actions = actions, onDismiss = { state.open = null })
        }
    }
    state.recalling?.let { message ->
        val talkerId = vm.talkerId
        BvConfirmDialog(
            title = stringResource(R.string.message_recall_title),
            text = stringResource(R.string.message_recall_text),
            confirmText = stringResource(R.string.message_recall),
            onConfirm = {
                if (message.canRecall()) {
                    gate.run(success = recalled, onResult = { if (it == null) vm.onRecalled(message.key) }) { account ->
                        repository.recall(account, talkerId, message)
                    }
                } else {
                    messages.show(tooLate)
                }
            },
            onDismiss = { state.recalling = null },
        )
    }
}

private fun ChatMessage.canRecall(): Boolean = key > 0L && !recalled &&
    System.currentTimeMillis() / 1000 - time < MessageRepository.RECALL_WINDOW_SECONDS
