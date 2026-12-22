package com.github.mytv.bv.harness

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.dataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class HarnessKeyPersistence { Persisted, MemoryOnly }

/** 独立于 B 站凭证的严格密钥存储：任何失败都只留内存，绝不把 API Key 明文落盘。 */
@Single
class HarnessKeyStore {
    companion object {
        private const val PREFIX = "mhks1:"
        private const val KEY_ALIAS = "myharness_provider_keys_v1"
        private const val STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
    }

    private val memory = ConcurrentHashMap<String, String>()
    private val lock = Any()
    private val _changes = MutableStateFlow(0)
    val changes = _changes.asStateFlow()

    suspend fun save(endpointId: String, plain: String): HarnessKeyPersistence = withContext(Dispatchers.IO) {
        require(endpointId.isNotBlank())
        if (plain.isEmpty()) {
            remove(endpointId)
            return@withContext HarnessKeyPersistence.MemoryOnly
        }
        val sealed = runCatching {
            synchronized(lock) {
                encrypt(plain).also { check(decrypt(it) == plain) { "Key read-back failed" } }
            }
        }.getOrNull()
        memory[endpointId] = plain
        val result = if (sealed != null) {
            BVApp.context.dataStore.edit { it[storageKey(endpointId)] = sealed }
            HarnessKeyPersistence.Persisted
        } else {
            // 如果此前保存过但当前 Keystore 已失效，旧密文也不能继续冒充可用配置。
            BVApp.context.dataStore.edit { it.remove(storageKey(endpointId)) }
            HarnessKeyPersistence.MemoryOnly
        }
        _changes.value++
        result
    }

    suspend fun get(endpointId: String): String = withContext(Dispatchers.IO) {
        memory[endpointId]?.let { return@withContext it }
        val sealed = runCatching {
            BVApp.context.dataStore.data.first()[storageKey(endpointId)].orEmpty()
        }.getOrDefault("")
        if (sealed.isEmpty()) return@withContext ""
        runCatching { synchronized(lock) { decrypt(sealed) } }.getOrDefault("").also { opened ->
            if (opened.isNotEmpty()) memory[endpointId] = opened
        }
    }

    suspend fun has(endpointId: String): Boolean = get(endpointId).isNotEmpty()

    suspend fun remove(endpointId: String) = withContext(Dispatchers.IO) {
        memory.remove(endpointId)
        BVApp.context.dataStore.edit { it.remove(storageKey(endpointId)) }
        _changes.value++
    }

    fun clearMemory() {
        memory.clear()
        _changes.value++
    }

    private fun storageKey(endpointId: String) = stringPreferencesKey("myharness_key_$endpointId")

    private fun keyStore(): KeyStore = KeyStore.getInstance(STORE).apply { load(null) }

    private fun secretKey(create: Boolean): SecretKey {
        (keyStore().getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "Key not found" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey(create = true))
        val body = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        check(cipher.iv.size == IV_BYTES)
        return PREFIX + Base64.encodeToString(cipher.iv + body, Base64.NO_WRAP)
    }

    private fun decrypt(sealed: String): String {
        require(sealed.startsWith(PREFIX))
        val bytes = Base64.decode(sealed.removePrefix(PREFIX), Base64.NO_WRAP)
        require(bytes.size > IV_BYTES)
        return Cipher.getInstance(TRANSFORMATION).run {
            init(Cipher.DECRYPT_MODE, secretKey(create = false), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            String(doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        }
    }
}
