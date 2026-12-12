package com.mbox.stream.player

import org.junit.Assert.*
import org.junit.Test

class PlaylistQueueWindowTest {

    private fun calculateWindow(startPosition: Int, totalSize: Int): Pair<Int, Int> {
        val safeStart = startPosition.coerceIn(0, totalSize - 1)
        val startWin = (safeStart - 50).coerceAtLeast(0)
        val endWin = (safeStart + 50).coerceAtMost(totalSize - 1)
        return Pair(startWin, endWin)
    }

    private fun extendWindowNext(currentEnd: Int, totalSize: Int): Pair<Int, Int> {
        val nextStart = currentEnd + 1
        val nextEnd = (currentEnd + 50).coerceAtMost(totalSize - 1)
        return Pair(nextStart, nextEnd)
    }

    @Test
    fun testWindowLogic949Items() {
        val N = 949

        // 1. Start at 0
        val win0 = calculateWindow(0, N)
        assertEquals(0, win0.first)
        assertEquals(50, win0.second)

        // 2. Start at 948 (last item)
        val win948 = calculateWindow(948, N)
        assertEquals(898, win948.first)
        assertEquals(948, win948.second)

        // 3. Jump from 10 to 600
        val win600 = calculateWindow(600, N)
        assertEquals(550, win600.first)
        assertEquals(650, win600.second)

        // 4. Extend at window edge (from 650 -> 651..700)
        val ext650 = extendWindowNext(win600.second, N)
        assertEquals(651, ext650.first)
        assertEquals(700, ext650.second)
    }
}
