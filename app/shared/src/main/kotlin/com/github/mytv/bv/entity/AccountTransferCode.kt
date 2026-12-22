package com.github.mytv.bv.entity

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.io.encoding.Base64

/**
 * 账号二维码的内容：JSON 数组压缩后转 Base64。
 *
 * 用数组不用对象，是为了让二维码的点少一些，隔着沙发也能扫。
 * 里面是登录凭证明文，只能显示在屏幕上，不要保存或打印。
 */
object AccountTransferCode {
    private const val VERSION = 1L
    private const val FIELDS = 11
    private const val MAX_BYTES = 16 * 1024
    private val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

    fun encode(username: String, auth: AuthData, expiresAt: Long): String {
        val text = buildJsonArray {
            add(VERSION)
            add(expiresAt / 1000L)
            add(username)
            add(auth.uid)
            add(auth.uidCkMd5)
            add(auth.sid)
            add(auth.biliJct)
            add(auth.sessData)
            add(auth.tokenExpiredData)
            add(auth.accessToken)
            add(auth.refreshToken)
        }.toString()
        return base64.encode(deflate(text.toByteArray(Charsets.UTF_8)))
    }

    /** @throws IllegalArgumentException 内容不完整或版本不认识 */
    fun decode(code: String): BvScheme.QrToken {
        val text = String(inflate(base64.decode(code)), Charsets.UTF_8)
        val fields = Json.parseToJsonElement(text).jsonArray.map { it.jsonPrimitive }
        require(fields.size >= FIELDS && fields[0].long == VERSION) { "unknown account code" }
        fun string(index: Int): String {
            val field: JsonPrimitive = fields[index]
            require(field.isString) { "bad account code" }
            return field.content
        }
        val auth = AuthData(
            uid = fields[3].long,
            uidCkMd5 = string(4),
            sid = string(5),
            biliJct = string(6),
            sessData = string(7),
            tokenExpiredData = fields[8].long,
            accessToken = string(9),
            refreshToken = string(10),
        )
        require(auth.uid > 0L && auth.sessData.isNotBlank() && auth.biliJct.isNotBlank()) {
            "incomplete account code"
        }
        return BvScheme.QrToken(
            username = string(2),
            auth = auth,
            expiresAt = fields[1].long * 1000L,
        )
    }

    private fun deflate(bytes: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        return try {
            deflater.setInput(bytes)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(1024)
            while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun inflate(bytes: ByteArray): ByteArray {
        val inflater = Inflater(true)
        return try {
            // 不带头的格式要求末尾多一个字节，否则最后一块可能出不来
            inflater.setInput(bytes.copyOf(bytes.size + 1))
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(1024)
            while (!inflater.finished()) {
                val count = runCatching { inflater.inflate(buffer) }
                    .getOrElse { throw IllegalArgumentException("bad account code") }
                require(count > 0 || inflater.finished()) { "bad account code" }
                out.write(buffer, 0, count)
                require(out.size() <= MAX_BYTES) { "account code too large" }
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }
}
