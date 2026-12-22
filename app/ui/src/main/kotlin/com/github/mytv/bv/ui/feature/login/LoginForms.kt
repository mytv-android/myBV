package com.github.mytv.bv.ui.feature.login

import android.content.ClipboardManager
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvIconButton
import com.github.mytv.bv.ui.designsystem.component.BvTextField
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.viewmodel.login.LoginViewModel
import com.github.mytv.bv.viewmodel.login.LoginViewModel.Busy
import dev.aaa1115910.biliapi.entity.login.CookieInput

internal enum class LoginWay(@StringRes val label: Int) {
    Sms(R.string.login_way_sms),
    Qr(R.string.login_way_qr),
    Password(R.string.login_way_password),
    Cookie(R.string.login_way_cookie),
    Web(R.string.login_way_web),
}

/**
 * 要填东西的几种登录方式。
 *
 * @param onCountry 打开区号列表
 * @param onWeb 打开官方登录页
 * @param first 加在第一个输入框上
 */
@Composable
internal fun LoginForm(
    way: LoginWay,
    vm: LoginViewModel,
    onCountry: () -> Unit,
    onWeb: () -> Unit,
    modifier: Modifier = Modifier,
    first: FocusRequester = remember { FocusRequester() },
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (way) {
            LoginWay.Sms -> SmsForm(vm, onCountry, first)
            LoginWay.Password -> PasswordForm(vm, first)
            LoginWay.Cookie -> CookieForm(vm, first)
            LoginWay.Web -> WebForm(onWeb)
            LoginWay.Qr -> Unit
        }
        LoginError(vm.error, Modifier.fillMaxWidth())
    }
}

@Composable
private fun SmsForm(vm: LoginViewModel, onCountry: () -> Unit, first: FocusRequester) {
    val code = remember { FocusRequester() }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvButton(
            text = "+${vm.country.code}",
            onClick = onCountry,
            style = BvButtonStyle.Tonal,
            icon = painterResource(R.drawable.ic_arrow_drop_down_24),
            height = 48.dp,
            horizontalPadding = 14.dp,
        )
        BvTextField(
            value = vm.phone,
            onValueChange = vm::onPhoneChange,
            placeholder = stringResource(R.string.login_phone),
            keyboardType = KeyboardType.Phone,
            imeAction = ImeAction.Next,
            onImeAction = { runCatching { code.requestFocus() } },
            focusRequester = first,
            modifier = Modifier.weight(1f),
        )
    }
    CodeRow(
        code = vm.smsCode,
        onCode = vm::onSmsCodeChange,
        countdown = vm.smsCountdown,
        sending = vm.busy == Busy.SendSms,
        canSend = vm.canSendSms,
        onSend = vm::sendSms,
        onDone = vm::loginBySms,
        focusRequester = code,
    )
    SubmitButton(vm, enabled = vm.canLoginBySms, onClick = vm::loginBySms)
}

/** 验证码 + 获取按钮 */
@Composable
internal fun CodeRow(
    code: String,
    onCode: (String) -> Unit,
    countdown: Int,
    sending: Boolean,
    canSend: Boolean,
    onSend: () -> Unit,
    onDone: () -> Unit,
    focusRequester: FocusRequester,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BvTextField(
            value = code,
            onValueChange = onCode,
            placeholder = stringResource(R.string.login_code),
            keyboardType = KeyboardType.Number,
            onImeAction = {
                keyboard?.hide()
                onDone()
            },
            focusRequester = focusRequester,
            modifier = Modifier.weight(1f),
        )
        BvButton(
            text = when {
                sending -> stringResource(R.string.login_sending)
                countdown > 0 -> stringResource(R.string.login_resend_in, countdown)
                else -> stringResource(R.string.login_get_code)
            },
            onClick = {
                onSend()
                runCatching { focusRequester.requestFocus() }
            },
            style = BvButtonStyle.Tonal,
            height = 48.dp,
            horizontalPadding = 14.dp,
            enabled = canSend,
        )
    }
}

@Composable
private fun SubmitButton(vm: LoginViewModel, enabled: Boolean, onClick: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    BvButton(
        text = stringResource(if (vm.busy == Busy.Login) R.string.login_submitting else R.string.login_submit),
        onClick = {
            keyboard?.hide()
            onClick()
        },
        modifier = Modifier.fillMaxWidth(),
        large = true,
        enabled = enabled,
    )
}

@Composable
private fun PasswordForm(vm: LoginViewModel, first: FocusRequester) {
    val password = remember { FocusRequester() }
    var visible by remember { mutableStateOf(false) }
    BvTextField(
        value = vm.username,
        onValueChange = vm::onUsernameChange,
        placeholder = stringResource(R.string.login_username),
        imeAction = ImeAction.Next,
        onImeAction = { runCatching { password.requestFocus() } },
        focusRequester = first,
    )
    BvTextField(
        value = vm.password,
        onValueChange = vm::onPasswordChange,
        placeholder = stringResource(R.string.login_password),
        keyboardType = KeyboardType.Password,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        onImeAction = vm::loginByPassword,
        focusRequester = password,
        trailing = { PasswordEye(visible) { visible = !visible } },
    )
    SubmitButton(vm, enabled = vm.canLoginByPassword, onClick = vm::loginByPassword)
}

/** 密码框右边的「显示 / 隐藏」 */
@Composable
internal fun PasswordEye(visible: Boolean, onToggle: () -> Unit) {
    BvIconButton(
        icon = painterResource(if (visible) R.drawable.ic_visibility_off_24 else R.drawable.ic_visibility_24),
        contentDescription = stringResource(if (visible) R.string.login_password_hide else R.string.login_password_show),
        onClick = onToggle,
        size = 24.dp,
        iconSize = 20.dp,
    )
}

@Composable
private fun CookieForm(vm: LoginViewModel, first: FocusRequester) {
    val context = LocalContext.current
    BvTextField(
        value = vm.cookieText,
        onValueChange = vm::onCookieChange,
        placeholder = stringResource(R.string.login_cookie_hint),
        singleLine = false,
        minLines = 4,
        maxLines = 7,
        // 不让输入法记住内容
        keyboardType = KeyboardType.Password,
        focusRequester = first,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BvButton(
            text = stringResource(R.string.login_cookie_paste),
            onClick = { context.pastedText()?.let(vm::onCookieChange) },
            style = BvButtonStyle.Tonal,
            icon = painterResource(R.drawable.ic_content_paste_24),
        )
        if (vm.cookieText.isNotEmpty()) {
            BvButton(
                text = stringResource(R.string.login_cookie_clear),
                onClick = { vm.onCookieChange("") },
                style = BvButtonStyle.Outlined,
            )
        }
    }
    if (vm.cookieText.isNotBlank()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CookieInput.REQUIRED.forEach { name -> CookieCheck(name, found = name !in vm.cookie.missing) }
        }
    }
    SubmitButton(vm, enabled = vm.canLoginByCookie, onClick = vm::loginByCookie)
    Text(
        stringResource(R.string.login_cookie_note),
        style = BvType.Small,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun CookieCheck(name: String, found: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painterResource(if (found) R.drawable.ic_check_circle_24 else R.drawable.ic_error_24),
            contentDescription = null,
            tint = if (found) scheme.primary else scheme.error,
            modifier = Modifier.size(20.dp),
        )
        Column {
            Text(name, style = BvType.BodyBold, color = scheme.onSurface)
            Text(
                stringResource(
                    when {
                        found -> R.string.login_cookie_found
                        name == CookieInput.SESSDATA -> R.string.login_cookie_missing_sess
                        name == CookieInput.BILI_JCT -> R.string.login_cookie_missing_csrf
                        else -> R.string.login_cookie_missing_uid
                    }
                ),
                style = BvType.Label,
                color = if (found) scheme.onSurfaceVariant else scheme.error,
            )
        }
    }
}

@Composable
private fun WebForm(onWeb: () -> Unit) {
    Text(
        stringResource(R.string.login_web_note),
        style = BvType.Body,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    BvButton(
        text = stringResource(R.string.login_web_open),
        onClick = onWeb,
        icon = painterResource(R.drawable.ic_language_24),
        modifier = Modifier.fillMaxWidth(),
        large = true,
    )
}

private fun Context.pastedText(): String? = runCatching {
    getSystemService(ClipboardManager::class.java)?.primaryClip
        ?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)
        ?.coerceToText(this)
        ?.toString()
}.getOrNull()?.takeIf { it.isNotBlank() }
