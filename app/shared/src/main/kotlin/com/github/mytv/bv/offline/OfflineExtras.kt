package com.github.mytv.bv.offline

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.github.mytv.bv.network.SponsorBlockApi
import com.github.mytv.bv.player.danmaku.model.Danmaku
import com.github.mytv.bv.player.entity.SponsorSegment
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fWarn
import dev.aaa1115910.biliapi.entity.PlayData
import dev.aaa1115910.biliapi.entity.VolumeInfo
import dev.aaa1115910.biliapi.http.entity.video.ClipInfo
import dev.aaa1115910.biliapi.repositories.VideoPlayRepository
import dev.aaa1115910.biliapi.util.toBv
import dev.aaa1115910.bilisubtitle.SubtitleParser
import dev.aaa1115910.bilisubtitle.entity.SubtitleItem
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Single
import java.io.File

/** 跟视频一起存的东西，之后可以单独更新 */
enum class OfflineExtra { Danmaku, Subtitle, Segments, Cover }

/** 存下来的一条字幕轨，[file] 是同目录下的文件名 */
@Serializable
data class OfflineSubtitle(val id: Long, val lang: String, val name: String, val ai: Boolean, val file: String)

/** 播放时要用的附加信息：响度、片头片尾、空降片段 */
@Serializable
data class OfflineMeta(
    val volume: VolumeInfo? = null,
    val clips: List<ClipInfo> = emptyList(),
    val segments: List<OfflineSegment> = emptyList(),
)

@Serializable
data class OfflineSegment(val start: Double, val end: Double, val category: String = "")

/** 字段名取短，一集几万条弹幕时省一半体积 */
@Serializable
private data class OfflineDanmaku(
    @SerialName("t") val timeMs: Int,
    @SerialName("m") val type: Int,
    @SerialName("s") val size: Int,
    @SerialName("c") val color: Int,
    @SerialName("l") val level: Int,
    @SerialName("i") val id: Long,
    @SerialName("x") val text: String,
    /** 发送者标识，按用户屏蔽时要用 */
    @SerialName("h") val midHash: String = "",
)

@Single
class OfflineExtrasStore(private val videoPlayRepository: VideoPlayRepository) {
    companion object {
        const val COVER = "cover.jpg"
        private const val DANMAKU = "danmaku.json"
        private const val SUBTITLES = "subtitles.json"
        private const val META = "meta.json"
        private val logger = KotlinLogging.logger { }

        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            // 没测过响度的片源里是 NaN
            allowSpecialFloatingPointValues = true
        }
    }

    /**
     * 更新 [parts]，返回没更新成的。没更新成的保留原来的文件。
     *
     * @param playData 刚取到的播放数据；null 时不动响度和片头片尾
     */
    suspend fun update(
        item: OfflineItem,
        dir: File,
        parts: Set<OfflineExtra>,
        playData: PlayData? = null,
    ): Set<OfflineExtra> = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val failed = mutableSetOf<OfflineExtra>()
        for (part in parts) {
            try {
                when (part) {
                    OfflineExtra.Danmaku -> saveDanmaku(item, dir)
                    OfflineExtra.Subtitle -> saveSubtitles(item, dir)
                    OfflineExtra.Segments -> saveSegments(item, dir, playData)
                    OfflineExtra.Cover -> saveImage(item.cover, File(dir, COVER))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fWarn { "Save $part failed: [av=${item.aid}, cid=${item.cid}] $e" }
                failed += part
            }
        }
        failed
    }

    /** 响度和片头片尾随播放地址一起下发，取地址时顺手存 */
    fun savePlayMeta(dir: File, playData: PlayData) {
        runCatching {
            writeMeta(dir, readMeta(dir).copy(volume = playData.volume, clips = playData.clipInfoList.orEmpty()))
        }
    }

    private suspend fun saveDanmaku(item: OfflineItem, dir: File) {
        val list = videoPlayRepository.getDanmakuData(aid = item.aid, cid = item.cid, preferApiType = Prefs.apiType)
        val file = File(dir, DANMAKU)
        // 接口偶尔给空列表，不要拿它盖掉存好的
        if (list.isEmpty() && file.exists()) return
        write(file, json.encodeToString(list.map {
            OfflineDanmaku((it.time * 1000).toInt(), it.type, it.size, it.color, it.level, it.dmid, it.text, it.midHash.lowercase())
        }))
    }

    private suspend fun saveSubtitles(item: OfflineItem, dir: File) {
        val tracks = videoPlayRepository.getSubtitle(aid = item.aid, cid = item.cid, preferApiType = Prefs.apiType)
            .filter { it.url.isNotBlank() }
        val saved = tracks.mapIndexed { index, track ->
            val url = if (track.url.startsWith("//")) "https:${track.url}" else track.url
            val name = "subtitle-$index.json"
            write(File(dir, name), String(OfflineHttp.bytes(url)))
            OfflineSubtitle(track.id, track.lang, track.langDoc, track.lang.startsWith("ai-"), name)
        }
        if (saved.isEmpty() && loadSubtitles(dir).isNotEmpty()) return
        write(File(dir, SUBTITLES), json.encodeToString(saved))
    }

    private suspend fun saveSegments(item: OfflineItem, dir: File, playData: PlayData?) {
        if (playData != null) savePlayMeta(dir, playData)
        // 剧集没有空降片段，只有片头片尾
        if (item.epid != 0) return
        val segments = SponsorBlockApi.getSegments(item.aid.toBv(), item.cid)
            .map { OfflineSegment(it.start, it.end, it.category) }
        val meta = readMeta(dir)
        if (segments.isEmpty() && meta.segments.isNotEmpty()) return
        writeMeta(dir, meta.copy(segments = segments))
    }

    /** 存一张封面；地址带处理参数时原样取，否则取够用的宽度 */
    suspend fun saveImage(url: String, file: File) {
        if (url.isBlank()) return
        val bytes = OfflineHttp.bytes(if ('@' in url) url else "$url@800w.jpg")
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            val temp = File(file.path + ".tmp")
            temp.writeBytes(bytes)
            temp.renameTo(file)
        }
    }

    private fun readMeta(dir: File): OfflineMeta =
        runCatching { json.decodeFromString<OfflineMeta>(File(dir, META).readText()) }.getOrDefault(OfflineMeta())

    private fun writeMeta(dir: File, meta: OfflineMeta) = write(File(dir, META), json.encodeToString(meta))

    /** 先写临时文件再改名，写到一半断电也不会留下坏文件 */
    private fun write(file: File, text: String) {
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".tmp")
        temp.writeText(text)
        if (!temp.renameTo(file)) {
            file.delete()
            check(temp.renameTo(file)) { "rename ${file.name} failed" }
        }
    }

    // ---------- 播放时读取 ----------

    suspend fun loadDanmaku(dir: File): List<Danmaku> = withContext(Dispatchers.IO) {
        val saved = runCatching {
            json.decodeFromString<List<OfflineDanmaku>>(File(dir, DANMAKU).readText())
        }.getOrDefault(emptyList())
        saved.map {
            Danmaku(
                dmid = it.id,
                positionMs = it.timeMs,
                text = it.text,
                type = when (it.type) {
                    4 -> Danmaku.MODE_BOTTOM
                    5 -> Danmaku.MODE_TOP
                    7 -> Danmaku.MODE_ADVANCED
                    else -> Danmaku.MODE_SCROLL
                },
                textSize = it.size,
                color = Color(it.color).toArgb(),
                level = it.level,
                midHash = it.midHash,
            )
        }.sorted()
    }

    suspend fun loadSubtitles(dir: File): List<OfflineSubtitle> = withContext(Dispatchers.IO) {
        runCatching {
            json.decodeFromString<List<OfflineSubtitle>>(File(dir, SUBTITLES).readText())
        }.getOrDefault(emptyList())
    }

    suspend fun loadSubtitleItems(dir: File, track: OfflineSubtitle): List<SubtitleItem> = withContext(Dispatchers.IO) {
        runCatching { SubtitleParser.fromBccString(File(dir, track.file).readText()) }.getOrDefault(emptyList())
    }

    suspend fun loadMeta(dir: File): OfflineMeta = withContext(Dispatchers.IO) { readMeta(dir) }
}

fun OfflineSegment.toSponsorSegment() = SponsorSegment(start = start, end = end, category = category)
