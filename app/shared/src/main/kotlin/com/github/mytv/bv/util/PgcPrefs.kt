package com.github.mytv.bv.util

import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.player.entity.PgcClipSkipMode
import de.schnettler.datastore.manager.PreferenceRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

object PgcPrefs {
    private val clipSkipKey = stringPreferencesKey("pgc_clip_skip")

    /** 片头片尾怎么跳，会同步读偏好。没选过时沿用以前的开关 */
    var clipSkip: PgcClipSkipMode
        get() {
            val stored = runBlocking {
                BVApp.dataStoreManager.getPreferenceFlow(PreferenceRequest(clipSkipKey, "")).first()
            }
            return PgcClipSkipMode.entries.firstOrNull { it.name == stored }
                ?: if (Prefs.skipPgcIntroOutro) PgcClipSkipMode.Once else PgcClipSkipMode.Off
        }
        set(value) = runBlocking {
            BVApp.dataStoreManager.editPreference(clipSkipKey, value.name)
        }
}
