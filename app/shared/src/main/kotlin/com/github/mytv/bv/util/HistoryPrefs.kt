package com.github.mytv.bv.util

import androidx.datastore.preferences.core.booleanPreferencesKey
import com.github.mytv.bv.BVApp
import de.schnettler.datastore.manager.PreferenceRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

object HistoryPrefs {
    private val syncProgressRequest = PreferenceRequest(booleanPreferencesKey("history_sync_progress"), true)

    /** 这台设备看到哪里要不要上报。只管这台设备，不影响账号的观看记录开关 */
    val syncProgressFlow: Flow<Boolean> =
        BVApp.dataStoreManager.getPreferenceFlow(syncProgressRequest).distinctUntilChanged()

    suspend fun syncProgress(): Boolean = syncProgressFlow.first()

    suspend fun setSyncProgress(value: Boolean) {
        BVApp.dataStoreManager.editPreference(syncProgressRequest.key, value)
    }
}
