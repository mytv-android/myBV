package com.github.mytv.bv.util

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.dataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** @param webDav 存到了 WebDAV；false 表示存成了文件 */
data class LastBackup(val at: Long, val webDav: Boolean)

/** 上次备份的时间和去处。键名在 [com.github.mytv.bv.backup.BackupKeys] 里登记过，不会进备份 */
object BackupPrefs {
    private const val PLACE_WEB_DAV = "webdav"
    private const val PLACE_FILE = "file"
    private val atKey = longPreferencesKey("backup_last_at")
    private val placeKey = stringPreferencesKey("backup_last_place")

    /** 从没备份过时为 null */
    val last: Flow<LastBackup?>
        get() = BVApp.context.dataStore.data.map { prefs ->
            prefs[atKey]?.takeIf { it > 0L }?.let { LastBackup(it, prefs[placeKey] == PLACE_WEB_DAV) }
        }.distinctUntilChanged()

    suspend fun record(webDav: Boolean) {
        BVApp.context.dataStore.edit {
            it[atKey] = System.currentTimeMillis()
            it[placeKey] = if (webDav) PLACE_WEB_DAV else PLACE_FILE
        }
    }
}
