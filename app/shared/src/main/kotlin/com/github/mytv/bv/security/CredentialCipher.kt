package com.github.mytv.bv.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.migration.LegacyMigrationContract
import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 登录凭证落盘前的加密，密钥放在 Android Keystore 里，应用自己也拿不到。
 *
 * 不少电视盒子的 Keystore 不可靠（重启后密钥丢失、加得进去解不出来），所以：
 * - 先写一份试验密文，隔一次进程启动还能解开，才开始加密真正的凭证；
 * - 每次加密完马上回读核对，有任何问题就按原样保存；
 * - 没有前缀的旧数据当明文读；解不开时返回空串，由上层提示重新登录，不崩溃。
 */
object CredentialCipher {
    private const val PREFIX = "bvks1:"
    private const val KEY_ALIAS = "bv_credentials_v1"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val CACHE_LIMIT = 64
    private const val PROBE_FILE = "credential_probe"
    private const val PROBE_TEXT = "bv-credential-probe"

    private val logger = KotlinLogging.logger { }

    /** 解密要走一次系统服务，电视上可能要几十毫秒，而登录状态每次请求都会读 */
    private val opened = ConcurrentHashMap<String, String>()

    /** 老系统的 Keystore 不能并发用 */
    private val lock = Any()

    /** 本机的 Keystore 经得住重启，可以放心加密 */
    val trusted: Boolean by lazy { probe() }

    fun isSealed(value: String): Boolean = value.startsWith(PREFIX)

    /** 加密后保存用的文本；Keystore 不可信或加密失败时原样返回 */
    fun seal(value: String): String {
        if (value.isEmpty() || isSealed(value) || !trusted) return value
        return runCatching {
            val sealed = encrypt(value)
            check(decrypt(sealed) == value) { "read back mismatch" }
            remember(sealed, value)
            sealed
        }.getOrElse {
            logger.warn { "Seal credential failed: ${it.javaClass.simpleName}" }
            value
        }
    }

    /** 读取保存的文本；解不开时返回空串 */
    fun open(value: String): String {
        if (!isSealed(value)) return value
        opened[value]?.let { return it }
        repeat(2) { attempt ->
            runCatching { decrypt(value) }
                .onSuccess {
                    remember(value, it)
                    return it
                }
                .onFailure {
                    logger.warn { "Open credential failed ($attempt): ${it.javaClass.simpleName}" }
                }
        }
        return ""
    }

    private fun remember(sealed: String, plain: String) {
        if (opened.size >= CACHE_LIMIT) opened.clear()
        opened[sealed] = plain
    }

    private fun probe(): Boolean {
        val context = BVApp.context
        // 旧包名的数据要由新包名的应用直接读走，加密后对方解不开
        if (context.packageName == LegacyMigrationContract.LEGACY_APP_ID) return false
        val file = File(context.noBackupFilesDir, PROBE_FILE)
        val saved = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
        if (saved != null) {
            if (runCatching { decrypt(saved) == PROBE_TEXT }.getOrDefault(false)) return true
            logger.warn { "Keystore key is gone, credentials stay unencrypted for now" }
            runCatching { synchronized(lock) { keyStore().deleteEntry(KEY_ALIAS) } }
        }
        runCatching {
            val sealed = encrypt(PROBE_TEXT)
            check(decrypt(sealed) == PROBE_TEXT)
            file.writeText(sealed)
        }.onFailure {
            logger.warn { "Keystore is not usable: ${it.javaClass.simpleName}" }
            runCatching { file.delete() }
        }
        return false
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun secretKey(create: Boolean): SecretKey {
        (keyStore().getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "key not found" }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(value: String): String = synchronized(lock) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey(create = true))
        val body = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        check(iv.size == IV_BYTES) { "unexpected iv size" }
        PREFIX + Base64.encodeToString(iv + body, Base64.NO_WRAP)
    }

    private fun decrypt(sealed: String): String = synchronized(lock) {
        val bytes = Base64.decode(sealed.removePrefix(PREFIX), Base64.NO_WRAP)
        require(bytes.size > IV_BYTES) { "too short" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            secretKey(create = false),
            GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES),
        )
        String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
    }
}
