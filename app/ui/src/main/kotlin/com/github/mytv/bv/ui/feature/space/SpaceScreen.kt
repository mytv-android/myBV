package com.github.mytv.bv.ui.feature.space

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import dev.aaa1115910.biliapi.http.BiliHttpApi
import dev.aaa1115910.biliapi.http.BiliLiveHttpApi
import dev.aaa1115910.biliapi.http.entity.live.FollowLiveRoom
import dev.aaa1115910.biliapi.repositories.VideoActionRepository
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.VideoCard
import com.github.mytv.bv.ui.designsystem.focus.focusRing
import com.github.mytv.bv.ui.designsystem.focus.rememberCardFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.live.LiveBadge
import com.github.mytv.bv.ui.feature.me.formatCount
import com.github.mytv.bv.ui.feature.timeline.SubGridKind
import com.github.mytv.bv.ui.feature.timeline.SubPageFrame
import com.github.mytv.bv.ui.feature.timeline.SubPageGrid
import com.github.mytv.bv.ui.feature.timeline.rememberPendingLoad
import com.github.mytv.bv.ui.navigation.LivePlayerRoute
import com.github.mytv.bv.ui.navigation.SpaceRoute
import com.github.mytv.bv.ui.navigation.openVideo
import com.github.mytv.bv.puremode.FollowedUpRepository
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.rememberBvHapticAction
import com.github.mytv.bv.util.resizedImageUrl
import com.github.mytv.bv.viewmodel.user.UserSpaceViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * UP 主空间顶部资料（头像、昵称、签名、粉丝 / 关注 / 投稿）与关注按钮。
 * 资料来自 /x/web-interface/card；关注状态与切换走 VideoActionRepository（checkFollowing / followUser / unfollowUser）。
 * 全部在主线程写状态，网络请求切到 IO。
 */
internal class SpaceHeaderHolder(
    private val mid: Long,
    private val repo: VideoActionRepository,
    private val auth: dev.aaa1115910.biliapi.repositories.AuthRepository,
    private val followedUps: FollowedUpRepository,
) : ViewModel() {
    var name by mutableStateOf("")
        private set
    var face by mutableStateOf("")
        private set
    var sign by mutableStateOf("")
        private set
    var fans by mutableStateOf<Int?>(null)
        private set
    var attention by mutableStateOf<Int?>(null)
        private set
    var archives by mutableStateOf<Int?>(null)
        private set

    /** 正在直播 / 轮播中的直播间；null = 未开播、没有直播间或查询失败（不显示直播卡）。 */
    var live by mutableStateOf<FollowLiveRoom?>(null)
        private set

    /** null：未登录 / 未知（不显示按钮）。 */
    var followed by mutableStateOf<Boolean?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** 自己的空间不显示关注按钮。 */
    val canFollow: Boolean get() = repo.isLoggedIn && mid != auth.mid

    init {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    BiliHttpApi.getUserCardInfo(uid = mid, sessData = Prefs.sessData).getResponseData()
                }
            }.onSuccess { data ->
                name = data.card.name
                face = data.card.face
                sign = data.card.sign.trim()
                fans = data.follower
                attention = data.card.attention
                archives = data.archiveCount
            }
        }
        if (canFollow) {
            viewModelScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { repo.checkFollowing(mid, Prefs.apiType) }.getOrNull()
                }
                if (result != null) followed = result
            }
        }
    }

    private var liveLoading = false

    /**
     * 查一次 UP 主的直播状态。进入空间页时调用；从直播间返回、页面重新进入组合时会再查一次。
     * 失败时保留上一次结果，避免网络抖动把直播卡闪掉。
     */
    fun refreshLive() {
        if (liveLoading) return
        liveLoading = true
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    BiliLiveHttpApi.getLiveStatusByUids(listOf(mid)).getResponseData()[mid.toString()]
                }
            }.onSuccess { info ->
                live = info?.takeIf { it.liveStatus > 0 }
            }
            liveLoading = false
        }
    }

    fun toggleFollow(context: Context) {
        val current = followed ?: return
        if (busy) return
        busy = true
        val target = !current
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    if (target) repo.followUser(mid, Prefs.apiType) else repo.unfollowUser(mid, Prefs.apiType)
                }.getOrDefault(false)
            }
            if (ok) {
                followed = target
                fans = fans?.let { if (target) it + 1 else (it - 1).coerceAtLeast(0) }
                // 纯净模式的关注名单跟着变；空间页的视频区会立即按新的关注状态显示或收起
                followedUps.onFollowChanged(mid, target)
            }
            Toast.makeText(
                context,
                when {
                    !ok -> R.string.space_follow_failed
                    target -> R.string.space_follow_done
                    else -> R.string.space_unfollow_done
                },
                Toast.LENGTH_SHORT
            ).show()
            busy = false
        }
    }
}

/**
 * UP 主空间（第 9.11 节模板）：UserSpaceViewModel（加载逻辑同旧电视 UpSpaceScreen / 手机 UserSpaceScreen：
 * 设置 upMid 后 update()，快到底部时再 update()）；网格顶部整行是资料头 + 关注按钮，下面视频网格。
 */
@Composable
fun SpaceScreen(nav: NavController, route: SpaceRoute) {
    val vm: UserSpaceViewModel = koinViewModel()
    val repo: VideoActionRepository = koinInject()
    val auth: dev.aaa1115910.biliapi.repositories.AuthRepository = koinInject()
    val followedUps: FollowedUpRepository = koinInject()
    val profile: SpaceHeaderHolder = viewModel { SpaceHeaderHolder(route.mid, repo, auth, followedUps) }
    val context = LocalContext.current
    val pending = rememberPendingLoad()
    val firstRequester = remember { FocusRequester() }

    // 纯净模式：未关注的 UP 主只显示资料头和关注按钮（要能在这里关注新的博主），不加载 TA 的视频
    val pure = LocalPureMode.current
    val videosBlocked = pure.enabled && !pure.allows(route.mid)

    LaunchedEffect(vm, route.mid, videosBlocked) {
        if (videosBlocked) return@LaunchedEffect
        if (vm.upMid != route.mid) {
            vm.upMid = route.mid
            vm.update()
        }
    }
    LaunchedEffect(profile.name) {
        if (profile.name.isNotBlank() && vm.upName.isBlank()) vm.upName = profile.name
    }
    // 每次进入组合（含从直播间返回）都刷新一次直播状态
    LaunchedEffect(profile) { profile.refreshLive() }

    val title = profile.name.ifBlank { vm.upName }.ifBlank { stringResource(R.string.space_title) }
    val videos = vm.tvSpaceVideos
    SubPageFrame(title = title, onBack = { nav.popBackStack() }) { spec ->
        SubPageGrid(
            // 拦截期间即使列表里留着旧数据（刚取关）也不展示
            list = if (videosBlocked) emptyList() else videos,
            grid = spec.grid(SubGridKind.Video),
            // UserSpaceViewModel 的加载中状态是私有的：列表为空且还有下一页时最多按加载中显示一段时间
            loading = !videosBlocked && videos.isEmpty() && !vm.noMore && pending.waiting,
            noMore = vm.noMore,
            modifier = Modifier.weight(1f),
            // 拦截时没有「加载更多」和「重试」，否则会把未关注 UP 主的视频拉下来
            onLoadMore = if (videosBlocked) null else { { vm.update() } },
            onRetry = if (videosBlocked) null else {
                {
                    pending.retry()
                    vm.update()
                }
            },
            emptyMessage = stringResource(
                if (videosBlocked) R.string.pure_mode_space_not_followed else R.string.space_empty
            ),
            firstRequester = firstRequester,
            itemKey = { it.avid },
            header = {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        SpaceHeader(holder = profile, onToggleFollow = { profile.toggleFollow(context) })
                        profile.live?.takeIf { !videosBlocked }?.let { info ->
                            // room_id 是长号；缺长号时退回短号，播放页两种都支持（room_init 转换）
                            val roomId = if (info.roomId > 0) info.roomId.toInt() else info.shortId
                            SpaceLiveCard(info = info, onOpen = { nav.navigate(LivePlayerRoute(roomId)) })
                        }
                    }
                }
            },
        ) { _, card, itemModifier ->
            VideoCard(data = card, onClick = { nav.openVideo(card) }, modifier = itemModifier)
        }
    }
}

/** 资料头：Row(spacedBy 16)：头像 72（电视 64）+ Column(昵称 PanelTitle、粉丝 · 关注 · 投稿、签名) + 关注按钮。 */
@Composable
private fun SpaceHeader(holder: SpaceHeaderHolder, onToggleFollow: () -> Unit) {
    val tv = LocalDeviceProfile.current.isTv
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvAvatar(
            url = holder.face.ifBlank { null },
            size = if (tv) 64.dp else 72.dp,
            fallbackText = holder.name,
        )
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (holder.name.isNotBlank()) {
                Text(
                    holder.name,
                    style = BvType.PanelTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val fans = holder.fans
            val attention = holder.attention
            val archives = holder.archives
            if (fans != null && attention != null && archives != null) {
                Text(
                    stringResource(R.string.space_stats, formatCount(fans), formatCount(attention), formatCount(archives)),
                    style = BvType.Meta.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (holder.sign.isNotEmpty()) {
                Text(
                    holder.sign,
                    style = BvType.Small,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val followed = holder.followed
        if (holder.canFollow && followed != null) {
            BvButton(
                text = stringResource(if (followed) R.string.space_followed else R.string.space_follow),
                onClick = onToggleFollow,
                style = if (followed) BvButtonStyle.Tonal else BvButtonStyle.Filled,
                icon = if (followed) painterResource(R.drawable.ic_check_24) else painterResource(R.drawable.ic_add_24),
                enabled = !holder.busy,
            )
        }
    }
}

/**
 * 「正在直播」通栏卡：16:9 实时画面 + 状态角标 + 标题 + 分区 / 人数，整卡可点进直播间。
 * 只在开播（live_status 1）或轮播（2）时渲染，样式沿用直播列表 LiveRoomCard 的角标与人数。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpaceLiveCard(info: FollowLiveRoom, onOpen: () -> Unit) {
    val profile = LocalDeviceProfile.current
    val tv = profile.isTv
    val touch = profile.input == BvInputMode.Touch
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focus = rememberCardFocus(focused)
    // 通栏卡放大 1.03 而不是视频卡的 1.08，避免整宽卡片顶出电视安全区
    val cardScale = if (focus.show) 1.03f else 1f
    val watched = if (info.online > 0) formatCount(info.online) else ""
    Row(
        Modifier
            .fillMaxWidth()
            .zIndex(if (focus.show) 1f else 0f)
            .graphicsLayer {
                scaleX = cardScale
                scaleY = cardScale
            }
            .focusRing(focus.show, { focus.corner.value })
            .graphicsLayer {
                shape = RoundedCornerShape(focus.corner.value)
                clip = true
            }
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = rememberBvHapticAction { onOpen() },
            )
            .then(if (touch) Modifier.indication(interaction, ripple()) else Modifier)
            .padding(if (tv) 12.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(if (tv) 176.dp else 128.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            // 开播时有实时截图 keyframe，没有就用主播上传的封面
            val cover = info.keyframe.ifBlank { info.coverFromUser }
            if (cover.isNotEmpty()) {
                AsyncImage(
                    model = cover.resizedImageUrl(ImageSize.SmallVideoCardCover),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (info.liveStatus == 2) {
                Text(
                    stringResource(R.string.space_live_round),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.error.copy(alpha = .9f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    style = BvType.Badge,
                    color = Color.White,
                )
            } else {
                LiveBadge(Modifier.align(Alignment.TopStart).padding(6.dp))
            }
            if (watched.isNotEmpty()) {
                Text(
                    watched,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = .55f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    style = BvType.Badge.copy(fontFeatureSettings = "tnum"),
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                info.title.ifBlank { info.uname },
                style = BvType.CardTitle.copy(
                    fontSize = if (tv) 16.sp else 14.sp,
                    lineHeight = if (tv) 22.sp else 20.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(
                    info.areaV2Name.takeIf { it.isNotEmpty() },
                    stringResource(if (info.liveStatus == 2) R.string.space_live_round else R.string.space_live_playing),
                ).joinToString(" · "),
                style = BvType.Meta.copy(fontSize = if (tv) 12.sp else 11.sp, lineHeight = 15.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (tv) {
            // 整卡是唯一焦点目标，进入按钮只作视觉提示，不单独聚焦，避免两个目标触发同一动作
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_play_arrow_24),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    stringResource(R.string.space_live_enter),
                    style = BvType.Button,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        } else {
            Icon(
                painterResource(R.drawable.ic_chevron_right_24),
                contentDescription = stringResource(R.string.space_live_enter),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
