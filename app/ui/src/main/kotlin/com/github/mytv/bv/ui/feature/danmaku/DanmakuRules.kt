package com.github.mytv.bv.ui.feature.danmaku

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.player.danmaku.DanmakuFilter
import com.github.mytv.bv.repository.DanmakuRule
import com.github.mytv.bv.repository.DanmakuRuleStore
import com.github.mytv.bv.repository.DanmakuRuleType
import com.github.mytv.bv.repository.DanmakuRulesState
import com.github.mytv.bv.repository.danmakuUserHash
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvAction
import com.github.mytv.bv.ui.designsystem.component.BvActionMenu
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvSwitch
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.files.OpenLocalFile
import com.github.mytv.bv.ui.feature.files.SaveLocalFile
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.util.AppScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private const val EXPORT_NAME = "myBV-danmaku-rules.xml"
private const val MAX_IMPORT_BYTES = 2 * 1024 * 1024

/** 规则页和播放器里的规则弹层共用：正在看哪一类，正在对哪条规则做什么。 */
@Stable
internal class DanmakuRulesController(
    val store: DanmakuRuleStore,
    val gate: WriteGate,
    private val messages: BvMessages,
    private val context: Context,
) {
    var type by mutableStateOf(DanmakuRuleType.Keyword)
    internal var adding by mutableStateOf(false)
    internal var menuRule by mutableStateOf<DanmakuRule?>(null)
    internal var editing by mutableStateOf<DanmakuRule?>(null)
    internal var deleting by mutableStateOf<DanmakuRule?>(null)
    internal var transferring by mutableStateOf(false)
    internal var importing by mutableStateOf(false)
    internal var exporting by mutableStateOf(false)

    fun add() {
        adding = true
    }

    fun setEnabled(rule: DanmakuRule, enabled: Boolean) {
        AppScope.launch { store.setEnabled(rule, enabled) }
    }

    fun setSync(on: Boolean) {
        AppScope.launch { store.setSyncToAccount(on) }
    }

    fun refresh() {
        AppScope.launch { store.refresh(force = true) }
    }

    /** 账号规则删了网页端也没有了，要先确认；本机规则直接删，给一次撤销。 */
    fun delete(rule: DanmakuRule) {
        if (rule.inAccount) {
            deleting = rule
            return
        }
        AppScope.launch {
            store.remove(null, rule)
            messages.show(context.getString(R.string.dm_deleted), context.getString(R.string.common_undo), 5_000L) {
                AppScope.launch { runCatching { store.add(null, rule.type, rule.pattern, rule.note) } }
            }
        }
    }

    internal fun deleteFromAccount(rule: DanmakuRule) =
        gate.run(success = context.getString(R.string.dm_deleted)) { store.remove(it, rule) }

    internal fun importFile(bytes: ByteArray) {
        AppScope.launch {
            val text = try {
                val added = store.importRules(bytes.decodeToString())
                if (added > 0) context.getString(R.string.dm_imported, added)
                else context.getString(R.string.dm_imported_none)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.userMessage()
            }
            messages.show(text)
        }
    }

    internal fun show(text: String) = messages.show(text)
}

@Composable
internal fun rememberDanmakuRulesController(): DanmakuRulesController {
    val store: DanmakuRuleStore = koinInject()
    val gate = LocalWriteGate.current
    val messages = LocalBvMessages.current
    val context = LocalContext.current
    LaunchedEffect(store) { store.refresh() }
    return remember(store, gate, messages, context) { DanmakuRulesController(store, gate, messages, context) }
}

/** 播放器里的规则：不离开视频，在弹层里改完马上生效。 */
@Composable
internal fun DanmakuRulesOverlay(onDismiss: () -> Unit) {
    val controller = rememberDanmakuRulesController()
    val state by controller.store.state.collectAsState()
    BvOverlay(onDismiss = onDismiss, maxWidth = 560.dp, tvWidth = 440.dp) {
        BvOverlayHeader(stringResource(R.string.dm_rules_title), trailing = { AddRuleButton(controller) })
        RuleTypeChips(controller, state, Modifier.padding(bottom = 10.dp))
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ruleItems(controller, state)
            item(key = "sync") { SyncRow(controller, state) }
            item(key = "transfer") { TransferRow(controller) }
        }
    }
    DanmakuRulesSheets(controller)
}

@Composable
internal fun AddRuleButton(controller: DanmakuRulesController, modifier: Modifier = Modifier) {
    BvIconButton(
        icon = painterResource(R.drawable.ic_add_24),
        contentDescription = stringResource(R.string.dm_rule_add),
        onClick = controller::add,
        modifier = modifier,
        style = BvIconButtonStyle.Tonal,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RuleTypeChips(controller: DanmakuRulesController, state: DanmakuRulesState, modifier: Modifier = Modifier) {
    val counts = remember(state.rules) { state.rules.groupingBy { it.type }.eachCount() }
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DanmakuRuleType.entries.forEach { type ->
            BvChip(
                text = stringResource(R.string.dm_type_count, ruleTypeName(type), counts[type] ?: 0),
                selected = type == controller.type,
                onClick = { controller.type = type },
            )
        }
    }
}

@Composable
private fun ruleTypeName(type: DanmakuRuleType): String = stringResource(
    when (type) {
        DanmakuRuleType.Keyword -> R.string.dm_type_keyword
        DanmakuRuleType.Regex -> R.string.dm_type_regex
        DanmakuRuleType.User -> R.string.dm_type_user
    }
)

/** 当前这一类的规则，最上面是账号核对失败的提示。 */
internal fun LazyListScope.ruleItems(controller: DanmakuRulesController, state: DanmakuRulesState) {
    if (state.refreshFailed) {
        item(key = "refresh-failed") {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.dm_refresh_failed),
                    modifier = Modifier.weight(1f),
                    style = BvType.Label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BvButton(
                    stringResource(R.string.common_retry),
                    onClick = controller::refresh,
                    style = BvButtonStyle.Outlined,
                )
            }
        }
    }
    val rules = state.rules.filter { it.type == controller.type }
    if (rules.isEmpty()) {
        item(key = "empty") {
            Text(
                stringResource(
                    when {
                        state.refreshing -> R.string.dm_refreshing
                        controller.type == DanmakuRuleType.Keyword -> R.string.dm_empty_keyword
                        controller.type == DanmakuRuleType.Regex -> R.string.dm_empty_regex
                        else -> R.string.dm_empty_user
                    }
                ),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
                style = BvType.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    items(rules, key = { it.key }) { rule -> RuleRow(rule, controller) }
}

@Composable
private fun RuleRow(rule: DanmakuRule, controller: DanmakuRulesController) {
    val isTv = LocalDeviceProfile.current.isTv
    val broken = remember(rule) {
        rule.type == DanmakuRuleType.Regex && DanmakuFilter.compile(rule.pattern).isFailure
    }
    BvListItem(
        title = ruleTitle(rule),
        subtitle = stringResource(
            when {
                broken -> R.string.dm_rule_broken
                !rule.inAccount -> R.string.dm_rule_local
                rule.enabled -> R.string.dm_rule_account
                else -> R.string.dm_rule_account_off
            }
        ),
        titleStyle = if (rule.type == DanmakuRuleType.User) BvType.BodyBold
        else BvType.BodyBold.copy(fontFamily = FontFamily.Monospace),
        onClick = { controller.menuRule = rule },
        focusScale = 1.03f,
        trailing = {
            // 电视上一行只有一个焦点，开关放进操作菜单
            BvSwitch(
                checked = rule.enabled,
                onCheckedChange = if (isTv) null else ({ on -> controller.setEnabled(rule, on) }),
            )
        },
    )
}

@Composable
private fun ruleTitle(rule: DanmakuRule): String = when {
    rule.type != DanmakuRuleType.User -> rule.display
    rule.note.startsWith(UID_NOTE) -> rule.note
    rule.note.isNotEmpty() -> stringResource(R.string.dm_rule_user_said, rule.note)
    else -> stringResource(R.string.dm_rule_user_hash, rule.pattern)
}

private const val UID_NOTE = "UID "

@Composable
internal fun SyncRow(controller: DanmakuRulesController, state: DanmakuRulesState, modifier: Modifier = Modifier) {
    val loggedIn = controller.gate.isLoggedIn
    SwitchItem(
        title = stringResource(R.string.dm_sync),
        subtitle = stringResource(if (loggedIn) R.string.dm_sync_desc else R.string.dm_sync_login),
        checked = loggedIn && state.syncToAccount,
        onChange = { on -> controller.gate.withLogin { controller.setSync(on) } },
        modifier = modifier,
        icon = R.drawable.ic_cloud_24,
    )
}

@Composable
internal fun TransferRow(controller: DanmakuRulesController, modifier: Modifier = Modifier) {
    BvListItem(
        title = stringResource(R.string.dm_transfer),
        subtitle = stringResource(R.string.dm_transfer_desc),
        icon = painterResource(R.drawable.ic_file_download_24),
        onClick = { controller.transferring = true },
        modifier = modifier,
        focusScale = 1.03f,
        trailing = { Icon(painterResource(R.drawable.ic_chevron_right_24), contentDescription = null) },
    )
}

/** 整行可点的开关：触屏点哪里都行，电视上整行一个焦点。 */
@Composable
internal fun SwitchItem(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: Int? = null,
) {
    BvListItem(
        title = title,
        subtitle = subtitle,
        icon = icon?.let { painterResource(it) },
        onClick = { onChange(!checked) },
        modifier = modifier,
        focusScale = 1.03f,
        trailing = { BvSwitch(checked = checked, onCheckedChange = null) },
    )
}

/** 规则页的各个弹层。 */
@Composable
internal fun DanmakuRulesSheets(controller: DanmakuRulesController) {
    val state by controller.store.state.collectAsState()
    if (controller.adding) {
        RuleEditor(controller, state, rule = null, onDismiss = { controller.adding = false })
    }
    controller.editing?.let { rule ->
        RuleEditor(controller, state, rule = rule, onDismiss = { controller.editing = null })
    }
    controller.menuRule?.let { rule ->
        val edit = stringResource(R.string.dm_edit)
        val delete = stringResource(R.string.dm_delete)
        val toggle = stringResource(if (rule.enabled) R.string.dm_rule_turn_off else R.string.dm_rule_turn_on)
        val toggleNote = if (rule.inAccount) stringResource(R.string.dm_rule_toggle_account) else null
        BvActionMenu(
            title = ruleTitle(rule),
            onDismiss = { controller.menuRule = null },
            actions = buildList {
                add(
                    BvAction(
                        toggle,
                        if (rule.enabled) R.drawable.ic_visibility_24 else R.drawable.ic_visibility_off_24,
                        description = toggleNote,
                    ) { controller.setEnabled(rule, !rule.enabled) }
                )
                if (rule.type != DanmakuRuleType.User) {
                    add(BvAction(edit, R.drawable.ic_edit_24) { controller.editing = rule })
                }
                add(BvAction(delete, R.drawable.ic_delete_24, danger = true) { controller.delete(rule) })
            },
        )
    }
    controller.deleting?.let { rule ->
        BvConfirmDialog(
            title = stringResource(R.string.dm_delete_title),
            text = stringResource(R.string.dm_delete_text, ruleTitle(rule)),
            confirmText = stringResource(R.string.dm_delete),
            onConfirm = { controller.deleteFromAccount(rule) },
            onDismiss = { controller.deleting = null },
        )
    }
    if (controller.transferring) {
        BvActionMenu(
            title = stringResource(R.string.dm_transfer),
            subtitle = stringResource(R.string.dm_transfer_format),
            onDismiss = { controller.transferring = false },
            actions = listOf(
                BvAction(
                    stringResource(R.string.dm_import),
                    R.drawable.ic_file_open_24,
                    description = stringResource(R.string.dm_import_desc),
                ) { controller.importing = true },
                BvAction(
                    stringResource(R.string.dm_export),
                    R.drawable.ic_save_24,
                    description = stringResource(R.string.dm_export_desc, state.rules.size),
                    enabled = state.rules.isNotEmpty(),
                ) { controller.exporting = true },
            ),
        )
    }
    if (controller.importing) {
        OpenLocalFile(
            title = stringResource(R.string.dm_import),
            extensions = setOf("xml"),
            maxBytes = MAX_IMPORT_BYTES,
            onOpen = { controller.importFile(it.bytes) },
            onFail = controller::show,
            onDismiss = { controller.importing = false },
        )
    }
    if (controller.exporting) {
        SaveLocalFile(
            fileName = EXPORT_NAME,
            content = controller.store::export,
            onResult = controller::show,
            onDismiss = { controller.exporting = false },
        )
    }
}

/** 加一条或改一条规则。正则写错时当场标出来，不让保存。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditor(
    controller: DanmakuRulesController,
    state: DanmakuRulesState,
    rule: DanmakuRule?,
    onDismiss: () -> Unit,
) {
    val submit = rememberSheetSubmit()
    val gate = controller.gate
    var type by remember { mutableStateOf(rule?.type ?: controller.type) }
    var input by remember { mutableStateOf(rule?.display.orEmpty()) }
    var toAccount by remember { mutableStateOf(rule?.inAccount ?: (gate.isLoggedIn && state.syncToAccount)) }
    val uidOnly = stringResource(R.string.dm_uid_only)
    val tooLong = stringResource(R.string.dm_too_long, DanmakuRuleStore.MAX_PATTERN_LENGTH)
    val parsed: Result<String> = remember(type, input) {
        val text = input.trim()
        when {
            type == DanmakuRuleType.User -> {
                val uid = text.toLongOrNull()?.takeIf { it > 0L && text.all(Char::isDigit) }
                if (uid != null) Result.success(danmakuUserHash(uid))
                else Result.failure<String>(IllegalArgumentException(uidOnly))
            }

            text.length > DanmakuRuleStore.MAX_PATTERN_LENGTH ->
                Result.failure<String>(IllegalArgumentException(tooLong))

            else -> DanmakuRuleStore.normalize(type, text)
        }
    }
    val save: () -> Unit = {
        parsed.getOrNull()?.let { pattern ->
            val note = if (type == DanmakuRuleType.User) UID_NOTE + input.trim() else ""
            gate.withAccount(toAccount) { account ->
                submit.run(
                    onDone = {
                        controller.type = type
                        onDismiss()
                    },
                ) {
                    if (rule == null) controller.store.add(account, type, pattern, note)
                    else controller.store.update(account, rule, pattern)
                }
            }
        }
    }
    BvOverlay(onDismiss = onDismiss) {
        BvOverlayHeader(
            stringResource(if (rule == null) R.string.dm_rule_add else R.string.dm_rule_edit),
            subtitle = if (rule?.inAccount == true) stringResource(R.string.dm_rule_edit_account) else null,
        )
        SheetBody {
            if (rule == null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DanmakuRuleType.entries.forEach { option ->
                        BvChip(
                            text = ruleTypeName(option),
                            selected = option == type,
                            onClick = {
                                type = option
                                submit.clearError()
                            },
                        )
                    }
                }
            }
            BvTextField(
                value = input,
                onValueChange = {
                    input = it
                    submit.clearError()
                },
                placeholder = stringResource(
                    when (type) {
                        DanmakuRuleType.Keyword -> R.string.dm_keyword_hint
                        DanmakuRuleType.Regex -> R.string.dm_regex_hint
                        DanmakuRuleType.User -> R.string.dm_uid_hint
                    }
                ),
                error = if (input.isBlank()) null else parsed.exceptionOrNull()?.message,
                keyboardType = if (type == DanmakuRuleType.User) KeyboardType.Number else KeyboardType.Text,
                onImeAction = save,
            )
            if (rule == null && gate.isLoggedIn) ToAccountChip(toAccount) { toAccount = it }
        }
        SheetButtons(
            submit = submit,
            confirmText = stringResource(R.string.common_save),
            enabled = input.isNotBlank() && parsed.isSuccess,
            onConfirm = save,
            onDismiss = onDismiss,
        )
    }
}
