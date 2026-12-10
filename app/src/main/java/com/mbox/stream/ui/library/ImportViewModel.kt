package com.mbox.stream.ui.library

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mbox.source.youtube.YouTubeMusicSource
import com.mbox.stream.csv.ImportRow
import com.mbox.stream.importing.PlaylistMatcher
import com.mbox.stream.importing.SongLinkFetcher
import com.mbox.stream.importing.SpotifyPathfinderReader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ImportUiState {
    object Idle : ImportUiState
    object Reading : ImportUiState
    data class Matching(
        val done: Int,
        val total: Int,
        val found: Int,
        val check: Int,
        val notFound: Int
    ) : ImportUiState
    data class Ready(
        val rows: List<ImportRow>,
        val found: Int,
        val check: Int,
        val notFound: Int,
        val dup: Int
    ) : ImportUiState
    data class Failed(val message: String) : ImportUiState
}

@HiltViewModel
class ImportViewModel @Inject constructor(
    private val youtubeMusicSource: YouTubeMusicSource,
    private val repository: com.mbox.stream.db.LibraryRepository
) : ViewModel() {

    companion object {
        private const val TAG = "MBoxStream"
    }

    private val _importUiState = MutableStateFlow<ImportUiState>(ImportUiState.Idle)
    val importUiState: StateFlow<ImportUiState> = _importUiState.asStateFlow()

    private var matchingJob: Job? = null

    fun setReading() {
        _importUiState.value = ImportUiState.Reading
    }

    fun setFailed(message: String) {
        _importUiState.value = ImportUiState.Failed(message)
    }

    fun cancelMatching() {
        matchingJob?.cancel()
        matchingJob = null
    }

    fun reset() {
        cancelMatching()
        _importUiState.value = ImportUiState.Idle
    }

    fun startMatching(source: String, rows: List<ImportRow>) {
        cancelMatching()

        val deduplicated = PlaylistMatcher.deduplicate(rows)
        val needSearchRows = deduplicated.filter { it.keep && it.videoId.isBlank() && it.matchStatus != "unavailable" && it.matchStatus != "notfound" }
        val needSearchCount = needSearchRows.size

        Log.i(TAG, "MBoxStream match start source=$source rows=${rows.size} needSearch=$needSearchCount")

        if (needSearchCount == 0) {
            val foundCount = deduplicated.count { (it.matchStatus == "source" || it.matchStatus == "auto" || it.matchStatus == "songlink") && it.keep }
            val checkCount = deduplicated.count { it.matchStatus == "check" && it.keep }
            val notFoundCount = deduplicated.count { (it.matchStatus == "notfound" || it.matchStatus == "unavailable" || it.videoId.isBlank()) && it.keep }
            val dupCount = deduplicated.count { !it.keep }

            _importUiState.value = ImportUiState.Ready(
                rows = deduplicated,
                found = foundCount,
                check = checkCount,
                notFound = notFoundCount,
                dup = dupCount
            )
            return
        }

        matchingJob = viewModelScope.launch(Dispatchers.IO) {
            val startMs = System.currentTimeMillis()
            val currentRows = deduplicated.toMutableList()
            val queryCache = mutableMapOf<String, ImportRow>()
            var cachedHits = 0

            var done = 0
            var found = currentRows.count { (it.matchStatus == "source" || it.matchStatus == "auto" || it.matchStatus == "songlink") && it.keep }
            var check = currentRows.count { it.matchStatus == "check" && it.keep }
            var notFound = currentRows.count { (it.matchStatus == "notfound" || it.matchStatus == "unavailable" || it.videoId.isBlank()) && it.keep }

            _importUiState.value = ImportUiState.Matching(
                done = 0,
                total = needSearchCount,
                found = found,
                check = check,
                notFound = notFound
            )

            // Phase 1: YouTube Search
            for ((idx, row) in currentRows.withIndex()) {
                if (!row.keep || row.videoId.isNotBlank() || row.matchStatus == "unavailable" || row.matchStatus == "notfound") continue

                var workingRow = row
                if (workingRow.title.isBlank()) {
                    if (workingRow.spotifyTrackId.isNotBlank()) {
                        val lookedUp = SpotifyPathfinderReader.getTrack(workingRow.spotifyTrackId)
                        if (lookedUp != null && lookedUp.title.isNotBlank()) {
                            workingRow = workingRow.copy(
                                title = lookedUp.title,
                                artists = lookedUp.artists,
                                album = lookedUp.album,
                                durationMs = lookedUp.durationMs,
                                versionTag = lookedUp.versionTag
                            )
                        }
                    }
                }

                val matchedRow = if (workingRow.title.isBlank()) {
                    Log.i(TAG, "MBoxStream match unavailable pos=${workingRow.position} id=${workingRow.spotifyTrackId}")
                    workingRow.copy(matchStatus = "unavailable", matchScore = 0f)
                } else {
                    val queryKey = PlaylistMatcher.buildQuery(workingRow.title, workingRow.artists.firstOrNull() ?: "", workingRow.album)
                    val cached = queryCache[queryKey]

                    if (cached != null) {
                        cachedHits++
                        workingRow.copy(
                            videoId = cached.videoId,
                            title = if (workingRow.title.isBlank()) cached.title else workingRow.title,
                            artists = if (workingRow.artists.isEmpty()) cached.artists else workingRow.artists,
                            durationMs = workingRow.durationMs ?: cached.durationMs,
                            sourceUrl = if (workingRow.sourceUrl.isBlank()) cached.sourceUrl else workingRow.sourceUrl,
                            matchScore = cached.matchScore,
                            matchStatus = cached.matchStatus
                        )
                    } else {
                        try {
                            val res = PlaylistMatcher.matchRow(workingRow, youtubeMusicSource)
                            if (res.videoId.isNotBlank()) queryCache[queryKey] = res
                            res
                        } catch (e: Exception) {
                            Log.w(TAG, "MBoxStream match row error pos=${workingRow.position}: ${e.message}")
                            workingRow.copy(matchStatus = "notfound", matchScore = 0f)
                        }
                    }
                }

                currentRows[idx] = matchedRow
                done++

                found = currentRows.count { (it.matchStatus == "source" || it.matchStatus == "auto" || it.matchStatus == "songlink") && it.keep }
                check = currentRows.count { it.matchStatus == "check" && it.keep }
                notFound = currentRows.count { (it.matchStatus == "notfound" || it.matchStatus == "unavailable" || it.videoId.isBlank()) && it.keep }

                _importUiState.value = ImportUiState.Matching(
                    done = done,
                    total = needSearchCount,
                    found = found,
                    check = check,
                    notFound = notFound
                )

                if (needSearchCount > 200 && (done % 50 == 0 || done == needSearchCount)) {
                    Log.i(TAG, "MBoxStream match big total=$needSearchCount phase=search done=$done found=$found")
                } else if (done % 10 == 0 || done == needSearchCount) {
                    Log.i(TAG, "MBoxStream match progress $done/$needSearchCount found=$found")
                }
            }

            if (cachedHits > 0) {
                Log.i(TAG, "MBoxStream match cached=$cachedHits")
            }

            // Phase 2: song.link pass for "check" or "notfound" rows
            val needSongLinkIndices = currentRows.indices.filter { idx ->
                val r = currentRows[idx]
                r.keep && (r.matchStatus == "check" || r.matchStatus == "notfound" || r.videoId.isBlank()) && r.matchStatus != "unavailable" && r.spotifyTrackId.isNotBlank()
            }

            if (needSongLinkIndices.isNotEmpty()) {
                val sampleRows = currentRows.filter { it.keep && it.videoId.isNotBlank() && it.spotifyTrackId.isNotBlank() }.take(3)
                var selfCheckPassed = false

                if (sampleRows.isNotEmpty()) {
                    var okCount = 0
                    for (sample in sampleRows) {
                        val (checkVid, _) = SongLinkFetcher.resolveVideoId(sample.spotifyTrackId, logFirst5 = true)
                        if (!checkVid.isNullOrBlank()) {
                            okCount++
                        }
                    }
                    Log.i(TAG, "MBoxStream songlink selfcheck ok=$okCount/${sampleRows.size}")
                    if (okCount > 0) {
                        selfCheckPassed = true
                    } else {
                        Log.w(TAG, "MBoxStream songlink selfcheck failed")
                    }
                } else {
                    selfCheckPassed = true
                }

                if (selfCheckPassed) {
                    val totalSongLink = needSongLinkIndices.size
                    var fixedCount = 0

                    for ((linkIdx, rowIdx) in needSongLinkIndices.withIndex()) {
                        val row = currentRows[rowIdx]
                        delay(1200)

                        val logThisRow = (linkIdx < 5)
                        val (songLinkVid, _) = SongLinkFetcher.resolveVideoId(row.spotifyTrackId, logFirst5 = logThisRow)

                        if (!songLinkVid.isNullOrBlank()) {
                            fixedCount++
                            currentRows[rowIdx] = row.copy(
                                videoId = songLinkVid,
                                matchStatus = "songlink",
                                matchScore = 1.0f
                            )
                        }

                        if (totalSongLink > 50 && ((linkIdx + 1) % 50 == 0 || (linkIdx + 1) == totalSongLink)) {
                            Log.i(TAG, "MBoxStream match big total=${currentRows.size} phase=songlink done=${linkIdx + 1} of=$totalSongLink fixed=$fixedCount")
                        }
                    }
                }
            }

            val finalDeduplicated = PlaylistMatcher.deduplicate(currentRows)
            val finalFound = finalDeduplicated.count { (it.matchStatus == "source" || it.matchStatus == "auto" || it.matchStatus == "songlink") && it.keep }
            val finalCheck = finalDeduplicated.count { it.matchStatus == "check" && it.keep }
            val finalNotFound = finalDeduplicated.count { (it.matchStatus == "notfound" || it.matchStatus == "unavailable" || it.videoId.isBlank()) && it.keep }
            val finalDup = finalDeduplicated.count { !it.keep }
            val totalMs = System.currentTimeMillis() - startMs

            Log.i(TAG, "MBoxStream match end found=$finalFound check=$finalCheck notfound=$finalNotFound ms=$totalMs")

            _importUiState.value = ImportUiState.Ready(
                rows = finalDeduplicated,
                found = finalFound,
                check = finalCheck,
                notFound = finalNotFound,
                dup = finalDup
            )
        }
    }

    fun retryMatching(source: String) {
        val currentState = _importUiState.value
        if (currentState is ImportUiState.Ready) {
            val retryable = currentState.rows.filter { it.keep && it.videoId.isBlank() && it.matchStatus != "notfound" && it.matchStatus != "unavailable" }
            if (retryable.isEmpty()) {
                Log.i(TAG, "MBoxStream match retry: Nothing left to retry")
                return
            }
            Log.i(TAG, "MBoxStream match retry")
            val resetRows = currentState.rows.map {
                if (it.videoId.isBlank() && it.matchStatus != "unavailable" && it.matchStatus != "notfound") it.copy(matchStatus = "") else it
            }
            startMatching(source, resetRows)
        }
    }

    fun stopMatching(source: String) {
        cancelMatching()
        val currentState = _importUiState.value
        if (currentState is ImportUiState.Matching) {
            // Keep current progress
        }
    }
}
