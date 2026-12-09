package com.github.mytv.bv.player.impl.exo.prefetch

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import okhttp3.OkHttpClient
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * 空降（SponsorBlock）落点预取器：把 seek 目的位置附近的媒体字节提前放进内存，
 * 让「跳过推广片段」时的 seek 直接命中本地字节，不再等一次 CDN 往返。
 *
 * 生命周期约定（由播放器调用方保证）：
 * - 每创建一个新的媒体源（换集、换清晰度、换 CDN 候选）就新建一个实例，并在
 *   [wrap] 得到的 `DataSource.Factory` 上构建媒体源；
 * - 播放停止 / 落点作废时调用 [cancelPrefetch]：取消在途请求、清空内存，实例仍可用于
 *   后续 [prefetch]；
 * - 媒体源彻底不用时调用 [close]：取消并关闭后台线程。
 *
 * 预取是纯«尽力而为»：没有 `sidx`、CDN 不支持 Range、网络失败、内存预算不够，任何一种
 * 情况都只是白跑一趟，播放端永远回退到普通网络路径。
 *
 * @param client 项目共享的 OkHttpClient（连接池复用，不额外建 client）
 * @param headers 播放该媒体时携带的请求头（UA / Referer 等），`Range` 与
 *   `Accept-Encoding` 会被忽略，由内部按需覆盖
 */
class SponsorLandingCache internal constructor(
    private val fetcher: RangeFetcher,
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val firstProbeBytes: Int = FIRST_PROBE_BYTES,
    private val maxProbeBytes: Int = MAX_PROBE_BYTES,
) {

    /** 真实网络实现。 */
    constructor(client: OkHttpClient, headers: Map<String, String>) :
        this(OkHttpRangeFetcher(client, headers))

    private val cache = LandingRangeCache()
    private val lock = Any()
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "sponsor-landing-prefetch").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY + 1
        }
    }

    private var generation = 0
    private var closed = false

    /** 同一落点只预取一次；[cancelPrefetch] 后清空，允许重新预取。 */
    private val attempted = HashSet<String>()

    /** URL -> 已解析的 sidx，避免同一媒体反复探测头部。 */
    private val probes = HashMap<String, SidxProbe>()

    private class SidxProbe(val index: SidxParser.SidxIndex, val totalLength: Long)

    /**
     * 包装普通渐进式数据源。命中缓存时从内存出字节，缓存读完自动接回 [upstream]。
     */
    @OptIn(UnstableApi::class)
    fun wrap(upstream: DataSource.Factory): DataSource.Factory =
        SponsorLandingDataSourceFactory(upstream, cache)

    /**
     * 预取 [targetMs] 起的 [DEFAULT_WINDOW_MS] 毫秒字节；[videoUrl] / [audioUrl] 允许为
     * null（只有一路时预取一路）。方法本身立即返回，网络工作在后台上完成。
     */
    fun prefetch(videoUrl: String?, audioUrl: String?, targetMs: Long) {
        if (targetMs < 0L) return
        val video = videoUrl?.trim()?.takeIf { it.isNotEmpty() }
        val audio = audioUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (video == null && audio == null) return

        val requestGeneration = synchronized(lock) {
            if (closed) return
            val dedupeKey = "$generation|$targetMs|${video.orEmpty()}|${audio.orEmpty()}"
            if (!attempted.add(dedupeKey)) return
            generation
        }
        try {
            executor.execute { runPrefetch(requestGeneration, video, audio, targetMs) }
        } catch (ignored: RejectedExecutionException) {
            // 已经 close：什么都不用做。
        }
    }

    /**
     * 取消后台预取并释放已缓存的字节；删掉正在排队的落点，也允许之后重新 [prefetch]
     * 同一个落点。不关闭线程池，实例继续可用。
     */
    fun cancelPrefetch() {
        synchronized(lock) {
            generation++
            attempted.clear()
        }
        fetcher.cancelInFlight()
        cache.clear()
    }

    /** 结束整个实例：取消预取并关闭后台线程。可重复调用。 */
    fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            generation++
            attempted.clear()
            probes.clear()
        }
        fetcher.cancelInFlight()
        cache.clear()
        executor.shutdownNow()
    }

    // region 后台预取

    private fun runPrefetch(
        requestGeneration: Int,
        videoUrl: String?,
        audioUrl: String?,
        targetMs: Long,
    ) {
        // 音频体积小、通常先生效；先跑音频能让落点在较短的提前量内也可用。
        // 两条轨道各自兜底：预取线程上的任何异常都只算「这条轨道没预热成」。
        if (audioUrl != null) {
            safePrefetchTrack(requestGeneration, audioUrl, targetMs, AUDIO_MAX_BYTES)
        }
        if (videoUrl != null) {
            safePrefetchTrack(requestGeneration, videoUrl, targetMs, VIDEO_MAX_BYTES)
        }
    }

    private fun safePrefetchTrack(
        requestGeneration: Int,
        url: String,
        targetMs: Long,
        maxBytes: Int,
    ) {
        try {
            prefetchTrack(requestGeneration, url, targetMs, maxBytes)
        } catch (ignored: RuntimeException) {
            // 静默退回正常播放：怪 URL、怪索引、怪实现都不值得让播放器知道。
        }
    }

    private fun prefetchTrack(
        requestGeneration: Int,
        url: String,
        targetMs: Long,
        maxBytes: Int,
    ) {
        if (!isActive(requestGeneration)) return
        val key = cacheKey(url)
        val probe = resolveSidx(requestGeneration, key, url) ?: return

        val range = probe.index.findPrefetchRange(targetMs, windowMs, maxBytes) ?: return
        if (cache.contains(key, range.startByte)) return
        if (!isActive(requestGeneration)) return

        val fetched = fetcher.fetch(
            url = url,
            startByte = range.startByte,
            endByteInclusive = range.endByteInclusive,
            allowShort = false,
        ) { !isActive(requestGeneration) } ?: return

        if (fetched.startByte != range.startByte || fetched.data.isEmpty()) return
        if (fetched.data.size > range.length) return
        val totalLength = if (fetched.totalLength > 0L) fetched.totalLength else probe.totalLength
        publish(requestGeneration, key, fetched, range.startByte, totalLength)
    }

    /**
     * 在 [lock] 内校验代数并发布字节。
     *
     * 不能先 `isActive()` 再单独 `cache.put()`：`cancelPrefetch()` / [close] 都是「先加锁
     * `generation++`、再 `cache.clear()`」，两次调用之间若被旧请求插进来写入，就会出现
     * 「已经取消、内存里却又有字节」的窗口。这里让校验和写入共用同一把 [lock]，
     * 取消要么先完成（本次写入直接放弃），要么后完成（写入随后被 `clear()` 清掉）。
     *
     * @return 是否真的写入了缓存
     */
    private fun publish(
        requestGeneration: Int,
        key: String,
        fetched: FetchedRange,
        expectedStart: Long,
        totalLength: Long,
    ): Boolean {
        if (fetched.startByte != expectedStart || fetched.data.isEmpty()) return false
        synchronized(lock) {
            if (closed || requestGeneration != generation) return false
            return cache.put(key, fetched.startByte, fetched.data, totalLength)
        }
    }

    /** 探测并从头部扫描 `sidx`，按 64 KiB → 256 KiB → 512 KiB 逐级加长，最多两次放大。 */
    private fun resolveSidx(requestGeneration: Int, key: String, url: String): SidxProbe? {
        synchronized(lock) {
            if (closed || requestGeneration != generation) return null
            probes[key]?.let { return it }
        }
        var probeBytes = firstProbeBytes
        while (true) {
            if (!isActive(requestGeneration)) return null
            val fetched = fetcher.fetch(
                url = url,
                startByte = 0L,
                endByteInclusive = (probeBytes - 1).toLong(),
                allowShort = true,
            ) { !isActive(requestGeneration) } ?: return null
            if (fetched.startByte != 0L || fetched.data.isEmpty()) return null

            when (val scan = Mp4BoxScanner.findSidx(fetched.data)) {
                is Mp4BoxScanner.Result.Found -> {
                    val index = SidxParser.parse(fetched.data, scan.offset, scan.startByte) ?: return null
                    val probe = SidxProbe(index, fetched.totalLength)
                    synchronized(lock) {
                        if (!closed && requestGeneration == generation) probes[key] = probe
                    }
                    return probe
                }
                Mp4BoxScanner.Result.Incomplete -> {
                    // 文件本身比探测窗口还短，或 box 长度异常：不再追加请求。
                    if (fetched.data.size < probeBytes) return null
                    if (probeBytes >= maxProbeBytes) return null
                    probeBytes = minOf(probeBytes * 4, maxProbeBytes)
                }
                Mp4BoxScanner.Result.Absent -> return null
            }
        }
    }

    private fun isActive(requestGeneration: Int): Boolean = synchronized(lock) {
        !closed && requestGeneration == generation
    }

    // endregion

    /** 等待后台预取全部结束；只给单元测试用，超时返回 false。 */
    internal fun awaitIdle(timeoutMs: Long): Boolean {
        val latch = CountDownLatch(1)
        try {
            executor.execute { latch.countDown() }
        } catch (ignored: RejectedExecutionException) {
            return false
        }
        return latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    }

    /** 缓存快照；只给单元测试用。 */
    internal fun cacheSnapshot(): List<LandingRangeCache.Entry> = cache.snapshot()

    internal fun cachedBytes(): Int = cache.totalBytes()

    companion object {
        /** 预取窗口：9 秒足够覆盖一次 seek 后的起播与首屏缓冲。 */
        const val DEFAULT_WINDOW_MS = 9_000L

        /** 视频轨单次预取上限 10 MiB。 */
        const val VIDEO_MAX_BYTES = 10 * 1024 * 1024

        /** 音频轨单次预取上限 2 MiB。 */
        const val AUDIO_MAX_BYTES = 2 * 1024 * 1024

        /** 首次头部探测 64 KiB，正常 `.m4s` 的 `sidx` 都在 2 KiB 以内。 */
        const val FIRST_PROBE_BYTES = 64 * 1024

        /** 头部探测上限，与 [SidxParser.MAX_INDEX_BYTES] 保持一致。 */
        const val MAX_PROBE_BYTES = SidxParser.MAX_INDEX_BYTES

        /**
         * 缓存键：去掉首尾空白与 `#` 片段，其余保持原样。
         *
         * 预取侧与数据源侧都调用这个函数，保证 `DataSpec.uri.toString()` 与调用方传入
         * 的 URL 能对上；对不上最多是缓存 miss，不会读错字节。
         */
        internal fun cacheKey(url: String): String = url.trim().substringBefore('#')
    }
}
