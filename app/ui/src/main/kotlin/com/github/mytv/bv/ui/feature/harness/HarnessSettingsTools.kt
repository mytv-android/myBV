package com.github.mytv.bv.ui.feature.harness

import com.github.mytv.bv.BVApp
import com.github.mytv.bv.backup.BackupKeys
import com.github.mytv.bv.harness.HarnessException
import com.github.mytv.bv.harness.HarnessToolResult
import com.github.mytv.bv.player.PlayerHttpClient
import com.github.mytv.bv.player.entity.Audio
import com.github.mytv.bv.player.entity.PlayMode
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.player.entity.VideoCodec
import com.github.mytv.bv.ui.PreferenceWrites
import com.github.mytv.bv.util.CacheManager
import com.github.mytv.bv.util.Prefs
import dev.aaa1115910.biliapi.http.util.BiliAppConf
import dev.aaa1115910.biliapi.repositories.ChannelRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal class HarnessSettingsTools(private val channels: ChannelRepository) {
    private class Descriptor(
        val key: String,
        val storageKey: String,
        val title: String,
        val type: String,
        val effect: String,
        val writable: Boolean = true,
        val options: List<String> = emptyList(),
        val read: () -> JsonElement,
        val coerce: (JsonElement) -> JsonElement,
        val write: (JsonElement) -> Unit,
    )

    private data class Pending(
        val descriptor: Descriptor,
        val old: JsonElement,
        val new: JsonElement,
        val expiresAt: Long,
    )

    private val pending = ConcurrentHashMap<String, Pending>()
    private val undoEntries = ConcurrentHashMap<String, Pair<Descriptor, JsonElement>>()

    private fun boolean(
        key: String, storageKey: String, title: String, effect: String = "立即生效",
        read: () -> Boolean, write: (Boolean) -> Unit,
    ) = Descriptor(
        key, storageKey, title, "boolean", effect,
        read = { JsonPrimitive(read()) },
        coerce = {
            JsonPrimitive(it.jsonPrimitive.content.toBooleanStrictOrNull()
                ?: throw HarnessException("${title}需要 true/false", "invalid_value"))
        },
        write = { write(it.jsonPrimitive.content.toBooleanStrict()) },
    )

    private fun floating(
        key: String, storageKey: String, title: String, range: ClosedFloatingPointRange<Float>,
        read: () -> Float, write: (Float) -> Unit,
    ) = Descriptor(
        key, storageKey, title, "number", "新播放或新页面生效",
        read = { JsonPrimitive(read()) },
        coerce = {
            val value = it.jsonPrimitive.content.toFloatOrNull() ?: throw HarnessException("${title}需要数字")
            require(value in range) { "${title}须在 $range 之间" }
            JsonPrimitive(value)
        },
        write = { write(it.jsonPrimitive.content.toFloat()) },
    )

    private fun choice(
        key: String, storageKey: String, title: String, values: List<String>,
        read: () -> String, write: (String) -> Unit,
    ) = Descriptor(
        key, storageKey, title, "enum", "新播放或新页面生效", options = values,
        read = { JsonPrimitive(read()) },
        coerce = {
            val value = it.jsonPrimitive.contentOrNull ?: throw HarnessException("${title}需要字符串")
            require(value in values) { "${title}可选值：${values.joinToString()}" }
            JsonPrimitive(value)
        },
        write = { write(it.jsonPrimitive.content) },
    )

    private val descriptors = listOf(
        Descriptor(
            "play.default_quality", "dq", "默认清晰度", "integer_or_enum", "新播放生效",
            options = Resolution.entries.map { it.name },
            read = { JsonPrimitive(Prefs.defaultQuality.name) },
            coerce = { value ->
                val text = value.jsonPrimitive.content
                val resolution = text.toIntOrNull()?.let { code -> Resolution.entries.firstOrNull { it.code == code } }
                    ?: Resolution.entries.firstOrNull { it.name.equals(text, true) }
                    ?: throw HarnessException("未知清晰度，可用 ${Resolution.entries.joinToString { it.name }}")
                JsonPrimitive(resolution.name)
            },
            write = { value -> Prefs.defaultQuality = Resolution.valueOf(value.jsonPrimitive.content) },
        ),
        choice("play.default_codec", "dvc", "默认视频编码", VideoCodec.entries.map { it.name },
            { Prefs.defaultVideoCodec.name }, { Prefs.defaultVideoCodec = VideoCodec.valueOf(it) }),
        choice("play.default_audio", "da", "默认音频", Audio.entries.map { it.name },
            { Prefs.defaultAudio.name }, { Prefs.defaultAudio = Audio.valueOf(it) }),
        choice("play.default_mode", "play_mode", "默认连播方式", PlayMode.entries.map { it.name },
            { Prefs.defaultPlayMode.name }, { Prefs.defaultPlayMode = PlayMode.valueOf(it) }),
        floating("play.default_speed", "dps", "默认倍速", 0.25f..3f,
            { Prefs.defaultPlaySpeed }, { Prefs.defaultPlaySpeed = it }),
        floating("play.volume", "player_volume", "播放器音量", 0f..1f,
            { Prefs.playerVolume }, { Prefs.playerVolume = it }),
        boolean("danmaku.enabled", "dde", "默认开启弹幕", read = { Prefs.defaultDanmakuEnabled },
            write = { Prefs.defaultDanmakuEnabled = it }),
        boolean("network.prefer_official_cdn", "prefer_official_cdn", "优先官方 CDN",
            read = { Prefs.preferOfficialCdn }, write = { Prefs.preferOfficialCdn = it }),
        boolean("network.auto_select_cdn", "auto_select_cdn", "起播自动测速选 CDN",
            read = { Prefs.autoSelectCdn }, write = { Prefs.autoSelectCdn = it }),
        boolean("network.cdn_failover", "enable_cdn_failover", "播放失败自动切换 CDN",
            read = { Prefs.enableCdnFailover }, write = { Prefs.enableCdnFailover = it }),
        boolean("network.ipv4_only", "ipv4_only", "仅使用 IPv4", read = { Prefs.ipv4Only }, write = {
            BiliAppConf.ipv4Only = it
            PlayerHttpClient.ipv4Only = it
            Prefs.ipv4Only = it
            runCatching {
                channels.initDefaultChannel(Prefs.accessToken, Prefs.buvid, Prefs.uid.takeIf { uid -> uid != 0L })
            }
        }),
        boolean("network.proxy_enabled", "enable_proxy", "启用网络代理", read = { Prefs.enableProxy }, write = {
            Prefs.enableProxy = it
            if (it) BVApp.instance?.initProxy()
        }),
        boolean("privacy.disable_recommendations", "disable_rcmd", "关闭个性化推荐", read = { Prefs.disableRcmd }, write = {
            Prefs.disableRcmd = it
            BVApp.instance?.refreshCustomParams()
        }),
        Descriptor(
            "storage.cache_threshold_mb", "cache_threshold", "缓存阈值（MB）", "integer", "写入后按现有自动清理规则检查",
            read = { JsonPrimitive(Prefs.cacheThreshold) },
            coerce = {
                val value = it.jsonPrimitive.content.toIntOrNull() ?: throw HarnessException("缓存阈值需要整数")
                require(value in 0..10240) { "缓存阈值须在 0～10240 MB 之间" }
                JsonPrimitive(value)
            },
            write = {
                Prefs.cacheThreshold = it.jsonPrimitive.content.toInt()
                CacheManager(BVApp.context).checkCache()
            },
        ),
        Descriptor(
            "play.background_audio", "background_audio", "后台听", "boolean", "只读：开启涉及通知权限和画中画互斥", writable = false,
            read = { JsonPrimitive(Prefs.backgroundAudio) }, coerce = { it }, write = {},
        ),
        Descriptor(
            "play.auto_pip", "auto_picture_in_picture", "自动画中画", "boolean", "只读：修改需处理后台听互斥", writable = false,
            read = { JsonPrimitive(Prefs.autoPictureInPicture) }, coerce = { it }, write = {},
        ),
    ).onEach { require(BackupKeys.isSetting(it.storageKey)) { "Unsafe harness setting ${it.storageKey}" } }

    suspend fun execute(name: String, args: JsonObject): HarnessToolResult = when (name) {
        "settings.search" -> result(search(args["query"]?.jsonPrimitive?.contentOrNull.orEmpty()))
        "settings.get" -> result(get(requiredKey(args)))
        "settings.preview" -> result(preview(requiredKey(args), args["value"] ?: JsonNull))
        "settings.apply" -> result(apply(args.string("previewId")))
        "settings.undo" -> result(undo(args.string("undoId")))
        else -> HarnessToolResult("未知设置工具 $name", true)
    }

    private fun search(query: String) = buildJsonObject {
        put("settings", buildJsonArray {
            descriptors.filter {
                query.isBlank() || listOf(it.key, it.title).any { text -> text.contains(query, true) }
            }.forEach { descriptor ->
                add(buildJsonObject {
                    put("key", descriptor.key); put("title", descriptor.title); put("type", descriptor.type)
                    put("writable", descriptor.writable); put("effect", descriptor.effect)
                    if (descriptor.options.isNotEmpty()) put("options", buildJsonArray { descriptor.options.forEach { add(JsonPrimitive(it)) } })
                })
            }
        })
    }

    private suspend fun get(key: String) = withContext(Dispatchers.IO) {
        val descriptor = find(key)
        PreferenceWrites.awaitPending()
        buildJsonObject {
            put("key", descriptor.key); put("title", descriptor.title); put("value", descriptor.read())
            put("writable", descriptor.writable); put("effect", descriptor.effect)
        }
    }

    private suspend fun preview(key: String, value: JsonElement) = withContext(Dispatchers.IO) {
        val descriptor = find(key)
        if (!descriptor.writable) throw HarnessException("${descriptor.title}不允许由 Agent 修改", "read_only")
        PreferenceWrites.awaitPending()
        val old = descriptor.read()
        val new = descriptor.coerce(value)
        val id = UUID.randomUUID().toString()
        pending[id] = Pending(descriptor, old, new, System.currentTimeMillis() + 5 * 60_000)
        diff(id, descriptor, old, new)
    }

    private suspend fun apply(id: String) = withContext(Dispatchers.IO) {
        val change = pending.remove(id) ?: throw HarnessException("previewId 不存在或已使用", "invalid_preview")
        if (System.currentTimeMillis() > change.expiresAt) throw HarnessException("预览已过期，请重新预览", "expired_preview")
        PreferenceWrites.awaitPending()
        if (change.descriptor.read() != change.old) {
            throw HarnessException("设置在预览后已变化，未写入；请重新读取并预览", "revision_conflict")
        }
        change.descriptor.write(change.new)
        val actual = change.descriptor.read()
        if (actual != change.new) throw HarnessException("写入后读回值不一致", "verify_failed")
        val undoId = UUID.randomUUID().toString()
        undoEntries[undoId] = change.descriptor to change.old
        val result = diff(id, change.descriptor, change.old, actual)
        return@withContext buildJsonObject {
            result.forEach { (key, value) -> put(key, value) }
            put("applied", true); put("verified", true); put("undoId", undoId)
        }
    }

    private suspend fun undo(id: String) = withContext(Dispatchers.IO) {
        val change = undoEntries.remove(id) ?: throw HarnessException("undoId 不存在或已使用", "invalid_undo")
        PreferenceWrites.awaitPending()
        change.first.write(change.second)
        val actual = change.first.read()
        if (actual != change.second) throw HarnessException("撤销后读回值不一致", "verify_failed")
        buildJsonObject { put("undone", true); put("key", change.first.key); put("value", actual) }
    }

    private fun diff(id: String, descriptor: Descriptor, old: JsonElement, new: JsonElement) = buildJsonObject {
        put("previewId", id); put("key", descriptor.key); put("title", descriptor.title)
        put("oldValue", old); put("newValue", new); put("effect", descriptor.effect)
        put("confirmation", "settings.apply 只能使用这个 previewId，且五分钟内有效")
    }

    private fun requiredKey(args: JsonObject) = args.string("key")
    private fun find(key: String) = descriptors.firstOrNull { it.key == key }
        ?: throw HarnessException("不在 myHarness 设置白名单中：$key", "unknown_setting")

    private fun result(json: JsonObject) = HarnessToolResult(json.toString())
    private fun JsonObject.string(key: String): String = this[key]?.jsonPrimitive?.contentOrNull
        ?.takeIf { it.isNotBlank() } ?: throw HarnessException("缺少参数 $key", "invalid_arguments")
}
