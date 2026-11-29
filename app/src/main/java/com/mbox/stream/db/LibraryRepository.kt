package com.mbox.stream.db

import com.mediaplayer.data.model.SourceTrack
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryRepository @Inject constructor(
    private val db: StreamDatabase
) {
    val likedEntities: Flow<List<LikedEntity>> = db.likedDao().getLiked()
    val likedSongs: Flow<List<SongEntity>> = db.songDao().getLikedSongs()
    val historySongs: Flow<List<SongEntity>> = db.songDao().getHistorySongs()
    val recentlyPlayed: Flow<List<HistoryEntity>> = db.historyDao().getHistory()
    val downloads: Flow<List<DownloadEntity>> = db.downloadDao().getDownloads()
    val playlists: Flow<List<PlaylistEntity>> = db.playlistDao().getPlaylists()

    fun isDownloaded(videoId: String): Flow<Boolean> = db.downloadDao().isDownloaded(videoId)
    fun isLiked(videoId: String): Flow<Boolean> = db.likedDao().isLiked(videoId)

    suspend fun getSong(videoId: String): SongEntity? = db.songDao().getSong(videoId)
    suspend fun getDownload(videoId: String): DownloadEntity? = db.downloadDao().getDownload(videoId)

    suspend fun saveSong(track: SourceTrack) {
        val entity = SongEntity(
            videoId = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album ?: "YouTube Music",
            durationMs = track.durationMs,
            artworkUrl = track.artworkUrl
        )
        db.songDao().insertSong(entity)
    }

    suspend fun saveSong(song: SongEntity) {
        db.songDao().insertSong(song)
    }

    suspend fun toggleLike(videoId: String, track: SourceTrack? = null) {
        val liked = db.likedDao().isLikedOnce(videoId)
        if (liked) {
            db.likedDao().deleteLiked(videoId)
        } else {
            if (track != null) {
                saveSong(track)
            }
            db.likedDao().insertLiked(LikedEntity(videoId = videoId))
        }
    }

    suspend fun toggleLike(track: SourceTrack) {
        toggleLike(track.id, track)
    }

    suspend fun unlike(videoId: String) {
        db.likedDao().deleteLiked(videoId)
    }

    suspend fun addHistory(song: SongEntity) {
        saveSong(song)
        db.historyDao().insertHistory(HistoryEntity(videoId = song.videoId, playedAt = System.currentTimeMillis()))
    }

    suspend fun addHistory(track: SourceTrack) {
        saveSong(track)
        db.historyDao().insertHistory(HistoryEntity(videoId = track.id, playedAt = System.currentTimeMillis()))
    }

    suspend fun createPlaylist(name: String, kind: String = "USER"): String {
        val id = java.util.UUID.randomUUID().toString()
        val playlist = PlaylistEntity(id = id, name = name, kind = kind)
        db.playlistDao().insertPlaylist(playlist)
        return id
    }

    suspend fun deletePlaylist(playlistId: String) {
        db.playlistDao().deletePlaylist(playlistId)
        db.playlistDao().deletePlaylistItems(playlistId)
    }

    suspend fun renamePlaylist(playlistId: String, newName: String) {
        db.playlistDao().renamePlaylist(playlistId, newName)
    }

    suspend fun addTrackToPlaylist(playlistId: String, track: SourceTrack, position: Int) {
        saveSong(track)
        val item = PlaylistItemEntity(playlistId = playlistId, videoId = track.id, position = position)
        db.playlistDao().insertPlaylistItem(item)
    }

    suspend fun insertDownload(download: DownloadEntity) {
        db.downloadDao().insertDownload(download)
    }

    suspend fun removeDownload(videoId: String) {
        db.downloadDao().deleteDownload(videoId)
    }

    suspend fun clearAllDownloads() {
        db.downloadDao().deleteAllDownloads()
    }
}
