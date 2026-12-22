package com.github.mytv.bv.ui.feature.dynamic

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.DurationBadge
import com.github.mytv.bv.ui.designsystem.component.tvCardKeys
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.resizedImageUrl
import com.github.mytv.bv.viewmodel.dynamic.DynamicMarks
import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.user.DynamicAdditional
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicType

/** 正文 14sp 行高 1.55。 */
internal val DynamicBodyStyle = TextStyle(fontSize = 14.sp, lineHeight = 22.sp)
private val DynamicTitleStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
private val DynamicNameStyle = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)

/**
 * 动态卡（原型 dyn）：内边距 14、圆角 24，头像 38 + 名字 + 时间，内容，底部转发 / 评论 / 点赞。
 *
 * 触屏：点卡片打开，长按或右上角按钮出菜单，图片、链接、底部三个都能点。
 * 方向键：整张卡只有一个焦点，确认键打开，长按确认键出菜单，卡片里面的都不抢焦点。
 * 页面没有用 [DynamicActionScope] 包起来时，底部只显示数字，也没有菜单。
 */
@Composable
internal fun DynamicCard(
    item: DynamicItem,
    onClick: () -> Unit,
    onOpenOrig: (DynamicItem) -> Unit,
    onPictures: (List<Picture>, Int) -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    val actions = LocalDynamicActions.current
    val dpad = LocalDeviceProfile.current.input == BvInputMode.DPad
    val container by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "dynamicCard",
    )
    // 卡里字多，换成 secondaryContainer 底色时间和数字就看不清了，选中改用描边表示
    val outline by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0f),
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "dynamicCardOutline",
    )
    val openMenu: () -> Unit = { actions?.openMenu(item) }
    Column(
        modifier
            .fillMaxWidth()
            .bvFocus(scale = 1.02f, corner = 24.dp)
            .clip(RoundedCornerShape(24.dp))
            // 选中色动画在 Draw 阶段读取，避免每帧重组整张卡片
            .drawBehind { drawRect(container) }
            .border(2.dp, outline, RoundedCornerShape(24.dp))
            .then(
                if (dpad) Modifier
                    .tvCardKeys(onClick = onClick, onLongClick = openMenu)
                    .clickable(onClick = onClick)
                else Modifier.combinedClickable(
                    onClick = onClick,
                    onLongClick = if (actions != null) openMenu else null,
                )
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DynamicHeader(
            item,
            onAvatar = if (actions != null && !dpad && item.author.isUser) {
                { actions.openUser(item.author.mid) }
            } else null,
            onMore = if (actions != null && !dpad) openMenu else null,
        )
        DynamicBody(item, onOpenOrig = onOpenOrig, onPictures = onPictures, interactive = !dpad)
        if (item.footer != null) DynamicFooter(item, interactive = !dpad)
    }
}

/** 头像 + 名字 + 「{时间} · 投稿了视频」，右边是「更多」。 */
@Composable
internal fun DynamicHeader(
    item: DynamicItem,
    modifier: Modifier = Modifier,
    avatarSize: Dp = 38.dp,
    nameStyle: TextStyle = DynamicNameStyle,
    onAvatar: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvAvatar(
            url = item.author.avatar,
            size = avatarSize,
            modifier = if (onAvatar != null) Modifier.clickable(onClick = onAvatar) else Modifier,
            fallbackText = item.author.author,
        )
        Column(Modifier.weight(1f)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    item.author.author,
                    modifier = Modifier.weight(1f, fill = false),
                    style = nameStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (DynamicMarks.isPinned(item)) SmallBadge(stringResource(R.string.dynamic2_pinned_badge))
                if (DynamicMarks.isOnlySelf(item)) SmallBadge(stringResource(R.string.dynamic2_only_self))
                else if (item.badge.isNotBlank() && "仅自己" !in item.badge) SmallBadge(item.badge)
            }
            Text(
                item.metaText(),
                style = BvType.Meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing?.invoke()
        if (onMore != null) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_more_vert_24),
                contentDescription = stringResource(R.string.common_more),
                onClick = onMore,
                size = 36.dp,
                iconSize = 20.dp,
            )
        }
    }
}

@Composable
private fun SmallBadge(text: String) {
    Text(
        text,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        style = BvType.Badge,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        maxLines = 1,
    )
}

/**
 * 动态内容：正文、视频 / 图片 / 链接卡、话题、附带的投票和预约。
 *
 * @param full 详情页用：正文不截断，图片全部显示
 * @param interactive false 时里面的东西都不能点，也不拿焦点
 */
@Composable
internal fun DynamicBody(
    item: DynamicItem,
    onOpenOrig: (DynamicItem) -> Unit,
    onPictures: (List<Picture>, Int) -> Unit,
    full: Boolean = false,
    interactive: Boolean = true,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BodyTitle(item, full)
        if (item.type == DynamicType.None) {
            Text(
                item.bodyText().ifEmpty { stringResource(R.string.dynamic_source_missing) },
                style = DynamicBodyStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            DynamicRichText(
                item.nodes,
                item.bodyText(),
                dynamicId = item.id.orEmpty(),
                maxLines = if (full) Int.MAX_VALUE else 6,
            )
        }
        when (item.type) {
            DynamicType.Av, DynamicType.UgcSeason -> item.video?.let { DynamicVideoCard(it) }
            DynamicType.Pgc -> item.pgc?.let {
                DynamicLinkCard(cover = it.cover, title = it.title)
            }

            DynamicType.Draw -> item.draw?.images?.takeIf { it.isNotEmpty() }?.let { images ->
                DynamicImageGrid(
                    images,
                    onPictures.takeIf { interactive },
                    max = if (full) images.size else 9,
                )
            }

            DynamicType.Forward -> DynamicSource(item, onOpenOrig, onPictures, full, interactive)
            DynamicType.LiveRcmd -> item.liveRcmd?.let { DynamicLiveBody(it) }
            DynamicType.Article -> item.article?.covers?.firstOrNull()?.takeIf { it.isNotBlank() }
                ?.let { DynamicWideCover(it) }

            DynamicType.Common -> item.card?.let { card ->
                val actions = LocalDynamicActions.current
                DynamicLinkCard(
                    cover = card.cover,
                    title = card.title,
                    text = card.text,
                    label = card.label,
                    onClick = if (interactive && actions != null && card.url.isNotEmpty()) {
                        { actions.openLink(card.url) }
                    } else null,
                )
            }

            DynamicType.Word, DynamicType.None -> Unit
        }
        DynamicExtras(item, interactive)
    }
}

/** 图文、专栏的标题，视频和直播的标题在各自的卡里。 */
@Composable
private fun BodyTitle(item: DynamicItem, full: Boolean) {
    val title = when (item.type) {
        DynamicType.Draw -> item.draw?.title
        DynamicType.Article -> item.article?.title
        else -> null
    }
    if (title.isNullOrBlank()) return
    Text(
        title,
        style = DynamicBodyStyle.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = if (full) Int.MAX_VALUE else 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 正文下面的话题、投票、预约、带货等。 */
@Composable
internal fun DynamicExtras(item: DynamicItem, interactive: Boolean = true) {
    val actions = LocalDynamicActions.current.takeIf { interactive }
    item.topic?.let { topic ->
        Row(
            Modifier
                .then(if (actions != null) Modifier.bvFocus(corner = 10.dp) else Modifier)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(if (actions != null) Modifier.clickable { actions.openTopic(topic.name) } else Modifier)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_topic_24),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                topic.name,
                style = BvType.Label,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    when (val additional = item.additional) {
        null -> Unit
        is DynamicAdditional.Vote -> VoteCard(
            additional,
            onClick = if (actions != null) {
                { actions.openVote(additional.id, item.id.orEmpty()) }
            } else null,
        )

        is DynamicAdditional.Reserve -> ReserveCard(
            additional,
            onClick = if (actions != null) {
                { actions.reserve(item, additional) }
            } else null,
        )

        is DynamicAdditional.Card -> DynamicLinkCard(
            cover = additional.card.cover,
            title = additional.card.title,
            text = additional.card.text,
            label = additional.card.label,
            onClick = if (actions != null && additional.card.url.isNotEmpty()) {
                { actions.openLink(additional.card.url) }
            } else null,
        )

        is DynamicAdditional.Goods -> additional.items.take(3).forEach { goods ->
            DynamicLinkCard(
                cover = goods.cover,
                title = goods.title,
                text = goods.price.ifEmpty { goods.text },
                label = stringResource(R.string.dynamic2_goods),
                onClick = if (actions != null && goods.url.isNotEmpty()) {
                    { actions.openLink(goods.url) }
                } else null,
            )
        }
    }
}

// ---------- 各种内容 ----------

/** 视频、合集：封面 + 标题 + 播放弹幕。 */
@Composable
internal fun DynamicVideoCard(video: DynamicItem.DynamicVideoModule) {
    DynamicLinkCard(
        cover = video.cover,
        title = video.title,
        text = listOfNotNull(
            statText(video.play, R.string.ds_play_count),
            statText(video.danmaku, R.string.ds_danmaku_count),
        ).joinToString(" · "),
        duration = video.duration,
    )
}

/** 内嵌卡：左边封面 120，右边标题和说明。没有封面时只有文字。 */
@Composable
internal fun DynamicLinkCard(
    cover: String,
    title: String,
    text: String = "",
    label: String = "",
    duration: String = "",
    onClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.bvFocus(scale = 1.02f, corner = 16.dp) else Modifier)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerHigh)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (cover.isNotBlank()) {
            Box(
                Modifier
                    .width(120.dp)
                    .aspectRatio(16f / 10f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.surfaceContainerHighest)
            ) {
                AsyncImage(
                    model = cover.resizedImageUrl(ImageSize.SmallVideoCardCover),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (duration.isNotBlank()) {
                    DurationBadge(duration, Modifier.align(Alignment.BottomEnd).padding(5.dp))
                }
            }
        }
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = if (cover.isBlank()) 6.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                title,
                style = DynamicTitleStyle,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOf(label, text).filter { it.isNotBlank() }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(
                    meta,
                    style = BvType.Meta,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 图片网格：一张图按原来的比例，两张和四张排两列，其余三列。超过 [max] 张时最后一张显示「+N」。
 *
 * @param onPictures 为 null 时不能点，也不拿焦点
 */
@Composable
internal fun DynamicImageGrid(
    images: List<Picture>,
    onPictures: ((List<Picture>, Int) -> Unit)?,
    max: Int = 9,
) {
    val shown = images.take(max.coerceAtLeast(1))
    val single = shown.size == 1
    val columns = if (single) 1 else if (shown.size == 2 || shown.size == 4) 2 else 3
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        shown.chunked(columns).forEachIndexed { row, chunk ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                chunk.forEachIndexed { column, picture ->
                    val index = row * columns + column
                    val ratio = if (single && picture.width > 0 && picture.height > 0) {
                        (picture.width.toFloat() / picture.height).coerceIn(.8f, 1.9f)
                    } else 1f
                    Box(
                        Modifier
                            .weight(if (single && ratio < 1.2f) .66f else 1f)
                            .aspectRatio(ratio)
                            .then(if (onPictures != null) Modifier.bvFocus(scale = 1.05f, corner = 10.dp) else Modifier)
                            .clip(RoundedCornerShape(if (single) 16.dp else 10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .then(
                                if (onPictures != null) Modifier.clickable { onPictures(images, index) } else Modifier
                            )
                    ) {
                        AsyncImage(
                            // 一张图按原比例缩，九宫格是裁好的方图；点开大图仍用原图
                            model = picture.url.resizedImageUrl(
                                if (single) ImageSize.SeasonCoverThumbnail else ImageSize.PictureThumbnail
                            ),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (index == shown.lastIndex && images.size > shown.size) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = .45f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    stringResource(R.string.dynamic_more_images, images.size - shown.size),
                                    style = BvType.Section,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                    if (single && ratio < 1.2f) Spacer(Modifier.weight(.34f))
                }
                if (!single) repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** 被转发的那条：圆角 16，点它打开原动态。 */
@Composable
private fun DynamicSource(
    item: DynamicItem,
    onOpenOrig: (DynamicItem) -> Unit,
    onPictures: (List<Picture>, Int) -> Unit,
    full: Boolean,
    interactive: Boolean,
) {
    val source = item.orig
    if (source == null || source.type == DynamicType.None) {
        Text(
            source?.none?.text?.takeIf { it.isNotBlank() } ?: stringResource(R.string.dynamic_source_missing),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(12.dp),
            style = BvType.Small,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (interactive) Modifier.bvFocus(scale = 1.02f, corner = 16.dp) else Modifier)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .then(if (interactive) Modifier.clickable { onOpenOrig(source) } else Modifier)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (source.author.mid != -1L && source.author.author.isNotBlank()) {
            Text(
                stringResource(R.string.dynamic_at, source.author.author),
                style = BvType.Label.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DynamicBody(source, onOpenOrig, onPictures, full = full, interactive = interactive)
    }
}

/** 直播：标题 + 封面（左上「直播」角标，下播的变灰）+ 分区和人数。 */
@Composable
private fun DynamicLiveBody(live: DynamicItem.DynamicLiveRcmdModule) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            live.title,
            style = DynamicTitleStyle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box {
            DynamicWideCover(live.cover)
            LiveBadge(Modifier.align(Alignment.TopStart).padding(8.dp), living = live.living)
        }
        val meta = listOf(live.area, live.watched).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotEmpty()) {
            Text(meta, style = BvType.Meta, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
internal fun DynamicWideCover(cover: String) {
    AsyncImage(
        model = cover.resizedImageUrl(ImageSize.SmallVideoCardCover),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

@Composable
internal fun LiveBadge(modifier: Modifier = Modifier, living: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    Text(
        stringResource(if (living) R.string.dynamic_live else R.string.dynamic2_live_ended),
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (living) scheme.primary else Color.Black.copy(alpha = .6f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = BvType.Badge,
        color = if (living) scheme.onPrimary else Color.White,
    )
}

// ---------- 底部 ----------

/** 转发 / 评论 / 点赞。页面给了 [LocalDynamicActions] 才是按钮，否则只是数字。 */
@Composable
internal fun DynamicFooter(item: DynamicItem, modifier: Modifier = Modifier, interactive: Boolean = true) {
    val footer = item.footer ?: return
    val actions = LocalDynamicActions.current.takeIf { interactive && item.id != null }
    val like = DynamicMarks.likeOf(item)
    val liked = like.liked == true
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FooterStat(
            R.drawable.ic_share_outlined_24,
            if (footer.share > 0) formatCount(footer.share) else stringResource(R.string.dynamic_forward),
            stringResource(R.string.dynamic_forward),
            onClick = if (actions != null && footer.canForward) {
                { actions.forward(item) }
            } else null,
        )
        FooterStat(
            R.drawable.ic_comment_outlined_24,
            if (footer.comment > 0) formatCount(footer.comment) else stringResource(R.string.dynamic2_comments),
            stringResource(R.string.dynamic2_comments),
            onClick = if (actions != null) {
                { actions.comment(item) }
            } else null,
        )
        FooterStat(
            if (liked) R.drawable.ic_thumb_up_24 else R.drawable.ic_thumb_up_outlined_24,
            if (like.count > 0) formatCount(like.count) else stringResource(R.string.dynamic2_like),
            stringResource(if (liked) R.string.dynamic2_unlike else R.string.dynamic2_like),
            active = liked,
            onClick = if (actions != null) {
                { actions.like(item) }
            } else null,
        )
    }
}

@Composable
private fun FooterStat(
    icon: Int,
    text: String,
    label: String,
    active: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClickLabel = label, onClick = onClick) else Modifier)
            // 电视卡片里只是看数字，不用给点按留边；四列的空间页本来就窄，留了边最后一个数字会被挤掉
            .padding(horizontal = if (onClick != null) 10.dp else 0.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp), tint = color)
        Text(text, style = BvType.Label, color = color, maxLines = 1)
    }
}

// ---------- 电视 ----------

private val TvCardHeight = 264.dp

/**
 * 电视动态卡（原型 dynTv）：一排三张、一样高，方向键上下左右都落在相邻的卡上。
 * 确认键打开，长按确认键出菜单。
 */
@Composable
internal fun DynamicTvCard(item: DynamicItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val actions = LocalDynamicActions.current
    val effective = item.effective()
    val cover = item.coverUrl()
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .height(TvCardHeight)
            .bvFocus(scale = 1.04f, corner = 24.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(scheme.surfaceContainerLow)
            .tvCardKeys(onClick = onClick, onLongClick = { actions?.openMenu(item) })
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DynamicHeader(item, avatarSize = 34.dp)
        Text(
            tvCardText(item),
            style = DynamicBodyStyle,
            color = scheme.onSurface,
            maxLines = if (cover != null) 2 else 6,
            overflow = TextOverflow.Ellipsis,
            modifier = if (cover != null) Modifier else Modifier.weight(1f),
        )
        if (cover != null) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceContainerHigh)
            ) {
                AsyncImage(
                    model = cover.resizedImageUrl(ImageSize.SmallVideoCardCover),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                TvCoverBadge(effective, Modifier.align(Alignment.BottomEnd).padding(6.dp))
                effective.liveRcmd?.let {
                    LiveBadge(Modifier.align(Alignment.TopStart).padding(6.dp), living = it.living)
                }
            }
        }
        DynamicFooter(item, interactive = false)
    }
}

@Composable
private fun TvCoverBadge(item: DynamicItem, modifier: Modifier) {
    val text = when (item.type) {
        DynamicType.Av, DynamicType.UgcSeason -> item.video?.duration
        DynamicType.Draw -> item.draw?.images?.size?.takeIf { it > 1 }
            ?.let { stringResource(R.string.dynamic_images_count, it) }

        DynamicType.Article -> stringResource(R.string.dynamic_article)
        else -> null
    }
    if (!text.isNullOrBlank()) DurationBadge(text, modifier)
}

/** 转发的写成「转发的话 // @原作者：原标题」。 */
@Composable
private fun tvCardText(item: DynamicItem): String {
    val own = item.titleText().orEmpty()
    val source = item.orig
    if (item.type != DynamicType.Forward || source == null) return own
    val quoted = stringResource(R.string.dynamic2_quote, source.author.author, source.titleText().orEmpty())
    val words = item.word?.text.orEmpty()
    return if (words.isBlank()) quoted else "$words // $quoted"
}
