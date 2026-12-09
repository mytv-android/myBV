package com.github.mytv.bv.player.highenergy

import com.github.mytv.bv.network.PbpCurvePayload
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 一次「选集」的标识。
 *
 * 每调用一次 [HighEnergyCurveLoader.start] 都会得到新的 token，即使是同一集
 * （A→B→A 的第三次也是新 token）。后台任务只认自己发起时的 token，
 * 因此晚到的旧结果既不能取消新任务，也不能覆盖新曲线。
 */
data class HighEnergySelection(
    val token: Long,
    val aid: Long,
    val cid: Long,
)

/**
 * 高能进度条的后台加载器：负责「谁拥有这次加载」以及官方数据/弹幕兜底的先后顺序。
 *
 * 约定：
 * - 选集时（[start]）立刻取消上一次加载并发出官方请求，**不等弹幕下载完**；
 * - 官方数据成功就发布，之后不会再被弹幕兜底覆盖；
 * - 官方没有数据时才等已加载的弹幕列表（[provideDanmaku]）做兜底，不额外下载；
 * - 结果只在 token 仍是当前选集时发布，发布统一切到 [mainDispatcher]。
 *
 * 与 Android 无关，可用假数据在 JVM 上回归真实的协调顺序。
 */
class HighEnergyCurveLoader(
    private val scope: CoroutineScope,
    private val fetchOfficial: suspend (aid: Long, cid: Long) -> PbpCurvePayload?,
    private val readDurationMs: suspend (aid: Long, cid: Long) -> Long,
    private val publish: (selection: HighEnergySelection, curve: List<Float>) -> Unit,
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {
    private val logger = KotlinLogging.logger("HighEnergyCurveLoader")
    private val lock = Any()

    private var sequence = 0L
    private var active: HighEnergySelection? = null
    private var job: Job? = null
    private var danmakuSlot: CompletableDeferred<List<Int>?>? = null

    /**
     * 开始一次新的选集：取消上一次加载，并立即在后台请求官方数据。
     *
     * 必须在「选集身份确定」的那一刻调用（设置 currentAid/currentCid 之后），
     * 而不是等弹幕加载完再调用，否则慢弹幕会让旧选集有机会取消新选集。
     */
    fun start(aid: Long, cid: Long): HighEnergySelection {
        val slot = CompletableDeferred<List<Int>?>()
        val (selection, previous) = synchronized(lock) {
            sequence += 1
            val started = HighEnergySelection(sequence, aid, cid)
            active = started
            danmakuSlot = slot
            started to job.also { job = null }
        }
        previous?.cancel()
        val startedJob = scope.launch(workerDispatcher) { load(selection, slot) }
        synchronized(lock) {
            // 极端情况下新选集在 launch 期间又换了一次：这次任务立即作废
            if (active?.token == selection.token) job = startedJob else startedJob.cancel()
        }
        return selection
    }

    /**
     * 把本次选集已经加载好的弹幕时间戳交给加载器（仅官方数据缺失时使用）。
     *
     * 旧选集晚到的弹幕会被直接丢弃：它既不会取消新选集的任务，也不会发布曲线。
     */
    fun provideDanmaku(selection: HighEnergySelection, positionsMs: List<Int>?) {
        val slot = synchronized(lock) {
            if (active?.token != selection.token) {
                logger.info {
                    "Ignore danmaku of stale selection: token=${selection.token} active=${active?.token}"
                }
                return
            }
            danmakuSlot
        }
        slot?.complete(positionsMs)
    }

    /** 停止加载（退出播放页或进入不适用的播放类型）；晚到的结果全部作废。 */
    fun cancel() {
        val previous = synchronized(lock) {
            sequence += 1
            active = null
            danmakuSlot = null
            job.also { job = null }
        }
        previous?.cancel()
    }

    private suspend fun load(
        selection: HighEnergySelection,
        slot: CompletableDeferred<List<Int>?>,
    ) = coroutineScope {
        // 官方请求先发出去，和「等片长」并行；弹幕下载慢不影响官方数据。
        val official = async { fetchOfficial(selection.aid, selection.cid) }
        val durationMs = readDurationMs(selection.aid, selection.cid)
        val officialCurve = official.await()
            ?.let { HighEnergyCurve.fromPbp(it.samples, it.stepSec, durationMs) }
            .orEmpty()
        if (officialCurve.isNotEmpty()) {
            publishIfActive(selection, officialCurve)
            return@coroutineScope
        }
        if (durationMs <= 0L) {
            logger.info {
                "Skip danmaku fallback, unknown duration: av=${selection.aid} cid=${selection.cid}"
            }
            return@coroutineScope
        }
        val positions = slot.await()
        if (positions == null) {
            logger.info {
                "No high energy curve: av=${selection.aid} cid=${selection.cid} (danmaku load failed)"
            }
            return@coroutineScope
        }
        val fallback = HighEnergyCurve.fromDanmaku(positions, durationMs)
        if (fallback.isEmpty()) {
            logger.info {
                "No high energy curve: av=${selection.aid} cid=${selection.cid} duration=$durationMs"
            }
            return@coroutineScope
        }
        publishIfActive(selection, fallback)
    }

    private suspend fun publishIfActive(selection: HighEnergySelection, curve: List<Float>) {
        synchronized(lock) {
            if (active?.token != selection.token) {
                logger.info {
                    "Drop stale high energy curve: token=${selection.token} active=${active?.token}"
                }
                return
            }
        }
        withContext(mainDispatcher) {
            // 切线程期间可能又换了选集，写之前再确认一次。
            synchronized(lock) {
                if (active?.token != selection.token) return@withContext
            }
            publish(selection, curve)
        }
    }
}
