package com.github.mytv.bv.ui.feature.dynamic

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import dev.aaa1115910.biliapi.entity.user.DynamicType
import dev.aaa1115910.biliapi.entity.user.FollowedUser
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.AvatarShape
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.toComposeShape
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.DynamicDetailRoute
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.navigation.openVideo
import com.github.mytv.bv.ui.puremode.PureModeState
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.home.DynamicViewModel
import com.github.mytv.bv.viewmodel.user.FollowViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

/** 电视顶部标签：全部 / 视频 / 图文。 */
internal enum class DynamicKind(@param:StringRes val label: Int) {
    All(R.string.dynamic_all),
    Video(R.string.dynamic_filter_video),
    Image(R.string.dynamic_filter_image);

    fun matches(item: DynamicItem): Boolean {
        val type = item.effective().type
        return when (this) {
            All -> true
            Video -> type == DynamicType.Av || type == DynamicType.Pgc
            Image -> type == DynamicType.Draw || type == DynamicType.Article || type == DynamicType.Word
        }
    }
}

/** 纯净模式首页只保留关注视频与关注主播；直播作为二级页打开。 */
@Composable
internal fun PureHomeTabs(onLive: () -> Unit, modifier: Modifier = Modifier) {
    val selectOnFocus = LocalDeviceProfile.current.isTv
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BvChip(
            text = stringResource(R.string.home_tab_following),
            selected = true,
            onClick = {},
            selectOnFocus = selectOnFocus,
        )
        BvChip(
            text = stringResource(R.string.nav_live),
            selected = false,
            onClick = onLive,
            selectOnFocus = selectOnFocus,
        )
    }
}

/** 电视按日期分组：今天 / 昨天 / 更早。 */
internal enum class DynamicDateGroup(@param:StringRes val label: Int) {
    Today(R.string.dynamic_today),
    Yesterday(R.string.dynamic_yesterday),
    Earlier(R.string.dynamic_earlier),
}

/** 转发动态按原动态归类。 */
internal fun DynamicItem.effective(): DynamicItem =
    if (type == DynamicType.Forward) orig ?: this else this

/**
 * 纯净模式下这条动态能不能看：作者（转发取原作者）必须已关注；番剧 / 影视没有 UP 主，
 * 直播推荐卡是算法推的陌生直播间，都不放行。已关注 UP 主的图文、文字、专栏动态照常显示。
 */
internal fun PureModeState.allowsDynamic(item: DynamicItem): Boolean {
    if (!enabled) return true
    val effective = item.effective()
    if (!allows(effective.author.mid)) return false
    return effective.type != DynamicType.Pgc && effective.type != DynamicType.LiveRcmd
}

private val TimeOfDayRegex = Regex("^\\d{1,2}:\\d{2}$")

/**
 * 按接口返回的发布时间文字分组（接口给的是「刚刚」「5分钟前」「3小时前」「昨天 21:30」「10月12日」等）。
 */
internal fun DynamicItem.dateGroup(): DynamicDateGroup {
    val time = author.pubTime.trim()
    return when {
        time.startsWith("昨天") -> DynamicDateGroup.Yesterday
        time.isEmpty() || time.contains("刚刚") || time.contains("分钟前") || time.contains("小时前") ||
            time.startsWith("今天") || TimeOfDayRegex.matches(time) -> DynamicDateGroup.Today

        else -> DynamicDateGroup.Earlier
    }
}

/** 卡片封面：视频 / 番剧封面、图文第一张图、直播封面、专栏封面；转发取原动态的。没有时为 null。 */
internal fun DynamicItem.coverUrl(): String? = when (type) {
    DynamicType.Av -> video?.cover
    DynamicType.Pgc -> pgc?.cover
    DynamicType.Draw -> draw?.images?.firstOrNull()?.url
    DynamicType.LiveRcmd -> liveRcmd?.cover
    DynamicType.Article -> article?.covers?.firstOrNull()
    DynamicType.Forward -> orig?.coverUrl()
    DynamicType.Word, DynamicType.None, DynamicType.UgcSeason -> null
}?.takeIf { it.isNotBlank() }

/** 卡片 / 详情的标题文字。 */
internal fun DynamicItem.titleText(): String? = when (type) {
    DynamicType.Av -> video?.title
    DynamicType.Pgc -> pgc?.title
    DynamicType.Draw -> draw?.title?.takeIf { it.isNotBlank() } ?: draw?.text
    DynamicType.Word -> word?.text
    DynamicType.LiveRcmd -> liveRcmd?.title
    DynamicType.Article -> article?.title
    DynamicType.Forward -> word?.text?.takeIf { it.isNotBlank() } ?: orig?.titleText()
    DynamicType.None -> none?.text
    DynamicType.UgcSeason -> null
}?.takeIf { it.isNotBlank() }

/** 「投稿了视频」等；接口带了动作文字时用接口的。 */
@Composable
internal fun DynamicItem.actionText(): String = author.pubAction.takeIf { it.isNotBlank() } ?: stringResource(
    when (type) {
        DynamicType.Av -> R.string.dynamic_action_video
        DynamicType.Forward -> R.string.dynamic_action_forward
        DynamicType.Article -> R.string.dynamic_action_article
        DynamicType.LiveRcmd -> R.string.dynamic_action_live
        DynamicType.Pgc -> R.string.dynamic_action_pgc
        else -> R.string.dynamic_action_dynamic
    }
)

/** 「2 小时前 · 投稿了视频」。 */
@Composable
internal fun DynamicItem.metaText(): String {
    val action = actionText()
    val time = author.pubTime.trim()
    return if (time.isEmpty()) action else stringResource(R.string.dynamic_meta, time, action)
}

/** 数字缩写：1.2万 / 3.4亿。 */
@Composable
internal fun formatCount(count: Int): String = when {
    count >= 100_000_000 -> stringResource(R.string.dynamic_count_yi, trimDecimal(count / 100_000_000f))
    count >= 10_000 -> stringResource(R.string.dynamic_count_wan, trimDecimal(count / 10_000f))
    else -> count.coerceAtLeast(0).toString()
}

private fun trimDecimal(value: Float): String = String.format(Locale.US, "%.1f", value).removeSuffix(".0")

/** 「1.2万播放」：接口给的已经是带单位的文字（App 接口可能已带「观看」），以数字 / 万 / 亿结尾时才补后缀。 */
@Composable
internal fun statText(raw: String, @StringRes format: Int): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val last = text.last()
    return if (last.isDigit() || last == '万' || last == '亿') stringResource(format, text) else text
}

/**
 * 打开一条动态（旧手机 DynamicScreen.onClickDynamicItem）：视频进视频详情（番剧稿件进番剧详情），
 * 番剧进番剧详情，其他进动态详情；没有 id 时提示「原动态不存在」。
 */
internal fun openDynamic(nav: NavController, context: Context, item: DynamicItem) {
    when (item.type) {
        DynamicType.Av -> item.video?.let { video ->
            val seasonId = video.seasonId?.takeIf { it > 0 }
            if (seasonId != null) {
                nav.navigate(SeasonRoute(seasonId = seasonId, epId = video.epid?.takeIf { it > 0 }))
            } else {
                nav.openVideo(video.aid)
            }
        }

        DynamicType.Pgc -> item.pgc?.let { pgc ->
            val seasonId = pgc.seasonId.takeIf { it > 0 }
            val epId = pgc.epid.takeIf { it > 0 }
            if (seasonId != null || epId != null) nav.navigate(SeasonRoute(seasonId = seasonId, epId = epId))
        }

        else -> {
            val id = item.id
            if (!id.isNullOrBlank()) {
                nav.navigate(DynamicDetailRoute(id))
            } else {
                Toast.makeText(context, R.string.dynamic_source_missing, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/**
 * 把评论区切换到 [item]：等正在进行的加载结束后再刷新，避免旧请求与新评论区交错。
 */
internal fun CommentViewModel.showCommentsOf(item: DynamicItem): Job = viewModelScope.launch {
    snapshotFlow { updatingComments }.first { !it }
    commentId = item.commentId
    commentType = item.commentType
    if (item.commentId == 0L) {
        comments.clear()
        hasMoreComments = false
    } else {
        viewModelScope.launch { refreshComments() }
    }
}

/** 评论区加载更多（列表快到底部时调用）。 */
internal fun CommentViewModel.loadMoreCommentsIfNeeded() {
    if (commentId == 0L || !hasMoreComments || updatingComments || refreshingComments) return
    viewModelScope.launch { loadMoreComment() }
}

/**
 * 动态页三端共享的状态（ViewModel 在 DynamicScreen 里创建）。
 * 加载入口是 ViewModel 的 loadAllPage / loadSpacePage（各自只允许一页在途，换 UP 时取消），
 * 在 viewModelScope（主线程）上调用：DynamicViewModel 会直接写 SnapshotStateList。
 */
@Stable
internal class DynamicPageState(
    val vm: DynamicViewModel,
    val follow: FollowViewModel,
    val commentVm: CommentViewModel,
    /** 纯净模式下的首页视图：固定只看视频投稿，不显示类型标签。 */
    val videoOnly: Boolean = false,
    /** 纯净模式状态；关注名单刷新后列表要重新过滤，所以用 State 而不是一次性快照。 */
    private val pureMode: State<PureModeState> = mutableStateOf(PureModeState()),
) {
    /** 只看某个 UP 主（null = 全部）。选了 UP 走空间动态接口，否则看关注动态流。 */
    var upFilter by mutableStateOf<Long?>(null)
        private set

    /** 电视标签：全部 / 视频 / 图文。切标签走 [selectKind]，别直接赋值。 */
    var kind by mutableStateOf(if (videoOnly) DynamicKind.Video else DynamicKind.All)
        private set

    /** 平板右栏显示的动态。 */
    var selected by mutableStateOf<DynamicItem?>(null)
        private set

    var pulling by mutableStateOf(false)
        private set

    private var autoLoads = 0
    /** 上一次自动加载后筛选后的条数；没有变化说明刚拉的这一页对当前筛选毫无贡献。 */
    private var autoFilledItems = -1
    private var commentJob: Job? = null

    val isLogin: Boolean get() = vm.isLogin
    val loading: Boolean get() = if (upFilter != null) vm.loadingSpace else vm.loadingAll

    /** 最近一次加载失败的信息；为 null 且列表为空时才是「真的没有动态」。 */
    val loadError: String? get() = if (upFilter != null) vm.spaceError else vm.allError

    private val hasMore: Boolean get() = if (upFilter != null) vm.spaceHasMore else vm.allHasMore

    /**
     * 列表为空时的提示（字符串资源 id）：带着筛选（UP 主 / 类型）就别把「没有符合条件的动态」
     * 说成「还没有动态」。
     *
     * 这里不能写 `@get:StringRes`：Kotlin 只让 `@get:` 落在有 backing field 的属性上，
     * 而 [androidx.annotation.StringRes] 的 Java @Target 里没有 property，
     * 直接写 `@StringRes` 也会因为找不到可用 target 报错。要保留 lint 检查就照
     * AppearanceSettings.labelRes() 的写法换成带 @StringRes 的函数。
     */
    val emptyMessageRes: Int
        get() = if (!videoOnly && (upFilter != null || kind != DynamicKind.All)) {
            R.string.dynamic_filter_empty
        } else {
            R.string.dynamic_empty
        }

    /** 头像行：关注列表前 20 个（FollowViewModel 的顺序）。 */
    val ups: List<FollowedUser> by derivedStateOf { follow.followedUsers.take(20) }

    /**
     * 选了 UP 就读该 UP 的空间动态，否则读关注动态流。
     *
     * 关注动态流是分页的，不活跃的 UP 动态可能远在几十页之后，只在这份列表里筛
     * 永远筛不出来（实测关注列表与动态作者的交集很小），所以按 UP 取数是另一条接口。
     */
    val items: List<DynamicItem> by derivedStateOf {
        val up = upFilter
        val currentKind = kind
        val pure = pureMode.value
        val source = if (up != null) vm.dynamicSpaceList else vm.dynamicAllList
        source.filter {
            (up == null || it.author.mid == up) && currentKind.matches(it) && pure.allowsDynamic(it)
        }
    }

    fun selectUp(mid: Long?) {
        if (upFilter == mid) return
        upFilter = mid
        resetAutoFill()
        // 换了筛选：上一个筛选的在途请求已经没人看了，取消掉。不取消的话，它失败时
        // 错误会弹在新筛选上——「UP 主的动态刷出来了，却还提示加载动态失败」
        vm.cancelPendingLoads()
        // 点了头像就立刻拉第一页，别让用户盯着空页面等 autoFill。
        // 不看列表空不空：上一个 UP 拉完后 spaceHasMore 停在 false，只在列表为空时
        // 触发的话 loadMore 会把它当成「没有更多」，新 UP 一页都加载不出来。
        if (mid != null) {
            vm.clearSpaceData()
            loadMore()
        }
    }

    /** 电视标签（聚焦即选中）。换了筛选条件要把自动加载的记账清掉，否则新条件一页都不拉。 */
    fun selectKind(value: DynamicKind) {
        if (videoOnly || kind == value) return
        kind = value
        resetAutoFill()
    }

    private fun resetAutoFill() {
        autoLoads = 0
        autoFilledItems = -1
    }

    fun isSelected(item: DynamicItem): Boolean {
        val current = selected ?: return false
        return current === item || (current.id != null && current.id == item.id)
    }

    fun select(item: DynamicItem) {
        if (isSelected(item)) return
        selected = item
        commentJob?.cancel()
        commentJob = commentVm.showCommentsOf(item)
    }

    fun ensureLoaded() {
        if (vm.isLogin && vm.dynamicAllList.isEmpty() && !vm.loadingAll) loadMore()
    }

    fun loadMore() {
        val up = upFilter
        if (!vm.isLogin) return
        if (up != null) {
            // spaceHasMore 交给 ViewModel 判断：它会在换 UP 时先清掉上一份的分页状态，
            // 在这里提前返回会让新 UP 一页都拉不到。同 UP 的在途请求由 ViewModel 去重
            vm.loadSpacePage(up)
        } else {
            if (!vm.allHasMore) return
            vm.loadAllPage()
        }
    }

    fun refresh() {
        if (loading) return
        pulling = true
        // 重新拉等于从头开始，自动加载的记账也要清掉
        resetAutoFill()
        vm.viewModelScope.launch {
            try {
                val up = upFilter
                // clear*Data 会取消在途的那一页，所以这里启动的是新的一页
                val job = if (up != null) {
                    vm.clearSpaceData()
                    vm.loadSpacePage(up)
                } else {
                    vm.clearAllData()
                    vm.loadAllPage()
                }
                job?.join()
            } finally {
                pulling = false
            }
        }
    }

    /**
     * 筛选（UP 主 / 类型）后结果太少时自动再加载几页（最多 5 页）。
     *
     * 关注动态流只能整页拉、再在前端按类型筛（feed/all 的 type 参数只有
     * all / video / pgc / article，覆盖不了「视频 = 投稿 + 番剧」「图文 = 图文 + 专栏 +
     * 文字」这两种组合，按 type 拉会漏内容）。所以筛选后每页能剩下的条目很少，
     * 需要多拉几页才凑得满一行——但刚拉的这一页一条都没剩下时就不再拉了：
     * 动态流是按时间排的，继续往后翻大概率也筛不出来，只会白拉好几页。
     *
     * 加载失败也不再自动加载：失败后紧接着重试往往还是同一个错，只会把同一条
     * 「加载动态失败」弹好几遍；要重试有列表上的重试按钮和下拉刷新。
     */
    fun autoFill() {
        if (upFilter == null && kind == DynamicKind.All) return
        if (items.size >= 6 || autoLoads >= 5 || loading || !hasMore || loadError != null) return
        if (autoLoads > 0 && items.size == autoFilledItems) return
        autoFilledItems = items.size
        autoLoads++
        loadMore()
    }
}

/**
 * UP 主头像行（原型 upRow）：每项 Column(spacedBy 4, 11sp)：BvAvatar(48，奇数项 Sunny) + 名字；
 * 第一项「全部」；选中的筛选项外圈 2dp primary。点头像 = 只看该 UP 主（再点一次取消）。
 */
@Composable
internal fun DynamicUpRow(
    ups: List<FollowedUser>,
    selected: Long?,
    onSelect: (Long?) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    LazyRow(
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "all", contentType = "up") {
            UpAvatarItem(
                name = stringResource(R.string.dynamic_all),
                avatar = null,
                shape = AvatarShape.Cookie,
                selected = selected == null,
                onClick = { onSelect(null) },
                isAll = true,
            )
        }
        itemsIndexed(ups, key = { index, up -> safeLazyKey(up.mid, index) }, contentType = { _, _ -> "up" }) { index, up ->
            UpAvatarItem(
                name = up.name,
                avatar = up.avatar,
                shape = if ((index + 1) % 2 == 1) AvatarShape.Sunny else AvatarShape.Cookie,
                selected = selected == up.mid,
                onClick = { onSelect(if (selected == up.mid) null else up.mid) },
            )
        }
    }
}

@Composable
private fun UpAvatarItem(
    name: String,
    avatar: String?,
    shape: AvatarShape,
    selected: Boolean,
    onClick: () -> Unit,
    isAll: Boolean = false,
) {
    val composeShape = shape.toComposeShape()
    val ring = MaterialTheme.colorScheme.primary
    Column(
        Modifier.widthIn(max = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .size(48.dp)
                .drawWithCache {
                    val w = 2.dp.toPx()
                    val outline = if (selected) composeShape.createOutline(
                        Size(size.width + w * 2, size.height + w * 2),
                        layoutDirection,
                        this,
                    ) else null
                    onDrawBehind {
                        if (outline != null) translate(-w, -w) { drawOutline(outline, ring) }
                    }
                }
                .bvFocus(corner = 24.dp)
                .clip(composeShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (isAll) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_dynamic_24),
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            } else {
                BvAvatar(url = avatar, size = 48.dp, fallbackText = name, shape = shape)
            }
        }
        Text(
            name,
            style = TextStyle(fontSize = 11.sp, lineHeight = 15.sp),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** 未登录：居中提示 + 「登录」按钮。 */
@Composable
internal fun DynamicLoginPrompt(
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    buttonRequester: FocusRequester? = null,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.dynamic_login_required),
                style = BvType.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BvButton(
                text = stringResource(R.string.dynamic_login),
                onClick = onLogin,
                modifier = if (buttonRequester != null) Modifier.focusRequester(buttonRequester) else Modifier,
            )
        }
    }
}
