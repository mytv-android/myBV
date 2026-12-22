package com.github.mytv.bv.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupKeysTest {
    @Test
    fun `credentials are never settings`() {
        listOf(
            "il", "uid", "sid", "sd", "bj", "ucm", "ted", "access_token", "refresh_token",
            "web_extra_cookies", "sponsor_block_user_id", "pure_mode_guard_lock",
            "webdav_password", "webdav_url", "account_role_play", "some_new_token", "myPassword",
            "myharness_config", "myharness_key_endpoint-id",
        ).forEach { assertFalse(BackupKeys.isSetting(it), it) }
    }

    @Test
    fun `ordinary settings are backed up`() {
        listOf("dq", "bv_theme_source", "theme_type", "density", "offline_parallel", "a_future_setting")
            .forEach { assertTrue(BackupKeys.isSetting(it), it) }
    }

    @Test
    fun `rules are not mixed into settings`() {
        listOf("danmaku_rules", "comment_filter_words", "dynamic_mute_goods")
            .forEach { assertFalse(BackupKeys.isSetting(it), it) }
    }

    @Test
    fun `scale only fits the same kind of device`() {
        assertFalse(BackupKeys.fitsDevice("density", sameKindOfDevice = false))
        assertTrue(BackupKeys.fitsDevice("density", sameKindOfDevice = true))
        assertTrue(BackupKeys.fitsDevice("dq", sameKindOfDevice = false))
    }

    @Test
    fun `rules are merged without duplicates`() {
        assertEquals("a\nb\nc", BackupKeys.mergeRule("comment_filter_words", "a\nb", "b\nc"))
        assertEquals(1, BackupKeys.addedRules("comment_filter_words", "a\nb", "b\nc"))
        assertEquals("1,2", BackupKeys.mergeRule("comment_filter_users", "1", "1,2"))
        assertEquals("7 旧名字", BackupKeys.mergeRule("dynamic_mute_users", "7 旧名字", "7 新名字"))
        assertEquals("a", BackupKeys.mergeRule("comment_filter_words", null, "a"))
    }

    @Test
    fun `switch stays on when either side is on`() {
        assertEquals("true", BackupKeys.mergeRule("comment_filter_goods", "true", "false"))
        assertEquals("true", BackupKeys.mergeRule("comment_filter_goods", null, "true"))
        assertEquals("false", BackupKeys.mergeRule("comment_filter_goods", "false", "false"))
        assertEquals(1, BackupKeys.addedRules("comment_filter_goods", "false", "true"))
    }
}
