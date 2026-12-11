package com.mbox.stream.importing

import com.mbox.stream.csv.ImportRow
import org.junit.Assert.*
import org.junit.Test

class ImportCountsTest {

    @Test
    fun testTenRowsCountEquation() {
        // 10 rows:
        // 3 found
        // 2 check
        // 1 notfound
        // 1 unavailable
        // 2 dupSpotify
        // 1 dupSameVideo
        val rows = listOf(
            // 3 found
            ImportRow(1, "Song 1", listOf("Artist 1"), "", 200000L, "", "", "v1", 0.95f, "auto", true, ""),
            ImportRow(2, "Song 2", listOf("Artist 2"), "", 200000L, "", "", "v2", 0.90f, "auto", true, ""),
            ImportRow(3, "Song 3", listOf("Artist 3"), "", 200000L, "", "", "v3", 0.85f, "source", true, ""),
            // 2 check
            ImportRow(4, "Song 4", listOf("Artist 4"), "", 200000L, "", "", "v4", 0.65f, "check", true, ""),
            ImportRow(5, "Song 5", listOf("Artist 5"), "", 200000L, "", "", "v5", 0.60f, "check", true, ""),
            // 1 notfound
            ImportRow(6, "Song 6", listOf("Artist 6"), "", 200000L, "", "", "", 0.0f, "notfound", true, ""),
            // 1 unavailable
            ImportRow(7, "Song 7", listOf("Artist 7"), "", 200000L, "", "", "", 0.0f, "unavailable", true, ""),
            // 2 dupSpotify
            ImportRow(8, "Song 8", listOf("Artist 8"), "", 200000L, "", "", "", 0.0f, "dup_spotify", false, ""),
            ImportRow(9, "Song 9", listOf("Artist 9"), "", 200000L, "", "", "", 0.0f, "dup_spotify", false, ""),
            // 1 dupSameVideo
            ImportRow(10, "Song 1", listOf("Artist 1"), "", 200000L, "", "", "v1", 0.95f, "dup_same_video", false, "")
        )

        val found = rows.count { (it.matchStatus == "source" || it.matchStatus == "auto") && it.keep && it.videoId.isNotBlank() }
        val check = rows.count { it.matchStatus == "check" && it.keep && it.videoId.isNotBlank() }
        val notfound = rows.count { (it.matchStatus == "notfound" || (it.videoId.isBlank() && it.matchStatus != "unavailable")) && it.keep }
        val unavailable = rows.count { it.matchStatus == "unavailable" && it.keep }
        val dupSpotify = rows.count { !it.keep && (it.matchStatus == "dup_spotify" || it.matchStatus.isBlank()) }
        val dupSameVideo = rows.count { !it.keep && it.matchStatus == "dup_same_video" }
        val total = rows.size

        assertEquals(3, found)
        assertEquals(2, check)
        assertEquals(1, notfound)
        assertEquals(1, unavailable)
        assertEquals(2, dupSpotify)
        assertEquals(1, dupSameVideo)

        val sum = found + check + notfound + unavailable + dupSpotify + dupSameVideo
        val diff = total - sum
        val isCountsOk = (sum == total)

        assertEquals(10, sum)
        assertEquals(10, total)
        assertEquals(0, diff)
        assertTrue(isCountsOk)
    }
}
