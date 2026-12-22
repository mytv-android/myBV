package com.github.mytv.bv.repository

import android.util.Xml
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.player.danmaku.DanmakuFilter
import com.github.mytv.bv.util.fWarn
import de.schnettler.datastore.manager.PreferenceRequest
import dev.aaa1115910.biliapi.entity.danmaku.AccountDanmakuRule
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.repositories.DanmakuActionRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Single
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.io.StringWriter

/** [code] 是接口里的类型值，[tag] 是网页端导出文件里的前缀 */
enum class DanmakuRuleType(val code: Int, val tag: String) {
    Keyword(0, "t"),
    Regex(1, "r"),
    User(2, "u"),
}

/**
 * 一条弹幕屏蔽规则。
 *
 * @param pattern 关键词、正则（不带两端的斜杠）或发送者的 mid 哈希（小写）
 * @param accountId 账号里的规则 id；0 表示只在这台设备
 * @param enabled 只管这台设备，账号规则关掉后网页端仍然生效
 * @param note 屏蔽用户时记下的那条弹幕，好认出是谁
 */
data class DanmakuRule(
    val type: DanmakuRuleType,
    val pattern: String,
    val accountId: Long = 0L,
    val enabled: Boolean = true,
    val note: String = "",
) {
    val inAccount: Boolean get() = accountId > 0L

    val key: String get() = "$accountId/${type.tag}/$pattern"

    /** 给用户看的写法：正则两端带斜杠 */
    val display: String get() = if (type == DanmakuRuleType.Regex) "/$pattern/" else pattern
}

data class DanmakuRulesState(
    val rules: List<DanmakuRule> = emptyList(),
    /** 新加的规则默认写进账号 */
    val syncToAccount: Boolean = true,
    /** 正在向账号核对 */
    val refreshing: Boolean = false,
    /** 账号规则没取到，用的是上次存下来的 */
    val refreshFailed: Boolean = false,
) {
    val filter: DanmakuFilter by lazy {
        val active = rules.filter { it.enabled }
        DanmakuFilter(
            keywords = active.filter { it.type == DanmakuRuleType.Keyword }.map { it.pattern },
            regexes = active.filter { it.type == DanmakuRuleType.Regex }.map { it.pattern },
            users = active.filter { it.type == DanmakuRuleType.User }.mapTo(HashSet()) { it.pattern },
        )
    }
}

/** 给用户看的原因 */
class DanmakuRuleException(override val message: String) : Exception(message)

/** 弹幕屏蔽规则：本机规则和 B 站账号规则放在一起，播放器只用合并后的结果。 */
@Single
class DanmakuRuleStore(
    private val repository: DanmakuActionRepository,
    private val session: BiliSessionApi,
) {
    companion object {
        const val MAX_PATTERN_LENGTH = 100
        private const val MAX_IMPORT = 2_000
        private val logger = KotlinLogging.logger { }
        private val savedKey = stringPreferencesKey("danmaku_rules")
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        /** 用户输入的规则整理成存储的样子，写错时返回失败 */
        fun normalize(type: DanmakuRuleType, input: String): Result<String> {
            val text = input.trim()
            if (text.isEmpty()) return Result.failure(DanmakuRuleException("先写点内容"))
            if (type != DanmakuRuleType.Regex) {
                return Result.success(if (type == DanmakuRuleType.User) text.lowercase().trimStart('0') else text)
            }
            val body = if (text.length > 2 && text.startsWith('/') && text.endsWith('/')) {
                text.substring(1, text.length - 1)
            } else {
                text
            }
            val regex = DanmakuFilter.compile(body).getOrElse {
                return Result.failure(DanmakuRuleException("正则写错了：${it.message?.lineSequence()?.firstOrNull().orEmpty()}"))
            }
            if (regex.matches("")) {
                return Result.failure(DanmakuRuleException("这条正则会挡掉所有弹幕"))
            }
            return Result.success(body)
        }
    }

    private val mutex = Mutex()
    private var saved: Saved? = null
    private var checkedMid = 0L
    private val _state = MutableStateFlow(DanmakuRulesState())
    val state: StateFlow<DanmakuRulesState> = _state.asStateFlow()

    /**
     * 先用存下来的规则，再向账号核对。
     *
     * @param force 重新核对；默认同一个账号每次启动只核对一次
     */
    suspend fun refresh(force: Boolean = false) {
        mutex.withLock { publish(load()) }
        val mid = session.mid
        if (!session.isLoggedIn || (!force && checkedMid == mid)) return
        _state.update { it.copy(refreshing = true, refreshFailed = false) }
        try {
            val rules = withContext(Dispatchers.IO) { repository.getRules() }
            // 期间换了账号，这份结果作废
            if (session.mid != mid) return
            checkedMid = mid
            edit { it.copy(accountMid = mid, account = rules.toSaved()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.fWarn { "Load account danmaku rules failed: $e" }
            _state.update { it.copy(refreshFailed = true) }
        } finally {
            _state.update { it.copy(refreshing = false) }
        }
    }

    suspend fun setSyncToAccount(on: Boolean) = edit { it.copy(sync = on) }

    /** @param account 为 null 时只存在这台设备 */
    suspend fun add(account: WriteAccount?, type: DanmakuRuleType, pattern: String, note: String = "") {
        mutex.withLock { publish(load()) }
        if (_state.value.rules.any { it.type == type && it.pattern == pattern }) {
            throw DanmakuRuleException("已经有这条规则了")
        }
        if (account == null) {
            edit { it.copy(local = it.local + SavedRule(type.tag, pattern), notes = it.notes.with(pattern, note)) }
        } else {
            addToAccount(account, type, pattern)
            if (note.isNotEmpty()) edit { it.copy(notes = it.notes.with(pattern, note)) }
        }
    }

    /** 改内容。账号规则没有「改」的接口：先加新的，再删旧的。 */
    suspend fun update(account: WriteAccount?, rule: DanmakuRule, pattern: String) {
        if (pattern == rule.pattern) return
        if (_state.value.rules.any { it.type == rule.type && it.pattern == pattern }) {
            throw DanmakuRuleException("已经有这条规则了")
        }
        if (!rule.inAccount) {
            edit { current ->
                current.copy(local = current.local.map {
                    if (it.tag == rule.type.tag && it.pattern == rule.pattern) it.copy(pattern = pattern) else it
                })
            }
            return
        }
        val target = account ?: session.writeAccount()
        addToAccount(target, rule.type, pattern)
        try {
            deleteFromAccount(target, rule)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw DanmakuRuleException("新规则加上了，旧的没删掉：${e.message.orEmpty()}")
        }
    }

    suspend fun remove(account: WriteAccount?, rule: DanmakuRule) {
        if (rule.inAccount) {
            deleteFromAccount(account ?: session.writeAccount(), rule)
        } else {
            edit { current ->
                current.copy(local = current.local.filterNot { it.tag == rule.type.tag && it.pattern == rule.pattern })
            }
        }
    }

    suspend fun setEnabled(rule: DanmakuRule, enabled: Boolean) = edit { current ->
        if (rule.inAccount) {
            current.copy(disabled = if (enabled) current.disabled - rule.accountId else current.disabled + rule.accountId)
        } else {
            current.copy(local = current.local.map {
                if (it.tag == rule.type.tag && it.pattern == rule.pattern) it.copy(enabled = enabled) else it
            })
        }
    }

    // ---------- 导入导出：格式和网页端的一样 ----------

    fun export(): String {
        val writer = StringWriter()
        with(Xml.newSerializer()) {
            setOutput(writer)
            startDocument("UTF-8", null)
            startTag(null, "filters")
            _state.value.rules.forEach { rule ->
                startTag(null, "item")
                attribute(null, "enabled", rule.enabled.toString())
                text("${rule.type.tag}=${rule.pattern}")
                endTag(null, "item")
            }
            endTag(null, "filters")
            endDocument()
        }
        return writer.toString()
    }

    /** 导入的规则只存在这台设备，返回新增的条数。 */
    suspend fun importRules(text: String): Int {
        val items = withContext(Dispatchers.Default) { parse(text) }
        if (items.isEmpty()) throw DanmakuRuleException("文件里没有能用的规则")
        mutex.withLock { publish(load()) }
        val known = _state.value.rules.mapTo(HashSet()) { it.type.tag to it.pattern }
        val added = items.filter { known.add(it.tag to it.pattern) }.take(MAX_IMPORT)
        if (added.isNotEmpty()) edit { it.copy(local = it.local + added) }
        return added.size
    }

    private fun parse(text: String): List<SavedRule> {
        val result = ArrayList<SavedRule>()
        try {
            val parser = Xml.newPullParser()
            parser.setInput(StringReader(text.removePrefix("\uFEFF")))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "item") {
                    val enabled = parser.getAttributeValue(null, "enabled") != "false"
                    val content = parser.nextText()
                    val type = DanmakuRuleType.entries.find { content.startsWith("${it.tag}=") }
                    val pattern = type?.let { normalize(it, content.substringAfter('=')).getOrNull() }
                    if (type != null && pattern != null) result += SavedRule(type.tag, pattern, enabled)
                }
                event = parser.next()
            }
        } catch (e: Exception) {
            logger.fWarn { "Parse danmaku rule file failed: $e" }
            throw DanmakuRuleException("这个文件不是弹幕屏蔽规则")
        }
        return result
    }

    // ---------- 账号 ----------

    private suspend fun addToAccount(account: WriteAccount, type: DanmakuRuleType, pattern: String) {
        val added = withContext(Dispatchers.IO) { repository.addRule(account, type.code, pattern) }
        if (added == null) {
            // 加上了但没带回 id，删改都要用它，重新取一次
            refresh(force = true)
            return
        }
        edit { current ->
            val base = if (current.accountMid == account.mid) current.account else emptyList()
            current.copy(
                accountMid = account.mid,
                account = base.filterNot { it.id == added.id } + listOf(added).toSaved(),
            )
        }
    }

    private suspend fun deleteFromAccount(account: WriteAccount, rule: DanmakuRule) {
        withContext(Dispatchers.IO) { repository.deleteRule(account, rule.accountId) }
        edit { current ->
            current.copy(
                account = current.account.filterNot { it.id == rule.accountId },
                disabled = current.disabled - rule.accountId,
            )
        }
    }

    private fun List<AccountDanmakuRule>.toSaved(): List<SavedAccountRule> = mapNotNull { rule ->
        val type = DanmakuRuleType.entries.find { it.code == rule.type } ?: return@mapNotNull null
        // 网页端存过带斜杠的正则；编译不了的也留着，能在列表里删掉
        SavedAccountRule(rule.id, type.tag, normalize(type, rule.pattern).getOrDefault(rule.pattern))
    }

    // ---------- 存储 ----------

    private suspend fun edit(change: (Saved) -> Saved) = mutex.withLock {
        val next = change(load())
        saved = next
        BVApp.dataStoreManager.editPreference(savedKey, json.encodeToString(next))
        publish(next)
    }

    private suspend fun load(): Saved = saved ?: run {
        val text = BVApp.dataStoreManager.getPreferenceFlow(PreferenceRequest(savedKey, "")).first()
        val value = if (text.isEmpty()) Saved() else {
            runCatching { json.decodeFromString<Saved>(text) }.getOrElse { Saved() }
        }
        saved = value
        value
    }

    private fun publish(value: Saved) {
        fun type(tag: String) = DanmakuRuleType.entries.find { it.tag == tag }
        val account = if (session.isLoggedIn && value.accountMid == session.mid) value.account else emptyList()
        val rules = account.mapNotNull { rule ->
            type(rule.tag)?.let {
                DanmakuRule(it, rule.pattern, rule.id, rule.id !in value.disabled, value.notes[rule.pattern].orEmpty())
            }
        } + value.local.mapNotNull { rule ->
            type(rule.tag)?.let {
                DanmakuRule(it, rule.pattern, 0L, rule.enabled, value.notes[rule.pattern].orEmpty())
            }
        }
        _state.update { it.copy(rules = rules.distinctBy { rule -> rule.key }, syncToAccount = value.sync) }
    }

    private fun Map<String, String>.with(pattern: String, note: String): Map<String, String> =
        if (note.isEmpty()) this else this + (pattern to note.take(40))

    @Serializable
    private data class Saved(
        val local: List<SavedRule> = emptyList(),
        val accountMid: Long = 0L,
        /** 账号规则的副本：没网时也能屏蔽 */
        val account: List<SavedAccountRule> = emptyList(),
        /** 在这台设备上关掉的账号规则 */
        val disabled: Set<Long> = emptySet(),
        val sync: Boolean = true,
        val notes: Map<String, String> = emptyMap(),
    )

    @Serializable
    private data class SavedRule(val tag: String, val pattern: String, val enabled: Boolean = true)

    @Serializable
    private data class SavedAccountRule(val id: Long, val tag: String, val pattern: String)
}
