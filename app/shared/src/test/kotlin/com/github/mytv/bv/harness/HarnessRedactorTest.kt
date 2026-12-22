package com.github.mytv.bv.harness

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HarnessRedactorTest {
    @Test
    fun `credentials and signed urls are removed`() {
        val input = "Authorization: Bearer abcdef\nSESSDATA=secret; bili_jct=csrf\n" +
            "https://cdn.example/video.m4s?upsign=signed&deadline=123&token=token-value"
        val result = HarnessRedactor.clean(input)
        assertTrue(result.redacted)
        assertFalse(result.text.contains("abcdef"))
        assertFalse(result.text.contains("secret"))
        assertFalse(result.text.contains("csrf"))
        assertFalse(result.text.contains("signed"))
        assertFalse(result.text.contains("token-value"))
        assertTrue(result.text.contains("deadline=123"))
    }

    @Test
    fun `ordinary diagnostic text is unchanged`() {
        val input = "播放器 buffering，cookie 尚未配置；错误码 -412"
        val result = HarnessRedactor.clean(input)
        assertEquals(input, result.text)
        assertFalse(result.redacted)
    }

    @Test
    fun `output is bounded`() {
        val result = HarnessRedactor.clean("x".repeat(1000), maxChars = 100)
        assertTrue(result.truncated)
        assertTrue(result.text.length < 130)
    }
}
