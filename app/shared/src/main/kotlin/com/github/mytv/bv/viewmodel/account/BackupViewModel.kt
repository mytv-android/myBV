package com.github.mytv.bv.viewmodel.account

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.backup.BackupCounts
import com.github.mytv.bv.backup.BackupDocument
import com.github.mytv.bv.backup.BackupFile
import com.github.mytv.bv.backup.BackupItem
import com.github.mytv.bv.backup.BackupManager
import com.github.mytv.bv.backup.OfflineUsage
import com.github.mytv.bv.backup.RestorePreview
import com.github.mytv.bv.backup.WebDavClient
import com.github.mytv.bv.backup.WebDavConfig
import com.github.mytv.bv.backup.WebDavFile
import com.github.mytv.bv.backup.WebDavStore
import com.github.mytv.bv.migration.LegacyDataMigrator
import com.github.mytv.bv.migration.LegacyState
import com.github.mytv.bv.util.BackupPrefs
import com.github.mytv.bv.util.LastBackup
import com.github.mytv.bv.util.fInfo
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 已经生成好、等着存成文件的备份 */
class BackupOutput(val fileName: String, val text: String)

/** 备份、恢复、WebDAV、重置和清空 */
@KoinViewModel
class BackupViewModel(private val manager: BackupManager) : ViewModel() {
    private val logger = KotlinLogging.logger { }

    /** 正在做哪件事；同一时间只做一件 */
    enum class Busy { None, Creating, Uploading, Opening, Restoring, Listing, Deleting, Connecting, Clearing }

    /** 做完后内存里还是旧数据，要重新打开应用 */
    enum class Finished { Restored, Reset, Cleared }

    var busy by mutableStateOf(Busy.None)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var finished by mutableStateOf<Finished?>(null)
        private set

    var counts by mutableStateOf<BackupCounts?>(null)
        private set
    var selected by mutableStateOf(BackupItem.entries.filterNot { it.secret }.toSet())
        private set
    var last by mutableStateOf<LastBackup?>(null)
        private set
    var webDav by mutableStateOf<WebDavConfig?>(null)
        private set
    var legacy by mutableStateOf(LegacyState.Missing)
        private set
    var offline by mutableStateOf(OfflineUsage())
        private set

    var output by mutableStateOf<BackupOutput?>(null)
        private set

    /** 等用户输密码才能打开的备份 */
    var locked by mutableStateOf<ByteArray?>(null)
        private set
    var preview by mutableStateOf<RestorePreview?>(null)
        private set
    var restoring by mutableStateOf(emptySet<BackupItem>())
        private set

    /** 远程备份列表，null 表示还没读到 */
    var remote by mutableStateOf<List<WebDavFile>?>(null)
        private set

    init {
        viewModelScope.launch { WebDavStore.flow.collect { webDav = it } }
        viewModelScope.launch { BackupPrefs.last.collect { last = it } }
    }

    fun refresh() {
        viewModelScope.launch {
            try {
                counts = manager.counts()
                offline = manager.offlineUsage()
                legacy = withContext(Dispatchers.IO) { LegacyDataMigrator.state(BVApp.context) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fInfo { "Count backup items failed: ${e.javaClass.simpleName}" }
            }
        }
    }

    fun clearError() {
        error = null
    }

    fun select(item: BackupItem, on: Boolean) {
        selected = if (on) selected + item else selected - item
    }

    // ---------- 备份 ----------

    /** 生成加密的备份，结果放进 [output] */
    fun createFile(password: String, tv: Boolean) = perform(Busy.Creating) {
        val document = manager.create(selected, tv)
        val text = withContext(Dispatchers.Default) { BackupFile.encode(document, password) }
        output = BackupOutput(fileName(BackupFile.ENCRYPTED_EXTENSION), text)
    }

    fun onOutputSaved() {
        viewModelScope.launch { BackupPrefs.record(webDav = false) }
    }

    fun closeOutput() {
        output = null
    }

    /**
     * 传一份到 WebDAV。
     *
     * @param password 为 null 时不加密，只放设置、搜索历史和屏蔽规则，一定不含账号和密码
     */
    fun upload(password: String?, tv: Boolean, onDone: () -> Unit) = perform(Busy.Uploading) {
        val config = webDav ?: return@perform
        val plain = BackupItem.entries.filterNot { it.secret }.toSet()
        val items = if (password == null) selected.intersect(plain).ifEmpty { plain } else selected
        val document = manager.create(items, tv)
        val bytes = withContext(Dispatchers.Default) { BackupFile.encode(document, password).toByteArray() }
        val extension = if (password == null) BackupFile.PLAIN_EXTENSION else BackupFile.ENCRYPTED_EXTENSION
        WebDavClient(config).upload(fileName(extension), bytes)
        BackupPrefs.record(webDav = true)
        onDone()
    }

    private fun fileName(extension: String): String =
        "myBV-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.$extension"

    // ---------- 恢复 ----------

    fun open(bytes: ByteArray, tv: Boolean) = perform(Busy.Opening) { read(bytes, tv) }

    fun openRemote(name: String, tv: Boolean) = perform(Busy.Opening) {
        val config = webDav ?: return@perform
        read(WebDavClient(config).download(name), tv)
    }

    fun openLegacy(tv: Boolean) = perform(Busy.Opening) { show(manager.fromLegacy(tv), tv) }

    fun unlock(password: String, tv: Boolean) {
        val bytes = locked ?: return
        perform(Busy.Opening) {
            val document = withContext(Dispatchers.Default) { BackupFile.decode(bytes, password) }
            locked = null
            show(document, tv)
        }
    }

    private suspend fun read(bytes: ByteArray, tv: Boolean) {
        if (withContext(Dispatchers.Default) { BackupFile.isEncrypted(bytes) }) {
            locked = bytes
        } else {
            show(withContext(Dispatchers.Default) { BackupFile.decode(bytes, null) }, tv)
        }
    }

    private suspend fun show(document: BackupDocument, tv: Boolean) {
        preview = manager.preview(document, tv)
        restoring = document.items
    }

    fun chooseRestore(item: BackupItem, on: Boolean) {
        restoring = if (on) restoring + item else restoring - item
    }

    fun closeRestore() {
        if (busy == Busy.Restoring) return
        locked = null
        preview = null
        error = null
    }

    fun restore(tv: Boolean) {
        val document = preview?.document ?: return
        perform(Busy.Restoring) {
            manager.restore(document, restoring, tv)
            preview = null
            finished = Finished.Restored
        }
    }

    // ---------- WebDAV ----------

    /** 先连一次，连得上、能写才保存 */
    fun connect(config: WebDavConfig, onDone: () -> Unit) = perform(Busy.Connecting) {
        WebDavClient(config).prepare()
        WebDavStore.save(config)
        remote = null
        onDone()
    }

    fun forgetWebDav() {
        viewModelScope.launch {
            WebDavStore.clear()
            remote = null
        }
    }

    fun loadRemote() = perform(Busy.Listing) {
        val config = webDav ?: return@perform
        remote = WebDavClient(config).list()
    }

    fun deleteRemote(name: String) = perform(Busy.Deleting) {
        val config = webDav ?: return@perform
        WebDavClient(config).delete(name)
        remote = remote?.filterNot { it.name == name }
    }

    // ---------- 重置和清空 ----------

    fun resetSettings() = perform(Busy.Clearing) {
        manager.resetSettings()
        finished = Finished.Reset
    }

    fun clearLocalData(deleteOffline: Boolean) = perform(Busy.Clearing) {
        manager.clearLocalData(deleteOffline)
        finished = Finished.Cleared
    }

    private fun perform(kind: Busy, block: suspend () -> Unit) {
        if (busy != Busy.None) return
        busy = kind
        error = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fInfo { "Backup action $kind failed: ${e.javaClass.simpleName}" }
                error = e
            } finally {
                busy = Busy.None
            }
        }
    }
}
