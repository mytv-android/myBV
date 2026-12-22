package com.github.mytv.bv.viewmodel.login

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.account.AccountLogin
import com.github.mytv.bv.account.LoginDone
import com.github.mytv.bv.util.fInfo
import dev.aaa1115910.biliapi.entity.login.CookieInput
import dev.aaa1115910.biliapi.entity.login.CountryCode
import dev.aaa1115910.biliapi.entity.login.LoginChallenge
import dev.aaa1115910.biliapi.entity.login.LoginChallengeResult
import dev.aaa1115910.biliapi.entity.login.LoginOutcome
import dev.aaa1115910.biliapi.entity.login.PhoneCheckTicket
import dev.aaa1115910.biliapi.entity.login.SmsSendOutcome
import dev.aaa1115910.biliapi.repositories.LoginRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.annotation.KoinViewModel

/** 登录环境有风险时，再用绑定的手机号验证一次 */
data class PhoneCheck(
    val ticket: PhoneCheckTicket,
    val maskedPhone: String,
    val captchaKey: String = "",
)

/**
 * 短信、密码、Cookie、网页登录。
 *
 * 失败时已填的内容都留着；不自动重试，也不打印任何填写的内容。
 */
@KoinViewModel
class LoginViewModel(
    private val loginRepository: LoginRepository,
    private val accountLogin: AccountLogin,
) : ViewModel() {
    private val logger = KotlinLogging.logger { }
    private val sessionId = loginRepository.generateLoginSessionId()

    /** 正在等哪个操作的结果 */
    enum class Busy { None, SendSms, Login, SendCheckSms, VerifyCheck }

    var busy by mutableStateOf(Busy.None)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var done by mutableStateOf<LoginDone?>(null)
        private set

    /** 等用户做完人机验证 */
    var captcha by mutableStateOf<LoginChallenge?>(null)
        private set
    private var afterCaptcha: ((LoginChallengeResult) -> Unit)? = null

    // ---------- 短信 ----------

    var countries by mutableStateOf(listOf(MAINLAND))
        private set
    var country by mutableStateOf(MAINLAND)
        private set
    var phone by mutableStateOf("")
        private set
    var smsCode by mutableStateOf("")
        private set

    /** 多少秒后才能重发 */
    var smsCountdown by mutableIntStateOf(0)
        private set
    private var smsKey = ""
    private var smsTimer: Job? = null
    private var countriesLoaded = false

    private val phoneReady: Boolean
        get() = if (country.code == MAINLAND.code) phone.length == 11 else phone.length in 3..32
    val canSendSms: Boolean get() = phoneReady && smsCountdown == 0 && busy == Busy.None
    val canLoginBySms: Boolean get() = phoneReady && smsCode.length >= 4 && busy == Busy.None

    /** 打开区号列表时才去取，取不到就只有中国大陆 */
    fun loadCountries() {
        if (countriesLoaded) return
        viewModelScope.launch {
            try {
                val list = accountLogin.asGuest { loginRepository.countries() }
                if (list.isNotEmpty()) {
                    countries = list
                    countriesLoaded = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fInfo { "Load country codes failed: ${e.javaClass.simpleName}" }
            }
        }
    }

    fun selectCountry(value: CountryCode) {
        if (value.code != country.code) forgetSms()
        country = value
    }

    fun onPhoneChange(value: String) {
        val next = value.filter { it.isDigit() }.take(32)
        if (next != phone) forgetSms()
        phone = next
    }

    fun onSmsCodeChange(value: String) {
        smsCode = value.filter { it.isDigit() }.take(10)
    }

    /** 换了手机号，之前那条验证码就不算数了 */
    private fun forgetSms() {
        smsKey = ""
        smsCode = ""
        smsTimer?.cancel()
        smsCountdown = 0
    }

    fun sendSms() {
        if (canSendSms) sendSms(null)
    }

    private fun sendSms(result: LoginChallengeResult?): Unit = perform(Busy.SendSms) {
        val outcome = accountLogin.asGuest {
            loginRepository.sendSms(country.code, phone, sessionId, result)
        }
        when (outcome) {
            is SmsSendOutcome.NeedCaptcha -> askCaptcha(outcome.challenge) { sendSms(it) }
            is SmsSendOutcome.Sent -> {
                smsKey = outcome.captchaKey
                smsTimer?.cancel()
                smsTimer = countdown { smsCountdown = it }
            }
        }
    }

    fun loginBySms() {
        if (!canLoginBySms) return
        if (smsKey.isEmpty()) {
            error = IllegalStateException("请先获取验证码")
            return
        }
        loginBySms(null)
    }

    private fun loginBySms(result: LoginChallengeResult?): Unit = perform(Busy.Login) {
        val outcome = accountLogin.asGuest {
            loginRepository.loginBySms(country.code, phone, sessionId, smsCode, smsKey, result)
        }
        handle(outcome) { loginBySms(it) }
    }

    // ---------- 密码 ----------

    var username by mutableStateOf("")
        private set
    var password by mutableStateOf("")
        private set
    val canLoginByPassword: Boolean
        get() = username.isNotBlank() && password.isNotEmpty() && busy == Busy.None

    fun onUsernameChange(value: String) {
        username = value.trim()
    }

    fun onPasswordChange(value: String) {
        password = value
    }

    fun loginByPassword() {
        if (canLoginByPassword) loginByPassword(null)
    }

    private fun loginByPassword(result: LoginChallengeResult?): Unit = perform(Busy.Login) {
        val outcome = accountLogin.asGuest {
            loginRepository.loginByPassword(username, password, result)
        }
        handle(outcome) { loginByPassword(it) }
    }

    // ---------- 二次验证 ----------

    var phoneCheck by mutableStateOf<PhoneCheck?>(null)
        private set
    var checkCode by mutableStateOf("")
        private set
    var checkCountdown by mutableIntStateOf(0)
        private set
    private var checkTimer: Job? = null
    val canVerifyCheck: Boolean
        get() = phoneCheck?.captchaKey?.isNotEmpty() == true && checkCode.length >= 4 && busy == Busy.None

    fun onCheckCodeChange(value: String) {
        checkCode = value.filter { it.isDigit() }.take(10)
    }

    fun closePhoneCheck() {
        phoneCheck = null
        checkCode = ""
        checkTimer?.cancel()
        checkCountdown = 0
    }

    fun sendCheckSms() {
        if (phoneCheck == null || checkCountdown > 0 || busy != Busy.None) return
        perform(Busy.SendCheckSms) {
            askCaptcha(accountLogin.asGuest { loginRepository.phoneCheckCaptcha() }) { sendCheckSms(it) }
        }
    }

    private fun sendCheckSms(result: LoginChallengeResult) {
        val check = phoneCheck ?: return
        perform(Busy.SendCheckSms) {
            val key = accountLogin.asGuest { loginRepository.phoneCheckSendSms(check.ticket, result) }
            phoneCheck = check.copy(captchaKey = key)
            checkTimer?.cancel()
            checkTimer = countdown { checkCountdown = it }
        }
    }

    fun verifyCheck() {
        val check = phoneCheck ?: return
        if (!canVerifyCheck) return
        perform(Busy.VerifyCheck) {
            handle(
                accountLogin.asGuest {
                    loginRepository.phoneCheckLogin(check.ticket, checkCode, check.captchaKey)
                }
            ) { error = IllegalStateException("还需要人机验证，请换一种登录方式") }
        }
    }

    // ---------- Cookie 和网页登录 ----------

    var cookieText by mutableStateOf("")
        private set
    var cookie by mutableStateOf(CookieInput.parse(""))
        private set
    val canLoginByCookie: Boolean
        get() = !cookie.isEmpty && cookie.missing.isEmpty() && busy == Busy.None

    fun onCookieChange(value: String) {
        cookieText = value.take(MAX_COOKIE_LENGTH)
        cookie = CookieInput.parse(cookieText)
    }

    fun loginByCookie() {
        if (canLoginByCookie) loginByCookie(cookie)
    }

    /** 官方网页登录完成后，用它留下的 Cookie 登录 */
    fun loginByWebCookie(text: String) {
        val input = CookieInput.parse(text)
        if (input.missing.isEmpty() && busy == Busy.None) loginByCookie(input)
    }

    private fun loginByCookie(input: CookieInput) = perform(Busy.Login) {
        val owner = accountLogin.asGuest { loginRepository.checkCookie(input) }
            ?: throw IllegalStateException("这组 Cookie 已经失效，请重新复制")
        if (owner.uid != input.uid) {
            throw IllegalStateException("DedeUserID 和 SESSDATA 不是同一个账号的，请重新复制")
        }
        done = accountLogin.finish(input.toCredentials())
        cookieText = ""
        cookie = CookieInput.parse("")
    }

    // ---------- 公共 ----------

    fun clearError() {
        error = null
    }

    fun onCaptchaResult(challenge: String, validate: String, seccode: String) {
        val request = captcha ?: return
        val next = afterCaptcha
        captcha = null
        afterCaptcha = null
        next?.invoke(LoginChallengeResult(request.token, challenge, validate, seccode))
    }

    fun onCaptchaCancelled() {
        captcha = null
        afterCaptcha = null
    }

    private fun askCaptcha(challenge: LoginChallenge, next: (LoginChallengeResult) -> Unit) {
        afterCaptcha = next
        captcha = challenge
    }

    private suspend fun handle(outcome: LoginOutcome, retry: (LoginChallengeResult) -> Unit) {
        when (outcome) {
            is LoginOutcome.NeedCaptcha -> askCaptcha(outcome.challenge, retry)
            is LoginOutcome.NeedPhone -> {
                val info = accountLogin.asGuest { loginRepository.phoneCheckInfo(outcome.ticket) }
                if (!info.supported) {
                    throw IllegalStateException("这次登录有风险，而这个账号不能用手机号验证，请换一种登录方式")
                }
                checkCode = ""
                phoneCheck = PhoneCheck(outcome.ticket, info.maskedPhone)
            }

            is LoginOutcome.Success -> {
                done = accountLogin.finish(outcome.credentials)
                password = ""
                closePhoneCheck()
            }
        }
    }

    private fun perform(kind: Busy, block: suspend () -> Unit) {
        if (busy != Busy.None) return
        busy = kind
        error = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fInfo { "$kind failed: ${e.javaClass.simpleName}" }
                error = e
            } finally {
                busy = Busy.None
            }
        }
    }

    private fun countdown(update: (Int) -> Unit): Job = viewModelScope.launch {
        for (left in RESEND_SECONDS downTo 1) {
            update(left)
            delay(1000)
        }
        update(0)
    }

    companion object {
        val MAINLAND = CountryCode(id = 1, code = "86", name = "中国大陆")
        private const val RESEND_SECONDS = 60
        private const val MAX_COOKIE_LENGTH = 32 * 1024
    }
}
