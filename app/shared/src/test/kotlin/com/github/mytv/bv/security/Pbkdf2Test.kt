package com.github.mytv.bv.security

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class Pbkdf2Test {
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    /** 常用的 PBKDF2-HMAC-SHA256 测试向量（RFC 6070 的输入换成 SHA-256） */
    @Test
    fun `matches published vectors`() {
        val salt = "salt".toByteArray()
        assertEquals(
            "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
            Pbkdf2.portable("password", salt, 1, 32).hex(),
        )
        assertEquals(
            "c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a",
            Pbkdf2.portable("password", salt, 4096, 32).hex(),
        )
        assertEquals(
            "348c89dbcbd32b2f32d814b8116e84cf2b17347ebc1800181c4e2a1fb8dd53e1c635518c7dac47e9",
            Pbkdf2.portable(
                "passwordPASSWORDpassword",
                "saltSALTsaltSALTsaltSALTsaltSALTsalt".toByteArray(),
                4096,
                40,
            ).hex(),
        )
    }

    @Test
    fun `platform implementation gives the same bytes`() {
        val salt = ByteArray(16) { it.toByte() }
        val portable = Pbkdf2.portable("correct horse", salt, 1000, 32)
        Pbkdf2.platform("correct horse", salt, 1000, 32)?.let { assertContentEquals(portable, it) }
        assertContentEquals(portable, Pbkdf2.derive("correct horse", salt, 1000))
    }
}
