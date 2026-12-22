package com.github.mytv.bv.util

import android.os.SystemClock
import com.github.mytv.bv.player.entity.SleepTimerAction
import com.github.mytv.bv.player.entity.SleepTimerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 睡眠定时：切视频、退出播放页都继续计时，到点时由正在播放的页面执行动作。只在主线程用。 */
object SleepTimer {
    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    /** 正在播放的页面；到点时没有就什么也不做 */
    private var player: ((SleepTimerAction) -> Unit)? = null
    private var job: Job? = null
    private var due = false

    /** 读出上次选的「等播完」和到时动作，进播放页时调用 */
    fun loadChoices() {
        if (_state.value.isRunning) return
        _state.value = SleepTimerState(
            waitForEnd = PlayerPanelPrefs.sleepWaitForEnd,
            action = PlayerPanelPrefs.sleepAction,
        )
    }

    /** [minutes] 为 0 时关闭。只改「等播完」和动作时不重新计时。 */
    fun set(minutes: Int, waitForEnd: Boolean, action: SleepTimerAction) {
        val before = _state.value
        AppScope.launch(Dispatchers.IO) {
            PlayerPanelPrefs.sleepWaitForEnd = waitForEnd
            PlayerPanelPrefs.sleepAction = action
        }
        if (minutes > 0 && minutes == before.minutes) {
            _state.value = before.copy(waitForEnd = waitForEnd, action = action)
            if (due && !waitForEnd) fire()
            return
        }
        job?.cancel()
        due = false
        val end = if (minutes > 0) SystemClock.elapsedRealtime() + minutes * 60_000L else 0L
        _state.value = SleepTimerState(minutes, end, waitForEnd, action)
        if (minutes <= 0) return
        job = AppScope.launch {
            // delay 在深度睡眠时会停表，分段等，醒来后按实际时刻判断
            while (true) {
                val left = end - SystemClock.elapsedRealtime()
                if (left <= 0L) break
                delay(left.coerceAtMost(30_000L))
            }
            due = true
            if (!_state.value.waitForEnd || player == null) fire()
        }
    }

    fun attach(onFire: (SleepTimerAction) -> Unit) {
        player = onFire
    }

    fun detach(onFire: (SleepTimerAction) -> Unit) {
        if (player === onFire) player = null
    }

    /** 视频播完时调用；返回 true 表示定时到点已经停下，不要再连播 */
    fun onVideoEnded(): Boolean {
        if (!due) return false
        fire()
        return true
    }

    private fun fire() {
        val action = _state.value.action
        _state.value = _state.value.copy(minutes = 0, endAtElapsedMs = 0L)
        due = false
        job = null
        player?.invoke(action)
    }
}
