package com.github.mytv.bv.ui.feature.comment

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvQrLinkDialog
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.component.CommentItem
import com.github.mytv.bv.ui.designsystem.component.CommentTarget
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.commentCardAction
import com.github.mytv.bv.ui.designsystem.component.overlayFocusOnKeys
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.component.targets
import com.github.mytv.bv.ui.designsystem.component.tvCardKeys
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.viewmodel.CommentViewModel
import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.reply.Comment
import dev.aaa1115910.biliapi.entity.reply.CommentReportReason
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.CommentActionRepository
import dev.aaa1115910.biliapi.util.toBv
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * 评论所属的视频就在这一页播放：时间点可以跳转，写评论时可以插入当前进度。由有播放器的页面提供。
 *
 * @param positionMs 还没开始播放时返回 null
 * @param seekTo 还没开始播放、跳不了时返回 false
 */
@Stable
class CommentPlayer(val positionMs: () -> Long?, val seekTo: (Long) -> Boolean)

val LocalCommentPlayer = staticCompositionLocalOf<CommentPlayer?> { null }

/**
 * 一个评论列表的全部操作：赞、踩、回复、置顶、删除、举报、复制，以及点正文里的链接。
 * 弹层由 [CommentActionHost] 显示；每条评论用 [CommentCard] 就能接好触屏和遥控器。
 */
@Stable
class CommentActions internal constructor(
    internal val vm: CommentViewModel,
    internal val links: BvLinkOpener,
    internal val player: CommentPlayer?,
    private val repository: CommentActionRepository,
    private val session: BiliSessionApi,
    private val gate: WriteGate,
    private val messages: BvMessages,
    private val context: Context,
) {
    internal var onShowPictures: ((List<Picture>, Int) -> Unit)? = null

    internal var menu by mutableStateOf<Comment?>(null)

    /** 读不到赞 / 踩状态的评论：让用户自己选要做哪一样 */
    internal var choosing by mutableStateOf<Comment?>(null)
    internal var deleting by mutableStateOf<Comment?>(null)
    internal var reporting by mutableStateOf<Comment?>(null)
    internal var dialog by mutableStateOf<Comment?>(null)
    internal var composing by mutableStateOf<CommentComposeTarget?>(null)
    internal var qrLink by mutableStateOf<String?>(null)

    private val busy = HashSet<Long>()

    internal val myMid: Long get() = if (session.isLoggedIn) session.mid else 0L

    fun isMine(comment: Comment): Boolean = myMid > 0L && comment.mid == myMid

    /** 自己是 UP 主：能置顶、能删别人的评论 */
    internal val isUp: Boolean get() = myMid > 0L && vm.subject.upMid == myMid

    fun openMenu(comment: Comment) {
        menu = comment
    }

    fun open(target: CommentTarget) {
        when (target) {
            is CommentTarget.User -> links.openUser(target.mid)
            is CommentTarget.Time ->
                if (player?.seekTo(target.positionMs) == false) messages.show(context.getString(R.string.comment_seek_idle))
            is CommentTarget.Link -> links.open(target.url)
            is CommentTarget.Search -> links.search(target.word)
        }
    }

    fun toggleLike(comment: Comment) {
        if (comment.action == null) choosing = comment
        else like(comment, comment.action != Comment.ACTION_LIKE)
    }

    fun toggleDislike(comment: Comment) {
        if (comment.action == null) choosing = comment
        else dislike(comment, comment.action != Comment.ACTION_DISLIKE)
    }

    internal fun like(comment: Comment, on: Boolean) =
        react(comment, if (on) Comment.ACTION_LIKE else Comment.ACTION_NONE) { repository.like(it, comment, on) }

    internal fun dislike(comment: Comment, on: Boolean) =
        react(comment, if (on) Comment.ACTION_DISLIKE else Comment.ACTION_NONE) { repository.dislike(it, comment, on) }

    /** 先改界面，失败再改回来。 */
    private fun react(comment: Comment, action: Int, request: suspend (WriteAccount) -> Unit) =
        gate.withLogin { account ->
            if (!busy.add(comment.rpid)) return@withLogin
            // 原来的状态不知道时，数字也没法算，保持不变
            val delta = when {
                comment.action == null -> 0
                action == Comment.ACTION_LIKE && comment.action != Comment.ACTION_LIKE -> 1
                action != Comment.ACTION_LIKE && comment.action == Comment.ACTION_LIKE -> -1
                else -> 0
            }
            vm.updateComment(comment.rpid) {
                it.copy(action = action, likes = (it.likes + delta).coerceAtLeast(0L))
            }
            gate.run(
                account = account,
                onResult = { error ->
                    busy.remove(comment.rpid)
                    if (error != null) vm.updateComment(comment.rpid) {
                        it.copy(action = comment.action, likes = (it.likes - delta).coerceAtLeast(0L))
                    }
                },
                request = request,
            )
        }

    /** 写主评论（[replyTo] 为 null）或回复。 */
    fun write(replyTo: Comment? = null) {
        val subject = vm.subject
        if (subject.closed) {
            messages.show(subject.rootHint.ifBlank { context.getString(R.string.comment_closed) })
            return
        }
        gate.withLogin { account ->
            composing = CommentComposeTarget(account, vm.commentId, vm.commentType, replyTo)
        }
    }

    internal fun pin(comment: Comment, pinned: Boolean) = gate.run(
        success = context.getString(if (pinned) R.string.comment_pinned_done else R.string.comment_unpinned_done),
        onResult = { if (it == null) vm.setPinned(comment.rpid, pinned) },
    ) { repository.pin(it, comment, pinned) }

    internal fun delete(comment: Comment) = gate.run(
        success = context.getString(R.string.comment_deleted),
        onResult = { if (it == null) vm.removeComment(comment) },
    ) { repository.delete(it, comment) }

    internal fun report(comment: Comment, reason: CommentReportReason, detail: String, block: Boolean) = gate.run(
        success = context.getString(R.string.comment_reported),
    ) { repository.report(it, comment, reason, detail, block) }

    internal fun hideUser(comment: Comment) {
        // 本机的设置，不碰账号，不用登录
        AppScope.launch { vm.hideUser(comment.mid) }
        messages.show(context.getString(R.string.comment_hide_user_done, comment.member.name))
    }

    internal fun copy(text: String) {
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("comment", text))
        messages.show(context.getString(R.string.common_copied))
    }
}

/** @param onShowPictures 打开图片预览；为 null 时菜单里没有「看图」 */
@Composable
fun rememberCommentActions(
    vm: CommentViewModel,
    onShowPictures: ((List<Picture>, Int) -> Unit)? = null,
    player: CommentPlayer? = LocalCommentPlayer.current,
): CommentActions {
    val links = rememberBvLinkOpener()
    val repository: CommentActionRepository = koinInject()
    val session: BiliSessionApi = koinInject()
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    val actions = remember(vm, links, player, repository, session, gate, messages, context) {
        CommentActions(vm, links, player, repository, session, gate, messages, context)
    }
    actions.onShowPictures = onShowPictures
    return actions
}

/** 评论的网页地址，官方客户端打开后会定位到这条评论。 */
internal fun Comment.webLink(): String = when (type) {
    1L -> "https://www.bilibili.com/video/${oid.toBv()}#reply$rpid"
    17L -> "https://t.bilibili.com/$oid#reply$rpid"
    else -> "https://www.bilibili.com/h5/comment/sub?oid=$oid&pageType=$type&root=${if (root > 0L) root else rpid}"
}

/**
 * 接好全部操作的评论。触屏：按钮直接点，长按出菜单；
 * 电视：短按打开楼中楼 / 图片，长按确认键出菜单。
 *
 * @param onToggleTextExpand 电视上既没有回复也没有图片时，短按展开正文；不传就打开菜单
 */
@Composable
fun CommentCard(
    comment: Comment,
    actions: CommentActions,
    modifier: Modifier = Modifier,
    maxLines: Int = 6,
    onOpenReplies: (() -> Unit)? = null,
    textExpanded: Boolean? = null,
    onToggleTextExpand: (() -> Unit)? = null,
    onAvatarClick: (() -> Unit)? = null,
) {
    val dpad = LocalDeviceProfile.current.input == BvInputMode.DPad
    val cardAction = commentCardAction(
        comment,
        onReplyClick = onOpenReplies,
        onPictureClick = actions.onShowPictures,
        fallback = onToggleTextExpand ?: { actions.openMenu(comment) },
    )
    CommentItem(
        comment = comment,
        modifier = if (dpad) {
            modifier
                .bvFocus(scale = 1f, corner = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .tvCardKeys(onClick = cardAction, onLongClick = { actions.openMenu(comment) })
                .clickable(onClick = cardAction)
                .padding(8.dp)
        } else modifier,
        maxLines = maxLines,
        onPictureClick = actions.onShowPictures,
        onReplyClick = onOpenReplies,
        onAvatarClick = onAvatarClick,
        textExpanded = textExpanded,
        onToggleTextExpand = onToggleTextExpand,
        onLongClick = if (dpad) null else ({ actions.openMenu(comment) }),
        upMid = actions.vm.subject.upMid,
        onLike = { actions.toggleLike(comment) },
        onDislike = { actions.toggleDislike(comment) },
        onWriteReply = { actions.write(comment) },
        onTarget = actions::open,
        timeLinks = actions.player != null,
    )
}

/** 显示 [actions] 打开的菜单、确认框和输入框。和评论列表放在同一层。 */
@Composable
fun CommentActionHost(actions: CommentActions, onOpenReplies: ((Comment) -> Unit)? = null) {
    actions.menu?.let { comment ->
        BvActionMenu(
            actions = commentMenu(comment, actions, onOpenReplies),
            onDismiss = { actions.menu = null },
            title = comment.member.name,
            subtitle = comment.text.replace('\n', ' '),
        )
    }
    actions.choosing?.let { comment ->
        BvActionMenu(
            actions = reactionChoices(comment, actions),
            onDismiss = { actions.choosing = null },
            title = stringResource(R.string.comment_unknown_reaction),
            subtitle = stringResource(R.string.comment_unknown_reaction_hint),
        )
    }
    actions.deleting?.let { comment ->
        BvConfirmDialog(
            title = stringResource(R.string.comment_delete_title),
            text = if (comment.root == 0L && comment.repliesCount > 0) {
                stringResource(R.string.comment_delete_with_replies, comment.repliesCount)
            } else {
                stringResource(R.string.comment_delete_text)
            },
            confirmText = stringResource(R.string.ds_delete),
            onConfirm = { actions.delete(comment) },
            onDismiss = { actions.deleting = null },
        )
    }
    actions.reporting?.let { comment ->
        ReportOverlay(
            onDismiss = { actions.reporting = null },
            onSubmit = { reason, detail, block -> actions.report(comment, reason, detail, block) },
        )
    }
    actions.dialog?.let { comment ->
        CommentDialogOverlay(comment, actions, onDismiss = { actions.dialog = null })
    }
    actions.composing?.let { target ->
        val subject = actions.vm.subject
        CommentComposer(
            target = target,
            hint = if (target.replyTo == null) subject.rootHint else subject.childHint,
            onDismiss = { actions.composing = null },
            onPublished = { published ->
                // 拿不到完整内容时不自己拼一条，刷新后就能看到
                published.comment?.let(actions.vm::insertComment)
            },
            positionMs = actions.player?.positionMs,
        )
    }
    actions.qrLink?.let { link ->
        BvQrLinkDialog(
            title = stringResource(R.string.comment_link_qr),
            link = link,
            onDismiss = { actions.qrLink = null },
        )
    }
}

@Composable
private fun reactionChoices(comment: Comment, actions: CommentActions): List<BvAction> = listOf(
    BvAction(stringResource(R.string.comment_like), R.drawable.ic_thumb_up_outlined_24) { actions.like(comment, true) },
    BvAction(stringResource(R.string.comment_unlike), R.drawable.ic_thumb_up_24) { actions.like(comment, false) },
    BvAction(stringResource(R.string.comment_dislike), R.drawable.ic_thumb_down_24) { actions.dislike(comment, true) },
    BvAction(stringResource(R.string.comment_undislike), R.drawable.ic_thumb_down_filled_24) {
        actions.dislike(comment, false)
    },
)

@Composable
private fun commentMenu(
    comment: Comment,
    actions: CommentActions,
    onOpenReplies: ((Comment) -> Unit)?,
): List<BvAction> {
    val isTv = LocalDeviceProfile.current.isTv
    val dpad = LocalDeviceProfile.current.input == BvInputMode.DPad
    val like = stringResource(R.string.comment_like)
    val unlike = stringResource(R.string.comment_unlike)
    val dislike = stringResource(R.string.comment_dislike)
    val undislike = stringResource(R.string.comment_undislike)
    val reply = stringResource(R.string.ds_reply)
    val viewReplies = stringResource(R.string.comment_view_replies, comment.repliesCount)
    val viewPictures = stringResource(R.string.comment_view_pictures)
    val viewDialog = stringResource(R.string.comment_view_dialog)
    val space = stringResource(R.string.comment_open_space)
    val copy = stringResource(R.string.comment_copy)
    val copyLink = stringResource(R.string.comment_copy_link)
    val linkQr = stringResource(R.string.comment_link_qr)
    val pin = stringResource(R.string.comment_pin)
    val unpin = stringResource(R.string.comment_unpin)
    val hideUser = stringResource(R.string.comment_hide_user)
    val report = stringResource(R.string.comment_report)
    val delete = stringResource(R.string.ds_delete)
    // 焦点进不了正文，把里面能点的都列出来
    val targets = remember(comment, dpad) {
        if (dpad) comment.targets(timeLinks = actions.player != null).take(6) else emptyList()
    }
    val targetActions = targets.map { target ->
        when (target) {
            is CommentTarget.Time -> BvAction(
                stringResource(R.string.comment_jump_time, target.label), R.drawable.ic_schedule_24
            ) { actions.open(target) }

            is CommentTarget.Link -> BvAction(
                stringResource(R.string.comment_open_link, target.label), R.drawable.ic_link_24
            ) { actions.open(target) }

            is CommentTarget.Search -> BvAction(
                stringResource(R.string.comment_search_word, target.word), R.drawable.ic_link_24
            ) { actions.open(target) }

            is CommentTarget.User -> BvAction("@${target.name}", R.drawable.ic_alternate_email_24) {
                actions.open(target)
            }
        }
    }
    return buildList {
        when (comment.action) {
            null -> {
                add(BvAction(like, R.drawable.ic_thumb_up_outlined_24) { actions.like(comment, true) })
                add(BvAction(unlike, R.drawable.ic_thumb_up_24) { actions.like(comment, false) })
            }

            Comment.ACTION_LIKE ->
                add(BvAction(unlike, R.drawable.ic_thumb_up_24) { actions.like(comment, false) })

            else -> add(BvAction(like, R.drawable.ic_thumb_up_outlined_24) { actions.like(comment, true) })
        }
        add(BvAction(reply, R.drawable.ic_comment_outlined_24) { actions.write(comment) })
        if (onOpenReplies != null && comment.root == 0L && comment.repliesCount > 0) {
            add(BvAction(viewReplies, R.drawable.ic_chat_bubble_24) { onOpenReplies(comment) })
        }
        val showPictures = actions.onShowPictures
        if (dpad && showPictures != null && comment.pictures.isNotEmpty()) {
            add(BvAction(viewPictures, R.drawable.ic_image_24) { showPictures(comment.pictures, 0) })
        }
        addAll(targetActions)
        if (comment.dialog > 0L && comment.root > 0L) {
            add(BvAction(viewDialog, R.drawable.ic_chat_bubble_24) { actions.dialog = comment })
        }
        add(
            if (comment.action == Comment.ACTION_DISLIKE) {
                BvAction(undislike, R.drawable.ic_thumb_down_filled_24) { actions.dislike(comment, false) }
            } else {
                BvAction(dislike, R.drawable.ic_thumb_down_24) { actions.dislike(comment, true) }
            }
        )
        add(BvAction(space, R.drawable.ic_person_outlined_24) { actions.links.openUser(comment.mid) })
        // 电视上没有别处可粘贴，给二维码
        if (isTv) {
            add(BvAction(linkQr, R.drawable.ic_qr_code_24) { actions.qrLink = comment.webLink() })
        } else {
            add(BvAction(copy, R.drawable.ic_content_copy_24) { actions.copy(comment.text) })
            add(BvAction(copyLink, R.drawable.ic_link_24) { actions.copy(comment.webLink()) })
        }
        if (actions.isUp && comment.root == 0L) {
            if (comment.isPinned) {
                add(BvAction(unpin, R.drawable.ic_push_pin_filled_24) { actions.pin(comment, false) })
            } else {
                add(BvAction(pin, R.drawable.ic_push_pin_24) { actions.pin(comment, true) })
            }
        }
        if (!actions.isMine(comment)) {
            add(BvAction(hideUser, R.drawable.ic_visibility_off_24) { actions.hideUser(comment) })
            add(BvAction(report, R.drawable.ic_flag_24, danger = true) { actions.reporting = comment })
        }
        if (actions.isMine(comment) || actions.isUp) {
            add(BvAction(delete, R.drawable.ic_delete_24, danger = true) { actions.deleting = comment })
        }
    }
}

@Composable
private fun ReportOverlay(onDismiss: () -> Unit, onSubmit: (CommentReportReason, String, Boolean) -> Unit) {
    var reason by remember { mutableStateOf<CommentReportReason?>(null) }
    var detail by remember { mutableStateOf("") }
    var block by remember { mutableStateOf(false) }
    val needDetail = reason?.needDetail == true
    BvOverlay(onDismiss = onDismiss, autoFocus = overlayFocusOnKeys) {
        BvOverlayHeader(stringResource(R.string.comment_report_title))
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(CommentReportReason.entries) { item ->
                BvListItem(
                    title = item.label,
                    selected = item == reason,
                    onClick = { reason = item },
                    focusScale = 1.02f,
                    trailing = if (item == reason) {
                        {
                            Icon(
                                painterResource(R.drawable.ic_check_24),
                                contentDescription = stringResource(R.string.common_selected),
                            )
                        }
                    } else null,
                )
            }
        }
        if (reason != null) {
            Spacer(Modifier.height(10.dp))
            BvTextField(
                value = detail,
                onValueChange = { detail = it },
                placeholder = stringResource(
                    if (needDetail) R.string.comment_report_detail_required else R.string.comment_report_detail
                ),
            )
        }
        Spacer(Modifier.height(10.dp))
        BvChip(
            text = stringResource(R.string.comment_report_block),
            selected = block,
            onClick = { block = !block },
            icon = if (block) painterResource(R.drawable.ic_check_24) else null,
        )
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            BvButton(stringResource(R.string.ds_cancel), onClick = onDismiss, style = BvButtonStyle.Tonal)
            BvButton(
                stringResource(R.string.comment_report),
                onClick = {
                    reason?.let { onSubmit(it, detail.trim(), block) }
                    onDismiss()
                },
                enabled = reason != null && (!needDetail || detail.isNotBlank()),
            )
        }
    }
}

/** 查看两个人之间的对话。 */
@Composable
private fun CommentDialogOverlay(comment: Comment, actions: CommentActions, onDismiss: () -> Unit) {
    val repository: CommentActionRepository = koinInject()
    val scope = rememberCoroutineScope()
    val replies = remember(comment) { mutableStateListOf<Comment>() }
    var nextFloor by remember(comment) { mutableStateOf<Long?>(null) }
    var loading by remember(comment) { mutableStateOf(true) }
    var error by remember(comment) { mutableStateOf<String?>(null) }
    var attempt by remember(comment) { mutableIntStateOf(0) }

    suspend fun load(from: Long?) {
        loading = true
        error = null
        try {
            val page = repository.getDialog(comment, from)
            val known = replies.mapTo(HashSet()) { it.rpid }
            replies += page.replies.filter { known.add(it.rpid) }
            nextFloor = page.nextFloor
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.userMessage()
        } finally {
            loading = false
        }
    }
    LaunchedEffect(comment, attempt) { load(if (replies.isEmpty()) null else nextFloor) }

    BvOverlay(onDismiss = onDismiss, maxWidth = 640.dp, tvWidth = 480.dp) {
        BvOverlayHeader(stringResource(R.string.comment_view_dialog))
        LazyColumn(
            Modifier
                .weight(1f, fill = false)
                .heightIn(min = 160.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(replies, key = { index, reply -> safeLazyKey(reply.rpid, index) }) { _, reply ->
                CommentItem(
                    comment = reply,
                    modifier = if (LocalDeviceProfile.current.input == BvInputMode.DPad) {
                        Modifier
                            .bvFocus(scale = 1f, corner = 16.dp, addFocusable = true)
                            .padding(8.dp)
                    } else Modifier,
                    maxLines = Int.MAX_VALUE,
                    onPictureClick = actions.onShowPictures,
                    upMid = actions.vm.subject.upMid,
                    onTarget = actions::open,
                )
            }
            if (loading) {
                item(contentType = "loading") { LoadMoreIndicator() }
            } else if (error != null) {
                item(key = "error") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            error.orEmpty(),
                            modifier = Modifier.weight(1f),
                            style = BvType.Small,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        BvButton(
                            stringResource(R.string.ds_retry),
                            onClick = { attempt++ },
                            style = BvButtonStyle.Outlined,
                        )
                    }
                }
            } else if (nextFloor != null) {
                item(key = "more") {
                    BvButton(
                        stringResource(R.string.comment_dialog_more),
                        onClick = { scope.launch { load(nextFloor) } },
                        style = BvButtonStyle.Tonal,
                    )
                }
            }
        }
    }
}
