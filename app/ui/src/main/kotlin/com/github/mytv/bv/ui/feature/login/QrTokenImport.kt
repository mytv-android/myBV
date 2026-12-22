package com.github.mytv.bv.ui.feature.login

import android.net.Uri
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.entity.BvScheme
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.ui.designsystem.component.BvAvatar
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.component.BvButtonStyle
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.util.toast
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

private val importLogger = KotlinLogging.logger("BvQrTokenImport")

/**
 * 导入另一台设备上的账号（`bugvideo://qrtoken`）。确认后保存并换到该账号，然后重启应用。
 * 地址里有登录凭证，不能进日志，也不能显示出来。
 */
@Composable
internal fun QrTokenImportDialog(uri: Uri, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val userRepository: UserRepository = koinInject()
    val token = remember(uri) { BvScheme.QrToken.fromUri(uri) }
    val problem = remember(token) {
        when {
            token == null -> R.string.login_import_invalid
            token.isExpired() -> R.string.login_import_expired
            else -> null
        }
    }
    var adding by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Throwable?>(null) }

    LoginDialogFrame(onDismiss = { if (!adding) onDismiss() }) {
        Text(stringResource(R.string.login_import_title), style = BvType.PanelTitle)
        if (token == null || problem != null) {
            Text(
                stringResource(problem ?: R.string.login_import_invalid),
                style = BvType.Body,
                color = MaterialTheme.colorScheme.error,
            )
            BvButton(
                text = stringResource(R.string.login_close),
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.End),
                style = BvButtonStyle.Tonal,
            )
            return@LoginDialogFrame
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BvAvatar(url = null, size = 48.dp, fallbackText = token.username)
            Column {
                Text(token.username, style = BvType.Title, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    stringResource(R.string.login_import_uid, token.auth.uid),
                    style = BvType.Label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            stringResource(R.string.login_import_text),
            style = BvType.Body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LoginError(error)
        if (adding) {
            LoadingIndicator(Modifier.align(Alignment.CenterHorizontally))
        } else {
            Row(
                Modifier
                    .align(Alignment.End)
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BvButton(
                    text = stringResource(R.string.login_import_cancel),
                    onClick = onDismiss,
                    style = BvButtonStyle.Tonal,
                )
                BvButton(
                    text = stringResource(R.string.login_import_add),
                    onClick = {
                        adding = true
                        error = null
                        scope.launch {
                            try {
                                // 一旦开始就做完，不能只存一半
                                withContext(NonCancellable + Dispatchers.IO) { userRepository.addUser(token.auth) }
                                context.getString(R.string.login_import_added).toast(context)
                                context.restartApp()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                importLogger.warn { "Import account failed: ${e.javaClass.simpleName}" }
                                adding = false
                                error = e
                            }
                        }
                    },
                )
            }
        }
    }
}
