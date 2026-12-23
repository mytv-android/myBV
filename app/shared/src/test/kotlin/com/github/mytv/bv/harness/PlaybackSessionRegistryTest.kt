package com.github.mytv.bv.harness

import com.github.mytv.bv.player.AbstractVideoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackSessionRegistryTest {
    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun attachedSessionIsVisibleUntilDetached() = runBlocking {
        val player = FakePlayer(position = 12_000, total = 60_000, playing = true)
        val requestedQualities = mutableListOf<Int>()
        val id = PlaybackSessionRegistry.attach(
            player = player,
            metadata = {
                PlaybackSessionRegistry.Metadata(
                    aid = 1, cid = 2, title = "Test video", quality = "720P", availableQuality = listOf(64, 80),
                )
            },
            quality = { requestedQualities += it },
            cdnTest = { emptyList() },
        )
        try {
            val snapshot = PlaybackSessionRegistry.snapshot.value
            assertNotNull(snapshot)
            assertEquals(id, snapshot.sessionId)
            assertEquals("Test video", snapshot.metadata.title)
            assertTrue(snapshot.playing)
            assertEquals(12_000, snapshot.positionMs)
            assertEquals(60_000, snapshot.durationMs)

            PlaybackSessionRegistry.setQuality(80)
            assertEquals(listOf(80), requestedQualities)
        } finally {
            PlaybackSessionRegistry.detach(id, player)
        }
        assertNull(PlaybackSessionRegistry.snapshot.value)
    }

    @Test
    fun detachWithDifferentPlayerDoesNotRemoveSession() = runBlocking {
        val player = FakePlayer()
        val other = FakePlayer()
        val id = PlaybackSessionRegistry.attach(
            player = player,
            metadata = { PlaybackSessionRegistry.Metadata(title = "Keep") },
            quality = {},
            cdnTest = { emptyList() },
        )
        try {
            PlaybackSessionRegistry.detach(id, other)
            assertEquals("Keep", PlaybackSessionRegistry.snapshot.value?.metadata?.title)
        } finally {
            PlaybackSessionRegistry.detach(id, player)
        }
        assertNull(PlaybackSessionRegistry.snapshot.value)
    }

    private class FakePlayer(
        private var position: Long = 0,
        private val total: Long = 0,
        private var playing: Boolean = false,
    ) : AbstractVideoPlayer() {
        override fun initPlayer() {}
        override fun setHeader(headers: Map<String, String>) {}
        override fun playUrl(videoUrl: String?, audioUrl: String?) {}
        override fun prepare() {}
        override fun start() { playing = true }
        override fun pause() { playing = false }
        override fun stop() { playing = false }
        override fun reset() {}
        override fun seekTo(time: Long) { position = time }
        override fun release() {}
        override fun setOptions() {}

        override val isPlaying: Boolean get() = playing
        override val currentPosition: Long get() = position
        override val duration: Long get() = total
        override val bufferedPercentage: Int get() = 25
        override var speed: Float = 1f
        override var volume: Float = 1f
        override val tcpSpeed: Long get() = 0L
        override val debugInfo: String get() = "fake"
        override val videoWidth: Int get() = 1920
        override val videoHeight: Int get() = 1080
    }
}
