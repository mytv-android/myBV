package com.github.mytv.bv.ui.navigation

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.repositories.ToViewRepository
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.harness.HarnessOverlayState
import com.github.mytv.bv.harness.mcp.BvMcpController
import com.github.mytv.bv.ui.designsystem.adaptive.LocalContentStartInset
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.NavKind
import com.github.mytv.bv.ui.designsystem.adaptive.rememberFoldPanes
import com.github.mytv.bv.ui.designsystem.adaptive.trackLastTouch
import com.github.mytv.bv.ui.designsystem.component.BvMessageHost
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.FlushMessagesOnChange
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.component.LocalVideoCardActions
import com.github.mytv.bv.ui.designsystem.component.VideoCardActions
import com.github.mytv.bv.ui.designsystem.component.bvMessageKeys
import com.github.mytv.bv.ui.designsystem.nav.PhoneNavBar
import com.github.mytv.bv.ui.designsystem.nav.TabletRail
import com.github.mytv.bv.ui.designsystem.nav.TvRail
import com.github.mytv.bv.ui.designsystem.nav.TvRailTarget
import com.github.mytv.bv.ui.feature.comment.LocalLinkNavigator
import com.github.mytv.bv.ui.feature.harness.BvMcpToolBridge
import com.github.mytv.bv.ui.feature.harness.HarnessFloatingEntry
import com.github.mytv.bv.ui.feature.harness.HarnessOverlayHost
import com.github.mytv.bv.ui.feature.harness.rememberHarnessTools
import com.github.mytv.bv.ui.feature.settings.UpdatePillHost
import com.github.mytv.bv.viewmodel.UserViewModel
import com.github.mytv.bv.util.AppScope
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/** 手机布局下一级页面滚动内容底部需要留出的导航栏高度（64dp + 系统导航栏 inset）。 */
val LocalBottomBarPadding = compositionLocalOf { 0.dp }

/** 电视全屏页面（刷刷）用 ← 或左缘手势把焦点移回导航轨，从而唤起自动隐藏的导航轨。 */
val LocalTvRailReveal = compositionLocalOf<(() -> Unit)?> { null }

/**
 * 电视外壳的返回键 / 导航轨状态。页面显示自己的全屏层（首启提示、面板、快进）时用
 * [TvPageBackLayer] 登记，外壳就把返回键让给页面：
 *
 * 外壳的 BackHandler 注册在 NavHost 之后，分发优先级比页面里所有的 BackHandler 都高。
 * 不登记的话，页面里的分层返回全被它挡掉——按返回只会把焦点移回导航轨，提示层永远收不到返回键；
 * 同时导航轨切页 250ms 后还会把焦点抢回自己身上，提示层连确认键也收不到。
 */
class TvShellUiState {
    /** 页面上正在显示的全屏层个数 */
    var pageLayers by mutableIntStateOf(0)
        private set

    /** 焦点在导航轨上按右时由页面接手，回到进导航轨之前的位置；返回 false 按系统的方向规则走 */
    internal var returnToContent: (() -> Boolean)? = null

    internal fun addPageLayer() {
        pageLayers++
    }

    internal fun removePageLayer() {
        pageLayers--
    }
}

val LocalTvShellUiState = staticCompositionLocalOf<TvShellUiState?> { null }

/**
 * 电视一级页面登记“从导航轨回到内容”落在哪。导航轨展开后盖住内容最左边，系统按距离找会落到别的标签上，
 * 而标签一聚焦就切页。
 */
@Composable
internal fun TvReturnToContent(action: () -> Boolean) {
    val state = LocalTvShellUiState.current ?: return
    val latest by rememberUpdatedState(action)
    DisposableEffect(state) {
        val own = { latest() }
        state.returnToContent = own
        // 切页有过渡动画，新页面先登记、旧页面后销毁，不能把新页面的清掉
        onDispose { if (state.returnToContent === own) state.returnToContent = null }
    }
}

/** 页面显示了全屏层（[enabled]）时调用：外壳不再处理返回，导航轨也不抢焦点。 */
@Composable
fun TvPageBackLayer(enabled: Boolean) {
    val state = LocalTvShellUiState.current ?: return
    DisposableEffect(state, enabled) {
        if (enabled) state.addPageLayer()
        onDispose { if (enabled) state.removePageLayer() }
    }
}

/**
 * 应用外壳（第 8.3 节）：
 * - Bar：NavHost 铺满，一级页面时 PhoneNavBar 叠在底部；
 * - Rail / RailExpanded：TabletRail + NavHost，非一级页面隐藏导航轨（搜索页显示，不选中任何项）；
 * - TvRail：NavHost 铺满，一级页面与搜索页时 TvRail 叠在左侧。
 * 三种情况共用同一棵树，只切换导航组件的显隐。
 */
@Composable
fun AppShell(nav: NavHostController) {
    val profile = LocalDeviceProfile.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toViewRepository: ToViewRepository = koinInject()
    val session: BiliSessionApi = koinInject()
    val mcpController: BvMcpController = koinInject()
    val harnessTools = rememberHarnessTools(nav)
    val mcpBridge = remember(harnessTools) { BvMcpToolBridge(harnessTools) }
    DisposableEffect(mcpController, mcpBridge) {
        mcpController.attachToolProvider(mcpBridge)
        onDispose { mcpController.detachToolProvider(mcpBridge) }
    }
    // 待提交的撤销操作要能活过换页和旋转，所以用应用级协程
    val messages = remember { BvMessages(AppScope) }
    val writeGate = rememberWriteGate(session, AppScope, messages)
    val onAddToView: (Long) -> Unit = { aid ->
        scope.launch {
            val ok = runCatching { toViewRepository.addToView(aid) }.isSuccess
            Toast.makeText(
                context,
                if (ok) R.string.shell_toview_added else R.string.shell_toview_failed,
                Toast.LENGTH_SHORT
            ).show()
        }
    }
    val backStack by nav.currentBackStackEntryAsState()
    val harnessOpen by HarnessOverlayState.open.collectAsStateWithLifecycle()
    val destination = backStack?.destination
    val current = TopLevel.of(destination)
    val onSearchPage = destination?.hasRoute(SearchRoute::class) == true

    val actions = remember(nav) {
        object : VideoCardActions {
            override fun openShorts(aid: Long) = nav.navigate(ShortsRoute(startAid = aid))
            override fun addToView(aid: Long) = onAddToView(aid)
            override fun openUp(mid: Long) = nav.navigate(SpaceRoute(mid))
        }
    }

    val isTv = profile.navKind == NavKind.TvRail
    val showBar = profile.navKind == NavKind.Bar && current != null
    val showTabletRail = (profile.navKind == NavKind.Rail || profile.navKind == NavKind.RailExpanded) &&
        (current != null || onSearchPage)
    val showTvRail = isTv && (current != null || onSearchPage)
    // 刷刷全屏播放时导航轨自动隐藏；← 或左缘手势通过 LocalTvRailReveal 把它唤回
    val hideTvRail = isTv && current == TopLevel.Shorts
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barPadding = 64.dp + navBarBottom
    // 折叠边在窗口坐标里定位，内容区从导航轨右侧开始，分区时要扣掉这段偏移
    val contentStartInset = if (showTabletRail) {
        if (profile.navKind == NavKind.RailExpanded) 220.dp else 96.dp
    } else {
        0.dp
    }
    // 竖向分隔且没有导航轨（Compact 双屏）时，底部导航栏只占左逻辑屏
    val foldBarWidth = rememberFoldPanes()
        ?.takeIf { it.vertical && it.isUsable(200.dp) }
        ?.first

    val userViewModel: UserViewModel = koinViewModel()
    val refresher = remember { TopLevelRefresher() }
    // 长按 / 双击一级入口：当前页直接刷新，其它页照常切换
    val onLongSelect: (TopLevel) -> Unit = { top ->
        if (TopLevel.of(nav.currentDestination) == top) refresher.refresh(top) else nav.navigateTopLevel(top)
    }
    val railRequester = remember { FocusRequester() }
    var railFocused by remember { mutableStateOf(false) }
    var lastBack by remember { mutableLongStateOf(0L) }
    val shellUi = remember { TvShellUiState() }
    val pageHasLayers = shellUi.pageLayers > 0
    val revealRail: () -> Unit = remember(railRequester) {
        { runCatching { railRequester.requestFocus() } }
    }

    CompositionLocalProvider(
        LocalVideoCardActions provides actions,
        LocalLinkNavigator provides nav,
        LocalTvRailReveal provides revealRail,
        LocalTvShellUiState provides shellUi,
        LocalTopLevelRefresher provides refresher,
        LocalBvMessages provides messages,
        LocalWriteGate provides writeGate,
        // 原型尺寸精确到 dp，不让 M3 把小按钮的布局撑到 48dp
        LocalMinimumInteractiveComponentSize provides Dp.Unspecified,
    ) {
        // NavHost 在组合树里的位置在三种外壳之间保持不变：导航栏 / 导航轨只是在它旁边出现或消失。
        // 这样手机横竖屏、折叠屏、分屏切换外壳时页面（含正在播放的播放器）不会被销毁重建（第 14.3 节）。
        // 不用 movableContentOf：移动含 AndroidView / Pager 的页面会触发 Compose 的 LayoutNode 崩溃。
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .then(if (isTv) Modifier.bvMessageKeys(messages) else Modifier.trackLastTouch())
        ) {
            FlushMessagesOnChange(messages, backStack?.id)
            Row(Modifier.fillMaxSize()) {
                if (showTabletRail) {
                    TabletRail(
                        current = current,
                        expanded = profile.navKind == NavKind.RailExpanded,
                        onSelect = nav::navigateTopLevel,
                        onSearch = { nav.navigate(SearchRoute()) { launchSingleTop = true } },
                        onSettings = { nav.navigate(SettingsRoute()) },
                        onLongSelect = onLongSelect,
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    CompositionLocalProvider(
                        LocalBottomBarPadding provides if (showBar) barPadding else 0.dp,
                        LocalContentStartInset provides contentStartInset,
                    ) {
                        BvNavHost(nav, Modifier.fillMaxSize())
                    }
                }
            }
            if (isTv) {
                // 必须在 NavHost 之后注册，才能先于 NavHost 自己的返回处理
                // 电视返回键（一级页面）：焦点不在导航轨 → 移到导航轨当前项；已在导航轨 → 3 秒内再按一次退出
                // 页面有自己的全屏层时不拦：返回键交给页面的分层返回（提示 → 面板 → 快进）
                BackHandler(enabled = current != null && !pageHasLayers) {
                    if (!railFocused) {
                        runCatching { railRequester.requestFocus() }
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastBack < 3000) {
                            (context as? Activity)?.finish()
                        } else {
                            lastBack = now
                            Toast.makeText(context, R.string.shell_press_back_again_exit, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            if (showBar) current?.let { top ->
                PhoneNavBar(
                    current = top,
                    onSelect = nav::navigateTopLevel,
                    onLongSelect = onLongSelect,
                    overVideo = top == TopLevel.Shorts,
                    modifier = if (foldBarWidth != null) {
                        Modifier
                            .align(Alignment.BottomStart)
                            .width(foldBarWidth)
                    } else {
                        Modifier.align(Alignment.BottomCenter)
                    },
                )
            }
            HarnessFloatingEntry(
                destination = destination,
                bottomBarPadding = if (showBar) barPadding else navBarBottom,
            )
            // 更新下载中的非模态进度条：浮在所有页面之上，不拦截焦点和按键
            UpdatePillHost(bottomBarPadding = if (showBar) barPadding else 0.dp)
            if (showTvRail) {
                TvRail(
                    current = if (onSearchPage) TvRailTarget.Search else current?.let { TvRailTarget.Page(it) },
                    avatar = userViewModel.face.takeIf { it.isNotBlank() },
                    userName = userViewModel.username,
                    onSelect = nav::navigateTopLevel,
                    onSearch = { nav.navigate(SearchRoute()) { launchSingleTop = true } },
                    onSettings = { nav.navigate(SettingsRoute()) },
                    selectedRequester = railRequester,
                    onLongSelect = onLongSelect,
                    onFocusChanged = { railFocused = it },
                    onRight = { shellUi.returnToContent?.invoke() ?: false },
                    autoHide = hideTvRail,
                    pageModal = pageHasLayers,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
            // 覆盖而不是导航：底下的详情页和内嵌播放器继续存活，player.snapshot / player.control 才有对象可操作
            if (harnessOpen) {
                HarnessOverlayHost(nav)
            }
            BvMessageHost(messages, bottomPadding = if (showBar) 64.dp else 0.dp)
            WriteGateHost(writeGate, nav)
        }
    }
}
