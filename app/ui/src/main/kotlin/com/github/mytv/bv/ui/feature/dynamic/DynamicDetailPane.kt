package com.github.mytv.bv.ui.feature.dynamic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.AvatarShape
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvTabRow
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.comment.CommentActionHost
import com.github.mytv.bv.ui.feature.comment.CommentActions
import com.github.mytv.bv.ui.feature.comment.CommentCard
import com.github.mytv.bv.ui.feature.comment.rememberCommentActions
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.feature.library.PageFooter
import com.github.mytv.bv.ui.feature.space.FollowButton
import com.github.mytv.bv.ui.feature.video.CommentSortChips
import com.github.mytv.bv.ui.feature.video.RepliesSheet
import com.github.mytv.bv.ui.feature.video.prepareReplies
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.resizedImageUrl
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.DynamicDetailViewModel
import com.github.mytv.bv.viewmodel.dynamic.DynamicMarks
import com.github.mytv.bv.viewmodel.user.PagedList
import dev.aaa1115910.biliapi.entity.reply.Comment
import dev.aaa1115910.biliapi.entity.user.DynamicBlock
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicReaction
import dev.aaa1115910.biliapi.entity.user.DynamicRepost
import dev.aaa1115910.biliapi.entity.user.DynamicTextNode
import dev.aaa1115910.biliapi.entity.user.DynamicType
import kotlinx.coroutines.launch

/** 详情页的哪一部分：分栏时内容和讨论各占一边。 */
internal enum class DetailPart { All, Content, Discussion }

/**
 * 一条动态的内容，下面是评论、转发和赞。
 * 触屏的操作在最下面一条；电视的操作是正文上面的一排按钮。
 *
 * @param initialFocus 电视进入页面时的焦点
 */
@Composable
internal fun DynamicDetailPane(
    item: DynamicItem,
    vm: DynamicDetailViewModel,
    commentVm: CommentViewModel,
    actions: DynamicItemActions,
    modifier: Modifier = Modifier,
    part: DetailPart = DetailPart.All,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    initialFocus: FocusRequester? = null,
) {
    val dpad = LocalDeviceProfile.current.input == BvInputMode.DPad
    val listState = rememberLazyListState()
    var tab by rememberSaveable(item.id) { mutableIntStateOf(0) }
    var showReplies by remember { mutableStateOf(false) }
    val commentActions = rememberCommentActions(commentVm, actions::showPictures)
    val openReplies: (Comment) -> Unit = { comment ->
        commentVm.prepareReplies(comment)
        showReplies = true
        // 不随界面取消（取消会让 refreshingReplies 停在 true）
        commentVm.viewModelScope.launch { commentVm.refreshReplies() }
    }
    val write: () -> Unit = {
        tab = 0
        commentActions.write()
    }
    val showsContent = part != DetailPart.Discussion
    val showsDiscussion = part != DetailPart.Content
    val canComment = item.footer?.canComment != false && item.commentId != 0L
    val playable = item.isPlayable()

    if (showsDiscussion) {
        listState.LoadMoreEffect {
            when (tab) {
                0 -> commentVm.loadMoreCommentsIfNeeded()
                1 -> vm.reposts.loadMore()
                else -> vm.reactions.loadMore()
            }
        }
        LaunchedEffect(tab, item.id) {
            if (tab == 1) vm.reposts.ensure() else if (tab == 2) vm.reactions.ensure()
        }
    }
    LaunchedEffect(item.id) { listState.scrollToItem(0) }

    Column(modifier.fillMaxSize()) {
        TvColumnPivot {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (showsContent) {
                    item(contentType = "header") {
                        DynamicHeader(
                            item,
                            avatarSize = 44.dp,
                            nameStyle = BvType.BodyBold.copy(fontWeight = FontWeight.Bold),
                            onAvatar = if (!dpad && item.author.isUser) {
                                { actions.openUser(item.author.mid) }
                            } else null,
                            onMore = if (!dpad) {
                                { actions.openMenu(item) }
                            } else null,
                            trailing = if (item.author.isUser) {
                                { FollowButton(item.author.mid, item.author.author, actions.follow) }
                            } else null,
                        )
                    }
                    if (dpad) item(contentType = "buttons") {
                        DetailButtons(
                            item = item,
                            actions = actions,
                            onWrite = write,
                            canComment = canComment,
                            modifier = Modifier
                                .then(
                                    if (initialFocus != null && !playable) Modifier.focusRequester(initialFocus) else Modifier
                                )
                                .focusGroup(),
                        )
                    }
                    detailContent(item, vm, actions, dpad, if (playable) initialFocus else null)
                }
                if (showsDiscussion) {
                    item(contentType = "tabs") {
                        BvTabRow(
                            tabs = listOf(
                                stringResource(
                                    R.string.dynamic_comment_tab,
                                    formatCount(item.footer?.comment?.takeIf { it > 0 } ?: commentVm.commentTotal ?: 0),
                                ),
                                stringResource(R.string.dynamic2_forward_tab, formatCount(item.footer?.share ?: 0)),
                                stringResource(R.string.dynamic2_like_tab, formatCount(DynamicMarks.likeOf(item).count)),
                            ),
                            selected = tab,
                            onSelect = { tab = it },
                            horizontalPadding = 0.dp,
                        )
                    }
                    when (tab) {
                        0 -> comments(item, commentVm, commentActions, canComment, openReplies)
                        1 -> pagedRows(vm.reposts, R.string.dynamic2_no_repost) { RepostRow(it, actions) }
                        else -> pagedRows(vm.reactions, R.string.dynamic2_no_reaction) { ReactionRow(it, actions) }
                    }
                }
            }
        }
        if (showsDiscussion && !dpad) DetailBar(item, actions, onWrite = write, canComment = canComment)
    }

    if (!showsDiscussion) return
    CommentActionHost(commentActions, openReplies)
    if (showReplies) {
        RepliesSheet(
            commentVm = commentVm,
            onShowPictures = actions::showPictures,
            onDismiss = { showReplies = false },
        )
    }
}

private fun DynamicItem.isPlayable(): Boolean = when (type) {
    DynamicType.Av, DynamicType.UgcSeason -> video != null
    DynamicType.Pgc -> pgc != null
    DynamicType.LiveRcmd -> liveRcmd?.living == true
    else -> false
}

// ---------- 正文 ----------

private fun LazyListScope.detailContent(
    item: DynamicItem,
    vm: DynamicDetailViewModel,
    actions: DynamicItemActions,
    dpad: Boolean,
    mediaFocus: FocusRequester?,
) {
    if (item.isPlayable() || item.type == DynamicType.LiveRcmd) {
        item(contentType = "media") {
            DetailMedia(
                item = item,
                onOpen = { actions.open(item) },
                modifier = if (mediaFocus != null) Modifier.focusRequester(mediaFocus) else Modifier,
            )
        }
        item(contentType = "mediaText") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item.titleText()?.let { DetailTitle(it) }
                DynamicRichText(item.nodes, item.bodyText(), dynamicId = item.id.orEmpty())
                DynamicExtras(item)
            }
        }
        return
    }
    // 方向键要能在长文里一段一段往下走，所以列表里那种整块的正文也拆开
    val blocks = vm.content.ifEmpty { if (dpad) item.textBlocks() else emptyList() }
    if (blocks.isEmpty()) {
        item(contentType = "body") {
            DynamicBody(item, onOpenOrig = actions::open, onPictures = actions::showPictures, full = true)
        }
    } else {
        val title = if (item.type == DynamicType.Article) item.article?.title else item.draw?.title
        if (!title.isNullOrBlank()) item(contentType = "title") { DetailTitle(title) }
        items(blocks, contentType = { "block" }) { block -> ContentBlock(block, item, actions, dpad) }
        item(contentType = "extras") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { DynamicExtras(item) }
        }
    }
    val error = vm.contentError
    if (vm.contentLoading) {
        item(contentType = "contentLoading") { LoadMoreIndicator() }
    } else if (error != null) {
        item(contentType = "contentError") {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.dynamic2_content_failed, error.userMessage()),
                    style = BvType.Small,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                BvButton(
                    text = stringResource(R.string.common_retry),
                    onClick = vm::retryContent,
                    style = BvButtonStyle.Tonal,
                    height = 36.dp,
                )
            }
        }
    }
}

@Composable
private fun DetailTitle(text: String) {
    Text(
        text,
        style = TextStyle(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/** 一段最多这么多字，再长方向键一次就跨过了屏幕 */
private const val PARAGRAPH_LENGTH = 240

/** 纯文字、图文动态拆成一段段的；别的类型返回空，照常整块显示。 */
private fun DynamicItem.textBlocks(): List<DynamicBlock> {
    if (type != DynamicType.Word && type != DynamicType.Draw) return emptyList()
    val source = nodes.ifEmpty { listOf(DynamicTextNode(DynamicTextNode.Kind.Text, bodyText())) }
    val blocks = ArrayList<DynamicBlock>()
    var part = ArrayList<DynamicTextNode>()
    var length = 0
    fun flush() {
        if (part.any { it.text.isNotBlank() }) blocks.add(DynamicBlock.Text(part))
        part = ArrayList()
        length = 0
    }
    source.forEach { node ->
        if (node.kind != DynamicTextNode.Kind.Text) {
            part.add(node)
            length += node.text.length
            return@forEach
        }
        val lines = node.text.split('\n')
        lines.forEachIndexed { index, line ->
            val last = index == lines.lastIndex
            // 够长了就在换行的地方断开，换行符不用留
            val cut = !last && length + line.length >= PARAGRAPH_LENGTH
            part.add(node.copy(text = if (last || cut) line else line + "\n"))
            length += line.length
            if (cut) flush()
        }
    }
    flush()
    draw?.images?.takeIf { it.isNotEmpty() }?.let { blocks.add(DynamicBlock.Pictures(it)) }
    return blocks
}

@Composable
private fun ContentBlock(block: DynamicBlock, item: DynamicItem, actions: DynamicItemActions, dpad: Boolean) {
    when (block) {
        is DynamicBlock.Text -> {
            val scheme = MaterialTheme.colorScheme
            DynamicRichText(
                nodes = block.nodes,
                text = "",
                dynamicId = item.id.orEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (dpad) Modifier.bvFocus(scale = 1f, corner = 12.dp, addFocusable = true) else Modifier
                    )
                    .then(
                        if (block.quote) Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(scheme.surfaceContainerHigh)
                            .padding(12.dp)
                        else Modifier
                    ),
                style = if (block.heading) DynamicBodyStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold)
                else DynamicBodyStyle,
                color = if (block.quote) scheme.onSurfaceVariant else scheme.onSurface,
            )
        }

        is DynamicBlock.Pictures -> DynamicImageGrid(
            block.pictures,
            onPictures = actions::showPictures,
            max = block.pictures.size,
        )

        is DynamicBlock.Card -> DynamicLinkCard(
            cover = block.card.cover,
            title = block.card.title,
            text = block.card.text,
            label = block.card.label,
            onClick = if (block.card.url.isNotEmpty()) {
                { actions.openLink(block.card.url) }
            } else null,
        )

        DynamicBlock.Line -> HorizontalDivider(Modifier.padding(vertical = 4.dp))
    }
}

/** 封面，能看的中间有播放按钮。手机按 16:9，大屏固定高 300。 */
@Composable
private fun DetailMedia(item: DynamicItem, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val playable = item.isPlayable()
    val scheme = MaterialTheme.colorScheme
    val phone = LocalDeviceProfile.current.layout == DeviceLayout.Phone
    Box(
        modifier
            .fillMaxWidth()
            .then(if (phone) Modifier.aspectRatio(16f / 9f) else Modifier.height(300.dp))
            .bvFocus(scale = 1.03f, corner = 24.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color.Black)
            .then(if (playable) Modifier.clickable(onClick = onOpen) else Modifier),
    ) {
        AsyncImage(
            model = item.coverUrl()?.resizedImageUrl(ImageSize.SmallVideoCardCover),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (playable) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(scheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_play_arrow_24),
                    contentDescription = stringResource(R.string.dynamic_play),
                    modifier = Modifier.size(32.dp),
                    tint = scheme.onPrimary,
                )
            }
        }
        item.liveRcmd?.let {
            LiveBadge(Modifier.align(Alignment.TopStart).padding(12.dp), living = it.living)
        }
    }
}

// ---------- 评论、转发、赞 ----------

private fun LazyListScope.comments(
    item: DynamicItem,
    vm: CommentViewModel,
    actions: CommentActions,
    canComment: Boolean,
    onOpenReplies: (Comment) -> Unit,
) {
    if (!canComment) {
        item(contentType = "hint") { PaneHint(stringResource(R.string.dynamic2_comment_closed)) }
        return
    }
    // 刚换了一条，评论还是上一条的
    if (vm.commentId != item.commentId) {
        item(contentType = "loading") { LoadMoreIndicator() }
        return
    }
    item(contentType = "sort") { CommentSortChips(vm) }
    itemsIndexed(
        vm.comments,
        key = { index, comment -> safeLazyKey(comment.rpid, index) },
        contentType = { _, _ -> "comment" },
    ) { _, comment ->
        CommentCard(
            comment = comment,
            actions = actions,
            onOpenReplies = if (comment.repliesCount > 0) {
                { onOpenReplies(comment) }
            } else null,
        )
    }
    if (vm.updatingComments || vm.refreshingComments) {
        item(contentType = "loading") { LoadMoreIndicator() }
    } else if (vm.comments.isEmpty()) {
        item(contentType = "hint") { PaneHint(stringResource(R.string.dynamic_comments_empty)) }
    }
}

private fun <T : Any> LazyListScope.pagedRows(
    list: PagedList<T, *>,
    empty: Int,
    row: @Composable (T) -> Unit,
) {
    items(list.items, contentType = { "person" }) { row(it) }
    item(contentType = "footer") {
        if (list.items.isEmpty() && list.loaded && !list.hasMore && list.error == null) {
            PaneHint(stringResource(empty))
        } else {
            PageFooter(list)
        }
    }
}

@Composable
private fun RepostRow(repost: DynamicRepost, actions: DynamicItemActions) {
    PersonRow(
        name = repost.name,
        avatar = repost.avatar,
        meta = repost.time,
        onClick = { actions.openLink("https://t.bilibili.com/${repost.id}") },
        onAvatar = { actions.openUser(repost.mid) },
    ) {
        DynamicRichText(repost.nodes, repost.text, dynamicId = repost.id, maxLines = 6)
    }
}

@Composable
private fun ReactionRow(reaction: DynamicReaction, actions: DynamicItemActions) {
    PersonRow(
        name = reaction.name,
        avatar = reaction.avatar,
        meta = reaction.action,
        onClick = { actions.openUser(reaction.mid) },
        onAvatar = null,
    )
}

@Composable
private fun PersonRow(
    name: String,
    avatar: String,
    meta: String,
    onClick: () -> Unit,
    onAvatar: (() -> Unit)?,
    content: @Composable () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val dpad = LocalDeviceProfile.current.input == BvInputMode.DPad
    Row(
        Modifier
            .fillMaxWidth()
            .bvFocus(scale = 1f, corner = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BvAvatar(
            url = avatar,
            size = 38.dp,
            modifier = if (onAvatar != null && !dpad) Modifier.clickable(onClick = onAvatar) else Modifier,
            fallbackText = name,
            shape = AvatarShape.Sunny,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                name,
                style = BvType.Label.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotBlank()) Text(meta, style = BvType.Meta, color = scheme.onSurfaceVariant, maxLines = 1)
            content()
        }
    }
}

@Composable
private fun PaneHint(text: String) {
    Text(
        text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        style = BvType.Small,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

// ---------- 操作 ----------

/** 触屏最下面一条：说点什么、转发、点赞。 */
@Composable
private fun DetailBar(item: DynamicItem, actions: DynamicItemActions, onWrite: () -> Unit, canComment: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val liked = DynamicMarks.likeOf(item).liked == true
    Row(
        Modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainer)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(if (canComment) R.string.dynamic2_say_something else R.string.dynamic2_comment_closed),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(scheme.surfaceContainerHighest)
                .then(if (canComment) Modifier.clickable(onClick = onWrite) else Modifier)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            style = BvType.Small,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
        if (item.id == null) return@Row
        if (item.footer?.canForward != false) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_share_outlined_24),
                contentDescription = stringResource(R.string.dynamic_forward),
                onClick = { actions.forward(item) },
            )
        }
        BvIconButton(
            icon = painterResource(if (liked) R.drawable.ic_thumb_up_24 else R.drawable.ic_thumb_up_outlined_24),
            contentDescription = stringResource(if (liked) R.string.dynamic2_unlike else R.string.dynamic2_like),
            onClick = { actions.like(item) },
            style = if (liked) BvIconButtonStyle.SecondaryTonal else BvIconButtonStyle.Standard,
        )
    }
}

/** 电视的一排操作按钮。 */
@Composable
private fun DetailButtons(
    item: DynamicItem,
    actions: DynamicItemActions,
    onWrite: () -> Unit,
    canComment: Boolean,
    modifier: Modifier,
) {
    val liked = DynamicMarks.likeOf(item).liked == true
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (item.id != null) {
            BvButton(
                text = stringResource(if (liked) R.string.dynamic2_unlike else R.string.dynamic2_like),
                onClick = { actions.like(item) },
                style = if (liked) BvButtonStyle.Filled else BvButtonStyle.Tonal,
                icon = painterResource(if (liked) R.drawable.ic_thumb_up_24 else R.drawable.ic_thumb_up_outlined_24),
            )
            if (item.footer?.canForward != false) {
                BvButton(
                    text = stringResource(R.string.dynamic_forward),
                    onClick = { actions.forward(item) },
                    style = BvButtonStyle.Tonal,
                    icon = painterResource(R.drawable.ic_share_outlined_24),
                )
            }
        }
        if (canComment) {
            BvButton(
                text = stringResource(R.string.comment_write),
                onClick = onWrite,
                style = BvButtonStyle.Tonal,
                icon = painterResource(R.drawable.ic_edit_24),
            )
        }
        BvButton(
            text = stringResource(R.string.common_more),
            onClick = { actions.openMenu(item) },
            style = BvButtonStyle.Tonal,
            icon = painterResource(R.drawable.ic_more_horiz_24),
        )
    }
}
