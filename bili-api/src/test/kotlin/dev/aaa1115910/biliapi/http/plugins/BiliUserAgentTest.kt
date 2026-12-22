package dev.aaa1115910.biliapi.http.plugins

import io.ktor.http.HttpMethod
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class BiliUserAgentTest {
    @Test
    fun `passport only uses app identity for post requests`() {
        assertFalse(isAppRequestForUserAgent("passport.bilibili.com", HttpMethod.Get, false, false))
        assertTrue(isAppRequestForUserAgent("passport.bilibili.com", HttpMethod.Post, false, false))
        assertTrue(isAppRequestForUserAgent("api.bilibili.com", HttpMethod.Get, false, true))
        assertTrue(isAppRequestForUserAgent("api.bilibili.com", HttpMethod.Get, true, false))
        assertTrue(isAppRequestForUserAgent("app.bilibili.com", HttpMethod.Get, false, false))
        assertFalse(isAppRequestForUserAgent("api.bilibili.com", HttpMethod.Get, false, false))
    }
}
