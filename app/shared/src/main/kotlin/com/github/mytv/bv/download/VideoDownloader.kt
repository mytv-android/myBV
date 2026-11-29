package com.github.mytv.bv.download

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.github.mytv.bv.R
import com.github.mytv.bv.entity.proxy.ProxyArea
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.repository.PlayUrlResolver
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fException
import com.github.mytv.bv.util.fInfo
import dev.aaa1115910.biliapi.entity.ApiType
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single
import java.io.IOException

/** 系统「下载」目录下的子目录 */
const val VIDEO_DOWNLOAD_SUB_DIR = "myBV"

/**
 * 文件名限长（按码点计）。
 * 不能只按 255 字节算：CJK 一个字符占 3 字节，60 个汉字已经是 180 字节，再算上扩展名和
 * 部分文件系统（FAT32 / OTG）更短的 255 **字符** 上限，取 60 两头都安全。
 */
private const val MAX_FILE_NAME_LENGTH = 60

/**
 * 文件系统非法的字符（`\ / : * ? " < > |`）加控制字符。
 * Kotlin 字符串里的 `\\u0000` 落到正则里就是 Java 正则的 `\u0000`，正好按码点匹配。
 */
private val INVALID_FILE_NAME_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]")

/**
 * 把当前在播的视频交给系统 DownloadManager 下载。
 *
 * 为什么不自己写 HTTP 下载：系统 DownloadManager 自带断点续传、失败重试、网络/电量策略处理和
 * 常驻通知，这些自己实现既重复又会在切后台时被系统杀掉；本类只负责解析出 CDN 地址并入队。
 *
 * 必须知道的两件事：
 * - B 站的 DASH 流音视频是分离的，一次下载会入队**两个文件**：`<片名> [清晰度].mp4`（只有画面）
 *   和 `<片名> 音频.m4a`（音轨）。播放器不会自动把它们合起来，要得到有声的成品得用外部工具合并。
 * - 接口下发的 CDN 地址带有效期，所以解析后要马上入队，不要攒着。
 */
@Single
class VideoDownloader(
    private val playUrlResolver: PlayUrlResolver
) {
    private val logger = KotlinLogging.logger { }

    /**
     * 待下载的视频
     *
     * @param epid 剧集 epid，非 null 且非 0 时按 PGC（番剧、影视）请求
     * @param title 稿件标题
     * @param partTitle 分 P 标题，与 [title] 相同时不重复出现在文件名里
     * @param quality 期望清晰度，片源没有时自动回退到不高于它的最高档
     * @param proxyArea 播放时用的区域，港台番剧必须跟着传，否则解析到大陆 CDN 会 403
     */
    data class Request(
        val aid: Long,
        val cid: Long,
        val epid: Int? = null,
        val title: String,
        val partTitle: String = "",
        val quality: Resolution,
        val proxyArea: ProxyArea = ProxyArea.MainLand,
    )

    /**
     * 入队结果：[Started] 只表示已交给系统下载，不代表下载完成
     */
    sealed interface Result {
        /**
         * @param files 入队的文件个数（1 = 只有视频流，2 = 视频 + 音频）
         */
        data class Started(val files: Int) : Result

        data class Failed(val message: String) : Result
    }

    /**
     * 解析播放地址并把音视频入队到系统下载。
     *
     * 除协程取消外的一切失败都会变成 [Result.Failed]，不抛给调用方。
     */
    suspend fun download(context: Context, request: Request): Result =
        withContext(Dispatchers.IO) {
            try {
                val epid = request.epid?.takeIf { it != 0 }
                val playData = playUrlResolver.fetchPlayData(
                    aid = request.aid,
                    cid = request.cid,
                    epid = epid ?: 0,
                    isPgc = epid != null,
                    proxyArea = request.proxyArea
                )

                // 未购买的付费 / 充电视频只有试看片段，不拦截就会把 3 分钟当成全片存下来
                if (playData.needPay) {
                    logger.fInfo { "Download needs pay: [av=${request.aid}, cid=${request.cid}]" }
                    return@withContext Result.Failed("该视频需要购买")
                }

                val qualities = playUrlResolver.getAvailableQualities(playData)
                if (qualities.isEmpty()) {
                    logger.fInfo { "No stream to download: [av=${request.aid}, cid=${request.cid}]" }
                    return@withContext Result.Failed("没有可下载的流")
                }
                // 当前清晰度片源里有时按它下载，否则退到不高于期望清晰度的最高档
                val quality = if (request.quality in qualities) {
                    request.quality
                } else {
                    playUrlResolver.selectQuality(available = qualities, preferred = request.quality)
                }
                val audio = playUrlResolver.selectAudio(
                    available = playUrlResolver.getAvailableAudios(playData)
                )
                val codecSelection = playUrlResolver.selectCodec(playData = playData, quality = quality)
                val streams = playUrlResolver.selectStreams(
                    playData = playData,
                    qn = quality.code,
                    codec = codecSelection.selected,
                    audio = audio,
                    apiType = Prefs.apiType,
                    proxyArea = request.proxyArea
                )

                val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                    ?: return@withContext Result.Failed("系统下载服务不可用")

                val baseName = buildBaseName(context, request, quality)
                val videoId = enqueue(
                    manager = manager,
                    context = context,
                    url = streams.videoUrl,
                    fileName = uniqueFileName(context, "$baseName.mp4"),
                    description = "视频"
                )
                // App 播放源可能只下发视频流，此时只入队一个文件。
                // 音频入队失败不推翻已经成功的视频：用户至少拿到了画面，而不是一句「启动失败」
                val audioId = streams.audioUrl?.let { url ->
                    runCatching {
                        enqueue(
                            manager = manager,
                            context = context,
                            url = url,
                            fileName = uniqueFileName(context, "$baseName 音频.m4a"),
                            description = "音频"
                        )
                    }.onFailure {
                        logger.fException(it) { "Enqueue audio failed: [av=${request.aid}, cid=${request.cid}]" }
                    }.getOrNull()
                }
                val files = if (audioId == null) 1 else 2
                logger.fInfo { "Download enqueued: [av=${request.aid}, cid=${request.cid}, videoId=$videoId, audioId=$audioId, files=$files]" }
                Result.Started(files)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fException(e) { "Download failed: [av=${request.aid}, cid=${request.cid}]" }
                Result.Failed(e.localizedMessage ?: e::class.simpleName ?: "下载失败")
            }
        }

    /**
     * 下载文件名：标题（多 P 时追加分 P 标题）+ 清晰度，再清洗文件系统非法字符并限长
     */
    private fun buildBaseName(context: Context, request: Request, quality: Resolution): String {
        val rawName = buildString {
            append(request.title)
            if (request.partTitle.isNotEmpty() && request.partTitle != request.title) {
                append(" ${request.partTitle}")
            }
            append(" [${quality.getShortDisplayName(context)}]")
        }
        val cleanedName = INVALID_FILE_NAME_CHARS.replace(rawName, "_")
            .trim()
            .takeCodePoints(MAX_FILE_NAME_LENGTH)
            .trimEnd()
        // 标题全是非法字符时清洗结果会为空，退回用 av 号，至少文件名唯一可辨
        return cleanedName.ifEmpty { "av${request.aid}" }
    }

    /**
     * 按码点截断。[String.take] 按 char 计，会把 emoji 的高低代理对切成两半，
     * 落盘成替换字符；上限见 [MAX_FILE_NAME_LENGTH]。
     */
    private fun String.takeCodePoints(limit: Int): String {
        if (codePointCount(0, length) <= limit) {
            return this
        }
        val builder = StringBuilder()
        var index = 0
        var taken = 0
        while (taken < limit && index < length) {
            val codePoint = codePointAt(index)
            builder.appendCodePoint(codePoint)
            index += Character.charCount(codePoint)
            taken++
        }
        return builder.toString()
    }

    /**
     * 同名文件会让系统下载以「文件已存在」失败（Android 10+ 起公共目录由 MediaStore 管理），
     * 重下同一集同一清晰度必然踩到，而且失败信息很隐晦。入队前查一次，撞名就加序号。
     *
     * Android 9 及以下没有分区存储，DownloadManager 自己就会覆盖旧文件，不用查。
     */
    private fun uniqueFileName(context: Context, fileName: String): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return fileName
        val resolver = context.contentResolver
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$VIDEO_DOWNLOAD_SUB_DIR/"
        var candidate = fileName
        var attempt = 1
        while (attempt <= 50) {
            val exists = runCatching {
                resolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
                    arrayOf(candidate, relativePath),
                    null
                )?.use { it.count > 0 } ?: false
            }.getOrDefault(false)
            if (!exists) return candidate
            candidate = withOrdinalSuffix(fileName, attempt)
            attempt++
        }
        return candidate
    }

    /** `a.mp4` → `a (1).mp4`；没有扩展名就追加在后面。 */
    private fun withOrdinalSuffix(fileName: String, ordinal: Int): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) {
            "${fileName.substring(0, dot)} ($ordinal)${fileName.substring(dot)}"
        } else {
            "$fileName ($ordinal)"
        }
    }

    /**
     * 下载用的 UA：与用户设置的播放接口保持一致，否则 CDN 会按来源拒绝请求
     */
    private fun userAgent(context: Context): String = when (Prefs.apiType) {
        ApiType.Web -> context.getString(R.string.video_player_user_agent_http)
        ApiType.App -> context.getString(R.string.video_player_user_agent_client)
    }

    /**
     * 下载用的请求头，逐字对齐播放器（见 `PlayerSupport.createVideoPlayer` 的 `VideoPlayerOptions`）。
     *
     * 实测（2026-11，UGC 视频流与音频流各取一条 DASH 地址）：
     * - 不带请求头 → 403；只带 UA → 403；只带 Referer → 403；**UA + Referer 同时带 → 200**；
     * - 再带上 `SESSDATA` Cookie 结果不变，说明 CDN 这一跳只校验证书式的 UA / Referer，
     *   不认登录态（登录态只在 playurl 接口那一跳有用，用来换取高清晰度）。
     * 所以这里**不转发 Cookie**：把用户的 SESSDATA 写进 DownloadManager 的系统数据库
     * （重启后仍存在）换不来任何好处，纯属扩大泄露面。
     *
     * Referer 只在 Web 接口下带：App 接口的播放器同样不带（`referer = null`），
     * 多发一个来源头对已按 App 侧规则签名的地址没有意义，对齐即可。
     */
    private fun requestHeaders(context: Context): Map<String, String> {
        val headers = mutableMapOf("User-Agent" to userAgent(context))
        if (Prefs.apiType == ApiType.Web) {
            headers["Referer"] = context.getString(R.string.video_player_referer)
        }
        return headers
    }

    /**
     * 入队单个文件，返回系统分配的下载 id；入队被拒时抛异常，由调用方决定是否整体失败
     *
     * 注意：往公共「下载」目录写文件在 Android 9 及以下需要 WRITE_EXTERNAL_STORAGE 权限，
     * 该权限尚未在清单里声明，低版本系统上下载会以失败告终。
     */
    private fun enqueue(
        manager: DownloadManager,
        context: Context,
        url: String,
        fileName: String,
        description: String
    ): Long {
        val downloadRequest = DownloadManager.Request(Uri.parse(url)).apply {
            setTitle(fileName)
            setDescription(description)
            requestHeaders(context).forEach { (name, value) -> addRequestHeader(name, value) }
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setAllowedOverMetered(true)
            // 漫游流量按 MB 计价，4K / Hi-Res 一集上 GB，不替用户做这个决定
            setAllowedOverRoaming(false)
            setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS,
                "$VIDEO_DOWNLOAD_SUB_DIR/$fileName"
            )
        }
        val id = manager.enqueue(downloadRequest)
        // 无空间 / 数据库行数超限时返回 -1，不抛异常；不看返回值就会「toast 成功但什么都没下」
        if (id == -1L) throw IOException("系统下载拒绝入队：$fileName")
        return id
    }
}
