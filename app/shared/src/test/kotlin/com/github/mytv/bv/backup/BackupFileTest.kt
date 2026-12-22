package com.github.mytv.bv.backup

import com.github.mytv.bv.entity.AuthData
import com.github.mytv.bv.security.BackupFormatException
import com.github.mytv.bv.security.BackupPasswordException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupFileTest {
    private val document = BackupDocument(
        createdAt = 1_797_688_800_000L,
        deviceName = "客厅电视",
        tv = true,
        appVersion = "1.1.0",
        settings = mapOf("dq" to BackupValue(BackupValue.INT, "80")),
        searchHistory = listOf(BackupSearch("猫", 1L)),
        rules = BackupRules(danmaku = listOf(BackupDanmakuRule("t", "剧透"))),
        sponsorId = "sponsor-secret",
        accounts = listOf(
            BackupAccount(
                name = "小号",
                auth = AuthData(42L, "md5", "sid", "csrf-secret", "sess-secret", 0L, "token-secret", "refresh-secret"),
            )
        ),
        currentUid = 42L,
        webDav = BackupWebDav("https://nas.local/dav", "me", "dav-secret", "myBV"),
    )

    @Test
    fun `encrypted backup keeps everything`() {
        val bytes = BackupFile.encode(document, "correct horse").toByteArray()
        assertTrue(BackupFile.isEncrypted(bytes))
        assertFalse("secret" in bytes.decodeToString())
        assertEquals(document, BackupFile.decode(bytes, "correct horse"))
        assertFailsWith<BackupPasswordException> { BackupFile.decode(bytes, "wrong horse!") }
        assertFailsWith<BackupPasswordException> { BackupFile.decode(bytes, null) }
    }

    @Test
    fun `plain backup never contains secrets`() {
        val text = BackupFile.encode(document, null)
        assertFalse("secret" in text)
        assertFalse("nas.local" in text)
        assertFalse(BackupFile.isEncrypted(text.toByteArray()))
        val restored = BackupFile.decode(text.toByteArray(), null)
        assertEquals(
            setOf(BackupItem.Settings, BackupItem.SearchHistory, BackupItem.Rules),
            restored.items,
        )
        assertTrue(restored.items.none { it.secret })
    }

    @Test
    fun `secrets planted in a plain backup are ignored`() {
        val text = BackupFile.encode(document, null)
            .replace("\"tv\":true", "\"tv\":true,\"sponsorId\":\"planted\"")
        assertNull(BackupFile.decode(text.toByteArray(), null).sponsorId)
    }

    @Test
    fun `other files and newer versions are refused`() {
        assertFailsWith<BackupFormatException> { BackupFile.decode("hello".toByteArray(), null) }
        assertFailsWith<BackupFormatException> { BackupFile.decode(ByteArray(0), null) }
        assertFailsWith<BackupFormatException> { BackupFile.decode("{}".toByteArray(), null) }
        val newer = BackupFile.encode(document.copy(version = 99), null)
        assertFailsWith<BackupFormatException> { BackupFile.decode(newer.toByteArray(), null) }
    }
}
