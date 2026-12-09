package com.github.mytv.bv.player.impl.exo.prefetch

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OkHttpRangeFetcherTest {

    private val payload = ByteArray(1_000) { (it % 251).toByte() }

    private val client = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private var server: LoopbackHttpServer? = null

    @AfterTest
    fun tearDown() {
        server?.close()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    private fun serve(handler: (LoopbackHttpServer.Request) -> LoopbackHttpServer.Response): String {
        val created = LoopbackHttpServer(handler)
        server = created
        return created.baseUrl
    }

    /** 标准的 `bytes=a-b` 请求 → 206 响应。 */
    private fun rangeResponse(request: LoopbackHttpServer.Request): LoopbackHttpServer.Response {
        val header = request.header("Range") ?: return LoopbackHttpServer.Response(400)
        val spec = header.removePrefix("bytes=")
        val dash = spec.indexOf('-')
        val start = spec.substring(0, dash).toLong()
        val end = minOf(spec.substring(dash + 1).toLong(), payload.size - 1L)
        val body = payload.copyOfRange(start.toInt(), end.toInt() + 1)
        return LoopbackHttpServer.Response(
            code = 206,
            headers = mapOf("Content-Range" to "bytes $start-$end/${payload.size}"),
            body = body,
        )
    }

    @Test
    fun `returns bytes for an exact 206 response`() {
        val url = serve(::rangeResponse)
        val fetcher = OkHttpRangeFetcher(client, emptyMap())

        val fetched = assertNotNull(
            fetcher.fetch(url, 100L, 199L, allowShort = false) { false },
        )

        assertEquals(100L, fetched.startByte)
        assertEquals(payload.size.toLong(), fetched.totalLength)
        assertContentEquals(payload.copyOfRange(100, 200), fetched.data)
        fetcher.cancelInFlight()
    }

    @Test
    fun `sends its own range and identity encoding`() {
        var seen: LoopbackHttpServer.Request? = null
        val url = serve { request ->
            seen = request
            rangeResponse(request)
        }
        // 调用方带来的 Range 必须被忽略，避免和 MediaRangeInterceptor 的默认值打架。
        val fetcher = OkHttpRangeFetcher(
            client,
            mapOf("Range" to "bytes=0-0", "Accept-Encoding" to "gzip", "X-Client" to "tv"),
        )

        assertNotNull(fetcher.fetch(url, 10L, 19L, allowShort = false) { false })

        val request = assertNotNull(seen)
        assertEquals("bytes=10-19", request.header("Range"))
        assertEquals("identity", request.header("Accept-Encoding"))
        assertEquals("tv", request.header("X-Client"))
        fetcher.cancelInFlight()
    }

    @Test
    fun `rejects a plain 200 response`() {
        // CDN 忽略 Range、整段返回：绝不能当成区间数据。
        val url = serve {
            LoopbackHttpServer.Response(code = 200, body = payload)
        }
        val fetcher = OkHttpRangeFetcher(client, emptyMap())

        assertNull(fetcher.fetch(url, 0L, 99L, allowShort = false) { false })
    }

    @Test
    fun `rejects non success status codes`() {
        val url = serve { LoopbackHttpServer.Response(code = 567) }
        val fetcher = OkHttpRangeFetcher(client, emptyMap())

        assertNull(fetcher.fetch(url, 0L, 99L, allowShort = false) { false })
    }

    @Test
    fun `rejects a mismatched content range start`() {
        val url = serve {
            LoopbackHttpServer.Response(
                code = 206,
                headers = mapOf("Content-Range" to "bytes 500-599/${payload.size}"),
                body = ByteArray(100),
            )
        }
        val fetcher = OkHttpRangeFetcher(client, emptyMap())

        assertNull(fetcher.fetch(url, 0L, 99L, allowShort = false) { false })
    }

    @Test
    fun `rejects a missing content range`() {
        val url = serve {
            LoopbackHttpServer.Response(code = 206, body = ByteArray(100))
        }
        val fetcher = OkHttpRangeFetcher(client, emptyMap())

        assertNull(fetcher.fetch(url, 0L, 99L, allowShort = false) { false })
    }

    @Test
    fun `rejects a short range when exact bytes are required`() {
        val url = serve {
            LoopbackHttpServer.Response(
                code = 206,
                headers = mapOf("Content-Range" to "bytes 0-99/${payload.size}"),
                body = payload.copyOfRange(0, 100),
            )
        }
        val fetcher = OkHttpRangeFetcher(client, emptyMap())

        assertNull(fetcher.fetch(url, 0L, 199L, allowShort = false) { false })
    }

    @Test
    fun `accepts a short range when the file is shorter than the probe`() {
        val url = serve {
            LoopbackHttpServer.Response(
                code = 206,
                headers = mapOf("Content-Range" to "bytes 0-999/${payload.size}"),
                body = payload,
            )
        }
        val fetcher = OkHttpRangeFetcher(client, emptyMap())

        val fetched = assertNotNull(fetcher.fetch(url, 0L, 65_535L, allowShort = true) { false })
        assertContentEquals(payload, fetched.data)
        assertEquals(payload.size.toLong(), fetched.totalLength)
    }

    @Test
    fun `rejects a truncated body`() {
        val url = serve {
            LoopbackHttpServer.Response(
                code = 206,
                headers = mapOf("Content-Range" to "bytes 0-99/${payload.size}"),
                body = payload.copyOfRange(0, 100),
                truncateTo = 40,
            )
        }
        val fetcher = OkHttpRangeFetcher(client, emptyMap())

        assertNull(fetcher.fetch(url, 0L, 99L, allowShort = false) { false })
    }

    @Test
    fun `skips a malformed url without throwing`() {
        val url = serve(::rangeResponse)
        val fetcher = OkHttpRangeFetcher(client, emptyMap())

        // 畸形 URL 在构造 Request 时就抛 IllegalArgumentException，必须就地吞掉。
        assertNull(fetcher.fetch("not a url", 0L, 99L, allowShort = false) { false })
        assertNull(fetcher.fetch("http://[::1]", 0L, 99L, allowShort = false) { false })
        assertNull(fetcher.fetch("ht tp://127.0.0.1:1/x", 0L, 99L, allowShort = false) { false })

        assertTrue(assertNotNull(server).requests.isEmpty(), "非法 URL 不应发出任何请求")

        // 同一个实例之后照常工作。
        val fetched = assertNotNull(fetcher.fetch(url, 0L, 99L, allowShort = false) { false })
        assertEquals(100, fetched.data.size)
    }

    @Test
    fun `gives up when the caller has already cancelled`() {
        val url = serve(::rangeResponse)
        val fetcher = OkHttpRangeFetcher(client, emptyMap())

        assertNull(fetcher.fetch(url, 0L, 99L, allowShort = false) { true })
        assertTrue(assertNotNull(server).requests.isEmpty(), "已取消时不应发出请求")
    }

    @Test
    fun `cancel in flight aborts a pending request and keeps the fetcher usable`() {
        val url = serve { request ->
            // 探测请求立刻响应，数据请求故意拖住，模拟在途传输。
            if (request.header("Range") == "bytes=0-99") {
                rangeResponse(request)
            } else {
                rangeResponse(request).let {
                    LoopbackHttpServer.Response(
                        code = it.code,
                        headers = it.headers,
                        body = it.body,
                        delayMs = 1_000L,
                    )
                }
            }
        }
        val fetcher = OkHttpRangeFetcher(client, emptyMap())

        var result: FetchedRange? = FetchedRange(0L, ByteArray(1), 0L)
        val worker = Thread {
            result = fetcher.fetch(url, 500L, 599L, allowShort = false) { false }
        }.apply { isDaemon = true; start() }

        val loopback = assertNotNull(server)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (loopback.requests.isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        assertFalse(loopback.requests.isEmpty(), "请求没有到达回环服务器")

        fetcher.cancelInFlight()
        worker.join(5_000)
        assertFalse(worker.isAlive, "取消后请求应当立刻返回")
        assertNull(result)

        // 取消只影响在途请求，之后仍能正常预取。
        val again = assertNotNull(fetcher.fetch(url, 0L, 99L, allowShort = false) { false })
        assertEquals(100, again.data.size)
    }
}
