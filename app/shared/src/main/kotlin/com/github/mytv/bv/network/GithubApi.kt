package com.github.mytv.bv.network

import android.os.Build
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.BuildConfig
import com.github.mytv.bv.migration.LegacyMigrationContract
import com.github.mytv.bv.network.entity.Release
import com.github.mytv.bv.util.Prefs
import io.ktor.client.HttpClient
import io.ktor.client.content.ProgressListener
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.BrowserUserAgent
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.onDownload
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.util.cio.writeChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GithubApiException(
    message: String,
    cause: Throwable? = null,
    val statusCode: Int? = null,
) : Exception(message, cause)

object GithubApi {
    private const val API_BASE = "https://api.github.com"
    private const val OWNER = "mytv-android"
    private const val REPO = "myBV"
    private const val MAX_RELEASE_PAGES = 3
    private val SHA256_HEX = Regex("[0-9a-f]{64}")

    /** 测速结果缓存有效期：5 分钟，检查更新与下载各自独立。 */
    private const val PROBE_TTL_MS = 5 * 60 * 1000L

    /**
     * 应用内用镜像时的速度门槛：前 [MIRROR_SPEED_GATE_MS] 毫秒拉不到
     * [MIRROR_SPEED_GATE_MIN_BYTES] 就换下一个站。
     */
    private const val MIRROR_SPEED_GATE_MS = 5_000L
    private const val MIRROR_SPEED_GATE_MIN_BYTES = 1L shl 20

    private val apiProbe = ProbeCache()
    private val downloadProbe = ProbeCache()
    private lateinit var client: HttpClient
    private val json = Json {
        coerceInputValues = true
        ignoreUnknownKeys = true
        prettyPrint = true
    }
    private val isDebug get() = BuildConfig.DEBUG
    private val isAlpha get() = Prefs.updateAlpha

    /** 桥接版固定走正式通道：它要能看到随后发布的 myBV 正式包。 */
    private val isLegacyBridge get() =
        BuildConfig.APPLICATION_ID == LegacyMigrationContract.LEGACY_APP_ID

    init {
        createClient()
    }

    private fun createClient() {
        client = HttpClient(OkHttp) {
            engine {
                // Android 8 以下的系统信任库没有 ISRG 根证书，更新线路会 TLS 失败
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    runCatching { LegacyRootTrust.open(BVApp.context) }.getOrNull()?.let { trust ->
                        config {
                            sslSocketFactory(trust.socketFactory, trust.trustManager)
                        }
                    }
                }
            }
            BrowserUserAgent()
            install(ContentNegotiation) {
                json(json)
            }
            install(ContentEncoding) {
                deflate(1.0F)
                gzip(0.9F)
            }
        }
    }

    private suspend fun getReleases(
        owner: String = OWNER,
        repo: String = REPO,
        pageSize: Int = 30,
        page: Int = 1
    ): List<Release> = requestWithMirrors(
        url = "$API_BASE/repos/$owner/$repo/releases",
        cache = apiProbe,
    ) { url ->
        decode(
            client.get(url) {
                parameter("per_page", pageSize)
                parameter("page", page)
                // gh-proxy 类镜像有 CDN 缓存，加分钟级时间戳防止返回过期的列表
                parameter("t", System.currentTimeMillis() / 60_000)
            }
        )
    }

    private suspend fun getLatestRelease(
        owner: String = OWNER,
        repo: String = REPO
    ): Release = requestWithMirrors(
        url = "$API_BASE/repos/$owner/$repo/releases/latest",
        cache = apiProbe,
    ) { url ->
        decode(client.get(url))
    }

    suspend fun getLatestPreReleaseBuild(): Release {
        // 发布的 Alpha 构建都在前几页，没必要把历史上百个 release 全翻一遍。
        // 加速镜像可能缓存旧列表，不能依赖接口顺序取 first()，
        // 改为翻页收集后按 versionCode 取数值最大的 prerelease。
        var best: Release? = null
        for (page in 1..MAX_RELEASE_PAGES) {
            val releases = getReleases(page = page)
            if (releases.isEmpty()) break
            for (release in releases) {
                if (!release.isPreRelease) continue
                if (!isLegacyBridge && release.isBridgeRelease) continue
                if ((release.revision ?: Int.MIN_VALUE) >= (best?.revision ?: Int.MIN_VALUE)) {
                    best = release
                }
            }
        }
        return best ?: throw GithubApiException("没有找到 Alpha 构建")
    }

    suspend fun getLatestReleaseBuild(): Release = getLatestRelease()

    /**
     * 正式通道不能只看 /releases/latest：桥接版会长期标记为 Latest，
     * 之后发布的 myBV 正式包仍要能被桥接版发现。这里按 versionCode 取最大的正式发布；
     * myBV 自己则跳过桥接版发布，避免把更新装成旧包名应用。
     */
    suspend fun getLatestStableBuild(): Release {
        var best: Release? = null
        for (page in 1..MAX_RELEASE_PAGES) {
            val releases = getReleases(page = page)
            if (releases.isEmpty()) break
            for (release in releases) {
                if (release.isPreRelease) continue
                if (!isLegacyBridge && release.isBridgeRelease) continue
                if ((release.revision ?: Int.MIN_VALUE) >= (best?.revision ?: Int.MIN_VALUE)) {
                    best = release
                }
            }
        }
        return best ?: throw GithubApiException("没有找到正式版本")
    }

    suspend fun getLatestBuild(): Release =
        if (!isLegacyBridge && isAlpha) getLatestPreReleaseBuild() else getLatestStableBuild()

    /**
     * 先并发测速（5 分钟内复用结果），再按耗时从快到慢逐镜像回退；实际走通的线路提到最前。
     * 404/401 是 GitHub 的确定答复，换线路也没用，直接抛出。
     */
    private suspend fun <T> requestWithMirrors(
        url: String,
        cache: ProbeCache,
        block: suspend (String) -> T,
    ): T {
        var lastFailure: Exception? = null
        var rateLimitFailure: Exception? = null
        val routeFailures = mutableListOf<String>()
        for (candidate in GithubRoutes.candidates(url, routeOrder(url, cache))) {
            try {
                val result = block(candidate.url)
                cache.promote(candidate.mirror)
                return result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                lastFailure = failure
                routeFailures += "${candidate.label}：${failure.message ?: failure::class.simpleName}"
                if (failure.isRateLimited()) rateLimitFailure = failure
                if (!failure.isRouteRetryable()) throw failure
            }
        }
        val failure = rateLimitFailure ?: lastFailure ?: GithubApiException("GitHub 更新线路全部不可用")
        throw GithubApiException(
            message = "GitHub 更新线路全部失败：${routeFailures.joinToString("；")}",
            cause = failure,
            statusCode = (failure as? GithubApiException)?.statusCode,
        )
    }

    /** 命中 5 分钟缓存就直接用，否则并发测速所有线路并按耗时排序。 */
    private suspend fun routeOrder(target: String, cache: ProbeCache): List<MirrorRoute> {
        val selected = Prefs.githubMirror
        cache.get(selected)?.let { return it }
        // 远程清单可能已经过期，顺手补一次；拉不到也不影响内置清单。
        GithubRoutes.refreshListIfStale()
        val order = GithubRoutes.applyPinned(
            GithubRoutes.probeOrder(target) { probeReachable(it) },
            selected,
        )
        cache.put(selected, order)
        return order
    }

    /** HEAD 探测单条线路；个别镜像不支持 HEAD（405）时，有明确响应也视为可达。 */
    private suspend fun probeReachable(url: String): Boolean {
        val status = client.head(url).status.value
        return status in 200..399 || status == 405
    }

    /** 进程内的测速结果：每条线路的耗时顺序，外加 TTL 内实际成功的线路提升。 */
    private class ProbeCache {
        @Volatile
        private var expiresAt = 0L

        @Volatile
        private var order: List<MirrorRoute>? = null

        /** 这份顺序对应的线路选择；用户换了线路，旧结果立刻作废。 */
        @Volatile
        private var mirror: GithubMirror? = null

        fun get(selected: GithubMirror): List<MirrorRoute>? =
            order?.takeIf { System.currentTimeMillis() < expiresAt && mirror == selected }

        fun put(selected: GithubMirror, value: List<MirrorRoute>) {
            order = value
            mirror = selected
            expiresAt = System.currentTimeMillis() + PROBE_TTL_MS
        }

        fun promote(mirrorId: String) {
            val current = order ?: return
            val lead = current.firstOrNull { it.id == mirrorId } ?: return
            if (current.first() == lead) return
            order = listOf(lead) + current.filterNot { it == lead }
        }
    }

    private fun Exception.isRateLimited(): Boolean =
        this is GithubApiException && (statusCode == 403 || statusCode == 429)

    private fun Exception.isRouteRetryable(): Boolean = when (this) {
        is CancellationException -> false
        is GithubApiException -> statusCode == null || statusCode == 403 || statusCode == 429 || statusCode >= 500
        else -> true
    }

    /**
     * 读取响应体；非 2xx 时抛带原因的异常，限流单独给出恢复时间。
     * 旧实现把 403 限流也当成普通失败，界面上只有一句「检查更新失败」。
     */
    private suspend inline fun <reified T> decode(response: HttpResponse): T {
        val body = response.textOrThrow()
        return try {
            json.decodeFromString<T>(body)
        } catch (e: SerializationException) {
            throw GithubApiException("解析 GitHub 返回数据失败：${e.message}", e)
        }
    }

    private suspend fun HttpResponse.textOrThrow(): String {
        val body = bodyAsText()
        if (status.isSuccess()) return body
        val apiMessage = runCatching {
            (json.parseToJsonElement(body) as? JsonObject)?.get("message")?.jsonPrimitive?.content
        }.getOrNull()
        val rateLimited = status == HttpStatusCode.Forbidden && headers["X-RateLimit-Remaining"] == "0"
        val resetTime = headers["X-RateLimit-Reset"]?.toLongOrNull()
            ?.let { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it * 1000)) }
        throw GithubApiException(
            when {
                rateLimited && resetTime != null ->
                    "GitHub API 请求次数已用尽（每个 IP 每小时 60 次），请于 $resetTime 后重试"
                rateLimited -> "GitHub API 请求次数已用尽，请稍后重试"
                apiMessage != null -> "HTTP ${status.value}：$apiMessage"
                else -> "HTTP ${status.value} ${status.description}"
            },
            statusCode = status.value,
        )
    }

    suspend fun downloadUpdate(
        release: Release,
        file: File,
        downloadListener: ProgressListener
    ) {
        val downloadAsset = release.downloadAsset(isDebug)
            ?: throw GithubApiException("发布中没有可用的安装包：${release.assets.joinToString { it.name }}")
        val expectedSha256 = downloadAsset.sha256
            ?.takeIf { SHA256_HEX.matches(it) }
            ?: throw GithubApiException("发布资产 ${downloadAsset.name} 缺少合法 SHA-256，拒绝更新")
        try {
            requestWithMirrors(
                url = downloadAsset.browserDownloadUrl,
                cache = downloadProbe,
            ) { url ->
                file.delete()
                client.prepareRequest {
                    url(url)
                    onDownload(downloadListener)
                }.execute { response ->
                    // Ktor 默认不因 4xx/5xx 抛异常，不校验的话错误页会被原样写成 apk
                    if (!response.status.isSuccess()) {
                        throw GithubApiException(
                            message = "下载失败：HTTP ${response.status.value}",
                            statusCode = response.status.value,
                        )
                    }
                    // 速度门槛：前 5 秒拉不到 1 MB 就换下一个站。
                    val channel = response.bodyAsChannel()
                    val gateBytes = minOf(
                        MIRROR_SPEED_GATE_MIN_BYTES,
                        downloadAsset.size.takeIf { it > 0 }?.toLong() ?: MIRROR_SPEED_GATE_MIN_BYTES,
                    )
                    val gateDeadline = System.currentTimeMillis() + MIRROR_SPEED_GATE_MS
                    var copied = 0L
                    val gate = ByteArray(64 * 1024)
                    file.outputStream().use { output ->
                        while (true) {
                            val read = channel.readAvailable(gate)
                            if (read <= 0) break
                            output.write(gate, 0, read)
                            copied += read
                            if (copied < gateBytes && System.currentTimeMillis() > gateDeadline) {
                                // statusCode 传 null：HTTP 本身是 200，慢的是这条线路，
                                // 要让 requestWithMirrors 继续换下一条，而不是当致命错误抛出。
                                throw GithubApiException(
                                    "前 ${MIRROR_SPEED_GATE_MS / 1000} 秒只下载了 ${copied / 1024} KB，低于速度门槛",
                                )
                            }
                        }
                        output.flush()
                    }
                }
                val expectedSize = downloadAsset.size.toLong()
                if (expectedSize > 0 && file.length() != expectedSize) {
                    throw GithubApiException(
                        "下载内容长度不符（期望 $expectedSize 字节，实际 ${file.length()} 字节）"
                    )
                }
                check(file.startsWithZipMagic()) { "下载内容不是有效的 APK（可能被网络拦截）" }
                val actualSha256 = file.sha256Hex()
                if (actualSha256 == null || !actualSha256.equals(expectedSha256, ignoreCase = true)) {
                    throw GithubApiException("下载内容校验失败（SHA-256 不匹配）")
                }
            }
        } catch (t: Exception) {
            file.delete()
            throw t
        }
    }
}

/** APK 就是 zip，开头必须是 "PK"；代理返回的错误页也会被存成 .apk。 */
private fun File.startsWithZipMagic(): Boolean = runCatching {
    inputStream().use { stream ->
        val header = ByteArray(2)
        stream.read(header) == 2 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()
    }
}.getOrDefault(false)

private fun File.sha256Hex(): String? = runCatching {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            digest.update(buffer, 0, read)
        }
    }
    digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}.getOrNull()
