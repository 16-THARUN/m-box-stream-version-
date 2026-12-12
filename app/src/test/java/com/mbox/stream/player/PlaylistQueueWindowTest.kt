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

    @Test
    fun testQueueSources() {
        fun resolveFrom(playlistId: String?, playlistTracks: List<String>): String {
            val isRoomPlaylist = !playlistId.isNullOrBlank() &&
                    playlistId != "RECENTLY_PLAYED" &&
                    playlistId != "LIKED" &&
                    playlistId != "DOWNLOADS" &&
                    playlistId != "SEARCH"

            return when {
                isRoomPlaylist -> "room"
                playlistTracks.isNotEmpty() -> "virtual"
                else -> "player"
            }
        }

        // 1. Recently Played (5)
        val fromRecent = resolveFrom("RECENTLY_PLAYED", listOf("1", "2", "3", "4", "5"))
        assertEquals("virtual", fromRecent)

        // 2. "T" (947)
        val fromT = resolveFrom("123", List(947) { "track_$it" })
        assertEquals("room", fromT)

        // 3. One song from search
        val fromSearch = resolveFrom(null, listOf("search_1"))
        assertEquals("virtual", fromSearch)
    }
}
