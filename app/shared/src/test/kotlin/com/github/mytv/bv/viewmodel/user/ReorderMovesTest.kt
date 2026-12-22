package com.github.mytv.bv.viewmodel.user

import kotlin.test.Test
import kotlin.test.assertEquals

class ReorderMovesTest {
    /** 按服务器的规则执行每一步：拿出来，放到指定条目后面 */
    private fun apply(old: List<Int>, moves: List<Pair<Int, Int?>>): List<Int> {
        val list = old.toMutableList()
        moves.forEach { (key, after) ->
            list.remove(key)
            list.add(if (after == null) 0 else list.indexOf(after) + 1, key)
        }
        return list
    }

    @Test
    fun `没有变化就没有步骤`() {
        assertEquals(emptyList<Pair<Int, Int?>>(), movesBetween(listOf(1, 2, 3), listOf(1, 2, 3)))
    }

    @Test
    fun `首尾互挪只要一步`() {
        assertEquals(listOf(1 to 4), movesBetween(listOf(1, 2, 3, 4), listOf(2, 3, 4, 1)))
        assertEquals(listOf(4 to null), movesBetween(listOf(1, 2, 3, 4), listOf(4, 1, 2, 3)))
    }

    @Test
    fun `任意顺序执行后都等于新顺序`() {
        val old = (1..12).toList()
        val random = java.util.Random(7)
        repeat(200) {
            val new = old.shuffled(random)
            assertEquals(new, apply(old, movesBetween(old, new)))
        }
    }

    @Test
    fun `条目对不上时不给步骤`() {
        assertEquals(emptyList<Pair<Int, Int?>>(), movesBetween(listOf(1, 2, 3), listOf(1, 2)))
        assertEquals(emptyList<Pair<Int, Int?>>(), movesBetween(listOf(1, 2, 3), listOf(1, 2, 4)))
    }
}
