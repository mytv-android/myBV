package com.github.mytv.bv.ui.feature.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvTabRow
import com.github.mytv.bv.ui.designsystem.component.FullPageLoading
import com.github.mytv.bv.ui.designsystem.component.LoadMoreIndicator
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.component.compactCount
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.TvColumnPivot
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.home.LoadMoreEffect
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.LiveSuperChatMode
import com.github.mytv.bv.util.SleepTimer
import com.github.mytv.bv.util.bvClickable
import dev.aaa1115910.biliapi.entity.live.LiveRankType
import dev.aaa1115910.biliapi.entity.live.LiveRankUser

/** 头像、标题、“UP · 分区 · 已播 x 分钟”和关注按钮。 */
@Composable
internal fun LiveAnchorRow(ui: LiveRoomUi, modifier: Modifier = Modifier) {
    val vm = ui.vm
    val scheme = MaterialTheme.colorScheme
    val duration = liveDuration(vm.detail?.startTime ?: 0L, vm.living)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvAvatar(
            vm.anchorFace,
            size = 40.dp,
            modifier = Modifier.bvClickable(onClickLabel = stringResource(R.string.live_open_anchor)) {
                ui.openUser(vm.anchorId)
            },
            fallbackText = vm.anchorName,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                vm.title,
                style = BvType.BodyBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(vm.anchorName, vm.areaName, duration).filter { it.isNotBlank() }.joinToString(" · "),
                style = BvType.Label,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LiveFollowButton(ui)
    }
}

/** 登录了但还没查到是否关注时不显示，免得把关注过的人显示成没关注 */
@Composable
private fun LiveFollowButton(ui: LiveRoomUi) {
    val following = ui.vm.following
    if (ui.vm.roomInfo == null || (following == null && ui.gate.isLoggedIn)) return
    if (following == true) {
        BvButton(
            text = stringResource(R.string.live_followed_button),
            onClick = { ui.open(LiveSheet.Unfollow) },
            style = BvButtonStyle.Tonal,
            height = 34.dp,
            horizontalPadding = 14.dp,
            textStyle = BvType.Label,
        )
    } else {
        BvButton(
            text = stringResource(R.string.live_follow),
            onClick = { ui.follow() },
            height = 34.dp,
            horizontalPadding = 14.dp,
            textStyle = BvType.Label,
        )
    }
}

/** 聊天、醒目留言、贡献榜……下面是输入栏。[intro] 为 true 时多一个“简介”，没有地方单独放简介时用。 */
@Composable
internal fun LiveTabs(ui: LiveRoomUi, intro: Boolean, modifier: Modifier = Modifier) {
    val tabs = liveTabs(ui, intro)
    val selected = tabs.indexOf(ui.tab).coerceAtLeast(0)
    Column(modifier) {
        BvTabRow(
            tabs = tabs.map { liveTabName(ui, it) },
            selected = selected,
            onSelect = { ui.tab = tabs[it] },
        )
        LiveTabContent(ui, tabs[selected], Modifier.weight(1f))
        LiveInputBar(ui)
    }
}

private fun liveTabs(ui: LiveRoomUi, intro: Boolean): List<LiveTab> = buildList {
    add(LiveTab.Chat)
    if (ui.superChatMode != LiveSuperChatMode.Hidden) add(LiveTab.SuperChat)
    add(LiveTab.Rank)
    if ((ui.vm.detail?.matchGameId ?: 0) > 0) add(LiveTab.Match)
    if (intro) add(LiveTab.Intro)
}

@Composable
internal fun liveTabName(ui: LiveRoomUi, tab: LiveTab): String = when (tab) {
    LiveTab.Chat -> stringResource(R.string.live_tab_chat)
    LiveTab.SuperChat -> {
        val count = ui.vm.superChats.size
        if (count == 0) stringResource(R.string.live_tab_super_chat)
        else stringResource(R.string.live_tab_super_chat_count, count)
    }

    LiveTab.Rank -> stringResource(R.string.live_tab_rank)
    LiveTab.Match -> stringResource(R.string.live_tab_match)
    LiveTab.Intro -> stringResource(R.string.live_tab_intro)
}

@Composable
internal fun LiveTabContent(ui: LiveRoomUi, tab: LiveTab, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth()) {
        when (tab) {
            LiveTab.Chat -> LiveChatList(ui, Modifier.fillMaxSize())
            LiveTab.SuperChat -> LiveSuperChatList(ui)
            LiveTab.Rank -> LiveRankPane(ui)
            LiveTab.Match -> LiveMatchPane(onOpenRoom = ui::openRoom, gameId = ui.vm.detail?.matchGameId ?: 0)

            LiveTab.Intro -> Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) { LiveIntro(ui) }
        }
    }
}

// ------------------------------------------------------------- 贡献榜

@Composable
private fun LiveRankPane(ui: LiveRoomUi) {
    var type by remember { mutableStateOf(LiveRankType.Online) }
    val rank = ui.vm.ranks.getValue(type)
    val anchorId = ui.vm.anchorId
    LaunchedEffect(type, anchorId) { if (!rank.loaded) ui.vm.loadRank(type) }
    Column(Modifier.fillMaxSize()) {
        FlowRow(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LiveRankType.entries.forEach { entry ->
                val name = stringResource(
                    when (entry) {
                        LiveRankType.Online -> R.string.live_rank_online
                        LiveRankType.Today -> R.string.live_rank_today
                        LiveRankType.Week -> R.string.live_rank_week
                        LiveRankType.Month -> R.string.live_rank_month
                    }
                )
                val count = ui.vm.onlineText
                BvChip(
                    text = if (entry == LiveRankType.Online && count.isNotBlank()) "$name $count" else name,
                    selected = entry == type,
                    onClick = { if (entry == type) ui.vm.loadRank(entry, refresh = true) else type = entry },
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            val error = rank.error
            when {
                rank.users.isEmpty() && error != null ->
                    PageMessage(error.userMessage(), onRetry = { ui.vm.loadRank(type) })

                rank.users.isEmpty() && rank.loaded -> PageMessage(stringResource(R.string.live_rank_empty))
                rank.users.isEmpty() -> FullPageLoading()
                else -> key(type) {
                    val state = rememberLazyListState()
                    state.LoadMoreEffect { if (rank.hasMore && rank.error == null) ui.vm.loadRank(type) }
                    TvColumnPivot {
                        LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = 8.dp)) {
                            itemsIndexed(rank.users, key = { index, user -> safeLazyKey(user.uid, index) }) { _, user ->
                                LiveRankRow(user, user.name) { ui.openUser(user.uid) }
                            }
                            if (rank.loading) item(key = "loading") { LoadMoreIndicator() }
                            if (error != null) {
                                item(key = "error") {
                                    BvButton(
                                        text = stringResource(R.string.ds_retry),
                                        onClick = { ui.vm.loadRank(type) },
                                        modifier = Modifier.padding(16.dp),
                                        style = BvButtonStyle.Tonal,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        rank.mine?.let { LiveRankRow(it, stringResource(R.string.live_rank_mine), onClick = null) }
    }
}

@Composable
private fun LiveRankRow(user: LiveRankUser, name: String, onClick: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    BvListItem(
        title = name,
        subtitle = user.medal?.let { stringResource(R.string.live_medal, it.name, it.level) },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        leading = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (user.rank > 0) user.rank.toString() else stringResource(R.string.live_rank_none),
                    modifier = if (user.rank > 0) Modifier.width(28.dp) else Modifier,
                    style = BvType.Label.copy(fontWeight = FontWeight.Bold),
                    color = if (user.rank in 1..3) scheme.primary else scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
                BvAvatar(user.face, size = 34.dp, fallbackText = name)
            }
        },
        trailing = if (user.score > 0L) {
            { Text(compactCount(user.score), style = BvType.Label, color = scheme.onSurfaceVariant) }
        } else null,
        focusScale = 1.02f,
    )
}

// ------------------------------------------------------------- 简介和左栏

/** 房间资料、公告和简介 */
@Composable
internal fun ColumnScope.LiveIntro(ui: LiveRoomUi) {
    val vm = ui.vm
    val detail = vm.detail
    val facts = buildList {
        vm.watchedText.takeIf { it.isNotBlank() }?.let { add(it) }
        vm.onlineText.takeIf { it.isNotBlank() }?.let { add(stringResource(R.string.live_online, it)) }
        if (vm.likeCount > 0L) add(stringResource(R.string.live_likes, compactCount(vm.likeCount)))
        detail?.followers?.takeIf { it > 0L }?.let { add(stringResource(R.string.live_followers, compactCount(it))) }
    }
    if (facts.isNotEmpty()) {
        Text(
            facts.joinToString(" · "),
            style = BvType.Label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    detail?.announcement?.let { IntroBlock(stringResource(R.string.live_announcement), it) }
    IntroBlock(
        stringResource(R.string.live_intro_title),
        detail?.description.orEmpty(),
        empty = stringResource(R.string.live_intro_empty),
    )
}

@Composable
private fun IntroBlock(title: String, html: String, empty: String? = null) {
    val content = remember(html) { HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim() }
    val shown = content.ifBlank { empty ?: return }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = BvType.Section, color = MaterialTheme.colorScheme.onSurface)
        Text(shown, style = BvType.Body, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 平板、双面屏、桌面半开时画面旁边的一栏：主播、常用开关、醒目留言、简介。 */
@Composable
internal fun LiveInfoPane(ui: LiveRoomUi, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LiveAnchorRow(ui)
        LiveQuickChips(ui, Modifier.padding(horizontal = 16.dp))
        if (ui.superChatMode != LiveSuperChatMode.Hidden) {
            LiveSuperChatGrid(ui, Modifier.padding(horizontal = 16.dp))
        }
        Column(
            Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { LiveIntro(ui) }
    }
}

/** 只听声音、定时停止、屏蔽，当前是什么状态直接写在上面 */
@Composable
private fun LiveQuickChips(ui: LiveRoomUi, modifier: Modifier = Modifier) {
    val vm = ui.vm
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BvChip(
            text = stringResource(R.string.live_audio_only),
            selected = vm.audioOnly,
            onClick = { ui.setAudioOnly(!vm.audioOnly) },
            icon = painterResource(R.drawable.ic_headphones_24),
        )
        BvChip(
            text = liveSleepLabel() ?: stringResource(R.string.live_sleep),
            selected = SleepTimer.state.collectAsState().value.isRunning,
            onClick = { ui.open(LiveSheet.Settings) },
            icon = painterResource(R.drawable.ic_timer_24),
        )
        BvChip(
            text = stringResource(R.string.live_shield_keywords, vm.shield?.keywords?.size ?: 0)
                .takeIf { vm.shield != null }
                ?: stringResource(R.string.live_shield),
            selected = false,
            onClick = { ui.gate.withLogin { ui.open(LiveSheet.Shield) } },
            icon = painterResource(R.drawable.ic_shield_24),
        )
    }
}

/** 窄的时候一列，宽的时候两列，最多放四条，其余在“醒目留言”页签里 */
@Composable
private fun LiveSuperChatGrid(ui: LiveRoomUi, modifier: Modifier = Modifier) {
    if (ui.vm.superChats.isEmpty()) return
    val now by rememberNowSeconds(1)
    val always = ui.superChatMode == LiveSuperChatMode.Always
    val shown = ui.vm.superChats.filter { always || it.endTime > now }.take(4)
    val columns = if (LocalDeviceProfile.current.layout == DeviceLayout.Tablet) 2 else 1
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { item ->
                    LiveSuperChatCard(
                        item, now,
                        onClick = { ui.open(LiveSheet.SuperChatMenu(item)) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (row.size < columns) Box(Modifier.weight(1f))
            }
        }
    }
}
