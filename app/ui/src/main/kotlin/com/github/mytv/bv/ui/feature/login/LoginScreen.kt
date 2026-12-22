package com.github.mytv.bv.ui.feature.login

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.ui.designsystem.adaptive.BvPaneLayout
import com.github.mytv.bv.ui.designsystem.adaptive.BvTwoPane
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.adaptive.rememberBvPaneLayout
import com.github.mytv.bv.ui.designsystem.component.BvTabRow
import com.github.mytv.bv.ui.designsystem.component.LocalBvMessages
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.library.ActionRow
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.ui.navigation.AccountsRoute
import com.github.mytv.bv.viewmodel.login.LoginViewModel
import com.github.mytv.bv.viewmodel.login.LoginViewModel.Busy
import com.github.mytv.bv.viewmodel.login.QrKind
import com.github.mytv.bv.viewmodel.login.QrLoginViewModel
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/** 登录页各布局共用的东西 */
@Stable
internal class LoginPage(
    val vm: LoginViewModel,
    val qr: QrLoginViewModel,
    val onBack: () -> Unit,
    val onCountry: () -> Unit,
    val onWeb: () -> Unit,
    val onImport: () -> Unit,
    val onSavedAccounts: () -> Unit,
)

/**
 * 登录。手机：标签切换五种方式；平板、折叠屏、双面屏：一边二维码一边表单；电视见 [LoginTv]。
 *
 * 二维码只在看得见、又没有别的登录在提交时才有效，之后迟到的扫码结果一律作废。
 */
@Composable
fun LoginScreen(nav: NavController) {
    val vm: LoginViewModel = koinViewModel()
    val qr: QrLoginViewModel = koinViewModel()
    val userRepository: UserRepository = koinInject()
    val accounts by userRepository.accounts.collectAsStateWithLifecycle(emptyList())
    val lifecycleOwner = LocalLifecycleOwner.current
    val messages = LocalBvMessages.current
    val tv = LocalDeviceProfile.current.isTv
    val layout = rememberBvPaneLayout(tabletFirst = 480.dp)

    var way by rememberSaveable { mutableStateOf(LoginWay.Sms) }
    var web by rememberSaveable { mutableStateOf(false) }
    var importing by rememberSaveable { mutableStateOf(false) }
    var imported by remember { mutableStateOf<Uri?>(null) }
    var picking by remember { mutableStateOf(false) }
    /** 已经登录、正在问要不要补 App 授权的账号 */
    var authFor by rememberSaveable { mutableLongStateOf(0L) }

    val doneText = stringResource(R.string.login_done)
    val authDoneText = stringResource(R.string.login_auth_done)

    val done = qr.done ?: vm.done
    LaunchedEffect(done) {
        if (done == null || authFor != 0L) return@LaunchedEffect
        web = false
        if (done.needsAppAuth) {
            authFor = done.uid
        } else {
            messages.show(doneText)
            // 扫码确认时可能正停在哔哩哔哩里，等用户回来再离开这一页
            lifecycleOwner.withResumed { nav.popBackStack() }
        }
    }

    val showsQr = tv || layout is BvPaneLayout.Split || way == LoginWay.Qr
    val qrActive = showsQr && done == null && authFor == 0L && !web &&
        vm.captcha == null && vm.phoneCheck == null && vm.busy != Busy.Login
    LaunchedEffect(qrActive) {
        if (qrActive) qr.start() else if (done == null && authFor == 0L) qr.stop()
    }
    DisposableEffect(Unit) { onDispose { qr.stop() } }

    if (web) {
        WebLoginPage(vm, onBack = {
            vm.clearError()
            web = false
        })
    } else {
        val page = remember(vm, qr) {
            LoginPage(
                vm = vm,
                qr = qr,
                onBack = { nav.popBackStack() },
                onCountry = { picking = true },
                onWeb = {
                    vm.clearError()
                    web = true
                },
                onImport = { importing = true },
                onSavedAccounts = { nav.navigate(AccountsRoute) },
            )
        }
        val select: (LoginWay) -> Unit = {
            if (it != way) vm.clearError()
            way = it
        }
        when {
            tv -> LoginTv(page, way, select, savedCount = accounts.size)
            layout is BvPaneLayout.Split -> BvTwoPane(
                layout,
                Modifier.background(MaterialTheme.colorScheme.surface),
                first = { QrPane(page) },
                second = { FormPane(page, way, select, belowStatusBar = layout.vertical) },
            )

            else -> LoginPhone(page, way, select)
        }
    }

    if (picking) CountryPicker(vm, onDismiss = { picking = false })
    PhoneCheckDialog(vm)
    LoginCaptcha(vm)
    if (importing) {
        ImportFromTvDialog(
            onFound = {
                importing = false
                imported = it
            },
            onDismiss = { importing = false },
        )
    }
    imported?.let { uri -> QrTokenImportDialog(uri, onDismiss = { imported = null }) }
    if (authFor != 0L) {
        AppAuthDialog(qr, authFor) { authorized ->
            messages.show(if (authorized) authDoneText else doneText)
            nav.popBackStack()
        }
    }
}

// ---------- 手机、折叠屏外屏 ----------

@Composable
private fun LoginPhone(page: LoginPage, way: LoginWay, onWay: (LoginWay) -> Unit) {
    val vm = page.vm
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .imePadding()
    ) {
        PaneHeader(stringResource(R.string.login_title), page.onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.login_subtitle),
                style = BvType.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            WayTabs(PhoneWays, way, onWay)
            if (way == LoginWay.Qr) {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    LoginQrCode(page.qr, size = 260.dp)
                    QrCaption(page.qr)
                    Text(
                        stringResource(R.string.login_scan_same_phone),
                        style = BvType.Small,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                QrKindRow(page.qr)
            } else {
                LoginForm(way, vm, page.onCountry, page.onWeb)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ActionRow(
                    title = stringResource(R.string.login_web),
                    subtitle = stringResource(R.string.login_web_sub),
                    icon = R.drawable.ic_language_24,
                    onClick = page.onWeb,
                )
                OtherEntries(page)
            }
            Footnote()
        }
    }
}

// ---------- 平板、折叠屏展开、双面屏 ----------

@Composable
private fun QrPane(page: LoginPage) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .statusBarsPadding()
    ) {
        // 折叠屏半开时上半屏不高，二维码跟着缩小
        val size = (maxHeight - 220.dp).coerceIn(150.dp, if (maxWidth < 420.dp) 236.dp else 280.dp)
        Column(Modifier.fillMaxSize()) {
            PaneHeader(stringResource(R.string.login_title), page.onBack)
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                LoginQrCode(page.qr, size = size)
                QrCaption(page.qr)
                Box(Modifier.widthIn(max = 320.dp)) { QrKindRow(page.qr) }
            }
        }
    }
}

@Composable
private fun FormPane(page: LoginPage, way: LoginWay, onWay: (LoginWay) -> Unit, belowStatusBar: Boolean) {
    // 二维码已经在另一栏了，从手机布局切过来时标签落到短信上
    val shown = if (way == LoginWay.Qr) LoginWay.Sms else way
    Box(
        Modifier
            .fillMaxSize()
            .then(if (belowStatusBar) Modifier.statusBarsPadding() else Modifier)
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            WayTabs(WideWays, shown, onWay)
            LoginForm(shown, page.vm, page.onCountry, page.onWeb)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { OtherEntries(page) }
            Footnote()
        }
    }
}

// ---------- 共用 ----------

private val PhoneWays = listOf(LoginWay.Sms, LoginWay.Qr, LoginWay.Password, LoginWay.Cookie)
private val WideWays = listOf(LoginWay.Sms, LoginWay.Password, LoginWay.Cookie, LoginWay.Web)

@Composable
internal fun WayTabs(ways: List<LoginWay>, selected: LoginWay, onSelect: (LoginWay) -> Unit) {
    BvTabRow(
        tabs = ways.map { stringResource(it.label) },
        selected = ways.indexOf(selected).coerceAtLeast(0),
        onSelect = { onSelect(ways[it]) },
        horizontalPadding = 4.dp,
    )
}

@Composable
private fun QrKindRow(qr: QrLoginViewModel) {
    val web = qr.kind == QrKind.Web
    ActionRow(
        title = stringResource(if (web) R.string.login_scan_to_app else R.string.login_scan_to_web),
        subtitle = stringResource(if (web) R.string.login_scan_to_app_sub else R.string.login_scan_to_web_sub),
        icon = R.drawable.ic_qr_code_24,
        onClick = { qr.start(if (web) QrKind.App else QrKind.Web) },
    )
}

@Composable
private fun ColumnScope.OtherEntries(page: LoginPage) {
    ActionRow(
        title = stringResource(R.string.login_import),
        subtitle = stringResource(R.string.login_import_sub),
        icon = R.drawable.ic_live_tv_24,
        onClick = page.onImport,
    )
    ActionRow(
        title = stringResource(R.string.login_skip),
        subtitle = stringResource(R.string.login_skip_sub),
        icon = R.drawable.ic_person_24,
        onClick = page.onBack,
    )
}

@Composable
private fun Footnote() {
    Text(
        stringResource(R.string.login_privacy),
        style = BvType.Label,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
