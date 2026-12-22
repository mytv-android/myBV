package com.github.mytv.bv.player.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.github.mytv.bv.player.entity.SleepTimerState
import com.github.mytv.bv.util.formatHourMinSec
import kotlinx.coroutines.delay

/** 睡眠定时的可选分钟数 */
internal val SleepTimerMinutes = listOf(15, 30, 45, 60)

/** 「还剩 29:12」；到点后等视频播完时改成「播完就停」。没开时返回 null。 */
@Composable
internal fun rememberSleepTimerText(timer: SleepTimerState?): String? {
    if (timer == null || !timer.isRunning) return null
    var now by remember(timer.endAtElapsedMs) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(timer.endAtElapsedMs) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    val left = timer.endAtElapsedMs - now
    return if (left > 0) {
        stringResource(R.string.player_ui_sleep_left, left.formatHourMinSec())
    } else {
        stringResource(R.string.player_ui_sleep_after_end)
    }
}
