package com.github.mytv.bv.backup

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Xml
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.BuildConfig
import com.github.mytv.bv.dataStore
import com.github.mytv.bv.entity.AuthData
import com.github.mytv.bv.entity.db.SearchHistoryDB
import com.github.mytv.bv.entity.db.UserDB
import com.github.mytv.bv.harness.HarnessController
import com.github.mytv.bv.harness.HarnessKeyStore
import com.github.mytv.bv.harness.HarnessSessionStore
import com.github.mytv.bv.migration.LegacyDataMigrator
import com.github.mytv.bv.offline.OfflineDatabase
import com.github.mytv.bv.offline.OfflineManager
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.repository.DanmakuRuleStore
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.security.CredentialCipher
import com.github.mytv.bv.security.LockHasher
import com.github.mytv.bv.util.PrefKeys
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.annotation.Single
import java.io.StringWriter
import java.util.Date

/** 现在能备份的东西各有多少，0 表示没有 */
data class BackupCounts(
    val settings: Int = 0,
    val searches: Int = 0,
    val rules: Int = 0,
    val hasSponsorId: Boolean = false,
    /** 能备份的账号；登录已失效的不算 */
    val accounts: List<UserDB> = emptyList(),
    val hasWebDav: Boolean = false,
)

enum class SponsorChange { New, Same, Replace }

/**
 * 恢复前给用户看的改动。备份里没有的项是 null。
 *
 * @param settingsChanged 会覆盖几项设置
 * @param settingsSkipped 只适合另一类设备、会跳过的几项
 * @param accountsUpdated 本机已有、会换成备份里的登录状态的账号；本机的更新时不会换
 */
data class RestorePreview(
    val document: BackupDocument,
    val settingsChanged: Int? = null,
    val settingsSkipped: Int = 0,
    val searchesAdded: Int? = null,
    val rulesAdded: Int? = null,
    val sponsor: SponsorChange? = null,
    val accountsAdded: List<String>? = null,
    val accountsUpdated: List<String>? = null,
    val webDavHost: String? = null,
    val webDavReplaces: Boolean = false,
)

data class OfflineUsage(val count: Int = 0, val bytes: Long = 0L)

/** 备份、恢复、重置和清空 */
@Single
class BackupManager(
    private val userRepository: UserRepository,
    private val ruleStore: DanmakuRuleStore,
    private val pureMode: PureModeRepository,
    private val offlineManager: OfflineManager,
    private val harnessController: HarnessController,
    private val harnessSessions: HarnessSessionStore,
    private val harnessKeys: HarnessKeyStore,
) {
    private val logger = KotlinLogging.logger { }
    private val context: Context get() = BVApp.context
    private val db get() = BVApp.getAppDatabase()

    suspend fun counts(): BackupCounts = withContext(Dispatchers.IO) {
        val prefs = context.dataStore.data.first()
        loadDanmakuRules()
        BackupCounts(
            settings = prefs.settings().size,
            searches = db.searchHistoryDao().count(),
            rules = ruleStore.state.value.rules.size + prefs.ruleLists().entries.sumOf { (name, value) ->
                BackupKeys.addedRules(name, null, value.value)
            },
            hasSponsorId = !prefs[PrefKeys.prefSponsorBlockUserIdKey].isNullOrBlank(),
            accounts = userRepository.allUsers().filter { !it.expired && authOf(it) != null },
            hasWebDav = WebDavStore.config() != null,
        )
    }

    /** @param tv 现在是电视界面 */
    suspend fun create(items: Set<BackupItem>, tv: Boolean): BackupDocument = withContext(Dispatchers.IO) {
        val prefs = context.dataStore.data.first()
        fun <T> pick(item: BackupItem, value: () -> T): T? = if (item in items) value() else null
        val users = if (BackupItem.Accounts in items) userRepository.allUsers() else emptyList()
        if (BackupItem.Rules in items) loadDanmakuRules()
        BackupDocument(
            createdAt = System.currentTimeMillis(),
            deviceName = deviceName(),
            tv = tv,
            appVersion = BuildConfig.VERSION_NAME,
            settings = pick(BackupItem.Settings) { prefs.settings() },
            searchHistory = if (BackupItem.SearchHistory in items) {
                db.searchHistoryDao().getAll().map { BackupSearch(it.keyword, it.searchDate.time) }
            } else {
                null
            },
            rules = pick(BackupItem.Rules) {
                BackupRules(
                    danmaku = ruleStore.state.value.rules
                        .map { BackupDanmakuRule(it.type.tag, it.pattern, it.enabled) },
                    lists = prefs.ruleLists(),
                )
            },
            sponsorId = pick(BackupItem.SponsorId) {
                prefs[PrefKeys.prefSponsorBlockUserIdKey].orEmpty()
            }?.takeIf { it.isNotBlank() },
            accounts = pick(BackupItem.Accounts) {
                users.filter { !it.expired }.mapNotNull { user ->
                    authOf(user)?.let { auth ->
                        BackupAccount(
                            name = user.username,
                            avatar = user.avatar,
                            auth = auth,
                            lock = if (user.lock.isBlank() || LockHasher.isHashed(user.lock)) user.lock
                            else LockHasher.hash(user.lock),
                        )
                    }
                }
            },
            currentUid = if (BackupItem.Accounts in items) userRepository.uid else 0L,
            webDav = if (BackupItem.WebDav in items) {
                WebDavStore.config()?.let { BackupWebDav(it.url, it.user, it.password, it.folder) }
            } else {
                null
            },
        )
    }

    /**
     * 把旧版 BV 的数据整理成一份备份，和普通备份走同一套预览和恢复。
     *
     * @throws com.github.mytv.bv.migration.LegacyUnreadableException 旧版读不了
     */
    suspend fun fromLegacy(tv: Boolean): BackupDocument = withContext(Dispatchers.IO) {
        val data = LegacyDataMigrator.read(context)
        val prefs = data.prefs
        val current = prefs.legacyAuth()
        val accounts = data.users.mapNotNull { user ->
            // 正在用的那个账号，偏好里的登录信息比账号表里的新
            val auth = current?.takeIf { it.uid == user.uid }
                ?: runCatching { AuthData.fromJson(user.auth) }.getOrNull()?.takeIf { it.sessData.isNotBlank() }
            auth?.takeIf { it.uid > 0L }?.let {
                BackupAccount(
                    name = user.name.ifBlank { "User ${it.uid}" },
                    avatar = user.avatar,
                    auth = it,
                    lock = user.lock.takeIf(String::isNotBlank)?.let(LockHasher::hash).orEmpty(),
                )
            }
        }
        val missing = current?.takeIf { auth -> accounts.none { it.auth.uid == auth.uid } }
            ?.let { BackupAccount(name = "User ${it.uid}", auth = it) }
        BackupDocument(
            createdAt = System.currentTimeMillis(),
            deviceName = BackupDocument.LEGACY_DEVICE,
            tv = tv,
            appVersion = data.versionName,
            settings = prefs.settings().takeIf { it.isNotEmpty() },
            searchHistory = data.searches.filter { it.keyword.isNotBlank() }
                .map { BackupSearch(it.keyword, it.at) }.takeIf { it.isNotEmpty() },
            sponsorId = prefs[PrefKeys.prefSponsorBlockUserIdKey]?.takeIf { it.isNotBlank() },
            accounts = (accounts + listOfNotNull(missing)).takeIf { it.isNotEmpty() },
            currentUid = current?.uid ?: 0L,
        )
    }

    private fun Preferences.legacyAuth(): AuthData? {
        if (this[PrefKeys.prefIsLoginKey] != true) return null
        val auth = AuthData(
            uid = this[PrefKeys.prefUidKey] ?: 0L,
            uidCkMd5 = this[PrefKeys.prefUidCkMd5Key].orEmpty(),
            sid = this[PrefKeys.prefSidKey].orEmpty(),
            biliJct = this[PrefKeys.prefBiliJctKey].orEmpty(),
            sessData = this[PrefKeys.prefSessDataKey].orEmpty(),
            tokenExpiredData = this[PrefKeys.prefTokenExpiredDateKey] ?: 0L,
            accessToken = this[PrefKeys.prefAccessTokenKey].orEmpty(),
            refreshToken = this[PrefKeys.prefRefreshTokenKey].orEmpty(),
        )
        return auth.takeIf { it.uid > 0L && it.sessData.isNotBlank() }
    }

    /** 只比较，不改任何东西 */
    suspend fun preview(document: BackupDocument, tv: Boolean): RestorePreview = withContext(Dispatchers.IO) {
        val prefs = context.dataStore.data.first()
        val current = prefs.byName()
        val settings = document.settings?.usable(current, document.tv == tv)
        val knownSearches = db.searchHistoryDao().getAll().mapTo(HashSet()) { it.keyword }
        document.rules?.let { loadDanmakuRules() }
        val saved = userRepository.allUsers().associateBy { it.uid }
        val accounts = document.accounts?.partition { it.auth.uid in saved }
        val config = WebDavStore.config()
        RestorePreview(
            document = document,
            settingsChanged = settings?.count { (name, value) -> current[name] != value.parse() },
            settingsSkipped = document.settings
                ?.count { (name, _) -> !BackupKeys.fitsDevice(name, document.tv == tv) } ?: 0,
            searchesAdded = document.searchHistory
                ?.map { it.keyword }?.distinct()?.count { it !in knownSearches },
            rulesAdded = document.rules?.let { rules ->
                newDanmakuRules(rules).size + rules.usableLists().entries.sumOf { (name, value) ->
                    BackupKeys.addedRules(name, current[name]?.toString(), value.value)
                }
            },
            sponsor = document.sponsorId?.let { id ->
                when (prefs[PrefKeys.prefSponsorBlockUserIdKey].orEmpty()) {
                    "" -> SponsorChange.New
                    id -> SponsorChange.Same
                    else -> SponsorChange.Replace
                }
            },
            accountsAdded = accounts?.second?.map { it.name },
            accountsUpdated = accounts?.first
                ?.filter { it.replaces(saved.getValue(it.auth.uid)) }?.map { it.name },
            webDavHost = document.webDav?.let { it.toConfig().baseUrl()?.host ?: it.url },
            webDavReplaces = config != null && document.webDav != null && config != document.webDav.toConfig(),
        )
    }

    /**
     * 恢复选中的项。要么全部生效，要么退回恢复前的样子并抛出原因。
     * 成功后内存里还有旧数据，调用方要重新打开应用。
     */
    suspend fun restore(document: BackupDocument, items: Set<BackupItem>, tv: Boolean) =
        withContext(NonCancellable + Dispatchers.IO) {
            val chosen = document.only(items)
            chosen.rules?.let { loadDanmakuRules() }
            val oldPrefs = context.dataStore.data.first()
            val oldUsers = userRepository.allUsers()
            val oldSearches = db.searchHistoryDao().getAll()
            try {
                // 偏好和数据库各自是一次事务；弹幕规则由它自己的仓库写，放在最后
                restorePreferences(chosen, sameKind = document.tv == tv)
                val changed = restoreDatabase(chosen)
                activateAccount(chosen, changed)
                restoreDanmakuRules(chosen)
            } catch (e: Throwable) {
                logger.warn { "Restore failed, rolling back: ${e.javaClass.simpleName}" }
                rollback(oldPrefs, oldUsers, oldSearches)
                throw e
            }
        }

    private suspend fun restorePreferences(document: BackupDocument, sameKind: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs.byName()
            document.settings?.usable(current, sameKind)?.forEach { (name, value) -> prefs.put(name, value) }
            document.rules?.usableLists()?.forEach { (name, value) ->
                val merged = BackupKeys.mergeRule(name, current[name]?.toString(), value.value)
                prefs.put(name, value.copy(value = merged))
            }
            document.sponsorId?.let { prefs[PrefKeys.prefSponsorBlockUserIdKey] = it }
        }
        document.webDav?.let { WebDavStore.save(it.toConfig()) }
    }

    /** @return 新增或更新了登录状态的账号 */
    private suspend fun restoreDatabase(document: BackupDocument): Set<Long> = db.withTransaction {
        val searchDao = db.searchHistoryDao()
        document.searchHistory?.filter { it.keyword.isNotBlank() }?.forEach { item ->
            val saved = searchDao.findHistory(item.keyword)
            when {
                saved == null -> searchDao.insert(SearchHistoryDB(keyword = item.keyword, searchDate = Date(item.at)))
                saved.searchDate.time < item.at -> searchDao.update(saved.copy(searchDate = Date(item.at)))
            }
        }
        val userDao = db.userDao()
        val changed = mutableSetOf<Long>()
        document.accounts?.forEach { account ->
            val auth = account.auth
            check(auth.uid > 0L && auth.sessData.isNotBlank()) { "备份里的账号信息不完整" }
            val savedUser = userDao.findUserByUid(auth.uid)
            if (savedUser != null) {
                if (!account.replaces(savedUser)) return@forEach
                // 已有的账号只更新登录状态，用户锁以这台设备上的为准
                userDao.updateAuth(auth.uid, auth.toJson())
                userDao.updateExpired(auth.uid, false)
            } else {
                userDao.insert(
                    UserDB(
                        uid = auth.uid,
                        username = account.name,
                        avatar = account.avatar,
                        auth = auth.toJson(),
                        lock = if (account.lock.isBlank() || LockHasher.isHashed(account.lock)) account.lock
                        else LockHasher.hash(account.lock),
                    )
                )
            }
            changed += auth.uid
        }
        changed
    }

    /** 本机的登录还有效、也不比备份里的旧，就不用换：换成旧的反而会掉登录 */
    private fun BackupAccount.replaces(saved: UserDB): Boolean {
        if (saved.expired) return true
        val current = authOf(saved) ?: return true
        return auth.tokenExpiredData > current.tokenExpiredData
    }

    /** 当前账号的登录状态更新了就换上新的；还没登录时用备份里的账号 */
    private suspend fun activateAccount(document: BackupDocument, changed: Set<Long>) {
        val accounts = document.accounts.orEmpty().filter { it.auth.uid in changed }
        val target = if (userRepository.isLogin) {
            accounts.find { it.auth.uid == userRepository.uid }
        } else {
            // 上了锁的要先解锁才能用，不自动换过去
            accounts.filter { userRepository.findUserByUid(it.auth.uid)?.lock?.isBlank() == true }.let { usable ->
                usable.find { it.auth.uid == document.currentUid } ?: usable.firstOrNull()
            }
        }
        target?.let { userRepository.makeCurrent(it.auth) }
    }

    private suspend fun restoreDanmakuRules(document: BackupDocument) {
        val added = document.rules?.let { newDanmakuRules(it) }.orEmpty()
        if (added.isNotEmpty()) ruleStore.importRules(added.toXml())
    }

    private suspend fun rollback(
        prefs: Preferences,
        users: List<UserDB>,
        searches: List<SearchHistoryDB>,
    ) {
        runCatching {
            context.dataStore.edit {
                it.clear()
                it += prefs
            }
        }.onFailure { logger.warn { "Roll back preferences failed: ${it.javaClass.simpleName}" } }
        runCatching {
            db.withTransaction {
                val searchDao = db.searchHistoryDao()
                searchDao.deleteAll()
                searchDao.insert(*searches.toTypedArray())
                val userDao = db.userDao()
                userDao.delete(*userDao.getAll().toTypedArray())
                userDao.insert(*users.toTypedArray())
            }
        }.onFailure { logger.warn { "Roll back database failed: ${it.javaClass.simpleName}" } }
        reloadLogin()
    }

    /** 设置回到默认值；账号、记录、屏蔽规则、WebDAV 和离线视频都不动 */
    suspend fun resetSettings() = withContext(NonCancellable + Dispatchers.IO) {
        context.dataStore.edit { prefs ->
            prefs.asMap().keys.filter { BackupKeys.isResettable(it.name) }.forEach { prefs.remove(it) }
        }
        Unit
    }

    suspend fun offlineUsage(): OfflineUsage = withContext(Dispatchers.IO) {
        runCatching {
            OfflineDatabase.get(context)
                .query(SimpleSQLiteQuery("SELECT COUNT(*), COALESCE(SUM(done_size), 0) FROM offline_item"))
                .use { cursor ->
                    if (cursor.moveToFirst()) OfflineUsage(cursor.getInt(0), cursor.getLong(1)) else OfflineUsage()
                }
        }.getOrDefault(OfflineUsage())
    }

    /**
     * 清空账号、设置和记录。服务端的登录不受影响。
     *
     * @param deleteOffline 同时删除所有账号缓存的视频；不删的话，重新登录同一个账号后还能看
     */
    suspend fun clearLocalData(deleteOffline: Boolean) = withContext(NonCancellable + Dispatchers.IO) {
        if (deleteOffline) offlineManager.remove(offlineIds())
        db.withTransaction {
            db.searchHistoryDao().deleteAll()
            db.userDao().delete(*db.userDao().getAll().toTypedArray())
        }
        pureMode.disable()
        context.dataStore.edit { prefs ->
            prefs.asMap().keys.filterNot { BackupKeys.survivesClear(it.name) }.forEach { prefs.remove(it) }
        }
        harnessController.resetLocalData()
        harnessSessions.clear()
        harnessKeys.clearMemory()
        reloadLogin()
    }

    private fun offlineIds(): List<Long> = OfflineDatabase.get(context)
        .query(SimpleSQLiteQuery("SELECT id FROM offline_item"))
        .use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
        }

    private fun reloadLogin() {
        userRepository.reloadAuthFromPrefs()
        BVApp.instance?.initRepository()
        BVApp.instance?.initProxy()
    }

    // ---------- 读写偏好 ----------

    private fun Preferences.byName(): Map<String, Any> = asMap().entries.associate { (key, value) -> key.name to value }

    private fun Preferences.settings(): Map<String, BackupValue> = byName()
        .filterKeys(BackupKeys::isSetting)
        .mapNotNull { (name, value) -> valueOf(value)?.let { name to it } }
        .toMap()

    private fun Preferences.ruleLists(): Map<String, BackupValue> = byName()
        .filterKeys(BackupKeys::isRule)
        .mapNotNull { (name, value) -> valueOf(value)?.let { name to it } }
        .toMap()

    private fun valueOf(value: Any): BackupValue? = when (value) {
        is Boolean -> BackupValue(BackupValue.BOOLEAN, value.toString())
        is Int -> BackupValue(BackupValue.INT, value.toString())
        is Long -> BackupValue(BackupValue.LONG, value.toString())
        is Float -> BackupValue(BackupValue.FLOAT, value.toString())
        is Double -> BackupValue(BackupValue.DOUBLE, value.toString())
        is String -> if (CredentialCipher.isSealed(value)) null else BackupValue(BackupValue.STRING, value)
        else -> null
    }

    private fun BackupValue.parse(): Any? = when (type) {
        BackupValue.BOOLEAN -> value.toBooleanStrictOrNull()
        BackupValue.INT -> value.toIntOrNull()
        BackupValue.LONG -> value.toLongOrNull()
        BackupValue.FLOAT -> value.toFloatOrNull()
        BackupValue.DOUBLE -> value.toDoubleOrNull()
        BackupValue.STRING -> value
        else -> null
    }

    /** 能写进这台设备的设置。类型和现在的对不上时跳过：写错类型会让读取的地方崩溃 */
    private fun Map<String, BackupValue>.usable(
        current: Map<String, Any>,
        sameKind: Boolean,
    ): Map<String, BackupValue> = filter { (name, value) ->
        val parsed = value.parse()
        BackupKeys.isSetting(name) &&
            BackupKeys.fitsDevice(name, sameKind) &&
            parsed != null &&
            (current[name] == null || current[name]?.javaClass == parsed.javaClass)
    }

    private fun BackupRules.usableLists(): Map<String, BackupValue> =
        lists.filter { (name, value) -> value.type == BackupKeys.ruleType(name) }

    private fun MutablePreferences.put(name: String, value: BackupValue) {
        when (val parsed = value.parse()) {
            is Boolean -> this[booleanPreferencesKey(name)] = parsed
            is Int -> this[intPreferencesKey(name)] = parsed
            is Long -> this[longPreferencesKey(name)] = parsed
            is Float -> this[floatPreferencesKey(name)] = parsed
            is Double -> this[doublePreferencesKey(name)] = parsed
            is String -> this[stringPreferencesKey(name)] = parsed
        }
    }

    // ---------- 弹幕规则 ----------

    /** 顺便向账号核对一次，没网时用上次存下的 */
    private suspend fun loadDanmakuRules() {
        try {
            withTimeoutOrNull(RULES_TIMEOUT_MS) { ruleStore.refresh() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn { "Load danmaku rules failed: ${e.javaClass.simpleName}" }
        }
    }

    private fun newDanmakuRules(rules: BackupRules): List<BackupDanmakuRule> {
        val known = ruleStore.state.value.rules.mapTo(HashSet()) { it.type.tag to it.pattern }
        return rules.danmaku.filter { known.add(it.type to it.pattern) }
    }

    /** 转成 [DanmakuRuleStore.importRules] 认的格式 */
    private fun List<BackupDanmakuRule>.toXml(): String {
        val writer = StringWriter()
        with(Xml.newSerializer()) {
            setOutput(writer)
            startDocument("UTF-8", null)
            startTag(null, "filters")
            this@toXml.forEach { rule ->
                startTag(null, "item")
                attribute(null, "enabled", rule.enabled.toString())
                text("${rule.type}=${rule.pattern}")
                endTag(null, "item")
            }
            endTag(null, "filters")
            endDocument()
        }
        return writer.toString()
    }

    // ---------- 其他 ----------

    private fun BackupDocument.only(items: Set<BackupItem>): BackupDocument = copy(
        settings = settings.takeIf { BackupItem.Settings in items },
        searchHistory = searchHistory.takeIf { BackupItem.SearchHistory in items },
        rules = rules.takeIf { BackupItem.Rules in items },
        sponsorId = sponsorId.takeIf { BackupItem.SponsorId in items },
        accounts = accounts.takeIf { BackupItem.Accounts in items },
        webDav = webDav.takeIf { BackupItem.WebDav in items },
    )

    private fun BackupWebDav.toConfig() = WebDavConfig(url, user, password, folder)

    private fun authOf(user: UserDB): AuthData? =
        runCatching { AuthData.fromJson(user.auth) }.getOrNull()?.takeIf { it.sessData.isNotBlank() }

    private fun deviceName(): String =
        runCatching { Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: Build.MODEL

    private companion object {
        const val RULES_TIMEOUT_MS = 3_000L
    }
}
