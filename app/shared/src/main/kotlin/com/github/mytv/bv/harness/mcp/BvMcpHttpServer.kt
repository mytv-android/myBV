package com.github.mytv.bv.harness.mcp

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest

/**
 * 基于 Ktor CIO 的局域网无状态 Streamable HTTP MCP 服务端。
 *
 * 安全策略：
 * - 来源 IP 限制：仅放行回环、RFC1918 私网、链路本地、IPv6 ULA 及 CGNAT（100.64.0.0/10）；
 * - 浏览器防跨站：若携带 Origin 头，仅允许本机/私网来源；
 * - Bearer Token 常量时间校验；
 * - 拒绝请求显式关闭 Keep-Alive；
 * - 请求体上限 256 KiB。
 */
class BvMcpHttpServer(
    private val port: Int,
    private val tokenProvider: () -> String,
    private val protocol: BvMcpProtocol,
) {
    companion object {
        const val MCP_PATH = "/mcp"
        private const val MAX_BODY_BYTES = 256 * 1024

        internal fun isAllowedRemoteIp(rawIp: String?): Boolean {
            if (rawIp.isNullOrBlank()) return false
            val normalized = rawIp.trim()
                .removePrefix("/")
                .removePrefix("[")
                .removeSuffix("]")
                .substringBefore('%')
                .removePrefix("::ffff:")
            val addr = runCatching { InetAddress.getByName(normalized) }.getOrNull() ?: return false
            if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress) {
                return true
            }
            return when (addr) {
                is Inet4Address -> {
                    val b = addr.address
                    val b0 = b[0].toInt() and 0xFF
                    val b1 = b[1].toInt() and 0xFF
                    // 100.64.0.0/10 (RFC 6598 CGNAT / overlay mesh)
                    b0 == 100 && (b1 and 0xC0) == 64
                }

                is Inet6Address -> {
                    val b0 = addr.address[0].toInt() and 0xFF
                    // fc00::/7 (IPv6 ULA)
                    (b0 and 0xFE) == 0xFC
                }

                else -> false
            }
        }

        internal fun isAllowedOrigin(origin: String?): Boolean {
            if (origin.isNullOrBlank()) return true
            val uri = runCatching { URI(origin.trim()) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host?.lowercase()?.removePrefix("[")?.removeSuffix("]") ?: return false
            if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".internal")) {
                return true
            }
            return isAllowedRemoteIp(host)
        }

        internal fun isValidBearer(authHeader: String?, expectedToken: String): Boolean {
            if (expectedToken.isBlank() || authHeader.isNullOrBlank()) return false
            val prefix = "Bearer "
            if (!authHeader.regionMatches(0, prefix, 0, prefix.length, ignoreCase = true)) {
                return false
            }
            val provided = authHeader.substring(prefix.length).trim()
            if (provided.isEmpty()) return false
            return MessageDigest.isEqual(
                provided.toByteArray(Charsets.UTF_8),
                expectedToken.toByteArray(Charsets.UTF_8),
            )
        }
    }

    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null

    fun start() {
        if (server != null) return
        val created = embeddedServer(CIO, host = "0.0.0.0", port = port) {
            routing {
                post(MCP_PATH) { handlePost(call) }
                get(MCP_PATH) { handleGet(call) }
            }
        }
        created.start(wait = false)
        server = created
    }

    suspend fun resolvedPort(): Int {
        val current = server ?: return port
        return runCatching { current.engine.resolvedConnectors().firstOrNull()?.port ?: port }
            .getOrDefault(port)
    }

    fun stop() {
        val current = server ?: return
        server = null
        runCatching { current.stop(gracePeriodMillis = 200, timeoutMillis = 1000) }
    }

    private suspend fun handleGet(call: ApplicationCall) {
        if (!checkSecurity(call)) return
        call.response.header(HttpHeaders.Allow, "POST")
        call.respondText(
            text = """{"error":"Use POST /mcp with JSON-RPC 2.0"}""",
            contentType = ContentType.Application.Json,
            status = HttpStatusCode.MethodNotAllowed,
        )
    }

    private suspend fun handlePost(call: ApplicationCall) {
        if (!checkSecurity(call)) return
        val contentLength = call.request.header(HttpHeaders.ContentLength)?.toLongOrNull()
        if (contentLength != null && contentLength > MAX_BODY_BYTES) {
            reject(call, HttpStatusCode.PayloadTooLarge, "Request body too large")
            return
        }
        val body = runCatching { call.receiveText() }.getOrElse {
            reject(call, HttpStatusCode.BadRequest, "Unable to read request body")
            return
        }
        if (body.toByteArray(Charsets.UTF_8).size > MAX_BODY_BYTES) {
            reject(call, HttpStatusCode.PayloadTooLarge, "Request body too large")
            return
        }
        val responseJson = protocol.handleMessage(body)
        if (responseJson == null) {
            call.respond(HttpStatusCode.Accepted)
        } else {
            call.respondText(
                text = responseJson,
                contentType = ContentType.Application.Json,
                status = HttpStatusCode.OK,
            )
        }
    }

    private suspend fun checkSecurity(call: ApplicationCall): Boolean {
        val remoteIp = call.request.local.remoteAddress
        if (!isAllowedRemoteIp(remoteIp)) {
            reject(call, HttpStatusCode.Forbidden, "Remote address not allowed")
            return false
        }
        val origin = call.request.header(HttpHeaders.Origin)
        if (!isAllowedOrigin(origin)) {
            reject(call, HttpStatusCode.Forbidden, "Origin not allowed")
            return false
        }
        if (!isValidBearer(call.request.header(HttpHeaders.Authorization), tokenProvider())) {
            call.response.header(HttpHeaders.WWWAuthenticate, """Bearer realm="myBV MCP"""")
            reject(call, HttpStatusCode.Unauthorized, "Invalid or missing bearer token")
            return false
        }
        return true
    }

    private suspend fun reject(call: ApplicationCall, status: HttpStatusCode, message: String) {
        call.response.header(HttpHeaders.Connection, "close")
        call.respondText(
            text = """{"error":"$message"}""",
            contentType = ContentType.Application.Json,
            status = status,
        )
    }
}
