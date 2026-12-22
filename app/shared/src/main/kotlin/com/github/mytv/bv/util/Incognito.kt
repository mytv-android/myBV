package com.github.mytv.bv.util

import com.github.mytv.bv.BVApp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

enum class IncognitoMode {
    Off,

    /** 只这一次：只存在进程里，退出应用后恢复 */
    Session,

    /** 一直开着：写进偏好，直到手动关掉 */
    Always,
}

/**
 * 无痕模式的唯一入口：看过什么、搜过什么都不记录，也不上报进度。
 * 「只这一次」不落盘，所以不能只看 [Prefs.incognitoMode]。
 */
object Incognito {
    private val session = MutableStateFlow(false)

    /** 会同步读一次偏好；Compose 里用 [flow] */
    val enabled: Boolean get() = session.value || Prefs.incognitoMode

    val flow: Flow<IncognitoMode> = combine(
        session,
        BVApp.dataStoreManager.getPreferenceFlow(PrefKeys.prefIncognitoModeRequest),
    ) { once, always ->
        when {
            always -> IncognitoMode.Always
            once -> IncognitoMode.Session
            else -> IncognitoMode.Off
        }
    }.distinctUntilChanged()

    suspend fun set(mode: IncognitoMode) {
        session.value = mode == IncognitoMode.Session
        BVApp.dataStoreManager.editPreference(PrefKeys.prefIncognitoModeKey, mode == IncognitoMode.Always)
    }
}
