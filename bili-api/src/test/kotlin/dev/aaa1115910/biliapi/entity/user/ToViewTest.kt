package dev.aaa1115910.biliapi.entity.user

import dev.aaa1115910.biliapi.http.entity.toview.ToViewItem as HttpItem
import kotlin.test.Test
import kotlin.test.assertEquals

/** 稍后再看条目要带上 UP 主 mid：纯净模式按作者过滤时靠它判定。 */
class ToViewTest {

    @Test
    fun `author mid comes from owner`() {
        val mapped = ToViewItem.fromToViewItem(
            HttpItem(
                aid = 1L,
                bvid = "BV1xx411c7mD",
                cid = 2L,
                owner = HttpItem.Owner(name = "up", mid = 42L),
                title = "title",
                pic = "https://i0.hdslb.com/cover.jpg",
                videos = 1,
                progress = 0,
                duration = 10,
            )
        )
        assertEquals(42L, mapped.authorMid)
        assertEquals(ToViewItemType.Archive, mapped.type)
    }

    @Test
    fun `author mid stays zero when the server omits it`() {
        val mapped = ToViewItem.fromToViewItem(
            HttpItem(
                aid = 1L,
                bvid = "",
                cid = 0L,
                owner = HttpItem.Owner(name = "up"),
                title = "",
                pic = "",
                videos = 1,
                progress = 0,
                duration = 0,
            )
        )
        assertEquals(0L, mapped.authorMid)
    }
}
