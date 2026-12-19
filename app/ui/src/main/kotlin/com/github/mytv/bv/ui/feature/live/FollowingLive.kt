package com.github.mytv.bv.ui.feature.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import dev.aaa1115910.biliapi.http.entity.live.LiveRoomItem
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.WidthClass
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.timeline.SubPageLoginPrompt
import com.github.mytv.bv.ui.navigation.LivePlayerRoute
import com.github.mytv.bv.ui.navigation.LocalBottomBarPadding
import com.github.mytv.bv.ui.navigation.LoginRoute
import com.github.mytv.bv.viewmodel.live.LiveHomeViewModel

/**
 * 纯净模式的直播页：只有「关注的主播」一个列表，推荐和分区都不请求。
 * 手机 / 平板 / 电视共用，只有列数和边距不同。
 */
@Composable
internal fun FollowingLivePage(nav: NavController, vm: LiveHomeViewModel, login: Boolean) {
    val profile = LocalDeviceProfile.current
    val phone = profile.layout == DeviceLayout.Phone
    val columns = when {
        !phone -> GridCells.Adaptive(180.dp)
        // 与 LivePhone 一致：宽度 Medium（600–840dp）时 3 列，否则 2 列
        profile.width == WidthClass.Medium -> GridCells.Fixed(3)
        else -> GridCells.Fixed(2)
    }
    val bottom = if (phone) LocalBottomBarPadding.current + 16.dp else 16.dp
    val openRoom: (LiveRoomItem) -> Unit = { nav.navigate(LivePlayerRoute(it.roomId)) }

    LaunchedEffect(login) { vm.ensureFollowing(login) }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(
                start = if (profile.isTv) 48.dp else 0.dp,
                end = if (profile.isTv) 48.dp else 0.dp,
                top = if (profile.isTv) 27.dp else 0.dp,
            ),
    ) {
        Text(
            stringResource(if (phone) R.string.pure_mode_live_title else R.string.nav_live),
            style = BvType.PageTitle,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
        )
        if (!login) {
            SubPageLoginPrompt(
                onLogin = { nav.navigate(LoginRoute) },
                modifier = Modifier.padding(bottom = bottom),
            )
        } else {
            LiveRoomGridPage(
                items = vm.followingList,
                loading = vm.followingLoading,
                columns = columns,
                onOpen = openRoom,
                // 关注接口没有分页参数，一次加载完
                onLoadMore = {},
                onRetry = { vm.ensureFollowing(true) },
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = bottom),
                showLoadMore = false,
            )
        }
    }
}
