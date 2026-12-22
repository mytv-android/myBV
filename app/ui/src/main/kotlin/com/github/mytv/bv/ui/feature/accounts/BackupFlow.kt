package com.github.mytv.bv.ui.feature.accounts

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.backup.BackupItem
import com.github.mytv.bv.backup.WebDavConfig
import com.github.mytv.bv.backup.WebDavFile
import com.github.mytv.bv.entity.db.UserDB
import com.github.mytv.bv.migration.LegacyState
import com.github.mytv.bv.network.LocalNetworkPermission
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.feature.login.loginMessage
import com.github.mytv.bv.viewmodel.account.BackupViewModel
import com.github.mytv.bv.viewmodel.account.BackupViewModel.Busy
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/** 备份页上开着的弹层 */
internal sealed interface BackupStep {
    class Password(val toWebDav: Boolean) : BackupStep
    class Unlock(val step: AccountStep.Unlock) : BackupStep
    data object OpenFile : BackupStep
    data object WebDavForm : BackupStep
    data object Remote : BackupStep
    data object Reset : BackupStep
    data object Clear : BackupStep
}

/** 备份页的操作：该先验证的先验证，该先要权限的先要权限，然后才交给 [vm] */
@Stable
internal class BackupFlow(
    val vm: BackupViewModel,
    private val userRepository: UserRepository,
    private val pureMode: PureModeRepository,
    private val messages: BvMessages,
    private val context: Context,
    private val tv: Boolean,
    private val confirmDevice: (Intent) -> Unit,
    private val askLocalNetwork: () -> Unit,
) {
    var step by mutableStateOf<BackupStep?>(null)
        private set
    var fileMenu by mutableStateOf<WebDavFile?>(null)
    var fileDelete by mutableStateOf<WebDavFile?>(null)

    /** 本机保存了几个账号，包括登录已失效、放不进备份的 */
    var accountCount by mutableIntStateOf(0)

    /** 系统的验证页、权限弹窗回来后接着做的事 */
    private var afterConfirm: (() -> Unit)? = null
    private var afterPermission: (() -> Unit)? = null

    fun open(step: BackupStep) {
        vm.clearError()
        this.step = step
    }

    fun close() {
        step = null
        vm.clearError()
    }

    // ---------- 备份 ----------

    fun save() = createEncrypted(toWebDav = false)

    fun uploadEncrypted() = createEncrypted(toWebDav = true)

    private fun createEncrypted(toWebDav: Boolean) {
        if (vm.selected.isEmpty()) {
            messages.show(context.getString(R.string.backup_pick_first))
            return
        }
        val next = { open(BackupStep.Password(toWebDav)) }
        if (BackupItem.Accounts in vm.selected) confirmOwner(next) else next()
    }

    fun onPassword(password: String, toWebDav: Boolean) {
        if (toWebDav) {
            withNetwork(vm.webDav) {
                vm.upload(password, tv) {
                    close()
                    messages.show(context.getString(R.string.backup_dav_uploaded))
                }
            }
        } else {
            vm.createFile(password, tv)
        }
    }

    /** 不加密，也就不含账号和密码 */
    fun uploadPlain() = withNetwork(vm.webDav) {
        vm.upload(null, tv) { messages.show(context.getString(R.string.backup_dav_uploaded)) }
    }

    fun onSaved(result: String) {
        messages.show(result)
        if (result != context.getString(R.string.files_save_failed)) vm.onOutputSaved()
    }

    // ---------- 恢复 ----------

    fun openFile(bytes: ByteArray) = vm.open(bytes, tv)

    fun unlockFile(password: String) = vm.unlock(password, tv)

    fun openRemote(file: WebDavFile) = withNetwork(vm.webDav) { vm.openRemote(file.name, tv) }

    fun openLegacy() {
        if (vm.legacy == LegacyState.Ready) vm.openLegacy(tv)
        else messages.show(context.getString(R.string.backup_legacy_old))
    }

    fun restore() = vm.restore(tv)

    // ---------- WebDAV ----------

    fun connect(config: WebDavConfig) = withNetwork(config) {
        vm.connect(config) {
            close()
            messages.show(context.getString(R.string.backup_dav_connected))
        }
    }

    fun forgetWebDav() {
        vm.forgetWebDav()
        close()
    }

    fun loadRemote() = withNetwork(vm.webDav) { vm.loadRemote() }

    fun deleteRemote(file: WebDavFile) = withNetwork(vm.webDav) { vm.deleteRemote(file.name) }

    // ---------- 清空 ----------

    /** 纯净模式开着时要守护账号的密码，否则清空就能绕过它；当前账号上了锁也一样 */
    fun askClear() {
        val current = vm.counts?.accounts?.find { it.uid == userRepository.uid }
        val lock = pureMode.guardLock.takeIf { pureMode.enabled && it.isNotBlank() } ?: current?.lock.orEmpty()
        if (lock.isBlank()) {
            open(BackupStep.Clear)
        } else {
            open(
                BackupStep.Unlock(
                    AccountStep.Unlock(lock, context.getString(R.string.backup_clear_verify)) { open(BackupStep.Clear) }
                )
            )
        }
    }

    // ---------- 验证和权限 ----------

    /** 导出账号前确认是本人：有锁屏密码就验证锁屏，没有就逐个验证上了锁的账号 */
    private fun confirmOwner(then: () -> Unit) {
        val intent = context.ownerCheckIntent()
        if (intent != null) {
            afterConfirm = then
            try {
                confirmDevice(intent)
                return
            } catch (_: ActivityNotFoundException) {
                afterConfirm = null
            }
        }
        askLocks(vm.counts?.accounts.orEmpty().filter { it.lock.isNotBlank() }, then)
    }

    private fun askLocks(locked: List<UserDB>, then: () -> Unit) {
        val user = locked.firstOrNull()
        if (user == null) {
            then()
            return
        }
        val title = context.getString(R.string.accounts_list_unlock_title, user.username)
        open(BackupStep.Unlock(AccountStep.Unlock(user.lock, title) { askLocks(locked.drop(1), then) }))
    }

    fun onOwnerChecked(passed: Boolean) {
        val then = afterConfirm
        afterConfirm = null
        if (passed) then?.invoke()
    }

    /** 新系统上访问家里的 NAS 要先有「本地网络」权限，没有的话只会一直等到超时 */
    private fun withNetwork(config: WebDavConfig?, then: () -> Unit) {
        val host = config?.baseUrl()?.host
        if (host != null && isLocalHost(host) && !LocalNetworkPermission.isGranted(context)) {
            afterPermission = then
            askLocalNetwork()
        } else {
            then()
        }
    }

    fun onLocalNetworkAnswered() {
        val then = afterPermission
        afterPermission = null
        // 没给权限也照常去连，连不上时会说明原因
        then?.invoke()
    }
}

/** 没有锁屏密码时为 null */
@Suppress("DEPRECATION")
internal fun Context.ownerCheckIntent(): Intent? {
    val keyguard = getSystemService(KeyguardManager::class.java) ?: return null
    if (!keyguard.isDeviceSecure) return null
    return keyguard.createConfirmDeviceCredentialIntent(
        getString(R.string.backup_owner_title),
        getString(R.string.backup_owner_text),
    )
}

/** 局域网地址：私有网段、IPv6 地址、.local 或不带点的主机名 */
private fun isLocalHost(host: String): Boolean {
    if (':' in host || '.' !in host || host.endsWith(".local", ignoreCase = true)) return true
    val parts = host.split('.').map { it.toIntOrNull() ?: return false }
    if (parts.size != 4) return false
    return parts[0] == 10 ||
        parts[0] == 192 && parts[1] == 168 ||
        parts[0] == 172 && parts[1] in 16..31 ||
        parts[0] == 169 && parts[1] == 254
}

@Composable
internal fun rememberBackupFlow(): BackupFlow {
    val vm: BackupViewModel = koinViewModel()
    val userRepository: UserRepository = koinInject()
    val pureMode: PureModeRepository = koinInject()
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    val tv = LocalDeviceProfile.current.isTv
    var flow: BackupFlow? = null
    val confirm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        flow?.onOwnerChecked(result.resultCode == Activity.RESULT_OK)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        flow?.onLocalNetworkAnswered()
    }
    val remembered = remember(vm, messages, context, tv) {
        BackupFlow(
            vm = vm,
            userRepository = userRepository,
            pureMode = pureMode,
            messages = messages,
            context = context,
            tv = tv,
            confirmDevice = { confirm.launch(it) },
            askLocalNetwork = { permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) },
        )
    }
    flow = remembered

    // 旁边那一栏增删账号后，这里的数量要跟着变
    val accounts by userRepository.accounts.collectAsStateWithLifecycle(emptyList())
    val uids = accounts.map { it.uid }
    LaunchedEffect(remembered, uids) {
        remembered.accountCount = uids.size
        vm.refresh()
    }

    // 读出了内容，选文件和远程列表就可以收起来了
    val opened = vm.locked != null || vm.preview != null
    val output = vm.output
    LaunchedEffect(opened, output) { if (opened || output != null) remembered.close() }

    // 开着弹层时错误写在弹层里，没有弹层就用提示条
    val error = vm.error
    val covered = remembered.step != null || opened
    LaunchedEffect(error, covered) {
        if (error != null && !covered && vm.busy == Busy.None) {
            messages.show(context.loginMessage(error))
            vm.clearError()
        }
    }
    return remembered
}
