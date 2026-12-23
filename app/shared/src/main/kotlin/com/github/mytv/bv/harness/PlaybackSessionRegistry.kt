package com.github.mytv.bv.harness

import com.github.mytv.bv.player.AbstractVideoPlayer
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.CdnSpeedTester
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** VM 是导航页作用域；这里只在其播放器存活期间保存读取 lambda，dispose 时必须 detach。 */
object PlaybackSessionRegistry {
    data class Metadata(
        val aid: Long = 0,
        val cid: Long = 0,
        val epid: Int = 0,
        val title: String = "",
        val partTitle: String = "",
        val quality: String = "",
        val availableQuality: List<Int> = emptyList(),
        val codec: String = "",
        val loadState: String = "",
        val error: String = "",
        val buffering: Boolean = false,
    )

    data class Snapshot(
        val sessionId: String,
        val metadata: Metadata,
        val playing: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val bufferedPercent: Int,
        val speed: Float,
        val volume: Float,
        val videoWidth: Int,
        val videoHeight: Int,
        val debugInfo: String,
        val capturedAt: Long = System.currentTimeMillis(),
    )

    data class Event(val at: Long, val type: String, val detail: String)

    private class Session(
        val id: String,
        val player: AbstractVideoPlayer,
        val metadata: () -> Metadata,
        val quality: suspend (Int) -> Unit,
        val cdnTest: suspend () -> List<CdnSpeedTester.Measurement>,
    )

    private val sessions = ConcurrentHashMap<String, Session>()
    private val _snapshot = MutableStateFlow<Snapshot?>(null)
    val snapshot = _snapshot.asStateFlow()
    private val events = ArrayDeque<Event>()
    private val lastStates = mutableMapOf<String, String>()
    private var pollJob: Job? = null
    private var activeId: String? = null

    @Synchronized
    fun attach(
        player: AbstractVideoPlayer,
        metadata: () -> Metadata,
        quality: suspend (Int) -> Unit,
        cdnTest: suspend () -> List<CdnSpeedTester.Measurement>,
    ): String {
        val id = UUID.randomUUID().toString()
        sessions[id] = Session(id, player, metadata, quality, cdnTest)
        activeId = id
        record("attach", id)
        if (pollJob?.isActive != true) {
            pollJob = AppScope.launch {
                while (isActive && sessions.isNotEmpty()) {
                    refresh()
                    delay(1_000)
                }
            }
        }
        refresh()
        return id
    }

    @Synchronized
    fun detach(id: String, player: AbstractVideoPlayer) {
        if (sessions[id]?.player !== player) return
        sessions.remove(id)
        lastStates.remove(id)
        record("detach", id)
        if (activeId == id) {
            activeId = sessions.keys.lastOrNull()
            _snapshot.value = null
            activeId?.let { refresh() }
        }
        if (sessions.isEmpty()) {
            pollJob?.cancel()
            pollJob = null
        }
    }

    private fun refresh() {
        val id = activeId ?: return
        val session = sessions[id] ?: return
        val next = runCatching {
            val player = session.player
            Snapshot(
                sessionId = id,
                metadata = session.metadata(),
                playing = player.isPlaying,
                positionMs = player.currentPosition,
                durationMs = player.duration,
                bufferedPercent = player.bufferedPercentage,
                speed = player.speed,
                volume = player.volume,
                videoWidth = player.videoWidth,
                videoHeight = player.videoHeight,
                debugInfo = HarnessRedactor.clean(player.debugInfo, 4_000).text,
            )
        }.getOrElse {
            record("snapshot_error", it.javaClass.simpleName)
            return
        }
        _snapshot.value = next
        val state = listOf(
            next.metadata.aid, next.metadata.cid, next.playing, next.metadata.loadState,
            next.metadata.error, next.metadata.quality, next.metadata.codec, next.metadata.buffering,
        ).joinToString(":")
        val previous = lastStates.put(id, state)
        if (previous != null && previous != state) {
            record(
                "state",
                "playing=${next.playing}; load=${next.metadata.loadState}; quality=${next.metadata.quality}; " +
                    "codec=${next.metadata.codec}; buffering=${next.metadata.buffering}; error=${next.metadata.error}",
            )
        }
    }

    suspend fun play() = onPlayer("play") { it.start() }
    suspend fun pause() = onPlayer("pause") { it.pause() }

    suspend fun seekTo(positionMs: Long) = onPlayer("seek") {
        val target = positionMs.coerceIn(0L, it.duration.takeIf { d -> d > 0 } ?: Long.MAX_VALUE)
        it.seekTo(target)
    }

    suspend fun seekBy(deltaMs: Long) = onPlayer("seek_by") {
        val target = (it.currentPosition + deltaMs).coerceIn(0L, it.duration.takeIf { d -> d > 0 } ?: Long.MAX_VALUE)
        it.seekTo(target)
    }

    suspend fun setSpeed(speed: Float) = onPlayer("speed") {
        require(speed in 0.25f..3f) { "倍速须在 0.25～3.0 之间" }
        it.speed = speed
    }

    suspend fun setVolume(volume: Float) = onPlayer("volume") {
        require(volume in 0f..1f) { "音量须在 0～1 之间" }
        it.volume = volume
    }

    suspend fun setQuality(code: Int) {
        val session = current() ?: throw HarnessException("当前没有可控制的视频播放", "no_player")
        require(code in session.metadata().availableQuality) { "当前视频不提供清晰度代码 $code" }
        session.quality(code)
        record("quality", code.toString())
        refresh()
    }

    suspend fun testCdn(): List<CdnSpeedTester.Measurement> {
        val session = current() ?: throw HarnessException("当前没有可测速的视频播放", "no_player")
        return session.cdnTest().also { record("cdn_test", "${it.size} hosts") }
    }

    private suspend fun onPlayer(type: String, action: (AbstractVideoPlayer) -> Unit) {
        withContext(Dispatchers.Main) {
            val session = current() ?: throw HarnessException("当前没有可控制的视频播放", "no_player")
            action(session.player)
            record(type, session.id)
            refresh()
        }
    }

    private fun current(): Session? = activeId?.let(sessions::get)

    @Synchronized
    fun recentEvents(limit: Int = 50): List<Event> = events.toList().takeLast(limit.coerceIn(1, 200))

    @Synchronized
    private fun record(type: String, detail: String) {
        events.addLast(Event(System.currentTimeMillis(), type, HarnessRedactor.clean(detail, 1_000).text))
        while (events.size > 200) events.removeFirst()
    }
}

/** 详情内嵌全屏与独立 PlayerRoute 分开统计；后者由路由排除，前者由这里立即隐藏 FAB。 */
object HarnessOverlayState {
    val detailFullscreen = MutableStateFlow(false)
    /** 悬浮入口以覆盖层打开 myHarness，底下的详情页与播放器保持组合，播放会话不会解绑。 */
    val open = MutableStateFlow(false)
}
