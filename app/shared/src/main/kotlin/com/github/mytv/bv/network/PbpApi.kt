package com.github.mytv.bv.network

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.BrowserUserAgent
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * 官网高能进度条（PBP）聚合数据：`bvc.bilivideo.com/pbp/data`。
 *
 * 服务端已经按时间把「单位时间弹幕发送量」聚合成一段采样点，客户端只读数据，
 * 不下载也不执行响应里携带的脚本。采样点本身没有单位，只有相对高低有意义。
 */
data class PbpCurvePayload(
    /** 按时间顺序排列的采样点（`events.default`），首点对应 t=0 */
    val samples: List<Double>,
    /** 一个采样点代表的秒数（`step_sec`） */
    val stepSec: Double,
) {
    /** 采样覆盖的时长（毫秒），用于和播放器已知时长比对 */
    val spanMs: Long get() = (samples.size * stepSec * 1000.0).toLong()
}

/**
 * 高能进度条接口客户端。
 *
 * 和空降助手一样：只读公开数据、不带 cookie、失败一律返回 null，
 * 任何异常都不允许影响起播和播放。
 */
object PbpApi {
    private val logger = KotlinLogging.logger("PbpApi")
    private const val ENDPOINT = "https://bvc.bilivideo.com/pbp/data"

    private val client = HttpClient(OkHttp) {
        BrowserUserAgent()
        install(HttpTimeout) {
            requestTimeoutMillis = 8_000
            connectTimeoutMillis = 5_000
        }
    }

    private val cache = ConcurrentHashMap<String, PbpCurvePayload>()

    /**
     * 拉取指定分 P 的高能进度条数据。
     *
     * @param aid 稿件 avid，只用于请求参数
     * @param cid 分 P 的 cid，接口返回的数据按 cid 区分
     * @param bvid 稿件 bvid，用来拼 Referer（接口对来源有校验）
     * @return 采样的原始数据；没有数据、返回异常或解析失败时为 null
     */
    suspend fun getCurve(aid: Long, cid: Long, bvid: String): PbpCurvePayload? {
        if (aid <= 0L || cid <= 0L || bvid.isBlank()) return null
        val cacheKey = "$bvid:$cid"
        cache[cacheKey]?.let { return it }
        return try {
            val response = client.get(ENDPOINT) {
                parameter("aid", aid)
                parameter("cid", cid)
                parameter("bvid", bvid)
                parameter("r", "loader")
                header("Referer", "https://www.bilibili.com/video/$bvid")
            }
            if (!response.status.isSuccess()) {
                logger.warn { "Empty pbp curve for $cacheKey: ${response.status}" }
                return null
            }
            val payload = parsePbpCurve(response.bodyAsText())
            if (payload == null) {
                logger.info { "No pbp curve for $cacheKey" }
                return null
            }
            if (cache.size > 64) cache.clear()
            cache[cacheKey] = payload
            payload
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Failed to fetch pbp curve for $cacheKey" }
            null
        }
    }
}

/** 响应里 `modules` 的顺序和数量都不稳定，只按名字取 pbp 模块。 */
internal fun parsePbpCurve(body: String): PbpCurvePayload? = runCatching {
    val response = PbpJson.decodeFromString<PbpResponse>(body)
    val data = response.modules
        .firstOrNull { it.name == "pbp" }
        ?.params
        ?.data
        ?: return null
    val samples = data.events?.default.orEmpty()
    val stepSec = data.stepSec
    if (samples.isEmpty() || !stepSec.isFinite() || stepSec <= 0.0) return null
    PbpCurvePayload(samples = samples, stepSec = stepSec)
}.getOrNull()

private val PbpJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

@Serializable
private data class PbpResponse(
    val modules: List<PbpModule> = emptyList(),
)

@Serializable
private data class PbpModule(
    val name: String = "",
    val params: PbpParams? = null,
)

@Serializable
private data class PbpParams(
    val data: PbpData? = null,
)

@Serializable
private data class PbpData(
    val events: PbpEvents? = null,
    @SerialName("step_sec")
    val stepSec: Double = 0.0,
)

@Serializable
private data class PbpEvents(
    val default: List<Double> = emptyList(),
)
