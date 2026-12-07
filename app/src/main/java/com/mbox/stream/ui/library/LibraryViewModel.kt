package com.mbox.stream.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediaplayer.data.model.SourceTrack
import com.mbox.stream.db.DownloadEntity
import com.mbox.stream.db.LibraryRepository
import com.mbox.stream.db.PlaylistEntity
import com.mbox.stream.db.SongEntity
import com.mbox.stream.download.DownloadEngineManager
import com.mbox.stream.player.StreamPlayerController
import com.mbox.stream.ui.faceplate.components.SongMenuAction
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
    private val repository: LibraryRepository,
    private val downloadEngineManager: DownloadEngineManager,
    private val networkMonitor: com.mbox.stream.util.NetworkMonitor
) : ViewModel() {

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline

    val likedSongs: StateFlow<List<SongEntity>> = repository.likedSongs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val historySongs: StateFlow<List<SongEntity>> = repository.historySongs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloads: StateFlow<List<DownloadEntity>> = repository.downloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadMap: StateFlow<Map<String, DownloadEntity>> = downloads
        .map { list -> list.associateBy { it.videoId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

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

    fun getPlaylistSongs(playlistId: String): Flow<List<SongEntity>> = repository.getPlaylistSongs(playlistId)

    fun createPlaylist(name: String) {
        viewModelScope.launch {
            repository.createPlaylist(name)
        }
    }

    fun importCsvPlaylist(
        playlistName: String,
        items: List<com.mbox.stream.csv.MboxCsvItem>,
        onSuccess: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val playlistId = repository.importCsvPlaylist(playlistName, items)
            onSuccess(playlistId)
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            repository.deletePlaylist(playlistId)
        }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        viewModelScope.launch {
            repository.renamePlaylist(playlistId, newName)
        }
    }

    fun handleSongMenuAction(
        action: SongMenuAction,
        track: SourceTrack,
        playerController: StreamPlayerController,
        onNavigateToSearchWithArtist: (String) -> Unit = {},
        onSpaceError: (String) -> Unit = {},
        onFailure: (String) -> Unit = {},
        onSuccess: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            when (action) {
                is SongMenuAction.PlayNext -> {
                    playerController.queueManager.playNext(track)
                    val curIdx = playerController.queueManager.currentIndex.value
                    playerController.addMediaItem((curIdx + 1).coerceAtLeast(0), track)
                }
                is SongMenuAction.AddToQueue -> {
                    playerController.queueManager.addToQueue(track)
                    val count = playerController.queueManager.items.value.size
                    playerController.addMediaItem(count, track)
                }
                is SongMenuAction.AddToPlaylist -> {
                    val playlistId = action.playlistId ?: if (!action.newPlaylistName.isNullOrBlank()) {
                        repository.createPlaylist(action.newPlaylistName)
                    } else null

                    if (playlistId != null) {
                        repository.addTrackToPlaylist(playlistId, track, 0)
                    }
                }
                is SongMenuAction.ToggleLike -> {
                    repository.toggleLike(track)
                }
                is SongMenuAction.Download -> {
                    downloadEngineManager.startDownload(
                        track = track,
                        onSpaceError = onSpaceError,
                        onWifiError = onSpaceError,
                        onFailure = onFailure,
                        onSuccess = onSuccess
                    )
                }
                is SongMenuAction.CancelDownload -> {
                    downloadEngineManager.removeDownload(track.id)
                }
                is SongMenuAction.RemoveDownload -> {
                    downloadEngineManager.removeDownload(track.id)
                }
                is SongMenuAction.GoToArtist -> {
                    onNavigateToSearchWithArtist(action.artistName)
                }
            }
        }
    }
}
