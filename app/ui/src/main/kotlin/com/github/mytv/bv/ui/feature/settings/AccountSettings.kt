package com.github.mytv.bv.ui.feature.settings

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.Incognito
import com.github.mytv.bv.util.IncognitoMode
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.ui.PreferenceWrites
import com.github.mytv.bv.ui.feature.accounts.rememberRoleActions
import com.github.mytv.bv.ui.puremode.refreshLaunchersAfterPureModeChanged
import com.github.mytv.bv.viewmodel.UserSwitchViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * 「账号与安全」：多账号管理（AccountsRoute）、用户锁（UserLockRoute）、分开用（AccountRolesRoute）、
 * 备份与恢复（BackupRoute）、无痕模式、纯净模式。
 */
private data class AccountPrefs(
    val incognito: Boolean,
    val disableRcmd: Boolean,
    val teenagersMode: Boolean,
)

@Composable
internal fun AccountSettings(
    onAccounts: () -> Unit,
    onUserLock: () -> Unit,
    onDisablePureMode: () -> Unit,
    onPureModeEnabled: () -> Unit,
    onRoles: () -> Unit = {},
    onBackup: () -> Unit = {},
    container: SettingsContainer,
) {
    val userSwitch: UserSwitchViewModel = koinViewModel()
    val pureModeRepository: PureModeRepository = koinInject()
    val userRepository: UserRepository = koinInject()
    val roles = rememberRoleActions()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initial = rememberPreferenceSnapshot {
        AccountPrefs(
            incognito = Incognito.enabled,
            disableRcmd = Prefs.disableRcmd,
            teenagersMode = Prefs.teenagersMode,
        )
    } ?: return
    var incognito by remember { mutableStateOf(initial.incognito) }
    var disableRcmd by remember { mutableStateOf(initial.disableRcmd) }
    var teenagersMode by remember { mutableStateOf(initial.teenagersMode) }
    // 纯净模式是在单独的验证页里关闭的，开关状态跟着仓库走，不用进页面时的快照
    val pureMode by pureModeRepository.enabledFlow.collectAsStateWithLifecycle(initialValue = pureModeRepository.enabled)
    LaunchedEffect(Unit) { userSwitch.updateData() }

    /**
     * 开启纯净模式：要已登录，且当前账号设有用户锁——那把锁就是防止纯净模式被随手关掉的密码。
     * 没设锁时先去设置用户锁，设置完回来再打开开关。
     */
    val enablePureMode: () -> Unit = {
        when {
            // 账号列表还没读出来时拿不到当前账号的锁，不能当成「没设锁」
            userSwitch.loading -> Unit

            !userRepository.isLogin ->
                Toast.makeText(context, R.string.pure_mode_enable_login_required, Toast.LENGTH_SHORT).show()

            userSwitch.currentUser.lock.isBlank() -> {
                Toast.makeText(context, R.string.pure_mode_enable_lock_required, Toast.LENGTH_SHORT).show()
                onUserLock()
            }

            else -> {
                // 先把锁取出来：userSwitch 的列表在 IO 协程里可能被重新加载
                val lock = userSwitch.currentUser.lock
                scope.launch(Dispatchers.IO) {
                    pureModeRepository.enable(lock)
                    withContext(Dispatchers.Main) {
                        // 刷刷 / 影视的入口没有了，正停在那一页的话导航里已经没有它：回首页
                        onPureModeEnabled()
                    }
                    refreshLaunchersAfterPureModeChanged(context)
                }
            }
        }
    }

    val locked = userSwitch.currentUser.lock.isNotBlank()
    container {
        SettingRows(stringResource(R.string.settings_account_group)) {
            SettingNavRow(
                title = stringResource(R.string.settings_account_manage),
                subtitle = stringResource(R.string.settings_account_count, userSwitch.userDbList.size),
                onClick = onAccounts,
            )
            SettingNavRow(
                title = stringResource(R.string.settings_account_lock),
                subtitle = stringResource(
                    if (locked) R.string.settings_account_lock_on else R.string.settings_account_lock_off
                ),
                onClick = onUserLock,
            )
            SettingNavRow(
                title = stringResource(R.string.account_roles_title),
                subtitle = roles.summary(),
                onClick = onRoles,
            )
            SettingNavRow(
                title = stringResource(R.string.backup_title),
                subtitle = stringResource(R.string.accounts_list_backup_sub),
                onClick = onBackup,
            )
        }

        SettingSwitchRow(
            title = stringResource(R.string.settings_account_incognito),
            subtitle = stringResource(R.string.settings_account_incognito_desc),
            checked = incognito,
            onCheckedChange = {
                incognito = it
                AppScope.launch { Incognito.set(if (it) IncognitoMode.Always else IncognitoMode.Off) }
            },
        )

        SettingSwitchRow(
            title = stringResource(R.string.settings_account_disable_rcmd),
            subtitle = stringResource(R.string.settings_account_disable_rcmd_desc),
            checked = disableRcmd,
            onCheckedChange = {
                disableRcmd = it
                PreferenceWrites.enqueue {
                    Prefs.disableRcmd = it
                    BVApp.instance?.refreshCustomParams()
                }
            },
        )

        SettingSwitchRow(
            title = stringResource(R.string.settings_account_teenagers),
            subtitle = stringResource(R.string.settings_account_teenagers_desc),
            checked = teenagersMode,
            onCheckedChange = {
                teenagersMode = it
                PreferenceWrites.enqueue {
                    Prefs.teenagersMode = it
                    BVApp.instance?.refreshCustomParams()
                }
            },
        )

        // 关闭要输入守护账号的用户锁密码，所以点「关」只是跳到验证页，开关在这里不动
        SettingSwitchRow(
            title = stringResource(R.string.pure_mode),
            subtitle = stringResource(R.string.pure_mode_desc),
            checked = pureMode,
            onCheckedChange = { enable -> if (enable) enablePureMode() else onDisablePureMode() },
        )
    }
}
