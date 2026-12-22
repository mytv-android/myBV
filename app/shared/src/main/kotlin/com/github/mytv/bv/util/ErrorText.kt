package com.github.mytv.bv.util

import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import io.ktor.serialization.ContentConvertException
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException

private const val UNKNOWN = "操作失败，请稍后再试"

/** 给用户看的失败原因。系统和网络库的英文报错换成人话，原文在日志里 */
fun Throwable.readableMessage(): String {
    val text = localizedMessage.orEmpty()
    // 应用自己写的和 B 站返回的都是中文；有的接口把错误码原样放进 message，单独一个“-404”没人看得懂
    val readable = text.any { it in '\u4e00'..'\u9fff' }
    return when {
        this is BiliApiException -> when (kind) {
            BiliErrorKind.RateLimited -> "操作太频繁，请稍后再试"
            BiliErrorKind.NotLoggedIn -> message.ifBlank { "请先登录" }
            else -> message.ifBlank { UNKNOWN }
        }

        readable && this !is SerializationException && this !is ContentConvertException -> text
        this is SerializationException || this is ContentConvertException -> "服务器返回的内容读不懂，请更新应用后再试"
        this is UnknownHostException || this is ConnectException -> "连不上服务器，请检查网络"
        this is InterruptedIOException -> "连接超时，请稍后再试"
        this is IOException -> "网络出错了，请稍后再试"
        else -> UNKNOWN
    }
}
