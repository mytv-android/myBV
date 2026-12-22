package com.github.mytv.bv.security

import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * PBKDF2-HMAC-SHA256。
 *
 * 系统自带的实现要 Android 8 才有，而且各家对非 ASCII 密码的编码不一致；
 * 只有纯 ASCII 密码才走系统实现（快一些），其余用这里的，结果完全相同。
 */
object Pbkdf2 {
    private const val HASH_BYTES = 32

    fun derive(password: String, salt: ByteArray, iterations: Int, bytes: Int = HASH_BYTES): ByteArray {
        require(password.isNotEmpty() && salt.isNotEmpty() && iterations > 0 && bytes > 0)
        if (password.all { it.code in 1..127 }) {
            platform(password, salt, iterations, bytes)?.let { return it }
        }
        return portable(password, salt, iterations, bytes)
    }

    internal fun platform(
        password: String,
        salt: ByteArray,
        iterations: Int,
        bytes: Int,
    ): ByteArray? = runCatching {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, bytes * 8))
            .encoded
            .takeIf { it.size == bytes }
    }.getOrNull()

    internal fun portable(
        password: String,
        salt: ByteArray,
        iterations: Int,
        bytes: Int,
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val result = ByteArray(bytes)
        var offset = 0
        var block = 1
        while (offset < bytes) {
            mac.update(salt)
            mac.update(
                byteArrayOf(
                    (block ushr 24).toByte(),
                    (block ushr 16).toByte(),
                    (block ushr 8).toByte(),
                    block.toByte(),
                )
            )
            var step = mac.doFinal()
            val sum = step.copyOf()
            repeat(iterations - 1) {
                step = mac.doFinal(step)
                for (i in sum.indices) sum[i] = (sum[i].toInt() xor step[i].toInt()).toByte()
            }
            val count = minOf(HASH_BYTES, bytes - offset)
            sum.copyInto(result, offset, 0, count)
            offset += count
            block++
        }
        return result
    }
}
