package com.mbox.stream.importing

import android.util.Log
import com.mbox.stream.csv.ImportRow
import com.mbox.stream.csv.TitleNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class DupGroup(
    val groupId: Int,
    val layer: String,
    val reason: String,
    val score: Float,
    val members: List<ImportRow>
)

data class DupAnalysisResult(
    val totalSongs: Int,
    val groups: List<DupGroup>,
    val totalToRemove: Int,
    val elapsedMs: Long,
    val deduplicatedRows: List<ImportRow> = emptyList()
)

object SpotifyDuplicateAnalyzer {

    private const val TAG = "MBoxStream"

    suspend fun analyze(rows: List<ImportRow>): DupAnalysisResult = withContext(Dispatchers.Default) {
        val startMs = System.currentTimeMillis()
        val totalSongs = rows.size
        if (totalSongs == 0) {
            return@withContext DupAnalysisResult(0, emptyList(), 0, 0L, emptyList())
        }

        val visited = BooleanArray(totalSongs)
        val groups = mutableListOf<DupGroup>()
        var groupCounter = 1

        val cleanTitles = Array(totalSongs) { TitleNormalizer.cleanTitle(rows[it].title) }
        val cleanArtists = Array(totalSongs) { rows[it].artists.map { a -> TitleNormalizer.cleanArtist(a) }.filter { a -> a.isNotBlank() } }

        val uriIndex = mutableMapOf<String, MutableList<Int>>()
        val isrcIndex = mutableMapOf<String, MutableList<Int>>()
        val bucketIndex = mutableMapOf<String, MutableList<Int>>()

        for (i in 0 until totalSongs) {
            val row = rows[i]

            val uri = row.sourceUrl.trim().ifBlank { row.videoId }
            if (uri.isNotBlank()) {
                uriIndex.getOrPut(uri) { mutableListOf() }.add(i)
            }

            if (row.isrc.isNotBlank()) {
                isrcIndex.getOrPut(row.isrc.uppercase()) { mutableListOf() }.add(i)
            }

            val titlePrefix = cleanTitles[i].take(8)
            if (titlePrefix.isNotBlank()) {
                bucketIndex.getOrPut(titlePrefix) { mutableListOf() }.add(i)
            }
        }

        // Layer 1 Pass
        for (i in 0 until totalSongs) {
            if (visited[i]) continue
            val row = rows[i]
            val groupMembers = mutableListOf<Int>()

            val uri = row.sourceUrl.trim().ifBlank { row.videoId }
            if (uri.isNotBlank()) {
                uriIndex[uri]?.forEach { idx ->
                    if (!visited[idx]) groupMembers.add(idx)
                }
            }

            if (row.isrc.isNotBlank()) {
                isrcIndex[row.isrc.uppercase()]?.forEach { idx ->
                    if (!visited[idx]) groupMembers.add(idx)
                }
            }

            val distinctMembers = groupMembers.distinct().sorted()
            if (distinctMembers.size > 1) {
                distinctMembers.forEach { visited[it] = true }
                groups.add(
                    DupGroup(
                        groupId = groupCounter++,
                        layer = "L1",
                        reason = "Same song (L1)",
                        score = 1.0f,
                        members = distinctMembers.map { rows[it] }
                    )
                )
            }
        }

        // Layer 2 Pass
        for (i in 0 until totalSongs) {
            if (visited[i]) continue
            val row = rows[i]
            val cleanT1 = cleanTitles[i]
            if (cleanT1.isBlank()) continue

            val titlePrefix = cleanT1.take(8)
            val candidateIndices = bucketIndex[titlePrefix] ?: continue

            val groupMembers = mutableListOf(i)
            val artists1 = cleanArtists[i]

            for (j in candidateIndices) {
                if (i == j || visited[j]) continue
                val candRow = rows[j]

                // Fast length filter FIRST
                if (row.durationMs != null && candRow.durationMs != null) {
                    val diffSec = abs(row.durationMs - candRow.durationMs) / 1000L
                    if (diffSec > 3L) continue
                }

                // Version tag filter
                if (row.versionTag != candRow.versionTag && (row.versionTag.isNotBlank() || candRow.versionTag.isNotBlank())) {
                    continue
                }

                val cleanT2 = cleanTitles[j]

                val isExactTitle = (cleanT1 == cleanT2)
                val tokenSet = if (isExactTitle) 1.0f else PlaylistMatcher.tokenSetRatio(cleanT1, cleanT2)
                if (tokenSet < 0.90f) continue

                val plainRatio = if (isExactTitle) 1.0f else PlaylistMatcher.stringRatio(cleanT1, cleanT2)
                if (plainRatio < 0.60f) continue

                val artists2 = cleanArtists[j]
                val hasCommonArtist = if (artists1.isEmpty() || artists2.isEmpty()) {
                    true
                } else {
                    artists1.any { a1 -> artists2.any { a2 -> a1.contains(a2) || a2.contains(a1) } }
                }

                if (hasCommonArtist) {
                    groupMembers.add(j)
                }
            }

            if (groupMembers.size > 1) {
                groupMembers.forEach { visited[it] = true }
                groups.add(
                    DupGroup(
                        groupId = groupCounter++,
                        layer = "L2",
                        reason = "Same title, artist and length (L2)",
                        score = 0.92f,
                        members = groupMembers.sorted().map { rows[it] }
                    )
                )
            }
        }

        val totalToRemove = groups.sumOf { it.members.size - 1 }
        val elapsedMs = System.currentTimeMillis() - startMs

        val deduplicatedRows = rows.toMutableList()
        for (g in groups) {
            for (mIdx in 1 until g.members.size) {
                val memberRow = g.members[mIdx]
                val origIdx = deduplicatedRows.indexOfFirst { it.position == memberRow.position }
                if (origIdx != -1) {
                    deduplicatedRows[origIdx] = deduplicatedRows[origIdx].copy(keep = false, matchStatus = "dup_spotify")
                }
            }
        }

        val threadName = Thread.currentThread().name
        try {
            Log.i(TAG, "MBoxStream spotify dups thread=$threadName total=$totalSongs groups=${groups.size} remove=$totalToRemove ms=$elapsedMs")
        } catch (_: Throwable) {
            println("[MBoxStream] spotify dups thread=$threadName total=$totalSongs groups=${groups.size} remove=$totalToRemove ms=$elapsedMs")
        }

        return@withContext DupAnalysisResult(
            totalSongs = totalSongs,
            groups = groups,
            totalToRemove = totalToRemove,
            elapsedMs = elapsedMs,
            deduplicatedRows = deduplicatedRows
        )
    }
}
