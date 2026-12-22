package dev.aaa1115910.biliapi

import dev.aaa1115910.biliapi.entity.login.CookieInput
import dev.aaa1115910.biliapi.repositories.LoginRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.security.KeyPairGenerator
import java.util.Base64
import javax.crypto.Cipher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoginParsingTest {
    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun `cookie header keeps known items only`() {
        val input = CookieInput.parse(
            "Cookie: SESSDATA=abc%2C1799999999%2Cdef*11; DedeUserID=42; bili_jct=beef; foo=bar"
        )
        assertTrue(input.missing.isEmpty())
        assertEquals(42L, input.uid)
        assertEquals(1_799_999_999_000L, input.expiresAt)
        assertEquals(
            "SESSDATA=abc%2C1799999999%2Cdef*11; DedeUserID=42; bili_jct=beef",
            input.header(),
        )
    }

    @Test
    fun `cookie reports what is missing`() {
        assertEquals(
            listOf(CookieInput.BILI_JCT),
            CookieInput.parse("SESSDATA=a\nDedeUserID=42").missing,
        )
        assertEquals(CookieInput.REQUIRED, CookieInput.parse("随便写的").missing)
        assertEquals(
            listOf(CookieInput.DEDE_USER_ID),
            CookieInput.parse("SESSDATA=a; DedeUserID=abc; bili_jct=b").missing,
        )
    }

    @Test
    fun `cookie accepts json and cookies txt`() {
        val exported = CookieInput.parse(
            """[{"name":"SESSDATA","value":"a"},{"name":"DedeUserID","value":"42"},{"name":"bili_jct","value":"b"}]"""
        )
        assertTrue(exported.missing.isEmpty())
        val netscape = CookieInput.parse(
            listOf("SESSDATA" to "a", "DedeUserID" to "42", "bili_jct" to "b")
                .joinToString("\n") { (name, value) ->
                    ".bilibili.com\tTRUE\t/\tFALSE\t1799999999\t$name\t$value"
                }
        )
        assertTrue(netscape.missing.isEmpty())
    }

    @Test
    fun `cookie value cannot smuggle another header`() {
        assertEquals(
            listOf(CookieInput.SESSDATA),
            CookieInput.parse("""{"SESSDATA":"a\r\nX-Evil: 1","DedeUserID":"42","bili_jct":"b"}""").missing,
        )
    }

    @Test
    fun `credentials need matching uid`() {
        fun data(tokenUid: Long) = json(
            """{"status":0,"token_info":{"mid":$tokenUid,"access_token":"t","refresh_token":"r","expires_in":100},
               "cookie_info":{"cookies":[{"name":"SESSDATA","value":"s","expires":1},
               {"name":"bili_jct","value":"c"},{"name":"DedeUserID","value":"42"}]}}"""
        )
        val credentials = LoginRepository.credentialsOf(data(42))
        assertEquals(42L, credentials.uid)
        assertEquals("t", credentials.accessToken)
        assertTrue(credentials.expiresAt > System.currentTimeMillis())
        assertTrue("SESSDATA=s" !in credentials.toString())
        assertFailsWith<IllegalStateException> { LoginRepository.credentialsOf(data(43)) }
    }

    @Test
    fun `captcha parameters come from the returned url`() {
        val sms = LoginRepository.challengeOf(
            json(
                """{"code":0,"data":{"captcha_key":"","recaptcha_url":
                   "https://a.b/?recaptcha_token=t&gee_gt=g&gee_challenge=c&hash=x"}}"""
            )
        )
        assertEquals("t", sms?.token)
        assertEquals("g", sms?.gt)
        assertEquals("c", sms?.challenge)
        assertNull(
            LoginRepository.challengeOf(
                json("""{"code":0,"data":{"captcha_key":"k","recaptcha_url":""}}""")
            )
        )
    }

    @Test
    fun `password is encrypted with the given public key`() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val pem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.public.encoded) +
            "\n-----END PUBLIC KEY-----\n"
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, pair.private)
        val plain = cipher.doFinal(Base64.getDecoder().decode(LoginRepository.encrypt(pem, "salt+password")))
        assertEquals("salt+password", String(plain))
    }
}
