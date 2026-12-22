package com.github.mytv.bv.backup

import com.github.mytv.bv.entity.AuthData
import com.github.mytv.bv.security.BackupCrypto
import com.github.mytv.bv.security.BackupFormatException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

/** 备份里能选的几项。[secret] 的默认不勾，也不能放进不加密的备份。 */
enum class BackupItem(val secret: Boolean) {
    Settings(false),
    SearchHistory(false),
    Rules(false),
    SponsorId(true),
    Accounts(true),
    WebDav(true),
}

/** 一项偏好。[type] 见 [BackupValue.TYPES] */
@Serializable
data class BackupValue(val type: String, val value: String) {
    companion object {
        const val BOOLEAN = "b"
        const val INT = "i"
        const val LONG = "l"
        const val FLOAT = "f"
        const val DOUBLE = "d"
        const val STRING = "s"
        val TYPES = setOf(BOOLEAN, INT, LONG, FLOAT, DOUBLE, STRING)
    }
}

@Serializable
data class BackupSearch(val keyword: String, val at: Long)

/** @param type 网页端导出文件里的前缀：t 关键词、r 正则、u 用户 */
@Serializable
data class BackupDanmakuRule(val type: String, val pattern: String, val enabled: Boolean = true)

/** @param lists 评论、动态的屏蔽偏好，原样存 */
@Serializable
data class BackupRules(
    val danmaku: List<BackupDanmakuRule> = emptyList(),
    val lists: Map<String, BackupValue> = emptyMap(),
)

/** @param lock 用户锁的哈希，恢复到新设备后仍然上锁 */
@Serializable
data class BackupAccount(
    val name: String,
    val avatar: String = "",
    val auth: AuthData,
    val lock: String = "",
) {
    override fun toString(): String = "BackupAccount(uid=${auth.uid})"
}

@Serializable
data class BackupWebDav(
    val url: String,
    val user: String,
    val password: String,
    val folder: String,
) {
    override fun toString(): String = "BackupWebDav"
}

/**
 * 备份的内容。没放进去的项是 null。
 *
 * @param deviceName 从哪台设备导出，预览时给用户看
 * @param tv 从电视导出的；有几项设置只在同类设备之间恢复
 */
@Serializable
data class BackupDocument(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val createdAt: Long,
    val deviceName: String,
    val tv: Boolean,
    val appVersion: String,
    val settings: Map<String, BackupValue>? = null,
    val searchHistory: List<BackupSearch>? = null,
    val rules: BackupRules? = null,
    val sponsorId: String? = null,
    val accounts: List<BackupAccount>? = null,
    val currentUid: Long = 0L,
    val webDav: BackupWebDav? = null,
) {
    val items: Set<BackupItem>
        get() = buildSet {
            if (settings != null) add(BackupItem.Settings)
            if (searchHistory != null) add(BackupItem.SearchHistory)
            if (rules != null) add(BackupItem.Rules)
            if (sponsorId != null) add(BackupItem.SponsorId)
            if (accounts != null) add(BackupItem.Accounts)
            if (webDav != null) add(BackupItem.WebDav)
        }

    /** 不是导出的文件，是直接从这台设备上的旧版应用读来的 */
    val fromLegacy: Boolean get() = deviceName == LEGACY_DEVICE

    /** 去掉所有账号和身份 */
    fun withoutSecrets(): BackupDocument =
        copy(sponsorId = null, accounts = null, currentUid = 0L, webDav = null)

    override fun toString(): String = "BackupDocument(items=$items)"

    companion object {
        const val FORMAT = "mybv-backup"

        /** 内容格式的版本。只加字段不用改；改了已有字段的含义才加一 */
        const val VERSION = 1

        const val LEGACY_DEVICE = "旧版 BV"
    }
}

/**
 * 备份文件的读写。
 *
 * 加密备份是 [BackupCrypto] 的结果转成 Base64 文本；不加密的就是 JSON，
 * 并且一定不含账号、密码和贡献身份。
 */
object BackupFile {
    const val MAX_BYTES = 64 * 1024 * 1024
    const val ENCRYPTED_EXTENSION = "bvbackup"
    const val PLAIN_EXTENSION = "json"

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        // 版本号和格式名都有默认值，不写出来就没法判断了
        encodeDefaults = true
        explicitNulls = false
    }

    /** @param password 为 null 时不加密，敏感项会被去掉。加密较慢，不要在主线程调用 */
    fun encode(document: BackupDocument, password: String?): String {
        if (password == null) {
            return json.encodeToString(BackupDocument.serializer(), document.withoutSecrets())
        }
        val plain = json.encodeToString(BackupDocument.serializer(), document).toByteArray()
        return Base64.encode(BackupCrypto.encrypt(plain, password))
    }

    /** 需要密码才能打开 */
    fun isEncrypted(bytes: ByteArray): Boolean = envelope(bytes) != null

    /**
     * @throws BackupFormatException 不是备份文件，或来自更新的版本
     * @throws com.github.mytv.bv.security.BackupPasswordException 密码不对或文件被改过
     */
    fun decode(bytes: ByteArray, password: String?): BackupDocument {
        if (bytes.size > MAX_BYTES) throw BackupFormatException("备份文件太大")
        val envelope = envelope(bytes)
        val encrypted = envelope != null
        val plain = if (envelope != null) BackupCrypto.decrypt(envelope, password.orEmpty()) else bytes
        val document = try {
            json.decodeFromString(BackupDocument.serializer(), plain.decodeToString())
        } catch (_: IllegalArgumentException) {
            throw BackupFormatException("这不是 myBV 的备份文件")
        }
        if (document.format != BackupDocument.FORMAT) {
            throw BackupFormatException("这不是 myBV 的备份文件")
        }
        if (document.version > BackupDocument.VERSION) {
            throw BackupFormatException("这份备份来自更新的 myBV，请先更新应用")
        }
        // 不加密的文件里不该有账号，有就是别人塞进来的
        return if (encrypted) document else document.withoutSecrets()
    }

    private fun envelope(bytes: ByteArray): ByteArray? {
        if (BackupCrypto.isEncrypted(bytes)) return bytes
        if (bytes.isEmpty() || bytes[0] != 'Q'.code.toByte()) return null
        return runCatching { Base64.decode(bytes.decodeToString().trim()) }
            .getOrNull()
            ?.takeIf { BackupCrypto.isEncrypted(it) }
    }
}
