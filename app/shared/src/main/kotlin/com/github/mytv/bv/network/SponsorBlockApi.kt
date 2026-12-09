package com.github.mytv.bv.network

import com.github.mytv.bv.player.entity.SponsorSegment
import com.github.mytv.bv.player.entity.SponsorSegmentCategory
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.BrowserUserAgent
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * 空降助手公开接口。
 *
 * 读取优先使用「小电视空降助手」主站与镜像，全部不可用时才回退到原
 * BilibiliSponsorBlock；提交只发往新服务，避免把社区标注写到已停止维护的旧节点。
 * 请求不携带任何 B 站 cookie，失败返回空列表，不影响正常播放。
 */
object SponsorBlockApi {
    private val logger = KotlinLogging.logger("SponsorBlockApi")

    internal object Endpoints {
        /** 顺序即默认优先级；提交也只使用这些节点。 */
        val primary = listOf(
            "https://bsb.prts.cc",
            "https://bsb.mugendaimewtype.com",
            "https://bsb.nkbe.top",
        )

        /** 原服务仅作只读兜底。 */
        val legacyFallback = listOf(
            "https://bsbsb.top",
            "https://bsbsb.cc",
        )
    }

    private val sponsorCategories = setOf("sponsor", "selfpromo")

    /** 上次成功的新主站/镜像索引，后续请求优先走它，避免每次都先等失效线路超时。 */
    @Volatile
    private var preferredHostIndex = 0

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val client = HttpClient(OkHttp) {
        BrowserUserAgent()
        install(HttpTimeout) {
            requestTimeoutMillis = 8_000
            connectTimeoutMillis = 5_000
        }
    }

    private val cache = ConcurrentHashMap<String, List<SponsorSegment>>()

    @Serializable
    private data class SegmentDto(
        val segment: List<Double> = emptyList(),
        val category: String = "",
        val actionType: String = "",
    )

    @Serializable
    private data class SubmissionSegmentDto(
        val segment: List<Double>,
        val category: String,
        val actionType: String = "skip",
        val description: String = "",
    )

    @Serializable
    private data class SubmissionRequest(
        val videoID: String,
        val cid: Long,
        val userID: String,
        val videoDuration: Double,
        val userAgent: String,
        val segments: List<SubmissionSegmentDto>,
    )

    sealed interface SubmissionResult {
        data object Success : SubmissionResult
        data class Failure(val message: String?) : SubmissionResult
    }

    private sealed interface SegmentFetchResult {
        data class Found(val segments: List<SponsorSegment>) : SegmentFetchResult
        data object NotFound : SegmentFetchResult
        data class Failed(val message: String) : SegmentFetchResult
    }

    suspend fun getSegments(bvid: String, cid: Long): List<SponsorSegment> {
        if (!SponsorBlockConfig.AVAILABLE || bvid.isBlank() || cid <= 0L) return emptyList()
        val cacheKey = "$bvid:$cid"
        cache[cacheKey]?.let { return it }

        // 新服务是权威数据源：只要有任意一条线路返回合法响应（包括空列表），
        // 就不再惊动旧服务。只有主站和镜像都失败时才走历史节点兜底。
        val start = preferredHostIndex.coerceIn(0, Endpoints.primary.lastIndex)
        for (offset in Endpoints.primary.indices) {
            val index = (start + offset) % Endpoints.primary.size
            val host = Endpoints.primary[index]
            when (val result = fetchSegments(host, bvid, cid)) {
                is SegmentFetchResult.Found -> {
                    preferredHostIndex = index
                    cacheResult(cacheKey, result.segments)
                    return result.segments
                }

                SegmentFetchResult.NotFound ->
                    logger.warn { "No sponsor segments endpoint at $host for $cacheKey" }

                is SegmentFetchResult.Failed ->
                    logger.warn { "Failed to fetch sponsor segments from $host: ${result.message}" }
            }
        }

        for (host in Endpoints.legacyFallback) {
            when (val result = fetchSegments(host, bvid, cid)) {
                is SegmentFetchResult.Found -> {
                    cacheResult(cacheKey, result.segments)
                    return result.segments
                }

                SegmentFetchResult.NotFound ->
                    logger.warn { "No legacy sponsor segments endpoint at $host for $cacheKey" }

                is SegmentFetchResult.Failed ->
                    logger.warn { "Failed to fetch legacy sponsor segments from $host: ${result.message}" }
            }
        }
        return emptyList()
    }

    /**
     * 提交一段社区标注。上游会根据字段生成稳定 UUID，因此网络失败后换镜像重试
     * 不会产生重复片段；409 表示相同片段已经存在，也按成功处理。
     */
    suspend fun submitSegment(
        bvid: String,
        cid: Long,
        start: Double,
        end: Double,
        category: SponsorSegmentCategory,
        userID: String,
        videoDuration: Double,
    ): SubmissionResult {
        if (!SponsorBlockConfig.SUBMISSION_AVAILABLE ||
            bvid.isBlank() || cid <= 0L || userID.length < 30 ||
            !start.isFinite() || !end.isFinite() || start < 0 || end <= start
        ) {
            return SubmissionResult.Failure("Invalid sponsor segment submission")
        }

        val payload = SubmissionRequest(
            videoID = bvid,
            cid = cid,
            userID = userID,
            videoDuration = videoDuration.takeIf { it.isFinite() && it >= 0 } ?: 0.0,
            userAgent = USER_AGENT,
            segments = listOf(
                SubmissionSegmentDto(
                    segment = listOf(start, end),
                    category = category.apiValue,
                )
            ),
        )
        val body = json.encodeToString(payload)
        val cacheKey = "$bvid:$cid"
        val startIndex = preferredHostIndex.coerceIn(0, Endpoints.primary.lastIndex)
        var lastMessage: String? = null

        for (offset in Endpoints.primary.indices) {
            val index = (startIndex + offset) % Endpoints.primary.size
            val host = Endpoints.primary[index]
            try {
                val response = client.post("$host/api/skipSegments") {
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
                when {
                    response.status.isSuccess() || response.status == HttpStatusCode.Conflict -> {
                        preferredHostIndex = index
                        cache.remove(cacheKey)
                        return SubmissionResult.Success
                    }

                    response.status == HttpStatusCode.NotFound ||
                        response.status == HttpStatusCode.TooManyRequests ||
                        response.status.value >= 500 -> {
                        lastMessage = response.bodyAsText().ifBlank { "HTTP ${response.status.value}" }
                        logger.warn { "Sponsor segment submission retry on $host: $lastMessage" }
                    }

                    else -> {
                        val message = response.bodyAsText().ifBlank { "HTTP ${response.status.value}" }
                        logger.warn { "Sponsor segment submission rejected by $host: HTTP ${response.status.value}" }
                        return SubmissionResult.Failure(message)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastMessage = e.message ?: e.javaClass.simpleName
                logger.warn(e) { "Failed to submit sponsor segment to $host" }
            }
        }
        return SubmissionResult.Failure(lastMessage ?: "无法连接空降助手")
    }

    private suspend fun fetchSegments(host: String, bvid: String, cid: Long): SegmentFetchResult = try {
        val response = client.get("$host/api/skipSegments") {
            parameter("videoID", bvid)
            parameter("cid", cid)
        }
        when {
            response.status == HttpStatusCode.NotFound -> SegmentFetchResult.NotFound
            !response.status.isSuccess() -> SegmentFetchResult.Failed("HTTP ${response.status.value}")
            else -> parseSegments(response.bodyAsText())
                ?.let { SegmentFetchResult.Found(it) }
                ?: SegmentFetchResult.Failed("Invalid JSON response")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SegmentFetchResult.Failed(e.message ?: e.javaClass.simpleName)
    }

    private fun cacheResult(cacheKey: String, segments: List<SponsorSegment>) {
        if (cache.size > 128) cache.clear()
        cache[cacheKey] = segments
    }

    /** 返回 null 表示响应不是合法 JSON；合法空数组返回空列表。 */
    internal fun parseSegments(body: String): List<SponsorSegment>? = runCatching {
        json.decodeFromString<List<SegmentDto>>(body)
    }.getOrNull()
        ?.asSequence()
        ?.filter { it.actionType == "skip" && it.category in sponsorCategories }
        ?.mapNotNull { dto ->
            val start = dto.segment.getOrNull(0) ?: return@mapNotNull null
            val end = dto.segment.getOrNull(1) ?: return@mapNotNull null
            if (end <= start) return@mapNotNull null
            SponsorSegment(
                start = start,
                end = end,
                category = dto.category,
            )
        }
        ?.sortedBy { it.start }
        ?.toList()

    private const val USER_AGENT = "myBV"
}
