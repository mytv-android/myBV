package com.github.mytv.bv.viewmodel.user

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一页内容，[next] 是下一页从哪里取，为空表示到底了 */
class PagedSlice<T, C>(val items: List<T>, val next: C?)

/**
 * 分页列表：重新加载时丢掉旧请求；一页过滤完一条不剩时自动往后翻，
 * 连续空了 [MAX_EMPTY_PAGES] 页就停下（[stalled]），由用户决定要不要继续找。
 *
 * 删除可以撤销的条目先 [hide]，真删掉后再 [remove]，撤销就 [unhide]，位置不变。
 * 只在主线程调用。
 */
@Stable
class PagedList<T : Any, C : Any>(
    private val scope: CoroutineScope,
    private val keyOf: (T) -> Any,
    private val fetch: suspend (C?) -> PagedSlice<T, C>,
) {
    private companion object {
        const val MAX_EMPTY_PAGES = 5
    }

    private val all = mutableStateListOf<T>()
    private val hidden = mutableStateMapOf<Any, Unit>()

    /** 要显示的条目，不含已经 [hide] 的 */
    val items: List<T> by derivedStateOf {
        if (hidden.isEmpty()) all.toList() else all.filterNot { hidden.containsKey(keyOf(it)) }
    }
    var loading by mutableStateOf(false)
        private set

    /** 至少成功加载过一页 */
    var loaded by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(true)
        private set
    var stalled by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set

    private var cursor: C? = null
    private var job: Job? = null

    /** 从第一页重新加载。[keepItems] 时旧内容留到新的一页回来 */
    fun reload(keepItems: Boolean = false) {
        cursor = null
        hasMore = true
        if (!keepItems) {
            all.clear()
            loaded = false
        }
        load()
    }

    /** 还没加载过才加载 */
    fun ensure() {
        if (!loaded && !loading && error == null) reload()
    }

    /** 快到底部时调用 */
    fun loadMore() {
        if (loaded && !loading && hasMore && !stalled && error == null) load()
    }

    /** 失败后重试，或者停下之后继续往后找 */
    fun resume() {
        if (!loading && hasMore) load()
    }

    fun clear() {
        job?.cancel()
        all.clear()
        hidden.clear()
        cursor = null
        hasMore = true
        loading = false
        loaded = false
        stalled = false
        error = null
    }

    /** 从别的页面回来：重新取第一页，把新的放到最前，后面已经翻出来的不动 */
    fun refreshHead() {
        if (!loaded || loading) return
        scope.launch {
            val slice = try {
                withContext(Dispatchers.IO) { fetch(null) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            if (!loaded || loading) return@launch
            val fresh = slice.items.distinctBy(keyOf)
            val keys = fresh.mapTo(HashSet(), keyOf)
            val merged = fresh + all.filterNot { keyOf(it) in keys }
            if (merged != all.toList()) {
                all.clear()
                all.addAll(merged)
            }
        }
    }

    fun hide(keys: Collection<Any>) = keys.forEach { hidden[it] = Unit }

    fun unhide(keys: Collection<Any>) = keys.forEach { hidden.remove(it) }

    fun remove(keys: Collection<Any>) {
        val gone = keys.toSet()
        all.removeAll { keyOf(it) in gone }
        unhide(gone)
    }

    fun removeIf(predicate: (T) -> Boolean) = remove(all.filter(predicate).map(keyOf))

    /** 把第 [from] 条挪到第 [to] 条，按 [items] 的序号 */
    fun move(from: Int, to: Int) {
        val shown = items
        val item = shown.getOrNull(from) ?: return
        val target = shown.getOrNull(to) ?: return
        val targetIndex = all.indexOf(target)
        all.remove(item)
        all.add(targetIndex.coerceIn(0, all.size), item)
    }

    private fun load() {
        job?.cancel()
        loading = true
        stalled = false
        error = null
        job = scope.launch {
            var emptyPages = 0
            try {
                while (true) {
                    val from = cursor
                    val slice = withContext(Dispatchers.IO) { fetch(from) }
                    if (from == null) all.clear()
                    cursor = slice.next
                    hasMore = slice.next != null
                    val known = all.mapTo(HashSet(), keyOf)
                    val added = slice.items.filter { known.add(keyOf(it)) }
                    all.addAll(added)
                    loaded = true
                    if (added.isNotEmpty() || !hasMore) break
                    if (++emptyPages >= MAX_EMPTY_PAGES) {
                        stalled = true
                        break
                    }
                }
                loading = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
                loading = false
            }
        }
    }
}
