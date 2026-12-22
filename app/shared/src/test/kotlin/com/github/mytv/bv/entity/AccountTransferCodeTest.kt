package com.github.mytv.bv.entity

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountTransferCodeTest {
    private val auth = AuthData(
        uid = 42L,
        uidCkMd5 = "md5",
        sid = "",
        biliJct = "csrf",
        sessData = "a%2C1799999999%2Cb*11",
        tokenExpiredData = 1_799_999_999_000L,
        accessToken = "token",
        refreshToken = "refresh",
    )

    @Test
    fun `round trip`() {
        val code = AccountTransferCode.encode("小号\"看番\"", auth, 1_700_000_000_000L)
        assertTrue(code.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        val token = AccountTransferCode.decode(code)
        assertEquals("小号\"看番\"", token.username)
        assertEquals(auth, token.auth)
        assertEquals(1_700_000_000_000L, token.expiresAt)
    }

    @Test
    fun `expiry has some tolerance`() {
        val token = BvScheme.QrToken("a", auth, expiresAt = 1_000_000L)
        assertFalse(token.isExpired(now = 1_000_000L + 60_000L))
        assertTrue(token.isExpired(now = 1_000_000L + 200_000L))
        assertFalse(BvScheme.QrToken("a", auth).isExpired())
    }

    @Test
    fun `broken code is rejected`() {
        val code = AccountTransferCode.encode("a", auth, 0L)
        assertFails { AccountTransferCode.decode(code.dropLast(6)) }
        assertFails { AccountTransferCode.decode("hello") }
        assertFails { AccountTransferCode.decode("") }
    }
}
