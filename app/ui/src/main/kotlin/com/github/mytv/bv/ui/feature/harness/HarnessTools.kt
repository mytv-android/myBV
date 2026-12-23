package com.github.mytv.bv.ui.feature.harness

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavController
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.harness.HarnessAccess
import com.github.mytv.bv.harness.HarnessException
import com.github.mytv.bv.harness.HarnessOverlayState
import com.github.mytv.bv.harness.HarnessToolDefinition
import com.github.mytv.bv.harness.HarnessToolExecutor
import com.github.mytv.bv.harness.HarnessToolResult
import com.github.mytv.bv.harness.PlaybackSessionRegistry
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.ui.navigation.VideoRoute
import com.github.mytv.bv.util.CacheManager
import com.github.mytv.bv.util.CodecUtil
import com.github.mytv.bv.util.Prefs
import dev.aaa1115910.biliapi.entity.search.SearchItem
import dev.aaa1115910.biliapi.repositories.ChannelRepository
import dev.aaa1115910.biliapi.repositories.FavoriteLibraryRepository
import dev.aaa1115910.biliapi.repositories.HistoryRepository
import dev.aaa1115910.biliapi.repositories.SearchDuration
import dev.aaa1115910.biliapi.repositories.SearchQuery
import dev.aaa1115910.biliapi.repositories.SearchRepository
import dev.aaa1115910.biliapi.repositories.SearchType
import dev.aaa1115910.biliapi.repositories.SearchVideoSort
import dev.aaa1115910.biliapi.repositories.ToViewLibraryRepository
import dev.aaa1115910.biliapi.repositories.VideoDetailRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.koin.compose.koinInject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class HarnessTools(
    private val nav: NavController,
    private val searchRepository: SearchRepository,
    private val historyRepository: HistoryRepository,
    private val videoRepository: VideoDetailRepository,
    private val favorites: FavoriteLibraryRepository,
    private val toView: ToViewLibraryRepository,
    private val pureMode: PureModeRepository,
    channels: ChannelRepository,
) {
    private val settings = HarnessSettingsTools(channels)
    private val logs = HarnessLogTools()

    val definitions: List<HarnessToolDefinition> = listOf(
        tool("app.capabilities.list", "列出 myHarness 与 myBV 的真实能力、限制和入口规则。"),
        tool("settings.search", "按关键词搜索允许读取/修改的设置。", properties = { put("query", stringProp("可选关键词")) }),
        tool("settings.get", "读取白名单设置的当前值。", properties = { put("key", stringProp("settings.search 返回的 key")) }, required = listOf("key")),
        tool("settings.preview", "校验设置值并生成五分钟有效的差异预览；不写设置。", properties = {
            put("key", stringProp("设置 key")); put("value", buildJsonObject { put("description", "新值，类型须与 settings.search 一致") })
        }, required = listOf("key", "value")),
        tool("settings.apply", "执行一次已预览的设置修改。每次均需用户确认。", HarnessAccess.Write,
            properties = { put("previewId", stringProp("settings.preview 返回的一次性 ID")) }, required = listOf("previewId")),
        tool("settings.undo", "撤销一次已完成的设置修改。每次均需用户确认。", HarnessAccess.Write,
            properties = { put("undoId", stringProp("settings.apply 返回的一次性撤销 ID")) }, required = listOf("undoId")),
        tool("player.snapshot", "读取本机当前视频播放快照；无播放器时 active=false。"),
        tool("player.events.query", "读取当前进程最近的播放状态事件，最多 200 条。", properties = { put("limit", intProp("1～200")) }),
        tool("player.control", "控制当前视频：播放、暂停、进度、倍速、音量或已有清晰度。不会开启全屏。", HarnessAccess.Navigate, properties = {
            put("action", enumProp(listOf("play", "pause", "seek_to", "seek_by", "set_speed", "set_volume", "set_quality")))
            put("positionSeconds", numberProp("seek_to 的目标秒数")); put("deltaSeconds", numberProp("seek_by 的正/负秒数"))
            put("speed", numberProp("0.25～3.0")); put("volume", numberProp("0～1")); put("quality", intProp("snapshot.availableQuality 中的代码"))
        }, required = listOf("action")),
        tool("media.codecs.list", "列出设备 MediaCodec 能力，不包含密钥。", properties = { put("query", stringProp("按名称或 MIME 过滤")) }),
        tool("network.cdn.test", "仅对当前视频已有的候选 CDN 做小流量测速，返回 host 与吞吐，不返回签名 URL。", HarnessAccess.ActiveProbe),
        tool("logs.app.query", "读取已保存的手动/崩溃日志片段，分页、过滤并脱敏；不写文件。", HarnessAccess.SensitiveRead, properties = {
            put("file", stringProp("可选，availableFiles 中的文件名")); put("keyword", stringProp("可选")); put("level", enumProp(listOf("V", "D", "I", "W", "E", "A")))
            put("cursor", intProp("匹配行偏移")); put("limit", intProp("1～200"))
        }),
        tool("logs.logcat.capture", "抓取当前 logcat 到内存，按级别/Tag/关键词过滤并脱敏；不落盘。", HarnessAccess.SensitiveRead, properties = {
            put("tail", intProp("最多读取 2000 行")); put("limit", intProp("最多返回 300 行")); put("keyword", stringProp("可选"))
            put("level", enumProp(listOf("V", "D", "I", "W", "E", "A"))); put("tag", stringProp("可选")); put("pidOnly", boolProp("默认 true"))
        }),
        tool("history.query", "从 B 站服务端游标读取视频/番剧历史，纯净模式过滤由工具执行。", HarnessAccess.SensitiveRead, properties = {
            put("cursor", intProp("下一页游标，首页为 0")); put("limit", intProp("1～50")); put("days", intProp("最近天数，1～365")); put("keyword", stringProp("本页标题/UP 主过滤"))
        }),
        tool("history.aggregate", "拉取并聚合最近 N 天历史；进度估算不是实际观看时长。", HarnessAccess.SensitiveRead, properties = { put("days", intProp("1～30，默认 7")) }),
        tool("search.videos", "搜索 B 站视频，支持排序和时长过滤。", properties = {
            put("query", stringProp("搜索词")); put("page", intProp("页码，从 1 开始")); put("sort", enumProp(SearchVideoSort.entries.map { it.name }))
            put("duration", enumProp(SearchDuration.entries.map { it.name }))
        }, required = listOf("query")),
        tool("video.get", "读取一个视频的公开详情。", properties = { put("aid", intProp("av 号")) }, required = listOf("aid")),
        tool("video.open", "经确认后打开视频详情页，不直接进入全屏播放。", HarnessAccess.Navigate,
            properties = { put("aid", intProp("search.videos 返回的 avid")) }, required = listOf("aid")),
        tool("library.favorites.list", "读取自己的收藏夹或夹内视频，不提供任何修改操作。", HarnessAccess.SensitiveRead, properties = {
            put("folderId", intProp("0/缺省=收藏夹列表")); put("page", intProp("从 1 开始")); put("keyword", stringProp("夹内搜索"))
        }),
        tool("library.toview.list", "读取稍后再看列表，不提供添加、删除或清空。", HarnessAccess.SensitiveRead, properties = {
            put("page", intProp("从 1 开始")); put("keyword", stringProp("可选")); put("unfinishedOnly", boolProp("默认 false"))
        }),
        tool("storage.stats", "统计图片和更新包缓存大小。"),
        tool("storage.clear_cache", "清空图片和更新包缓存，不删除设置、历史或离线视频。", HarnessAccess.Write),
    )

    val executor = HarnessToolExecutor { name, args -> execute(name, args) }

    private suspend fun execute(name: String, args: JsonObject): HarnessToolResult {
        if (name.startsWith("settings.")) return settings.execute(name, args)
        if (name.startsWith("logs.")) return logs.execute(name, args)
        val result: JsonElement = when (name) {
            "app.capabilities.list" -> capabilities()
            "player.snapshot" -> playerSnapshot()
            "player.events.query" -> playerEvents(args)
            "player.control" -> playerControl(args)
            "media.codecs.list" -> codecs(args)
            "network.cdn.test" -> cdnTest()
            "history.query" -> historyQuery(args)
            "history.aggregate" -> historyAggregate(args)
            "search.videos" -> search(args)
            "video.get" -> videoGet(args)
            "video.open" -> videoOpen(args)
            "library.favorites.list" -> favoriteList(args)
            "library.toview.list" -> toViewList(args)
            "storage.stats" -> storageStats()
            "storage.clear_cache" -> clearCache()
            else -> throw HarnessException("未知工具 $name", "unknown_tool")
        }
        return HarnessToolResult(result.toString())
    }

    private fun capabilities() = buildJsonObject {
        put("name", "myHarness"); put("network", "本机直连用户配置的 LLM，无 myBV 中转服务器")
        put("agents", buildJsonArray { com.github.mytv.bv.harness.HarnessAgent.entries.forEach { add(JsonPrimitive(it.id)) } })
        put("capabilities", buildJsonArray {
            listOf(
                "搜索视频与读取公开详情", "确认后打开视频详情（不直接全屏）", "播放/暂停/seek/倍速/音量/已有清晰度",
                "读取当前播放快照和最近事件", "读取设备解码器与当前候选 CDN 测速", "读取应用日志和 logcat（脱敏、限长）",
                "白名单设置查询、差异预览、确认写入、读回验证与撤销", "服务端观看历史查询和按进度估算的聚合",
                "收藏夹与稍后再看只读查询", "图片与更新缓存统计/确认后清理",
            ).forEach { add(JsonPrimitive(it)) }
        })
        put("denied", "任意 Shell/HTTP/文件访问、账号写入、点赞投币关注、删除历史、读取任何 Cookie/token/API Key")
        put("entryVisibility", "我的固定入口始终可用；悬浮入口仅在非电视、端点已配置、允许页面且非全屏播放时显示")
        put("historyBoundary", "历史来自服务端，不是完整本地数据库；progress 是播放位置，不是真实观看时长")
    }

    private fun playerSnapshot() = buildJsonObject {
        val value = PlaybackSessionRegistry.snapshot.value
        put("active", value != null)
        if (value == null) return@buildJsonObject
        put("sessionId", value.sessionId); put("playing", value.playing)
        put("positionMs", value.positionMs); put("durationMs", value.durationMs); put("bufferedPercent", value.bufferedPercent)
        put("speed", value.speed); put("volume", value.volume); put("videoWidth", value.videoWidth); put("videoHeight", value.videoHeight)
        put("debugInfo", value.debugInfo); put("capturedAt", value.capturedAt)
        put("metadata", buildJsonObject {
            put("aid", value.metadata.aid); put("cid", value.metadata.cid); put("epid", value.metadata.epid)
            put("title", value.metadata.title); put("partTitle", value.metadata.partTitle); put("quality", value.metadata.quality)
            put("availableQuality", buildJsonArray { value.metadata.availableQuality.forEach { add(JsonPrimitive(it)) } })
            put("codec", value.metadata.codec); put("loadState", value.metadata.loadState)
            put("error", value.metadata.error); put("buffering", value.metadata.buffering)
        })
    }

    private fun playerEvents(args: JsonObject) = buildJsonObject {
        put("events", buildJsonArray {
            PlaybackSessionRegistry.recentEvents(args.int("limit", 50)).forEach { event ->
                add(buildJsonObject { put("at", event.at); put("type", event.type); put("detail", event.detail) })
            }
        })
    }

    private suspend fun playerControl(args: JsonObject): JsonObject {
        when (args.string("action")) {
            "play" -> PlaybackSessionRegistry.play()
            "pause" -> PlaybackSessionRegistry.pause()
            "seek_to" -> PlaybackSessionRegistry.seekTo((args.double("positionSeconds") * 1000).toLong())
            "seek_by" -> PlaybackSessionRegistry.seekBy((args.double("deltaSeconds") * 1000).toLong())
            "set_speed" -> PlaybackSessionRegistry.setSpeed(args.float("speed"))
            "set_volume" -> PlaybackSessionRegistry.setVolume(args.float("volume"))
            "set_quality" -> PlaybackSessionRegistry.setQuality(args.int("quality"))
            else -> throw HarnessException("未知播放操作", "invalid_action")
        }
        return buildJsonObject { put("controlled", true); put("snapshot", playerSnapshot()) }
    }

    private suspend fun codecs(args: JsonObject) = withContext(Dispatchers.IO) {
        val query = args.stringOr("query").lowercase()
        buildJsonObject {
            put("codecs", buildJsonArray {
                CodecUtil.parseCodecs().filter {
                    query.isEmpty() || it.name.contains(query, true) || it.mimeType.contains(query, true)
                }.take(100).forEach { codec ->
                    add(buildJsonObject {
                        put("name", codec.name); put("mimeType", codec.mimeType); put("type", codec.type.name)
                        put("mode", codec.mode.name); put("media", codec.media.name)
                        put("maxSupportedInstances", codec.maxSupportedInstances)
                    })
                }
            })
        }
    }

    private suspend fun cdnTest(): JsonObject {
        val measurements = PlaybackSessionRegistry.testCdn()
        return buildJsonObject {
        put("measurements", buildJsonArray {
            measurements.forEach {
                add(buildJsonObject { put("host", it.host); put("bytesPerSecond", it.bytesPerSecond); put("failed", it.bytesPerSecond == 0L) })
            }
        })
        put("note", "128KiB Range 小样本；0 为失败，不代表带宽为 0；不包含签名 URL")
        }
    }

    private suspend fun historyQuery(args: JsonObject) = withContext(Dispatchers.IO) {
        val cursor = args.long("cursor", 0L)
        val limit = args.int("limit", 30).coerceIn(1, 50)
        val days = args.int("days", 30).coerceIn(1, 365)
        val cutoff = System.currentTimeMillis() / 1000 - days * 86400L
        val keyword = args.stringOr("keyword")
        val data = historyRepository.getHistories(cursor, Prefs.apiType)
        val items = data.data.filter { item ->
            item.viewAt >= cutoff && pureMode.allowsVideo(item.authorMid.takeIf { item.type.name == "Archive" }) &&
                (keyword.isEmpty() || item.title.contains(keyword, true) || item.author.contains(keyword, true))
        }.take(limit)
        buildJsonObject {
            put("items", buildJsonArray { items.forEach { add(historyJson(it)) } })
            put("nextCursor", data.cursor.takeIf { it != 0L && it != cursor }?.let(::JsonPrimitive) ?: JsonNull)
            put("source", "B 站服务端；一页原始数据过滤后最多 $limit 条")
        }
    }

    private suspend fun historyAggregate(args: JsonObject) = withContext(Dispatchers.IO) {
        val days = args.int("days", 7).coerceIn(1, 30)
        val now = System.currentTimeMillis() / 1000
        val cutoff = now - days * 86400L
        val all = mutableListOf<dev.aaa1115910.biliapi.entity.user.HistoryItem>()
        var cursor = 0L
        var complete = false
        var pageCount = 0
        while (pageCount < 8) {
            val page = historyRepository.getHistories(cursor, Prefs.apiType)
            pageCount++
            all += page.data.filter { pureMode.allowsVideo(it.authorMid.takeIf { mid -> it.type.name == "Archive" }) }
            if (page.cursor == 0L || page.cursor == cursor || page.data.any { it.viewAt < cutoff }) {
                complete = page.cursor == 0L || page.data.any { it.viewAt < cutoff }
                break
            }
            cursor = page.cursor
        }
        val relevant = all.filter { it.viewAt >= cutoff }
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val groups = relevant.groupBy { dateFormat.format(Date(it.viewAt * 1000)) }
        buildJsonObject {
            put("days", days); put("entries", relevant.size); put("complete", complete)
            put("daily", buildJsonArray {
                groups.toSortedMap().forEach { (day, items) ->
                    add(buildJsonObject {
                        put("date", day); put("count", items.size)
                        put("estimatedSeconds", items.sumOf { estimatedSeconds(it.progress, it.duration) })
                        put("finished", items.count { it.progress == -1 })
                    })
                }
            })
            put("note", "按每条记录的最后播放进度估算，不是实际观看时长；重复观看无法从该接口还原")
            put("maxPages", 8)
        }
    }

    private suspend fun search(args: JsonObject) = withContext(Dispatchers.IO) {
        val query = args.string("query")
        require(query.length <= 100) { "搜索词过长" }
        val sort = enumArg<SearchVideoSort>(args.stringOr("sort", "Default"))
        val duration = enumArg<SearchDuration>(args.stringOr("duration", "All"))
        val page = args.int("page", 1).coerceAtLeast(1)
        val result = searchRepository.search(
            SearchQuery(keyword = query, type = SearchType.Video, videoSort = sort, duration = duration),
            dev.aaa1115910.biliapi.repositories.SearchCursor(webPage = page), Prefs.apiType,
        )
        buildJsonObject {
            put("items", buildJsonArray {
                result.items.filterIsInstance<SearchItem.Video>().filter { pureMode.allowsVideo(it.authorMid) }.forEach { video ->
                    add(buildJsonObject {
                        put("avid", video.aid); put("title", video.title); put("author", video.author)
                        put("authorMid", video.authorMid); put("durationSeconds", video.duration)
                        put("play", video.play); put("danmaku", video.danmaku); put("publishedAt", video.pubTime)
                        put("cover", video.cover)
                    })
                }
            })
            put("total", result.total); put("nextPage", result.next?.webPage)
        }
    }

    private suspend fun videoGet(args: JsonObject) = withContext(Dispatchers.IO) {
        val detail = videoRepository.getVideoDetail(args.long("aid"), Prefs.apiType)
        pureMode.blockReason(detail)?.let { throw HarnessException(it, "pure_mode_blocked") }
        buildJsonObject {
            put("aid", detail.aid); put("bvid", detail.bvid); put("cid", detail.cid); put("title", detail.title)
            put("description", detail.description.take(4_000)); put("author", detail.author.name); put("authorMid", detail.author.mid)
            put("cover", detail.cover); put("publishedAt", detail.publishDate.time / 1000)
            put("redirectToEp", detail.redirectToEp); put("epid", detail.epid)
            put("pages", buildJsonArray { detail.pages.take(100).forEach { page ->
                add(buildJsonObject { put("cid", page.cid); put("title", page.title); put("durationSeconds", page.duration) })
            } })
        }
    }

    private suspend fun videoOpen(args: JsonObject): JsonObject {
        val aid = args.long("aid")
        pureMode.requireVideoAllowed(aid)
        withContext(Dispatchers.Main) {
            HarnessOverlayState.open.value = false
            nav.navigate(VideoRoute(aid))
        }
        return buildJsonObject { put("opened", true); put("aid", aid); put("destination", "视频详情，不是全屏播放器") }
    }

    private suspend fun favoriteList(args: JsonObject) = withContext(Dispatchers.IO) {
        val folderId = args.long("folderId", 0)
        if (folderId == 0L) {
            buildJsonObject {
                put("folders", buildJsonArray { favorites.getFolders().forEach { folder ->
                    add(buildJsonObject { put("id", folder.id); put("title", folder.title); put("count", folder.count); put("private", folder.isPrivate) })
                } })
            }
        } else {
            val page = favorites.getResources(folderId, args.int("page", 1).coerceAtLeast(1), args.stringOr("keyword"))
            buildJsonObject {
                put("items", buildJsonArray { page.items.filter {
                    !it.invalid && pureMode.allowsVideo(it.authorMid.takeIf { mid -> it.kind.name == "Video" })
                }.forEach { item ->
                    add(buildJsonObject { put("id", item.id); put("cid", item.cid); put("kind", item.kind.name); put("title", item.title); put("author", item.author); put("durationSeconds", item.duration) })
                } })
                put("hasMore", page.hasMore); put("skippedByService", page.skipped)
            }
        }
    }

    private suspend fun toViewList(args: JsonObject) = withContext(Dispatchers.IO) {
        val page = toView.getPage(args.int("page", 1).coerceAtLeast(1), args.stringOr("keyword"), args.boolean("unfinishedOnly", false), false)
        buildJsonObject {
            put("items", buildJsonArray { page.items.filter {
                !it.invalid && pureMode.allowsVideo(it.authorMid.takeIf { mid -> !it.isPgc })
            }.forEach { item ->
                add(buildJsonObject { put("aid", item.aid); put("cid", item.cid); put("title", item.title); put("author", item.author); put("durationSeconds", item.duration); put("progressSeconds", item.progress); put("isPgc", item.isPgc); put("epId", item.epId) })
            } })
            put("total", page.total); put("hasMore", page.hasMore)
        }
    }

    private suspend fun storageStats() = withContext(Dispatchers.IO) {
        buildJsonObject {
            put("cacheBytes", CacheManager(BVApp.context).cacheSize())
            put("scope", "仅图片与更新包缓存，不含离线视频、日志或会话")
        }
    }

    private suspend fun clearCache() = withContext(Dispatchers.IO) {
        val manager = CacheManager(BVApp.context)
        val before = manager.cacheSize()
        manager.clearAll()
        val after = manager.cacheSize()
        buildJsonObject { put("beforeBytes", before); put("afterBytes", after); put("freedBytes", before - after) }
    }

    private fun historyJson(item: dev.aaa1115910.biliapi.entity.user.HistoryItem) = buildJsonObject {
        put("aid", item.oid); put("bvid", item.bvid); put("cid", item.cid); put("epid", item.epid)
        put("title", item.title); put("author", item.author); put("viewAt", item.viewAt)
        put("durationSeconds", item.duration); put("progressSeconds", item.progress); put("type", item.type.name)
        put("estimatedSeconds", estimatedSeconds(item.progress, item.duration))
    }

    private fun estimatedSeconds(progress: Int, duration: Int): Int = when {
        progress == -1 -> duration
        progress > 0 && duration > 0 -> progress.coerceAtMost(duration)
        else -> 0
    }

    private inline fun <reified T : Enum<T>> enumArg(value: String): T = enumValues<T>().firstOrNull { it.name.equals(value, true) }
        ?: throw HarnessException("可选值：${enumValues<T>().joinToString { it.name }}", "invalid_enum")
}

@Composable
internal fun rememberHarnessTools(nav: NavController): HarnessTools {
    val search: SearchRepository = koinInject()
    val history: HistoryRepository = koinInject()
    val videos: VideoDetailRepository = koinInject()
    val favorites: FavoriteLibraryRepository = koinInject()
    val toView: ToViewLibraryRepository = koinInject()
    val pureMode: PureModeRepository = koinInject()
    val channels: ChannelRepository = koinInject()
    return remember(nav, search, history, videos, favorites, toView, pureMode, channels) {
        HarnessTools(nav, search, history, videos, favorites, toView, pureMode, channels)
    }
}

private fun tool(
    name: String, description: String, access: HarnessAccess = HarnessAccess.Public,
    properties: JsonObjectBuilder.() -> Unit = {}, required: List<String> = emptyList(),
) = HarnessToolDefinition(name, description, buildJsonObject {
    put("type", "object"); put("properties", buildJsonObject(properties)); put("additionalProperties", false)
    if (required.isNotEmpty()) put("required", JsonArray(required.map { JsonPrimitive(it) }))
}, access)

private fun stringProp(description: String) = buildJsonObject { put("type", "string"); put("description", description) }
private fun intProp(description: String) = buildJsonObject { put("type", "integer"); put("description", description) }
private fun numberProp(description: String) = buildJsonObject { put("type", "number"); put("description", description) }
private fun boolProp(description: String) = buildJsonObject { put("type", "boolean"); put("description", description) }
private fun enumProp(values: List<String>) = buildJsonObject { put("type", "string"); put("enum", JsonArray(values.map { JsonPrimitive(it) })) }

private fun JsonObject.string(key: String): String = this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    ?: throw HarnessException("缺少参数 $key", "invalid_arguments")
private fun JsonObject.stringOr(key: String, default: String = "") = this[key]?.jsonPrimitive?.contentOrNull ?: default
private fun JsonObject.int(key: String): Int = this[key]?.jsonPrimitive?.intOrNull ?: throw HarnessException("$key 需要整数")
private fun JsonObject.int(key: String, default: Int): Int = this[key]?.jsonPrimitive?.intOrNull ?: default
private fun JsonObject.long(key: String): Long = this[key]?.jsonPrimitive?.longOrNull ?: throw HarnessException("$key 需要整数")
private fun JsonObject.long(key: String, default: Long): Long = this[key]?.jsonPrimitive?.longOrNull ?: default
private fun JsonObject.double(key: String): Double = this[key]?.jsonPrimitive?.content?.toDoubleOrNull() ?: throw HarnessException("$key 需要数字")
private fun JsonObject.float(key: String): Float = this[key]?.jsonPrimitive?.floatOrNull ?: throw HarnessException("$key 需要数字")
private fun JsonObject.boolean(key: String, default: Boolean): Boolean = this[key]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: default
