package com.github.mytv.bv.util

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import com.github.mytv.bv.BVApp
import de.schnettler.datastore.manager.PreferenceRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** 醒目留言怎么显示 */
enum class LiveSuperChatMode {
    /** 到期就收起 */
    WhileValid,

    /** 进房后收到的一直留着 */
    Always,
    Hidden,
}

/** 直播间的偏好。会同步读，进页面时读一次就好。 */
object LivePrefs {
    private val superChatModeKey = intPreferencesKey("live_super_chat_mode")
    private val entryHintsKey = booleanPreferencesKey("live_entry_hints")

    private val dsm get() = BVApp.dataStoreManager

    var superChatMode: LiveSuperChatMode
        get() = runBlocking {
            val index = dsm.getPreferenceFlow(PreferenceRequest(superChatModeKey, 0)).first()
            LiveSuperChatMode.entries.getOrElse(index) { LiveSuperChatMode.WhileValid }
        }
        set(value) = runBlocking { dsm.editPreference(superChatModeKey, value.ordinal) }

    /** 聊天下方显示谁进了直播间 */
    var entryHints: Boolean
        get() = runBlocking { dsm.getPreferenceFlow(PreferenceRequest(entryHintsKey, true)).first() }
        set(value) = runBlocking { dsm.editPreference(entryHintsKey, value) }
}
