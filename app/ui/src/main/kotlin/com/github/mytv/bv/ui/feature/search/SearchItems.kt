package com.github.mytv.bv.ui.feature.search

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.carddata.VideoCardData
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvQrLinkDialog
import com.github.mytv.bv.ui.designsystem.component.CardFrame
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.PosterCard
import com.github.mytv.bv.ui.designsystem.component.VideoCard
import com.github.mytv.bv.ui.designsystem.component.VideoRow
import com.github.mytv.bv.ui.designsystem.focus.focusRing
import com.github.mytv.bv.ui.designsystem.focus.showFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.comment.BvLinkOpener
import com.github.mytv.bv.ui.feature.comment.rememberBvLinkOpener
import com.github.mytv.bv.ui.feature.dynamic.formatCount
import com.github.mytv.bv.ui.feature.live.LiveBadge
import com.github.mytv.bv.ui.feature.message.copyText
import com.github.mytv.bv.ui.feature.space.FollowButton
import com.github.mytv.bv.ui.feature.space.FollowStates
import com.github.mytv.bv.ui.feature.space.RelationMenu
import com.github.mytv.bv.ui.feature.space.rememberFollowStates
import com.github.mytv.bv.ui.navigation.DynamicDetailRoute
import com.github.mytv.bv.ui.navigation.LivePlayerRoute
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.navigation.SpaceRoute
import com.github.mytv.bv.ui.navigation.openVideo
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.rememberBvHapticAction
import com.github.mytv.bv.util.resizedImageUrl
import dev.aaa1115910.biliapi.entity.search.SearchItem
import dev.aaa1115910.biliapi.repositories.SearchRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

// ---------- 打开 ----------

/** 打开搜索结果和直达项。打开结果时把关键词记进历史，直达的不记。 */
@Stable
internal class SearchActions(
    private val nav: NavController,
    private val state: SearchUiState,
    private val repository: SearchRepository,
    private val links: BvLinkOpener,
    private val messages: BvMessages,
    private val context: Context,
    private val scope: CoroutineScope,
    private val isTv: Boolean,
    val follow: FollowStates,
) {
    internal var qrLink by mutableStateOf<String?>(null)
    private var resolving = false

    fun open(item: SearchItem) {
        state.recordSubmitted()
        when (item) {
            is SearchItem.Video -> nav.openVideo(item.aid)
            is SearchItem.Pgc -> nav.navigate(SeasonRoute(seasonId = item.seasonId))
            is SearchItem.User -> openSpace(item.mid)
            is SearchItem.LiveRoom -> openRoom(item.roomId)
            is SearchItem.Anchor -> if (item.isLive) openRoom(item.roomId) else openSpace(item.mid)
            is SearchItem.Article -> openArticle(item.id)
        }
    }

    fun openVideo(aid: Long) {
        state.recordSubmitted()
        nav.openVideo(aid)
    }

    fun openSpace(mid: Long) = nav.navigate(SpaceRoute(mid))

    fun openRoom(id: Long) = nav.navigate(LivePlayerRoute(id.toInt()))

    fun openTarget(target: SearchTarget) {
        when (target) {
            is SearchTarget.User -> openSpace(target.mid)
            is SearchTarget.Room -> openRoom(target.id)
            is SearchTarget.Article -> openArticle(target.id)
            is SearchTarget.Link -> if (target.isShortLink) openShortLink(target.url) else links.open(target.url)
        }
    }

    /** 专栏在动态详情里看；找不到对应的动态就按网页打开。 */
    private fun openArticle(id: Long) = resolve {
        val dynamicId = runCatching { repository.getArticleDynamicId(id) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrDefault("")
        val opened: () -> Unit = {
            if (dynamicId.isNotEmpty()) nav.navigate(DynamicDetailRoute(dynamicId))
            else links.open("https://www.bilibili.com/read/cv$id")
        }
        opened
    }

    private fun openShortLink(url: String) = resolve {
        val full = runCatching { repository.resolveShortLink(url) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        val target = full?.let(::directTarget)
        val opened: () -> Unit = {
            if (target == null || target.isShortLink) messages.show(context.getString(R.string.search_open_failed))
            else openTarget(target)
        }
        opened
    }

    /** 要先问一次服务器才知道打开什么；等的时候再点不会打开两次。 */
    private fun resolve(block: suspend () -> (() -> Unit)) {
        if (resolving) return
        resolving = true
        scope.launch {
            val open = try {
                withContext(Dispatchers.IO) { block() }
            } finally {
                resolving = false
            }
            open()
        }
    }

    /** 触屏复制链接，电视显示二维码。 */
    fun share(item: SearchItem) {
        val link = item.link
        if (isTv) {
            qrLink = link
        } else {
            context.copyText(link)
            messages.show(context.getString(R.string.common_copied))
        }
    }

    fun copyUid(mid: Long) {
        context.copyText(mid.toString())
        messages.show(context.getString(R.string.common_copied))
    }
}

@Composable
internal fun rememberSearchActions(nav: NavController, state: SearchUiState): SearchActions {
    val repository: SearchRepository = koinInject()
    val links = rememberBvLinkOpener()
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isTv = LocalDeviceProfile.current.isTv
    val follow = rememberFollowStates()
    val actions = remember(nav, state, repository, links, messages, context, scope, isTv, follow) {
        SearchActions(nav, state, repository, links, messages, context, scope, isTv, follow)
    }
    actions.qrLink?.let { link ->
        BvQrLinkDialog(
            title = stringResource(R.string.comment_link_qr),
            link = link,
            onDismiss = { actions.qrLink = null },
        )
    }
    return actions
}

private val SearchItem.link: String
    get() = when (this) {
        is SearchItem.Video -> "https://www.bilibili.com/video/av$aid"
        is SearchItem.Pgc -> "https://www.bilibili.com/bangumi/play/ss$seasonId"
        is SearchItem.User -> "https://space.bilibili.com/$mid"
        is SearchItem.LiveRoom -> "https://live.bilibili.com/$roomId"
        is SearchItem.Anchor -> "https://live.bilibili.com/$roomId"
        is SearchItem.Article -> "https://www.bilibili.com/read/cv$id"
    }

internal val SearchItem.displayTitle: String
    get() = when (this) {
        is SearchItem.Video -> title
        is SearchItem.Pgc -> title
        is SearchItem.User -> name
        is SearchItem.LiveRoom -> title
        is SearchItem.Anchor -> name
        is SearchItem.Article -> title
    }

/** 这条结果是谁的。 */
internal class SearchPerson(val mid: Long, val name: String)

internal val SearchItem.person: SearchPerson?
    get() = when (this) {
        is SearchItem.Video -> SearchPerson(authorMid, author)
        is SearchItem.User -> SearchPerson(mid, name)
        is SearchItem.LiveRoom -> SearchPerson(anchorMid, anchor)
        is SearchItem.Anchor -> SearchPerson(mid, name)
        is SearchItem.Article -> SearchPerson(authorMid, author)
        is SearchItem.Pgc -> null
    }?.takeIf { it.mid > 0L }

internal fun SearchItem.Video.toCard() = VideoCardData(
    avid = aid,
    title = title,
    cover = cover,
    upName = author,
    play = play,
    danmaku = danmaku,
    time = duration * 1000L,
    pubTime = pubTime.toInt(),
    upMid = authorMid.takeIf { it > 0L },
)

// ---------- 长按菜单 ----------

/** 除视频外（视频卡自带菜单）的结果共用的长按菜单。 */
@Composable
private fun SearchItemMenu(
    item: SearchItem,
    actions: SearchActions,
    extra: List<BvAction>,
    onDismiss: () -> Unit,
) {
    val person = item.person
    val follow = actions.follow
    var relation by remember { mutableStateOf(false) }
    LaunchedEffect(person?.mid) { person?.let { follow.ensure(it.mid) } }
    if (relation && person != null) {
        RelationMenu(person.mid, person.name, follow, onDismiss)
        return
    }
    val isTv = LocalDeviceProfile.current.isTv
    val menu = buildList {
        val roomId = (item as? SearchItem.User)?.liveRoomId ?: 0L
        if (roomId > 0L) {
            add(BvAction(stringResource(R.string.search_enter_live), R.drawable.ic_live_tv_24) { actions.openRoom(roomId) })
        }
        if (person != null) {
            if (item !is SearchItem.User) {
                add(BvAction(stringResource(R.string.ds_card_menu_up), R.drawable.ic_person_outlined_24) { actions.openSpace(person.mid) })
            }
            if (!follow.isSelf(person.mid)) {
                if (follow.of(person.mid)?.followed == true) {
                    add(
                        BvAction(
                            stringResource(R.string.search_follow_settings),
                            R.drawable.ic_person_24,
                            closeOnClick = false,
                        ) { relation = true }
                    )
                } else {
                    add(BvAction(stringResource(R.string.space_follow), R.drawable.ic_person_add_24) { follow.follow(person.mid) })
                }
            }
        }
        add(
            BvAction(
                stringResource(if (isTv) R.string.search_show_qr else R.string.search_copy_link),
                if (isTv) R.drawable.ic_qr_code_24 else R.drawable.ic_link_24,
            ) { actions.share(item) }
        )
        if (item is SearchItem.User && !isTv) {
            add(BvAction(stringResource(R.string.search_copy_uid), R.drawable.ic_content_copy_24) { actions.copyUid(item.mid) })
        }
        addAll(extra)
    }
    BvActionMenu(actions = menu, onDismiss = onDismiss, title = item.displayTitle)
}

// ---------- 各类结果的卡片 ----------

/** Row = 手机和窄栏里的行；Card = 平板网格；Tv = 电视网格，卡片里不放单独的按钮。 */
internal enum class SearchItemStyle { Row, Card, Tv }

/** 任意一条搜索结果。[menuExtra] 接在长按菜单最后。 */
@Composable
internal fun SearchItemView(
    item: SearchItem,
    actions: SearchActions,
    style: SearchItemStyle,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    menuExtra: List<BvAction> = emptyList(),
    onClick: () -> Unit = { actions.open(item) },
) {
    var menu by remember { mutableStateOf(false) }
    val longClick = { menu = true }
    val sized = if (width != null) modifier.width(width) else modifier
    when (item) {
        is SearchItem.Video -> {
            val card = remember(item) { item.toCard() }
            val isTv = LocalDeviceProfile.current.isTv
            val share = BvAction(
                stringResource(if (isTv) R.string.search_show_qr else R.string.search_copy_link),
                if (isTv) R.drawable.ic_qr_code_24 else R.drawable.ic_link_24,
            ) { actions.share(item) }
            val more = { listOf(share) + menuExtra }
            if (style == SearchItemStyle.Row) VideoRow(card, onClick, modifier, menuActions = more)
            else VideoCard(card, onClick, modifier, width = width, showStats = true, menuActions = more)
        }

        is SearchItem.Pgc -> if (style == SearchItemStyle.Tv) {
            PosterCard(
                title = item.title,
                cover = item.cover,
                onClick = onClick,
                modifier = modifier,
                width = width,
                rating = item.scoreText,
                subtitle = item.meta(),
                onLongClick = longClick,
            )
        } else {
            PgcRow(item, onClick, longClick, sized)
        }

        is SearchItem.User -> PersonRow(
            avatar = item.avatar,
            name = item.name,
            isLive = item.liveRoomId > 0L,
            meta = userMeta(item),
            description = item.verified.ifBlank { item.sign },
            onClick = onClick,
            onLongClick = longClick,
            modifier = sized,
            card = style != SearchItemStyle.Row,
            trailing = if (style == SearchItemStyle.Tv) null else ({ FollowButton(item.mid, item.name, actions.follow) }),
        )

        is SearchItem.Anchor -> PersonRow(
            avatar = item.avatar,
            name = item.name,
            isLive = item.isLive,
            meta = stringResource(R.string.search_user_fans, formatCount(item.fans)),
            description = item.area,
            onClick = onClick,
            onLongClick = longClick,
            modifier = sized,
            card = style != SearchItemStyle.Row,
            trailing = if (style == SearchItemStyle.Tv) null else ({ FollowButton(item.mid, item.name, actions.follow) }),
        )

        is SearchItem.LiveRoom -> if (style == SearchItemStyle.Row) {
            LiveRow(item, onClick, longClick, sized)
        } else {
            LiveCard(item, onClick, longClick, modifier, width)
        }

        is SearchItem.Article -> if (style == SearchItemStyle.Row) {
            ArticleRow(item, onClick, longClick, sized)
        } else {
            ArticleCard(item, onClick, longClick, modifier, width)
        }
    }
    if (menu && item !is SearchItem.Video) SearchItemMenu(item, actions, menuExtra, onDismiss = { menu = false })
}

/** 整行可点、可长按。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PressRow(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    card: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val show = showFocus(focused)
    Row(
        modifier
            .fillMaxWidth()
            .zIndex(if (show) 1f else 0f)
            .focusRing(show, 20.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (card) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent)
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = rememberBvHapticAction { onClick() },
                onLongClick = onLongClick,
            )
            .padding(if (card) PaddingValues(12.dp) else PaddingValues(vertical = 4.dp)),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun RowTitle(text: String, modifier: Modifier = Modifier, maxLines: Int = 2) {
    Text(
        text,
        modifier = modifier,
        style = BvType.CardTitle,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun RowMeta(text: String, modifier: Modifier = Modifier, maxLines: Int = 1) {
    if (text.isEmpty()) return
    Text(
        text,
        modifier = modifier,
        style = BvType.Meta,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun RowCover(url: String, width: Dp, ratio: Float, content: @Composable () -> Unit = {}) {
    Box(
        Modifier
            .width(width)
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        if (url.isNotEmpty()) {
            AsyncImage(
                model = url.resizedImageUrl(ImageSize.SmallVideoCardCover),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        content()
    }
}

private val SearchItem.Pgc.scoreText: String?
    get() = score.takeIf { it > 0f }?.toString()

private fun SearchItem.Pgc.meta(): String = listOf(typeName, area, styles).filter { it.isNotBlank() }.joinToString(" · ")

/** 番剧 / 影视：海报 + 标题、评分、类型和更新进度。 */
@Composable
private fun PgcRow(item: SearchItem.Pgc, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier) {
    PressRow(onClick, onLongClick, modifier, card = true) {
        RowCover(item.cover, width = 84.dp, ratio = 3f / 4f)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                item.title,
                style = BvType.Body.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            RowMeta(item.meta())
            RowMeta(item.progress)
            item.scoreText?.let {
                Text(
                    stringResource(R.string.search_score, it),
                    style = BvType.Label.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
internal fun userMeta(item: SearchItem.User): String = listOfNotNull(
    item.fans?.let { stringResource(R.string.search_user_fans, formatCount(it)) },
    item.archives?.let { stringResource(R.string.search_user_archives, formatCount(it)) },
    item.level.takeIf { it > 0 }?.let { stringResource(R.string.search_user_level, it) },
).joinToString(" · ")

/** UP 主、主播。 */
@Composable
private fun PersonRow(
    avatar: String,
    name: String,
    isLive: Boolean,
    meta: String,
    description: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
    card: Boolean,
    trailing: (@Composable () -> Unit)?,
) {
    PressRow(onClick, onLongClick, modifier, card) {
        BvAvatar(url = avatar, size = 48.dp, fallbackText = name)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name,
                    modifier = Modifier.weight(1f, fill = false),
                    style = BvType.BodyBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isLive) LiveBadge()
            }
            RowMeta(meta)
            RowMeta(description)
        }
        trailing?.invoke()
    }
}

@Composable
private fun liveMeta(item: SearchItem.LiveRoom): String =
    listOf(item.anchor, item.area).filter { it.isNotBlank() }.joinToString(" · ")

@Composable
private fun LiveRow(item: SearchItem.LiveRoom, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier) {
    PressRow(onClick, onLongClick, modifier) {
        RowCover(item.cover, width = 128.dp, ratio = 16f / 10f) { LiveBadge(Modifier.padding(6.dp)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            RowTitle(item.title)
            RowMeta(liveMeta(item))
            if (item.online > 0) RowMeta(stringResource(R.string.search_live_online, formatCount(item.online)))
        }
    }
}

@Composable
private fun LiveCard(
    item: SearchItem.LiveRoom,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
    width: Dp?,
) {
    CardFrame(
        cover = item.cover,
        aspectRatio = 16f / 10f,
        onClick = onClick,
        modifier = modifier,
        width = width,
        onLongClick = onLongClick,
        coverContent = {
            LiveBadge(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
            )
        },
    ) {
        RowTitle(item.title)
        RowMeta(
            listOf(
                liveMeta(item),
                if (item.online > 0) stringResource(R.string.search_live_online, formatCount(item.online)) else "",
            ).filter { it.isNotEmpty() }.joinToString(" · ")
        )
    }
}

@Composable
private fun articleMeta(item: SearchItem.Article): String = listOf(
    item.author,
    item.category,
    stringResource(R.string.search_article_view, formatCount(item.view)),
).filter { it.isNotBlank() }.joinToString(" · ")

@Composable
private fun ArticleRow(item: SearchItem.Article, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier) {
    PressRow(onClick, onLongClick, modifier) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            RowTitle(item.title)
            RowMeta(item.summary, maxLines = 2)
            RowMeta(articleMeta(item))
        }
        if (item.cover.isNotEmpty()) RowCover(item.cover, width = 112.dp, ratio = 4f / 3f)
    }
}

@Composable
private fun ArticleCard(
    item: SearchItem.Article,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
    width: Dp?,
) {
    CardFrame(
        cover = item.cover,
        aspectRatio = 16f / 10f,
        onClick = onClick,
        modifier = modifier,
        width = width,
        onLongClick = onLongClick,
        coverContent = {
            // 没有封面的专栏，用摘要占住封面的位置
            if (item.cover.isEmpty()) RowMeta(item.summary, Modifier.padding(14.dp), maxLines = 6)
        },
    ) {
        RowTitle(item.title)
        RowMeta(articleMeta(item))
    }
}
