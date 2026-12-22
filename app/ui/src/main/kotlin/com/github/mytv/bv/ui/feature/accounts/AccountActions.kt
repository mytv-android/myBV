package com.github.mytv.bv.ui.feature.accounts

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.AuthData
import com.github.mytv.bv.entity.BvScheme
import com.github.mytv.bv.entity.db.UserDB
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.SwitchRow
import com.github.mytv.bv.ui.feature.login.AppAuthDialog
import com.github.mytv.bv.ui.feature.login.LoginError
import com.github.mytv.bv.ui.feature.login.loginMessage
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.viewmodel.UserSwitchViewModel
import com.github.mytv.bv.viewmodel.account.LoginDevicesViewModel
import com.github.mytv.bv.viewmodel.login.QrLoginViewModel
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.google.zxing.qrcode.encoder.Encoder
import dev.aaa1115910.m3qrcode.QrInk
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import kotlin.math.floor

private val logger = KotlinLogging.logger("AccountActions")

/** 账号二维码多久失效 */
private const val TransferSeconds = 60

/** 正在对账号做的事，对应一个弹层 */
internal sealed interface AccountStep {
    class Menu(val user: UserDB) : AccountStep
    class Unlock(val lock: String, val title: String, val then: () -> Unit) : AccountStep
    class Devices(val user: UserDB) : AccountStep
    class AppAuth(val user: UserDB) : AccountStep
    class Remove(val user: UserDB) : AccountStep
    class SignOutFailed(val user: UserDB, val reason: String) : AccountStep
}

/**
 * 一张账号二维码。[text] 里是登录凭证，只在显示的时候留在内存里。
 *
 * @param deadline 失效时刻，按 [SystemClock.elapsedRealtime] 算
 */
internal class TransferCode(val user: UserDB, val text: String, val deadline: Long)

/** 对账号能做的事，各种布局的账号列表共用。弹层由 [AccountDialogs] 画 */
@Stable
internal class AccountActions(
    private val vm: UserSwitchViewModel,
    private val userRepository: UserRepository,
    private val pureMode: PureModeRepository,
    private val messages: BvMessages,
    private val context: Context,
    private val scope: CoroutineScope,
    private val onLogin: () -> Unit,
    private val onSwitched: () -> Unit,
) {
    var busy by mutableStateOf(false)
        private set
    var step by mutableStateOf<AccountStep?>(null)
    var transfer by mutableStateOf<TransferCode?>(null)
        private set

    /** 没有 App 授权的账号 */
    var withoutAppAuth by mutableStateOf(emptySet<Long>())

    fun isCurrent(user: UserDB): Boolean = user.uid == userRepository.uid

    /** 点一下：换成这个账号；已经是它就打开菜单 */
    fun click(user: UserDB) {
        when {
            isCurrent(user) -> openMenu(user)
            user.expired -> onLogin()
            else -> unlocked(user) { switchTo(user) }
        }
    }

    fun openMenu(user: UserDB) {
        step = AccountStep.Menu(user)
    }

    fun login() = onLogin()

    /** 上了锁的账号先验证密码 */
    fun unlocked(user: UserDB, then: () -> Unit) {
        if (user.lock.isBlank()) {
            then()
        } else {
            step = AccountStep.Unlock(
                lock = user.lock,
                title = context.getString(R.string.accounts_list_unlock_title, user.username),
                then = then,
            )
        }
    }

    private fun switchTo(user: UserDB) = perform {
        vm.switchUser(user)
        messages.show(context.getString(R.string.accounts_list_switched, user.username))
        onSwitched()
    }

    fun showDevices(user: UserDB) {
        // 当前账号打开应用时已经验证过了
        if (isCurrent(user)) step = AccountStep.Devices(user)
        else unlocked(user) { step = AccountStep.Devices(user) }
    }

    /** 每次出码都要重新验证：码过期后屏幕前的可能已经不是同一个人了 */
    fun bringToPhone(user: UserDB) = unlocked(user) {
        perform {
            val code = withContext(Dispatchers.IO) {
                val saved = userRepository.findUserByUid(user.uid) ?: return@withContext null
                val auth = runCatching { AuthData.fromJson(saved.auth) }.getOrNull()
                    ?.takeIf { it.sessData.isNotBlank() }
                    ?: return@withContext null
                val expiresAt = System.currentTimeMillis() + TransferSeconds * 1000L
                TransferCode(
                    user = saved,
                    text = BvScheme.QrToken(saved.username, auth, expiresAt).buildUri(),
                    deadline = SystemClock.elapsedRealtime() + TransferSeconds * 1000L,
                )
            }
            transfer = code
            if (code == null) messages.show(context.getString(R.string.accounts_transfer_unreadable))
        }
    }

    fun closeTransfer() {
        transfer = null
    }

    fun onAppAuthorized() {
        messages.show(context.getString(R.string.login_auth_done))
        perform { vm.updateUserDbList() }
    }

    /**
     * 移除账号。纯净模式的守护账号要先验证它的用户锁，否则删掉账号就能绕过密码。
     *
     * @param signOut 同时退出服务端登录；失败时账号留在本机，由用户决定下一步
     */
    fun remove(user: UserDB, signOut: Boolean) {
        val lock = pureMode.guardLock
        if (pureMode.isGuardUser(user.uid) && lock.isNotBlank()) {
            step = AccountStep.Unlock(
                lock = lock,
                title = context.getString(R.string.pure_mode_verify_delete, user.username),
                then = { doRemove(user, signOut) },
            )
        } else {
            doRemove(user, signOut)
        }
    }

    private fun doRemove(user: UserDB, signOut: Boolean) = perform(
        onError = { error ->
            if (signOut) step = AccountStep.SignOutFailed(user, context.loginMessage(error))
            else messages.show(context.loginMessage(error))
        },
    ) {
        if (transfer?.user?.uid == user.uid) transfer = null
        vm.removeUser(user, signOut)
        messages.show(
            context.getString(
                if (signOut) R.string.accounts_remove_done_sign_out else R.string.accounts_remove_done,
                user.username,
            )
        )
    }

    private fun perform(
        onError: (Throwable) -> Unit = { messages.show(context.loginMessage(it)) },
        block: suspend () -> Unit,
    ) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fInfo { "Account action failed: ${e.javaClass.simpleName}" }
                onError(e)
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun rememberAccountActions(
    vm: UserSwitchViewModel,
    onLogin: () -> Unit,
    onSwitched: () -> Unit,
): AccountActions {
    val userRepository: UserRepository = koinInject()
    val pureMode: PureModeRepository = koinInject()
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val login by rememberUpdatedState(onLogin)
    val switched by rememberUpdatedState(onSwitched)
    val actions = remember(vm, messages, context) {
        AccountActions(
            vm = vm,
            userRepository = userRepository,
            pureMode = pureMode,
            messages = messages,
            context = context,
            scope = scope,
            onLogin = { login() },
            onSwitched = { switched() },
        )
    }
    val users = vm.userDbList.toList()
    LaunchedEffect(actions, users) {
        actions.withoutAppAuth = withContext(Dispatchers.Default) {
            users.filterNot { it.expired }
                .filter { user -> runCatching { AuthData.fromJson(user.auth).accessToken.isBlank() }.getOrDefault(false) }
                .map { it.uid }
                .toSet()
        }
    }
    return actions
}

// ---------- 弹层 ----------

/** @param inlineTransfer 二维码由页面自己显示（电视右侧的卡片），不弹出来 */
@Composable
internal fun AccountDialogs(actions: AccountActions, inlineTransfer: Boolean) {
    val close = { actions.step = null }
    when (val step = actions.step) {
        null -> Unit
        is AccountStep.Menu -> AccountMenu(actions, step.user, close)
        is AccountStep.Unlock -> key(step) {
            AccountUnlockDialog(
                lock = step.lock,
                title = step.title,
                onDismiss = close,
                onUnlocked = {
                    actions.step = null
                    step.then()
                },
            )
        }

        is AccountStep.Devices -> LoginDevicesDialog(step.user, close)
        is AccountStep.AppAuth -> {
            val qr: QrLoginViewModel = koinViewModel()
            AppAuthDialog(qr, uid = step.user.uid, startNow = true) { authorized ->
                actions.step = null
                if (authorized) actions.onAppAuthorized()
            }
        }

        is AccountStep.Remove -> RemoveDialog(actions, step.user, close)
        is AccountStep.SignOutFailed -> BvConfirmDialog(
            title = stringResource(R.string.accounts_remove_failed_title),
            text = stringResource(R.string.accounts_remove_failed_text, step.reason.trimEnd('。')),
            confirmText = stringResource(R.string.accounts_remove_failed_local),
            dismissText = stringResource(R.string.accounts_remove_failed_keep),
            onConfirm = { actions.remove(step.user, signOut = false) },
            onDismiss = close,
        )
    }
    val code = actions.transfer
    if (!inlineTransfer && code != null) {
        BvOverlay(onDismiss = actions::closeTransfer) {
            BvOverlayHeader(stringResource(R.string.accounts_transfer_title), subtitle = code.user.username)
            TransferContent(
                code = code,
                onAgain = { actions.bringToPhone(code.user) },
                onClose = actions::closeTransfer,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun AccountMenu(actions: AccountActions, user: UserDB, onDismiss: () -> Unit) {
    val current = actions.isCurrent(user)
    val tv = LocalDeviceProfile.current.isTv
    val items = buildList {
        if (user.expired) {
            add(BvAction(stringResource(R.string.accounts_menu_login), R.drawable.ic_person_24) { actions.login() })
        } else {
            if (!current) {
                add(BvAction(stringResource(R.string.accounts_menu_switch), R.drawable.ic_check_24) { actions.click(user) })
            }
            add(
                BvAction(
                    stringResource(if (tv) R.string.accounts_menu_transfer else R.string.accounts_menu_transfer_other),
                    R.drawable.ic_qr_code_24,
                    description = stringResource(R.string.accounts_menu_transfer_sub),
                ) { actions.bringToPhone(user) }
            )
            if (user.uid in actions.withoutAppAuth) {
                add(
                    BvAction(
                        stringResource(R.string.accounts_menu_app_auth),
                        R.drawable.ic_key_24,
                        description = stringResource(R.string.accounts_menu_app_auth_sub),
                    ) { actions.step = AccountStep.AppAuth(user) }
                )
            }
            add(
                BvAction(stringResource(R.string.accounts_menu_devices), R.drawable.ic_devices_24) {
                    actions.showDevices(user)
                }
            )
        }
        add(
            BvAction(
                stringResource(R.string.accounts_menu_remove),
                R.drawable.ic_person_remove_24,
                danger = true,
            ) { actions.step = AccountStep.Remove(user) }
        )
    }
    BvActionMenu(
        actions = items,
        onDismiss = onDismiss,
        title = user.username,
        subtitle = accountSubtitle(user, current),
    )
}

@Composable
private fun RemoveDialog(actions: AccountActions, user: UserDB, onDismiss: () -> Unit) {
    var signOut by remember { mutableStateOf(false) }
    BvConfirmDialog(
        title = stringResource(R.string.accounts_remove_title, user.username),
        text = stringResource(R.string.accounts_remove_message),
        confirmText = stringResource(R.string.accounts_remove_confirm),
        onConfirm = { actions.remove(user, signOut) },
        onDismiss = onDismiss,
        // 登录已经失效的没有凭证可退
        extra = if (user.expired) null else {
            {
                SwitchRow(
                    title = stringResource(R.string.accounts_remove_sign_out),
                    subtitle = stringResource(R.string.accounts_remove_sign_out_sub),
                    icon = R.drawable.ic_logout_24,
                    checked = signOut,
                    onChange = { signOut = it },
                )
            }
        },
    )
}

/** 二维码、剩余时间，过期后可以再生成一张 */
@Composable
internal fun TransferContent(
    code: TransferCode,
    onAgain: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tv = LocalDeviceProfile.current.isTv
    val scheme = MaterialTheme.colorScheme
    val left by produceState(TransferSeconds, code) {
        while (true) {
            val ms = code.deadline - SystemClock.elapsedRealtime()
            value = ((ms + 999) / 1000).toInt().coerceAtLeast(0)
            if (ms <= 0L) break
            delay(250)
        }
    }
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier
                .size(if (tv) 220.dp else 240.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(if (left > 0) Color.White else scheme.surfaceContainerHighest)
                .padding(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (left > 0) {
                DenseQr(code.text, Modifier.fillMaxSize())
            } else {
                Text(
                    stringResource(R.string.accounts_transfer_expired),
                    style = BvType.BodyBold,
                    color = scheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Text(
            stringResource(if (tv) R.string.accounts_transfer_info else R.string.accounts_transfer_info_other),
            style = BvType.Body,
            color = scheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (left > 0) {
            Text(
                stringResource(R.string.accounts_transfer_left, left),
                style = BvType.Label,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // 电视按返回键就能收起，卡片里只在过期后才放按钮
            if (left == 0 || !tv) {
                BvButton(
                    text = stringResource(R.string.accounts_transfer_close),
                    onClick = onClose,
                    style = BvButtonStyle.Tonal,
                )
            }
            if (left == 0) BvButton(text = stringResource(R.string.accounts_transfer_again), onClick = onAgain)
        }
    }
}

/**
 * 点很密的二维码。凭证有几百个字符，带动画和花纹的那种手机扫不出来，这里只画方块，
 * 每个点对齐到整像素。
 */
@Composable
private fun DenseQr(content: String, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.accounts_transfer_code)
    val matrix by produceState<ByteMatrix?>(null, content) {
        value = withContext(Dispatchers.Default) {
            runCatching { Encoder.encode(content, ErrorCorrectionLevel.L).matrix }.getOrNull()
        }
    }
    Canvas(modifier.semantics { contentDescription = description }) {
        val dots = matrix ?: return@Canvas
        val cell = floor(size.minDimension / dots.width).coerceAtLeast(1f)
        val start = floor((size.minDimension - cell * dots.width) / 2f)
        for (y in 0 until dots.height) {
            for (x in 0 until dots.width) {
                if (dots.get(x, y).toInt() == 1) {
                    drawRect(QrInk, topLeft = Offset(start + x * cell, start + y * cell), size = Size(cell, cell))
                }
            }
        }
    }
}

@Composable
private fun LoginDevicesDialog(user: UserDB, onDismiss: () -> Unit) {
    val vm: LoginDevicesViewModel = koinViewModel()
    val tv = LocalDeviceProfile.current.isTv
    val scheme = MaterialTheme.colorScheme
    LaunchedEffect(user.uid) { vm.load(user) }
    BvOverlay(onDismiss = onDismiss) {
        BvOverlayHeader(stringResource(R.string.accounts_devices_title), subtitle = user.username)
        val devices = vm.devices
        val error = vm.error
        when {
            error != null -> Column(
                Modifier.padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LoginError(error)
                BvButton(text = stringResource(R.string.accounts_devices_retry), onClick = { vm.load(user) })
            }

            devices == null -> Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) { LoadingIndicator() }

            devices.isEmpty() -> Text(
                stringResource(R.string.accounts_devices_empty),
                style = BvType.Body,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )

            else -> LazyColumn(
                Modifier.weight(1f, fill = false),
                contentPadding = PaddingValues(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(devices) { device ->
                    BvListItem(
                        title = device.name.ifBlank { stringResource(R.string.accounts_devices_unknown) },
                        subtitle = listOf(device.lastLogin, device.source).filter { it.isNotBlank() }.joinToString(" · "),
                        selected = device.current,
                        contentPadding = RowPadding,
                        // 电视要靠焦点往下滚，点了没有动作
                        onClick = if (tv) ({}) else null,
                        trailing = if (device.current) {
                            { Text(stringResource(R.string.accounts_devices_current), style = BvType.Label) }
                        } else null,
                        focusScale = 1.03f,
                    )
                }
            }
        }
        Text(
            stringResource(R.string.accounts_devices_info),
            style = BvType.Label,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp, bottom = 12.dp),
        )
        BvButton(
            text = stringResource(R.string.accounts_devices_close),
            onClick = onDismiss,
            style = BvButtonStyle.Tonal,
            modifier = Modifier.align(Alignment.End),
        )
    }
}
