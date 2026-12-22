package com.github.mytv.bv.ui.feature.search

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.LocalWindowFold
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.navigation.SearchRoute

/** 搜索。route.query 不为空时直接打开结果。状态由五种布局共用，开合、旋转时不丢。 */
@Composable
fun SearchScreen(nav: NavController, route: SearchRoute) {
    val state = rememberSearchUiState(route)
    val actions = rememberSearchActions(nav, state)
    val panes = rememberBvPaneLayout()
    val dualScreen = LocalWindowFold.current?.isDualScreen == true
    val layout = LocalDeviceProfile.current.layout
    when {
        layout == DeviceLayout.Tv -> SearchTv(state, actions)
        panes is BvPaneLayout.Split && dualScreen -> SearchDualScreen(nav, state, actions, panes)
        panes is BvPaneLayout.Split -> SearchFold(nav, state, actions, panes)
        layout == DeviceLayout.Tablet -> SearchTablet(state, actions)
        else -> SearchPhone(nav, state, actions)
    }
}
