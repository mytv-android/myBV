package com.github.mytv.bv.util

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.mytv.bv.BVApp
import de.schnettler.datastore.manager.PreferenceRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** 用流量缓存时怎么办 */
enum class OfflineMeteredPolicy { Ask, WifiOnly, Always }

enum class OfflineSort { Recent, Title, Size, Played }

/** 离线缓存的偏好。都是挂起函数或 Flow，不在主线程同步读。 */
object OfflinePrefs {
    const val MIN_PARALLEL = 1
    const val MAX_PARALLEL = 3
    private const val DEFAULT_PARALLEL = 2

    private val meteredKey = intPreferencesKey("offline_metered")
    private val parallelKey = intPreferencesKey("offline_parallel")
    private val volumeKey = stringPreferencesKey("offline_volume")
    private val extrasKey = booleanPreferencesKey("offline_extras")
    private val sortKey = intPreferencesKey("offline_sort")
    private val qualityKey = intPreferencesKey("offline_quality")
    private val audioKey = intPreferencesKey("offline_audio")
    private val codecKey = intPreferencesKey("offline_codec")

    private val dsm get() = BVApp.dataStoreManager

    val metered: Flow<OfflineMeteredPolicy> =
        dsm.getPreferenceFlow(PreferenceRequest(meteredKey, 0))
            .map { OfflineMeteredPolicy.entries.getOrElse(it) { OfflineMeteredPolicy.Ask } }
            .distinctUntilChanged()
    val parallel: Flow<Int> =
        dsm.getPreferenceFlow(PreferenceRequest(parallelKey, DEFAULT_PARALLEL))
            .map { it.coerceIn(MIN_PARALLEL, MAX_PARALLEL) }
            .distinctUntilChanged()
    /** 默认存储位置，空 = 本机 */
    val volume: Flow<String> = dsm.getPreferenceFlow(PreferenceRequest(volumeKey, "")).distinctUntilChanged()
    val withExtras: Flow<Boolean> = dsm.getPreferenceFlow(PreferenceRequest(extrasKey, true)).distinctUntilChanged()
    val sort: Flow<OfflineSort> =
        dsm.getPreferenceFlow(PreferenceRequest(sortKey, 0))
            .map { OfflineSort.entries.getOrElse(it) { OfflineSort.Recent } }
            .distinctUntilChanged()

    /** 上次选的清晰度 / 音质 / 编码，-1 = 还没选过，跟播放器的默认值 */
    suspend fun lastQuality(): Int = dsm.getPreferenceFlow(PreferenceRequest(qualityKey, -1)).first()
    suspend fun lastAudio(): Int = dsm.getPreferenceFlow(PreferenceRequest(audioKey, -1)).first()
    suspend fun lastCodec(): Int = dsm.getPreferenceFlow(PreferenceRequest(codecKey, -1)).first()

    suspend fun setMetered(value: OfflineMeteredPolicy) = dsm.editPreference(meteredKey, value.ordinal)
    suspend fun setParallel(value: Int) =
        dsm.editPreference(parallelKey, value.coerceIn(MIN_PARALLEL, MAX_PARALLEL))
    suspend fun setVolume(value: String) = dsm.editPreference(volumeKey, value)
    suspend fun setWithExtras(value: Boolean) = dsm.editPreference(extrasKey, value)
    suspend fun setSort(value: OfflineSort) = dsm.editPreference(sortKey, value.ordinal)

    suspend fun setLastPick(quality: Int, audio: Int, codec: Int) {
        dsm.editPreference(qualityKey, quality)
        dsm.editPreference(audioKey, audio)
        dsm.editPreference(codecKey, codec)
    }
}
