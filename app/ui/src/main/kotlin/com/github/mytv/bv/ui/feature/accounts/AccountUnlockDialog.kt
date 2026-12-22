package com.github.mytv.bv.ui.feature.accounts

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.security.LockHasher
import com.github.mytv.bv.ui.designsystem.adaptive.BvInputMode
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvIconButtonStyle
import com.github.mytv.bv.ui.designsystem.focus.BvKey
import com.github.mytv.bv.ui.designsystem.focus.onBvKey
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.login.LoginDialogFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 方向键序列密码的字符（同旧电视用户锁：u d l r）。 */
private fun BvKey.toLockChar(): Char? = when (this) {
    BvKey.Up -> 'u'
    BvKey.Down -> 'd'
    BvKey.Left -> 'l'
    BvKey.Right -> 'r'
    else -> null
}

/**
 * 输入一把用户锁密码。
 *
 * 数字密码（触屏设置的 4 位）用数字键盘、输满自动核对；方向序列密码：电视上直接按方向键、确认键核对，
 * 触屏上显示方向键盘。切换到上锁的账号、关闭纯净模式、退出或删除纯净模式的守护账号都用它。
 *
 * @param lock 保存的用户锁，格式见 [LockHasher]
 */
@Composable
internal fun AccountUnlockDialog(
    lock: String,
    title: String,
    onDismiss: () -> Unit,
    onUnlocked: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dpad = LocalDeviceProfile.current.input == BvInputMode.DPad
    val numeric = remember(lock) { LockHasher.isNumeric(lock) }
    val length = remember(lock) { LockHasher.lengthOf(lock) }
    var input by remember { mutableStateOf("") }
    // 核对要算一会儿，这时不收新的按键
    var checking by remember { mutableStateOf(false) }

    val submit: () -> Unit = {
        val typed = input
        if (!checking && typed.isNotEmpty()) {
            checking = true
            scope.launch {
                val matched = withContext(Dispatchers.Default) { LockHasher.verify(lock, typed) }
                checking = false
                if (matched) {
                    onUnlocked()
                } else {
                    Toast.makeText(context, R.string.accounts_unlock_wrong_password, Toast.LENGTH_SHORT).show()
                    input = ""
                }
            }
        }
    }
    val type: (Char) -> Unit = { if (!checking) input += it }
    val delete: () -> Unit = { if (!checking) input = input.dropLast(1) }
    LaunchedEffect(input) {
        if (numeric && input.length >= length) submit()
    }

    LoginDialogFrame(onDismiss = onDismiss) {
        Text(title, style = BvType.PanelTitle)
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .then(
                    if (!numeric && dpad) {
                        Modifier
                            .onBvKey { key ->
                                val char = key.toLockChar()
                                when {
                                    char != null -> {
                                        type(char)
                                        true
                                    }

                                    key == BvKey.Center -> {
                                        submit()
                                        true
                                    }

                                    else -> false
                                }
                            }
                            .focusable()
                    } else Modifier
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checking) {
                LoadingIndicator()
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(if (numeric) length else input.length) { i ->
                        Box(
                            Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    if (i < input.length) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant
                                )
                        )
                    }
                }
            }
        }
        when {
            numeric -> {
                NumberPad(onDigit = { d -> if (input.length < length) type(d) }, onDelete = delete)
                Tip(stringResource(R.string.accounts_unlock_tip_numeric))
            }

            dpad -> Tip(stringResource(R.string.accounts_unlock_tip_dpad_dialog))

            else -> {
                ArrowPad(onKey = type, onDelete = delete, onConfirm = submit)
                Tip(stringResource(R.string.accounts_unlock_tip_direction))
            }
        }
        BvButton(
            text = stringResource(R.string.ds_cancel),
            onClick = onDismiss,
            modifier = Modifier.align(Alignment.End),
            style = BvButtonStyle.Tonal,
        )
    }
}

@Composable
private fun Tip(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth(),
        style = BvType.Label,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 数字键盘：1–9、删除、0。 */
@Composable
private fun NumberPad(onDigit: (Char) -> Unit, onDelete: () -> Unit) {
    val rows = listOf("123", "456", "789")
    Column(
        Modifier
            .fillMaxWidth()
            .focusGroup(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { d ->
                    BvButton(
                        text = d.toString(),
                        onClick = { onDigit(d) },
                        style = BvButtonStyle.Tonal,
                        horizontalPadding = 22.dp,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_backspace_24),
                contentDescription = stringResource(R.string.accounts_unlock_delete),
                onClick = onDelete,
                style = BvIconButtonStyle.Standard,
            )
            BvButton(
                text = "0",
                onClick = { onDigit('0') },
                style = BvButtonStyle.Tonal,
                horizontalPadding = 22.dp,
            )
        }
    }
}

/** 方向键盘：↑ ↓ ← →、删除、确认。 */
@Composable
private fun ArrowPad(
    onKey: (Char) -> Unit,
    onDelete: () -> Unit,
    onConfirm: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .focusGroup(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BvIconButton(
            icon = painterResource(R.drawable.ic_keyboard_arrow_up_24),
            contentDescription = null,
            onClick = { onKey('u') },
            style = BvIconButtonStyle.Tonal,
            size = 48.dp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_keyboard_arrow_left_24),
                contentDescription = null,
                onClick = { onKey('l') },
                style = BvIconButtonStyle.Tonal,
                size = 48.dp,
            )
            BvIconButton(
                icon = painterResource(R.drawable.ic_check_24),
                contentDescription = stringResource(R.string.accounts_unlock_confirm),
                onClick = onConfirm,
                style = BvIconButtonStyle.Filled,
                size = 48.dp,
            )
            BvIconButton(
                icon = painterResource(R.drawable.ic_keyboard_arrow_right_24),
                contentDescription = null,
                onClick = { onKey('r') },
                style = BvIconButtonStyle.Tonal,
                size = 48.dp,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BvIconButton(
                icon = painterResource(R.drawable.ic_keyboard_arrow_down_24),
                contentDescription = null,
                onClick = { onKey('d') },
                style = BvIconButtonStyle.Tonal,
                size = 48.dp,
            )
            BvIconButton(
                icon = painterResource(R.drawable.ic_backspace_24),
                contentDescription = stringResource(R.string.accounts_unlock_delete),
                onClick = onDelete,
                size = 48.dp,
            )
        }
    }
}
