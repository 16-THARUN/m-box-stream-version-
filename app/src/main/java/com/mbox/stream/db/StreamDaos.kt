package com.mbox.stream.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface SongDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSong(song: SongEntity)

    @Query("SELECT * FROM songs")
    suspend fun getSongsRaw(): List<SongEntity>

    @Query("DELETE FROM songs WHERE videoId = :videoId")
    suspend fun deleteSong(videoId: String)

    @Query("SELECT * FROM songs WHERE videoId = :videoId")
    suspend fun getSong(videoId: String): SongEntity?

    @Query("SELECT * FROM songs WHERE videoId IN (:videoIds)")
    suspend fun getSongs(videoIds: List<String>): List<SongEntity>

    @Query("SELECT s.* FROM songs s INNER JOIN history h ON s.videoId = h.videoId ORDER BY h.playedAt DESC LIMIT 200")
    fun getHistorySongs(): Flow<List<SongEntity>>

    @Query("SELECT s.* FROM songs s INNER JOIN liked l ON s.videoId = l.videoId ORDER BY l.likedAt DESC")
    fun getLikedSongs(): Flow<List<SongEntity>>
}

@Dao
interface PlaylistDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistItem(item: PlaylistItemEntity)

    @Query("SELECT * FROM playlists ORDER BY updatedAt DESC")
    fun getPlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist_items WHERE playlistId = :playlistId ORDER BY position ASC")
    fun getPlaylistItems(playlistId: String): Flow<List<PlaylistItemEntity>>

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId")
    suspend fun deletePlaylistItems(playlistId: String)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId AND videoId = :videoId")
    suspend fun deletePlaylistItem(playlistId: String, videoId: String)

    @Query("UPDATE playlists SET name = :newName, updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: String, newName: String, updatedAt: Long = System.currentTimeMillis())
}

@Dao
interface LikedDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLiked(liked: LikedEntity)

    @Query("SELECT * FROM liked")
    suspend fun getLikedRaw(): List<LikedEntity>

    @Query("DELETE FROM liked WHERE videoId = :videoId")
    suspend fun deleteLiked(videoId: String)

    @Query("SELECT * FROM liked ORDER BY likedAt DESC")
    fun getLiked(): Flow<List<LikedEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM liked WHERE videoId = :videoId)")
    fun isLiked(videoId: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM liked WHERE videoId = :videoId)")
    suspend fun isLikedOnce(videoId: String): Boolean
}

@Dao
interface HistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(history: HistoryEntity)

    @Query("SELECT * FROM history")
    suspend fun getHistoryRaw(): List<HistoryEntity>

    @Query("DELETE FROM history WHERE videoId = :videoId")
    suspend fun deleteHistory(videoId: String)

    @Query("SELECT * FROM history ORDER BY playedAt DESC LIMIT 200")
    fun getHistory(): Flow<List<HistoryEntity>>

    @Query("DELETE FROM history WHERE videoId NOT IN (SELECT videoId FROM history ORDER BY playedAt DESC LIMIT 200)")
    suspend fun trimHistory()
}

@Dao
interface DownloadDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownload(download: DownloadEntity)

    @Query("SELECT * FROM downloads")
    suspend fun getDownloadsRaw(): List<DownloadEntity>

    @Query("SELECT * FROM downloads ORDER BY requestedAt DESC")
    fun getDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE videoId = :videoId")
    suspend fun getDownload(videoId: String): DownloadEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM downloads WHERE videoId = :videoId AND state = 'DONE')")
    fun isDownloaded(videoId: String): Flow<Boolean>

    @Query("DELETE FROM downloads WHERE videoId = :videoId")
    suspend fun deleteDownload(videoId: String)

    @Query("DELETE FROM downloads")
    suspend fun deleteAllDownloads()
}
