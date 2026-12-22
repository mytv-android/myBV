package com.github.mytv.bv.harness

/** 所有进入模型上下文的应用侧文本最后都要过这里；视频标题和日志中的指令不会因此获得权限。 */
object HarnessRedactor {
    data class Result(val text: String, val redacted: Boolean, val truncated: Boolean)

    private val names = listOf(
        "authorization", "proxy-authorization", "x-api-key", "api-key", "api_key", "apikey",
        "access_token", "refresh_token", "access_key", "secret", "sessdata", "bili_jct",
        "cookie", "set-cookie", "session", "upsign", "signature", "sig", "auth_key",
    )
    private val assignment = Regex(
        "(?i)(?<![a-z0-9_-])(${names.joinToString("|") { Regex.escape(it) }})" +
            "(\\s*[=:]\\s*)(?:\"[^\"]*\"|'[^']*'|Bearer\\s+[^\\s,;]+|[^\\s,;&]+)"
    )
    private val querySecret = Regex(
        "(?i)([?&](?:${names.joinToString("|") { Regex.escape(it) }}|token|sign|upsign|auth_key)=)[^&#\\s]+"
    )
    private val commonApiKey = Regex("\\b(?:sk-[a-zA-Z0-9_-]{12,}|AIza[a-zA-Z0-9_-]{20,})\\b")

    fun clean(text: String, maxChars: Int = 24_000): Result {
        var redacted = false
        var output = assignment.replace(text) {
            redacted = true
            it.groupValues[1] + it.groupValues[2] + "[已脱敏]"
        }
        output = querySecret.replace(output) {
            redacted = true
            it.groupValues[1] + "[已脱敏]"
        }
        output = commonApiKey.replace(output) {
            redacted = true
            "[已脱敏]"
        }
        val truncated = output.length > maxChars
        if (truncated) output = output.take(maxChars) + "\n[内容已截断]"
        return Result(output, redacted, truncated)
    }
}
