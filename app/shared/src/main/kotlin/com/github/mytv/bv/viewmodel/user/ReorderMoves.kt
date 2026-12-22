package com.github.mytv.bv.viewmodel.user

/**
 * 从旧顺序变成新顺序要挪哪些条目：每一步是「把谁挪到谁后面」，后者为空表示放到最前。
 * 相对顺序没变的最长一串不动，其余按新顺序依次挪，步数最少。
 */
fun <K : Any> movesBetween(old: List<K>, new: List<K>): List<Pair<K, K?>> {
    val position = old.withIndex().associate { (index, key) -> key to index }
    val order = new.mapNotNull { position[it] }
    if (order.size != old.size || order.size != new.size) return emptyList()
    // 最长递增子序列
    val length = IntArray(order.size) { 1 }
    val previous = IntArray(order.size) { -1 }
    var last = -1
    for (i in order.indices) {
        for (j in 0 until i) {
            if (order[j] < order[i] && length[j] + 1 > length[i]) {
                length[i] = length[j] + 1
                previous[i] = j
            }
        }
        if (last == -1 || length[i] > length[last]) last = i
    }
    val still = HashSet<Int>()
    while (last != -1) {
        still += last
        last = previous[last]
    }
    return new.indices.filter { it !in still }.map { new[it] to new.getOrNull(it - 1) }
}
