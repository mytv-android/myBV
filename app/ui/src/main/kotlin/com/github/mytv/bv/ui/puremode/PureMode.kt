package com.github.mytv.bv.ui.puremode

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.puremode.PureModePolicy
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.tv.TvLauncherPublisher
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.FollowingSeasonRoute
import com.github.mytv.bv.ui.navigation.PgcIndexRoute
import com.github.mytv.bv.ui.navigation.PgcReviewRoute
import com.github.mytv.bv.ui.navigation.PgcRoute
import com.github.mytv.bv.ui.navigation.PgcTimelineRoute
import com.github.mytv.bv.ui.navigation.SeasonRoute
import com.github.mytv.bv.ui.navigation.ShortsRoute
import com.github.mytv.bv.ui.navigation.TagRoute
import com.github.mytv.bv.ui.widget.WidgetRefresher
import com.github.mytv.bv.util.requestFocus
import kotlin.reflect.KClass
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 纯净模式在界面层的只读状态：开关 + 当前账号的关注名单。由 BvRoot 统一提供，
 * 页面通过 [LocalPureMode].current 读取；判定规则见 [PureModePolicy]。
 */
@Immutable
data class PureModeState(
    val enabled: Boolean = false,
    val followed: Set<Long> = emptySet(),
) {
    /** [ownerMid] 的视频能不能看；作者未知（null / 0）不放行。 */
    fun allows(ownerMid: Long?): Boolean = PureModePolicy.allowsVideo(enabled, followed, ownerMid)
}

val LocalPureMode = staticCompositionLocalOf { PureModeState() }

/**
 * 开关切换后（[PureModeRepository.enable] / [disable] 已经写完开关）调用：桌面小组件和电视桌面
 * 频道上已经画出去的内容不会自己消失，这里不等回到桌面 / 下次启动，立刻按新状态重刷一遍。
 * 自己起协程：关闭验证页切换完就 popBackStack，挂在页面上的协程会跟着被取消。
 */
fun refreshLaunchersAfterPureModeChanged(context: Context) {
    val app = context.applicationContext
    CoroutineScope(Dispatchers.IO).launch {
        runCatching { BVApp.koinApplication.koin.get<TvLauncherPublisher>() }.getOrNull()
            ?.syncAfterPureModeChanged()
        WidgetRefresher.refreshNow(app)
    }
}

/**
 * 纯净模式下整页不开放的路由：刷刷、影视（番剧 / 影视 / 索引 / 时间表 / 追番）和标签页。
 * 这些页面以陌生内容为主，逐条过滤没有意义，直接不创建页面（刷刷会建播放器池，影视会发请求）。
 */
private val blockedRoutes: Set<KClass<*>> = setOf(
    ShortsRoute::class,
    PgcRoute::class,
    PgcIndexRoute::class,
    PgcTimelineRoute::class,
    SeasonRoute::class,
    FollowingSeasonRoute::class,
    TagRoute::class,
    PgcReviewRoute::class,
)

/**
 * 路由守卫：纯净模式下 [route] 属于不开放的路由时显示拦截页，否则照常渲染 [content]。
 * 导航栏里的入口已经隐藏，这里主要拦深链、历史返回栈和残留的跳转。
 */
@Composable
fun PureModeRouteGate(nav: NavHostController, route: KClass<*>, content: @Composable () -> Unit) {
    if (LocalPureMode.current.enabled && route in blockedRoutes) {
        Box(Modifier.fillMaxSize()) {
            PureModeBlockedPage(onBack = { nav.popBackStack() })
        }
    } else {
        content()
    }
}

/** 纯净模式的拦截页：说明为什么看不到内容；[onBack] 非空时给出「返回」按钮。 */
@Composable
fun PureModeBlockedPage(
    modifier: Modifier = Modifier,
    message: String = stringResource(R.string.pure_mode_blocked_message),
    onBack: (() -> Unit)? = null,
) {
    val tv = LocalDeviceProfile.current.isTv
    val backRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(tv, onBack != null) {
        if (tv && onBack != null) {
            withFrameNanos { }
            backRequester.requestFocus(scope)
        }
    }
    Box(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_lock_24),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp),
            )
            Text(
                stringResource(R.string.pure_mode_blocked_title),
                style = BvType.PanelTitle,
                textAlign = TextAlign.Center,
            )
            Text(
                message,
                style = BvType.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (onBack != null) {
                BvButton(
                    text = stringResource(R.string.ds_back),
                    onClick = onBack,
                    modifier = Modifier.focusRequester(backRequester),
                    style = BvButtonStyle.Tonal,
                )
            }
        }
    }
}
