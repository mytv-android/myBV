package com.github.mytv.bv.harness

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.dataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import com.github.mytv.bv.util.AppScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Single

@Single
class HarnessConfigStore(private val keys: HarnessKeyStore) {
    companion object {
        private val CONFIG = stringPreferencesKey("myharness_config")
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val stored = BVApp.context.dataStore.data.map { prefs ->
        prefs[CONFIG]?.let { raw -> runCatching { json.decodeFromString<HarnessConfig>(raw) }.getOrNull() }
            ?: HarnessConfig()
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    val config: Flow<HarnessConfig> = stored
    val configState: StateFlow<HarnessConfig> = config.stateIn(
        AppScope, SharingStarted.Eagerly, HarnessConfig(),
    )

    /** 只有字段完整、已启用且能取到所需密钥的端点才算已配置。 */
    val activeEndpoint: Flow<HarnessEndpoint?> = combine(stored, keys.changes) { config, _ -> config }
        .map { config -> readyEndpoint(config) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    val hasReadyEndpoint: Flow<Boolean> = activeEndpoint.map { it != null }.distinctUntilChanged()
    val hasReadyState: StateFlow<Boolean> = hasReadyEndpoint.stateIn(
        AppScope, SharingStarted.Eagerly, false,
    )
    val activeState: StateFlow<HarnessEndpoint?> = activeEndpoint.stateIn(
        AppScope, SharingStarted.Eagerly, null,
    )

    suspend fun snapshot(): HarnessConfig = stored.first()

    suspend fun readyEndpoint(config: HarnessConfig? = null): HarnessEndpoint? = withContext(Dispatchers.IO) {
        val target = config ?: snapshot()
        val candidates = buildList {
            target.endpoints.firstOrNull { it.id == target.activeEndpointId }?.let(::add)
            addAll(target.endpoints.filter { it.id != target.activeEndpointId })
        }
        candidates.firstOrNull { endpoint ->
            endpoint.enabled && endpoint.hasRequiredFields() &&
                (!endpoint.provider.keyRequired || keys.has(endpoint.id))
        }
    }

    suspend fun saveEndpoint(endpoint: HarnessEndpoint, apiKey: String = ""): HarnessKeyPersistence {
        val normalized = endpoint.copy(
            name = endpoint.name.trim(),
            baseUrl = endpoint.baseUrl.trim().trimEnd('/'),
            model = endpoint.model.trim(),
            apiVersion = endpoint.apiVersion.trim(),
        )
        require(normalized.id.isNotBlank() && normalized.hasRequiredFields()) { "端点字段不完整" }
        validateEndpointUrl(normalized)
        val persistence = when {
            apiKey.isNotEmpty() -> keys.save(normalized.id, apiKey)
            normalized.provider.keyRequired && !keys.has(normalized.id) ->
                throw HarnessException("请输入 API Key", "missing_key")
            else -> HarnessKeyPersistence.Persisted
        }
        val current = snapshot()
        val replaced = current.endpoints.any { it.id == normalized.id }
        val next = current.copy(
            endpoints = if (replaced) {
                current.endpoints.map { if (it.id == normalized.id) normalized else it }
            } else current.endpoints + normalized,
            activeEndpointId = normalized.id,
        )
        write(next)
        return persistence
    }

    suspend fun removeEndpoint(id: String) {
        val current = snapshot()
        write(
            current.copy(
                endpoints = current.endpoints.filterNot { it.id == id },
                activeEndpointId = current.activeEndpointId.takeIf { it != id }.orEmpty(),
            )
        )
        keys.remove(id)
    }

    suspend fun setActive(id: String) {
        val current = snapshot()
        if (current.endpoints.any { it.id == id }) write(current.copy(activeEndpointId = id))
    }

    suspend fun setAgent(agent: HarnessAgent) = write(snapshot().copy(selectedAgent = agent))

    private suspend fun write(config: HarnessConfig) = withContext(Dispatchers.IO) {
        BVApp.context.dataStore.edit { it[CONFIG] = json.encodeToString(HarnessConfig.serializer(), config) }
    }

    private fun validateEndpointUrl(endpoint: HarnessEndpoint) {
        val uri = runCatching { java.net.URI(endpoint.normalizedBaseUrl()) }.getOrNull()
            ?: throw HarnessException("Base URL 格式不正确", "invalid_url")
        val host = uri.host?.lowercase().orEmpty()
        require(uri.scheme in setOf("https", "http") && host.isNotBlank()) { "Base URL 需要有效的 http/https 主机" }
        if (uri.scheme == "http") {
            val private = host == "localhost" || host == "::1" || host.startsWith("127.") ||
                host.startsWith("10.") || host.startsWith("192.168.") ||
                Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(host) ||
                host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".lan")
            require(private) { "远程端点必须使用 HTTPS；HTTP 只允许本机或明确的局域网地址" }
        }
    }
}
