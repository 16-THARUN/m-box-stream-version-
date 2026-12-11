package com.mbox.stream.importing

import com.mbox.stream.csv.ImportRow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SpotifyDuplicateAnalyzerTest {

    @Test
    fun testL1SameUriTwice() = runBlocking {
        val rows = listOf(
            ImportRow(1, "Track One", listOf("Artist"), "", 200000L, "", "spotify:track:123", "", null, "", true, ""),
            ImportRow(2, "Track One", listOf("Artist"), "", 200000L, "", "spotify:track:123", "", null, "", true, "")
        )
        val result = SpotifyDuplicateAnalyzer.analyze(rows)
        assertEquals(1, result.groups.size)
        assertEquals("L1", result.groups[0].layer)
        assertEquals(1, result.totalToRemove)
    }

    @Test
    fun testL1SameIsrcDifferentIds() = runBlocking {
        val rows = listOf(
            ImportRow(1, "Song Title", listOf("Artist A"), "", 180000L, "USRC12345678", "spotify:track:aaa", "", null, "", true, ""),
            ImportRow(2, "Song Title Remaster", listOf("Artist A"), "", 180000L, "USRC12345678", "spotify:track:bbb", "", null, "", true, "")
        )
        val result = SpotifyDuplicateAnalyzer.analyze(rows)
        assertEquals(1, result.groups.size)
        assertEquals("L1", result.groups[0].layer)
        assertEquals(1, result.totalToRemove)
    }

    @Test
    fun testL2CleanTitleAndArtistMatch() = runBlocking {
        val rows = listOf(
            ImportRow(1, "Kesariya", listOf("Pritam", "Arijit Singh"), "", 268000L, "", "spotify:track:111", "", null, "", true, ""),
            ImportRow(2, "Kesariya (From \"Brahmastra\")", listOf("Pritam & Arijit Singh"), "", 268000L, "", "spotify:track:222", "", null, "", true, "")
        )
        val result = SpotifyDuplicateAnalyzer.analyze(rows)
        assertEquals(1, result.groups.size)
        assertEquals("L2", result.groups[0].layer)
        assertEquals(1, result.totalToRemove)
    }

    @Test
    fun testVersionDifferenceNotDuplicate() = runBlocking {
        val rows = listOf(
            ImportRow(1, "Song", listOf("Artist"), "", 200000L, "", "spotify:track:111", "", null, "", true, ""),
            ImportRow(2, "Song (Live)", listOf("Artist"), "", 200000L, "", "spotify:track:222", "", null, "", true, "live")
        )
        val result = SpotifyDuplicateAnalyzer.analyze(rows)
        assertEquals(0, result.groups.size)
        assertEquals(0, result.totalToRemove)
    }

    @Test
    fun testTenThousandRowsPerformance() = runBlocking {
        val rows = ArrayList<ImportRow>(10000)
        for (i in 0 until 10000) {
            val isDup = (i % 10 == 1)
            val trackId = if (isDup) "spotify:track:dup_${i - 1}" else "spotify:track:unique_$i"
            val title = if (isDup) "Song ${i - 1}" else "Song $i"
            rows.add(
                ImportRow(
                    position = i + 1,
                    title = title,
                    artists = listOf("Artist ${i % 100}"),
                    album = "Album",
                    durationMs = 200000L + (i % 5) * 1000L,
                    isrc = "",
                    sourceUrl = trackId,
                    videoId = "",
                    matchStatus = "",
                    matchScore = null,
                    keep = true,
                    versionTag = ""
                )
            )
        }

        val result = SpotifyDuplicateAnalyzer.analyze(rows)
        assertTrue("Expected 10,000 rows run in < 2000 ms, got ${result.elapsedMs} ms", result.elapsedMs < 2000L)
    }
}
