package com.mbox.stream.ui.library

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mbox.source.youtube.YouTubeMusicSource
import com.mbox.stream.csv.ImportRow
import com.mbox.stream.importing.PlaylistMatcher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
        val needSearchRows = deduplicated.filter { it.videoId.isBlank() }
        val needSearchCount = needSearchRows.size

        Log.i(TAG, "MBoxStream match start source=$source rows=${rows.size} needSearch=$needSearchCount")

        if (needSearchCount == 0) {
            val foundCount = deduplicated.count { (it.matchStatus == "source" || it.matchStatus == "auto") && it.keep }
            val checkCount = deduplicated.count { it.matchStatus == "check" && it.keep }
            val notFoundCount = deduplicated.count { (it.matchStatus == "notfound" || it.videoId.isBlank()) && it.keep }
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

            var done = 0
            var found = currentRows.count { (it.matchStatus == "source" || it.matchStatus == "auto") && it.keep }
            var check = currentRows.count { it.matchStatus == "check" && it.keep }
            var notFound = currentRows.count { (it.matchStatus == "notfound" || it.videoId.isBlank()) && it.keep }

            _importUiState.value = ImportUiState.Matching(
                done = 0,
                total = needSearchCount,
                found = found,
                check = check,
                notFound = notFound
            )

            for ((idx, row) in currentRows.withIndex()) {
                if (row.videoId.isNotBlank()) continue

                val matchedRow = try {
                    PlaylistMatcher.matchRow(row, youtubeMusicSource)
                } catch (e: Exception) {
                    Log.w(TAG, "MBoxStream match row error pos=${row.position}: ${e.message}")
                    row.copy(matchStatus = "notfound", matchScore = 0f)
                }

                currentRows[idx] = matchedRow
                done++

                found = currentRows.count { (it.matchStatus == "source" || it.matchStatus == "auto") && it.keep }
                check = currentRows.count { it.matchStatus == "check" && it.keep }
                notFound = currentRows.count { (it.matchStatus == "notfound" || it.videoId.isBlank()) && it.keep }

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

            val finalDeduplicated = PlaylistMatcher.deduplicate(currentRows)
            val finalFound = finalDeduplicated.count { (it.matchStatus == "source" || it.matchStatus == "auto") && it.keep }
            val finalCheck = finalDeduplicated.count { it.matchStatus == "check" && it.keep }
            val finalNotFound = finalDeduplicated.count { (it.matchStatus == "notfound" || it.videoId.isBlank()) && it.keep }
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
            Log.i(TAG, "MBoxStream match retry")
            val resetRows = currentState.rows.map {
                if (it.videoId.isBlank()) it.copy(matchStatus = "") else it
            }
            startMatching(source, resetRows)
        }
    }

    fun stopMatching(source: String) {
        cancelMatching()
        val currentState = _importUiState.value
        if (currentState is ImportUiState.Matching) {
            // Keep current matching progress and go to Ready
        }
    }
}
