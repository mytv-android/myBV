package com.github.mytv.bv.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.ui.designsystem.component.BvConfirmDialog
import com.github.mytv.bv.ui.designsystem.component.BvMessages
import dev.aaa1115910.biliapi.http.BiliSessionApi
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 界面发起写操作的唯一入口（设计稿「写操作的规矩」）：
 * - 没登录：先弹登录入口，不让用户写完才发现；
 * - 记住发起时的账号，交给 [BiliSessionApi]，中途换号就取消；
 * - 失败时用统一的提示；草稿由调用方自己保留（[run] 返回 false 时不要清空输入框）。
 *
 * 用法：
 * ```
 * val gate = LocalWriteGate.current
 * gate.withLogin { account -> showComposer = true }           // 打开输入框前
 * gate.run(success = "已发送") { account -> repo.send(account, text) }   // 真正提交
 * ```
 */
@Stable
class WriteGate(
    private val session: BiliSessionApi,
    private val scope: CoroutineScope,
    private val messages: BvMessages,
) {
    internal var askLogin by mutableStateOf(false)

    val isLoggedIn: Boolean get() = session.isLoggedIn

    /** 已登录就带着当前账号执行 [block]，否则弹登录入口。 */
    fun withLogin(block: (WriteAccount) -> Unit) {
        val account = runCatching { session.writeAccount() }.getOrNull()
        if (account == null) askLogin = true else block(account)
    }

    /**
     * 提交一次写操作。[request] 在 IO 线程执行；[onResult] 回主线程，成功为 null，失败为异常。
     *
     * @param account 打开输入框时记下的账号；null 表示用现在的账号
     * @param success 成功提示，null 表示不提示
     */
    fun run(
        account: WriteAccount? = null,
        success: String? = null,
        showError: Boolean = true,
        onResult: (Throwable?) -> Unit = {},
        request: suspend (WriteAccount) -> Unit,
    ) = withLogin { current ->
        scope.launch {
            val error = try {
                withContext(Dispatchers.IO) { request(account ?: current) }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                e
            }
            if (error == null) {
                success?.let { messages.show(it) }
            } else if (showError) {
                if ((error as? BiliApiException)?.kind == BiliErrorKind.NotLoggedIn) askLogin = true
                messages.show(error.userMessage(), durationMs = 5_000L)
            }
            onResult(error)
        }
    }
}

val LocalWriteGate = staticCompositionLocalOf<WriteGate> { error("WriteGate not provided") }

/** 给用户看的失败原因 */
fun Throwable.userMessage(): String = when (this) {
    is BiliApiException -> when (kind) {
        BiliErrorKind.RateLimited -> "操作太频繁，请稍后再试"
        BiliErrorKind.NotLoggedIn -> message.ifBlank { "请先登录" }
        else -> message
    }

    else -> localizedMessage?.takeIf { it.isNotBlank() } ?: "操作失败，请稍后再试"
}

@Composable
internal fun WriteGateHost(gate: WriteGate, nav: NavController) {
    if (gate.askLogin) {
        BvConfirmDialog(
            title = stringResource(R.string.common_login_title),
            text = stringResource(R.string.common_login_text),
            confirmText = stringResource(R.string.common_login_confirm),
            danger = false,
            onConfirm = { nav.navigate(LoginRoute) { launchSingleTop = true } },
            onDismiss = { gate.askLogin = false },
        )
    }
}

@Composable
internal fun rememberWriteGate(session: BiliSessionApi, scope: CoroutineScope, messages: BvMessages): WriteGate =
    remember(session, scope, messages) { WriteGate(session, scope, messages) }
