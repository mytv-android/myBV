package com.github.mytv.bv.offline

import com.github.mytv.bv.BVApp
import com.github.mytv.bv.R
import com.github.mytv.bv.player.PlayerHttpClient
import dev.aaa1115910.biliapi.entity.ApiType
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.min

/** 所有候选地址都拒绝了请求：地址过期，需要重新取 */
internal class AddressExpiredException(code: Int) : IOException("HTTP $code")

/** 重试也没用、要直接告诉用户的失败 */
internal class OfflineFailure(val error: OfflineError, val detail: String = "") : Exception("$error $detail")

internal class StreamHead(val total: Long, val bytes: ByteArray)

/** 离线缓存的下载请求。和播放器共用连接池与证书，但不要播放器那个「自动补 Range」的拦截器。 */
internal object OfflineHttp {
    /** 一次请求的长度。用封口的 Range：akamaized 只接受这种，暂停时也最多白下一小段。 */
    private const val CHUNK_BYTES = 16L shl 20
    private const val HEAD_BYTES = 32 * 1024
    private const val BUFFER_BYTES = 64 * 1024

    private val client: OkHttpClient by lazy {
        PlayerHttpClient.get(BVApp.context).newBuilder()
            .apply { interceptors().clear() }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /** CDN 要求 UA 和 Referer 同时对得上；不需要也不带 Cookie。App 端的地址不带 Referer。 */
    fun mediaHeaders(apiType: ApiType): Map<String, String> = when (apiType) {
        ApiType.Web -> mapOf(
            "User-Agent" to BVApp.context.getString(R.string.video_player_user_agent_http),
            "Referer" to BVApp.context.getString(R.string.video_player_referer),
        )

        ApiType.App -> mapOf("User-Agent" to BVApp.context.getString(R.string.video_player_user_agent_client))
    }

    /** 封面、字幕这类小文件 */
    suspend fun bytes(url: String): ByteArray {
        val request = Request.Builder().url(url).apply {
            mediaHeaders(ApiType.Web).forEach { (name, value) -> header(name, value) }
        }.build()
        return execute(request) { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body!!.bytes()
        }
    }

    /** 取开头一小段：拿到总长度，也用来判断是不是加密流 */
    suspend fun head(urls: List<String>, headers: Map<String, String>): StreamHead {
        var rejected = 0
        var failure: IOException? = null
        for (url in urls) {
            try {
                return execute(rangeRequest(url, headers, 0L, HEAD_BYTES - 1L)) { response ->
                    checkRange(response, 0L)
                    val total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                        ?: response.body!!.contentLength()
                    if (total <= 0L) throw IOException("unknown length")
                    val bytes = ByteArray(min(total, HEAD_BYTES.toLong()).toInt())
                    val input = response.body!!.byteStream()
                    var read = 0
                    while (read < bytes.size) {
                        val count = input.read(bytes, read, bytes.size - read)
                        if (count < 0) break
                        read += count
                    }
                    StreamHead(total, bytes.copyOf(read))
                }
            } catch (e: AddressExpiredException) {
                rejected = e.message?.substringAfterLast(' ')?.toIntOrNull() ?: 403
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                failure = e
            }
        }
        throw failure ?: AddressExpiredException(rejected)
    }

    /**
     * 把 [urls]（同一个文件的多个地址）下载到 [part]，从文件现有长度接着下。
     *
     * 一个地址不通就换下一个；全部被拒绝抛 [AddressExpiredException]，写不进去抛 [OfflineFailure]。
     */
    suspend fun download(
        urls: List<String>,
        headers: Map<String, String>,
        part: File,
        total: Long,
        onBytes: (Int) -> Unit,
    ) {
        if (part.length() > total) part.delete()
        var current = 0
        while (part.length() < total) {
            val end = min(part.length() + CHUNK_BYTES, total) - 1
            var rejected = 0
            var failure: IOException? = null
            var done = false
            for (offset in urls.indices) {
                val index = (current + offset) % urls.size
                val from = part.length()
                if (from > end) {
                    done = true
                    break
                }
                try {
                    execute(rangeRequest(urls[index], headers, from, end)) { response ->
                        checkRange(response, from)
                        // 服务器不认 Range 时给的是整个文件，一次收完
                        val length = if (response.code == 200) total - from else end - from + 1
                        append(response, part, length, onBytes)
                    }
                    current = index
                    done = true
                    break
                } catch (e: AddressExpiredException) {
                    rejected = e.message?.substringAfterLast(' ')?.toIntOrNull() ?: 403
                } catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    failure = e
                }
            }
            if (!done) throw failure ?: AddressExpiredException(rejected)
        }
    }

    private fun append(response: Response, part: File, limit: Long, onBytes: (Int) -> Unit) {
        val input = response.body!!.byteStream()
        val buffer = ByteArray(BUFFER_BYTES)
        var left = limit
        val output = try {
            part.parentFile?.mkdirs()
            FileOutputStream(part, true)
        } catch (e: IOException) {
            throw diskFailure(e)
        }
        output.use { out ->
            while (left > 0L) {
                val count = input.read(buffer, 0, min(left, buffer.size.toLong()).toInt())
                if (count < 0) throw IOException("unexpected end of stream")
                try {
                    out.write(buffer, 0, count)
                } catch (e: IOException) {
                    throw diskFailure(e)
                }
                left -= count
                onBytes(count)
            }
        }
    }

    private fun rangeRequest(url: String, headers: Map<String, String>, from: Long, to: Long): Request =
        Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> header(name, value) }
            header("Range", "bytes=$from-$to")
            // 不让 OkHttp 自动加 gzip，否则长度对不上
            header("Accept-Encoding", "identity")
        }.build()

    private fun checkRange(response: Response, from: Long) {
        val code = response.code
        if (code >= 500) throw IOException("server error $code")
        // 200 = 服务器不认 Range，从头开始时还能用
        val accepted = code == 206 || (code == 200 && from == 0L)
        if (!accepted) throw AddressExpiredException(code)
        val range = response.header("Content-Range")
        if (code == 206 && range != null && !range.startsWith("bytes $from-")) throw AddressExpiredException(code)
    }

    private suspend fun <T> execute(request: Request, block: (Response) -> T): T = withContext(Dispatchers.IO) {
        coroutineScope {
            val call = client.newCall(request)
            // 读流是阻塞的，协程取消时靠关掉请求让它立刻返回
            val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    call.cancel()
                }
            }
            try {
                call.execute().use(block)
            } finally {
                watcher.cancel()
            }
        }
    }
}

internal fun diskFailure(e: IOException): OfflineFailure {
    val message = generateSequence<Throwable>(e) { it.cause }.joinToString { it.message.orEmpty() }
    return when {
        "ENOSPC" in message || "No space left" in message -> OfflineFailure(OfflineError.NoSpace)
        "EFBIG" in message || "File too large" in message ->
            OfflineFailure(OfflineError.Storage, "这个存储是 FAT32 格式，放不下超过 4 GB 的文件")

        else -> OfflineFailure(OfflineError.Storage, e.message.orEmpty())
    }
}

/**
 * 文件头里有没有加密标记（`encv` / `enca` / `pssh`）。
 * 只看 moov 盒子，画面数据里碰巧出现同样的字节不算。
 */
internal fun ByteArray.isEncryptedMp4(): Boolean {
    var offset = 0
    while (offset + 8 <= size) {
        val length = ((this[offset].toLong() and 0xff) shl 24) or
            ((this[offset + 1].toLong() and 0xff) shl 16) or
            ((this[offset + 2].toLong() and 0xff) shl 8) or
            (this[offset + 3].toLong() and 0xff)
        val type = String(this, offset + 4, 4, Charsets.ISO_8859_1)
        if (type == "pssh") return true
        if (type == "moov") {
            val end = min(offset + length, size.toLong()).toInt()
            val moov = String(this, offset, end - offset, Charsets.ISO_8859_1)
            return listOf("encv", "enca", "pssh").any { it in moov }
        }
        if (length < 8L) return false
        val next = offset + length
        if (next >= size) return false
        offset = next.toInt()
    }
    return false
}
