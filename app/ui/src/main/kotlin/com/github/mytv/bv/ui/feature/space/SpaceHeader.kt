package com.github.mytv.bv.ui.feature.space

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.TvBackdrop
import com.github.mytv.bv.ui.designsystem.focus.focusRing
import com.github.mytv.bv.ui.designsystem.focus.rememberCardFocus
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.dynamic.formatCount
import com.github.mytv.bv.ui.feature.live.LiveBadge
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.ImageSize
import com.github.mytv.bv.util.rememberBvHapticAction
import com.github.mytv.bv.util.resizedImageUrl
import dev.aaa1115910.biliapi.entity.user.SpaceProfile
import dev.aaa1115910.biliapi.http.entity.live.FollowLiveRoom

private val BannerHeight = 132.dp

/** 触屏的资料区：头图做背景，下面是头像、名字、统计、签名、公告、按钮和直播卡。[top] 是顶栏占掉的高度。 */
@Composable
internal fun SpaceHeader(state: SpaceState, top: Dp, modifier: Modifier = Modifier) {
    val vm = state.vm
    val profile = vm.profile
    val surface = MaterialTheme.colorScheme.surface
    val hasBanner = !profile?.banner.isNullOrEmpty()
    Box(modifier.fillMaxWidth()) {
        if (hasBanner) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(top + BannerHeight)
            ) {
                AsyncImage(
                    model = profile?.banner,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            remember(surface) {
                                Brush.verticalGradient(listOf(surface.copy(alpha = .45f), surface.copy(alpha = .6f), surface))
                            }
                        )
                )
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = top + if (hasBanner) 36.dp else 8.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (profile == null) {
                ProfileError(state)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    BvAvatar(url = profile.avatar.ifEmpty { null }, size = 72.dp, fallbackText = profile.name)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            profile.name,
                            style = BvType.PanelTitle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        ProfileTags(profile)
                        ProfileStats(profile, maxLines = 2)
                    }
                }
                ProfileTexts(profile, vm.notice)
            }
            if (!vm.isSelf) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FollowButton(vm.mid, profile?.name.orEmpty(), state.follow, Modifier.weight(1f))
                    BvButton(
                        text = stringResource(R.string.space_message),
                        onClick = state::openChat,
                        style = BvButtonStyle.Tonal,
                        icon = painterResource(R.drawable.ic_mail_24),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            SpaceLive(state)
        }
    }
}

/** 电视的资料区。[buttons] 接在关注按钮后面。 */
@Composable
internal fun SpaceTvHeader(state: SpaceState, buttons: @Composable () -> Unit) {
    val vm = state.vm
    val profile = vm.profile
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (profile == null) {
            ProfileError(state)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                BvAvatar(url = profile.avatar.ifEmpty { null }, size = 72.dp, fallbackText = profile.name)
                // 再宽就写到头图上没有渐变的那半边去了
                Column(Modifier.widthIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            profile.name,
                            modifier = Modifier.weight(1f, fill = false),
                            style = BvType.PageTitle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        ProfileTags(profile)
                    }
                    ProfileStats(profile, maxLines = 1)
                    val text = listOf(profile.verified, profile.sign).filter { it.isNotEmpty() }.joinToString(" · ")
                    if (text.isNotEmpty()) ProfileText(text, maxLines = 1)
                    if (vm.notice.isNotEmpty()) ProfileText(stringResource(R.string.space_notice, vm.notice), maxLines = 1)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!vm.isSelf) FollowButton(vm.mid, profile?.name.orEmpty(), state.follow)
            buttons()
        }
        SpaceLive(state)
    }
}

@Composable
internal fun SpaceTvBackground(state: SpaceState, scrolled: Boolean) {
    TvBackdrop(cover = state.vm.profile?.banner, scrolled = scrolled)
}

@Composable
private fun ProfileError(state: SpaceState) {
    val error = state.vm.profileError
    // 还在读就先空出位置
    if (error == null) {
        Box(Modifier.height(72.dp))
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            error.userMessage(),
            modifier = Modifier.weight(1f, fill = false),
            style = BvType.Small,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BvButton(
            text = stringResource(R.string.common_retry),
            onClick = state.vm::loadProfile,
            style = BvButtonStyle.Tonal,
            height = 36.dp,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileTags(profile: SpaceProfile) {
    val scheme = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (profile.isBanned) ProfileTag(stringResource(R.string.space_banned), scheme.errorContainer, scheme.onErrorContainer)
        if (profile.level > 0) {
            ProfileTag(stringResource(R.string.space_level, profile.level), scheme.secondaryContainer, scheme.onSecondaryContainer)
        }
        if (profile.isSenior) ProfileTag(stringResource(R.string.space_senior), scheme.tertiaryContainer, scheme.onTertiaryContainer)
        if (profile.vipLabel.isNotEmpty()) ProfileTag(profile.vipLabel, scheme.primaryContainer, scheme.onPrimaryContainer)
    }
}

@Composable
private fun ProfileTag(text: String, container: Color, content: Color) {
    Text(
        text,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(container)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = BvType.Badge,
        color = content,
        maxLines = 1,
    )
}

@Composable
private fun ProfileStats(profile: SpaceProfile, maxLines: Int) {
    val stats = listOfNotNull(
        profile.fans?.let { stringResource(R.string.space_fans, formatCount(it)) },
        profile.following?.let { stringResource(R.string.space_following, formatCount(it)) },
        profile.archives?.let { stringResource(R.string.space_archives, formatCount(it)) },
        profile.likes?.let { stringResource(R.string.space_likes, formatCount(it)) },
    )
    if (stats.isEmpty()) return
    Text(
        stats.joinToString(" · "),
        style = BvType.Label,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ProfileText(text: String, maxLines: Int, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        style = BvType.Small,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 认证、签名、公告。长的先收起，点一下展开。 */
@Composable
private fun ProfileTexts(profile: SpaceProfile, notice: String) {
    if (profile.verified.isEmpty() && profile.sign.isEmpty() && notice.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val lines = if (expanded) Int.MAX_VALUE else 2
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = null, indication = null) { expanded = !expanded },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (profile.verified.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(R.drawable.ic_check_circle_24),
                    contentDescription = null,
                    tint = if (profile.isOrganization) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp),
                )
                ProfileText(profile.verified, lines)
            }
        }
        if (profile.sign.isNotEmpty()) ProfileText(profile.sign, lines)
        if (notice.isNotEmpty()) ProfileText(stringResource(R.string.space_notice, notice), lines)
    }
}

// ---------- 直播 ----------

@Composable
private fun SpaceLive(state: SpaceState) {
    val info = state.vm.live ?: return
    if (state.blocked) return
    // room_id 是长号；缺长号时退回短号，播放页两种都支持
    SpaceLiveCard(info = info, onOpen = { state.openLive(if (info.roomId > 0L) info.roomId else info.shortId.toLong()) })
}

/** 「正在直播」通栏卡：16:9 实时画面 + 状态角标 + 标题 + 分区 / 人数，整卡可点进直播间。 */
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
