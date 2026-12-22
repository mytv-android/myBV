package com.github.mytv.bv.ui.feature.danmaku

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.repository.DanmakuRuleStore
import com.github.mytv.bv.repository.DanmakuRuleType
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvChip
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.component.overlayFocusOnKeys
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.LocalWriteGate
import com.github.mytv.bv.ui.navigation.WriteGate
import com.github.mytv.bv.ui.navigation.userMessage
import dev.aaa1115910.biliapi.entity.danmaku.DanmakuReportReason
import dev.aaa1115910.biliapi.http.WriteAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** 弹层里的一次提交：失败时弹层不关，填的内容都留着，原因写在按钮上面。 */
@Stable
internal class SheetSubmit(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun clearError() {
        error = null
    }

    fun run(onDone: () -> Unit, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                // 已经发出去的写请求不因为关掉弹层而中断
                withContext(NonCancellable) { action() }
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.userMessage()
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun rememberSheetSubmit(): SheetSubmit {
    val scope = rememberCoroutineScope()
    return remember(scope) { SheetSubmit(scope) }
}

/** 需要账号时带上当前账号（没登录先弹登录），不需要时传 null。 */
internal fun WriteGate.withAccount(needed: Boolean, block: (WriteAccount?) -> Unit) {
    if (needed) withLogin { block(it) } else block(null)
}

/** 取消 + 确定，上面留一行放失败原因。 */
@Composable
internal fun SheetButtons(
    submit: SheetSubmit,
    confirmText: String,
    enabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    submit.error?.let {
        Spacer(Modifier.height(10.dp))
        Text(it, style = BvType.Label, color = MaterialTheme.colorScheme.error)
    }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
        BvButton(stringResource(R.string.ds_cancel), onClick = onDismiss, style = BvButtonStyle.Tonal)
        BvButton(
            text = if (submit.busy) stringResource(R.string.dm_submitting) else confirmText,
            onClick = onConfirm,
            enabled = enabled && !submit.busy,
        )
    }
}

@Composable
private fun CheckMark() {
    Icon(painterResource(R.drawable.ic_check_24), contentDescription = stringResource(R.string.common_selected))
}

/** 单选项，选中的右侧打勾。 */
@Composable
private fun ChoiceItem(title: String, selected: Boolean, onClick: () -> Unit, subtitle: String? = null) {
    BvListItem(
        title = title,
        subtitle = subtitle,
        selected = selected,
        onClick = onClick,
        focusScale = 1.02f,
        trailing = if (selected) {
            { CheckMark() }
        } else null,
    )
}

/** 弹层的主体：内容多时自己滚动。 */
@Composable
internal fun ColumnScope.SheetBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** 「写进 B 站账号」的开关，调用方只在登录后显示。 */
@Composable
internal fun ToAccountChip(checked: Boolean, onChange: (Boolean) -> Unit) {
    BvChip(
        text = stringResource(R.string.dm_to_account),
        selected = checked,
        onClick = { onChange(!checked) },
        icon = if (checked) painterResource(R.drawable.ic_check_24) else null,
    )
}

/** 举报弹幕。[onSubmit] 抛异常表示失败。 */
@Composable
internal fun DanmakuReportOverlay(
    text: String,
    onSubmit: suspend (WriteAccount, DanmakuReportReason, String, Boolean) -> Unit,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    val gate = LocalWriteGate.current
    val submit = rememberSheetSubmit()
    var reason by remember { mutableStateOf<DanmakuReportReason?>(null) }
    var detail by remember { mutableStateOf("") }
    var block by remember { mutableStateOf(false) }
    val needDetail = reason?.needDetail == true
    BvOverlay(onDismiss = onDismiss, autoFocus = overlayFocusOnKeys) {
        BvOverlayHeader(stringResource(R.string.dm_report_title), subtitle = text)
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(DanmakuReportReason.entries) { item ->
                ChoiceItem(item.label, selected = item == reason, onClick = { reason = item })
            }
        }
        if (needDetail) {
            BvTextField(
                value = detail,
                onValueChange = { detail = it },
                modifier = Modifier.padding(top = 10.dp),
                placeholder = stringResource(R.string.dm_report_detail),
            )
        }
        Spacer(Modifier.height(10.dp))
        BvChip(
            text = stringResource(R.string.dm_report_block),
            selected = block,
            onClick = { block = !block },
            icon = if (block) painterResource(R.drawable.ic_check_24) else null,
        )
        SheetButtons(
            submit = submit,
            confirmText = stringResource(R.string.dm_report),
            enabled = reason != null && (!needDetail || detail.isNotBlank()),
            onConfirm = {
                val picked = reason
                if (picked != null) {
                    gate.withLogin { account ->
                        submit.run(onDone) { onSubmit(account, picked, detail.trim(), block) }
                    }
                }
            },
            onDismiss = onDismiss,
        )
    }
}

/** 从一条弹幕加屏蔽规则：屏蔽这个人，或者屏蔽含某些字的弹幕。 */
@Composable
internal fun DanmakuBlockOverlay(text: String, userHash: String, onDone: () -> Unit, onDismiss: () -> Unit) {
    val store: DanmakuRuleStore = koinInject()
    val gate = LocalWriteGate.current
    val submit = rememberSheetSubmit()
    val rules by store.state.collectAsState()
    val canBlockUser = userHash.isNotEmpty()
    var byUser by remember { mutableStateOf(canBlockUser) }
    var keyword by remember { mutableStateOf(text.trim()) }
    var toAccount by remember { mutableStateOf(gate.isLoggedIn && rules.syncToAccount) }
    val tooLong = !byUser && keyword.trim().length > DanmakuRuleStore.MAX_PATTERN_LENGTH
    BvOverlay(onDismiss = onDismiss, autoFocus = overlayFocusOnKeys) {
        BvOverlayHeader(stringResource(R.string.dm_block_title), subtitle = text)
        SheetBody {
            if (canBlockUser) {
                ChoiceItem(
                    title = stringResource(R.string.dm_block_user),
                    subtitle = stringResource(R.string.dm_block_user_desc),
                    selected = byUser,
                    onClick = { byUser = true },
                )
            }
            ChoiceItem(
                title = stringResource(R.string.dm_block_keyword),
                selected = !byUser,
                onClick = { byUser = false },
            )
            if (!byUser) {
                BvTextField(
                    value = keyword,
                    onValueChange = {
                        keyword = it
                        submit.clearError()
                    },
                    placeholder = stringResource(R.string.dm_keyword_hint),
                    maxLength = DanmakuRuleStore.MAX_PATTERN_LENGTH,
                )
            }
            if (gate.isLoggedIn) ToAccountChip(toAccount) { toAccount = it }
        }
        SheetButtons(
            submit = submit,
            confirmText = stringResource(R.string.dm_block),
            enabled = byUser || (keyword.isNotBlank() && !tooLong),
            onConfirm = {
                gate.withAccount(toAccount) { account ->
                    submit.run(onDone) {
                        if (byUser) {
                            store.add(account, DanmakuRuleType.User, userHash, note = text)
                        } else {
                            store.add(account, DanmakuRuleType.Keyword, keyword.trim())
                        }
                    }
                }
            },
            onDismiss = onDismiss,
        )
    }
}
