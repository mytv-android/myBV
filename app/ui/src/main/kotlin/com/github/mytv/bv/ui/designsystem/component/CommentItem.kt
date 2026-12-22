package com.github.mytv.bv.ui.designsystem.component

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.reply.Comment
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.bvClickable
import com.github.mytv.bv.util.resizedImageUrl

/**
 * 电视端评论卡确认键行为：卡片整体聚焦（图片、「回复 N」等内部小按钮方向键够不到），
 * 确认键按可用性挑最有用的动作——先开楼中楼（里面能看到根评论全文），其次图片预览，
 * 都没有时执行 [fallback]（如展开长评论文本）。
 */
fun commentCardAction(
    comment: Comment,
    onReplyClick: (() -> Unit)?,
    onPictureClick: ((pictures: List<Picture>, index: Int) -> Unit)?,
    fallback: (() -> Unit)? = null,
): () -> Unit = {
    when {
        comment.repliesCount > 0 && onReplyClick != null -> onReplyClick()
        comment.pictures.isNotEmpty() && onPictureClick != null -> onPictureClick(comment.pictures, 0)
        else -> fallback?.invoke()
    }
}

/**
 * 电视端卡片确认键：在预览阶段直接处理确认键——KeyUp 触发 [action]，按下与抬起都消费。
 * 不依赖 clickable 自带的按下-抬起状态机：部分盒子的确认键事件序列不标准，短按会被
 * clickable 漏掉（表现为要按很久才有反应）。放在长按处理（如二维码）之后、clickable
 * 之前；触摸点击不受影响，仍走 clickable（两处应传同一个动作）。
 */
fun Modifier.tvConfirmClick(action: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    val code = event.nativeKeyEvent.keyCode
    val center = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
        code == AndroidKeyEvent.KEYCODE_ENTER ||
        code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
    if (!center) {
        false
    } else {
        when (event.type) {
            KeyEventType.KeyDown -> true
            KeyEventType.KeyUp -> {
                action()
                true
            }

            else -> false
        }
    }
}

/**
 * 电视评论卡的确认键：短按 [onClick]，长按 [onLongClick]（操作菜单）。
 * 长按会打开一个弹层，抬起可能被弹层的窗口接走，所以每次新按下都重新开始计。
 */
@Composable
fun Modifier.tvCardKeys(onClick: () -> Unit, onLongClick: () -> Unit): Modifier {
    val keys = remember { TvCardKeys() }
    keys.onClick = onClick
    keys.onLongClick = onLongClick
    return onPreviewKeyEvent(keys::handle)
}

private class TvCardKeys {
    var onClick: () -> Unit = {}
    var onLongClick: () -> Unit = {}
    private var longPressed = false

    fun handle(event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        val longKey = native.keyCode == LONG_PRESS_KEY_CODE
        val center = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
            native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
            native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
        if (!center && !longKey) return false
        when (event.type) {
            KeyEventType.KeyDown -> {
                if (center && native.repeatCount == 0) longPressed = false
                if (!longPressed && (longKey || native.isLongPress)) {
                    longPressed = true
                    onLongClick()
                }
            }

            KeyEventType.KeyUp -> {
                if (longPressed || longKey) longPressed = false else onClick()
            }

            else -> return false
        }
        return true
    }

    private companion object {
        /** 部分盒子的「长按确认」键码 */
        const val LONG_PRESS_KEY_CODE = 763
    }
}

/**
 * 一条评论：头像、名字和徽章、正文（表情内联，@ / 链接 / BV 号 / 时间点可点）、图片、
 * 赞 / 踩 / 回复、时间和属地、楼中楼预览。没传回调的操作只显示不可点。
 *
 * 方向键模式下内部小按钮不各自聚焦：整条评论由调用方包成一张可聚焦的卡，
 * 短按走 [commentCardAction]，其余动作放进长按确认键的菜单（[tvCardKeys]）。
 */
@Composable
fun CommentItem(
    comment: Comment,
    modifier: Modifier = Modifier,
    maxLines: Int = 6,
    onPictureClick: ((pictures: List<Picture>, index: Int) -> Unit)? = null,
    /** 打开楼中楼 */
    onReplyClick: (() -> Unit)? = null,
    onAvatarClick: (() -> Unit)? = null,
    /** 正文展开状态；为 null 时由组件内部托管（触屏点击「展开/收起」），电视端由评论面板托管以便遥控器触发。 */
    textExpanded: Boolean? = null,
    onToggleTextExpand: (() -> Unit)? = null,
    /** 触屏长按整条评论：操作菜单 */
    onLongClick: (() -> Unit)? = null,
    /** 视频 / 动态作者，用来标「UP」 */
    upMid: Long = 0L,
    onLike: (() -> Unit)? = null,
    onDislike: (() -> Unit)? = null,
    /** 写回复 */
    onWriteReply: (() -> Unit)? = null,
    onTarget: ((CommentTarget) -> Unit)? = null,
    /** 评论属于正在看的视频：时间点可以跳转 */
    timeLinks: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val dpad = LocalDeviceProfile.current.input == BvInputMode.DPad
    val openUser = onAvatarClick
        ?: onTarget?.let { target -> { target(CommentTarget.User(comment.member.mid, comment.member.name)) } }
    val userClick = if (openUser != null && !dpad) Modifier.bvClickable(onClick = openUser) else Modifier
    Row(
        modifier
            .fillMaxWidth()
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = {},
                        onLongClick = onLongClick,
                    )
                } else Modifier
            ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BvAvatar(
            url = comment.member.avatar,
            size = 36.dp,
            fallbackText = comment.member.name,
            shape = AvatarShape.Sunny,
            modifier = userClick,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    comment.member.name,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .then(userClick),
                    style = BvType.Small.copy(fontWeight = FontWeight.Bold),
                    color = if (comment.member.isVip) scheme.primary else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (comment.member.level > 0) {
                    CommentBadge("LV${comment.member.level}", scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
                }
                if (upMid > 0L && comment.mid == upMid) {
                    CommentBadge(stringResource(R.string.comment_up), scheme.primaryContainer, scheme.onPrimaryContainer)
                }
                if (comment.isPinned) {
                    CommentBadge(stringResource(R.string.ds_pinned), scheme.primary, scheme.onPrimary)
                }
                if (comment.upLiked) {
                    CommentBadge(
                        stringResource(R.string.comment_up_liked),
                        scheme.tertiaryContainer,
                        scheme.onTertiaryContainer,
                    )
                }
            }
            CommentText(comment, maxLines, textExpanded, onToggleTextExpand, dpad, timeLinks, onTarget)
            if (comment.pictures.isNotEmpty()) CommentPictureRow(comment.pictures, dpad, onPictureClick)
            CommentFooter(comment, dpad, onLike, onDislike, onWriteReply)
            if (onReplyClick != null && comment.repliesCount > 0) {
                CommentRepliesPreview(comment, if (dpad) null else onReplyClick)
            }
        }
    }
}

@Composable
private fun CommentBadge(text: String, container: Color, content: Color) {
    Text(
        text,
        modifier = Modifier
            .background(container, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
        style = BvType.Badge,
        color = content,
        maxLines = 1,
    )
}

/** 最多显示 3 张，多的在第 3 张上写还有几张。 */
@Composable
private fun CommentPictureRow(
    pictures: List<Picture>,
    dpad: Boolean,
    onPictureClick: ((List<Picture>, Int) -> Unit)?,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
        pictures.take(3).forEachIndexed { index, picture ->
            Box(
                Modifier
                    .weight(1f, fill = false)
                    .heightIn(max = 92.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .then(
                        if (onPictureClick != null && !dpad) Modifier.clickable { onPictureClick(pictures, index) }
                        else Modifier
                    ),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = normalizePictureUrl(picture.url).resizedImageUrl(ImageSize.PictureThumbnail),
                    contentDescription = stringResource(R.string.comment_picture, index + 1),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
                if (index == 2 && pictures.size > 3) {
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(Color.Black.copy(alpha = .45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+${pictures.size - 3}", style = BvType.Title, color = Color.White)
                    }
                }
            }
        }
    }
}

/** 赞、踩、回复靠左，时间和属地靠右。 */
@Composable
private fun CommentFooter(
    comment: Comment,
    dpad: Boolean,
    onLike: (() -> Unit)?,
    onDislike: (() -> Unit)?,
    onWriteReply: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    val liked = comment.action == Comment.ACTION_LIKE
    val disliked = comment.action == Comment.ACTION_DISLIKE
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        CommentFooterButton(
            icon = painterResource(if (liked) R.drawable.ic_thumb_up_24 else R.drawable.ic_thumb_up_outlined_24),
            label = compactCount(comment.likes).takeIf { comment.likes > 0L },
            description = stringResource(if (liked) R.string.comment_unlike else R.string.comment_like),
            tint = if (liked) scheme.primary else scheme.onSurfaceVariant,
            onClick = onLike.takeUnless { dpad },
        )
        if (onDislike != null || disliked) {
            CommentFooterButton(
                icon = painterResource(
                    if (disliked) R.drawable.ic_thumb_down_filled_24 else R.drawable.ic_thumb_down_24
                ),
                label = null,
                description = stringResource(if (disliked) R.string.comment_undislike else R.string.comment_dislike),
                tint = if (disliked) scheme.primary else scheme.onSurfaceVariant,
                onClick = onDislike.takeUnless { dpad },
            )
        }
        if (onWriteReply != null && !dpad) {
            CommentFooterButton(
                icon = painterResource(R.drawable.ic_comment_outlined_24),
                label = stringResource(R.string.ds_reply),
                description = null,
                tint = scheme.onSurfaceVariant,
                onClick = onWriteReply,
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            listOf(comment.timeDesc.removeSuffix("发布"), comment.location).filter { it.isNotBlank() }.joinToString(" · "),
            style = BvType.Meta,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CommentFooterButton(
    icon: Painter,
    label: String?,
    description: String?,
    tint: Color,
    onClick: (() -> Unit)?,
) {
    Row(
        Modifier
            .then(
                if (onClick != null) Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .bvClickable(onClick = onClick)
                    .height(36.dp)
                else Modifier.height(20.dp)
            )
            .padding(end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(16.dp), tint = tint)
        if (label != null) Text(label, style = BvType.Label, color = tint, maxLines = 1)
    }
}

/** 楼中楼预览：接口给的前几条 + 一共多少条。 */
@Composable
private fun CommentRepliesPreview(comment: Comment, onClick: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainer)
            .then(if (onClick != null) Modifier.bvClickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        comment.replies.take(2).forEach { reply ->
            Text(
                remember(reply.rpid, reply.content, scheme.primary) {
                    reply.annotatedText(scheme.primary, timeLinks = false, prefix = "${reply.member.name}：")
                },
                style = BvType.Small,
                color = scheme.onSurface,
                inlineContent = remember(reply.emotes) { reply.emotes.inlineContent() },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            stringResource(R.string.comment_reply_total, comment.repliesCount),
            style = BvType.Label.copy(fontWeight = FontWeight.SemiBold),
            color = scheme.primary,
        )
    }
}

@Composable
private fun CommentText(
    comment: Comment,
    maxLines: Int,
    textExpanded: Boolean?,
    onToggleTextExpand: (() -> Unit)?,
    dpad: Boolean,
    timeLinks: Boolean,
    onTarget: ((CommentTarget) -> Unit)?,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    var internalExpanded by remember(comment.rpid) { mutableStateOf(false) }
    val expanded = textExpanded ?: internalExpanded
    var overflow by remember(comment.rpid) { mutableStateOf(false) }
    val currentTarget by rememberUpdatedState(onTarget)
    // 可点的链接自己会要焦点，方向键模式下会把焦点从卡片上抢走，只变色
    val clickable = onTarget != null && !dpad
    val annotated = remember(comment.rpid, comment.content, linkColor, timeLinks, clickable) {
        val handler: (CommentTarget) -> Unit = { currentTarget?.invoke(it) }
        comment.annotatedText(linkColor, timeLinks, onTarget = handler.takeIf { clickable })
    }
    if (annotated.isEmpty()) return
    Text(
        annotated,
        style = BvType.Body.copy(lineHeight = 22.sp),
        color = MaterialTheme.colorScheme.onSurface,
        inlineContent = remember(comment.emotes) { comment.emotes.inlineContent() },
        maxLines = if (expanded) Int.MAX_VALUE else maxLines,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (it.hasVisualOverflow) overflow = true },
    )
    if (overflow) {
        Text(
            stringResource(if (expanded) R.string.ds_collapse else R.string.ds_expand),
            modifier = if (dpad) Modifier else Modifier
                .bvFocus(scale = 1.05f, corner = 8.dp, addFocusable = true)
                .clickable {
                    if (textExpanded == null) internalExpanded = !internalExpanded
                    else onToggleTextExpand?.invoke()
                },
            style = BvType.Label.copy(fontWeight = FontWeight.Bold),
            color = linkColor,
        )
    }
}

private fun normalizePictureUrl(url: String) = if (url.startsWith("//")) "https:$url" else url
