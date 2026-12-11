package com.mbox.stream.ui.library

import androidx.lifecycle.ViewModel
import com.mbox.stream.csv.ImportRow
import com.mbox.stream.importing.DupGroup
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

data class DuplicatesReviewState(
    val playlistName: String = "Spotify Playlist",
    val playlistId: String = "",
    val totalSongs: Int = 0,
    val groups: List<DupGroup> = emptyList(),
    val rows: List<ImportRow> = emptyList()
) {
    val totalToRemove: Int
        get() = groups.sumOf { g -> g.members.count { !it.keep } }
}

@HiltViewModel
class SpotifyDuplicatesViewModel @Inject constructor() : ViewModel() {

    private val _state = MutableStateFlow(DuplicatesReviewState())
    val state: StateFlow<DuplicatesReviewState> = _state.asStateFlow()

    fun setInitialData(
        playlistName: String,
        playlistId: String,
        totalSongs: Int,
        groups: List<DupGroup>,
        rows: List<ImportRow>
    ) {
        _state.value = DuplicatesReviewState(
            playlistName = playlistName,
            playlistId = playlistId,
            totalSongs = totalSongs,
            groups = groups,
            rows = rows
        )
    }

    fun selectKeptSong(groupId: Int, keepPosition: Int) {
        val current = _state.value
        val updatedGroups = current.groups.map { g ->
            if (g.groupId == groupId) {
                val updatedMembers = g.members.map { m ->
                    m.copy(keep = (m.position == keepPosition))
                }
                g.copy(members = updatedMembers)
            } else {
                g
            }
        }

        val updatedRows = current.rows.map { r ->
            val matchingGroup = updatedGroups.find { g -> g.members.any { m -> m.position == r.position } }
            if (matchingGroup != null) {
                val member = matchingGroup.members.find { m -> m.position == r.position }
                if (member != null) r.copy(keep = member.keep) else r
            } else {
                r
            }
        }

        _state.value = current.copy(groups = updatedGroups, rows = updatedRows)
    }

    fun markGroupNotDuplicate(groupId: Int) {
        val current = _state.value
        val targetGroup = current.groups.find { it.groupId == groupId } ?: return
        val restoredPositions = targetGroup.members.map { it.position }.toSet()

        val updatedGroups = current.groups.filter { it.groupId != groupId }
        val updatedRows = current.rows.map { r ->
            if (restoredPositions.contains(r.position)) {
                r.copy(keep = true, matchStatus = "")
            } else {
                r
            }
        }

        _state.value = current.copy(groups = updatedGroups, rows = updatedRows)
    }
}
