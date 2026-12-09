package com.github.mytv.bv.player.impl.exo.prefetch

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream

/** 一次成功的区间读取结果。 */
internal class FetchedRange(
    /** 服务端确认的区间起点（必须与请求一致）。 */
    val startByte: Long,
    /** 实际读到的字节，长度与 `Content-Range` 完全一致。 */
    val data: ByteArray,
    /** 媒体资源总长度，`Content-Range` 里是 `*` 时为 [SidxParser.LENGTH_UNSET]。 */
    val totalLength: Long,
)

/**
 * 区间读取抽象：预取器只依赖这个接口，测试可以用内存里的假实现替换掉真实网络。
 *
 * 实现必须保证「要么完整、要么放弃」：只接受与请求完全对应的 `206 Partial Content`，
 * 读不满就返回 null，绝不把半截字节交给缓存。
 */
internal interface RangeFetcher {

    /**
     * 拉取 `[startByte, endByteInclusive]`。
     *
     * @param allowShort 允许服务端返回比请求更短的区间（探测头部时文件可能本来就短）
     * @param cancelled 每读一个分块检查一次；返回 true 表示调用方已取消/关闭，立即放弃
     */
    fun fetch(
        url: String,
        startByte: Long,
        endByteInclusive: Long,
        allowShort: Boolean,
        cancelled: () -> Boolean,
    ): FetchedRange?

    /** 取消当前所有在途请求；之后仍可继续发起新的 [fetch]。 */
    fun cancelInFlight()
}

/**
 * 基于项目共享 [OkHttpClient] 的区间读取实现。
 *
 * B 站部分 CDN 对整段 GET 返回 `HTTP 567` 或干脆忽略 `Range` 回 200，因此这里严格校验
 * `206` + `Content-Range` 起点，任何不符合预期的响应都当作失败静默退回正常播放，宁可
 * 少预热一次，也不能把错误的字节塞进缓存。
 *
 * `Range` 与 `Accept-Encoding` 由本类自己写：项目共享 client 上有
 * `MediaRangeInterceptor` 会补 `Range: bytes=0-`，调用方传入的同名头也必须忽略，保证一次
 * 请求只有一个 `Range`、且不会被 gzip 打乱字节偏移。
 */
internal class OkHttpRangeFetcher(
    private val client: OkHttpClient,
    callerHeaders: Map<String, String>,
) : RangeFetcher {

    private val headers: List<Pair<String, String>> = callerHeaders.entries
        .asSequence()
        .filter { (name, value) -> name.isNotBlank() && value.isNotBlank() && !isReservedHeader(name) }
        .map { it.key to it.value }
        .toList()

    private val callLock = Any()
    private val activeCalls = HashSet<Call>()

    override fun fetch(
        url: String,
        startByte: Long,
        endByteInclusive: Long,
        allowShort: Boolean,
        cancelled: () -> Boolean,
    ): FetchedRange? {
        if (url.isBlank() || startByte < 0L || endByteInclusive < startByte) return null
        val expectedBytes = endByteInclusive - startByte + 1L
        if (expectedBytes <= 0L || expectedBytes > MAX_RANGE_BYTES) return null
        if (cancelled()) return null

        // 畸形 URL（`HttpUrl.get` 抛 IllegalArgumentException）和已关闭的 client 都在这里失败。
        // 本函数跑在后台预取线程上，异常一旦外溢就会带走这次任务，因此必须就地吞掉。
        val request = try {
            Request.Builder()
                .url(url)
                .get()
                .apply {
                    for ((name, value) in headers) {
                        header(name, value)
                    }
                    header("Range", "bytes=$startByte-$endByteInclusive")
                    header("Accept-Encoding", "identity")
                }
                .build()
        } catch (ignored: RuntimeException) {
            return null
        }

        val call = try {
            client.newCall(request)
        } catch (ignored: RuntimeException) {
            return null
        }
        synchronized(callLock) {
            if (cancelled()) return null
            activeCalls.add(call)
        }
        try {
            call.execute().use { response ->
                if (response.code != 206) return null
                val contentRange = SidxParser.parseContentRange(response.header("Content-Range")) ?: return null
                if (contentRange.startByte != startByte) return null
                if (contentRange.endByteInclusive > endByteInclusive) return null
                if (!allowShort && contentRange.endByteInclusive != endByteInclusive) return null
                val declaredBytes = contentRange.endByteInclusive - contentRange.startByte + 1L
                if (declaredBytes <= 0L || declaredBytes > expectedBytes) return null

                val body = response.body ?: return null
                val bytes = body.byteStream().readExactly(declaredBytes.toInt(), cancelled) ?: return null
                return FetchedRange(startByte, bytes, contentRange.totalLength)
            }
        } catch (ignored: IOException) {
            // 预取是「尽力而为」：断网、超时、被取消都直接放弃，播放端走普通网络路径。
            return null
        } catch (ignored: IllegalArgumentException) {
            // URL 非法（不会发生在真实播放地址上），同样静默放弃。
            return null
        } finally {
            synchronized(callLock) {
                activeCalls.remove(call)
            }
        }
    }

    override fun cancelInFlight() {
        val pending = synchronized(callLock) {
            if (activeCalls.isEmpty()) return
            ArrayList(activeCalls).also { activeCalls.clear() }
        }
        for (call in pending) {
            runCatching { call.cancel() }
        }
    }

    /**
     * 严格按照 `Content-Length` 把 body 读完。
     *
     * @return 提前遇到流结束（服务端截断）时返回 null，避免缓存里出现过短的区间
     */
    private fun InputStream.readExactly(expected: Int, cancelled: () -> Boolean): ByteArray? {
        val output = ByteArray(expected)
        var offset = 0
        while (offset < expected) {
            if (cancelled()) return null
            val read = read(output, offset, minOf(READ_CHUNK_BYTES, expected - offset))
            if (read < 0) return null
            offset += read
        }
        return output
    }

    private companion object {
        /** 单次请求上限，和 `sidx` 预取窗口配合，防止异常索引导致一次性拉太多。 */
        const val MAX_RANGE_BYTES = 16L * 1024 * 1024

        const val READ_CHUNK_BYTES = 16 * 1024

        fun isReservedHeader(name: String): Boolean =
            name.equals("Range", ignoreCase = true) ||
                name.equals("Accept-Encoding", ignoreCase = true) ||
                name.equals("Host", ignoreCase = true) ||
                name.equals("Content-Length", ignoreCase = true)
    }
}
