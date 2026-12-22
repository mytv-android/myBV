package com.github.mytv.bv.ui.feature.dynamic

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import dev.aaa1115910.biliapi.entity.user.DynamicUp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.AvatarShape
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.toComposeShape
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.component.tvCardKeys
import com.github.mytv.bv.ui.designsystem.focus.bvFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.navigation.DynamicDetailRoute
import com.github.mytv.bv.ui.navigation.LivePlayerRoute
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.navigation.openVideo
import com.github.mytv.bv.ui.puremode.PureModeState
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.home.DynamicKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

internal val DynamicKind.label: Int
    @StringRes get() = when (this) {
        DynamicKind.All -> R.string.dynamic_all
        DynamicKind.Video -> R.string.dynamic_filter_video
        DynamicKind.Pgc -> R.string.dynamic2_kind_pgc
        DynamicKind.Article -> R.string.dynamic_article
        DynamicKind.Image -> R.string.dynamic_filter_image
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

/** 列表里的 key，和 ViewModel 去重用的一致 */
internal val DynamicItem.listKey: String get() = id ?: "comment-$commentId"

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

/** 卡片封面：视频 / 番剧封面、图文第一张图、直播封面、专栏封面；转发取原动态的。没有时为 null。 */
internal fun DynamicItem.coverUrl(): String? = when (type) {
    DynamicType.Av, DynamicType.UgcSeason -> video?.cover
    DynamicType.Pgc -> pgc?.cover
    DynamicType.Draw -> draw?.images?.firstOrNull()?.url
    DynamicType.LiveRcmd -> liveRcmd?.cover
    DynamicType.Article -> article?.covers?.firstOrNull()
    DynamicType.Forward -> orig?.coverUrl()
    DynamicType.Common -> card?.cover
    DynamicType.Word, DynamicType.None -> null
}?.takeIf { it.isNotBlank() }

/** 卡片 / 详情的标题文字。 */
internal fun DynamicItem.titleText(): String? = when (type) {
    DynamicType.Av, DynamicType.UgcSeason -> video?.title
    DynamicType.Pgc -> pgc?.title
    DynamicType.Draw -> draw?.title?.takeIf { it.isNotBlank() } ?: draw?.text
    DynamicType.Word -> word?.text
    DynamicType.LiveRcmd -> liveRcmd?.title
    DynamicType.Article -> article?.title
    DynamicType.Forward -> word?.text?.takeIf { it.isNotBlank() } ?: orig?.titleText()
    DynamicType.Common -> word?.text?.takeIf { it.isNotBlank() } ?: card?.title
    DynamicType.None -> none?.text
}?.takeIf { it.isNotBlank() }

/** 「投稿了视频」等；接口带了动作文字时用接口的。 */
@Composable
internal fun DynamicItem.actionText(): String = author.pubAction.takeIf { it.isNotBlank() } ?: stringResource(
    when (type) {
        DynamicType.Av, DynamicType.UgcSeason -> R.string.dynamic_action_video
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
 * 番剧进番剧详情，直播进直播间，其他进动态详情；没有 id 时提示「原动态不存在」。
 */
internal fun openDynamic(nav: NavController, context: Context, item: DynamicItem) {
    val roomId = item.liveRcmd?.roomId ?: 0L
    when (item.type) {
        DynamicType.Av, DynamicType.UgcSeason -> item.video?.let { video ->
            val seasonId = video.seasonId?.takeIf { it > 0 }
            if (seasonId != null) {
                nav.navigate(SeasonRoute(seasonId = seasonId, epId = video.epid?.takeIf { it > 0 }))
            } else if (video.aid > 0L) {
                nav.openVideo(video.aid)
            } else {
                openDetail(nav, context, item)
            }
        }

        DynamicType.Pgc -> item.pgc?.let { pgc ->
            val seasonId = pgc.seasonId.takeIf { it > 0 }
            val epId = pgc.epid.takeIf { it > 0 }
            if (seasonId != null || epId != null) nav.navigate(SeasonRoute(seasonId = seasonId, epId = epId))
        }

        // 下播后直播间里什么都没有，进动态看评论
        DynamicType.LiveRcmd -> if (item.liveRcmd?.living == true && roomId in 1L..Int.MAX_VALUE.toLong()) {
            nav.navigate(LivePlayerRoute(roomId.toInt()))
        } else {
            openDetail(nav, context, item)
        }

        else -> openDetail(nav, context, item)
    }
}

private fun openDetail(nav: NavController, context: Context, item: DynamicItem) {
    val id = item.id
    if (!id.isNullOrBlank()) {
        nav.navigate(DynamicDetailRoute(id))
    } else {
        Toast.makeText(context, R.string.dynamic_source_missing, Toast.LENGTH_SHORT).show()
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
 * UP 主头像行（原型 upRow）：每项 Column(spacedBy 4, 11sp)：BvAvatar(48，奇数项 Sunny) + 名字；
 * 第一项「全部」；选中的筛选项外圈 2dp primary。点头像 = 只看该 UP 主（再点一次取消）。
 * 有新动态的右上角有圆点，正在直播的写「直播」。
 *
 * @param onLongClick 长按头像
 */
@Composable
internal fun DynamicUpRow(
    ups: List<DynamicUp>,
    selected: Long,
    onSelect: (Long) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (DynamicUp) -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val state = rememberLazyListState()
    state.LoadMoreEffect { if (ups.isNotEmpty()) onLoadMore() }
    LazyRow(
        state = state,
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "all", contentType = "up") {
            UpAvatarItem(
                name = stringResource(R.string.dynamic_all),
                avatar = null,
                shape = AvatarShape.Cookie,
                selected = selected == 0L,
                onClick = { onSelect(0L) },
                isAll = true,
            )
        }
        itemsIndexed(ups, key = { index, up -> safeLazyKey(up.mid, index) }, contentType = { _, _ -> "up" }) { index, up ->
            UpAvatarItem(
                name = up.name,
                avatar = up.avatar,
                shape = if ((index + 1) % 2 == 1) AvatarShape.Sunny else AvatarShape.Cookie,
                selected = selected == up.mid,
                onClick = { onSelect(if (selected == up.mid) 0L else up.mid) },
                onLongClick = { onLongClick(up) },
                hasUpdate = up.hasUpdate && selected != up.mid,
                living = up.liveRoom > 0L,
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
    onLongClick: (() -> Unit)? = null,
    isAll: Boolean = false,
    hasUpdate: Boolean = false,
    living: Boolean = false,
) {
    val composeShape = shape.toComposeShape()
    val scheme = MaterialTheme.colorScheme
    val ring = scheme.primary
    val dpad = LocalDeviceProfile.current.input == BvInputMode.DPad
    Column(
        Modifier.widthIn(max = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box {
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
                    .then(
                        when {
                            onLongClick == null -> Modifier.clickable(onClick = onClick)
                            dpad -> Modifier
                                .tvCardKeys(onClick = onClick, onLongClick = onLongClick)
                                .clickable(onClick = onClick)

                            else -> Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isAll) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(scheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_dynamic_24),
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = scheme.onPrimaryContainer,
                        )
                    }
                } else {
                    BvAvatar(url = avatar, size = 48.dp, fallbackText = name, shape = shape)
                }
            }
            if (living) {
                Text(
                    stringResource(R.string.dynamic_live),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .clip(RoundedCornerShape(6.dp))
                        .background(scheme.primary)
                        .padding(horizontal = 5.dp),
                    style = TextStyle(fontSize = 9.sp, lineHeight = 13.sp),
                    color = scheme.onPrimary,
                )
            } else if (hasUpdate) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(scheme.surface)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(scheme.primary)
                )
            }
        }
        Text(
            name,
            style = TextStyle(fontSize = 11.sp, lineHeight = 15.sp),
            color = scheme.onSurface,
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
