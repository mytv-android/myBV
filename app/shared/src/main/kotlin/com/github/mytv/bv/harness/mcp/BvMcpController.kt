package com.github.mytv.bv.harness.mcp

import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.dataStore
import com.github.mytv.bv.harness.HarnessKeyPersistence
import com.github.mytv.bv.harness.HarnessKeyStore
import com.github.mytv.bv.util.AppScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Single
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

/**
 * 管理 myBV 局域网 MCP 服务的配置、令牌、生命周期与状态暴露。
 */
@Single
class BvMcpController(
    private val keyStore: HarnessKeyStore,
) {
    companion object {
        private const val TAG = "BvMcpController"
        private const val TOKEN_KEY_ID = "mcp_server_token"
        private val CONFIG_KEY = stringPreferencesKey("myharness_mcp_config")
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }

    private val lifecycleMutex = Mutex()
    private val _status = MutableStateFlow(BvMcpStatus())
    val status: StateFlow<BvMcpStatus> = _status.asStateFlow()

    @Volatile
    private var config: BvMcpConfig = BvMcpConfig()

    @Volatile
    private var token: String = ""

    @Volatile
    private var tokenPersisted: Boolean = true

    @Volatile
    private var toolProvider: BvMcpToolProvider? = null

    private var server: BvMcpHttpServer? = null

    init {
        AppScope.launch {
            restore()
        }
    }

    fun attachToolProvider(provider: BvMcpToolProvider) {
        toolProvider = provider
    }

    fun detachToolProvider(provider: BvMcpToolProvider) {
        if (toolProvider === provider) {
            toolProvider = null
        }
    }

    suspend fun setEnabled(enabled: Boolean) = lifecycleMutex.withLock {
        val next = config.copy(enabled = enabled)
        saveConfig(next)
        config = next
        if (enabled) {
            ensureTokenLocked()
            startServerLocked()
        } else {
            stopServerLocked()
            publishStatus(lastError = "")
        }
    }

    suspend fun setPermission(permission: BvMcpPermission) = lifecycleMutex.withLock {
        if (config.permission == permission) return@withLock
        val next = config.copy(permission = permission)
        saveConfig(next)
        config = next
        publishStatus(lastError = _status.value.lastError)
    }

    suspend fun resetToken() = lifecycleMutex.withLock {
        val generated = generateHexToken()
        token = generated
        tokenPersisted = keyStore.save(TOKEN_KEY_ID, generated) == HarnessKeyPersistence.Persisted
        publishStatus(lastError = _status.value.lastError)
    }

    fun refreshEndpoints() {
        publishStatus(lastError = _status.value.lastError)
    }

    private suspend fun restore() = lifecycleMutex.withLock {
        val loaded = loadConfig()
        config = loaded
        ensureTokenLocked()
        if (loaded.enabled) {
            startServerLocked()
        } else {
            publishStatus(lastError = "")
        }
    }

    private suspend fun ensureTokenLocked() {
        if (token.isNotBlank()) return
        val existing = keyStore.get(TOKEN_KEY_ID)
        if (existing.isNotBlank()) {
            token = existing
            tokenPersisted = true
            return
        }
        val generated = generateHexToken()
        token = generated
        tokenPersisted = keyStore.save(TOKEN_KEY_ID, generated) == HarnessKeyPersistence.Persisted
    }

    private suspend fun startServerLocked() {
        if (server != null) {
            publishStatus(lastError = "")
            return
        }
        val port = config.port.takeIf { it in 1024..65535 } ?: BvMcpConfig.DEFAULT_PORT
        val protocol = BvMcpProtocol(
            permissionProvider = { config.permission },
            toolProvider = { toolProvider },
        )
        val instance = BvMcpHttpServer(
            port = port,
            tokenProvider = { token },
            protocol = protocol,
        )
        val error = withContext(Dispatchers.IO) {
            runCatching {
                instance.start()
                ""
            }.getOrElse { err ->
                Log.w(TAG, "Failed to start MCP server on port $port", err)
                err.message ?: err.javaClass.simpleName
            }
        }
        if (error.isEmpty()) {
            server = instance
            publishStatus(lastError = "")
        } else {
            runCatching { instance.stop() }
            publishStatus(lastError = "端口 $port 启动失败：$error")
        }
    }

    private suspend fun stopServerLocked() {
        val current = server ?: return
        server = null
        withContext(Dispatchers.IO) { current.stop() }
    }

    private fun publishStatus(lastError: String) {
        val running = server != null
        val port = config.port
        _status.value = BvMcpStatus(
            enabled = config.enabled,
            running = running,
            port = port,
            endpoints = if (running) discoverEndpoints(port) else emptyList(),
            permission = config.permission,
            token = token,
            tokenPersisted = tokenPersisted,
            lastError = lastError,
        )
    }

    private suspend fun loadConfig(): BvMcpConfig = withContext(Dispatchers.IO) {
        val raw = runCatching { BVApp.context.dataStore.data.first()[CONFIG_KEY] }.getOrNull()
        raw?.let { runCatching { json.decodeFromString<BvMcpConfig>(it) }.getOrNull() } ?: BvMcpConfig()
    }

    private suspend fun saveConfig(value: BvMcpConfig) = withContext(Dispatchers.IO) {
        BVApp.context.dataStore.edit { prefs ->
            prefs[CONFIG_KEY] = json.encodeToString(BvMcpConfig.serializer(), value)
        }
    }

    private fun generateHexToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun discoverEndpoints(port: Int): List<String> {
        val urls = linkedSetOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (BvMcpHttpServer.isAllowedRemoteIp(ip)) {
                            urls += "http://$ip:$port${BvMcpHttpServer.MCP_PATH}"
                        }
                    }
                }
            }
        }
        urls += "http://127.0.0.1:$port${BvMcpHttpServer.MCP_PATH}"
        return urls.toList()
    }
}
