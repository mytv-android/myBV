package com.github.mytv.bv.ui.puremode

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.ui.designsystem.adaptive.LocalDeviceProfile
import com.github.mytv.bv.ui.designsystem.component.BvButton
import com.github.mytv.bv.ui.designsystem.theme.BvType
import com.github.mytv.bv.ui.feature.accounts.AccountUnlockDialog
import com.github.mytv.bv.ui.feature.tools.ToolPage
import com.github.mytv.bv.util.requestFocus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * 关闭纯净模式：输入它的密码，即开启时守护账号的用户锁（[PureModeRepository.guardLock]）。
 * 不要求登录——密码单独存着，守护账号被退出、删除之后仍然是这一把。
 */
@Composable
fun PureModeDisableScreen(nav: NavController) {
    val pureMode: PureModeRepository = koinInject()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 进页面直接弹密码框；关掉之后还能从按钮再打开
    var verifying by remember { mutableStateOf(true) }

    val turnOff: () -> Unit = {
        scope.launch(Dispatchers.IO) {
            pureMode.disable()
            refreshLaunchersAfterPureModeChanged(context)
            withContext(Dispatchers.Main) {
                Toast.makeText(context, R.string.pure_mode_disabled, Toast.LENGTH_SHORT).show()
                nav.popBackStack()
            }
        }
    }

    val tv = LocalDeviceProfile.current.isTv
    val buttonRequester = remember { FocusRequester() }
    LaunchedEffect(tv) {
        if (tv) {
            withFrameNanos { }
            buttonRequester.requestFocus(scope)
        }
    }

    ToolPage(title = stringResource(R.string.pure_mode_disable_title), onBack = { nav.popBackStack() }) { insets ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(insets.padding),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.widthIn(max = 560.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    stringResource(R.string.pure_mode_disable_verify),
                    style = BvType.Body,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                BvButton(
                    text = stringResource(R.string.accounts_unlock_input_password),
                    onClick = { verifying = true },
                    modifier = Modifier.focusRequester(buttonRequester),
                    large = true,
                )
            }
        }
    }

    if (verifying) {
        AccountUnlockDialog(
            lock = pureMode.guardLock,
            title = stringResource(R.string.pure_mode_disable_verify),
            onDismiss = { verifying = false },
            onUnlocked = turnOff,
        )
    }
}
