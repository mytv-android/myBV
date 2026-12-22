package dev.aaa1115910.biliapi.http

import io.ktor.client.request.HttpRequestBuilder
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class HttpCookieTest {
    @Test
    fun `blank cookie values are not attached`() {
        val request = HttpRequestBuilder()
        request.attachCookies(
            sessData = "",
            biliJct = " ",
            buvid3 = "",
            dedeUserId = 0L,
            gaiaVtoken = null,
        )
        assertNull(request.headers["Cookie"])
    }

    @Test
    fun `only non blank cookie values are attached`() {
        val request = HttpRequestBuilder()
        request.attachCookies(
            sessData = "sess",
            biliJct = "jct",
            buvid3 = "buvid",
            dedeUserId = 123L,
            gaiaVtoken = "token",
        )
        assertEquals(
            "SESSDATA=sess; bili_jct=jct; buvid3=buvid; DedeUserID=123; x-bili-gaia-vtoken=token",
            request.headers["Cookie"],
        )
    }
}
