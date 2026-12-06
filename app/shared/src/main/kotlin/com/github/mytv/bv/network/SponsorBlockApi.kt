package com.github.mytv.bv.network

import com.github.mytv.bv.player.entity.SponsorSegment
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.BrowserUserAgent
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * 空降助手公开接口，指向接替原 BilibiliSponsorBlock 的「小电视空降助手」。
 *
 * 只拉取网友标注的 sponsor/selfpromo 两类片段；请求不携带任何 B 站 cookie，
 * 主站不可用时按顺序切换到镜像，全部失败或 404 都返回空列表，不影响正常播放。
 */
object SponsorBlockApi {
    private val logger = KotlinLogging.logger("SponsorBlockApi")

    /** 小电视空降助手主站与镜像；顺序即默认优先级。 */
    private val hosts = listOf(
        "https://bsb.prts.cc",
        "https://bsb.mugendaimewtype.com",
        "https://bsb.nkbe.top",
    )
    private val sponsorCategories = setOf("sponsor", "selfpromo")

    /** 上次成功的线路索引，后续请求优先走它，避免每次都先等失效线路超时。 */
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

    suspend fun getSegments(bvid: String, cid: Long): List<SponsorSegment> {
        if (!SponsorBlockConfig.AVAILABLE || bvid.isBlank() || cid <= 0L) return emptyList()
        val cacheKey = "$bvid:$cid"
        cache[cacheKey]?.let { return it }

        // 从上一次成功的线路开始轮转，其余线路作为故障转移。
        val start = preferredHostIndex.coerceIn(0, hosts.lastIndex)
        for (offset in hosts.indices) {
            val index = (start + offset) % hosts.size
            val host = hosts[index]
            try {
                val response = client.get("$host/api/skipSegments") {
                    parameter("videoID", bvid)
                    parameter("cid", cid)
                }
                if (response.status == HttpStatusCode.NotFound) {
                    preferredHostIndex = index
                    cache[cacheKey] = emptyList()
                    return emptyList()
                }
                if (!response.status.isSuccess()) {
                    logger.warn { "Empty sponsor segments for $cacheKey: ${response.status}" }
                    continue
                }
                val segments = parseSegments(response.bodyAsText())
                preferredHostIndex = index
                if (cache.size > 128) cache.clear()
                cache[cacheKey] = segments
                return segments
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(e) { "Failed to fetch sponsor segments from $host" }
            }
        }
        return emptyList()
    }

    private fun parseSegments(body: String): List<SponsorSegment> = runCatching {
        json.decodeFromString<List<SegmentDto>>(body)
    }.getOrDefault(emptyList())
        .asSequence()
        .filter { it.actionType == "skip" && it.category in sponsorCategories }
        .mapNotNull { dto ->
            val start = dto.segment.getOrNull(0) ?: return@mapNotNull null
            val end = dto.segment.getOrNull(1) ?: return@mapNotNull null
            if (end <= start) return@mapNotNull null
            SponsorSegment(
                start = start,
                end = end,
                category = dto.category,
            )
        }
        .sortedBy { it.start }
        .toList()
}
