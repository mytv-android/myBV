package com.github.mytv.bv.network

import com.github.mytv.bv.player.entity.SponsorSegment
import com.github.mytv.bv.player.entity.SponsorSegmentCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorBlockApiTest {
    @Test
    fun `new assistant is primary and legacy nodes are read only fallback`() {
        assertEquals(
            listOf(
                "https://bsb.prts.cc",
                "https://bsb.mugendaimewtype.com",
                "https://bsb.nkbe.top",
            ),
            SponsorBlockApi.Endpoints.primary,
        )
        assertEquals(
            listOf("https://bsbsb.top", "https://bsbsb.cc"),
            SponsorBlockApi.Endpoints.legacyFallback,
        )
        assertTrue(SponsorBlockApi.Endpoints.primary.none { it in SponsorBlockApi.Endpoints.legacyFallback })
    }

    @Test
    fun `parser keeps only skip sponsor and selfpromo segments and sorts them`() {
        val segments = SponsorBlockApi.parseSegments(
            """
            [
              {"segment":[30,40],"category":"sponsor","actionType":"skip","extra":true},
              {"segment":[10,20],"category":"selfpromo","actionType":"skip"},
              {"segment":[1,2],"category":"intro","actionType":"skip"},
              {"segment":[3,4],"category":"sponsor","actionType":"mute"},
              {"segment":[5,5],"category":"sponsor","actionType":"skip"},
              {"segment":[9,8],"category":"sponsor","actionType":"skip"},
              {"segment":[1],"category":"sponsor","actionType":"skip"}
            ]
            """.trimIndent()
        )

        assertEquals(
            listOf(
                SponsorSegment(10.0, 20.0, "selfpromo"),
                SponsorSegment(30.0, 40.0, "sponsor"),
            ),
            segments,
        )
    }

    @Test
    fun `valid empty response is different from invalid json`() {
        assertEquals(emptyList<SponsorSegment>(), SponsorBlockApi.parseSegments("[]"))
        assertNull(SponsorBlockApi.parseSegments("not-json"))
    }

    @Test
    fun `submission categories match upstream names`() {
        assertEquals("sponsor", SponsorSegmentCategory.Sponsor.apiValue)
        assertEquals("selfpromo", SponsorSegmentCategory.SelfPromo.apiValue)
    }
}
