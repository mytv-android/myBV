package com.github.mytv.bv.ui.feature.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.backup.BackupFile
import com.github.mytv.bv.backup.BackupItem
import com.github.mytv.bv.backup.RestorePreview
import com.github.mytv.bv.backup.SponsorChange
import com.github.mytv.bv.backup.WebDavConfig
import com.github.mytv.bv.backup.WebDavFile
import com.github.mytv.bv.security.BackupCrypto
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvOverlayStyle
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.files.OpenLocalFile
import com.github.mytv.bv.ui.feature.files.SaveLocalFile
import com.github.mytv.bv.ui.feature.library.SwitchRow
import com.github.mytv.bv.ui.feature.login.LoginDialogFrame
import com.github.mytv.bv.ui.feature.login.LoginError
import com.github.mytv.bv.ui.feature.login.PasswordEye
import com.github.mytv.bv.ui.feature.login.restartApp
import com.github.mytv.bv.ui.feature.offline.offlineSizeText
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.viewmodel.account.BackupViewModel.Busy
import com.github.mytv.bv.viewmodel.account.BackupViewModel.Finished
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 备份页的所有弹层 */
@Composable
internal fun BackupDialogs(flow: BackupFlow) {
    val vm = flow.vm
    val messages = LocalBvMessages.current
    when (val step = flow.step) {
        null -> Unit
        is BackupStep.Password -> NewPasswordDialog(flow, step.toWebDav)
        is BackupStep.Unlock -> key(step) {
            AccountUnlockDialog(
                lock = step.step.lock,
                title = step.step.title,
                onDismiss = flow::close,
                onUnlocked = {
                    flow.close()
                    step.step.then()
                },
            )
        }

        BackupStep.OpenFile -> OpenLocalFile(
            title = stringResource(R.string.backup_open_title),
            extensions = setOf(BackupFile.ENCRYPTED_EXTENSION, BackupFile.PLAIN_EXTENSION),
            maxBytes = BackupFile.MAX_BYTES,
            onOpen = { flow.openFile(it.bytes) },
            onFail = { messages.show(it) },
            onDismiss = flow::close,
        )

        BackupStep.WebDavForm -> WebDavForm(flow)
        BackupStep.Remote -> RemoteDialog(flow)
        BackupStep.Reset -> BvConfirmDialog(
            title = stringResource(R.string.backup_reset_title),
            text = stringResource(R.string.backup_reset_text),
            confirmText = stringResource(R.string.backup_reset_confirm),
            onConfirm = vm::resetSettings,
            onDismiss = flow::close,
        )

        BackupStep.Clear -> ClearDialog(flow)
    }
    vm.output?.let { output ->
        SaveLocalFile(
            fileName = output.fileName,
            content = { output.text },
            onResult = flow::onSaved,
            onDismiss = vm::closeOutput,
        )
    }
    if (vm.locked != null) OldPasswordDialog(flow)
    vm.preview?.let { RestoreDialog(flow, it) }
    vm.finished?.let { FinishedDialog(it) }
}

// ---------- 密码 ----------

@Composable
private fun NewPasswordDialog(flow: BackupFlow, toWebDav: Boolean) {
    val vm = flow.vm
    val context = LocalContext.current
    // 不用 rememberSaveable：密码不能进系统保存的状态
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val missing = (BackupCrypto.MIN_PASSWORD_LENGTH - password.length).coerceAtLeast(0)
    val busy = vm.busy != Busy.None
    val ready = missing == 0 && password == again
    val unprotected = remember { BackupItem.Accounts in vm.selected && context.ownerCheckIntent() == null }
    val submit: () -> Unit = { if (ready && !busy) flow.onPassword(password, toWebDav) }
    LoginDialogFrame(onDismiss = { if (!busy) flow.close() }) {
        Text(stringResource(R.string.backup_password_title), style = BvType.PanelTitle)
        Explain(stringResource(R.string.backup_password_info))
        PasswordField(
            value = password,
            onChange = { password = it },
            label = stringResource(R.string.backup_password_label, BackupCrypto.MIN_PASSWORD_LENGTH),
            visible = visible,
            onVisible = { visible = it },
            error = if (password.isNotEmpty() && missing > 0) {
                stringResource(R.string.backup_password_short, missing)
            } else null,
            imeAction = ImeAction.Next,
        )
        PasswordField(
            value = again,
            onChange = { again = it },
            label = stringResource(R.string.backup_password_again),
            visible = visible,
            onVisible = { visible = it },
            error = if (again.isNotEmpty() && !password.startsWith(again)) {
                stringResource(R.string.backup_password_different)
            } else null,
            onDone = submit,
        )
        if (unprotected) Explain(stringResource(R.string.backup_no_screen_lock))
        LoginError(vm.error)
        Buttons(
            confirm = stringResource(if (toWebDav) R.string.backup_password_upload else R.string.backup_password_save),
            enabled = ready,
            busy = busy,
            onConfirm = submit,
            onCancel = flow::close,
        )
    }
}

@Composable
private fun OldPasswordDialog(flow: BackupFlow) {
    val vm = flow.vm
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val busy = vm.busy != Busy.None
    val submit: () -> Unit = { if (password.isNotEmpty() && !busy) flow.unlockFile(password) }
    LoginDialogFrame(onDismiss = { if (!busy) vm.closeRestore() }) {
        Text(stringResource(R.string.backup_unlock_title), style = BvType.PanelTitle)
        Explain(stringResource(R.string.backup_unlock_info))
        PasswordField(
            value = password,
            onChange = {
                password = it
                vm.clearError()
            },
            label = stringResource(R.string.backup_unlock_label),
            visible = visible,
            onVisible = { visible = it },
            onDone = submit,
        )
        LoginError(vm.error)
        Buttons(
            confirm = stringResource(R.string.backup_unlock_confirm),
            enabled = password.isNotEmpty(),
            busy = busy,
            onConfirm = submit,
            onCancel = vm::closeRestore,
        )
    }
}

@Composable
private fun PasswordField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    onVisible: (Boolean) -> Unit,
    placeholder: String = "",
    error: String? = null,
    imeAction: ImeAction = ImeAction.Done,
    onDone: () -> Unit = {},
) {
    BvTextField(
        value = value,
        onValueChange = onChange,
        label = label,
        placeholder = placeholder,
        error = error,
        keyboardType = KeyboardType.Password,
        imeAction = imeAction,
        onImeAction = onDone,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailing = { PasswordEye(visible, onToggle = { onVisible(!visible) }) },
    )
}

@Composable
private fun Explain(text: String) {
    Text(text, style = BvType.Body, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ColumnScope.Buttons(
    confirm: String,
    enabled: Boolean,
    busy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    extra: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.align(Alignment.End),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) LoadingIndicator()
        extra?.invoke()
        BvButton(
            text = stringResource(R.string.backup_cancel),
            onClick = { if (!busy) onCancel() },
            style = BvButtonStyle.Tonal,
        )
        // 忙的时候只是不响应，按钮变灰的话电视会丢焦点
        BvButton(text = confirm, onClick = { if (!busy) onConfirm() }, enabled = enabled)
    }
}

// ---------- 恢复 ----------

@Composable
private fun RestoreDialog(flow: BackupFlow, preview: RestorePreview) {
    val vm = flow.vm
    val document = preview.document
    val busy = vm.busy != Busy.None
    val chosen = vm.restoring.size
    BvOverlay(
        onDismiss = { if (!busy) vm.closeRestore() },
        style = BvOverlayStyle.Center,
        maxWidth = 600.dp,
        dismissOnOutside = false,
    ) {
        BvOverlayHeader(
            stringResource(R.string.backup_restore_title),
            subtitle = if (document.fromLegacy) {
                stringResource(R.string.backup_restore_from_legacy, document.appVersion)
            } else {
                stringResource(
                    R.string.backup_restore_from,
                    document.deviceName,
                    dateText(document.createdAt),
                    document.appVersion,
                )
            },
        )
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BackupItem.entries.filter { it in document.items }.forEach { item ->
                CheckRow(
                    title = stringResource(item.title),
                    text = changeText(item, preview),
                    checked = item in vm.restoring,
                    onChange = { if (!busy) vm.chooseRestore(item, it) },
                )
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                stringResource(R.string.backup_restore_note),
                style = BvType.Label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LoginError(vm.error)
            Buttons(
                confirm = stringResource(R.string.backup_restore_confirm, chosen),
                enabled = chosen > 0,
                busy = busy,
                onConfirm = flow::restore,
                onCancel = vm::closeRestore,
            )
        }
    }
}

/** 恢复这一项会改什么 */
@Composable
private fun changeText(item: BackupItem, preview: RestorePreview): String = when (item) {
    BackupItem.Settings -> {
        val changed = preview.settingsChanged ?: 0
        when {
            preview.settingsSkipped > 0 ->
                stringResource(R.string.backup_restore_settings_skipped, changed, preview.settingsSkipped)

            changed > 0 -> stringResource(R.string.backup_restore_settings, changed)
            else -> stringResource(R.string.backup_restore_same)
        }
    }

    BackupItem.SearchHistory -> addedText(R.string.backup_restore_searches, preview.searchesAdded)
    BackupItem.Rules -> addedText(R.string.backup_restore_rules, preview.rulesAdded)
    BackupItem.SponsorId -> stringResource(
        when (preview.sponsor) {
            SponsorChange.New -> R.string.backup_restore_sponsor_new
            SponsorChange.Replace -> R.string.backup_restore_sponsor_replace
            SponsorChange.Same, null -> R.string.backup_restore_same
        }
    )

    BackupItem.Accounts -> {
        val added = preview.accountsAdded.orEmpty()
        val updated = preview.accountsUpdated.orEmpty()
        val parts = listOfNotNull(
            if (added.isEmpty()) null else stringResource(R.string.backup_restore_accounts_added, names(added)),
            if (updated.isEmpty()) null else stringResource(R.string.backup_restore_accounts_updated, names(updated)),
        )
        if (parts.isEmpty()) stringResource(R.string.backup_restore_accounts_same)
        else parts.joinToString(stringResource(R.string.backup_restore_sentence_separator))
    }

    BackupItem.WebDav -> stringResource(
        if (preview.webDavReplaces) R.string.backup_restore_web_dav_replace else R.string.backup_restore_web_dav_new,
        preview.webDavHost.orEmpty(),
    )
}

@Composable
private fun addedText(text: Int, count: Int?): String =
    if (count == null || count == 0) stringResource(R.string.backup_restore_same) else stringResource(text, count)

@Composable
private fun names(names: List<String>): String {
    val quoted = names.map { stringResource(R.string.backup_restore_name, it) }
    return quoted.joinToString(stringResource(R.string.backup_restore_name_separator))
}

/** 内存里还是旧数据，要重新打开应用才算完 */
@Composable
private fun FinishedDialog(finished: Finished) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        delay(1_500)
        context.restartApp()
    }
    BvOverlay(onDismiss = {}, style = BvOverlayStyle.Center, dismissOnOutside = false, autoFocus = false) {
        BvOverlayHeader(
            stringResource(
                when (finished) {
                    Finished.Restored -> R.string.backup_done_restored
                    Finished.Reset -> R.string.backup_done_reset
                    Finished.Cleared -> R.string.backup_done_cleared
                }
            ),
            subtitle = stringResource(R.string.backup_done_restarting),
            trailing = { LoadingIndicator() },
        )
    }
}

// ---------- WebDAV ----------

@Composable
private fun WebDavForm(flow: BackupFlow) {
    val vm = flow.vm
    val saved = vm.webDav
    var url by remember { mutableStateOf(saved?.url.orEmpty()) }
    var user by remember { mutableStateOf(saved?.user.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf(saved?.folder ?: WebDavConfig.DEFAULT_FOLDER) }
    var visible by remember { mutableStateOf(false) }

    val typed = WebDavConfig(url.trim(), user.trim(), password, folder.trim())
    // 换了服务器或用户名就不能沿用旧密码，免得把它发到别的地方去
    val sameServer = saved != null && saved.user == typed.user && typed.baseUrl()?.let { new ->
        val old = saved.baseUrl()
        old != null && old.scheme == new.scheme && old.host == new.host && old.port == new.port
    } == true
    val config = if (password.isEmpty() && sameServer) typed.copy(password = saved?.password.orEmpty()) else typed
    val busy = vm.busy != Busy.None
    val ready = config.baseUrl() != null && config.user.isNotEmpty() && config.password.isNotEmpty()
    val submit: () -> Unit = { if (ready && !busy) flow.connect(config) }

    LoginDialogFrame(onDismiss = { if (!busy) flow.close() }) {
        Text(stringResource(R.string.backup_dav_connect), style = BvType.PanelTitle)
        Explain(stringResource(R.string.backup_dav_form_info))
        BvTextField(
            value = url,
            onValueChange = { url = it },
            label = stringResource(R.string.backup_dav_url),
            placeholder = stringResource(R.string.backup_dav_url_hint),
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Next,
        )
        if (typed.baseUrl()?.isHttps == false) {
            Text(
                stringResource(R.string.backup_dav_http),
                style = BvType.Small,
                color = MaterialTheme.colorScheme.error,
            )
        }
        BvTextField(
            value = user,
            onValueChange = { user = it },
            label = stringResource(R.string.backup_dav_user),
            imeAction = ImeAction.Next,
        )
        PasswordField(
            value = password,
            onChange = { password = it },
            label = stringResource(R.string.backup_dav_password),
            placeholder = if (sameServer) stringResource(R.string.backup_dav_password_keep) else "",
            visible = visible,
            onVisible = { visible = it },
            imeAction = ImeAction.Next,
        )
        BvTextField(
            value = folder,
            onValueChange = { folder = it },
            label = stringResource(R.string.backup_dav_folder),
            onImeAction = submit,
        )
        LoginError(vm.error)
        Buttons(
            confirm = stringResource(R.string.backup_dav_save),
            enabled = ready,
            busy = busy,
            onConfirm = submit,
            onCancel = flow::close,
            extra = if (saved == null) null else {
                {
                    BvButton(
                        text = stringResource(R.string.backup_dav_forget),
                        onClick = { if (!busy) flow.forgetWebDav() },
                        style = BvButtonStyle.Outlined,
                    )
                }
            },
        )
    }
}

@Composable
private fun RemoteDialog(flow: BackupFlow) {
    val vm = flow.vm
    val tv = LocalDeviceProfile.current.isTv
    val files = vm.remote
    val error = vm.error
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { flow.loadRemote() }
    // 读到列表或删掉一份之后，焦点放回第一份上
    LaunchedEffect(files?.size) {
        if (!tv || files.isNullOrEmpty()) return@LaunchedEffect
        withFrameNanos { }
        first.tryRequestFocus()
    }
    BvOverlay(onDismiss = flow::close) {
        BvOverlayHeader(
            stringResource(R.string.backup_dav_remote),
            subtitle = vm.webDav?.place(),
            trailing = if (vm.busy != Busy.None && files != null) {
                { LoadingIndicator() }
            } else null,
        )
        if (files == null && error == null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) { LoadingIndicator() }
        }
        if (error != null) {
            LoginError(error, Modifier.padding(vertical = 8.dp))
            if (files == null) {
                BvButton(text = stringResource(R.string.backup_dav_retry), onClick = flow::loadRemote)
            }
        }
        if (files != null && files.isEmpty()) {
            Text(
                stringResource(R.string.backup_dav_empty),
                style = BvType.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        LazyColumn(
            Modifier.weight(1f, fill = false),
            contentPadding = PaddingValues(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(files.orEmpty(), key = { _, file -> file.name }) { index, file ->
                BvListItem(
                    title = file.name,
                    modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
                    subtitle = file.detail(),
                    icon = painterResource(if (file.encrypted) R.drawable.ic_lock_24 else R.drawable.ic_description_24),
                    onClick = { flow.fileMenu = file },
                    contentPadding = RowPadding,
                    focusScale = 1.03f,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        BvButton(
            text = stringResource(R.string.backup_dav_close),
            onClick = flow::close,
            style = BvButtonStyle.Tonal,
            modifier = Modifier.align(Alignment.End),
        )
    }
    flow.fileMenu?.let { file ->
        BvActionMenu(
            title = file.name,
            subtitle = file.detail(),
            onDismiss = { flow.fileMenu = null },
            actions = listOf(
                BvAction(
                    stringResource(R.string.backup_dav_restore),
                    R.drawable.ic_settings_backup_restore_24,
                    description = stringResource(R.string.backup_open_sub),
                ) { flow.openRemote(file) },
                BvAction(stringResource(R.string.backup_dav_delete), R.drawable.ic_delete_outline_24, danger = true) {
                    flow.fileDelete = file
                },
            ),
        )
    }
    flow.fileDelete?.let { file ->
        BvConfirmDialog(
            title = stringResource(R.string.backup_dav_delete_title),
            text = stringResource(R.string.backup_dav_delete_text, file.name),
            confirmText = stringResource(R.string.backup_dav_delete_confirm),
            onConfirm = { flow.deleteRemote(file) },
            onDismiss = { flow.fileDelete = null },
        )
    }
}

private val WebDavFile.encrypted: Boolean
    get() = name.endsWith(".${BackupFile.ENCRYPTED_EXTENSION}", ignoreCase = true)

@Composable
private fun WebDavFile.detail(): String = listOfNotNull(
    modifiedAt.takeIf { it > 0L }?.let { dateText(it) },
    offlineSizeText(size),
    stringResource(if (encrypted) R.string.backup_dav_encrypted else R.string.backup_dav_plain),
).joinToString(" · ")

private fun dateText(at: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(at))

// ---------- 清空 ----------

@Composable
private fun ClearDialog(flow: BackupFlow) {
    val vm = flow.vm
    val offline = vm.offline
    var deleteOffline by remember { mutableStateOf(false) }
    val base = stringResource(R.string.backup_clear_text, flow.accountCount)
    BvConfirmDialog(
        title = stringResource(R.string.backup_clear_title),
        text = if (offline.count > 0 && !deleteOffline) {
            base + "\n" + stringResource(R.string.backup_clear_offline_keep, offline.count)
        } else base,
        confirmText = stringResource(R.string.backup_clear_confirm),
        onConfirm = { vm.clearLocalData(deleteOffline) },
        onDismiss = flow::close,
        extra = if (offline.count == 0) null else {
            {
                SwitchRow(
                    title = stringResource(R.string.backup_clear_offline),
                    subtitle = stringResource(
                        R.string.backup_clear_offline_sub,
                        offline.count,
                        offlineSizeText(offline.bytes),
                    ),
                    icon = R.drawable.ic_delete_outline_24,
                    checked = deleteOffline,
                    onChange = { deleteOffline = it },
                )
            }
        },
    )
}
