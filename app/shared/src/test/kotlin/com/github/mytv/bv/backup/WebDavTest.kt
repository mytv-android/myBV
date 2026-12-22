package com.github.mytv.bv.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebDavTest {
    private fun folderUrl(url: String, folder: String = "myBV") =
        WebDavConfig(url, "me", "secret", folder).folderUrl()?.toString()

    @Test
    fun `folder url with or without trailing slash`() {
        assertEquals("https://dav.example.com/myBV/", folderUrl("https://dav.example.com"))
        assertEquals("https://dav.example.com/dav/myBV/", folderUrl("https://dav.example.com/dav"))
        assertEquals("https://dav.example.com/dav/myBV/", folderUrl("https://dav.example.com/dav/"))
        assertEquals("https://dav.example.com/dav/", folderUrl("https://dav.example.com/dav", folder = ""))
        assertEquals(
            "https://dav.example.com/dav/a/%E5%A4%87%E4%BB%BD/",
            folderUrl("https://dav.example.com/dav", folder = "/a/../备份/"),
        )
    }

    @Test
    fun `credentials in the url are dropped`() {
        assertEquals("http://nas/myBV/", folderUrl("http://user:pass@nas/?a=b#c"))
        assertNull(folderUrl("ftp://nas/"))
        assertNull(folderUrl("随便写的"))
    }

    @Test
    fun `listing reads files and skips folders`() {
        val files = WebDavClient.parseListing(
            """<?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response><D:href>/dav/myBV/</D:href><D:propstat><D:prop>
                <D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat></D:response>
              <D:response><D:href>/dav/myBV/myBV-%E5%AE%A2%E5%8E%85.json</D:href><D:propstat><D:prop>
                <D:resourcetype/><D:getcontentlength>1234</D:getcontentlength>
                <D:getlastmodified>Sat, 19 Dec 2026 13:40:00 GMT</D:getlastmodified></D:prop></D:propstat></D:response>
              <D:response><D:href>https://nas.local/dav/myBV/a.bvbackup</D:href><D:propstat><D:prop>
                <D:resourcetype/></D:prop></D:propstat></D:response>
            </D:multistatus>"""
        )
        assertEquals(listOf("myBV-客厅.json", "a.bvbackup"), files.map { it.name })
        assertEquals(1234L, files[0].size)
        assertEquals(1_797_687_600_000L, files[0].modifiedAt)
        assertEquals(0L, files[1].modifiedAt)
    }

    @Test
    fun `other content is refused`() {
        assertFailsWith<WebDavException> { WebDavClient.parseListing("<html><body>login") }
        assertTrue(
            WebDavClient.parseListing(
                """<!DOCTYPE x [<!ENTITY a SYSTEM "file:///etc/passwd">]><x>&a;</x>"""
            ).isEmpty()
        )
    }

    @Test
    fun `password stays out of logs`() {
        assertTrue("secret" !in WebDavConfig("https://a", "me", "secret").toString())
    }
}
