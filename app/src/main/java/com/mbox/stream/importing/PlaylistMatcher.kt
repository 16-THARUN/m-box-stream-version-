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

    private val VERSION_ONLY_WORDS = setOf(
        "theme", "remix", "version", "bgm", "instrumental",
        "karaoke", "reprise", "intro", "outro"
    )

    fun buildQuery(title: String, artist: String, album: String): String {
        val cleanT = TitleNormalizer.cleanTitle(title)
        val firstArt = CsvPlaylistReader.splitArtists(artist).firstOrNull() ?: artist
        val cleanA = TitleNormalizer.cleanArtist(firstArt)

        val isVersionOnly = VERSION_ONLY_WORDS.contains(cleanT.lowercase())
        val isTooShort = cleanT.length < 3
        val equalsArtist = (cleanT.isNotBlank() && cleanT == cleanA)

        if (cleanT.isBlank() || isVersionOnly || isTooShort || equalsArtist) {
            return "$title $album $firstArt".trim().replace(Regex("\\s+"), " ")
        }

        return "$cleanT $cleanA".trim().replace(Regex("\\s+"), " ")
    }

    suspend fun matchRow(
        row: ImportRow,
        youtubeMusicSource: YouTubeMusicSource
    ): ImportRow {
        if (row.videoId.isNotBlank()) {
            try { android.util.Log.i("MBoxStream", "match skip pos=${row.position} reason=has_videoId/${row.videoId}") } catch (_: Throwable) {}
            return row.copy(matchStatus = "source", matchScore = 1.0f)
        }

        if (row.matchStatus == "notfound" || row.matchStatus == "check" || row.matchStatus == "unavailable") {
            try { android.util.Log.i("MBoxStream", "match skip pos=${row.position} reason=status_${row.matchStatus}") } catch (_: Throwable) {}
            return row
        }

        if (row.title.isBlank() && row.artists.isEmpty()) {
            try { android.util.Log.i("MBoxStream", "match empty pos=${row.position} rawTitle=\"${row.title}\" uri=${row.sourceUrl} type=track") } catch (_: Throwable) {}
            return row.copy(matchStatus = "unavailable", matchScore = 0f)
        }

        val query1 = buildQuery(row.title, row.artists.firstOrNull() ?: "", row.album)
        if (query1.isBlank()) {
            try { android.util.Log.i("MBoxStream", "match empty pos=${row.position} rawTitle=\"${row.title}\" uri=${row.sourceUrl} type=track") } catch (_: Throwable) {}
            return row.copy(matchStatus = "unavailable", matchScore = 0f)
        }

        // Rate limit 3 searches per second
        delay(330)

        val startMs = System.currentTimeMillis()
        var searchResults = emptyList<SourceTrack>()
        var errStr = "none"

        // Search 1: "<cleanTitle> <firstArtist>"
        try {
            searchResults = youtubeMusicSource.search(query1)
        } catch (e: Exception) {
            errStr = "${e.javaClass.simpleName}: ${e.message}"
        }

        val cleanT = TitleNormalizer.cleanTitle(row.title)

        // Search 2: "<cleanTitle> <album>" if search 1 yielded no results
        if (searchResults.isEmpty() && row.album.isNotBlank()) {
            val query2 = "$cleanT ${TitleNormalizer.cleanTitle(row.album)}".trim()
            try {
                searchResults = youtubeMusicSource.search(query2)
            } catch (e: Exception) {
                errStr = "${e.javaClass.simpleName}: ${e.message}"
            }
        }

        // Search 3: "<cleanTitle>" alone if search 2 yielded no results
        if (searchResults.isEmpty()) {
            try {
                searchResults = youtubeMusicSource.search(cleanT)
            } catch (e: Exception) {
                errStr = "${e.javaClass.simpleName}: ${e.message}"
            }
        }

        val elapsedMs = System.currentTimeMillis() - startMs

        if (row.position <= 5) {
            val artStr = row.artists.joinToString(", ")
            try { android.util.Log.i("MBoxStream", "match q=\"$query1\" results=${searchResults.size} ms=$elapsedMs err=$errStr title=\"${row.title}\" artist=\"$artStr\"") } catch (_: Throwable) {}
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
            val candArtUrl = bestCandidate.artworkUrl ?: "https://i.ytimg.com/vi/${bestCandidate.id}/hqdefault.jpg"
            row.copy(
                videoId = bestCandidate.id,
                title = if (row.title.isBlank()) bestCandidate.title else row.title,
                artists = if (row.artists.isEmpty()) listOf(bestCandidate.artist) else row.artists,
                durationMs = row.durationMs ?: bestCandidate.durationMs,
                sourceUrl = if (row.sourceUrl.isBlank()) candArtUrl else row.sourceUrl,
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
            if (!row.keep) {
                if (row.matchStatus.isBlank()) row.copy(matchStatus = "dup_spotify") else row
            } else {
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
                    row.copy(keep = false, matchStatus = "dup_same_video")
                } else {
                    row
                }
            }
        }
    }
}
