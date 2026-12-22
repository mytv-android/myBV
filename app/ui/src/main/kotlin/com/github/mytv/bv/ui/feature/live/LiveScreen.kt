package com.github.mytv.bv.ui.feature.live

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberFoldPanes
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.viewmodel.live.LiveHomeViewModel
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * 直播（首页第 9.x 节，对齐 home 的三端组织）。
 * LiveHomeViewModel 在这里创建（koinViewModel，挂当前导航项），三种布局共享。
 */
@Composable
fun LiveScreen(
    nav: NavController,
    embedded: Boolean = false,
    compact: Boolean = false,
    tvEntryPending: Boolean? = null,
    onTvEntryDone: () -> Unit = {},
    onTvEntryRequest: () -> Unit = {},
    onTvAtTopChange: (Boolean) -> Unit = {},
) {
    val vm: LiveHomeViewModel = koinViewModel()
    val userRepository: UserRepository = koinInject()
    val login = userRepository.isLogin
    val layout = LocalDeviceProfile.current.layout
    // 纯净模式：只提供已关注主播的直播间，推荐和分区都不加载
    if (LocalPureMode.current.enabled) {
        FollowingLivePage(nav, vm, login)
        return
    }
    // “关注”后面要写有几个人在播，进来就读
    LaunchedEffect(login) { vm.ensureFollowing(login) }
    // 竖向分隔（书本半开 / 双屏跨屏）：筛选与网格各占一块逻辑屏
    val foldPanes = rememberFoldPanes()?.takeIf { !embedded && it.vertical && it.isUsable(300.dp) }

    when {
        compact -> LivePhone(nav, vm, login, embedded = embedded)
        foldPanes != null && layout != DeviceLayout.Tv ->
            LiveTablet(nav, vm, login, foldPanes = foldPanes)

        layout == DeviceLayout.Phone -> LivePhone(nav, vm, login, embedded = embedded)
        layout == DeviceLayout.Tablet -> LiveTablet(nav, vm, login, embedded = embedded)
        else -> LiveTv(nav, vm, login, embedded, tvEntryPending, onTvEntryDone, onTvEntryRequest, onTvAtTopChange)
    }
}
