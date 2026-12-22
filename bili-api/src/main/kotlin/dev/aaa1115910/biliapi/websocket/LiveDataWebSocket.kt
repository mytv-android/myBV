package dev.aaa1115910.biliapi.websocket

import dev.aaa1115910.biliapi.http.BiliLiveHttpApi
import dev.aaa1115910.biliapi.http.entity.live.HostListItem
import dev.aaa1115910.biliapi.http.entity.live.LiveConnectionEvent
import dev.aaa1115910.biliapi.http.entity.live.LiveEvent
import dev.aaa1115910.biliapi.http.util.BiliDns
import dev.aaa1115910.biliapi.http.util.WebCookieManager
import dev.aaa1115910.biliapi.http.util.brotliDecompress
import dev.aaa1115910.biliapi.http.util.zlibDecompress
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 直播弹幕 WebSocket 连接管理器。
 *
 * 使用 OkHttp WebSocket 直连 B 站直播弹幕服务器，接收实时事件。
 *
 * - token 只在首次连接时获取一次，重连复用缓存 token，避免频繁调用 WBI 接口触发风控
 * - 重连时轮换 host_list 中的服务器
 * - 指数退避：1s → 2s → 4s → 8s → 10s 封顶
 * - 6s 内未收到认证回复视为超时，触发重连
 * - 认证返回非 0 code（token 过期）时，下次重连前重新获取 token
 *
 * 调用方通过取消收集 [Flow] 来断开连接。
 */
object LiveDataWebSocket {
    private const val OP_HEARTBEAT = 2
    private const val OP_MESSAGE = 5
    private const val OP_AUTH = 7
    private const val OP_AUTH_REPLY = 8

    private val logger = KotlinLogging.logger { }

    private val json = Json { ignoreUnknownKeys = true }

    private val wsClient by lazy {
        // B 站 comet 服务器不回 WebSocket 协议层 pong（保活靠应用层 OP=2 心跳），
        // 配 pingInterval 会在 30s 后误判超时并每 60s 断线重连
        OkHttpClient.Builder()
            .pingInterval(0, TimeUnit.MILLISECONDS)
            // 仅 IPv4 开关对弹幕服务器同样生效
            .dns(BiliDns)
            .build()
    }

    private val scheduler by lazy {
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "live-ws-scheduler").apply { isDaemon = true }
        }
    }

    private const val webUserAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"

    private var seq = 1

    /**
     * 连接直播间弹幕 WebSocket，持续接收事件直到 Flow 被取消。
     *
     * @param roomId 直播间房间号（真实房间号）
     */
    fun connectLiveEvent(roomId: Int): Flow<LiveEvent> = callbackFlow {
        var reconnectAttempt = 0
        var currentWs: WebSocket? = null
        var heartbeatTask: ScheduledFuture<*>? = null
        var authTimeoutTask: ScheduledFuture<*>? = null

        // 缓存的 token + hosts，只在首次连接或 token 失效时获取
        var cachedToken: String? = null
        var cachedHosts: List<HostListItem> = emptyList()
        var hostIndex = 0
        var needRefreshToken = false

        // 断连信号，用于通知重连循环当前连接已断开
        var disconnectSignal = CompletableDeferred<Unit>()

        suspend fun fetchDanmuInfo() {
            val danmuResponse = BiliLiveHttpApi.getLiveDanmuInfo(roomId)
            val danmuInfo = danmuResponse.data
                ?: throw IllegalStateException(
                    "getLiveDanmuInfo returned null (code=${danmuResponse.code}, msg=${danmuResponse.message})"
                )
            val hosts = danmuInfo.hostList.filter { it.wssPort > 0 }
            if (hosts.isEmpty()) throw IllegalStateException("No valid WebSocket host in host_list")

            cachedToken = danmuInfo.token
            cachedHosts = hosts
            needRefreshToken = false
            logger.info { "Fetched danmu info: ${hosts.size} hosts, token length=${danmuInfo.token.length}" }
        }

        fun connectCurrentHost(signal: CompletableDeferred<Unit>) {
            val token = cachedToken
            val hosts = cachedHosts
            if (token == null || hosts.isEmpty()) {
                signal.complete(Unit)
                return
            }

            val host = hosts[hostIndex % hosts.size]
            val url = "wss://${host.host}:${host.wssPort}/sub"

            val buvid = WebCookieManager.appBuvid3Provider()?.takeIf { it.isNotBlank() }
            val authBody = buildJsonObject {
                put("uid", WebCookieManager.midProvider())
                put("roomid", roomId)
                put("protover", 3)
                put("platform", "web")
                put("type", 2)
                put("key", token)
                buvid?.let { put("buvid", it) }
            }.toString().toByteArray(Charsets.UTF_8)

            val authPacket = buildPacket(OP_AUTH, authBody)
            val heartbeatPacket = buildPacket(OP_HEARTBEAT, "[object Object]".toByteArray(Charsets.UTF_8))

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", webUserAgent)
                .header("Referer", "https://live.bilibili.com/")
                .header("Origin", "https://www.bilibili.com")
                .build()

            var authed = false

            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    logger.info { "WebSocket opened to ${host.host}:${host.wssPort}" }
                    webSocket.send(authPacket.toByteString(0, authPacket.size))

                    // 6s 内未收到认证回复视为超时
                    authTimeoutTask?.cancel(false)
                    authTimeoutTask = scheduler.schedule({
                        if (!authed) {
                            logger.warn { "Auth timeout (6s), closing connection" }
                            webSocket.close(1000, "auth timeout")
                        }
                    }, 6, TimeUnit.SECONDS)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    try {
                        val events = handlePacketBytes(bytes.toByteArray())
                        for (event in events) {
                            when (event) {
                                is AuthSuccessSignal -> {
                                    authed = true
                                    reconnectAttempt = 0
                                    authTimeoutTask?.cancel(false)
                                    authTimeoutTask = null
                                    heartbeatTask?.cancel(true)
                                    // 鉴权后 5s 发第一次心跳，之后每 30s 一次
                                    heartbeatTask = scheduler.scheduleWithFixedDelay({
                                        webSocket.send(
                                            heartbeatPacket.toByteString(
                                                0, heartbeatPacket.size
                                            )
                                        )
                                    }, 5, 30, TimeUnit.SECONDS)
                                    trySend(LiveConnectionEvent(connected = true))
                                    logger.info { "Auth success, heartbeat started" }
                                }

                                is AuthFailedSignal -> {
                                    needRefreshToken = true
                                    logger.warn { "Auth failed (code=${event.code}), will refresh token" }
                                    webSocket.close(1000, "auth failed")
                                }

                                else -> trySend(event)
                            }
                        }
                    } catch (e: Exception) {
                        logger.warn(e) { "Failed to parse WebSocket message" }
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, reason)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    logger.info { "WebSocket closed: code=$code, reason=$reason" }
                    heartbeatTask?.cancel(true)
                    authTimeoutTask?.cancel(false)
                    trySend(LiveConnectionEvent(connected = false))
                    signal.complete(Unit)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    logger.warn(t) { "WebSocket failure" }
                    heartbeatTask?.cancel(true)
                    authTimeoutTask?.cancel(false)
                    trySend(LiveConnectionEvent(connected = false))
                    signal.complete(Unit)
                }
            }

            currentWs = wsClient.newWebSocket(request, listener)
        }

        val reconnectJob = launch {
            // 首次取 token 失败不能让 Flow 静默挂起：退避重试，直到拿到 token 或 Flow 取消
            var fetchAttempt = 0
            while (isActive) {
                try {
                    fetchDanmuInfo()
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fetchAttempt++
                    val delaySec = (1L shl (fetchAttempt - 1).coerceAtMost(4)).coerceAtMost(30)
                    logger.error(e) {
                        "Failed to fetch initial danmu info, retry in ${delaySec}s (attempt=$fetchAttempt)"
                    }
                    delay(delaySec * 1000)
                }
            }
            if (!isActive) return@launch

            while (isActive) {
                disconnectSignal = CompletableDeferred()

                try {
                    connectCurrentHost(disconnectSignal)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn(e) { "Failed to connect" }
                }

                // 等待连接断开
                disconnectSignal.await()

                if (!isActive) break

                // 认证失败（token 可能过期）时重新获取 token
                if (needRefreshToken) {
                    logger.info { "Re-fetching danmu info (token may have expired)" }
                    runCatching { fetchDanmuInfo() }
                        .onFailure { logger.warn(it) { "Failed to re-fetch danmu info" } }
                }

                // 指数退避：1s, 2s, 4s, 8s, 10s, 10s, ...
                val delaySec = (1L shl reconnectAttempt.coerceAtMost(4)).coerceAtMost(10)
                reconnectAttempt++
                if (cachedHosts.isNotEmpty()) {
                    hostIndex = (hostIndex + 1) % cachedHosts.size
                }

                logger.info { "Reconnecting in ${delaySec}s (attempt=$reconnectAttempt, hostIndex=$hostIndex)" }
                delay(delaySec * 1000)
            }
        }

        awaitClose {
            reconnectJob.cancel()
            currentWs?.close(1000, "bye")
            heartbeatTask?.cancel(true)
            authTimeoutTask?.cancel(false)
        }
    }

    private fun buildPacket(op: Int, body: ByteArray): ByteArray {
        val total = 16 + body.size
        val buf = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(total)
        buf.putShort(16)
        buf.putShort(1)
        buf.putInt(op)
        buf.putInt(seq++)
        buf.put(body)
        return buf.array()
    }

    /**
     * 解析 WebSocket 帧中的所有协议包，返回事件列表。
     *
     * 认证响应（OP_AUTH_REPLY）返回内部信号事件，普通消息（OP_MESSAGE）解压后解析 CMD 事件。
     */
    private fun handlePacketBytes(bytes: ByteArray): List<LiveEvent> {
        val result = mutableListOf<LiveEvent>()
        var off = 0
        while (off + 16 <= bytes.size) {
            val packetLen = readInt(bytes, off)
            if (packetLen <= 0 || off + packetLen > bytes.size) break
            val headerLen = readShort(bytes, off + 4)
            val ver = readShort(bytes, off + 6)
            val op = readInt(bytes, off + 8)
            val bodyOff = off + headerLen
            val bodyLen = (packetLen - headerLen).coerceAtLeast(0)
            val body = if (bodyLen > 0 && bodyOff + bodyLen <= bytes.size) {
                bytes.copyOfRange(bodyOff, bodyOff + bodyLen)
            } else {
                ByteArray(0)
            }

            when (op) {
                OP_MESSAGE -> {
                    val payload = when (ver) {
                        //0 普通包正文不使用压缩
                        //1 心跳及认证包正文不使用压缩
                        0, 1 -> body
                        //2 普通包正文使用zlib压缩
                        2 -> body.zlibDecompress()
                        //3 普通包正文使用brotli压缩,解压为一个或多个带头部的协议0普通包
                        3 -> body.brotliDecompress()
                        else -> null
                    }
                    if (payload != null) {
                        if (ver == 2 || ver == 3) {
                            result.addAll(handlePacketBytes(payload))
                        } else {
                            handleJsonMessage(payload)?.let { result.add(it) }
                        }
                    }
                }

                OP_AUTH_REPLY -> {
                    val text = body.toString(Charsets.UTF_8).trim()
                    val code = runCatching {
                        json.parseToJsonElement(text)
                            .jsonObject["code"]?.jsonPrimitive?.int ?: -1
                    }.getOrDefault(-1)
                    if (code == 0) {
                        result.add(AuthSuccessSignal)
                    } else {
                        logger.warn { "Auth failed: code=$code, body=$text" }
                        result.add(AuthFailedSignal(code))
                    }
                }

                //心跳包回复（人气值），无需回复
                OP_HEARTBEAT -> {}
            }

            off += packetLen
        }
        return result
    }

    private fun handleJsonMessage(body: ByteArray): LiveEvent? {
        val text = body.toString(Charsets.UTF_8).trim()
        if (text.isBlank()) return null
        return runCatching { LiveEventParser.parse(json.parseToJsonElement(text).jsonObject) }
            .onFailure { logger.warn { "Parse live event failed: ${it.message}" } }
            .getOrNull()
    }

    private fun readInt(bytes: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).int

    private fun readShort(bytes: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(bytes, offset, 2).order(ByteOrder.BIG_ENDIAN).short.toInt() and 0xFFFF

    /** 认证成功的内部信号事件，不对外暴露。 */
    private object AuthSuccessSignal : LiveEvent

    /** 认证失败的内部信号事件，用于通知重连逻辑需要重新获取 token。 */
    private data class AuthFailedSignal(
        val code: Int
    ) : LiveEvent
}
