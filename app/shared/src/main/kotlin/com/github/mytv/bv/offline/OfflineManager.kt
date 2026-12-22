package com.github.mytv.bv.offline

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.github.mytv.bv.BVApp
import com.github.mytv.bv.entity.proxy.ProxyArea
import com.github.mytv.bv.player.entity.Audio
import com.github.mytv.bv.player.entity.Resolution
import com.github.mytv.bv.player.entity.VideoCodec
import com.github.mytv.bv.repository.PlayUrlResolver
import com.github.mytv.bv.util.OfflineMeteredPolicy
import com.github.mytv.bv.util.OfflinePrefs
import com.github.mytv.bv.util.PrefKeys
import com.github.mytv.bv.util.Prefs
import com.github.mytv.bv.util.fException
import com.github.mytv.bv.util.fInfo
import com.github.mytv.bv.util.isExpectedNetworkFailure
import dev.aaa1115910.biliapi.entity.PlayData
import dev.aaa1115910.biliapi.repositories.AuthRepository
import dev.aaa1115910.biliapi.repositories.OfflineCatalogEntry
import dev.aaa1115910.biliapi.repositories.OfflineCatalogKind
import dev.aaa1115910.biliapi.repositories.OfflineCatalogSection
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** 队列里的一条此刻在做什么。只在内存里，进程没了就没了。 */
enum class OfflinePhase { Resolving, Downloading, Extras, Moving, Exporting, WaitNetwork, WaitWifi, WaitStorage }

data class OfflineLive(
    val phase: OfflinePhase,
    val done: Long = 0L,
    val total: Long = 0L,
    /** 字节 / 秒 */
    val speed: Long = 0L,
) {
    val progress: Float get() = if (total > 0L) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    val remainingSeconds: Long? get() = if (speed > 0L && total > done) (total - done) / speed else null
}

/** 选集弹层确认后的一次缓存请求。 */
data class OfflineRequest(
    val section: OfflineCatalogSection,
    /** 条目和它在作品里的顺序 */
    val entries: List<IndexedValue<OfflineCatalogEntry>>,
    val author: String,
    val proxyArea: ProxyArea,
    val quality: Resolution,
    val audio: Audio,
    val codec: VideoCodec,
    /** 估算大小用，0 = 估不出 */
    val bytesPerSecond: Long,
    val volumeId: String,
    val withExtras: Boolean,
    val allowMetered: Boolean,
)

enum class OfflineNetwork { None, Unmetered, Metered }

/** 换存储位置的结果 */
data class OfflineMoveResult(val moved: Int, val failed: Int, val noSpace: Boolean)

/**
 * 离线缓存的下载队列。
 *
 * 分工：数据库存「用户要什么、下到哪了」，[live] 存「现在在干什么」。进程被杀后
 * 正在下的重新排队（[start]），文件长度就是断点，不需要另外记。
 *
 * 只处理当前账号的条目：换号后上一个账号的停下来、留在队列里，换回来接着下。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Single
class OfflineManager(
    private val playUrlResolver: PlayUrlResolver,
    private val authRepository: AuthRepository,
    private val storage: OfflineStorage,
    private val extras: OfflineExtrasStore,
) {
    companion object {
        /** 前台下载服务在 app/ui 里，这里只按名字启动 */
        const val SERVICE_CLASS = "com.github.mytv.bv.ui.feature.offline.OfflineDownloadService"
        private const val MAX_NETWORK_RETRY = 5
        private const val SQL_BATCH = 500
        private val WaitPhases = setOf(OfflinePhase.WaitNetwork, OfflinePhase.WaitWifi, OfflinePhase.WaitStorage)
        private val logger = KotlinLogging.logger { }
    }

    private class Running(val item: OfflineItem, val job: Job)

    /** 断网、换号：不算失败，回到队列里等 */
    private class RequeueException : Exception()

    private val context: Context get() = BVApp.context
    private val dao: OfflineDao by lazy { OfflineDatabase.get(context).offlineDao() }
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO +
            CoroutineExceptionHandler { _, e -> logger.fException(e) { "Offline queue error" } }
    )
    private val started = AtomicBoolean(false)
    private val kicks = Channel<Unit>(Channel.CONFLATED)
    private val lock = Mutex()
    private val running = ConcurrentHashMap<Long, Running>()

    private val _live = MutableStateFlow<Map<Long, OfflineLive>>(emptyMap())
    val live: StateFlow<Map<Long, OfflineLive>> = _live.asStateFlow()

    private val _activeCount = MutableStateFlow(0)

    /** 正在下载的条数，前台服务据此决定去留 */
    val activeCount: StateFlow<Int> = _activeCount.asStateFlow()

    private val _network = MutableStateFlow(OfflineNetwork.None)
    val network: StateFlow<OfflineNetwork> = _network.asStateFlow()

    @Volatile
    private var serviceRunning = false

    /** 当前账号，0 = 没登录 */
    val ownerMid: Flow<Long> by lazy {
        BVApp.dataStoreManager.getPreferenceFlow(PrefKeys.prefUidRequest).distinctUntilChanged()
    }
    val groups: Flow<List<OfflineGroup>> by lazy { ownerMid.flatMapLatest { dao.observeGroups(it) } }
    val items: Flow<List<OfflineItem>> by lazy { ownerMid.flatMapLatest { dao.observeItems(it) } }
    val pendingCount: Flow<Int> by lazy { ownerMid.flatMapLatest { dao.observePending(it) } }

    // ---------- 启动 ----------

    /** 界面第一次显示时调用；重复调用没有影响。 */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        watchNetwork()
        scope.launch {
            dao.requeueInterrupted()
            storage.refresh()
            storage.cleanOrphans()
            checkFiles()
            launch { for (signal in kicks) schedule() }
            kick()
            launch { ownerMid.drop(1).collect { kick() } }
            launch { OfflinePrefs.parallel.drop(1).collect { kick() } }
            launch { OfflinePrefs.metered.drop(1).collect { kick() } }
            launch { storage.volumes.drop(1).collect { kick() } }
            launch { network.drop(1).collect { kick() } }
        }
    }

    private fun kick() {
        kicks.trySend(Unit)
    }

    /** 已完成但文件没了（被清理软件删掉）：标成失败，可以重试 */
    private suspend fun checkFiles() {
        items.first().filter { it.completed }.forEach { item ->
            val dir = storage.dirOf(item) ?: return@forEach
            if (!File(dir, OfflineStorage.VIDEO).exists()) markMissing(item.id)
        }
    }

    suspend fun markMissing(id: Long) = dao.setFailed(id, OfflineError.Missing.name, "")

    private fun watchNetwork() {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        fun read() {
            val capabilities = manager.activeNetwork?.let { manager.getNetworkCapabilities(it) }
            _network.value = when {
                capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true -> OfflineNetwork.None
                manager.isActiveNetworkMetered -> OfflineNetwork.Metered
                else -> OfflineNetwork.Unmetered
            }
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = later()
            override fun onLost(network: Network) = later()

            // 回调里立刻读到的可能还是旧网络，等系统切完再读
            private fun later() {
                scope.launch {
                    delay(500)
                    runCatching { read() }
                }
            }
        }
        runCatching { read() }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                manager.registerDefaultNetworkCallback(callback)
            } else {
                manager.registerNetworkCallback(
                    NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                    callback,
                )
            }
        }.onFailure { logger.fException(it) { "Watch network failed" } }
    }

    // ---------- 队列操作 ----------

    /** 加入队列，返回新增的条数；已经缓存过的跳过。 */
    suspend fun enqueue(request: OfflineRequest): Int = withContext(Dispatchers.IO) {
        start()
        val mid = ownerMid.first()
        val kind = when (request.section.kind) {
            OfflineCatalogKind.Parts -> OfflineGroupKind.Video
            OfflineCatalogKind.UgcSeason -> OfflineGroupKind.UgcSeason
            OfflineCatalogKind.Pgc -> OfflineGroupKind.Pgc
        }
        val now = System.currentTimeMillis()
        val group = OfflineGroup(
            id = OfflineGroup.idOf(mid, kind, request.section.groupKey),
            ownerMid = mid,
            kind = kind,
            title = request.section.groupTitle,
            cover = request.section.groupCover,
            author = request.author,
            createdAt = now,
        )
        dao.insertGroup(group)
        val inserted = dao.insertItems(request.entries.map { (index, entry) ->
            OfflineItem(
                ownerMid = mid,
                groupId = group.id,
                aid = entry.aid,
                cid = entry.cid,
                epid = entry.epid,
                seasonId = entry.seasonId,
                subType = entry.subType,
                proxyArea = request.proxyArea.ordinal,
                title = entry.title,
                label = entry.label,
                cover = entry.cover,
                sortIndex = index,
                durationMs = entry.durationMs,
                quality = request.quality.code,
                audio = request.audio.code,
                codec = request.codec.ordinal,
                estimatedSize = request.bytesPerSecond * entry.durationMs / 1000L,
                volumeId = request.volumeId,
                withExtras = request.withExtras,
                allowMetered = request.allowMetered,
                createdAt = now,
            )
        }).count { it != -1L }
        dao.deleteEmptyGroups()
        kick()
        scope.launch {
            val file = storage.groupCover(group.id)
            if (!file.exists()) runCatching { extras.saveImage(group.cover, file) }
        }
        inserted
    }

    suspend fun pause(ids: Collection<Long>) = withContext(Dispatchers.IO) {
        ids.chunked(SQL_BATCH).forEach { dao.pause(it) }
        ids.forEach { running[it]?.job?.cancel() }
        clearWaiting(ids)
        kick()
    }

    /** 继续，也用于重试失败的。[allowMetered] = 用户同意这些条目用流量 */
    suspend fun resume(ids: Collection<Long>, allowMetered: Boolean = false) = withContext(Dispatchers.IO) {
        ids.chunked(SQL_BATCH).forEach {
            if (allowMetered) dao.allowMetered(it)
            dao.resume(it)
        }
        kick()
    }

    suspend fun remove(ids: Collection<Long>) = withContext(Dispatchers.IO) {
        val jobs = ids.mapNotNull { running[it]?.job }
        jobs.forEach { it.cancel() }
        jobs.joinAll()
        ids.chunked(SQL_BATCH).forEach { batch ->
            val removed = dao.items(batch)
            dao.deleteItems(batch)
            removed.forEach { storage.dirOf(it)?.deleteRecursively() }
            removed.map { it.groupId }.distinct().forEach { groupId ->
                if (dao.itemsOfGroup(groupId).isEmpty()) storage.groupCover(groupId).delete()
            }
        }
        dao.deleteEmptyGroups()
        clearWaiting(ids)
        storage.refresh()
        kick()
    }

    /** 更新弹幕、字幕等，返回有东西没更新成的条数 */
    suspend fun updateExtras(ids: Collection<Long>, parts: Set<OfflineExtra>): Int = withContext(Dispatchers.IO) {
        var failed = 0
        for (item in ids.chunked(SQL_BATCH).flatMap { dao.items(it) }) {
            val dir = storage.dirOf(item)
            if (dir == null || !item.completed) {
                failed++
                continue
            }
            setLive(item.id, OfflineLive(OfflinePhase.Extras))
            try {
                // 剧集的片头片尾在播放地址里
                val playData = if (OfflineExtra.Segments in parts && item.epid != 0) {
                    runCatching { fetchPlayData(item) }.getOrNull()
                } else null
                if (extras.update(item, dir, parts, playData).isEmpty()) {
                    dao.setExtrasAt(item.id, System.currentTimeMillis())
                } else failed++
            } finally {
                clearLive(item.id)
            }
        }
        failed
    }

    /** 把缓存好的搬到另一个存储。先复制完再删原来的，中途断电不会丢。 */
    suspend fun move(ids: Collection<Long>, volumeId: String): OfflineMoveResult = withContext(Dispatchers.IO) {
        var moved = 0
        var failed = 0
        var noSpace = false
        val movable = ids.chunked(SQL_BATCH).flatMap { dao.items(it) }
            .filter { it.completed && it.volumeId != volumeId }
        for (item in movable) {
            val from = storage.dirOf(item)
            val to = storage.dirOf(item, volumeId)
            if (from == null || to == null || !from.exists()) {
                failed++
                continue
            }
            val total = from.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            if (storage.freeBytes(to) < total + OfflineStorage.RESERVE_BYTES) {
                noSpace = true
                failed++
                continue
            }
            val meter = Meter(item.id, OfflinePhase.Moving)
            meter.begin(0L, total)
            try {
                from.listFiles().orEmpty().filter { it.isFile }.forEach { copy(it, File(to, it.name), meter) }
                dao.setVolume(item.id, volumeId)
                from.deleteRecursively()
                moved++
            } catch (e: IOException) {
                logger.fException(e) { "Move failed: [cid=${item.cid}]" }
                to.deleteRecursively()
                failed++
            } finally {
                clearLive(item.id)
            }
        }
        storage.refresh()
        OfflineMoveResult(moved, failed, noSpace)
    }

    private suspend fun copy(from: File, to: File, meter: Meter) {
        val caller = currentCoroutineContext()
        from.inputStream().use { input ->
            to.outputStream().use { output ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    caller.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    meter.add(count)
                }
            }
        }
    }

    /** 离线播放的进度，和云端历史互不影响 */
    suspend fun savePlayed(id: Long, positionMs: Long, finished: Boolean) =
        dao.setPlayed(id, positionMs, finished, System.currentTimeMillis())

    suspend fun item(id: Long): OfflineItem? = dao.item(id)
    suspend fun group(id: String): OfflineGroup? = dao.group(id)
    suspend fun itemsOfGroup(groupId: String): List<OfflineItem> = dao.itemsOfGroup(groupId)

    internal fun reportExport(id: Long, done: Long, total: Long) =
        setLive(id, OfflineLive(OfflinePhase.Exporting, done, total))

    internal fun finishExport(id: Long) = clearLive(id)

    // ---------- 调度 ----------

    private suspend fun schedule() = lock.withLock {
        val mid = ownerMid.first()
        if ((authRepository.mid ?: 0L) != mid) {
            // 换号时偏好先变、登录态后变，等两边一致再动
            stopOthers(mid)
            scope.launch {
                delay(1_000)
                kick()
            }
            return@withLock
        }
        stopOthers(mid)
        val state = network.value
        val always = OfflinePrefs.metered.first() == OfflineMeteredPolicy.Always
        fun allowed(item: OfflineItem) = when (state) {
            OfflineNetwork.None -> false
            OfflineNetwork.Unmetered -> true
            OfflineNetwork.Metered -> always || item.allowMetered
        }
        // 切到流量或断网：没同意用流量的先停
        running.values.filterNot { allowed(it.item) }.forEach { it.job.cancel() }

        val limit = OfflinePrefs.parallel.first()
        var free = limit - running.size
        val waiting = mutableMapOf<Long, OfflineLive>()
        for (item in dao.queued(mid)) {
            if (running.containsKey(item.id)) continue
            when {
                state == OfflineNetwork.None -> waiting[item.id] = OfflineLive(OfflinePhase.WaitNetwork)
                !allowed(item) -> waiting[item.id] = OfflineLive(OfflinePhase.WaitWifi)
                storage.dirOf(item) == null -> waiting[item.id] = OfflineLive(OfflinePhase.WaitStorage)
                free > 0 -> {
                    free--
                    launchItem(item)
                }
            }
        }
        _live.update { current ->
            current.filterValues { it.phase !in WaitPhases } + waiting.filterKeys { !running.containsKey(it) }
        }
        if (running.isNotEmpty()) ensureService()
    }

    private fun stopOthers(mid: Long) {
        running.values.filter { it.item.ownerMid != mid }.forEach { it.job.cancel() }
    }

    private fun launchItem(item: OfflineItem) {
        val job = scope.launch(start = CoroutineStart.LAZY) { run(item.id) }
        running[item.id] = Running(item, job)
        _activeCount.value = running.size
        job.invokeOnCompletion {
            running.remove(item.id)
            _activeCount.value = running.size
            kick()
        }
        job.start()
    }

    private suspend fun run(id: Long) {
        // 排队期间可能已经被暂停或删除
        if (dao.setDownloading(id) == 0) return
        val item = dao.item(id) ?: return
        val dir = storage.dirOf(item)
        try {
            if (dir == null) throw RequeueException()
            setLive(id, OfflineLive(OfflinePhase.Resolving, dir.downloadedBytes(), item.totalSize))
            download(id, dir)
            setLive(id, OfflineLive(OfflinePhase.Extras, 1L, 1L))
            val parts = if (item.withExtras) OfflineExtra.entries.toSet() else setOf(OfflineExtra.Cover)
            if (extras.update(item, dir, parts).isEmpty()) dao.setExtrasAt(id, System.currentTimeMillis())
            dao.setCompleted(id, System.currentTimeMillis())
            logger.fInfo { "Offline completed: [av=${item.aid}, cid=${item.cid}]" }
        } catch (e: CancellationException) {
            throw e
        } catch (_: RequeueException) {
            // finally 里会放回队列
        } catch (e: OfflineFailure) {
            logger.fInfo { "Offline failed: [av=${item.aid}, cid=${item.cid}] ${e.message}" }
            dao.setFailed(id, e.error.name, e.detail)
        } catch (e: Exception) {
            logger.fException(e) { "Offline failed: [av=${item.aid}, cid=${item.cid}]" }
            dao.setFailed(id, OfflineError.Unknown.name, e.message.orEmpty())
        } finally {
            withContext(NonCancellable) {
                dir?.let { dao.setDone(id, it.downloadedBytes()) }
                dao.requeue(id)
                clearLive(id)
                storage.refresh()
            }
        }
    }

    /** 反复「取地址 → 接着下」，直到下完或者确定下不了。 */
    private suspend fun download(id: Long, dir: File) {
        var retries = 0
        var lastDone = dir.downloadedBytes()
        var expired = false
        while (true) {
            try {
                downloadOnce(id, dir)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: OfflineFailure) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                val done = dir.downloadedBytes()
                val progressed = done > lastDone
                lastDone = done
                if (progressed) {
                    retries = 0
                    expired = false
                }
                when {
                    e is AddressExpiredException -> {
                        // 地址过期重取一次；重取后还是一个字节都下不到，就是真的打不开
                        if (expired) throw OfflineFailure(OfflineError.Address, e.message.orEmpty())
                        expired = true
                    }

                    network.value == OfflineNetwork.None -> throw RequeueException()
                    e is IOException || e.isExpectedNetworkFailure() -> {
                        if (++retries > MAX_NETWORK_RETRY) throw OfflineFailure(OfflineError.Network, e.message.orEmpty())
                        delay(2_000L * retries)
                    }

                    else -> throw classify(e)
                }
            }
        }
    }

    private suspend fun fetchPlayData(item: OfflineItem): PlayData = playUrlResolver.fetchPlayData(
        aid = item.aid,
        cid = item.cid,
        epid = item.epid,
        isPgc = item.epid != 0,
        preferApiType = Prefs.apiType,
        preferCodec = VideoCodec.fromCode(item.codec),
        proxyArea = ProxyArea.entries.getOrElse(item.proxyArea) { ProxyArea.MainLand },
    )

    private suspend fun downloadOnce(id: Long, dir: File) {
        // 每次都重读：上一次取地址时可能已经改成实际的清晰度
        val item = dao.item(id) ?: throw CancellationException("item removed")
        val apiType = Prefs.apiType
        val playData = fetchPlayData(item)
        playData.unavailableReason(item.durationMs)?.let { throw OfflineFailure(it) }

        val quality = playUrlResolver.selectQuality(
            available = playUrlResolver.getAvailableQualities(playData),
            preferred = Resolution.fromCode(item.quality) ?: Resolution.R1080P,
        )
        val audio = playUrlResolver.selectAudio(
            available = playUrlResolver.getAvailableAudios(playData),
            preferred = Audio.fromCode(item.audio) ?: Audio.A192K,
        )
        val codec = playUrlResolver.selectCodec(playData, quality, VideoCodec.fromCode(item.codec), apiType).selected
        val streams = playUrlResolver.selectStreams(
            playData = playData,
            qn = quality.code,
            codec = codec,
            audio = audio,
            apiType = apiType,
            proxyArea = ProxyArea.entries.getOrElse(item.proxyArea) { ProxyArea.MainLand },
        )

        val headers = OfflineHttp.mediaHeaders(apiType)
        val videoHead = OfflineHttp.head(streams.videoUrls, headers)
        if (videoHead.bytes.isEncryptedMp4()) throw OfflineFailure(OfflineError.Encrypted)
        val audioHead = streams.audioUrls.takeIf { it.isNotEmpty() }?.let { OfflineHttp.head(it, headers) }
        val videoKey = streams.videoUrl.streamKey()
        val audioKey = streams.audioUrl?.streamKey().orEmpty()

        withContext(Dispatchers.IO) { dir.mkdirs() }
        // 换了流就不能接着旧文件下
        if (item.videoKey != videoKey || item.videoSize != videoHead.total) dir.discard(OfflineStorage.VIDEO)
        if (item.audioKey != audioKey || item.audioSize != (audioHead?.total ?: 0L)) dir.discard(OfflineStorage.AUDIO)
        dao.setStreams(
            id = id,
            quality = quality.code,
            audio = streams.audio?.codecId ?: audio.code,
            codec = codec.ordinal,
            width = streams.video?.width ?: 0,
            height = streams.video?.height ?: 0,
            videoKey = videoKey,
            audioKey = audioKey,
            videoSize = videoHead.total,
            audioSize = audioHead?.total ?: 0L,
            durationMs = playData.durationMs,
        )
        extras.savePlayMeta(dir, playData)

        val total = videoHead.total + (audioHead?.total ?: 0L)
        val done = dir.downloadedBytes()
        val missing = total - done + OfflineStorage.RESERVE_BYTES - storage.freeBytes(dir)
        if (total > done && missing > 0L) throw OfflineFailure(OfflineError.NoSpace, missing.toString())

        val meter = Meter(id, OfflinePhase.Downloading)
        meter.begin(done, total)
        coroutineScope {
            // 每隔几秒记一次，进程被杀后列表里的进度不会差太多
            val saver = launch {
                while (true) {
                    delay(5_000)
                    dao.setDone(id, meter.done)
                }
            }
            try {
                if (audioHead != null) {
                    fetch(streams.audioUrls, headers, File(dir, OfflineStorage.AUDIO), audioHead.total, meter)
                }
                fetch(streams.videoUrls, headers, File(dir, OfflineStorage.VIDEO), videoHead.total, meter)
            } finally {
                saver.cancel()
            }
        }
    }

    private suspend fun fetch(
        urls: List<String>,
        headers: Map<String, String>,
        file: File,
        total: Long,
        meter: Meter,
    ) {
        if (file.length() == total) return
        file.delete()
        val part = File(file.path + OfflineStorage.PART)
        try {
            OfflineHttp.download(urls, headers, part, total, meter::add)
        } catch (e: OfflineFailure) {
            // 磁盘写满时补上还差多少
            if (e.error != OfflineError.NoSpace) throw e
            val missing = meter.total - meter.done + OfflineStorage.RESERVE_BYTES - storage.freeBytes(file.parentFile!!)
            throw OfflineFailure(OfflineError.NoSpace, missing.coerceAtLeast(1L).toString())
        }
        if (!part.renameTo(file)) throw OfflineFailure(OfflineError.Storage)
    }

    private fun File.discard(name: String) {
        File(this, name).delete()
        File(this, name + OfflineStorage.PART).delete()
    }

    /** 地址里的文件名标识了具体是哪一路流，换 CDN、换签名都不变 */
    private fun String.streamKey(): String = substringBefore('?').substringAfterLast('/')

    private fun classify(e: Exception): OfflineFailure {
        val message = e.message.orEmpty()
        return OfflineFailure(offlineErrorOf(message), message)
    }

    // ---------- 前台服务 ----------

    private fun ensureService() {
        if (serviceRunning) return
        runCatching {
            // 在后台时系统不允许启动前台服务，下载照常进行，只是进程可能被回收
            ContextCompat.startForegroundService(context, Intent().setClassName(context, SERVICE_CLASS))
        }.onFailure { logger.fInfo { "Start offline service failed: $it" } }
    }

    fun onServiceStarted() {
        serviceRunning = true
    }

    /** @param restart 停下的同时又有新任务时再启动一次；系统限时到了就不要再启动 */
    fun onServiceStopped(restart: Boolean) {
        serviceRunning = false
        if (restart && running.isNotEmpty()) ensureService()
    }

    // ---------- 进度 ----------

    private fun setLive(id: Long, value: OfflineLive) = _live.update { it + (id to value) }

    private fun clearLive(id: Long) = _live.update { it - id }

    private fun clearWaiting(ids: Collection<Long>) = _live.update { current ->
        current.filterNot { (id, value) -> value.phase in WaitPhases && id in ids }
    }

    private inner class Meter(private val id: Long, private val phase: OfflinePhase) {
        @Volatile
        var done = 0L
            private set
        var total = 0L
            private set
        private var speed = 0L
        private var windowStart = 0L
        private var windowBytes = 0L

        fun begin(done: Long, total: Long) {
            this.done = done
            this.total = total
            windowStart = SystemClock.elapsedRealtime()
            publish()
        }

        fun add(count: Int) {
            done += count
            windowBytes += count
            val now = SystemClock.elapsedRealtime()
            val span = now - windowStart
            if (span < 800L) return
            val current = windowBytes * 1000L / span
            speed = if (speed == 0L) current else (speed * 3 + current) / 4
            windowStart = now
            windowBytes = 0L
            publish()
        }

        private fun publish() = setLive(id, OfflineLive(phase, done, total, speed))
    }
}

/** 不能缓存的内容返回原因 */
fun PlayData.unavailableReason(expectedDurationMs: Long): OfflineError? = when {
    needPay -> OfflineError.Preview
    dashVideos.isEmpty() -> OfflineError.Unknown
    // 接口没标试看、但只给了一小段
    durationMs in 1 until expectedDurationMs * 6 / 10 -> OfflineError.Preview
    else -> null
}

/** 取播放地址失败时服务端的文案归类 */
fun offlineErrorOf(message: String): OfflineError = when {
    "地区" in message || "-10403" in message -> OfflineError.Region
    "大会员" in message || "付费" in message || "购买" in message || "充电" in message -> OfflineError.Preview
    else -> OfflineError.Unknown
}
