package com.mbox.stream.importing

import com.mbox.stream.csv.ImportRow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ImportSessionCleanTest {

    @Test
    fun testNewSessionStartsCleanAndIsolatedFromOldSession() = runBlocking {
        val initialRows = listOf(
            ImportRow(1, "Track 1", listOf("Artist"), "", 200000L, "", "spotify:track:1", "", null, "", true, "", "1"),
            ImportRow(2, "Track 1", listOf("Artist"), "", 200000L, "", "spotify:track:1", "", null, "", true, "", "1"), // DupSpotify
            ImportRow(3, "Track 3", listOf("Artist"), "", 200000L, "", "spotify:track:3", "", null, "", true, "", "3")
        )

        // Session 1
        val session1Id = UUID.randomUUID().toString()
        val dupResult1 = SpotifyDuplicateAnalyzer.analyze(initialRows)
        val deduplicated1 = PlaylistMatcher.deduplicate(dupResult1.deduplicatedRows)

        // Simulate Session 1 run with a miss / notfound
        val session1FinalRows = deduplicated1.map { row ->
            if (row.keep) row.copy(matchStatus = "notfound", matchScore = 0f) else row
        }

        val session1NotFoundCount = session1FinalRows.count { (it.matchStatus == "notfound" || it.videoId.isBlank()) && it.keep }
        assertEquals(2, session1NotFoundCount) // 2 kept rows ended as notfound in session 1

        // Session 2 (New Session for same playlist URL)
        val session2Id = UUID.randomUUID().toString()
        assertNotEquals(session1Id, session2Id)

        // Fresh session starts from raw initial rows (NOT session 1 results)
        val dupResult2 = SpotifyDuplicateAnalyzer.analyze(initialRows)
        val deduplicated2 = PlaylistMatcher.deduplicate(dupResult2.deduplicatedRows)

        val session2FoundBeforeMatching = deduplicated2.count { (it.matchStatus == "source" || it.matchStatus == "auto") && it.keep && it.videoId.isNotBlank() }
        val session2NeedSearch = deduplicated2.count { it.keep && it.videoId.isBlank() && it.matchStatus.isBlank() }
        val dupSpotifyCount = deduplicated2.count { !it.keep }

        assertEquals(0, session2FoundBeforeMatching) // 0 results before matching in new session
        assertEquals(initialRows.size - dupSpotifyCount, session2NeedSearch) // N - dupSpotify
        assertEquals(2, session2NeedSearch)
    }
}
