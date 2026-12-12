package com.mbox.stream.ui.library

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mbox.source.youtube.YouTubeMusicSource
import com.mbox.stream.csv.ImportRow
import com.mbox.stream.importing.ImportSessionData
import com.mbox.stream.importing.ImportSessionStorage
import com.mbox.stream.importing.PlaylistMatcher
import com.mbox.stream.importing.SpotifyPathfinderReader
import com.mbox.stream.importing.SpotifyPlaylistReader
import com.mbox.stream.ui.faceplate.components.ImportSourceBadge
import com.mbox.stream.ui.faceplate.components.UnifiedImportState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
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
    @ApplicationContext private val context: Context,
    private val youtubeMusicSource: YouTubeMusicSource,
    private val repository: com.mbox.stream.db.LibraryRepository
) : ViewModel() {

    companion object {
        private const val TAG = "MBoxStream"
    }

    private val _importUiState = MutableStateFlow<ImportUiState>(ImportUiState.Idle)
    val importUiState: StateFlow<ImportUiState> = _importUiState.asStateFlow()

    private val _pendingImportState = MutableStateFlow<UnifiedImportState?>(null)
    val pendingImportState: StateFlow<UnifiedImportState?> = _pendingImportState.asStateFlow()

    private val _interruptedSession = MutableStateFlow<ImportSessionData?>(null)
    val interruptedSession: StateFlow<ImportSessionData?> = _interruptedSession.asStateFlow()

    private val _activeSessionData = MutableStateFlow<ImportSessionData?>(null)
    val activeSessionData: StateFlow<ImportSessionData?> = _activeSessionData.asStateFlow()

    private var currentSessionId: String? = null
    private var matchingJob: Job? = null

    init {
        val saved = ImportSessionStorage.loadSession(context)
        if (saved != null) {
            _interruptedSession.value = saved
            _activeSessionData.value = saved
            currentSessionId = saved.sessionId

            if (saved.status == "READY") {
                _pendingImportState.value = UnifiedImportState(
                    defaultName = saved.name,
                    sourceBadge = ImportSourceBadge.SPOTIFY,
                    rows = saved.rows,
                    groupsCount = saved.groupsCount
                )
                _importUiState.value = ImportUiState.Ready(
                    rows = saved.rows,
                    found = saved.foundCount,
                    check = saved.checkCount,
                    notFound = saved.notFoundCount,
                    dup = saved.dupCount
                )
            }
        }
    }

    fun setPendingImportState(state: UnifiedImportState?) {
        _pendingImportState.value = state
    }

    fun getActiveSessionForPlaylist(playlistId: String): ImportSessionData? {
        if (playlistId.isBlank()) return null
        val current = _activeSessionData.value
        if (current != null && current.playlistId == playlistId && (current.status == "MATCHING" || current.status == "READY")) {
            return current
        }
        val saved = ImportSessionStorage.loadSession(context)
        if (saved != null && saved.playlistId == playlistId && (saved.status == "MATCHING" || saved.status == "READY")) {
            return saved
        }
        return null
    }

    fun attachToSession(session: ImportSessionData) {
        currentSessionId = session.sessionId
        _activeSessionData.value = session
        val badge = if (session.name.contains("YouTube", ignoreCase = true)) ImportSourceBadge.YOUTUBE else ImportSourceBadge.SPOTIFY

        _pendingImportState.value = UnifiedImportState(
            defaultName = session.name,
            sourceBadge = badge,
            rows = session.rows,
            groupsCount = session.groupsCount
        )

        if (session.status == "READY") {
            _importUiState.value = ImportUiState.Ready(
                rows = session.rows,
                found = session.foundCount,
                check = session.checkCount,
                notFound = session.notFoundCount,
                dup = session.dupCount
            )
        }

        Log.i(TAG, "MBoxStream import session id=${session.sessionId} status=${session.status} attached=true read=false dups=false")
    }

    fun clearInterruptedSession() {
        _interruptedSession.value = null
        _activeSessionData.value = null
        _pendingImportState.value = null
        ImportSessionStorage.clearSession(context)
    }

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
        _activeSessionData.value = null
        _pendingImportState.value = null
        ImportSessionStorage.clearSession(context)
    }

    fun startMatching(source: String, rows: List<ImportRow>, groupsCount: Int = 0) {
        cancelMatching()

        val sessionId = currentSessionId ?: UUID.randomUUID().toString()
        currentSessionId = sessionId

        val playlistId = SpotifyPlaylistReader.extractPlaylistId(rows.firstOrNull()?.sourceUrl ?: "")
        val deduplicated = PlaylistMatcher.deduplicate(rows)
        val needSearchRows = deduplicated.filter { it.keep && it.videoId.isBlank() && it.matchStatus != "unavailable" && it.matchStatus != "notfound" }
        val needSearchCount = needSearchRows.size

        val sessionData = ImportSessionData(
            sessionId = sessionId,
            playlistId = playlistId,
            sourceUrl = rows.firstOrNull()?.sourceUrl ?: "",
            name = source,
            status = "MATCHING",
            rows = deduplicated,
            groupsCount = groupsCount,
            totalCount = rows.size,
            foundCount = 0,
            checkCount = 0,
            notFoundCount = 0,
            dupCount = deduplicated.count { !it.keep }
        )
        _activeSessionData.value = sessionData
        ImportSessionStorage.saveSession(context, sessionData)

        Log.i(TAG, "MBoxStream match start source=$source rows=${rows.size} needSearch=$needSearchCount")

        if (needSearchCount == 0) {
            val foundCount = deduplicated.count { (it.matchStatus == "source" || it.matchStatus == "auto") && it.keep && it.videoId.isNotBlank() }
            val checkCount = deduplicated.count { it.matchStatus == "check" && it.keep && it.videoId.isNotBlank() }
            val notFoundCount = deduplicated.count { (it.matchStatus == "notfound" || it.matchStatus == "unavailable" || it.videoId.isBlank()) && it.keep }
            val dupCount = deduplicated.count { !it.keep }

            val readySession = sessionData.copy(
                status = "READY",
                foundCount = foundCount,
                checkCount = checkCount,
                notFoundCount = notFoundCount,
                dupCount = dupCount
            )
            _activeSessionData.value = readySession
            _importUiState.value = ImportUiState.Ready(
                rows = deduplicated,
                found = foundCount,
                check = checkCount,
                notFound = notFoundCount,
                dup = dupCount
            )
            ImportSessionStorage.saveSession(context, readySession)
            return
        }

        matchingJob = viewModelScope.launch(Dispatchers.IO) {
            val startMs = System.currentTimeMillis()
            val currentRows = deduplicated.toMutableList()
            val queryCache = mutableMapOf<String, ImportRow>()
            var cachedHits = 0

            var done = 0
            var found = currentRows.count { (it.matchStatus == "source" || it.matchStatus == "auto") && it.keep && it.videoId.isNotBlank() }
            var check = currentRows.count { it.matchStatus == "check" && it.keep && it.videoId.isNotBlank() }
            var notFound = currentRows.count { (it.matchStatus == "notfound" || it.matchStatus == "unavailable" || it.videoId.isBlank()) && it.keep }

            _importUiState.value = ImportUiState.Matching(
                done = 0,
                total = needSearchCount,
                found = found,
                check = check,
                notFound = notFound
            )

            // YouTube Music Search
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

                found = currentRows.count { (it.matchStatus == "source" || it.matchStatus == "auto") && it.keep && it.videoId.isNotBlank() }
                check = currentRows.count { it.matchStatus == "check" && it.keep && it.videoId.isNotBlank() }
                notFound = currentRows.count { (it.matchStatus == "notfound" || it.matchStatus == "unavailable" || it.videoId.isBlank()) && it.keep }

                _importUiState.value = ImportUiState.Matching(
                    done = done,
                    total = needSearchCount,
                    found = found,
                    check = check,
                    notFound = notFound
                )

                com.mbox.stream.importing.ImportNotificationManager.notifyProgress(
                    context = context,
                    playlistName = source,
                    stage = "MATCHING",
                    done = done,
                    total = needSearchCount,
                    found = found,
                    check = check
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

            val finalDeduplicated = PlaylistMatcher.deduplicate(currentRows)
            val finalFound = finalDeduplicated.count { (it.matchStatus == "source" || it.matchStatus == "auto") && it.keep && it.videoId.isNotBlank() }
            val finalCheck = finalDeduplicated.count { it.matchStatus == "check" && it.keep && it.videoId.isNotBlank() }
            val finalNotFound = finalDeduplicated.count { (it.matchStatus == "notfound" || (it.videoId.isBlank() && it.matchStatus != "unavailable")) && it.keep }
            val finalUnavailable = finalDeduplicated.count { it.matchStatus == "unavailable" && it.keep }
            val dupSpotify = finalDeduplicated.count { !it.keep && (it.matchStatus == "dup_spotify" || it.matchStatus.isBlank()) }
            val dupSameVideo = finalDeduplicated.count { !it.keep && it.matchStatus == "dup_same_video" }
            val totalRows = finalDeduplicated.size

            val sum = finalFound + finalCheck + finalNotFound + finalUnavailable + dupSpotify + dupSameVideo
            val diff = totalRows - sum
            val isCountsOk = (sum == totalRows)

            val totalMs = System.currentTimeMillis() - startMs

            Log.i(TAG, "MBoxStream match end found=$finalFound check=$finalCheck notfound=$finalNotFound unavailable=$finalUnavailable ms=$totalMs")
            Log.i(TAG, "MBoxStream dups spotify=$dupSpotify sameVideo=$dupSameVideo")
            Log.i(TAG, "MBoxStream counts ok=$isCountsOk sum=$sum total=$totalRows diff=$diff")

            _importUiState.value = ImportUiState.Ready(
                rows = finalDeduplicated,
                found = finalFound,
                check = finalCheck,
                notFound = finalNotFound,
                dup = dupSpotify + dupSameVideo
            )

            val finalSessionData = sessionData.copy(
                status = "READY",
                rows = finalDeduplicated,
                foundCount = finalFound,
                checkCount = finalCheck,
                notFoundCount = finalNotFound,
                dupCount = dupSpotify + dupSameVideo
            )
            _activeSessionData.value = finalSessionData
            ImportSessionStorage.saveSession(context, finalSessionData)

            com.mbox.stream.importing.ImportNotificationManager.notifyProgress(
                context = context,
                playlistName = source,
                stage = "READY",
                done = totalRows,
                total = totalRows,
                found = finalFound,
                check = finalCheck,
                force = true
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
