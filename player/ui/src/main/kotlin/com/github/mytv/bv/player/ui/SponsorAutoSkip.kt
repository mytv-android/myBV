package com.github.mytv.bv.player.ui

import com.github.mytv.bv.player.entity.SponsorSegment

/** 播放内核为「无感知直跳」提供的能力；由播放器适配实现（见 BvPlayerScreen）。 */
internal interface SponsorSkipHost {
    /** 每次替换媒体源（换清晰度/编码/CDN/重载/释放）都递增，用于作废旧时间轴上的排队消息。 */
    val sourceGeneration: Long

    /** 在未来 [positionMs] 精准回调一次；源未就绪或内核不支持时返回 null（交给轮询兜底）。 */
    fun scheduleSponsorMessage(positionMs: Long, onReached: () -> Unit): (() -> Unit)?

    /** 在后台预热落点 [targetMs]，不阻塞、不改播放位置。 */
    fun prefetchSponsorLanding(targetMs: Long)

    fun cancelSponsorPrefetch()
}

/** 区间身份：去重不看下标，只看时间轴上的起止位置，列表刷新后仍然稳定。 */
internal data class SponsorSegmentKey(
    val startMs: Long,
    val endMs: Long,
)

internal fun SponsorSegment.validKey(): SponsorSegmentKey? {
    val startMs = (start * 1000).toLong()
    val endMs = (end * 1000).toLong()
    return if (endMs > startMs) SponsorSegmentKey(startMs, endMs) else null
}

/**
 * 空降助手推广片段的「无感知直跳」策略。
 *
 * 三条路径配合：
 * 1. 精准调度：把区间起点按媒体时间交给播放内核，到达时立刻跳到区间末尾；
 * 2. 提前预取：距起点只剩约 15 秒（按当前倍速折算成媒体时间）时预热落点，避免跳完停在缓冲上；
 * 3. 轮询兜底：服务迟到、片段就在开头、内核不支持精确调度（schedule 返回 null）时，
 *    仍由进度轮询发现「已经在区间内」再跳。
 *
 * 预取只在关闭设置、离开播放器、用户手动 seek 或区间失效时取消；真正执行跳转和跳转
 * 刚发生时播放器正要用这份落点，不能取消，否则排好的缓冲会白丢。
 *
 * 同一区间只处理一次：去重键是区间自身（起止毫秒数）而不是下标，同 CID 刷新片段列表
 * 不会让已跳过的段重跳；换清晰度/CDN 造成换源时，旧时间轴上的排队消息和预取标记作废
 * （[SponsorSkipHost.sourceGeneration]），已处理标记保留，只重排还没跳过的段。
 *
 * 不会误跳：旧源迟到的消息、被取消/被替换排程的迟到回调、重复回调、暂停、关闭设置、
 * 用户手动拖进区间或回看到起点之前、源刚替换还不知道进度（时长 <= 0）。消息早于区间
 * 起点时只交给轮询在真正进入区间后兜底，绝不提前剪正片。
 */
internal class SponsorAutoSkip(
    private val host: SponsorSkipHost,
    private val onSkip: (targetMs: Long) -> Unit,
    private val canSkipNow: () -> Boolean,
    private val isEnabledNow: () -> Boolean,
    private val currentPositionMs: () -> Long,
    private val nowMs: () -> Long,
) {
    private var cid: Long = 0L
    private var segments: List<SponsorSegment> = emptyList()

    /** 已经处理（自动跳过 / 用户手动拖进）的区间 */
    private val processed = mutableSetOf<SponsorSegmentKey>()

    /** 已交给播放内核、还没触发的一次性消息 */
    private var pending: PendingMessage? = null

    /** 排程令牌：取消或同区间重新排队都会换新令牌，迟到的旧回调因此无法冒用当前排程 */
    private var messageToken = 0L

    /** 已预取落点的区间，以及它所属的媒体源 */
    private var prefetchedKey: SponsorSegmentKey? = null
    private var prefetchedGeneration = NO_GENERATION

    /** 播放器里可能还有一次落点读取没结束；只有关闭/离开/手动 seek 才值得取消 */
    private var prefetchMayBeLive = false

    /** 上一次看到的媒体源版本；变化即表示换了源，旧时间轴上的排队全部作废 */
    private var lastGeneration = NO_GENERATION

    /** 换集：区间身份和排队状态都换一套，上一集的已处理标记直接丢 */
    fun onCidChange(cid: Long) {
        if (cid == this.cid) return
        this.cid = cid
        processed.clear()
        dismissPending()
        // 换集属于离开当前播放源，落点读取没有存在意义
        cancelPrefetch()
    }

    /** 片段列表刷新：取消失效段落的排队消息；已处理标记不因刷新而清空 */
    fun onSegments(segments: List<SponsorSegment>) {
        if (segments === this.segments) return
        this.segments = segments
        val pendingKey = pending?.key
        if (pendingKey != null && segments.none { it.validKey() == pendingKey }) {
            dismissPending()
        }
        if (prefetchedKey != null && segments.none { it.validKey() == prefetchedKey }) {
            // 该段已从列表里消失，预取的数据不会再用到
            cancelPrefetch()
        }
    }

    /** 用户手动 seek（进度条/快进/回看）：落在区间内就认作已经看过，不再自动跳走 */
    fun onManualSeek(positionMs: Long) {
        segments.forEach { segment ->
            val key = segment.validKey() ?: return@forEach
            if (positionMs >= key.startMs && positionMs < key.endMs) processed += key
        }
        dismissPending()
        // 用户手动 seek 会改变落点，预取作废
        cancelPrefetch()
    }

    /** 离开播放器 / 关闭设置：不给播放器留后台预取 */
    fun dispose() {
        dismissPending()
        cancelPrefetch()
    }

    /**
     * 进度轮询（100ms）驱动一次判定。
     *
     * [durationMs] <= 0 表示当前源进度还不可信（刚 setCandidates / 尚未 ready），
     * 此时只清理旧排队，不按任何旧标记触发，避免在新源上提前跳。
     */
    fun onProgressTick(
        enabled: Boolean,
        playing: Boolean,
        buffering: Boolean,
        speed: Float,
        durationMs: Long,
    ) {
        // 换源（清晰度/编码/CDN/重载）：旧时间轴上的排队消息与预取都作废，已处理标记保留
        val generation = host.sourceGeneration
        if (generation != lastGeneration) {
            if (lastGeneration != NO_GENERATION) {
                dismissPending()
                // 播放器自己换了源，旧缓存已由它丢弃；这里不要误取消新源的读取
                discardPrefetchForNewSource()
            }
            lastGeneration = generation
        }

        if (!enabled) {
            dismissPending()
            cancelPrefetch()
            return
        }
        if (segments.isEmpty()) {
            dismissPending()
            forgetPrefetch()
            return
        }

        // 源刚替换、进度还不可信：等真实时长出来再说
        if (durationMs <= 0L) {
            dismissPending()
            discardPrefetchForNewSource()
            return
        }

        val position = currentPositionMs().coerceAtLeast(0L)
        val canSkip = playing || buffering

        // 已经在未处理区间内：轮询兜底（服务迟到 / 片段就在开头 / 内核不支持精准调度）
        val inside = segments.firstNotNullOfOrNull { segment ->
            segment.validKey()?.takeIf {
                it !in processed && position >= it.startMs && position < it.endMs
            }
        }
        if (inside != null) {
            if (!canSkip) return
            processed += inside
            dismissPending()
            // 落点缓存正被这次 seek 消费，不能取消，只清掉本地追踪
            forgetPrefetch()
            onSkip(inside.endMs)
            return
        }

        // 下一个还没处理的、起点在未来的区间
        val next = segments.asSequence()
            .mapNotNull { segment -> segment.validKey()?.let { it to segment } }
            .filter { (key, _) -> key !in processed && key.startMs > position }
            .minByOrNull { (key, _) -> key.startMs }
            ?.first
        if (next == null) {
            dismissPending()
            // 没有未处理的未来区间：可能刚跳过最后一段，落点读取要留给播放器用
            forgetPrefetch()
            return
        }

        prefetchBeforeStart(next, position, speed, generation)
        scheduleAt(next, generation)
    }

    /** [PREFETCH_WALL_WINDOW_MS] 按实际倍速折算成媒体时间：2× 时提前 30 秒预热 */
    private fun prefetchBeforeStart(
        key: SponsorSegmentKey,
        positionMs: Long,
        speed: Float,
        generation: Long,
    ) {
        val leadMs = (PREFETCH_WALL_WINDOW_MS * speed.coerceIn(MIN_SPEED, MAX_SPEED)).toLong()
            .coerceIn(PREFETCH_LEAD_MIN_MS, PREFETCH_LEAD_MAX_MS)
        if (key.startMs - positionMs > leadMs) return
        if (prefetchedKey == key && prefetchedGeneration == generation) return
        prefetchedKey = key
        prefetchedGeneration = generation
        prefetchMayBeLive = true
        runCatching { host.prefetchSponsorLanding(key.endMs) }
    }

    /** 把区间起点交给播放内核；同一段同一代源只排队一次，不支持时按间隔重试并靠轮询兜底 */
    private fun scheduleAt(key: SponsorSegmentKey, generation: Long) {
        val now = nowMs()
        pending?.let { current ->
            if (current.key == key && current.generation == generation) {
                if (current.scheduled || now - current.attemptedAtMs < SCHEDULE_RETRY_MS) return
            }
            dismissPending()
        }
        val token = ++messageToken
        val cancel = runCatching {
            host.scheduleSponsorMessage(key.startMs) { onMessageReached(token, key, generation) }
        }.getOrNull()
        pending = PendingMessage(
            token = token,
            key = key,
            generation = generation,
            attemptedAtMs = now,
            cancel = cancel,
        )
    }

    /** 内核在媒体时间到达区间起点时回调（主线程、一次性） */
    private fun onMessageReached(token: Long, key: SponsorSegmentKey, generation: Long) {
        val current = pending
        // 排程已被取消、替换，或同一区间重新排过队：这次回调是迟到的，不能当现行指令执行
        if (current == null || current.token != token) return
        // 一次性消息已经消费，不要再当成待取消的消息
        pending = null
        // 设置以最新配置为准，不依赖上一次轮询读到的值
        if (!isEnabledNow()) return
        // 旧源迟到的消息：换源后时间轴已经变了，不能按旧标记跳
        if (generation != host.sourceGeneration || generation != lastGeneration) return
        if (key in processed) return
        if (segments.none { it.validKey() == key }) return
        // 暂停 / 卡在别处时不动播放位置，恢复播放后交给轮询兜底
        if (!canSkipNow()) return
        val position = currentPositionMs().coerceAtLeast(0L)
        if (position >= key.endMs) {
            // 这一段其实已经播过去了（消息来晚了），记一下不再重复
            processed += key
            return
        }
        // 消息早于区间起点（用户回看或内核提前回调）：不剪正片，留给轮询在真正进入区间时兜底
        if (position < key.startMs) return
        processed += key
        // 跳转会用刚预取的落点，缓存和仍在进行的读取都要留住
        forgetPrefetch()
        onSkip(key.endMs)
    }

    private fun dismissPending() {
        val current = pending ?: return
        pending = null
        current.cancel?.let { cancel -> runCatching { cancel() } }
    }

    /** 跳转已消费（或即将消费）落点：只清本地标记，绝不取消播放器里的读取 */
    private fun forgetPrefetch() {
        prefetchedKey = null
        prefetchedGeneration = NO_GENERATION
    }

    /** 关闭设置 / 离开 / 手动 seek / 区间失效：确实要放弃落点读取时才通知播放器取消 */
    private fun cancelPrefetch() {
        forgetPrefetch()
        if (!prefetchMayBeLive) return
        prefetchMayBeLive = false
        runCatching { host.cancelSponsorPrefetch() }
    }

    /** 播放器自己换了源：旧缓存由播放器丢弃，这里不要误取消新源的读取 */
    private fun discardPrefetchForNewSource() {
        forgetPrefetch()
        prefetchMayBeLive = false
    }

    private class PendingMessage(
        val token: Long,
        val key: SponsorSegmentKey,
        val generation: Long,
        val attemptedAtMs: Long,
        val cancel: (() -> Unit)?,
    ) {
        val scheduled: Boolean get() = cancel != null
    }
}

private const val NO_GENERATION = -1L

/** 内核不支持精准调度（返回 null，例如源还没 ready）时的重排间隔；期间轮询兜底照常工作 */
private const val SCHEDULE_RETRY_MS = 1_000L

/** 预留的预取提前量（按 1× 的墙钟秒数），实际媒体时间还要乘倍速 */
private const val PREFETCH_WALL_WINDOW_MS = 15_000L
private const val PREFETCH_LEAD_MIN_MS = 8_000L
private const val PREFETCH_LEAD_MAX_MS = 45_000L
private const val MIN_SPEED = 0.25f
private const val MAX_SPEED = 4f
