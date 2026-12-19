package com.github.mytv.bv.puremode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * 纯净模式的判定规则：关闭时一律放行；开启时只放行已关注 UP 主的视频，
 * 作者未知（null / 0）不放行。
 */
class PureModePolicyTest {

    private val followed = setOf(100L, 200L)

    @Test
    fun `pure mode off allows everything`() {
        assertTrue(PureModePolicy.allowsVideo(pureMode = false, followed = emptySet(), ownerMid = null))
        assertTrue(PureModePolicy.allowsVideo(pureMode = false, followed = emptySet(), ownerMid = 0))
        assertTrue(PureModePolicy.allowsVideo(pureMode = false, followed = emptySet(), ownerMid = 999))
    }

    @Test
    fun `pure mode on allows only followed up`() {
        assertTrue(PureModePolicy.allowsVideo(pureMode = true, followed = followed, ownerMid = 100))
        assertTrue(PureModePolicy.allowsVideo(pureMode = true, followed = followed, ownerMid = 200))
        assertFalse(PureModePolicy.allowsVideo(pureMode = true, followed = followed, ownerMid = 300))
        assertFalse(PureModePolicy.allowsVideo(pureMode = true, followed = emptySet(), ownerMid = 100))
    }

    @Test
    fun `pure mode on rejects unknown owner`() {
        assertFalse(PureModePolicy.allowsVideo(pureMode = true, followed = followed, ownerMid = null))
        assertFalse(PureModePolicy.allowsVideo(pureMode = true, followed = followed, ownerMid = 0))
        assertFalse(PureModePolicy.allowsVideo(pureMode = true, followed = followed, ownerMid = -1))
    }

    @Test
    fun `filter keeps followed authors in order and drops the rest`() {
        val kept = PureModePolicy.filterVideos(true, followed, listOf(1L, 2L, 3L, 2L, 4L)) { mid ->
            when (mid) {
                1L, 2L -> 100L
                3L -> 300L
                else -> null
            }
        }
        assertEquals(listOf(1L, 2L, 2L), kept)
    }

    @Test
    fun `filter is a no-op when pure mode off`() {
        val items = listOf(1L, 2L, 3L)
        val kept = PureModePolicy.filterVideos(false, emptySet(), items) { null }
        assertSame(items, kept)
    }

    @Test
    fun `filter yields empty when nobody is followed`() {
        val kept = PureModePolicy.filterVideos(true, emptySet(), listOf(1L, 2L)) { 100L }
        assertTrue(kept.isEmpty())
    }

    @Test
    fun `mids survive a round trip through the stored string`() {
        val mids = listOf(1L, 2345L, 99_999_999_999L)
        assertEquals("1,2345,99999999999", encodeMids(mids))
        assertEquals(mids.toSet(), decodeMids(encodeMids(mids)))
    }

    @Test
    fun `empty and blank strings decode to an empty set`() {
        assertEquals("", encodeMids(emptyList()))
        assertTrue(decodeMids("").isEmpty())
        assertTrue(decodeMids("   ").isEmpty())
    }

    @Test
    fun `decode ignores garbage and duplicates`() {
        assertEquals(setOf(7L, 8L), decodeMids(" 7, abc,8 ,,8.0,x9, 7"))
    }
}
