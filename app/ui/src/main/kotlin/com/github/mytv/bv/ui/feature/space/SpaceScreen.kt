package com.github.mytv.bv.ui.feature.space

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.feature.dynamic.DynamicActionScope
import com.github.mytv.bv.ui.feature.video.CommentPicturePreviewerHost
import com.github.mytv.bv.ui.feature.video.rememberCommentPictures
import com.github.mytv.bv.ui.feature.video.show
import com.github.mytv.bv.ui.navigation.SpaceRoute
import com.github.mytv.bv.viewmodel.user.CollectionViewModel
import com.github.mytv.bv.viewmodel.user.UserSpaceViewModel
import dev.aaa1115910.biliapi.entity.Picture
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/**
 * UP 主空间：投稿、合集、动态、收藏夹、追番。
 * 手机一栏到底；平板、折叠屏和双面屏左边是资料、标签和选看什么，右边是内容；电视见 [SpaceTv]。
 */
@Composable
fun SpaceScreen(nav: NavController, route: SpaceRoute) {
    val vm: UserSpaceViewModel = koinViewModel()
    val detail: CollectionViewModel = koinViewModel()
    val isTv = LocalDeviceProfile.current.isTv
    val layout = rememberBvPaneLayout(tabletFirst = 400.dp)
    val state = rememberSpaceState(vm, detail, nav, split = layout is BvPaneLayout.Split)
    LaunchedEffect(vm, route.mid) {
        vm.open(route.mid)
        // 从直播间等页面回来也会再查一次
        vm.refreshLive()
    }

    val pictures = rememberCommentPictures()
    val scope = rememberCoroutineScope()
    val showPictures: (List<Picture>, Int) -> Unit = { list, index -> scope.launch { pictures.show(list, index) } }

    if (!isTv) {
        BackHandler(!state.split && state.tab == SpaceTab.Favorites && vm.folder != null) { vm.closeFolder() }
        BackHandler(state.searching || vm.keyword.isNotEmpty()) { state.closeSearch() }
    }
    CommentPicturePreviewerHost(pictures) {
        DynamicActionScope(nav, showPictures) { _ ->
            when {
                isTv -> {
                    SpaceTv(state)
                    SpaceOverlays(state)
                }

                layout is BvPaneLayout.Split -> BvTwoPane(
                    layout = layout,
                    modifier = Modifier.background(MaterialTheme.colorScheme.surface),
                    first = {
                        SpaceMain(state, showPictures)
                        // 弹层出现在点开它的这一栏
                        SpaceOverlays(state)
                    },
                    second = { SpaceDetailPane(state, showPictures, touchesTop = layout.vertical) },
                )

                else -> {
                    SpaceMain(state, showPictures)
                    SpaceOverlays(state)
                }
            }
        }
    }
}
