package com.mbox.stream.importing

import com.mediaplayer.data.model.SourceTrack
import com.mbox.source.youtube.YouTubeMusicSource
import com.mbox.stream.csv.CsvPlaylistReader
import com.mbox.stream.csv.ImportRow
import com.mbox.stream.csv.TitleNormalizer
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max

object PlaylistMatcher {

    fun levDistance(s1: String, s2: String): Int {
        val m = s1.length
        val n = s2.length
        val dp = Array(m + 1) { IntArray(n + 1) }

        for (i in 0..m) dp[i][0] = i
        for (j in 0..n) dp[0][j] = j

        for (i in 1..m) {
            for (j in 1..n) {
                if (s1[i - 1] == s2[j - 1]) {
                    dp[i][j] = dp[i - 1][j - 1]
                } else {
                    dp[i][j] = 1 + minOf(dp[i - 1][j], dp[i][j - 1], dp[i - 1][j - 1])
                }
            }
        }
        return dp[m][n]
    }

    fun stringRatio(s1: String, s2: String): Float {
        if (s1.isBlank() && s2.isBlank()) return 1.0f
        if (s1.isBlank() || s2.isBlank()) return 0.0f
        val maxLen = max(s1.length, s2.length)
        if (maxLen == 0) return 1.0f
        val dist = levDistance(s1, s2)
        return (1.0f - dist.toFloat() / maxLen).coerceIn(0f, 1f)
    }

    fun tokenSetRatio(s1: String, s2: String): Float {
        val t1 = s1.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()
        val t2 = s2.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()

        if (t1.isEmpty() && t2.isEmpty()) return 1.0f
        if (t1.isEmpty() || t2.isEmpty()) return 0.0f

        val intersection = t1.intersect(t2).sorted().joinToString(" ")
        val sorted1 = t1.sorted().joinToString(" ")
        val sorted2 = t2.sorted().joinToString(" ")

        val r1 = stringRatio(intersection, sorted1)
        val r2 = stringRatio(intersection, sorted2)
        val r3 = stringRatio(sorted1, sorted2)

        return maxOf(r1, r2, r3)
    }

    fun calculateScore(
        trackTitle: String,
        trackArtist: String,
        trackDurationMs: Long?,
        trackVersionTag: String,
        candidateTitle: String,
        candidateArtist: String,
        candidateDurationMs: Long?,
        candidateVersionTag: String,
        isOfficial: Boolean
    ): Float {
        val cTrackTitle = TitleNormalizer.cleanTitle(trackTitle)
        val cCandTitle = TitleNormalizer.cleanTitle(candidateTitle)

        val trackFirstArtist = CsvPlaylistReader.splitArtists(trackArtist).firstOrNull() ?: trackArtist
        val candFirstArtist = CsvPlaylistReader.splitArtists(candidateArtist).firstOrNull() ?: candidateArtist

        val cTrackArtist = TitleNormalizer.cleanArtist(trackFirstArtist)
        val cCandArtist = TitleNormalizer.cleanArtist(candFirstArtist)

        val titleScore = tokenSetRatio(cTrackTitle, cCandTitle)
        val artistScore = tokenSetRatio(cTrackArtist, cCandArtist)

        val lengthScore = if (trackDurationMs == null || trackDurationMs <= 0 || candidateDurationMs == null || candidateDurationMs <= 0) {
            0.5f
        } else {
            val diffSec = abs(trackDurationMs - candidateDurationMs) / 1000L
            when {
                diffSec <= 3 -> 1.0f
                diffSec <= 8 -> 0.6f
                diffSec <= 20 -> 0.2f
                else -> 0.0f
            }
        }

        val officialBonus = if (isOfficial) 0.1f else 0.0f
        val versionPenalty = if (trackVersionTag != candidateVersionTag && (trackVersionTag.isNotBlank() || candidateVersionTag.isNotBlank())) {
            0.25f
        } else {
            0.0f
        }

        val total = (0.4f * titleScore + 0.3f * artistScore + 0.2f * lengthScore + officialBonus - versionPenalty)
        return total.coerceIn(0f, 1f)
    }

    suspend fun matchRow(
        row: ImportRow,
        youtubeMusicSource: YouTubeMusicSource
    ): ImportRow {
        if (row.videoId.isNotBlank()) {
            return row.copy(matchStatus = "source", matchScore = 1.0f)
        }

        val cleanT = TitleNormalizer.cleanTitle(row.title)
        val cleanA = TitleNormalizer.cleanArtist(row.artists.firstOrNull() ?: "")
        val query = "$cleanT $cleanA".trim()

        if (query.isBlank()) {
            return row.copy(matchStatus = "notfound", matchScore = 0f)
        }

        // Rate-limit: 3 searches per second
        delay(330)

        val searchResults: List<SourceTrack> = try {
            youtubeMusicSource.search(query)
        } catch (_: Exception) {
            emptyList()
        }

        if (searchResults.isEmpty()) {
            return row.copy(matchStatus = "notfound", matchScore = 0f)
        }

        var bestCandidate: SourceTrack? = null
        var bestScore = 0f

        val topCandidates = searchResults.take(5)
        for (cand in topCandidates) {
            val candVersionTag = TitleNormalizer.versionTag(cand.title)
            val isOfficial = cand.album?.contains("YouTube", ignoreCase = true) == true ||
                    cand.artist.contains("Topic", ignoreCase = true)

            val score = calculateScore(
                trackTitle = row.title,
                trackArtist = row.artists.firstOrNull() ?: "",
                trackDurationMs = row.durationMs,
                trackVersionTag = row.versionTag,
                candidateTitle = cand.title,
                candidateArtist = cand.artist,
                candidateDurationMs = cand.durationMs,
                candidateVersionTag = candVersionTag,
                isOfficial = isOfficial
            )

            if (score > bestScore) {
                bestScore = score
                bestCandidate = cand
            }
        }

        return if (bestCandidate != null && bestScore >= 0.55f) {
            val status = if (bestScore >= 0.80f) "auto" else "check"
            row.copy(
                videoId = bestCandidate.id,
                title = if (row.title.isBlank()) bestCandidate.title else row.title,
                artists = if (row.artists.isEmpty()) listOf(bestCandidate.artist) else row.artists,
                durationMs = row.durationMs ?: bestCandidate.durationMs,
                matchScore = bestScore,
                matchStatus = status
            )
        } else {
            row.copy(matchStatus = "notfound", matchScore = bestScore)
        }
    }

    fun deduplicate(rows: List<ImportRow>): List<ImportRow> {
        val seenVideoIds = mutableSetOf<String>()
        val seenKeys = mutableSetOf<String>()

        return rows.map { row ->
            var isDup = false

            if (row.videoId.isNotBlank()) {
                if (seenVideoIds.contains(row.videoId)) {
                    isDup = true
                } else {
                    seenVideoIds.add(row.videoId)
                }
            }

            if (!isDup && row.title.isNotBlank()) {
                val cleanT = TitleNormalizer.cleanTitle(row.title)
                val cleanA = TitleNormalizer.cleanArtist(row.artists.firstOrNull() ?: "")
                val durSec = row.durationMs?.let { it / 3000L } ?: 0L
                val key = "$cleanT|$cleanA|$durSec|${row.versionTag}"

                if (seenKeys.contains(key)) {
                    isDup = true
                } else {
                    seenKeys.add(key)
                }
            }

            if (isDup) {
                row.copy(keep = false)
            } else {
                row
            }
        }
    }
}
