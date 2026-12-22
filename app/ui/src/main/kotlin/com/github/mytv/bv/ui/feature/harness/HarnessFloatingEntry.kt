package com.github.mytv.bv.ui.feature.harness

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.harness.HarnessConfigStore
import com.github.mytv.bv.harness.HarnessOverlayState
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberFoldPanes
import com.github.mytv.bv.ui.navigation.CollectionRoute
import com.github.mytv.bv.ui.navigation.DynamicRoute
import com.github.mytv.bv.ui.navigation.FavoriteRoute
import com.github.mytv.bv.ui.navigation.FollowingRoute
import com.github.mytv.bv.ui.navigation.FollowingSeasonRoute
import com.github.mytv.bv.ui.navigation.HarnessRoute
import com.github.mytv.bv.ui.navigation.HistoryRoute
import com.github.mytv.bv.ui.navigation.HomeRoute
import com.github.mytv.bv.ui.navigation.LiveRoute
import com.github.mytv.bv.ui.navigation.PgcRoute
import com.github.mytv.bv.ui.navigation.SearchRoute
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.navigation.SpaceRoute
import com.github.mytv.bv.ui.navigation.TagRoute
import com.github.mytv.bv.ui.navigation.ToViewRoute
import com.github.mytv.bv.ui.navigation.VideoRoute
import org.koin.compose.koinInject

@Composable
internal fun HarnessFloatingEntry(
    nav: NavHostController,
    destination: NavDestination?,
    bottomBarPadding: Dp,
) {
    val profile = LocalDeviceProfile.current
    val config: HarnessConfigStore = koinInject()
    val configured by config.hasReadyState.collectAsStateWithLifecycle()
    val detailFullscreen by HarnessOverlayState.detailFullscreen.collectAsStateWithLifecycle()
    // PlayerRoute / ShortsRoute / LivePlayerRoute / OfflinePlayerRoute 不在白名单；
    // 详情内嵌全屏不占新路由，因此还要检查 detailFullscreen。
    val allowed = destination?.let { route ->
        route.hasRoute(HomeRoute::class) || route.hasRoute(DynamicRoute::class) ||
            route.hasRoute(PgcRoute::class) || route.hasRoute(LiveRoute::class) ||
            route.hasRoute(SearchRoute::class) || route.hasRoute(VideoRoute::class) ||
            route.hasRoute(SeasonRoute::class) || route.hasRoute(HistoryRoute::class) ||
            route.hasRoute(FavoriteRoute::class) || route.hasRoute(ToViewRoute::class) ||
            route.hasRoute(FollowingRoute::class) || route.hasRoute(FollowingSeasonRoute::class) ||
            route.hasRoute(SpaceRoute::class) || route.hasRoute(TagRoute::class) || route.hasRoute(CollectionRoute::class)
    } == true
    if (profile.isTv || !configured || !allowed || detailFullscreen) return

    val panes = rememberFoldPanes()?.takeIf { it.vertical && it.isUsable(200.dp) }
    Box(if (panes != null) Modifier.width(panes.first).fillMaxHeight() else Modifier.fillMaxSize()) {
        FloatingActionButton(
            onClick = { nav.navigate(HarnessRoute()) { launchSingleTop = true } },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = bottomBarPadding + 20.dp),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Icon(painterResource(R.drawable.ic_myharness_24), contentDescription = "打开 myHarness")
        }
    }
}
