package com.mbox.stream.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediaplayer.data.model.SourceTrack
import com.mbox.stream.db.DownloadEntity
import com.mbox.stream.db.LibraryRepository
import com.mbox.stream.db.PlaylistEntity
import com.mbox.stream.db.SongEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

fun SongEntity.toSourceTrack(): SourceTrack = SourceTrack(
    id = videoId,
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs,
    artworkUrl = artworkUrl,
    sourceId = "youtube"
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val repository: LibraryRepository
) : ViewModel() {

    val likedSongs: StateFlow<List<SongEntity>> = repository.likedSongs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val historySongs: StateFlow<List<SongEntity>> = repository.historySongs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloads: StateFlow<List<DownloadEntity>> = repository.downloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists: StateFlow<List<PlaylistEntity>> = repository.playlists
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val lastPlayedSong: StateFlow<SongEntity?> = historySongs.map { it.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun isLiked(videoId: String): Flow<Boolean> = repository.isLiked(videoId)

    fun toggleLike(track: SourceTrack) {
        viewModelScope.launch {
            repository.toggleLike(track)
        }
    }

    fun toggleLike(videoId: String, track: SourceTrack? = null) {
        viewModelScope.launch {
            repository.toggleLike(videoId, track)
        }
    }
}
