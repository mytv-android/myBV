package com.github.mytv.bv.ui.feature.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.DeviceLayout
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.theme.SystemBarIcons
import com.github.mytv.bv.ui.navigation.LivePlayerRoute
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.viewmodel.live.LivePlayerViewModel
import dev.aaa1115910.biliapi.http.BiliSessionApi
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

private const val VIDEO_RATIO = 16f / 9f

/** 平板右栏常驻的聊天 */
private val TabletChatWidth = 360.dp

/**
 * 直播间（LivePlayerRoute）。播放和聊天各是一份，五种设备只是摆法不同：
 * - 手机、折叠屏外屏：画面在上，聊天在下；横过来全屏；
 * - 平板：左边画面和房间资料，右边常驻聊天；
 * - 折叠屏展开、双面屏：左画面右聊天；桌面半开：上画面下聊天；
 * - 电视：整屏画面，见 [LiveTvRoom]。
 */
@Composable
fun LivePlayerScreen(nav: NavController, route: LivePlayerRoute) {
    val vm: LivePlayerViewModel = koinViewModel()
    val session: BiliSessionApi = koinInject()
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val isTv = LocalDeviceProfile.current.isTv

    // 电视换台时不新开页面，返回键仍然回到进来的地方
    var roomId by rememberSaveable { mutableIntStateOf(route.roomId) }
    val login = gate.isLoggedIn
    LaunchedEffect(roomId, login) { vm.load(roomId) }

    val ui = remember(vm, gate, session, messages, nav, context) {
        LiveRoomUi(vm, gate, session, messages, nav, context)
    }
    val playback = rememberLivePlayback(ui, isTv)
    LiveRoomTips(ui)

    val onRetry: () -> Unit = { vm.load(roomId) }
    val onExit: () -> Unit = {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) nav.popBackStack()
    }
    if (isTv) {
        LiveTvRoom(
            ui = ui,
            playback = playback,
            onSwitchRoom = {
                ui.onRoomChanged()
                roomId = it
            },
            onRetry = onRetry,
            onExit = onExit,
        )
        LiveSheetHost(ui, inPage = false)
    } else {
        LiveTouchRoom(ui, playback, onRetry, onExit)
    }
}

@Composable
private fun LiveTouchRoom(
    ui: LiveRoomUi,
    playback: LivePlayback,
    onRetry: () -> Unit,
    onExit: () -> Unit,
) {
    val split = rememberBvPaneLayout() as? BvPaneLayout.Split
    val tabletop = split != null && !split.vertical
    val tablet = LocalDeviceProfile.current.layout == DeviceLayout.Tablet
    val fullscreen = rememberLiveFullscreen(tabletop)
    // 中间隔着铰链时，全屏只占左边那块屏，右边的聊天留着
    val chatBeside = split != null && split.vertical && split.gap > 0.dp
    val latestRetry by rememberUpdatedState(onRetry)
    val latestExit by rememberUpdatedState(onExit)

    // 唯一的画面：在内嵌位置和全屏之间搬，不重建
    val stage = remember(ui, playback, fullscreen) {
        movableContentOf { modifier: Modifier, isFullscreen: Boolean ->
            LiveStage(
                ui = ui,
                playback = playback,
                fullscreen = fullscreen,
                isFullscreen = isFullscreen,
                onRetry = { latestRetry() },
                onExit = { latestExit() },
                modifier = modifier,
            )
        }
    }
    // 状态栏下面是黑色时用浅色图标
    val blackTop = !fullscreen.active && (tabletop || (split == null && !tablet))
    SystemBarIcons(lightStatusBar = if (blackTop) false else null)

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        when {
            fullscreen.active && !chatBeside -> stage(Modifier.fillMaxSize(), true)
            split != null && tabletop -> BvTwoPane(
                split,
                first = {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black)
                            .statusBarsPadding()
                    ) { stage(Modifier.fillMaxSize(), false) }
                },
                second = { LiveTabletopPane(ui) },
            )

            split != null -> BvTwoPane(
                split,
                Modifier.statusBarsPadding(),
                first = {
                    if (fullscreen.active) {
                        stage(Modifier.fillMaxSize(), true)
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            stage(Modifier.videoSlot(), false)
                            LiveInfoPane(
                                ui,
                                Modifier
                                    .weight(1f)
                                    .navigationBarsPadding(),
                            )
                        }
                    }
                },
                second = { LiveTabs(ui, intro = false, Modifier.fillMaxSize()) },
            )

            tablet -> Row(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    stage(Modifier.videoSlot(), false)
                    LiveInfoPane(
                        ui,
                        Modifier
                            .weight(1f)
                            .navigationBarsPadding(),
                    )
                }
                LiveTabs(
                    ui,
                    intro = false,
                    Modifier
                        .width(TabletChatWidth)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                )
            }

            else -> Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.Black)
                        .statusBarsPadding()
                )
                // 竖屏房连麦时推的是横画面，出了画面就按画面算
                val vertical = if (playback.aspectKnown) playback.aspect < 1f else ui.vm.roomInfo?.isPortrait == true
                stage(
                    // 竖屏直播按横的放太小，给半屏高
                    if (vertical) Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(.5f)
                    else Modifier
                        .fillMaxWidth()
                        .aspectRatio(playback.aspect.coerceIn(1f, VIDEO_RATIO)),
                    false,
                )
                LiveAnchorRow(ui)
                LiveTabs(
                    ui,
                    intro = true,
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
        }
    }
    LiveSheetHost(ui, inPage = !fullscreen.active || chatBeside)
}

private fun Modifier.videoSlot(): Modifier = fillMaxWidth().aspectRatio(VIDEO_RATIO)

/** 桌面半开的下半屏：够宽时左边房间资料、右边聊天，窄的时候只放聊天 */
@Composable
private fun LiveTabletopPane(ui: LiveRoomUi) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 600.dp) {
            Row(Modifier.fillMaxSize()) {
                LiveInfoPane(
                    ui,
                    Modifier
                        .weight(1f)
                        .navigationBarsPadding(),
                )
                LiveTabs(
                    ui,
                    intro = false,
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                LiveAnchorRow(ui)
                LiveTabs(
                    ui,
                    intro = true,
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
        }
    }
}
