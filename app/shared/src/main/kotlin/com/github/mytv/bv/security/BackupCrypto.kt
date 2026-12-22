package com.github.mytv.bv.security

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 备份打不开；[message] 可以直接给用户看 */
class BackupFormatException(override val message: String) : Exception(message)

/** 密码不对或者内容被改过，两种情况从密文上分不出来 */
class BackupPasswordException : Exception("密码不对，或者文件被改过")

/**
 * 加密备份的外层格式，不依赖 Android。
 *
 * ```
 * 4 字节  魔数 "BVBK"
 * 1 字节  格式版本，现在是 1
 * 4 字节  PBKDF2-HMAC-SHA256 迭代次数，大端
 * 16 字节 盐
 * 12 字节 nonce
 * 其余    AES-256-GCM 密文，末尾 16 字节是校验码
 * ```
 *
 * 前 37 字节作为附加数据一起校验，改动文件里任何一个字节都会解密失败。
 */
object BackupCrypto {
    const val VERSION = 1
    const val MIN_PASSWORD_LENGTH = 10
    const val ITERATIONS = 210_000

    private const val MAX_ITERATIONS = 5_000_000
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val KEY_BYTES = 32
    private const val TAG_BYTES = 16
    private const val HEADER_BYTES = 4 + 1 + 4 + SALT_BYTES + NONCE_BYTES
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private val MAGIC = "BVBK".toByteArray(Charsets.US_ASCII)

    fun isEncrypted(bytes: ByteArray): Boolean =
        bytes.size >= MAGIC.size && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    /** 每次都用新的盐和 nonce，同样的内容和密码得到的文件也不同 */
    fun encrypt(plain: ByteArray, password: String): ByteArray {
        require(password.length >= MIN_PASSWORD_LENGTH) { "password too short" }
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER_BYTES)
            .put(MAGIC)
            .put(VERSION.toByte())
            .putInt(ITERATIONS)
            .put(salt)
            .put(nonce)
            .array()
        val body = cipher(Cipher.ENCRYPT_MODE, password, salt, nonce, ITERATIONS, header)
            .doFinal(plain)
        return header + body
    }

    /** @throws BackupFormatException 不是备份文件，或来自更新的版本 */
    fun decrypt(bytes: ByteArray, password: String): ByteArray {
        if (!isEncrypted(bytes)) throw BackupFormatException("这不是 myBV 的加密备份")
        if (bytes.size < HEADER_BYTES + TAG_BYTES) throw BackupFormatException("备份文件不完整")
        val buffer = ByteBuffer.wrap(bytes)
        buffer.get(ByteArray(MAGIC.size))
        val version = buffer.get().toInt()
        if (version > VERSION) {
            throw BackupFormatException("这份备份来自更新的 myBV，请先更新应用")
        }
        if (version != VERSION) throw BackupFormatException("备份文件已损坏")
        val iterations = buffer.int
        // 次数写在文件里，不设上限的话一个坏文件就能让应用算上几个小时
        if (iterations !in ITERATIONS..MAX_ITERATIONS) throw BackupFormatException("备份文件已损坏")
        val salt = ByteArray(SALT_BYTES).also { buffer.get(it) }
        val nonce = ByteArray(NONCE_BYTES).also { buffer.get(it) }
        if (password.isEmpty()) throw BackupPasswordException()
        val header = bytes.copyOfRange(0, HEADER_BYTES)
        return try {
            cipher(Cipher.DECRYPT_MODE, password, salt, nonce, iterations, header)
                .doFinal(bytes, HEADER_BYTES, bytes.size - HEADER_BYTES)
        } catch (_: GeneralSecurityException) {
            throw BackupPasswordException()
        }
    }

    private fun cipher(
        mode: Int,
        password: String,
        salt: ByteArray,
        nonce: ByteArray,
        iterations: Int,
        header: ByteArray,
    ): Cipher {
        // 不同输入法打出的同一个字符可能有两种编码
        val normalized = Normalizer.normalize(password, Normalizer.Form.NFC)
        val key = Pbkdf2.derive(normalized, salt, iterations, KEY_BYTES)
        return Cipher.getInstance(TRANSFORMATION).apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            updateAAD(header)
        }
    }
}
