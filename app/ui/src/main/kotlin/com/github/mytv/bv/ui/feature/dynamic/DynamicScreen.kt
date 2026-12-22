package com.github.mytv.bv.ui.feature.dynamic

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import dev.aaa1115910.biliapi.entity.Picture
import dev.aaa1115910.biliapi.entity.user.DynamicItem
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberFoldPanes
import com.github.mytv.bv.ui.feature.video.CommentPicturePreviewerHost
import com.github.mytv.bv.ui.feature.video.rememberCommentPictures
import com.github.mytv.bv.ui.feature.video.show
import com.github.mytv.bv.ui.navigation.LiveRoute
import com.github.mytv.bv.ui.navigation.LoginRoute
import com.github.mytv.bv.ui.puremode.LocalPureMode
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.home.DynamicViewModel
import com.github.mytv.bv.viewmodel.user.FollowViewModel
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/** 三端共享的动作。 */
internal class DynamicActions(
    /** 打开一条动态：视频 → 视频详情，番剧 → 番剧详情，其他 → 动态详情。 */
    val open: (DynamicItem) -> Unit,
    /** 点图片：打开图片查看器。 */
    val onPictures: (List<Picture>, Int) -> Unit,
    /** 重新加载动态（电视端菜单键 / 触屏下拉刷新）。 */
    val refresh: () -> Unit,
    val onLogin: () -> Unit,
    val onLive: () -> Unit,
)

/**
 * 动态（第 9.7 节，原型 dynPhone / dynTablet / dynTv）。
 * 数据：DynamicViewModel（全部动态）、FollowViewModel（头像行）、CommentViewModel（平板右栏评论）。
 * 纯净模式下作为首页时传 [videoOnly]：固定只看视频投稿。无论哪种用法，纯净模式都会按
 * 「作者已关注」过滤列表（[PureModeState.allowsDynamic]）。
 */
@Composable
fun DynamicScreen(nav: NavController, videoOnly: Boolean = false) {
    val vm: DynamicViewModel = koinViewModel()
    val followVm: FollowViewModel = koinViewModel()
    val commentVm: CommentViewModel = koinViewModel()
    // 用 State 而不是快照：关注名单刷新后 DynamicPageState 的列表要重新过滤
    val pureMode = rememberUpdatedState(LocalPureMode.current)
    val state = remember(vm, followVm, commentVm, videoOnly) {
        DynamicPageState(vm, followVm, commentVm, videoOnly = videoOnly, pureMode = pureMode)
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pictures = rememberCommentPictures()
    val layout = LocalDeviceProfile.current.layout
    // 竖向分隔（书本半开 / 双屏跨屏）：列表与详情各占一块逻辑屏
    val foldPanes = rememberFoldPanes()?.takeIf { it.vertical && it.isUsable(300.dp) }

    LaunchedEffect(state.isLogin) { state.ensureLoaded() }
    LaunchedEffect(state.upFilter, state.kind, state.items.size, state.loading) { state.autoFill() }

    val actions = remember(nav, state) {
        DynamicActions(
            open = { openDynamic(nav, context, it) },
            onPictures = { list, index -> scope.launch { pictures.show(list, index) } },
            refresh = state::refresh,
            onLogin = { nav.navigate(LoginRoute) },
            onLive = { nav.navigate(LiveRoute) },
        )
    }

    CommentPicturePreviewerHost(state = pictures, modifier = Modifier.fillMaxSize()) {
        when {
            foldPanes != null && layout != DeviceLayout.Tv ->
                DynamicTablet(state, actions, foldPanes = foldPanes)

            layout == DeviceLayout.Phone -> DynamicPhone(state, actions)
            layout == DeviceLayout.Tablet -> DynamicTablet(state, actions)
            else -> DynamicTv(state, actions)
        }
    }
}
