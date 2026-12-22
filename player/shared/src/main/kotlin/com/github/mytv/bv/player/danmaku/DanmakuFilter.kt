package com.github.mytv.bv.player.danmaku

import com.github.mytv.bv.player.danmaku.model.Danmaku

/**
 * 弹幕屏蔽规则（账号规则 + 本机规则合并后的结果）。关键词区分大小写，正则不区分。
 *
 * @param users 发送者 mid 的 CRC32 十六进制（小写），弹幕数据里只有这个
 */
data class DanmakuFilter(
    val keywords: List<String> = emptyList(),
    val regexes: List<String> = emptyList(),
    val users: Set<String> = emptySet(),
) {
    private val compiled: List<Regex> by lazy { regexes.mapNotNull { compile(it).getOrNull() } }

    val size: Int get() = keywords.size + regexes.size + users.size

    fun blocks(danmaku: Danmaku): Boolean = size > 0 && !danmaku.isSelf && (
        (danmaku.midHash.isNotEmpty() && danmaku.midHash in users) ||
            keywords.any { it in danmaku.text } ||
            compiled.any { it.containsMatchIn(danmaku.text) }
        )

    companion object {
        /** 网页端把正则存成 `/…/`，编译前去掉两端的斜杠 */
        fun compile(pattern: String): Result<Regex> = runCatching {
            val body = if (pattern.length > 2 && pattern.startsWith('/') && pattern.endsWith('/')) {
                pattern.substring(1, pattern.length - 1)
            } else {
                pattern
            }
            require(body.isNotEmpty())
            Regex(body, RegexOption.IGNORE_CASE)
        }
    }
}
