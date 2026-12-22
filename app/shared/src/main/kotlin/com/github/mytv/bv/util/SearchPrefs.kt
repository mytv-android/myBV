package com.github.mytv.bv.util

import androidx.datastore.preferences.core.booleanPreferencesKey
import com.github.mytv.bv.BVApp
import de.schnettler.datastore.manager.PreferenceRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

object SearchPrefs {
    private val recordHistoryRequest = PreferenceRequest(booleanPreferencesKey("search_record_history"), true)

    /** 搜过的词要不要记下来。无痕模式开着时一律不记，见 [Incognito] */
    val recordHistoryFlow: Flow<Boolean> =
        BVApp.dataStoreManager.getPreferenceFlow(recordHistoryRequest).distinctUntilChanged()

    suspend fun recordHistory(): Boolean = recordHistoryFlow.first()

    suspend fun setRecordHistory(value: Boolean) {
        BVApp.dataStoreManager.editPreference(recordHistoryRequest.key, value)
    }
}
