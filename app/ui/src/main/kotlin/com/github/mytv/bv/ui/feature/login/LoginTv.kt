package com.github.mytv.bv.ui.feature.login

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.ActionRow
import com.github.mytv.bv.ui.feature.timeline.tryRequestFocus
import com.github.mytv.bv.viewmodel.login.QrKind

private val TvWays = listOf(LoginWay.Sms, LoginWay.Password, LoginWay.Cookie)

/** 电视：左边二维码一直在，右边是步骤和其他入口；选「短信或密码登录」后右边换成表单。 */
@Composable
internal fun LoginTv(page: LoginPage, way: LoginWay, onWay: (LoginWay) -> Unit, savedCount: Int) {
    var typing by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val entry = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    val toQr: () -> Unit = {
        keyboard?.hide()
        page.vm.clearError()
        typing = false
    }
    BackHandler(typing, toQr)
    LaunchedEffect(typing) {
        withFrameNanos { }
        withFrameNanos { }
        if (typing) field.tryRequestFocus() else entry.tryRequestFocus()
    }

    Row(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 48.dp, vertical = 27.dp),
        horizontalArrangement = Arrangement.spacedBy(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.width(260.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LoginQrCode(page.qr, size = 236.dp)
            QrCaption(page.qr)
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .focusGroup()
                // 滚动容器会裁剪焦点框
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        ) {
            Text(
                stringResource(R.string.login_title),
                style = BvType.PageTitle,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (typing) {
                WayTabs(TvWays, way, onWay)
                LoginForm(
                    way = if (way in TvWays) way else LoginWay.Sms,
                    vm = page.vm,
                    onCountry = page.onCountry,
                    onWeb = page.onWeb,
                    modifier = Modifier.width(420.dp),
                    first = field,
                )
                BvButton(
                    text = stringResource(R.string.login_back_to_qr),
                    onClick = toQr,
                    style = BvButtonStyle.Tonal,
                    icon = painterResource(R.drawable.ic_qr_code_24),
                )
            } else {
                LoginStep(1, stringResource(R.string.login_step_1))
                LoginStep(2, stringResource(R.string.login_step_2))
                LoginStep(3, stringResource(R.string.login_step_3))
                HorizontalDivider(
                    Modifier.padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                EntryGrid(page, savedCount, entry, onType = { typing = true })
            }
        }
    }
}

@Composable
private fun EntryGrid(page: LoginPage, savedCount: Int, first: FocusRequester, onType: () -> Unit) {
    val web = page.qr.kind == QrKind.Web
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionRow(
                title = stringResource(R.string.login_by_input),
                subtitle = stringResource(R.string.login_by_input_sub),
                icon = R.drawable.ic_sms_24,
                onClick = onType,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(first),
            )
            ActionRow(
                title = stringResource(R.string.login_saved),
                subtitle = stringResource(R.string.login_saved_sub, savedCount),
                icon = R.drawable.ic_person_24,
                onClick = page.onSavedAccounts,
                modifier = Modifier.weight(1f),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionRow(
                title = stringResource(if (web) R.string.login_scan_to_app else R.string.login_scan_to_web),
                subtitle = stringResource(if (web) R.string.login_scan_to_app_sub else R.string.login_scan_to_web_sub),
                icon = R.drawable.ic_qr_code_24,
                onClick = { page.qr.start(if (web) QrKind.App else QrKind.Web) },
                modifier = Modifier.weight(1f),
            )
            ActionRow(
                title = stringResource(R.string.login_skip),
                subtitle = stringResource(R.string.login_skip_sub),
                icon = R.drawable.ic_close_24,
                onClick = page.onBack,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
