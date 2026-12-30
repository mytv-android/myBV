package com.github.mytv.bv.harness.mcp

import com.github.mytv.bv.harness.HarnessAccess
import com.github.mytv.bv.harness.HarnessToolDefinition
import com.github.mytv.bv.harness.HarnessToolResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BvMcpServerTest {

    private val json = Json { ignoreUnknownKeys = true }

    private class FakeToolProvider : BvMcpToolProvider {
        override fun listTools(permission: BvMcpPermission): List<HarnessToolDefinition> {
            val all = listOf(
                HarnessToolDefinition("player.snapshot", "read snapshot", JsonObject(emptyMap()), HarnessAccess.Public),
                HarnessToolDefinition("player.control", "control player", JsonObject(emptyMap()), HarnessAccess.Navigate),
                HarnessToolDefinition("storage.clear_cache", "clear cache", JsonObject(emptyMap()), HarnessAccess.Write),
            )
            return when (permission) {
                BvMcpPermission.READ_ONLY -> all.filter { it.access == HarnessAccess.Public }
                BvMcpPermission.CONTROL -> all.filter { it.access != HarnessAccess.Write }
                BvMcpPermission.ADMIN -> all
            }
        }

        override suspend fun callTool(
            name: String,
            arguments: JsonObject,
            permission: BvMcpPermission,
        ): HarnessToolResult {
            val allowed = listTools(permission).any { it.name == name }
            if (!allowed) return HarnessToolResult("denied:$name", isError = true)
            return HarnessToolResult("""{"tool":"$name","echo":$arguments}""")
        }
    }

    @Test
    fun `remote IP allowlist permits private loopback and CGNAT and rejects public`() {
        assertTrue(BvMcpHttpServer.isAllowedRemoteIp("127.0.0.1"))
        assertTrue(BvMcpHttpServer.isAllowedRemoteIp("::1"))
        assertTrue(BvMcpHttpServer.isAllowedRemoteIp("192.168.1.20"))
        assertTrue(BvMcpHttpServer.isAllowedRemoteIp("10.0.0.5"))
        assertTrue(BvMcpHttpServer.isAllowedRemoteIp("172.16.0.1"))
        assertTrue(BvMcpHttpServer.isAllowedRemoteIp("100.64.0.1"))
        assertTrue(BvMcpHttpServer.isAllowedRemoteIp("100.127.255.254"))
        assertTrue(BvMcpHttpServer.isAllowedRemoteIp("fd12:3456:789a::1"))

        assertFalse(BvMcpHttpServer.isAllowedRemoteIp("8.8.8.8"))
        assertFalse(BvMcpHttpServer.isAllowedRemoteIp("100.63.255.255"))
        assertFalse(BvMcpHttpServer.isAllowedRemoteIp("100.128.0.1"))
        assertFalse(BvMcpHttpServer.isAllowedRemoteIp("1.1.1.1"))
        assertFalse(BvMcpHttpServer.isAllowedRemoteIp(""))
    }

    @Test
    fun `origin check blocks public websites and allows local or absent`() {
        assertTrue(BvMcpHttpServer.isAllowedOrigin(null))
        assertTrue(BvMcpHttpServer.isAllowedOrigin(""))
        assertTrue(BvMcpHttpServer.isAllowedOrigin("http://127.0.0.1:3000"))
        assertTrue(BvMcpHttpServer.isAllowedOrigin("http://localhost:5173"))
        assertTrue(BvMcpHttpServer.isAllowedOrigin("http://192.168.1.10:8080"))
        assertTrue(BvMcpHttpServer.isAllowedOrigin("http://100.64.1.2:8080"))

        assertFalse(BvMcpHttpServer.isAllowedOrigin("https://evil.example.com"))
        assertFalse(BvMcpHttpServer.isAllowedOrigin("http://8.8.8.8"))
        assertFalse(BvMcpHttpServer.isAllowedOrigin("javascript:alert(1)"))
    }

    @Test
    fun `bearer token validation is constant time and exact`() {
        assertTrue(BvMcpHttpServer.isValidBearer("Bearer secret123", "secret123"))
        assertTrue(BvMcpHttpServer.isValidBearer("bearer secret123", "secret123"))
        assertFalse(BvMcpHttpServer.isValidBearer("Bearer wrong", "secret123"))
        assertFalse(BvMcpHttpServer.isValidBearer("Basic secret123", "secret123"))
        assertFalse(BvMcpHttpServer.isValidBearer(null, "secret123"))
        assertFalse(BvMcpHttpServer.isValidBearer("Bearer ", ""))
    }

    @Test
    fun `protocol handles initialize discover list call and permission hot switch`() = runBlocking {
        var permission = BvMcpPermission.READ_ONLY
        val protocol = BvMcpProtocol(
            permissionProvider = { permission },
            toolProvider = { FakeToolProvider() },
            serverVersion = "1.2.0-test",
        )

        val initResp = json.parseToJsonElement(
            assertNotNull(protocol.handleMessage("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}"""))
        ).jsonObject
        assertEquals("myBV", initResp["result"]!!.jsonObject["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content)

        // Notification returns null
        assertNull(protocol.handleMessage("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))

        // READ_ONLY has 1 tool
        val listRo = json.parseToJsonElement(
            assertNotNull(protocol.handleMessage("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}"""))
        ).jsonObject["result"]!!.jsonObject["tools"]!!.jsonArray
        assertEquals(1, listRo.size)

        // Hot-switch to ADMIN -> 3 tools
        permission = BvMcpPermission.ADMIN
        val listAdmin = json.parseToJsonElement(
            assertNotNull(protocol.handleMessage("""{"jsonrpc":"2.0","id":3,"method":"tools/list"}"""))
        ).jsonObject["result"]!!.jsonObject["tools"]!!.jsonArray
        assertEquals(3, listAdmin.size)

        // Call tool
        val callResp = json.parseToJsonElement(
            assertNotNull(
                protocol.handleMessage(
                    """{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"player.snapshot","arguments":{"a":1}}}"""
                )
            )
        ).jsonObject["result"]!!.jsonObject
        assertEquals("false", callResp["isError"]!!.jsonPrimitive.content)
        assertTrue(callResp["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content.contains("player.snapshot"))
    }

    @Test
    fun `real ktor cio http server enforces auth origin and serves concurrent requests`() = runBlocking {
        val token = "test-token-0123456789abcdef"
        val protocol = BvMcpProtocol(
            permissionProvider = { BvMcpPermission.CONTROL },
            toolProvider = { FakeToolProvider() },
            serverVersion = "1.2.0-test",
        )
        val server = BvMcpHttpServer(port = 0, tokenProvider = { token }, protocol = protocol)
        server.start()
        try {
            val port = server.resolvedPort()
            val url = "http://127.0.0.1:$port/mcp"

            // 1. Missing token -> 401
            val unauth = post(url, """{"jsonrpc":"2.0","id":1,"method":"ping"}""")
            assertEquals(401, unauth.first)

            // 2. Public Origin -> 403 (raw socket so JDK HttpURLConnection does not strip Origin)
            val badOriginStatus = rawPostStatus(
                port = port,
                body = """{"jsonrpc":"2.0","id":1,"method":"ping"}""",
                headers = mapOf("Authorization" to "Bearer $token", "Origin" to "https://evil.example.com"),
            )
            assertEquals(403, badOriginStatus)

            // 3. Valid initialize -> 200
            val init = post(
                url,
                """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""",
                headers = mapOf("Authorization" to "Bearer $token"),
            )
            assertEquals(200, init.first)
            assertTrue(init.second.contains(""""name":"myBV""""))

            // 4. Notification -> 202
            val notif = post(
                url,
                """{"jsonrpc":"2.0","method":"notifications/initialized"}""",
                headers = mapOf("Authorization" to "Bearer $token"),
            )
            assertEquals(202, notif.first)

            // 5. Concurrent burst -> all 200
            val results = (1..8).map { i ->
                async {
                    post(
                        url,
                        """{"jsonrpc":"2.0","id":$i,"method":"tools/list"}""",
                        headers = mapOf("Authorization" to "Bearer $token"),
                    )
                }
            }.awaitAll()
            assertTrue(results.all { it.first == 200 && it.second.contains("player.control") })
        } finally {
            server.stop()
        }
    }

    private fun post(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): Pair<Int, String> {
        val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        conn.disconnect()
        return code to text
    }

    private fun rawPostStatus(
        port: Int,
        body: String,
        headers: Map<String, String>,
    ): Int {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        java.net.Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 5000
            val req = buildString {
                append("POST /mcp HTTP/1.1\r\n")
                append("Host: 127.0.0.1:$port\r\n")
                append("Content-Type: application/json\r\n")
                append("Content-Length: ${bodyBytes.size}\r\n")
                append("Connection: close\r\n")
                headers.forEach { (k, v) -> append("$k: $v\r\n") }
                append("\r\n")
            }
            socket.getOutputStream().apply {
                write(req.toByteArray(Charsets.UTF_8))
                write(bodyBytes)
                flush()
            }
            val statusLine = socket.getInputStream().bufferedReader().readLine().orEmpty()
            return statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: -1
        }
    }
}
