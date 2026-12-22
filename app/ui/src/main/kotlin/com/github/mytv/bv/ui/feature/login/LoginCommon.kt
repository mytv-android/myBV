package com.github.mytv.bv.ui.feature.login

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.AvatarShape
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayStyle
import com.github.mytv.bv.ui.designsystem.component.toComposeShape
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.navigation.userMessage
import com.github.mytv.bv.viewmodel.login.QrKind
import com.github.mytv.bv.viewmodel.login.QrLoginViewModel
import dev.aaa1115910.biliapi.entity.login.QrLoginState
import dev.aaa1115910.m3qrcode.MaterialShapeQr
import dev.aaa1115910.m3qrcode.QrInk
import dev.aaa1115910.m3qrcode.QrOnWhiteColorScheme
import java.io.IOException
import kotlin.system.exitProcess

/** 登录失败的原因。断网时系统给的是英文，换成自己的说法。 */
internal fun Context.loginMessage(error: Throwable): String =
    if (error is IOException) getString(R.string.login_network_error) else error.userMessage()

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 重新打开应用。账号或数据整个换掉以后，内存里的旧数据只能靠重启清干净。 */
internal fun Context.restartApp() {
    val component = packageManager.getLaunchIntentForPackage(packageName)?.component
        // 电视的入口是 LEANBACK_LAUNCHER，上面那个可能拿不到
        ?: packageManager.getLeanbackLaunchIntentForPackage(packageName)?.component
        ?: findActivity()?.componentName
        ?: return
    applicationContext.startActivity(Intent.makeRestartActivityTask(component))
    exitProcess(0)
}

/** 居中的对话框，内容超高时自己滚动 */
@Composable
internal fun LoginDialogFrame(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    // 滚动区会裁掉伸到外面的内容，电视上给底部按钮的焦点光晕留出位置
    val bottom = if (LocalDeviceProfile.current.isTv) 18.dp else 8.dp
    BvOverlay(onDismiss = onDismiss, style = BvOverlayStyle.Center) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

@Composable
internal fun LoginError(error: Throwable?, modifier: Modifier = Modifier) {
    if (error == null) return
    Text(
        LocalContext.current.loginMessage(error),
        style = BvType.Small,
        color = MaterialTheme.colorScheme.error,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * 登录二维码，放在白底圆角 24、内边距 14 的容器里。已扫码时淡化并提示在手机上确认；出错时给重试。
 *
 * 配色显式传 [QrOnWhiteColorScheme]：白底卡片上码点必须是深色，用默认的壁纸动态色会得到中间调
 * 码点配浅灰底，手机摄像头二值化不出来。
 */
@Composable
internal fun LoginQrCode(qr: QrLoginViewModel, size: Dp, modifier: Modifier = Modifier) {
    val state = qr.state
    val scanned = state == QrLoginState.WaitingForConfirm || state == QrLoginState.Success
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(24.dp))
            .background(Color.White)
            .padding(14.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (qr.url.isNotBlank() && (state == QrLoginState.WaitingForScan || scanned)) {
            MaterialShapeQr(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (scanned) .15f else 1f),
                content = qr.url,
                colorScheme = QrOnWhiteColorScheme,
            )
        }
        when (state) {
            QrLoginState.WaitingForScan -> Unit
            // 过期后会自动换一张，不用用户动手
            QrLoginState.Ready, QrLoginState.RequestingQRCode, QrLoginState.Expired -> LoadingIndicator()
            QrLoginState.WaitingForConfirm, QrLoginState.Success -> Icon(
                painterResource(R.drawable.ic_check_circle_24),
                contentDescription = null,
                tint = QrInk,
                modifier = Modifier.size(56.dp),
            )

            QrLoginState.Error, QrLoginState.Unknown -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.login_scan_failed),
                    style = BvType.BodyBold,
                    color = QrInk,
                    textAlign = TextAlign.Center,
                )
                BvButton(text = stringResource(R.string.login_scan_retry), onClick = qr::retry)
            }
        }
    }
}

/** 二维码下面的说明：用什么扫、还剩多久、出了什么错 */
@Composable
internal fun QrCaption(qr: QrLoginViewModel, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val error = qr.error
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            stringResource(if (qr.kind == QrKind.Web) R.string.login_scan_web else R.string.login_scan_app),
            style = BvType.Section,
            color = scheme.onSurface,
            textAlign = TextAlign.Center,
        )
        val left = qr.secondsLeft
        Text(
            when {
                error != null -> LocalContext.current.loginMessage(error)
                qr.state == QrLoginState.WaitingForConfirm -> stringResource(R.string.login_scan_confirm)
                qr.state == QrLoginState.Success -> stringResource(R.string.login_done)
                qr.state != QrLoginState.WaitingForScan -> stringResource(R.string.login_scan_loading)
                left >= 60 -> stringResource(R.string.login_scan_left_minutes, left / 60, left % 60)
                else -> stringResource(R.string.login_scan_left_seconds, left)
            },
            style = BvType.Label,
            color = if (error != null) scheme.error else scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** 扫码步骤：编号 + 说明 */
@Composable
internal fun LoginStep(number: Int, text: String) {
    val sunny = number == 2
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip((if (sunny) AvatarShape.Sunny else AvatarShape.Cookie).toComposeShape())
                .background(if (sunny) scheme.secondaryContainer else scheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "$number",
                style = BvType.Label,
                color = if (sunny) scheme.onSecondaryContainer else scheme.onPrimaryContainer,
            )
        }
        Text(text, modifier = Modifier.weight(1f), style = BvType.Body, color = scheme.onSurface)
    }
}
