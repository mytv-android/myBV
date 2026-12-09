package com.github.mytv.bv.player.impl.exo.prefetch

import java.util.LinkedList

/**
 * 进程内的有界字节区间缓存，只用来存放空降落点附近预取到的那一小段媒体数据。
 *
 * 每个 [SponsorLandingCache] 实例独占一份，天然按「一次媒体源」隔离：换集、换清晰度、
 * 换 CDN 时调用方关闭旧实例、新建实例，旧字节不可能被新流命中。实例内部再按 URL 分键，
 * 视频轨与音频轨互不可见。
 *
 * 容量策略与参考实现一致：全局 16 MiB 上限 + 每个 URL 最多 3 段 + LRU 淘汰。9 秒的
 * 1080p 视频加音频通常在几 MiB，16 MiB 足够覆盖，同时不会给电视 / XR 设备的内存带来压力。
 */
internal class LandingRangeCache(
    private val maxTotalBytes: Int = DEFAULT_MAX_TOTAL_BYTES,
) {

    /** 一段已缓存的连续字节。 */
    class Entry internal constructor(
        val key: String,
        val startByte: Long,
        val data: ByteArray,
        /** 整个媒体资源的总长度，未知时为 [SidxParser.LENGTH_UNSET]。 */
        val totalLength: Long,
    ) {
        val endByteExclusive: Long get() = startByte + data.size

        val length: Int get() = data.size

        override fun toString(): String = "Entry($key@$startByte..${endByteExclusive - 1})"
    }

    private val entries = LinkedList<Entry>()
    private var totalBytes = 0

    init {
        require(maxTotalBytes > 0) { "maxTotalBytes must be > 0" }
    }

    /**
     * 存入一段预取字节，必要时先淘汰。
     *
     * @return 参数非法、单段超过总预算或淘汰后仍放不下时返回 false
     */
    @Synchronized
    fun put(key: String, startByte: Long, data: ByteArray, totalLength: Long): Boolean {
        if (key.isEmpty() || startByte < 0L || data.isEmpty()) return false
        if (data.size > maxTotalBytes) return false

        val newEnd = startByte + data.size
        var sameKeyCount = 0
        val iterator = entries.iterator()
        while (iterator.hasNext()) {
            val existing = iterator.next()
            if (existing.key != key) continue
            val subsumed = existing.startByte >= startByte && existing.endByteExclusive <= newEnd
            if (existing.startByte == startByte || subsumed) {
                totalBytes -= existing.data.size
                iterator.remove()
            } else {
                sameKeyCount++
            }
        }
        while (sameKeyCount >= MAX_ENTRIES_PER_KEY) {
            val victim = entries.firstOrNull { it.key == key } ?: break
            totalBytes -= victim.data.size
            entries.remove(victim)
            sameKeyCount--
        }
        while (totalBytes + data.size > maxTotalBytes && entries.isNotEmpty()) {
            totalBytes -= entries.removeFirst().data.size
        }
        if (totalBytes + data.size > maxTotalBytes) return false

        entries.addLast(Entry(key, startByte, data, normalizeTotalLength(totalLength)))
        totalBytes += data.size
        return true
    }

    /**
     * 查找覆盖 [position] 的缓存段；同一 URL 有多段重叠时取「剩余字节最多」的一段，
     * 并把命中的段移到队尾（LRU）。
     */
    @Synchronized
    fun find(key: String, position: Long): Entry? {
        if (key.isEmpty() || position < 0L || entries.isEmpty()) return null
        var best: Entry? = null
        for (entry in entries) {
            if (entry.key != key) continue
            if (position < entry.startByte || position >= entry.endByteExclusive) continue
            if (best == null || entry.endByteExclusive > best.endByteExclusive) best = entry
        }
        val hit = best ?: return null
        entries.remove(hit)
        entries.addLast(hit)
        return hit
    }

    /** [position] 是否已被缓存覆盖（不改变 LRU 顺序）。 */
    @Synchronized
    fun contains(key: String, position: Long): Boolean {
        if (key.isEmpty() || position < 0L) return false
        return entries.any { it.key == key && position >= it.startByte && position < it.endByteExclusive }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        totalBytes = 0
    }

    @Synchronized
    fun totalBytes(): Int = totalBytes

    @Synchronized
    fun entryCount(): Int = entries.size

    /** 只读快照，供单元测试断言。 */
    @Synchronized
    fun snapshot(): List<Entry> = ArrayList(entries)

    private fun normalizeTotalLength(value: Long): Long =
        if (value > 0L) value else SidxParser.LENGTH_UNSET

    companion object {
        /** 16 MiB：约 9 秒视频 + 音频，不给电视 / XR 设备增加内存压力。 */
        const val DEFAULT_MAX_TOTAL_BYTES = 16 * 1024 * 1024

        /** 同一个 URL 最多保留 3 段，避免反复空降把预算吃光。 */
        const val MAX_ENTRIES_PER_KEY = 3
    }
}
