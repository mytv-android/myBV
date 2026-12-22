package com.github.mytv.bv.ui.feature.me

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.ColorTile
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.component.VideoCard
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.designsystem.focus.TvRowPivot
import com.github.mytv.bv.ui.designsystem.focus.rememberTvFocusMemory
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.ui.navigation.AccountsRoute
import com.github.mytv.bv.ui.navigation.LoginRoute
import com.github.mytv.bv.ui.navigation.TvReturnToContent
import com.github.mytv.bv.ui.puremode.LocalPureMode

/**
 * 电视「我的」（原型 meTv），导航轨叠在左侧，内容从 x = 96 开始：
 * - 顶部 Row at (96, 27, 48)，spacedBy 12：资料头 + Spacer +「消息」「无痕」「切换账号」，已登录时另有「退出登录」；用户锁在账号页里；
 * - 5 个彩色入口卡 at (96, 118, 48)，一行 spacedBy 14，聚焦放大 1.05（ColorTile 自带），第一个为初始焦点；
 * - 「继续观看」at (96, 300)：SectionHeader + VideoCard(190, 进度, 无副信息) 横排。
 */
@Composable
internal fun MeTv(nav: NavController, state: MeState, onLogout: () -> Unit) {
    val firstTile = remember { FocusRequester() }
    val memory = rememberTvFocusMemory()
    LaunchedEffect(Unit) {
        // 从子页面回来时回到离开前的入口或卡片
        if (memory.restoreOnce()) return@LaunchedEffect
        withFrameNanos { }
        firstTile.tryRequestFocus()
    }
    TvReturnToContent { memory.focusSaved() || firstTile.tryRequestFocus() }
    val continueItems = state.continueItems

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 96.dp, top = 27.dp, end = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MeHeader(state, onLogin = { nav.navigate(LoginRoute) })
            Spacer(Modifier.weight(1f))
            Row(
                Modifier
                    .focusRestorer()
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BvButton(
                    text = stringResource(R.string.me_harness),
                    onClick = { nav.navigate(MeEntry.Harness.route) },
                    modifier = remember(memory) { memory.item("harness") },
                    style = BvButtonStyle.Tonal,
                    icon = painterResource(R.drawable.ic_myharness_24),
                )
                BvButton(
                    text = if (state.unread > 0) {
                        stringResource(R.string.me_messages_count, state.unread.coerceAtMost(999))
                    } else stringResource(R.string.me_messages),
                    onClick = { nav.navigate(MeEntry.Messages.route) },
                    modifier = remember(memory) { memory.item("messages") },
                    style = BvButtonStyle.Tonal,
                    icon = painterResource(R.drawable.ic_mail_24),
                )
                IncognitoButton(remember(memory) { memory.item("incognito") })
                BvButton(
                    text = stringResource(R.string.me_switch_account),
                    onClick = { nav.navigate(AccountsRoute) },
                    modifier = remember(memory) { memory.item("accounts") },
                    style = BvButtonStyle.Tonal,
                    icon = painterResource(R.drawable.ic_person_24),
                )
                if (state.isLogin) {
                    BvButton(
                        text = stringResource(R.string.me_logout),
                        onClick = onLogout,
                        style = BvButtonStyle.Outlined,
                        icon = painterResource(R.drawable.ic_logout_24),
                    )
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 96.dp, top = 118.dp, end = 48.dp)
                .height(IntrinsicSize.Max)
                .focusRestorer()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            (MeEntry.tiles(LocalPureMode.current.enabled) + MeEntry.Offline).forEachIndexed { index, entry ->
                ColorTile(
                    title = stringResource(entry.title),
                    subtitle = state.subtitle(entry),
                    icon = entry.icon(),
                    role = entry.role,
                    onClick = { nav.navigate(entry.route) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(if (index == 0) Modifier.focusRequester(firstTile) else Modifier)
                        .then(remember(memory, entry) { memory.item("tile/$entry") }),
                )
            }
        }

        if (continueItems.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 300.dp)
            ) {
                SectionHeader(
                    title = stringResource(R.string.me_continue),
                    modifier = Modifier.padding(start = 96.dp, end = 48.dp),
                )
                TvRowPivot {
                    LazyRow(
                        state = rememberLazyListState(),
                        // 视口从导航轨右边缘（收起 76dp）开始：往右翻时卡片不会滑到侧栏下面
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 76.dp)
                            .focusRestorer()
                            .focusGroup(),
                        contentPadding = PaddingValues(start = 24.dp, end = 48.dp, top = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        itemsIndexed(
                            items = continueItems,
                            key = { index, entry -> safeLazyKey(entry.card.avid, index) },
                            contentType = { _, _ -> "video" },
                        ) { index, entry ->
                            VideoCard(
                                data = entry.card,
                                onClick = { nav.openHistory(entry) },
                                modifier = remember(memory, index) { memory.item("continue/$index") },
                                width = 190.dp,
                                progress = entry.progress,
                                showMeta = false,
                            )
                        }
                    }
                }
            }
        }
    }
}
