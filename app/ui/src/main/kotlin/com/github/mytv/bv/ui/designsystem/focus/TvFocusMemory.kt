package com.github.mytv.bv.ui.designsystem.focus

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged

/**
 * 电视页面的焦点：第一次进来落在 [top] 上；从别的页面回来时，回到离开前的那一项。
 * 系统的 focusRestorer 只在焦点移出时记位置，直接打开新页面不算移出，回来就丢了，所以自己记。
 */
@Stable
internal class TvFocusMemory(private val saved: MutableState<String?>) {
    private val requesters = mutableMapOf<String, FocusRequester>()

    // 只在进页面时看一次；之后每动一次焦点都会写，不能让界面跟着重组
    private var returning by mutableStateOf(Snapshot.withoutReadObservation { saved.value } != null)
    val first = FocusRequester()

    /** 加在每一项上，[key] 在这一页里不能重复 */
    fun item(key: Any): Modifier {
        val name = key.toString()
        return Modifier
            .focusRequester(requesters.getOrPut(name) { FocusRequester() })
            .onFocusChanged { if (it.hasFocus) saved.value = name }
    }

    /** 加在内容以外的按钮上：离开时焦点在这里，回来就不用找内容里的哪一项 */
    val header: Modifier = Modifier.onFocusChanged { if (it.hasFocus) saved.value = null }

    fun top(): Modifier = Modifier.focusRequester(first)

    /** 焦点回到最后停过的那一项；没有或已经不在屏幕上了返回 false */
    fun focusSaved(): Boolean {
        val key = Snapshot.withoutReadObservation { saved.value } ?: return false
        return requesters[key]?.focus() ?: false
    }

    /** 刚从别的页面回来时，把焦点放回离开前的那一项；没有或已经找不到了返回 false，由页面决定落在哪 */
    suspend fun restoreOnce(): Boolean {
        if (!returning) return false
        try {
            // 列表里的项要量过一次才有
            repeat(3) {
                withFrameNanos { }
                if (focusSaved()) return true
            }
            return false
        } finally {
            returning = false
        }
    }

    /**
     * 有默认落点 [fallback] 的一组按钮用，代替 focusRestorer(fallback)：
     * 那个会把直接给组里某一项的焦点也改到默认落点上，返回时就回不到原来的按钮。
     */
    fun restorer(fallback: FocusRequester): Modifier =
        Modifier.focusRestorer(if (returning) FocusRequester.Default else fallback)

    suspend fun start() {
        if (restoreOnce()) return
        withFrameNanos { }
        first.focus()
    }

    suspend fun focusTop() {
        withFrameNanos { }
        first.focus()
    }

    private fun FocusRequester.focus(): Boolean =
        runCatching { requestFocus(FocusDirection.Enter) }.getOrDefault(false)
}

@Composable
internal fun rememberTvFocusMemory(): TvFocusMemory {
    val saved = rememberSaveable { mutableStateOf<String?>(null) }
    return remember { TvFocusMemory(saved) }
}

/** 整页共用的焦点记忆；手机和平板的页面不提供，用到它的卡片就什么也不做 */
internal val LocalTvFocusMemory = staticCompositionLocalOf<TvFocusMemory?> { null }

/** 卡片和按钮用：记住焦点在 [key] 上，见 [TvFocusMemory.item] */
@Composable
internal fun tvFocusItem(key: String): Modifier {
    val memory = LocalTvFocusMemory.current ?: return Modifier
    return remember(memory, key) { memory.item(key) }
}
