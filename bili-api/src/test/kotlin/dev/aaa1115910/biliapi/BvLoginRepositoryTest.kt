package dev.aaa1115910.biliapi

import dev.aaa1115910.biliapi.entity.login.LoginChallengeResult
import dev.aaa1115910.biliapi.entity.login.SmsSendOutcome
import dev.aaa1115910.biliapi.http.util.AppRequestContext
import dev.aaa1115910.biliapi.http.util.generateBuvid
import dev.aaa1115910.biliapi.repositories.LoginRepository
import kotlinx.coroutines.runBlocking

/** 手动跑的短信登录流程：手机号、极验结果和验证码都从终端输入 */
fun main() = runBlocking {
    val repository = LoginRepository()
    val buvid = generateBuvid()
    AppRequestContext.buvidProvider = { buvid }
    val sessionId = repository.generateLoginSessionId()

    print("country code: ")
    val country = readln().trim()
    print("phone: ")
    val phone = readln().trim()

    var outcome = repository.sendSms(country, phone, sessionId)
    if (outcome is SmsSendOutcome.NeedCaptcha) {
        println("gt=${outcome.challenge.gt} challenge=${outcome.challenge.challenge}")
        print("validate: ")
        val validate = readln().trim()
        // 验证通过后 challenge 会变，要用新的
        print("challenge: ")
        val challenge = readln().trim()
        outcome = repository.sendSms(
            countryCode = country,
            phone = phone,
            sessionId = sessionId,
            captcha = LoginChallengeResult(
                token = outcome.challenge.token,
                challenge = challenge,
                validate = validate,
                seccode = "$validate|jordan",
            ),
        )
    }
    val sent = outcome as? SmsSendOutcome.Sent ?: error("still need captcha")
    print("sms code: ")
    val code = readln().trim()
    println(repository.loginBySms(country, phone, sessionId, code, sent.captchaKey))
}
