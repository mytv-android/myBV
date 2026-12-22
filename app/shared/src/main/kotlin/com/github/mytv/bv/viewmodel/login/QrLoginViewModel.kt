package com.github.mytv.bv.viewmodel.login

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.account.AccountLogin
import com.github.mytv.bv.account.LoginDone
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fInfo
import dev.aaa1115910.biliapi.entity.login.LoginCredentials
import dev.aaa1115910.biliapi.entity.login.QrLoginData
import dev.aaa1115910.biliapi.entity.login.QrLoginResult
import dev.aaa1115910.biliapi.entity.login.QrLoginState
import dev.aaa1115910.biliapi.repositories.LoginRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.annotation.KoinViewModel

enum class QrKind {
    /** App 授权，功能最全 */
    App,

    /** 网页登录，App 扫不了上一种时用；没有 App 授权 */
    Web,
}

/**
 * 扫码登录：申请二维码、每 2 秒查一次结果、到点自动换新码。
 *
 * [stop] 或重新 [start] 之后，还在路上的结果一律作废，不会突然把账号换掉。
 */
@KoinViewModel
class QrLoginViewModel(
    private val loginRepository: LoginRepository,
    private val accountLogin: AccountLogin,
) : ViewModel() {
    private val logger = KotlinLogging.logger { }

    var kind by mutableStateOf(QrKind.App)
        private set
    var url by mutableStateOf("")
        private set
    var state by mutableStateOf(QrLoginState.Ready)
        private set

    /** 这张码还有多少秒失效 */
    var secondsLeft by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var done by mutableStateOf<LoginDone?>(null)
        private set

    private var job: Job? = null
    private var session = 0
    private var expectedUid = 0L

    /** @param expectedUid 不为 0 时是给已登录的账号补授权，只接受同一个账号 */
    fun start(kind: QrKind = this.kind, expectedUid: Long = 0L) {
        stop()
        this.kind = kind
        this.expectedUid = expectedUid
        val current = session
        job = viewModelScope.launch {
            try {
                var next = true
                while (next && current == session) next = runCode(current)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fInfo { "Qr login failed: ${e.javaClass.simpleName}" }
                if (current == session) {
                    error = e
                    state = QrLoginState.Error
                }
            }
        }
    }

    fun retry() = start(kind, expectedUid)

    fun stop() {
        session++
        job?.cancel()
        job = null
        url = ""
        secondsLeft = 0
        error = null
        done = null
        state = QrLoginState.Ready
    }

    /** 走完一张码。@return true 表示过期了，要换一张 */
    private suspend fun runCode(current: Int): Boolean = coroutineScope {
        state = QrLoginState.RequestingQRCode
        val code = request()
        url = code.url
        state = QrLoginState.WaitingForScan
        val deadline = SystemClock.elapsedRealtime() + LIFETIME_MS
        val ticker = launch {
            while (true) {
                val left = deadline - SystemClock.elapsedRealtime()
                secondsLeft = ((left + 999) / 1000).toInt().coerceAtLeast(0)
                delay(1000)
            }
        }
        val credentials = try {
            poll(code.key, deadline)
        } finally {
            ticker.cancel()
        }
        if (current != session) return@coroutineScope false
        if (credentials == null) {
            state = QrLoginState.Expired
            return@coroutineScope true
        }
        val result = accountLogin.finish(credentials, expectedUid)
        state = QrLoginState.Success
        done = result
        false
    }

    /** @return null 表示过期 */
    private suspend fun poll(key: String, deadline: Long): LoginCredentials? {
        var failures = 0
        while (true) {
            delay(POLL_INTERVAL_MS)
            val result = try {
                check(key).also { failures = 0 }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 偶尔断一下网不算失败，连着几次都不行再报错
                if (++failures >= MAX_FAILURES) throw e
                null
            }
            if (result != null) when (result.state) {
                QrLoginState.Success -> return result.credentials()
                    ?: throw IllegalStateException("哔哩哔哩没有返回登录信息，请重新扫码")

                QrLoginState.Expired -> return null
                QrLoginState.WaitingForScan, QrLoginState.WaitingForConfirm -> state = result.state
                else -> Unit
            }
            val overdue = SystemClock.elapsedRealtime() - deadline
            // 已经扫了、正在手机上点确认的，多等一会儿
            val grace = if (state == QrLoginState.WaitingForConfirm) CONFIRM_GRACE_MS else 0L
            if (overdue > grace) return null
        }
    }

    private suspend fun request(): QrLoginData = accountLogin.asGuest {
        when (kind) {
            QrKind.App -> loginRepository.requestAppQrLogin(Prefs.buvid)
            QrKind.Web -> loginRepository.requestWebQrLogin()
        }
    }

    private suspend fun check(key: String): QrLoginResult = accountLogin.asGuest {
        when (kind) {
            QrKind.App -> loginRepository.checkAppQrLoginState(key, Prefs.buvid)
            QrKind.Web -> loginRepository.checkWebQrLoginState(key)
        }
    }

    private companion object {
        const val LIFETIME_MS = 180_000L
        const val CONFIRM_GRACE_MS = 30_000L
        const val POLL_INTERVAL_MS = 2_000L
        const val MAX_FAILURES = 5
    }
}
