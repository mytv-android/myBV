package com.github.mytv.bv.ui.feature.shorts

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.ShortsLayoutRules
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberFoldPanes
import com.github.mytv.bv.ui.designsystem.theme.BvTheme
import com.github.mytv.bv.ui.feature.comment.CommentPlayer
import com.github.mytv.bv.ui.feature.video.CommentPicturePreviewerHost
import com.github.mytv.bv.ui.feature.video.rememberCommentPictures
import com.github.mytv.bv.ui.feature.video.show
import com.github.mytv.bv.ui.navigation.OnTopLevelRefresh
import com.github.mytv.bv.ui.navigation.ShortsRoute
import com.github.mytv.bv.ui.navigation.TopLevel
import com.github.mytv.bv.viewmodel.CommentViewModel
import com.github.mytv.bv.viewmodel.ShortsAction
import com.github.mytv.bv.viewmodel.ShortsEvent
import com.github.mytv.bv.viewmodel.ShortsViewModel
import dev.aaa1115910.biliapi.entity.Picture
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/**
 * 刷刷（第 9.2 节，原型 shortsPhone / shortsTablet / shortsTv；播放器池见第 10.4 节）。
 *
 * ShortsViewModel、评论 ViewModel、播放器池、弹幕与播放菜单状态在这里创建，三种布局共享。
 * 手机（最短边 < 600dp）横过来时宽度可能超过 840dp，仍按手机处理（当前视频全屏横屏播放）。
 * 折叠屏半开、双屏跨屏时不看宽度档位，一律走大屏外壳按折痕切区（如竖着半开的桌面姿态只有 700dp 宽）。
 */
@Composable
fun ShortsScreen(nav: NavController, route: ShortsRoute) {
    val vm: ShortsViewModel = koinViewModel()
    val commentVm: CommentViewModel = koinViewModel()
    val pool = rememberShortsPlayerPool(vm)
    val comments = rememberShortsComments(commentVm)
    val actions = rememberShortsActions(vm, nav)
    val scope = rememberCoroutineScope()
    val pictures = rememberCommentPictures()
    val onPictureClick: (List<Picture>, Int) -> Unit = { list, index ->
        scope.launch { pictures.show(list, index) }
    }
    // 评论里的时间点跳转当前这条视频
    val commentPlayer = remember(pool, comments) {
        CommentPlayer(
            positionMs = { pool.positionNow(comments.loadedAid) },
            seekTo = { position ->
                pool.seekTo(comments.loadedAid, position)
                true
            },
        )
    }
    val profile = LocalDeviceProfile.current
    val configuration = LocalConfiguration.current
    var started by remember { mutableStateOf(false) }

    LaunchedEffect(route.startAid) {
        vm.start(route.startAid)
        started = true
    }
    // 长按「刷刷」重新从头加载
    OnTopLevelRefresh(TopLevel.Shorts) { vm.refresh() }
    ShortsEventToasts(vm)

    val foldPanes = rememberFoldPanes()
    val split = !profile.isTv && foldPanes?.isUsable(ShortsLayoutRules.MIN_PANE.dp) == true
    val layout = when {
        split -> DeviceLayout.Tablet
        !profile.isTv && configuration.smallestScreenWidthDp < 600 -> DeviceLayout.Phone
        else -> profile.layout
    }
    // 弹幕与播放菜单三端共用一份状态；弹幕区域默认值手机「少」，其余半屏
    val danmaku = rememberShortsDanmaku(isPhone = layout == DeviceLayout.Phone)
    ShortsDanmakuLoadEffect(danmaku, pool, vm.items)
    val menu = rememberShortsMenuState(vm, pool, danmaku, actions)

    // 平板右侧信息栏与对话框跟随全局明暗（视频区域的强制深色在 ShortsTablet 里处理）；手机、电视整页深色。
    // 对话框必须与页面放在同一个主题作用域里：页面旁边再并列一个 BvTheme 会让页面整个不显示。
    BvTheme(forceDark = layout != DeviceLayout.Tablet) {
        CommentPicturePreviewerHost(state = pictures, player = commentPlayer) {
            if (vm.items.isEmpty()) {
                BvTheme(forceDark = true) {
                    ShortsStatus(
                        vm = vm,
                        started = started,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black),
                    )
                }
            } else {
                when (layout) {
                    DeviceLayout.Phone -> ShortsPhone(vm, pool, comments, actions, menu, onPictureClick)
                    DeviceLayout.Tablet -> ShortsTablet(vm, pool, comments, actions, menu, onPictureClick)
                    DeviceLayout.Tv -> ShortsTv(vm, pool, comments, actions, menu, onPictureClick)
                }
            }
            ShortsActionDialogs(actions)
        }
    }
}

/** ShortsViewModel 的操作结果提示（点赞 / 取消点赞不提示，按钮本身有变化） */
@Composable
private fun ShortsEventToasts(vm: ShortsViewModel) {
    val context = LocalContext.current
    LaunchedEffect(vm, context) {
        vm.events.collect { event ->
            val message: String? = when (event) {
                is ShortsEvent.ActionSucceeded -> when (event.action) {
                    ShortsAction.Coin -> context.getString(R.string.shorts_toast_coin)
                    ShortsAction.Favorite -> context.getString(R.string.shorts_toast_favorite)
                    ShortsAction.Follow -> context.getString(R.string.shorts_toast_follow)
                    ShortsAction.Unfollow -> context.getString(R.string.shorts_toast_unfollow)
                    ShortsAction.AddToView -> context.getString(R.string.shorts_toast_toview_add)
                    ShortsAction.DelToView -> context.getString(R.string.shorts_toast_toview_del)
                    ShortsAction.Like, ShortsAction.Unlike -> null
                }

                is ShortsEvent.ActionFailed -> context.getString(R.string.shorts_toast_failed, event.message.orEmpty())
                is ShortsEvent.LoginRequired -> context.getString(R.string.shorts_toast_login)
                is ShortsEvent.LoadFailed -> context.getString(R.string.shorts_toast_load_failed, event.message.orEmpty())
            }
            message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        }
    }
}
