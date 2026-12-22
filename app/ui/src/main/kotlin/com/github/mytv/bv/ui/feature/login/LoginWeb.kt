package com.github.mytv.bv.ui.feature.login

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.PageMessage
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.offline.PaneHeader
import com.github.mytv.bv.viewmodel.login.LoginViewModel
import com.github.mytv.bv.viewmodel.login.LoginViewModel.Busy
import dev.aaa1115910.biliapi.entity.login.CookieInput
import kotlinx.coroutines.delay

private const val LOGIN_PAGE = "https://passport.bilibili.com/h5-app/passport/login"
private const val COOKIE_SITE = "https://www.bilibili.com"

/**
 * 官方登录页。登录完成后不会自动换账号，要用户在底部点一下确认。
 * 进来时先清空网页组件里的 Cookie，离开时再清一次，不留下登录状态。
 */
@Composable
internal fun WebLoginPage(vm: LoginViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val page = remember { context.createLoginWebView() }
    var cookie by remember { mutableStateOf("") }
    var uid by remember { mutableLongStateOf(0L) }

    BackHandler { if (page?.canGoBack() == true) page.goBack() else onBack() }
    DisposableEffect(page) {
        val manager = page?.let { CookieManager.getInstance() }
        if (page != null && manager != null) {
            manager.setAcceptCookie(true)
            manager.removeAllCookies { page.loadUrl(LOGIN_PAGE) }
        }
        onDispose {
            page?.stopLoading()
            page?.destroy()
            manager?.removeAllCookies(null)
            manager?.flush()
            if (page != null) WebStorage.getInstance().deleteAllData()
        }
    }
    // 官方页面登录后不一定会跳转，只能隔一会儿看一次 Cookie 齐了没有
    LaunchedEffect(page) {
        while (page != null) {
            delay(1_000)
            val text = CookieManager.getInstance().getCookie(COOKIE_SITE).orEmpty()
            val input = CookieInput.parse(text)
            val ready = input.missing.isEmpty()
            cookie = if (ready) text else ""
            uid = if (ready) input.uid else 0L
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        PaneHeader(stringResource(R.string.login_web), onBack)
        if (page == null) {
            PageMessage(stringResource(R.string.login_web_unavailable))
            return@Column
        }
        AndroidView(
            factory = {
                page.apply {
                    (parent as? ViewGroup)?.removeView(this)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (uid > 0L) stringResource(R.string.login_web_ready, uid)
                    else stringResource(R.string.login_web_waiting),
                    style = BvType.Body,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                LoginError(vm.error)
            }
            if (uid > 0L) {
                BvButton(
                    text = stringResource(
                        if (vm.busy == Busy.Login) R.string.login_submitting else R.string.login_web_use
                    ),
                    onClick = { vm.loginByWebCookie(cookie) },
                    enabled = vm.busy == Busy.None,
                )
            }
        }
    }
}

/** 有的设备没有网页组件，或者正在更新，创建时会直接抛异常 */
@SuppressLint("SetJavaScriptEnabled")
private fun Context.createLoginWebView(): WebView? = runCatching {
    WebView(this).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setGeolocationEnabled(false)
        webViewClient = object : WebViewClient() {
            // 官方页面会尝试拉起哔哩哔哩 App，这里只在网页里登录
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.scheme != "https" && request.url.scheme != "http"
        }
    }
}.getOrNull()
