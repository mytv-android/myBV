package com.github.mytv.bv.ui.feature.login

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.BvScheme
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.component.BvListItem
import com.github.mytv.bv.ui.designsystem.component.BvOverlay
import com.github.mytv.bv.ui.designsystem.component.BvOverlayHeader
import com.github.mytv.bv.ui.designsystem.component.BvSearchField
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.verify.GeetestTvVerifyDialog
import com.github.mytv.bv.ui.feature.verify.GeetestVerifyDialogHost
import com.github.mytv.bv.viewmodel.login.LoginViewModel
import com.github.mytv.bv.viewmodel.login.LoginViewModel.Busy
import com.github.mytv.bv.viewmodel.login.QrKind
import com.github.mytv.bv.viewmodel.login.QrLoginViewModel
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 人机验证：触屏用极验 SDK，电视用能按遥控器操作的版本 */
@Composable
internal fun LoginCaptcha(vm: LoginViewModel) {
    val challenge = vm.captcha
    if (LocalDeviceProfile.current.isTv) {
        if (challenge != null) {
            GeetestTvVerifyDialog(
                gt = challenge.gt,
                challenge = challenge.challenge,
                onResult = { vm.onCaptchaResult(it.challenge, it.validate, it.seccode) },
                onDismiss = vm::onCaptchaCancelled,
            )
        }
    } else {
        GeetestVerifyDialogHost(
            show = challenge != null,
            gt = challenge?.gt.orEmpty(),
            challenge = challenge?.challenge.orEmpty(),
            onResult = vm::onCaptchaResult,
            onCancelled = vm::onCaptchaCancelled,
        )
    }
}

/** 选国家或地区的区号 */
@Composable
internal fun CountryPicker(vm: LoginViewModel, onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadCountries() }
    var query by remember { mutableStateOf("") }
    val shown = remember(query, vm.countries) {
        val text = query.trim().removePrefix("+")
        vm.countries.filter { it.name.contains(text, ignoreCase = true) || it.code.startsWith(text) }
    }
    BvOverlay(onDismiss = onDismiss) {
        BvOverlayHeader(stringResource(R.string.login_country))
        BvSearchField(
            value = query,
            placeholder = stringResource(R.string.login_country_search),
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(
            Modifier.weight(1f, fill = false),
            contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(shown, key = { index, item -> "$index-${item.id}" }) { _, item ->
                BvListItem(
                    title = item.name,
                    selected = item.id == vm.country.id,
                    onClick = {
                        vm.selectCountry(item)
                        onDismiss()
                    },
                    trailing = { Text("+${item.code}", style = BvType.Body) },
                    focusScale = 1.03f,
                )
            }
            if (shown.isEmpty()) {
                item(key = "none") {
                    Text(
                        stringResource(R.string.login_country_none),
                        style = BvType.Body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

/** 登录有风险时，用绑定的手机号再验证一次 */
@Composable
internal fun PhoneCheckDialog(vm: LoginViewModel) {
    val check = vm.phoneCheck ?: return
    val code = remember { FocusRequester() }
    LoginDialogFrame(onDismiss = vm::closePhoneCheck) {
        Text(stringResource(R.string.login_check_title), style = BvType.PanelTitle)
        Text(
            stringResource(R.string.login_check_text, check.maskedPhone),
            style = BvType.Body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CodeRow(
            code = vm.checkCode,
            onCode = vm::onCheckCodeChange,
            countdown = vm.checkCountdown,
            sending = vm.busy == Busy.SendCheckSms,
            canSend = vm.busy == Busy.None && vm.checkCountdown == 0,
            onSend = vm::sendCheckSms,
            onDone = vm::verifyCheck,
            focusRequester = code,
        )
        LoginError(vm.error)
        BvButton(
            text = stringResource(if (vm.busy == Busy.VerifyCheck) R.string.login_submitting else R.string.login_check_submit),
            onClick = vm::verifyCheck,
            enabled = vm.canVerifyCheck,
            large = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 补一次 App 授权：先说清楚缺什么，用户同意了才出二维码。
 *
 * @param uid 给哪个账号补，扫成别的账号不会保存
 * @param onFinish 补好了，或者用户说以后再说
 */
@Composable
internal fun AppAuthDialog(qr: QrLoginViewModel, uid: Long, startNow: Boolean = false, onFinish: (Boolean) -> Unit) {
    var scanning by rememberSaveable { mutableStateOf(startNow) }
    LaunchedEffect(scanning) { if (scanning) qr.start(QrKind.App, expectedUid = uid) }
    val done = qr.done
    // 打开时可能还留着上一步网页扫码的结果，那个没有 App 授权
    LaunchedEffect(done) { if (scanning && done != null && done.uid == uid && !done.needsAppAuth) onFinish(true) }
    DisposableEffect(Unit) { onDispose { qr.stop() } }
    LoginDialogFrame(onDismiss = { onFinish(false) }) {
        Text(stringResource(R.string.login_auth_title), style = BvType.PanelTitle)
        if (scanning) {
            LoginQrCode(qr, size = 240.dp, modifier = Modifier.align(Alignment.CenterHorizontally))
            QrCaption(qr, Modifier.align(Alignment.CenterHorizontally))
        } else {
            Text(
                stringResource(R.string.login_auth_text),
                style = BvType.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            Modifier
                .align(Alignment.End)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BvButton(
                text = stringResource(R.string.login_auth_later),
                onClick = { onFinish(false) },
                style = BvButtonStyle.Tonal,
            )
            if (!scanning) {
                BvButton(
                    text = stringResource(R.string.login_auth_scan),
                    onClick = { scanning = true },
                    icon = painterResource(R.drawable.ic_qr_code_24),
                )
            }
        }
    }
}

// ---------- 从电视带过来 ----------

/** 拍下电视上的账号二维码，或从相册里选一张。[onFound] 拿到的是 bugvideo://qrtoken 地址 */
@Composable
internal fun ImportFromTvDialog(onFound: (Uri) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }

    val read: (Uri) -> Unit = { uri ->
        reading = true
        problem = null
        scope.launch {
            val text = withContext(Dispatchers.Default) { context.readQrCode(uri) }
            // 照片里有登录凭证，读完就删
            withContext(Dispatchers.IO) { context.photoFile().delete() }
            reading = false
            val found = text?.toUri()?.takeIf { BvScheme.QrToken.fromUri(it) != null }
            if (found != null) onFound(found) else problem = R.string.login_import_not_found
        }
    }
    val camera = rememberLauncherForActivityResult(TakePhoto()) { taken ->
        if (taken) read(context.photoUri())
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(read)
    }

    LoginDialogFrame(onDismiss) {
        Text(stringResource(R.string.login_import), style = BvType.PanelTitle)
        Text(
            stringResource(R.string.login_import_info),
            style = BvType.Body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        problem?.let {
            Text(stringResource(it), style = BvType.Small, color = MaterialTheme.colorScheme.error)
        }
        if (reading) {
            LoadingIndicator(Modifier.align(Alignment.CenterHorizontally))
        } else {
            BvButton(
                text = stringResource(R.string.login_import_shoot),
                onClick = {
                    try {
                        camera.launch(context.photoUri())
                    } catch (_: ActivityNotFoundException) {
                        problem = R.string.login_import_no_camera
                    } catch (_: SecurityException) {
                        problem = R.string.login_import_no_camera
                    }
                },
                icon = painterResource(R.drawable.ic_photo_camera_24),
                large = true,
                modifier = Modifier.fillMaxWidth(),
            )
            BvButton(
                text = stringResource(R.string.login_import_pick),
                onClick = {
                    try {
                        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    } catch (_: ActivityNotFoundException) {
                        problem = R.string.login_import_not_found
                    }
                },
                style = BvButtonStyle.Tonal,
                icon = painterResource(R.drawable.ic_photo_library_24),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 明确把写权限交给相机，不依赖系统自动授权 */
private class TakePhoto : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context, input).apply {
        clipData = ClipData.newRawUri(null, input)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }
}

private fun Context.photoFile(): File = File(cacheDir, "account_scan.jpg")

private fun Context.photoUri(): Uri =
    FileProvider.getUriForFile(this, "$packageName.provider", photoFile())

/** 从照片里找二维码。拍屏幕常有摩尔纹，换几种大小和二值化方式都试一遍 */
private fun Context.readQrCode(uri: Uri): String? {
    for (size in intArrayOf(1600, 1000, 2400)) {
        val bitmap = decodeBitmap(uri, size) ?: return null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        bitmap.recycle()
        for (binarizer in listOf(HybridBinarizer(source), GlobalHistogramBinarizer(source))) {
            val text = runCatching {
                QRCodeReader().decode(BinaryBitmap(binarizer), mapOf(DecodeHintType.TRY_HARDER to true)).text
            }.getOrNull()
            if (!text.isNullOrEmpty()) return text
        }
    }
    return null
}

/** 读成长边不超过 [maxSize] 的图 */
private fun Context.decodeBitmap(uri: Uri, maxSize: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    if (longest <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (longest / (inSampleSize * 2) >= maxSize) inSampleSize *= 2
    }
    val decoded = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: return null
    val scale = maxSize.toFloat() / maxOf(decoded.width, decoded.height)
    if (scale >= 1f) decoded
    else Bitmap.createScaledBitmap(
        decoded,
        (decoded.width * scale).toInt().coerceAtLeast(1),
        (decoded.height * scale).toInt().coerceAtLeast(1),
        true,
    )
}.getOrNull()
