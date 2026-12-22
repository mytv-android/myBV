package com.github.mytv.bv.ui.feature.me

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.ColorTile
import com.github.mytv.bv.ui.designsystem.component.SectionHeader
import com.github.mytv.bv.ui.designsystem.component.VideoCard
import com.github.mytv.bv.ui.designsystem.component.safeLazyKey
import com.github.mytv.bv.ui.feature.home.fullBleed
import com.github.mytv.bv.ui.feature.message.UnreadBadge
import com.github.mytv.bv.ui.navigation.AccountsRoute
import com.github.mytv.bv.ui.navigation.FollowingRoute
import com.github.mytv.bv.ui.navigation.HistoryRoute
import com.github.mytv.bv.ui.navigation.LocalBottomBarPadding
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.ui.navigation.LoginRoute
import com.github.mytv.bv.ui.navigation.SettingsRoute

/**
 * 手机「我的」（原型 mePhone）：Column(padding(top = statusBar + 16, 水平 20), spacedBy 18)：
 * 资料头 → 2×2 彩色入口卡（spacedBy 10）→「继续观看」+「全部」→ 横向 VideoCard(150, 进度, 无副信息)
 * → 列表卡（圆角 24、surfaceContainerLow、padding 6）：关注的 UP 主 / 账号与用户锁 / 退出登录（已登录）/ 设置。
 */
@Composable
internal fun MePhone(nav: NavController, state: MeState, onLogout: () -> Unit) {
    val bottom = LocalBottomBarPadding.current + 16.dp
    val continueItems = state.continueItems
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            // 状态栏留在滚动区外面，往下滚时内容不会叠在时间和图标下面
            .windowInsetsPadding(WindowInsets.statusBars)
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        MeHeader(state, onLogin = { nav.navigate(LoginRoute) })

        ColorTile(
            title = stringResource(MeEntry.Harness.title),
            subtitle = stringResource(R.string.me_harness_sub),
            icon = MeEntry.Harness.icon(),
            role = MeEntry.Harness.role,
            onClick = { nav.navigate(MeEntry.Harness.route) },
            modifier = Modifier.fillMaxWidth(),
        )

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MeEntry.tiles(LocalPureMode.current.enabled).chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { entry ->
                        ColorTile(
                            title = stringResource(entry.title),
                            subtitle = state.subtitle(entry),
                            icon = entry.icon(),
                            role = entry.role,
                            onClick = { nav.navigate(entry.route) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        if (continueItems.isNotEmpty()) {
            SectionHeader(
                title = stringResource(R.string.me_continue),
                action = stringResource(R.string.me_all),
                onAction = { nav.navigate(HistoryRoute) },
            )
            LazyRow(
                modifier = Modifier.fullBleed(20.dp),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(
                    items = continueItems,
                    key = { index, entry -> safeLazyKey(entry.card.avid, index) },
                    contentType = { _, _ -> "video" },
                ) { _, entry ->
                    VideoCard(
                        data = entry.card,
                        onClick = { nav.openHistory(entry) },
                        width = 150.dp,
                        progress = entry.progress,
                        showMeta = false,
                    )
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(6.dp)
        ) {
            val iconContainer = MaterialTheme.colorScheme.surfaceContainerHighest
            listOf(MeEntry.Offline, MeEntry.Messages).forEach { entry ->
                BvListItem(
                    title = stringResource(entry.title),
                    subtitle = state.subtitle(entry),
                    icon = entry.icon(),
                    iconContainerColor = iconContainer,
                    onClick = { nav.navigate(entry.route) },
                    trailing = { if (entry == MeEntry.Messages) UnreadBadge(state.unread) },
                )
            }
            BvListItem(
                title = stringResource(R.string.me_following_ups),
                subtitle = state.subtitle(MeEntry.Following).ifEmpty { null },
                icon = painterResource(R.drawable.ic_person_24),
                iconContainerColor = iconContainer,
                onClick = { nav.navigate(FollowingRoute) },
            )
            IncognitoRow(iconContainer)
            BvListItem(
                title = stringResource(R.string.me_accounts),
                subtitle = state.subtitle(MeEntry.Accounts),
                icon = painterResource(R.drawable.ic_shield_24),
                iconContainerColor = iconContainer,
                onClick = { nav.navigate(AccountsRoute) },
            )
            if (state.isLogin) {
                BvListItem(
                    title = stringResource(R.string.me_logout),
                    subtitle = stringResource(R.string.me_logout_sub),
                    icon = painterResource(R.drawable.ic_logout_24),
                    iconContainerColor = iconContainer,
                    iconContentColor = MaterialTheme.colorScheme.error,
                    onClick = onLogout,
                )
            }
            BvListItem(
                title = stringResource(R.string.me_settings),
                subtitle = stringResource(R.string.me_settings_sub),
                icon = painterResource(R.drawable.ic_settings_24),
                iconContainerColor = iconContainer,
                onClick = { nav.navigate(SettingsRoute()) },
            )
        }
    }
}
