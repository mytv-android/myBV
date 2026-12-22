package com.github.mytv.bv.ui.feature.message

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.message.Notice
import dev.aaa1115910.biliapi.entity.message.NoticeLink
import dev.aaa1115910.biliapi.entity.message.NoticeType
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.CommentTarget
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.plainRichText
import com.github.mytv.bv.ui.designsystem.component.plainTargets
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.comment.BvLinkOpener
import com.github.mytv.bv.ui.feature.comment.rememberBvLinkOpener
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.feature.video.RepliesSheet
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.message.NoticeViewModel
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/** 一类通知。回复和 @ 点开直接看那一楼，能就地回复；赞和系统通知打开原内容。 */
@Composable
internal fun NoticePane(
    type: NoticeType,
    onBack: (() -> Unit)?,
    onShowPictures: (List<Picture>, Int) -> Unit,
) {
    val vm: NoticeViewModel = koinViewModel()
    val commentVm: CommentViewModel = koinViewModel()
    val scope = rememberCoroutineScope()
    val links = rememberBvLinkOpener()
    val profile = LocalDeviceProfile.current
    val isTv = profile.isTv
    val listState = rememberLazyListState()
    val firstItem = remember { FocusRequester() }
    var thread by remember { mutableStateOf<Notice?>(null) }
    var menu by remember { mutableStateOf<Notice?>(null) }
    var deleting by remember { mutableStateOf<Notice?>(null) }

    LaunchedEffect(type) { vm.open(type) }
    // 刚换过来的第一帧里还是上一类的内容
    val ready = vm.type == type
    val hasItems = ready && vm.items.isNotEmpty()
    if (isTv) LaunchedEffect(hasItems) { if (hasItems) firstItem.focusSoon() }
    listState.LoadMoreEffect { vm.loadMore() }

    fun openThread(notice: Notice) {
        val comment = notice.comment ?: return
        commentVm.commentId = comment.oid
        commentVm.commentType = comment.type
        commentVm.rpid = comment.root
        commentVm.rpCount = 0
        commentVm.replyRootComment = null
        commentVm.replies.clear()
        commentVm.hasMoreReplies = false
        thread = notice
        scope.launch { commentVm.refreshReplies() }
    }

    fun open(notice: Notice) {
        // 只有一个能打开的就直接打开，否则让用户在菜单里选
        val link = notice.contentLink() ?: notice.openLinks().singleOrNull()?.url
        when {
            notice.comment != null -> openThread(notice)
            link != null -> links.open(link)
            else -> menu = notice
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        MessagePaneHeader(title = type.label(), onBack = onBack)
        when {
            !hasItems && ready && vm.error != null ->
                PageMessage(vm.error?.userMessage().orEmpty(), onRetry = { vm.retry() })

            !hasItems && (!ready || vm.loading) -> FullPageLoading()
            !hasItems -> PageMessage(stringResource(R.string.message_notice_empty), onRetry = { vm.refresh() })
            else -> TvColumnPivot {
                val side = if (isTv) 40.dp else 8.dp
                val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                // 收到的赞分「最新」「累计」，只有真有新的才分
                val firstOld = vm.items.indexOfFirst { !it.isNew }.takeIf { vm.items.first().isNew }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = side, end = side, top = 4.dp, bottom = if (isTv) 27.dp else 16.dp + bottom,
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(
                        items = vm.items,
                        key = { _, notice -> notice.id },
                        contentType = { _, _ -> "notice" },
                    ) { index, notice ->
                        Column {
                            if (firstOld != null && index == 0) NoticeSection(R.string.message_like_latest)
                            if (index == firstOld) NoticeSection(R.string.message_like_total)
                            NoticeRow(
                                notice = notice,
                                links = links,
                                onClick = { open(notice) },
                                onLongClick = { menu = notice },
                                modifier = if (index == 0) Modifier.focusRequester(firstItem) else Modifier,
                            )
                        }
                    }
                    when {
                        vm.error != null -> item(key = "error") {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                BvButton(stringResource(R.string.ds_retry), onClick = { vm.retry() })
                            }
                        }

                        vm.loading -> item(contentType = "loading") { LoadMoreIndicator() }
                    }
                }
            }
        }
    }

    thread?.let { notice ->
        RepliesSheet(
            commentVm = commentVm,
            onShowPictures = onShowPictures,
            onDismiss = { thread = null },
            headerTrailing = notice.contentLink()?.let { link ->
                {
                    BvIconButton(
                        icon = painterResource(R.drawable.ic_open_in_new_24),
                        contentDescription = stringResource(R.string.message_open_content),
                        onClick = {
                            thread = null
                            links.open(link)
                        },
                    )
                }
            },
        )
    }
    menu?.let { notice ->
        NoticeMenu(
            notice = notice,
            links = links,
            vm = vm,
            onOpenThread = { openThread(notice) },
            onDelete = { deleting = notice },
            onDismiss = { menu = null },
        )
    }
    deleting?.let { notice ->
        val gate = LocalWriteGate.current
        val removed = stringResource(R.string.message_removed)
        BvConfirmDialog(
            title = stringResource(R.string.message_notice_delete_title),
            text = stringResource(R.string.message_notice_delete_text),
            confirmText = stringResource(R.string.ds_delete),
            onConfirm = {
                gate.run(success = removed, onResult = { if (it == null) vm.remove(notice.id) }) { account ->
                    vm.requestDelete(account, notice)
                }
            },
            onDismiss = { deleting = null },
        )
    }
}

/** 相关视频、动态的链接 */
private fun Notice.contentLink(): String? = url.ifBlank { nativeUrl }.takeIf { it.isNotBlank() }

/** 系统通知正文里能打开的链接：服务器标出来的，加上直接写在正文里的 */
private fun Notice.openLinks(): List<NoticeLink> {
    if (type != NoticeType.System) return emptyList()
    val inText = plainTargets(text).filterIsInstance<CommentTarget.Link>().map { NoticeLink(it.label, it.url) }
    return (links + inText).distinctBy { it.url }
}

@Composable
private fun NoticeSection(title: Int) {
    Text(
        stringResource(title),
        modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 6.dp),
        style = BvType.Label,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun NoticeRow(
    notice: Notice,
    links: BvLinkOpener,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isTv = LocalDeviceProfile.current.isTv
    val user = notice.users.firstOrNull()
    Row(
        modifier
            .fillMaxWidth()
            .messageItem(onClick, onLongClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (user != null) BvAvatar(user.face, size = 40.dp, fallbackText = user.name)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (user != null) user.name else notice.title,
                style = BvType.BodyBold,
                color = scheme.onSurface,
                maxLines = if (user != null) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (user != null) {
                Text(notice.action(), style = BvType.Label, color = scheme.onSurfaceVariant, maxLines = 1)
            }
            if (notice.text.isNotBlank()) {
                val linkStyle = SpanStyle(color = scheme.primary)
                // 电视焦点进不了正文，链接放在确认键菜单里
                val openLink: (CommentTarget) -> Unit = { target ->
                    if (target is CommentTarget.Link) links.open(target.url)
                }
                val text = remember(notice.text, linkStyle, links, isTv) {
                    plainRichText(notice.text, emptyList(), linkStyle, openLink.takeIf { !isTv })
                }
                Text(
                    text,
                    style = BvType.Body,
                    color = scheme.onSurface,
                    maxLines = if (notice.type == NoticeType.System) Int.MAX_VALUE else 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val quote = notice.quote.ifBlank { if (user != null) notice.title else "" }
            if (quote.isNotBlank()) {
                Text(
                    quote,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.surfaceContainer)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    style = BvType.Small,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!isTv && notice.links.isNotEmpty()) {
                notice.links.distinctBy { it.url }.forEach { link ->
                    BvButton(link.text, onClick = { links.open(link.url) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    notice.timeText.ifBlank { shortTime(notice.time) },
                    style = BvType.Meta,
                    color = scheme.onSurfaceVariant,
                )
                if (notice.muted) {
                    Text(
                        stringResource(R.string.message_notice_muted),
                        style = BvType.Meta,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (notice.image.isNotBlank()) {
            AsyncImage(
                model = notice.image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.surfaceContainerHighest),
            )
        }
    }
}

/** 「回复了我的评论」这一句 */
@Composable
private fun Notice.action(): String {
    val what = business.ifBlank { stringResource(R.string.message_content) }
    return when (type) {
        NoticeType.Reply -> stringResource(R.string.message_replied, what)
        NoticeType.At -> stringResource(R.string.message_mentioned, what)
        NoticeType.Like ->
            if (userCount > 1) stringResource(R.string.message_liked_many, userCount, what)
            else stringResource(R.string.message_liked, what)

        NoticeType.System -> ""
    }
}

@Composable
private fun NoticeMenu(
    notice: Notice,
    links: BvLinkOpener,
    vm: NoticeViewModel,
    onOpenThread: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val isTv = LocalDeviceProfile.current.isTv
    val copied = stringResource(R.string.common_copied)
    val actions = mutableListOf<BvAction>()
    if (notice.comment != null) {
        actions += BvAction(stringResource(R.string.message_view_thread), R.drawable.ic_comment_outlined_24) {
            onOpenThread()
        }
    }
    val content = notice.contentLink()
    if (content != null) {
        actions += BvAction(stringResource(R.string.message_open_content), R.drawable.ic_open_in_new_24) {
            links.open(content)
        }
    }
    notice.openLinks().take(5).forEach { link ->
        actions += BvAction(stringResource(R.string.message_open_link, link.text), R.drawable.ic_link_24) {
            links.open(link.url)
        }
    }
    notice.users.take(3).forEach { user ->
        actions += BvAction(
            stringResource(R.string.message_open_user, user.name), R.drawable.ic_person_outlined_24
        ) { links.openUser(user.mid) }
    }
    if (!isTv && notice.text.isNotBlank()) {
        actions += BvAction(stringResource(R.string.message_copy), R.drawable.ic_content_copy_24) {
            context.copyText(notice.text)
            messages.show(copied)
        }
    }
    if (notice.type == NoticeType.Like) {
        actions += BvAction(
            stringResource(if (notice.muted) R.string.message_notice_unmute else R.string.message_notice_mute),
            if (notice.muted) R.drawable.ic_notifications_24 else R.drawable.ic_notifications_off_24,
        ) {
            gate.run(onResult = { if (it == null) vm.setMuted(notice.id, !notice.muted) }) { account ->
                vm.requestMute(account, notice, !notice.muted)
            }
        }
    }
    actions += BvAction(
        stringResource(R.string.message_notice_delete), R.drawable.ic_delete_24, danger = true, onClick = onDelete
    )
    BvActionMenu(
        actions = actions,
        onDismiss = onDismiss,
        title = notice.users.firstOrNull()?.name ?: notice.title,
        subtitle = notice.text.ifBlank { null },
    )
}
