package com.github.mytv.bv.player

import com.github.mytv.bv.player.entity.PlaybackBufferProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaybackBufferProfileTest {
    @Test
    fun defaultProfileIsBalanced() {
        assertEquals(PlaybackBufferProfile.Balanced, VideoPlayerOptions().bufferProfile)
    }

    @Test
    fun playbackThresholdsIncreaseWithStability() {
        val profiles = PlaybackBufferProfile.entries
        assertTrue(
            profiles.zipWithNext().all { (faster, steadier) ->
                faster.bufferForPlaybackMs < steadier.bufferForPlaybackMs
            }
        )
    }

    @Test
    fun profilesMatchDocumentedThresholds() {
        assertEquals(300, PlaybackBufferProfile.Fast.bufferForPlaybackMs)
        assertEquals(1_000, PlaybackBufferProfile.Balanced.bufferForPlaybackMs)
        assertEquals(2_500, PlaybackBufferProfile.Stable.bufferForPlaybackMs)
    }

    @Test
    fun rebufferThresholdKeepsExtraCushion() {
        PlaybackBufferProfile.entries.forEach { profile ->
            assertTrue(profile.bufferForPlaybackAfterRebufferMs > profile.bufferForPlaybackMs)
        }
    }
}
