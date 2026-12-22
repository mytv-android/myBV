package com.github.mytv.bv.ui.feature.library

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvSearchField
import com.github.mytv.bv.ui.designsystem.component.BvSwitch
import com.github.mytv.bv.ui.designsystem.component.DurationBadge
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.offline.OfflineCard
import com.github.mytv.bv.ui.feature.offline.OfflineRow
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.feature.player.PlayerLaunchExtras
import com.github.mytv.bv.ui.feature.timeline.SubPageLoginPrompt
import com.github.mytv.bv.ui.feature.timeline.SubPageTvTitle
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.ui.navigation.LoginRoute
import com.github.mytv.bv.ui.navigation.PlayerRoute
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.formatHourMinSec
import com.github.mytv.bv.util.resizedImageUrl
import com.github.mytv.bv.viewmodel.user.BatchResult
import com.github.mytv.bv.viewmodel.user.PagedList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

/*
 * 历史、收藏、稍后再看三个页面共用的零件：一条内容怎么显示、分页列表的各种状态、
 * 可撤销的删除、电视焦点。
 */

/**
 * 一条内容在行和卡片里要显示的东西。
 *
 * @param badge 封面右下角，一般是时长
 * @param tag 封面右上角，例如「直播中」「番剧」
 * @param invalid 已失效：封面变淡
 * @param icon 没有封面时画这个图标
 */
@Immutable
internal class MediaUi(
    val title: String,
    val meta: String,
    val cover: String,
    val badge: String? = null,
    val tag: String? = null,
    val progress: Float? = null,
    val invalid: Boolean = false,
    val icon: Int? = null,
)

@Composable
internal fun BoxScope.MediaCover(ui: MediaUi) {
    if (ui.cover.isNotBlank()) {
        AsyncImage(
            model = ui.cover.resizedImageUrl(ImageSize.SmallVideoCardCover),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (ui.invalid) .35f else 1f),
        )
    } else if (ui.icon != null) {
        Icon(
            painterResource(ui.icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.Center),
        )
    }
    if (ui.tag != null) DurationBadge(ui.tag, Modifier.align(Alignment.TopEnd).padding(5.dp))
    if (!ui.badge.isNullOrEmpty()) DurationBadge(ui.badge, Modifier.align(Alignment.BottomEnd).padding(5.dp))
    val progress = ui.progress
    if (progress != null && progress > 0f) {
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(3.dp)
                .background(MaterialTheme.colorScheme.primary)
        )
    }
}

/** @param marked 非空时在多选 */
@Composable
internal fun MediaRow(
    ui: MediaUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverWidth: Dp = 124.dp,
    highlighted: Boolean = false,
    marked: Boolean? = null,
    trailing: (@Composable () -> Unit)? = null,
) = OfflineRow(
    title = ui.title,
    meta = ui.meta,
    onClick = onClick,
    onLongClick = onLongClick,
    modifier = modifier,
    coverWidth = coverWidth,
    highlighted = highlighted,
    marked = marked,
    trailing = trailing,
) { MediaCover(ui) }

@Composable
internal fun MediaCard(
    ui: MediaUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    marked: Boolean? = null,
) = OfflineCard(
    title = ui.title,
    meta = ui.meta,
    onClick = onClick,
    onLongClick = onLongClick,
    modifier = modifier,
    marked = marked,
) { MediaCover(ui) }

// ---------- 分页列表 ----------

/** 列表最后一格：露出来就接着加载；失败给重试；连着几页没有合适的，让用户决定要不要继续找。 */
@Composable
internal fun PageFooter(list: PagedList<*, *>) {
    val error = list.error
    when {
        error != null -> FooterAction(error.userMessage(), stringResource(R.string.common_retry), list::resume)
        list.stalled -> FooterAction(
            stringResource(R.string.library_stalled),
            stringResource(R.string.library_keep_looking),
            list::resume,
        )

        list.hasMore -> {
            LaunchedEffect(list.loading, list.items.size) { list.loadMore() }
            LoadMoreIndicator()
        }
    }
}

@Composable
private fun FooterAction(text: String, action: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text,
            style = BvType.Small,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        BvButton(text = action, onClick = onClick, style = BvButtonStyle.Tonal, height = 36.dp)
    }
}

/** 有内容时画 [content]，否则是整页的加载、失败或空提示。 */
@Composable
internal fun PagedBody(
    list: PagedList<*, *>,
    empty: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val error = list.error
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            list.items.isNotEmpty() -> content()
            error != null -> PageMessage(error.userMessage(), onRetry = list::resume)
            list.stalled -> PageFooter(list)
            list.loading || !list.loaded -> FullPageLoading()
            // 这一页的都被拿掉了，后面还有
            list.hasMore -> {
                LaunchedEffect(Unit) { list.loadMore() }
                FullPageLoading()
            }

            else -> PageMessage(empty)
        }
    }
}

/** 一组内容，[title] 为空时不画标题 */
@Immutable
internal class MediaGroup<T>(val title: String?, val items: List<T>)

@Composable
internal fun GroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = BvType.Section,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp),
    )
}

/** 触屏用的列表：[grid] 为 true 时排成网格（平板右栏），否则一行一条。 */
@Composable
internal fun <T : Any> MediaList(
    groups: List<MediaGroup<T>>,
    pages: PagedList<*, *>,
    keyOf: (T) -> Any,
    grid: Boolean,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    minCell: Dp = 180.dp,
    content: @Composable (T) -> Unit,
) {
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyVerticalGrid(
        columns = if (grid) GridCells.Adaptive(minCell) else GridCells.Fixed(1),
        state = state,
        modifier = modifier
            .fillMaxSize()
            .focusGroup(),
        contentPadding = if (grid) PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = bottom + 24.dp)
        else PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = bottom + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(if (grid) 16.dp else 4.dp),
    ) {
        groups.forEachIndexed { index, group ->
            if (group.title != null) {
                item(key = "group-$index", span = { GridItemSpan(maxLineSpan) }, contentType = "group") {
                    GroupTitle(group.title)
                }
            }
            items(group.items, key = { "item-${keyOf(it)}" }, contentType = { "item" }) { content(it) }
        }
        item(span = { GridItemSpan(maxLineSpan) }, contentType = "footer") { PageFooter(pages) }
    }
}

// ---------- 写操作 ----------

/**
 * 可以撤销的删除：先从界面上拿掉，提示消失后才提交。
 * 没提交成功就放回来，并写明原因。
 */
internal fun BvMessages.removeLater(
    text: String,
    undoLabel: String,
    list: PagedList<*, *>,
    keys: Collection<Any>,
    commit: suspend () -> Unit,
) {
    list.hide(keys)
    undoable(text, undoLabel, restore = { list.unhide(keys) }) {
        try {
            withContext(Dispatchers.IO) { commit() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            list.unhide(keys)
            show(e.userMessage(), durationMs = 5_000L)
        }
    }
}

/** 几个视频加到稍后再看之后怎么说，成功和失败分开写 */
internal fun Context.toViewResultText(result: BatchResult): String {
    val reason = result.error?.userMessage().orEmpty()
    return when {
        result.failed == 0 -> getString(R.string.library_toview_added, result.done)
        result.done == 0 -> getString(R.string.library_toview_failed, reason)
        else -> getString(R.string.library_toview_partial, result.done, result.failed, reason)
    }
}

// ---------- 播放 ----------

/** 直接进播放器。播放列表由 ViewModel 事先写好；[startMs] 从哪里开始 */
internal fun NavController.playDirect(
    aid: Long,
    cid: Long,
    title: String,
    part: String,
    cover: String,
    author: String,
    startMs: Long,
    vertical: Boolean = false,
) {
    PlayerLaunchExtras.put(aid, cover, author)
    navigate(
        PlayerRoute(
            aid = aid,
            cid = cid,
            title = title,
            partTitle = part,
            played = startMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
            isVerticalVideo = vertical,
        )
    )
}

/** 秒数写成 04:10 */
internal fun Int.asClock(): String = (this * 1000L).formatHourMinSec()

/** 一万以上写成 1.2万 */
internal fun Context.countText(value: Long): String {
    if (value < 10_000) return value.toString()
    val wan = value / 10_000.0
    val text = if (wan >= 100) wan.toLong().toString() else String.format(Locale.ROOT, "%.1f", wan).removeSuffix(".0")
    return getString(R.string.me_count_wan, text)
}

// ---------- 小零件 ----------

/** 没登录时的整页 */
@Composable
internal fun LibraryLogin(title: String, nav: NavController) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
    ) {
        if (LocalDeviceProfile.current.isTv) SubPageTvTitle(title)
        else PaneHeader(title, onBack = { nav.popBackStack() })
        SubPageLoginPrompt(
            onLogin = { nav.navigate(LoginRoute) { launchSingleTop = true } },
            modifier = Modifier.weight(1f),
        )
    }
}

/** 双面屏右屏的大封面：点中间的按钮打开 */
@Composable
internal fun BigCover(ui: MediaUi, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        MediaCover(ui)
        if (!ui.invalid) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_play_arrow_24),
                contentDescription = stringResource(R.string.library_open),
                onClick = onPlay,
                style = BvIconButtonStyle.Filled,
                size = 64.dp,
                iconSize = 36.dp,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

/** 搜索框：停下输入半秒后开始搜，按键盘上的搜索键立即搜。[value] 是正在搜的词 */
@Composable
internal fun LibrarySearchField(
    value: String,
    placeholder: String,
    onSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = false,
) {
    var text by rememberSaveable { mutableStateOf(value) }
    // 换收藏夹等操作会从外面清掉搜索词
    LaunchedEffect(value) { if (value.isEmpty()) text = "" }
    LaunchedEffect(text) {
        delay(500)
        onSearch(text)
    }
    BvSearchField(
        value = text,
        placeholder = placeholder,
        onValueChange = { text = it },
        onSearch = onSearch,
        autoFocus = autoFocus,
        modifier = modifier,
    )
}

/** 左栏里的开关 */
@Composable
internal fun SwitchRow(
    title: String,
    subtitle: String,
    icon: Int,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    BvListItem(
        title = title,
        subtitle = subtitle,
        icon = painterResource(icon),
        onClick = { onChange(!checked) },
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        trailing = { BvSwitch(checked = checked, onCheckedChange = null) },
        focusScale = 1.03f,
        modifier = modifier,
    )
}

/** 左栏里的一行动作 */
@Composable
internal fun ActionRow(
    title: String,
    icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    danger: Boolean = false,
    selected: Boolean = false,
    trailing: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    BvListItem(
        title = title,
        subtitle = subtitle,
        icon = painterResource(icon),
        iconContainerColor = if (danger) scheme.errorContainer else scheme.surfaceContainerHighest,
        iconContentColor = if (danger) scheme.onErrorContainer else scheme.onSurface,
        selected = selected,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        trailing = if (trailing != null) {
            { Text(trailing, style = BvType.Label, color = LocalContentColor.current.copy(alpha = .7f)) }
        } else null,
        focusScale = 1.03f,
        modifier = modifier,
    )
}

/** 列表顶部的提示条：左边说明，右边一个动作 */
@Composable
internal fun NoticeCard(
    icon: Int,
    title: String,
    text: String,
    action: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.tertiaryContainer)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = scheme.onTertiaryContainer,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = BvType.BodyBold, color = scheme.onTertiaryContainer)
            Text(
                text,
                style = BvType.Label,
                color = scheme.onTertiaryContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BvButton(text = action, onClick = onAction, height = 36.dp, horizontalPadding = 16.dp)
    }
}

// ---------- 电视焦点 ----------

/** 电视列表页的焦点：[on] 加在卡片上，[top] 加在标题行的第一个按钮上，[page] 加在页面根节点上。 */
@Immutable
internal class TvListFocus(
    private val target: String?,
    private val card: FocusRequester,
    val top: FocusRequester,
    private val last: MutableState<String?>,
    private val inside: MutableState<Boolean>,
) {
    val page: Modifier = Modifier.onFocusChanged { inside.value = it.hasFocus }

    fun on(key: Any): Modifier = if (key.toString() == target) Modifier.focusRequester(card) else Modifier

    /**
     * 标题行用，从下面上来时落在 [top] 上。
     * 要回到标题行的某个按钮时不能带默认落点，不然给那个按钮的焦点也会被改到 [top] 上。
     */
    val restorer: Modifier =
        Modifier.focusRestorer(if (target.isTvButtonKey()) FocusRequester.Default else top)

    /** 记住点开的是哪一张，回来时焦点还在它上面 */
    fun opened(key: Any) {
        last.value = key.toString()
    }
}

/** 标题行里会打开新页面的按钮，在 [TvListFocus.on] 和 [TvListFocus.opened] 里和卡片一样用 */
internal fun tvButtonKey(name: String): String = "$TV_BUTTON_PREFIX$name"

private fun String?.isTvButtonKey(): Boolean = this != null && startsWith(TV_BUTTON_PREFIX)

private const val TV_BUTTON_PREFIX = "button:"

/**
 * 进页面、删掉几张、退出多选之后，焦点要有着落；还在页面里时不抢。
 *
 * @param ready 列表读完了
 * @param busy 正在搜索或多选，不要动焦点
 */
@Composable
internal fun rememberTvListFocus(keys: List<Any>, ready: Boolean, busy: Boolean): TvListFocus {
    val last = rememberSaveable { mutableStateOf<String?>(null) }
    val inside = remember { mutableStateOf(false) }
    val card = remember { FocusRequester() }
    val top = remember { FocusRequester() }
    val target = last.value?.takeIf { key -> key.isTvButtonKey() || keys.any { it.toString() == key } }
        ?: keys.firstOrNull()?.toString()
    LaunchedEffect(ready, keys.size, busy) {
        withFrameNanos { }
        if (!ready || busy || inside.value) return@LaunchedEffect
        if (!card.tryRequestFocus()) top.tryRequestFocus()
    }
    return remember(target) { TvListFocus(target, card, top, last, inside) }
}
