package com.github.mytv.bv.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 一级导航长按刷新：页面组合时登记自己的刷新动作，导航栏长按对应入口时触发。
 * 导航栏在 AppShell，页面在 NavHost 里，两边通过这个对象联系。
 */
@Stable
class TopLevelRefresher {
    private val handlers = mutableMapOf<TopLevel, MutableList<() -> Unit>>()

    fun register(top: TopLevel, handler: () -> Unit) {
        handlers.getOrPut(top) { mutableListOf() }.add(handler)
    }

    fun unregister(top: TopLevel, handler: () -> Unit) {
        val list = handlers[top] ?: return
        list.remove(handler)
        if (list.isEmpty()) handlers.remove(top)
    }

    fun refresh(top: TopLevel) {
        handlers[top]?.toList()?.forEach { it() }
    }
}

val LocalTopLevelRefresher = staticCompositionLocalOf<TopLevelRefresher?> { null }

/** 当前页面在 [top] 被长按刷新时执行 [action]。 */
@Composable
fun OnTopLevelRefresh(top: TopLevel, action: () -> Unit) {
    val refresher = LocalTopLevelRefresher.current ?: return
    val latest by rememberUpdatedState(action)
    DisposableEffect(refresher, top) {
        val handler = { latest() }
        refresher.register(top, handler)
        onDispose { refresher.unregister(top, handler) }
    }
}
