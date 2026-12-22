package com.github.mytv.bv.security

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupCryptoTest {
    private val plain = """{"format":"bv-backup","name":"客厅电视"}""".toByteArray()
    private val password = "correct horse"

    @Test
    fun `round trip`() {
        val sealed = BackupCrypto.encrypt(plain, password)
        assertTrue(BackupCrypto.isEncrypted(sealed))
        assertContentEquals(plain, BackupCrypto.decrypt(sealed, password))
    }

    @Test
    fun `non ascii password round trip`() {
        val sealed = BackupCrypto.encrypt(plain, "客厅电视的备份密码要够长")
        assertContentEquals(plain, BackupCrypto.decrypt(sealed, "客厅电视的备份密码要够长"))
    }

    @Test
    fun `wrong password is rejected`() {
        val sealed = BackupCrypto.encrypt(plain, password)
        assertFailsWith<BackupPasswordException> { BackupCrypto.decrypt(sealed, "correct horsf") }
        assertFailsWith<BackupPasswordException> { BackupCrypto.decrypt(sealed, "") }
    }

    /** 盐、nonce、密文、校验码各改一个字节，都不能通过 */
    @Test
    fun `one changed byte is rejected`() {
        val sealed = BackupCrypto.encrypt(plain, password)
        listOf(9, 24, 25, 36, 37, sealed.size - 17, sealed.size - 1).forEach { index ->
            val broken = sealed.copyOf()
            broken[index] = (broken[index].toInt() xor 1).toByte()
            assertFailsWith<BackupPasswordException>("byte $index") {
                BackupCrypto.decrypt(broken, password)
            }
        }
    }

    @Test
    fun `changed header is rejected`() {
        val sealed = BackupCrypto.encrypt(plain, password)
        // 魔数、版本号、迭代次数最高字节
        listOf(0, 4, 5).forEach { index ->
            val broken = sealed.copyOf()
            broken[index] = (broken[index].toInt() xor 1).toByte()
            assertFailsWith<BackupFormatException>("byte $index") {
                BackupCrypto.decrypt(broken, password)
            }
        }
    }

    @Test
    fun `truncated file is rejected`() {
        val sealed = BackupCrypto.encrypt(plain, password)
        assertFailsWith<BackupFormatException> { BackupCrypto.decrypt(sealed.copyOf(40), password) }
        assertFailsWith<BackupPasswordException> {
            BackupCrypto.decrypt(sealed.copyOf(sealed.size - 1), password)
        }
    }

    @Test
    fun `same content gives different files`() {
        val first = BackupCrypto.encrypt(plain, password)
        val second = BackupCrypto.encrypt(plain, password)
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun `short password is refused`() {
        assertFailsWith<IllegalArgumentException> { BackupCrypto.encrypt(plain, "123456789") }
    }
}
