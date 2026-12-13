package com.mbox.stream.db

import android.content.Context
import android.util.Log
import com.mediaplayer.data.model.SourceTrack
import com.mbox.source.youtube.videoIdFromUrl
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: StreamDatabase
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    val likedEntities: Flow<List<LikedEntity>> = db.likedDao().getLiked()
    val likedSongs: Flow<List<SongEntity>> = db.songDao().getLikedSongs()
    val historySongs: Flow<List<SongEntity>> = db.songDao().getHistorySongs()
    val recentlyPlayed: Flow<List<HistoryEntity>> = db.historyDao().getHistory()
    val downloads: Flow<List<DownloadEntity>> = db.downloadDao().getDownloads()
    val playlists: Flow<List<PlaylistEntity>> = db.playlistDao().getPlaylists()

    fun loudnessDao(): LoudnessDao = db.loudnessDao()

    init {
        scope.launch {
            fixUpLegacyIds()
            backfillMissingArt()
            deduplicateAndTrimHistory()
        }
    }

    suspend fun fixUpLegacyIds() {
        withContext(Dispatchers.IO) {
            try {
                val allSongs = db.songDao().getSongsRaw()
                for (song in allSongs) {
                    val cleanId = videoIdFromUrl(song.videoId)
                    if (cleanId != null && cleanId != song.videoId) {
                        db.songDao().insertSong(song.copy(videoId = cleanId))
                        db.songDao().deleteSong(song.videoId)
                    }
                }

                val allHistory = db.historyDao().getHistoryRaw()
                for (history in allHistory) {
                    val cleanId = videoIdFromUrl(history.videoId)
                    if (cleanId != null && cleanId != history.videoId) {
                        db.historyDao().insertHistory(history.copy(videoId = cleanId))
                        db.historyDao().deleteHistory(history.videoId)
                    }
                }

                val allLiked = db.likedDao().getLikedRaw()
                for (liked in allLiked) {
                    val cleanId = videoIdFromUrl(liked.videoId)
                    if (cleanId != null && cleanId != liked.videoId) {
                        db.likedDao().insertLiked(liked.copy(videoId = cleanId))
                        db.likedDao().deleteLiked(liked.videoId)
                    }
                }

                val allDownloads = db.downloadDao().getDownloadsRaw()
                val downloadDir = File(context.filesDir, "downloads").apply { parentFile?.mkdirs(); mkdirs() }
                val artDir = File(context.filesDir, "art").apply { parentFile?.mkdirs(); mkdirs() }
                for (download in allDownloads) {
                    val cleanId = videoIdFromUrl(download.videoId)
                    if (cleanId != null && cleanId != download.videoId) {
                        val newFile = File(downloadDir, "yt_$cleanId.webm")
                        val oldFile = File(downloadDir, "yt_${download.videoId}.webm")
                        if (oldFile.exists()) {
                            oldFile.renameTo(newFile)
                        }
                        val newArt = File(artDir, "$cleanId.jpg")
                        val oldArt = File(artDir, "${download.videoId}.jpg")
                        if (oldArt.exists()) {
                            oldArt.renameTo(newArt)
                        }
                        db.downloadDao().insertDownload(download.copy(videoId = cleanId, filePath = newFile.absolutePath))
                        db.downloadDao().deleteDownload(download.videoId)
                    }
                }
            } catch (e: Exception) {
                Log.e("MBoxStream", "Error in fixUpLegacyIds: ${e.message}", e)
            }
        }
    }

    fun isDownloaded(videoId: String): Flow<Boolean> = db.downloadDao().isDownloaded(videoId)
    fun isLiked(videoId: String): Flow<Boolean> = db.likedDao().isLiked(videoId)

    suspend fun getSong(videoId: String): SongEntity? = db.songDao().getSong(videoId)
    suspend fun getDownload(videoId: String): DownloadEntity? = db.downloadDao().getDownload(videoId)

    suspend fun saveSong(track: SourceTrack) {
        val cleanId = videoIdFromUrl(track.id) ?: track.id
        val entity = SongEntity(
            videoId = cleanId,
            title = track.title,
            artist = track.artist,
            album = track.album ?: "YouTube Music",
            durationMs = track.durationMs,
            artworkUrl = track.artworkUrl
        )
        db.songDao().insertSong(entity)
    }

    suspend fun saveSong(song: SongEntity) {
        val cleanId = videoIdFromUrl(song.videoId) ?: song.videoId
        db.songDao().insertSong(song.copy(videoId = cleanId))
    }

    suspend fun toggleLike(videoId: String, track: SourceTrack? = null) {
        val cleanId = videoIdFromUrl(videoId) ?: videoId
        val liked = db.likedDao().isLikedOnce(cleanId)
        if (liked) {
            db.likedDao().deleteLiked(cleanId)
        } else {
            if (track != null) {
                saveSong(track)
            }
            db.likedDao().insertLiked(LikedEntity(videoId = cleanId))
        }
    }

    suspend fun toggleLike(track: SourceTrack) {
        toggleLike(track.id, track)
    }

    suspend fun unlike(videoId: String) {
        val cleanId = videoIdFromUrl(videoId) ?: videoId
        db.likedDao().deleteLiked(cleanId)
    }

    suspend fun addHistory(song: SongEntity) {
        val cleanId = videoIdFromUrl(song.videoId) ?: song.videoId
        val cleanSong = song.copy(videoId = cleanId)
        saveSong(cleanSong)
        db.historyDao().insertHistory(HistoryEntity(videoId = cleanId, playedAt = System.currentTimeMillis()))
        db.historyDao().trimHistory()
    }

    suspend fun addHistory(track: SourceTrack) {
        val cleanId = videoIdFromUrl(track.id) ?: track.id
        saveSong(track)
        db.historyDao().insertHistory(HistoryEntity(videoId = cleanId, playedAt = System.currentTimeMillis()))
        db.historyDao().trimHistory()
    }

    suspend fun deduplicateAndTrimHistory() = withContext(Dispatchers.IO) {
        try {
            val all = db.historyDao().getHistoryRaw()
            val seen = mutableSetOf<String>()
            val toKeep = mutableListOf<HistoryEntity>()
            val toDelete = mutableListOf<String>()

            val sorted = all.sortedByDescending { it.playedAt }
            for (item in sorted) {
                val cleanId = videoIdFromUrl(item.videoId) ?: item.videoId
                if (seen.add(cleanId)) {
                    if (toKeep.size < 200) {
                        toKeep.add(item.copy(videoId = cleanId))
                    } else {
                        toDelete.add(item.videoId)
                    }
                } else {
                    toDelete.add(item.videoId)
                }
            }

            for (delId in toDelete) {
                db.historyDao().deleteHistory(delId)
            }
            for (keep in toKeep) {
                db.historyDao().insertHistory(keep)
            }
            db.historyDao().trimHistory()
        } catch (e: Exception) {
            Log.w("MBoxStream", "Error in deduplicateAndTrimHistory: ${e.message}")
        }
    }

    fun getPlaylistSongs(playlistId: String): Flow<List<SongEntity>> =
        db.playlistDao().getPlaylistItems(playlistId).map { items ->
            val videoIds = items.map { it.videoId }
            if (videoIds.isEmpty()) return@map emptyList()
            val songMap = db.songDao().getSongs(videoIds).associateBy { it.videoId }
            videoIds.mapNotNull { songMap[it] }
        }

    suspend fun importCsvPlaylist(
        playlistName: String,
        items: List<com.mbox.stream.csv.MboxCsvItem>
    ): String {
        val playlistId = createPlaylist(playlistName, "USER")
        var importedCount = 0
        val totalRows = items.size
        val dupSpotifyCount = items.count { it.keep == "no" && (it.matchStatus == "dup_spotify" || it.matchStatus.isBlank()) }
        val dupSameVideoCount = items.count { it.keep == "no" && it.matchStatus == "dup_same_video" }
        val checkCount = items.count { it.matchStatus == "check" && it.keep == "yes" && it.videoId.isNotBlank() }
        val notFoundCount = items.count { it.matchStatus == "notfound" && it.keep == "yes" }
        val unavailableCount = items.count { it.matchStatus == "unavailable" && it.keep == "yes" }

        withContext(Dispatchers.IO) {
            for ((index, item) in items.withIndex()) {
                val cleanId = videoIdFromUrl(item.videoId) ?: item.videoId
                if (cleanId.isBlank() || item.keep == "no") continue

                val art = when {
                    item.sourceUrl.contains("http") && (item.sourceUrl.contains("ytimg") || item.sourceUrl.contains("googleusercontent")) -> item.sourceUrl
                    cleanId.isNotBlank() -> "https://i.ytimg.com/vi/$cleanId/hqdefault.jpg"
                    else -> null
                }
                val song = SongEntity(
                    videoId = cleanId,
                    title = item.title.ifBlank { "Unknown Title" },
                    artist = item.artists.ifBlank { "Unknown Artist" },
                    album = item.album.ifBlank { "YouTube Music" },
                    durationMs = item.durationMs,
                    artworkUrl = art
                )
                db.songDao().insertSong(song)
                val playlistItem = PlaylistItemEntity(
                    playlistId = playlistId,
                    videoId = cleanId,
                    position = index,
                    addedAt = System.currentTimeMillis()
                )
                db.playlistDao().insertPlaylistItem(playlistItem)
                importedCount++
            }
            Log.i("MBoxStream", "MBoxStream import done rows=$totalRows imported=$importedCount dupSpotify=$dupSpotifyCount dupSameVideo=$dupSameVideoCount check=$checkCount notfound=$notFoundCount unavailable=$unavailableCount")
        }
        return playlistId
    }

    suspend fun backfillMissingArt() = withContext(Dispatchers.IO) {
        val songsWithoutArt = db.songDao().getSongsRaw().filter {
            (it.artworkUrl.isNullOrBlank() || it.artworkUrl.startsWith("mbox://")) && it.videoId.isNotBlank()
        }
        val count = songsWithoutArt.size
        for (s in songsWithoutArt) {
            val cleanId = videoIdFromUrl(s.videoId) ?: s.videoId
            val art = "https://i.ytimg.com/vi/$cleanId/mqdefault.jpg"
            db.songDao().insertSong(s.copy(artworkUrl = art))
        }
        if (count > 0) {
            Log.i("MBoxStream", "MBoxStream art backfill rows=$count")
        }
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
        val cleanId = videoIdFromUrl(track.id) ?: track.id
        saveSong(track)
        val item = PlaylistItemEntity(playlistId = playlistId, videoId = cleanId, position = position)
        db.playlistDao().insertPlaylistItem(item)
    }

    suspend fun insertDownload(download: DownloadEntity) {
        val cleanId = videoIdFromUrl(download.videoId) ?: download.videoId
        db.downloadDao().insertDownload(download.copy(videoId = cleanId))
    }

    suspend fun removeDownload(videoId: String) {
        val cleanId = videoIdFromUrl(videoId) ?: videoId
        db.downloadDao().deleteDownload(cleanId)
    }

    suspend fun clearAllDownloads() {
        db.downloadDao().deleteAllDownloads()
    }
}
