package com.github.mytv.bv.viewmodel.offline

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.offline.OfflineExporter
import com.github.mytv.bv.offline.OfflineGroup
import com.github.mytv.bv.offline.OfflineGroupKind
import com.github.mytv.bv.offline.OfflineItem
import com.github.mytv.bv.offline.OfflineLive
import com.github.mytv.bv.offline.OfflineManager
import com.github.mytv.bv.offline.OfflineNetwork
import com.github.mytv.bv.offline.OfflineState
import com.github.mytv.bv.offline.OfflineStorage
import com.github.mytv.bv.offline.OfflineVolume
import com.github.mytv.bv.util.OfflineMeteredPolicy
import com.github.mytv.bv.util.OfflinePrefs
import com.github.mytv.bv.util.OfflineSort
import dev.aaa1115910.biliapi.util.toBv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.android.annotation.KoinViewModel

/** 一个作品和它的全部条目（按作品里的顺序）。 */
@Immutable
data class OfflineWork(val group: OfflineGroup, val items: List<OfflineItem>) {
    val completed: List<OfflineItem> = items.filter { it.completed }
    val pending: List<OfflineItem> = items.filter { !it.completed }
    val bytes: Long = items.sumOf { if (it.completed) it.totalSize else it.doneSize }
    val addedAt: Long = items.maxOfOrNull { it.createdAt } ?: 0L
    val playedAt: Long = items.maxOfOrNull { it.lastPlayAt } ?: 0L

    /** 最近看的那一集 */
    val lastPlayed: OfflineItem? = completed.filter { it.lastPlayAt > 0L }.maxByOrNull { it.lastPlayAt }

    /** 按「播放」时从哪一集开始：没看完的接着看，看完了就下一集，都没看过从头 */
    val resume: OfflineItem?
        get() {
            val last = lastPlayed ?: return completed.firstOrNull()
            if (!last.finished) return last
            return completed.getOrNull(completed.indexOf(last) + 1) ?: last
        }

    /** 只有一条、又不是剧集和合集：列表里直接当成一个视频 */
    val single: OfflineItem?
        get() = items.singleOrNull()?.takeIf { group.kind == OfflineGroupKind.Video }

    internal fun match(query: String): Boolean {
        val words = query.trim().lowercase()
        if (words.isEmpty()) return true
        return words in group.title.lowercase() || words in group.author.lowercase() ||
            items.any { item ->
                words in item.title.lowercase() || words in item.label.lowercase() ||
                    words == "av${item.aid}" || words == item.aid.toString() ||
                    words == item.aid.toBv().lowercase() || words == "ep${item.epid}"
            }
    }
}

@Immutable
data class OfflineLibrary(
    /** 符合搜索词的作品，已排序 */
    val works: List<OfflineWork>,
    /** 符合搜索词的条目里还没下完的：正在下的在前，然后是排队、暂停、失败 */
    val pending: List<OfflineItem>,
    val completedCount: Int,
    val totalCount: Int,
    /** 本应用占用，按存储分开 */
    val bytesByVolume: Map<String, Long>,
) {
    val usedBytes: Long get() = bytesByVolume.values.sum()

    fun work(groupId: String?): OfflineWork? = works.firstOrNull { it.group.id == groupId }
    fun groupOf(item: OfflineItem): OfflineGroup? = work(item.groupId)?.group
}

@KoinViewModel
class OfflineLibraryViewModel(
    val manager: OfflineManager,
    val storage: OfflineStorage,
    val exporter: OfflineExporter,
) : ViewModel() {
    val live: StateFlow<Map<Long, OfflineLive>> = manager.live
    val volumes: StateFlow<List<OfflineVolume>> = storage.volumes
    val network: StateFlow<OfflineNetwork> = manager.network
    val query = MutableStateFlow("")

    val sort: StateFlow<OfflineSort> =
        OfflinePrefs.sort.stateIn(viewModelScope, SharingStarted.Eagerly, OfflineSort.Recent)
    val metered: StateFlow<OfflineMeteredPolicy> =
        OfflinePrefs.metered.stateIn(viewModelScope, SharingStarted.Eagerly, OfflineMeteredPolicy.Ask)
    val parallel: StateFlow<Int> =
        OfflinePrefs.parallel.stateIn(viewModelScope, SharingStarted.Eagerly, OfflinePrefs.MIN_PARALLEL)
    val defaultVolume: StateFlow<String> =
        OfflinePrefs.volume.stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /** null = 还没读出来 */
    val library: StateFlow<OfflineLibrary?> =
        combine(manager.groups, manager.items, OfflinePrefs.sort, query) { groups, items, sort, query ->
            val byGroup = items.groupBy { it.groupId }
            val works = groups.mapNotNull { group -> byGroup[group.id]?.let { OfflineWork(group, it) } }
                .filter { it.match(query) }
            OfflineLibrary(
                works = works.sortedWith(sort.comparator),
                pending = works.flatMap { it.pending }
                    .sortedWith(compareBy<OfflineItem> { it.state.rank }.thenBy { it.createdAt }.thenBy { it.sortIndex }),
                completedCount = items.count { it.completed },
                totalCount = items.size,
                bytesByVolume = items.groupBy { it.volumeId }.mapValues { (_, list) ->
                    list.sumOf { if (it.completed) it.totalSize else it.doneSize }
                },
            )
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        manager.start()
        viewModelScope.launch { storage.refresh() }
    }

    fun setSort(value: OfflineSort) {
        viewModelScope.launch { OfflinePrefs.setSort(value) }
    }

    fun setMetered(value: OfflineMeteredPolicy) {
        viewModelScope.launch { OfflinePrefs.setMetered(value) }
    }

    fun setParallel(value: Int) {
        viewModelScope.launch { OfflinePrefs.setParallel(value) }
    }

    fun setDefaultVolume(id: String) {
        viewModelScope.launch { OfflinePrefs.setVolume(id) }
    }

    fun pause(ids: Collection<Long>) {
        viewModelScope.launch { manager.pause(ids) }
    }

    fun resume(ids: Collection<Long>, allowMetered: Boolean = false) {
        viewModelScope.launch { manager.resume(ids, allowMetered) }
    }

    private val OfflineState.rank: Int
        get() = when (this) {
            OfflineState.Downloading -> 0
            OfflineState.Queued -> 1
            OfflineState.Paused -> 2
            OfflineState.Failed -> 3
            OfflineState.Completed -> 4
        }

    private val OfflineSort.comparator: Comparator<OfflineWork>
        get() = when (this) {
            OfflineSort.Recent -> compareByDescending { it.addedAt }
            OfflineSort.Title -> compareBy { it.group.title }
            OfflineSort.Size -> compareByDescending { it.bytes }
            OfflineSort.Played -> compareByDescending { it.playedAt }
        }
}
