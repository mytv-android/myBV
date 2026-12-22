package com.github.mytv.bv.viewmodel.offline

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.offline.OfflineExtrasStore
import com.github.mytv.bv.offline.OfflineGroup
import com.github.mytv.bv.offline.OfflineItem
import com.github.mytv.bv.offline.OfflineManager
import com.github.mytv.bv.offline.OfflineStorage
import com.github.mytv.bv.offline.OfflineSubtitle
import com.github.mytv.bv.offline.toSponsorSegment
import com.github.mytv.bv.player.AbstractVideoPlayer
import com.github.mytv.bv.player.danmaku.DanmakuView
import com.github.mytv.bv.player.danmaku.model.Danmaku
import com.github.mytv.bv.player.entity.PlayMode
import com.github.mytv.bv.player.entity.SponsorSegment
import com.github.mytv.bv.player.entity.toAudioLoudness
import com.github.mytv.bv.util.AppScope
import com.github.mytv.bv.util.Incognito
import com.github.mytv.bv.util.Prefs
import dev.aaa1115910.biliapi.entity.video.Subtitle
import dev.aaa1115910.biliapi.entity.video.SubtitleAiStatus
import dev.aaa1115910.biliapi.entity.video.SubtitleAiType
import dev.aaa1115910.biliapi.entity.video.SubtitleType
import dev.aaa1115910.biliapi.http.entity.video.ClipInfo
import dev.aaa1115910.bilisubtitle.entity.SubtitleItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel
import java.io.File

/** 离线播放打不开的原因，文案由界面给 */
enum class OfflinePlayError { NotFound, StorageRemoved, FileMissing }

/**
 * 离线播放：画面、声音、弹幕、字幕都读本地文件，不联网，也不上报进度。
 * 播放进度存在离线数据库里，和云端历史互不影响。
 */
@KoinViewModel
class OfflinePlayerViewModel(
    private val manager: OfflineManager,
    private val storage: OfflineStorage,
    private val extras: OfflineExtrasStore,
) : ViewModel() {
    private companion object {
        const val SUBTITLE_OFF = -1L

        /** 剩余不足这么久就算看完 */
        const val FINISH_REMAINING_MS = 400L
        const val SNAPSHOT_INTERVAL_MS = 1_000L
        const val SAVE_EVERY = 5
    }

    /** 播放内核和弹幕 View 由播放页创建和释放，这里只使用 */
    var videoPlayer: AbstractVideoPlayer? = null
    var danmakuView: DanmakuView? = null

    var group by mutableStateOf<OfflineGroup?>(null)
        private set

    /** 同一个作品里已经缓存好的 */
    var items by mutableStateOf<List<OfflineItem>>(emptyList())
        private set
    var current by mutableStateOf<OfflineItem?>(null)
        private set
    var error by mutableStateOf<OfflinePlayError?>(null)
        private set

    /** 这次从哪里接着放（毫秒），0 = 从头 */
    var resumedFrom by mutableIntStateOf(0)

    var danmakus by mutableStateOf<List<Danmaku>>(emptyList())
        private set
    var clips by mutableStateOf<List<ClipInfo>>(emptyList())
        private set
    var segments by mutableStateOf<List<SponsorSegment>>(emptyList())
        private set

    var subtitles by mutableStateOf<List<Subtitle>>(emptyList())
        private set
    var subtitleId by mutableLongStateOf(SUBTITLE_OFF)
        private set
    var subtitleItems by mutableStateOf<List<SubtitleItem>>(emptyList())
        private set

    var playMode by mutableStateOf(PlayMode.Sequential)

    private var savedSubtitles = emptyList<OfflineSubtitle>()
    private var currentDir: File? = null
    private var playJob: Job? = null
    private var subtitleJob: Job? = null
    private var incognito = false

    /** 上次开着的字幕语言，换集后接着用；null = 关着 */
    private var subtitleLang: String? = null

    /** 播放内核里现在装的是哪一条；切集过程中和 [current] 不一致，这时读到的位置不能算数 */
    private var loadedId = 0L

    // 退出时播放内核可能已经释放，读不到位置，所以每秒记一次
    private var lastPositionMs = 0L
    private var lastDurationMs = 0L

    init {
        viewModelScope.launch {
            var ticks = 0
            while (isActive) {
                delay(SNAPSHOT_INTERVAL_MS)
                if (snapshot() && ++ticks % SAVE_EVERY == 0) saveProgress()
            }
        }
    }

    /** 播放页准备好之后调用；重新进入时接着放当前这一集。 */
    fun start(itemId: Long) {
        viewModelScope.launch {
            val (hidden, mode) = withContext(Dispatchers.IO) { Incognito.enabled to Prefs.defaultPlayMode }
            incognito = hidden
            playMode = mode
            val item = manager.item(current?.id ?: itemId)
            if (item == null) error = OfflinePlayError.NotFound else play(item)
        }
    }

    fun playCid(cid: Long) {
        items.firstOrNull { it.cid == cid }?.let { switchTo(it) }
    }

    /** 播完了，按播放模式决定接下来放什么 */
    fun onEnded() {
        val item = current?.takeIf { it.id == loadedId } ?: return
        savePlayed(item, lastDurationMs, finished = true)
        lastPositionMs = 0L
        lastDurationMs = 0L
        when (playMode) {
            PlayMode.Single -> Unit
            PlayMode.Sequential -> nextOf(item)?.let { switchTo(it) }
            PlayMode.SingleLoop -> {
                danmakuView?.notifySeek(0L)
                videoPlayer?.seekTo(0L)
            }

            PlayMode.ListLoop -> (nextOf(item) ?: items.firstOrNull())?.let { next ->
                if (next.id == item.id) {
                    danmakuView?.notifySeek(0L)
                    videoPlayer?.seekTo(0L)
                } else switchTo(next)
            }
        }
    }

    private fun nextOf(item: OfflineItem): OfflineItem? =
        items.getOrNull(items.indexOfFirst { it.id == item.id } + 1)?.takeIf { it.id != item.id }

    private fun switchTo(item: OfflineItem) {
        snapshot()
        saveProgress()
        viewModelScope.launch {
            // 进度可能刚改过，重新读一次
            play(manager.item(item.id) ?: return@launch)
        }
    }

    private fun play(item: OfflineItem) {
        playJob?.cancel()
        subtitleJob?.cancel()
        playJob = viewModelScope.launch {
            lastPositionMs = 0L
            lastDurationMs = 0L
            loadedId = 0L
            current = item
            error = null
            resumedFrom = 0
            danmakus = emptyList()
            clips = emptyList()
            segments = emptyList()
            subtitles = emptyList()
            subtitleItems = emptyList()
            subtitleId = SUBTITLE_OFF
            danmakuView?.clearDanmakus()

            group = manager.group(item.groupId)
            items = manager.itemsOfGroup(item.groupId).filter { it.completed }

            val dir = withContext(Dispatchers.IO) {
                if (storage.dirOf(item) == null) storage.refresh()
                storage.dirOf(item)
            }
            currentDir = dir
            if (dir == null) {
                fail(OfflinePlayError.StorageRemoved)
                return@launch
            }
            val video = File(dir, OfflineStorage.VIDEO)
            val audio = File(dir, OfflineStorage.AUDIO)
            val (hasVideo, hasAudio) = withContext(Dispatchers.IO) { video.exists() to audio.exists() }
            if (!hasVideo) {
                if (item.completed) manager.markMissing(item.id)
                fail(OfflinePlayError.FileMissing)
                return@launch
            }

            val meta = extras.loadMeta(dir)
            clips = meta.clips
            segments = meta.segments.map { it.toSponsorSegment() }

            val player = videoPlayer ?: return@launch
            val resume = item.positionMs.takeIf { !item.finished && it > 0L } ?: 0L
            resumedFrom = resume.toInt()
            player.setAudioLoudness(meta.volume?.toAudioLoudness())
            player.setCdnFailoverEnabled(false)
            player.playUrl(listOf(video.asUri()), if (hasAudio) listOf(audio.asUri()) else emptyList())
            player.prepare()
            if (resume > 0L) {
                player.seekTo(resume)
                danmakuView?.notifySeek(resume)
            }
            player.start()
            loadedId = item.id

            danmakus = extras.loadDanmaku(dir)
            danmakuView?.setDanmakus(danmakus)
            savedSubtitles = extras.loadSubtitles(dir)
            subtitles = listOf(subtitleOf(SUBTITLE_OFF, "", "关闭", ai = false)) +
                savedSubtitles.map { subtitleOf(it.id, it.lang, it.name, it.ai) }
            subtitleLang?.let { lang ->
                (savedSubtitles.firstOrNull { it.lang == lang } ?: savedSubtitles.firstOrNull())
                    ?.let { selectSubtitle(it.id) }
            }
        }
    }

    private fun fail(reason: OfflinePlayError) {
        videoPlayer?.stop()
        error = reason
    }

    private fun File.asUri(): String = Uri.fromFile(this).toString()

    private fun subtitleOf(id: Long, lang: String, name: String, ai: Boolean) = Subtitle(
        id = id,
        lang = lang,
        langDoc = name,
        url = "",
        type = if (ai) SubtitleType.AI else SubtitleType.CC,
        aiType = SubtitleAiType.Normal,
        aiStatus = SubtitleAiStatus.None,
    )

    fun selectSubtitle(id: Long) {
        subtitleJob?.cancel()
        val dir = currentDir
        val track = savedSubtitles.firstOrNull { it.id == id }
        subtitleLang = track?.lang
        if (dir == null || track == null) {
            subtitleId = SUBTITLE_OFF
            subtitleItems = emptyList()
            return
        }
        subtitleJob = viewModelScope.launch {
            subtitleItems = extras.loadSubtitleItems(dir, track)
            subtitleId = id
        }
    }

    // ---------- 进度 ----------

    /** 记下当前位置，返回是否正在播放 */
    private fun snapshot(): Boolean {
        val player = videoPlayer ?: return false
        if (loadedId == 0L || loadedId != current?.id) return false
        val duration = player.duration
        val position = player.currentPosition
        if (duration <= 0L || position <= 0L) return false
        lastPositionMs = position
        lastDurationMs = duration
        return player.isPlaying
    }

    /** 切集、退到后台、离开页面时调用 */
    fun saveProgress() {
        val item = current ?: return
        if (lastPositionMs <= 0L || lastDurationMs <= 0L) return
        savePlayed(item, lastPositionMs, finished = lastDurationMs - lastPositionMs < FINISH_REMAINING_MS)
    }

    fun leave() {
        snapshot()
        saveProgress()
        lastPositionMs = 0L
        lastDurationMs = 0L
    }

    private fun savePlayed(item: OfflineItem, positionMs: Long, finished: Boolean) {
        if (incognito) return
        // 页面关掉后也要写完
        AppScope.launch { manager.savePlayed(item.id, if (finished) 0L else positionMs, finished) }
    }
}
