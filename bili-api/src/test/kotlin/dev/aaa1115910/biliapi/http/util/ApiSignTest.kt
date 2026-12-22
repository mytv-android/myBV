package dev.aaa1115910.biliapi.http.util

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class ApiSignTest {
    private val imgKey = "7cd084941338484aae1ad9425b84077c"
    private val subKey = "4932caff0ff746eab6f01bf08b70ac45"

    @Test
    fun `mixin key matches the published wbi key vector`() {
        assertEquals("ea1db124af3c7062474693fa704f4ff8", mixinKey(imgKey, subKey))
    }

    @Test
    fun `wbi sign filters forbidden chars before encoding and sorts params`() {
        val (wts, wRid) = signWbiParams(
            params = mapOf(
                "foo" to "114",
                "bar" to "514",
                "zab" to "1919810",
                "keyword" to "NBA(2024) 中文*!~",
                "pagination_str" to """{"offset":"CAEiAggC"}""",
            ),
            imgKey = imgKey,
            subKey = subKey,
            wtsSeconds = 1702204169L,
        )
        assertEquals("1702204169", wts)
        // 由独立实现按 B 站 WBI 规则计算得到的 golden 向量
        assertEquals("81698749baf256c85363be2a2bcc1773", wRid)
    }

    @Test
    fun `wbi keys are refreshed only after ttl`() {
        val now = 10_000_000L
        assertTrue(shouldRefreshWbiKeys(hasKeys = false, lastRefreshMs = now, nowMs = now))
        assertFalse(shouldRefreshWbiKeys(hasKeys = true, lastRefreshMs = now - 1_000L, nowMs = now))
        assertTrue(shouldRefreshWbiKeys(hasKeys = true, lastRefreshMs = now - WBI_KEY_TTL_MS, nowMs = now))
        assertTrue(shouldRefreshWbiKeys(hasKeys = true, lastRefreshMs = now - 3 * WBI_KEY_TTL_MS, nowMs = now))
        assertTrue(shouldRefreshWbiKeys(hasKeys = true, lastRefreshMs = 0L, nowMs = now))
    }
}
