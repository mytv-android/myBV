package com.github.mytv.bv.viewmodel.offline

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.offline.OfflineError
import com.github.mytv.bv.offline.OfflineItem
import com.github.mytv.bv.offline.OfflineManager
import com.github.mytv.bv.offline.OfflineNetwork
import com.github.mytv.bv.offline.OfflineRequest
import com.github.mytv.bv.offline.OfflineStorage
import com.github.mytv.bv.offline.OfflineTarget
import com.github.mytv.bv.offline.OfflineVolume
import com.github.mytv.bv.offline.offlineErrorOf
import com.github.mytv.bv.offline.unavailableReason
import com.github.mytv.bv.player.entity.Audio
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.player.entity.VideoCodec
import com.github.mytv.bv.repository.PlayUrlResolver
import com.github.mytv.bv.util.OfflineMeteredPolicy
import com.github.mytv.bv.util.OfflinePrefs
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fWarn
import dev.aaa1115910.biliapi.entity.PlayData
import dev.aaa1115910.biliapi.repositories.OfflineCatalog
import dev.aaa1115910.biliapi.repositories.OfflineCatalogEntry
import dev.aaa1115910.biliapi.repositories.OfflineCatalogKind
import dev.aaa1115910.biliapi.repositories.OfflineCatalogRepository
import dev.aaa1115910.biliapi.repositories.OfflineCatalogSection
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/** 「缓存到这台设备」弹层：选哪几集、什么清晰度，先把大小和剩余空间算清楚。 */
@KoinViewModel
class OfflinePickViewModel(
    private val manager: OfflineManager,
    private val storage: OfflineStorage,
    private val catalogRepository: OfflineCatalogRepository,
    private val playUrlResolver: PlayUrlResolver,
) : ViewModel() {
    companion object {
        private val logger = KotlinLogging.logger { }

        /** 取不到这一集的播放地址时给的选项，真正下载时按片源退档 */
        private val FallbackQualities = listOf(
            Resolution.R1080PPlus, Resolution.R1080P, Resolution.R720P, Resolution.R480P, Resolution.R360P,
        )
        private val FallbackAudios = listOf(Audio.A192K, Audio.A132K, Audio.A64K)
        private val FallbackCodecs = listOf(VideoCodec.AVC, VideoCodec.HEVC, VideoCodec.AV1)
    }

    var loading by mutableStateOf(true)
        private set
    var sections by mutableStateOf<List<OfflineCatalogSection>>(emptyList())
        private set
    var sectionIndex by mutableIntStateOf(0)
    var selected by mutableStateOf<Set<Long>>(emptySet())
        private set

    /** 已经在离线缓存里的 cid（包括正在下载的） */
    var cached by mutableStateOf<Map<Long, OfflineItem>>(emptyMap())
        private set

    var qualities by mutableStateOf<List<Resolution>>(emptyList())
        private set
    var audios by mutableStateOf<List<Audio>>(emptyList())
        private set
    var codecs by mutableStateOf<List<VideoCodec>>(emptyList())
        private set
    var quality by mutableStateOf(Resolution.R1080P)
        private set
    var audio by mutableStateOf(Audio.A192K)
        private set
    var codec by mutableStateOf(VideoCodec.AVC)
        private set

    /** 正在看的这一集不能缓存的原因；其他集不受影响 */
    var blocked by mutableStateOf<OfflineError?>(null)
        private set
    var blockedCid by mutableStateOf(0L)
        private set

    var withExtras by mutableStateOf(true)
        private set
    var volumes by mutableStateOf<List<OfflineVolume>>(emptyList())
        private set
    var volumeId by mutableStateOf(OfflineVolume.INTERNAL)
        private set
    var network by mutableStateOf(OfflineNetwork.None)
        private set
    var meteredPolicy by mutableStateOf(OfflineMeteredPolicy.Ask)
        private set

    private var target: OfflineTarget? = null
    private var author = ""
    private var playData by mutableStateOf<PlayData?>(null)
    private var job: Job? = null

    init {
        manager.start()
        viewModelScope.launch { manager.items.collect { list -> cached = list.associateBy { it.cid } } }
        viewModelScope.launch { storage.volumes.collect { volumes = it } }
        viewModelScope.launch { manager.network.collect { network = it } }
        viewModelScope.launch { OfflinePrefs.metered.collect { meteredPolicy = it } }
    }

    /** 弹层打开时调用；旋转屏幕重建时目标没变，不重新加载。 */
    fun open(target: OfflineTarget) {
        if (this.target == target) return
        this.target = target
        job?.cancel()
        loading = true
        sections = emptyList()
        sectionIndex = 0
        selected = emptySet()
        playData = null
        blocked = null
        blockedCid = 0L
        job = viewModelScope.launch { load(target) }
    }

    fun close() {
        job?.cancel()
        target = null
    }

    private suspend fun load(target: OfflineTarget) {
        storage.refresh()
        withExtras = OfflinePrefs.withExtras.first()
        val preferredVolume = OfflinePrefs.volume.first()
        volumeId = volumes.firstOrNull { it.id == preferredVolume && it.available }?.id ?: OfflineVolume.INTERNAL
        cached = manager.items.first().associateBy { it.cid }

        val catalog = try {
            if (target.isPgc) catalogRepository.getPgcCatalog(target.seasonId, target.epid)
            else catalogRepository.getUgcCatalog(target.aid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.fWarn { "Load offline catalog failed: $target $e" }
            target.asCatalog()
        }
        author = catalog.author.ifBlank { target.author }
        sections = catalog.sections
        val current = catalog.sections.flatMap { it.entries }.let { entries ->
            entries.firstOrNull { it.cid == target.cid && target.cid != 0L }
                ?: entries.firstOrNull { it.epid == target.epid && target.epid != 0 }
                ?: entries.firstOrNull()
        }
        if (current != null) {
            sectionIndex = catalog.sections.indexOfFirst { current in it.entries }.coerceAtLeast(0)
            if (current.cid !in cached) selected = setOf(current.cid)
        }
        loadStreams(target, current)
        loading = false
    }

    private suspend fun loadStreams(target: OfflineTarget, entry: OfflineCatalogEntry?) {
        playData = entry?.let { fetchStreams(target, it) }

        val available = playData?.let(playUrlResolver::getAvailableQualities).orEmpty().ifEmpty { FallbackQualities }
        val sounds = playData?.let(playUrlResolver::getAvailableAudios).orEmpty().ifEmpty { FallbackAudios }
        val (wantQuality, wantAudio, wantCodec) = withContext(Dispatchers.IO) {
            Triple(
                Resolution.fromCode(OfflinePrefs.lastQuality()) ?: Prefs.defaultQuality,
                Audio.fromCode(OfflinePrefs.lastAudio()) ?: Prefs.defaultAudio,
                OfflinePrefs.lastCodec().takeIf { it >= 0 }?.let(VideoCodec::fromCode) ?: Prefs.defaultVideoCodec,
            )
        }
        qualities = available.sortedByDescending { it.code }
        audios = sounds.sortedByDescending { it.sortWeight }
        quality = playUrlResolver.selectQuality(available, wantQuality)
        audio = playUrlResolver.selectAudio(sounds, wantAudio)
        updateCodecs(wantCodec)
    }

    private suspend fun fetchStreams(target: OfflineTarget, entry: OfflineCatalogEntry): PlayData? {
        val data = try {
            withContext(Dispatchers.IO) {
                playUrlResolver.fetchPlayData(
                    aid = entry.aid,
                    cid = entry.cid,
                    epid = entry.epid,
                    isPgc = entry.epid != 0,
                    proxyArea = target.proxyArea,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.fWarn { "Load offline streams failed: $target $e" }
            // 分得清原因的才写出来，网络问题留给下载时重试
            block(entry.cid, offlineErrorOf(e.message.orEmpty()).takeIf { it != OfflineError.Unknown })
            return null
        }
        val reason = data.unavailableReason(entry.durationMs) ?: return data
        block(entry.cid, reason)
        return null
    }

    private fun block(cid: Long, reason: OfflineError?) {
        blocked = reason ?: return
        blockedCid = cid
        selected = selected - cid
    }

    private val Audio.sortWeight: Int
        get() = when (this) {
            Audio.AHiRes -> 5
            Audio.ADolbyAtoms -> 4
            Audio.A192K -> 3
            Audio.A132K -> 2
            Audio.A64K -> 1
        }

    private fun codecsOf(quality: Resolution): List<VideoCodec> = playData?.dashVideos.orEmpty()
        .filter { it.quality == quality.code }
        .map { video ->
            video.codecs?.let { VideoCodec.fromCodecString(it, quality == Resolution.RDolby) }
                ?: VideoCodec.fromCodecId(video.codecId)
        }
        .distinct()
        .sortedBy { it.ordinal }

    private fun updateCodecs(preferred: VideoCodec) {
        codecs = codecsOf(quality).ifEmpty { FallbackCodecs }
        codec = if (preferred in codecs) preferred else codecs.first()
    }

    // ---------- 选择 ----------

    fun selectQuality(value: Resolution) {
        quality = value
        updateCodecs(codec)
    }

    fun selectAudio(value: Audio) {
        audio = value
    }

    fun selectCodec(value: VideoCodec) {
        codec = value
    }

    fun changeWithExtras(value: Boolean) {
        withExtras = value
        viewModelScope.launch { OfflinePrefs.setWithExtras(value) }
    }

    fun selectVolume(id: String) {
        volumeId = id
        viewModelScope.launch { OfflinePrefs.setVolume(id) }
    }

    fun canSelect(cid: Long): Boolean = cid !in cached && !(blocked != null && cid == blockedCid)

    fun toggle(cid: Long) {
        if (!canSelect(cid)) return
        selected = if (cid in selected) selected - cid else selected + cid
    }

    val section: OfflineCatalogSection? get() = sections.getOrNull(sectionIndex)

    /** 当前这一段里还能选的 */
    val selectable: List<Long> get() = section?.entries.orEmpty().map { it.cid }.filter(::canSelect).distinct()

    val allSelected: Boolean get() = selectable.let { all -> all.isNotEmpty() && all.all { it in selected } }

    fun toggleAll() {
        val all = selectable.toSet()
        selected = if (allSelected) selected - all else selected + all
    }

    // ---------- 大小与空间 ----------

    private val bytesPerSecond: Long
        get() {
            val data = playData ?: return 0L
            val streams = data.dashVideos.filter { it.quality == quality.code }
            val video = streams.firstOrNull { stream -> stream.codecs?.let(codec::matches) == true } ?: streams.firstOrNull()
            val sound = (data.dashAudios + listOfNotNull(data.dolby, data.flac)).firstOrNull { it.codecId == audio.code }
            return ((video?.bandwidth ?: 0).toLong() + (sound?.bandwidth ?: 0).toLong()) / 8L
        }

    /** 按当前选项估的大小，0 = 估不出 */
    fun estimate(entry: OfflineCatalogEntry): Long = bytesPerSecond * entry.durationMs / 1000L

    val selectedBytes: Long
        get() = sections.flatMap { it.entries }
            .filter { it.cid in selected }
            .distinctBy { it.cid }
            .sumOf { estimate(it) }

    val volume: OfflineVolume? get() = volumes.firstOrNull { it.id == volumeId }

    /** 还能用多少：扣掉留给系统的，和排在前面还没下完的 */
    private val usableBytes: Long
        get() {
            val free = volume?.freeBytes ?: return 0L
            val queued = cached.values.filter { !it.completed && it.volumeId == volumeId }
                .sumOf { (it.totalSize - it.doneSize).coerceAtLeast(0L) }
            return free - queued - OfflineStorage.RESERVE_BYTES
        }

    /** 差多少空间，0 = 够 */
    val missingBytes: Long
        get() = if (volumes.isEmpty()) 0L else (selectedBytes - usableBytes).takeIf { selectedBytes > 0L }?.coerceAtLeast(0L) ?: 0L

    val canConfirm: Boolean get() = !loading && selected.isNotEmpty() && missingBytes == 0L && volume?.available == true

    /** 流量下、还没记住选择：确认前要问一次 */
    val needMeteredAsk: Boolean
        get() = network == OfflineNetwork.Metered && meteredPolicy == OfflineMeteredPolicy.Ask

    /** 加入队列，返回新增条数 */
    suspend fun confirm(allowMetered: Boolean): Int {
        val target = target ?: return 0
        val picked = selected
        val chosen = section
        OfflinePrefs.setLastPick(quality.code, audio.code, codec.ordinal)
        var offset = 0
        val requests = sections.map { section ->
            val entries = section.entries.withIndex()
                .filter { it.value.cid in picked }
                .map { IndexedValue(offset + it.index, it.value) }
            offset += section.entries.size
            OfflineRequest(
                section = section,
                entries = entries,
                author = author,
                proxyArea = target.proxyArea,
                quality = quality,
                audio = audio,
                codec = codec,
                bytesPerSecond = bytesPerSecond,
                volumeId = volumeId,
                withExtras = withExtras,
                allowMetered = allowMetered,
            )
        }.filter { it.entries.isNotEmpty() }
        // 同一个视频既在分 P 又在合集里时，归到正在看的那一段
        return requests.sortedByDescending { it.section === chosen }.sumOf { manager.enqueue(it) }
    }

    fun rememberMetered(policy: OfflineMeteredPolicy) {
        viewModelScope.launch { OfflinePrefs.setMetered(policy) }
    }

    /** 目录接口失败时，至少能缓存正在看的这一集 */
    private fun OfflineTarget.asCatalog(): OfflineCatalog {
        val entry = OfflineCatalogEntry(
            aid = aid, cid = cid, epid = epid, seasonId = seasonId, subType = 0,
            label = "", title = title, cover = cover, durationMs = 0L,
        )
        return OfflineCatalog(
            title = title,
            cover = cover,
            author = author,
            sections = if (cid == 0L) emptyList() else listOf(
                OfflineCatalogSection(
                    kind = if (isPgc) OfflineCatalogKind.Pgc else OfflineCatalogKind.Parts,
                    groupKey = if (isPgc && seasonId != 0) seasonId.toLong() else aid,
                    groupTitle = title,
                    groupCover = cover,
                    title = "",
                    entries = listOf(entry),
                )
            ),
        )
    }
}
