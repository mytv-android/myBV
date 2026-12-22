package com.github.mytv.bv.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** [message] 可以直接给用户看 */
class WebDavException(override val message: String, val code: Int = 0) : Exception(message)

/** @param modifiedAt 毫秒时间戳，服务器没给时为 0 */
data class WebDavFile(val name: String, val size: Long, val modifiedAt: Long)

/**
 * 备份用到的那几个 WebDAV 操作。
 *
 * 不跟随重定向：账号密码会跟着发到跳转后的地址去。
 */
class WebDavClient(private val config: WebDavConfig) {
    private val folder: HttpUrl = config.folderUrl()
        ?: throw WebDavException("地址不对，要以 http:// 或 https:// 开头")
    private val authorization = Credentials.basic(config.user, config.password, Charsets.UTF_8)

    /** 能不能连上、能不能写：备份文件夹不存在时建好 */
    suspend fun prepare() {
        val response = propfind(folder, depth = 0)
        when (response.code) {
            207, 200 -> return
            404, 409 -> createFolder()
            else -> throw failure(response.code, response.location)
        }
    }

    /** 逐级建文件夹，已经有的跳过 */
    private suspend fun createFolder() {
        val base = config.baseUrl() ?: throw WebDavException("地址不对")
        var current = base
        config.folderSegments().forEach { segment ->
            current = current.newBuilder().addPathSegment(segment).addPathSegment("").build()
            val result = send(request(current).method("MKCOL", null).build())
            // 405 表示已经存在
            if (result.code !in 200..299 && result.code != 405) {
                throw if (result.code == 409) WebDavException("服务器上没有这个地址，请检查填写的路径", 409)
                else failure(result.code, result.location)
            }
        }
    }

    /** 备份文件夹里的备份，新的在前；文件夹还没建时是空的 */
    suspend fun list(): List<WebDavFile> {
        val response = propfind(folder, depth = 1)
        if (response.code == 404) return emptyList()
        if (response.code !in 200..299) throw failure(response.code, response.location)
        return withContext(Dispatchers.Default) { parseListing(response.body.decodeToString()) }
            .filter { it.name.substringAfterLast('.').lowercase() in EXTENSIONS }
            .sortedWith(compareByDescending<WebDavFile> { it.modifiedAt }.thenByDescending { it.name })
    }

    /** 传完再核对一次大小，只传了一半的删掉 */
    suspend fun upload(name: String, content: ByteArray) {
        prepare()
        val url = fileUrl(name)
        val put = send(
            request(url)
                .header("If-None-Match", "*")
                .put(content.toRequestBody(BINARY))
                .build()
        )
        if (put.code == 412) throw WebDavException("服务器上已经有同名的文件，请过一分钟再试", 412)
        if (put.code !in 200..299) throw failure(put.code, put.location)
        val saved = runCatching { parseListing(propfind(url, depth = 0).body.decodeToString()) }
            .getOrNull()
            ?.firstOrNull()
        if (saved != null && saved.size > 0L && saved.size != content.size.toLong()) {
            runCatching { delete(name) }
            throw WebDavException("没有传完整，已经删掉，请重试")
        }
    }

    suspend fun download(name: String): ByteArray {
        val response = send(request(fileUrl(name)).get().build())
        if (response.code !in 200..299) throw failure(response.code, response.location)
        return response.body
    }

    suspend fun delete(name: String) {
        val response = send(request(fileUrl(name)).delete().build())
        if (response.code !in 200..299 && response.code != 404) {
            throw failure(response.code, response.location)
        }
    }

    private fun fileUrl(name: String): HttpUrl = folder.newBuilder().addPathSegment(name).build()

    private fun request(url: HttpUrl) = Request.Builder()
        .url(url)
        .header("Authorization", authorization)
        .header("User-Agent", "myBV")

    private suspend fun propfind(url: HttpUrl, depth: Int): Reply = send(
        request(url)
            .header("Depth", depth.toString())
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML))
            .build()
    )

    private class Reply(val code: Int, val body: ByteArray, val location: String?)

    private suspend fun send(request: Request): Reply = withContext(Dispatchers.IO) {
        val response = try {
            client.newCall(request).await()
        } catch (_: IOException) {
            throw WebDavException(
                if (request.url.isHttps) "连不上 WebDAV 服务器，请检查网络、地址和证书"
                else "连不上 WebDAV 服务器，请检查网络和地址"
            )
        }
        response.use { Reply(it.code, it.readLimited(), it.header("Location")) }
    }

    private fun Response.readLimited(): ByteArray {
        val stream = body?.byteStream() ?: return ByteArray(0)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        try {
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) return out.toByteArray()
                if (out.size() + count > BackupFile.MAX_BYTES) throw WebDavException("文件太大，没有下载")
                out.write(buffer, 0, count)
            }
        } catch (_: IOException) {
            throw WebDavException("下载中断，请重试")
        }
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) continuation.resume(response) else response.close()
            }
        })
    }

    private fun failure(code: Int, location: String?): WebDavException = WebDavException(
        when (code) {
            in 300..399 ->
                if (location.isNullOrBlank()) "服务器要求跳转，请直接填最终的地址"
                else "服务器要求跳转到 $location，请直接填这个地址"

            401 -> "用户名或密码不对。坚果云这类网盘要用单独的应用密码"
            403 -> "这个账号没有权限读写这个文件夹"
            404 -> "服务器上没有这个地址"
            405, 501 -> "这个地址不支持 WebDAV"
            413 -> "文件太大，服务器不收"
            423 -> "文件正被占用，请稍后再试"
            507 -> "服务器空间不够"
            in 500..599 -> "服务器出错了（$code），请稍后再试"
            else -> "WebDAV 服务器返回 $code"
        },
        code,
    )

    companion object {
        private val EXTENSIONS = setOf(BackupFile.ENCRYPTED_EXTENSION, BackupFile.PLAIN_EXTENSION)
        private val BINARY = "application/octet-stream".toMediaType()
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private const val DAV = "DAV:"
        private const val PROPFIND_BODY =
            """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"""

        private val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .build()
        }

        /** 读 PROPFIND 的结果，文件夹不算；看不懂的条目跳过 */
        internal fun parseListing(xml: String): List<WebDavFile> {
            // 正常的响应用不到 DTD，带着它多半是想读本机文件
            if (xml.isBlank() || xml.contains("<!DOCTYPE", ignoreCase = true)) return emptyList()
            val root = try {
                DocumentBuilderFactory.newInstance()
                    .apply { isNamespaceAware = true }
                    .newDocumentBuilder()
                    .parse(InputSource(StringReader(xml.trimStart('\uFEFF'))))
                    .documentElement
            } catch (_: Exception) {
                throw WebDavException("服务器返回的内容不是 WebDAV 格式")
            }
            return root.elements("response").mapNotNull { item ->
                if (item.elements("collection").isNotEmpty()) return@mapNotNull null
                val href = item.elements("href").firstOrNull()?.textContent?.trim().orEmpty()
                val name = nameOf(href)
                if (name.isEmpty()) return@mapNotNull null
                WebDavFile(
                    name = name,
                    size = item.elements("getcontentlength").firstOrNull()
                        ?.textContent?.trim()?.toLongOrNull() ?: 0L,
                    modifiedAt = timeOf(item.elements("getlastmodified").firstOrNull()?.textContent),
                )
            }
        }

        private fun Element.elements(name: String): List<Element> {
            val nodes = getElementsByTagNameNS(DAV, name)
            return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
        }

        /** href 可能是完整地址，也可能只有路径；借 OkHttp 的解析去掉编码 */
        private fun nameOf(href: String): String {
            val url = href.toHttpUrlOrNull() ?: "http://localhost/${href.trimStart('/')}".toHttpUrlOrNull()
            return url?.pathSegments?.lastOrNull().orEmpty()
        }

        private fun timeOf(text: String?): Long = runCatching {
            SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).parse(text.orEmpty().trim())?.time
        }.getOrNull() ?: 0L
    }
}
