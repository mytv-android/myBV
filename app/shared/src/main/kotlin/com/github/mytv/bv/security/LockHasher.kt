package com.github.mytv.bv.security

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * 用户锁密码的保存格式：`h1:<类型>:<位数>:<迭代次数>:<盐>:<哈希>`。
 *
 * 类型和位数要留着：解锁界面靠它们决定显示数字键盘还是方向键、几个圆点。
 * 旧版本存的是明文，读到明文时照样能验证，应用启动后会换成哈希。
 */
object LockHasher {
    private const val VERSION = "h1"
    private const val KIND_DIGITS = "n"
    private const val KIND_ARROWS = "a"
    private const val SALT_BYTES = 16
    private const val PARTS = 6

    /** 锁只防拿到设备的人；次数再高，老电视盒子上每次解锁都要等好几秒 */
    private const val ITERATIONS = 30_000

    fun isHashed(stored: String): Boolean = parse(stored) != null

    fun hash(lock: String): String {
        if (lock.isEmpty()) return ""
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val kind = if (lock.all { it.isDigit() }) KIND_DIGITS else KIND_ARROWS
        val hash = Pbkdf2.derive(lock, salt, ITERATIONS)
        return listOf(VERSION, kind, lock.length, ITERATIONS, salt.toHex(), hash.toHex())
            .joinToString(":")
    }

    /** 计算较慢，不要在主线程调用 */
    fun verify(stored: String, input: String): Boolean {
        if (stored.isEmpty() || input.isEmpty()) return false
        val parsed = parse(stored) ?: return MessageDigest.isEqual(
            stored.toByteArray(),
            input.toByteArray(),
        )
        if (input.length != parsed.length) return false
        val actual = Pbkdf2.derive(input, parsed.salt, parsed.iterations, parsed.hash.size)
        return MessageDigest.isEqual(parsed.hash, actual)
    }

    /** 密码几位 */
    fun lengthOf(stored: String): Int = parse(stored)?.length ?: stored.length

    /** 数字密码还是方向键密码 */
    fun isNumeric(stored: String): Boolean =
        parse(stored)?.numeric ?: (stored.isNotEmpty() && stored.all { it.isDigit() })

    private class Parsed(
        val numeric: Boolean,
        val length: Int,
        val iterations: Int,
        val salt: ByteArray,
        val hash: ByteArray,
    )

    private fun parse(stored: String): Parsed? {
        val parts = stored.split(':')
        if (parts.size != PARTS || parts[0] != VERSION) return null
        return Parsed(
            numeric = parts[1] == KIND_DIGITS,
            length = parts[2].toIntOrNull()?.takeIf { it > 0 } ?: return null,
            iterations = parts[3].toIntOrNull()?.takeIf { it > 0 } ?: return null,
            salt = parts[4].hexToBytes()?.takeIf { it.isNotEmpty() } ?: return null,
            hash = parts[5].hexToBytes()?.takeIf { it.isNotEmpty() } ?: return null,
        )
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray? {
        if (length % 2 != 0) return null
        val bytes = ByteArray(length / 2)
        for (i in bytes.indices) {
            bytes[i] = substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: return null
        }
        return bytes
    }
}
