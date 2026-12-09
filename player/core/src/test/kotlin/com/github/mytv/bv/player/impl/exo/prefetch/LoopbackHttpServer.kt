package com.github.mytv.bv.player.impl.exo.prefetch

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 测试专用的最小 HTTP/1.1 回环服务器。
 *
 * 预取器的网络层需要真实验证「206 / Content-Range / 截断 / 取消」这些只能靠真实 socket
 * 才能覆盖的行为，但目标模块的单元测试不能起设备。这里用 [ServerSocket] 手写一个只支持
 * 单请求（`Connection: close`）的服务器，纯 JVM、无第三方依赖。
 */
internal class LoopbackHttpServer(
    private val handler: (Request) -> Response,
) : AutoCloseable {

    class Request(val path: String, val headers: Map<String, String>) {
        fun header(name: String): String? = headers[name.lowercase()]
    }

    /**
     * @param advertisedLength 写进 `Content-Length` 的长度，可与 [body] 长度不同以模拟截断
     * @param truncateTo 实际只写这么多字节就断开；-1 表示写完
     * @param delayMs 响应前等待的毫秒数，用于取消测试
     */
    class Response(
        val code: Int,
        val headers: Map<String, String> = emptyMap(),
        val body: ByteArray = ByteArray(0),
        val advertisedLength: Int = body.size,
        val truncateTo: Int = -1,
        val delayMs: Long = 0L,
    )

    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))

    val baseUrl: String get() = "http://127.0.0.1:${server.localPort}"

    val requests = CopyOnWriteArrayList<Request>()

    @Volatile
    private var running = true

    private val thread = Thread({ acceptLoop() }, "loopback-http").apply {
        isDaemon = true
        start()
    }

    private fun acceptLoop() {
        while (running) {
            val socket = try {
                server.accept()
            } catch (ignored: IOException) {
                return
            }
            try {
                socket.use { handle(it) }
            } catch (ignored: IOException) {
                // 客户端提前断开（取消测试），忽略。
            } catch (ignored: InterruptedException) {
                return
            }
        }
    }

    private fun handle(socket: Socket) {
        val head = readHead(socket.getInputStream()) ?: return
        val lines = head.split("\r\n")
        val requestLine = lines.firstOrNull()?.split(' ') ?: return
        val path = requestLine.getOrNull(1) ?: "/"
        val headers = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        val request = Request(path, headers)
        requests += request

        val response = try {
            handler(request)
        } catch (ignored: Throwable) {
            Response(500)
        }
        if (response.delayMs > 0L) Thread.sleep(response.delayMs)

        val output = socket.getOutputStream()
        val headBuilder = StringBuilder()
        headBuilder.append("HTTP/1.1 ${response.code} Loopback\r\n")
        headBuilder.append("Connection: close\r\n")
        for ((name, value) in response.headers) {
            headBuilder.append(name).append(": ").append(value).append("\r\n")
        }
        headBuilder.append("Content-Length: ").append(response.advertisedLength).append("\r\n\r\n")
        output.write(headBuilder.toString().toByteArray(Charsets.US_ASCII))
        val bodyLimit = if (response.truncateTo >= 0) {
            minOf(response.truncateTo, response.body.size)
        } else {
            response.body.size
        }
        if (bodyLimit > 0) output.write(response.body, 0, bodyLimit)
        output.flush()
    }

    private fun readHead(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (buffer.size() < 64 * 1024) {
            val byte = input.read()
            if (byte < 0) return null
            buffer.write(byte)
            val size = buffer.size()
            if (size >= 4) {
                val bytes = buffer.toByteArray()
                if (bytes[size - 4] == '\r'.code.toByte() &&
                    bytes[size - 3] == '\n'.code.toByte() &&
                    bytes[size - 2] == '\r'.code.toByte() &&
                    bytes[size - 1] == '\n'.code.toByte()
                ) {
                    return String(bytes, 0, size - 4, Charsets.US_ASCII)
                }
            }
        }
        return null
    }

    override fun close() {
        running = false
        runCatching { server.close() }
        thread.join(2_000)
    }
}
