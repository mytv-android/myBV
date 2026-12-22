package com.github.mytv.bv.ui.designsystem.component

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.theme.BvType
import dev.aaa1115910.m3qrcode.MaterialShapeQr
import dev.aaa1115910.m3qrcode.QrOnWhiteColorScheme

/** 链接二维码：电视上没有浏览器时给手机扫；有浏览器的设备可以直接打开。 */
@Composable
fun BvQrLinkDialog(title: String, link: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    BvOverlay(onDismiss = onDismiss, style = BvOverlayStyle.Center, maxWidth = 420.dp) {
        BvOverlayHeader(title, subtitle = stringResource(R.string.settings_about_qr_hint))
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .size(240.dp)
                .background(Color.White, RoundedCornerShape(16.dp))
                .padding(12.dp),
        ) {
            MaterialShapeQr(
                modifier = Modifier.fillMaxSize(),
                content = link,
                colorScheme = QrOnWhiteColorScheme,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            link,
            style = BvType.Small,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            BvButton(
                text = stringResource(R.string.settings_about_qr_close),
                onClick = onDismiss,
                style = BvButtonStyle.Tonal,
            )
            BvButton(
                text = stringResource(R.string.settings_about_qr_open),
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, link.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.onFailure { Toast.makeText(context, link, Toast.LENGTH_LONG).show() }
                },
            )
        }
    }
}
