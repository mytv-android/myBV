package com.github.mytv.bv.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import com.github.mytv.bv.appui.R
import kotlin.reflect.KClass

/** 四个一级入口（顺序固定）：首页 · 刷刷 · 动态 · 我的。影视和直播是首页标签。 */
enum class TopLevel(
    val route: Any,
    val routeClass: KClass<*>,
    @param:StringRes val label: Int,
    val icon: @Composable () -> Painter,
    val iconSelected: @Composable () -> Painter,
) {
    Home(HomeRoute, HomeRoute::class, R.string.nav_home, { painterResource(R.drawable.ic_home_outlined_24) }, { painterResource(R.drawable.ic_home_24) }),
    Shorts(ShortsRoute(), ShortsRoute::class, R.string.nav_shorts, { painterResource(R.drawable.ic_shorts_24) }, { painterResource(R.drawable.ic_shorts_filled_24) }),
    Dynamic(DynamicRoute, DynamicRoute::class, R.string.nav_dynamic, { painterResource(R.drawable.ic_subscriptions_outlined_24) }, { painterResource(R.drawable.ic_subscriptions_24) }),
    Me(MeRoute, MeRoute::class, R.string.nav_me, { painterResource(R.drawable.ic_person_outlined_24) }, { painterResource(R.drawable.ic_person_24) });

    companion object {
        fun of(destination: NavDestination?): TopLevel? =
            destination?.let { dest -> entries.firstOrNull { dest.hasRoute(it.routeClass) } }

        /** 纯净模式不提供刷刷（推荐流）；影视和直播本来就不在一级导航里。 */
        fun visible(pureMode: Boolean): List<TopLevel> =
            if (pureMode) entries.filter { it != Shorts } else entries
    }
}
