package com.mbox.stream.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LoudnessDao {
    @Query("SELECT * FROM loudness WHERE videoId = :videoId LIMIT 1")
    suspend fun getLoudness(videoId: String): LoudnessEntity?

    @Query("SELECT * FROM loudness WHERE videoId = :videoId LIMIT 1")
    fun observeLoudness(videoId: String): Flow<LoudnessEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(loudness: LoudnessEntity)

    @Query("SELECT COUNT(*) FROM loudness")
    fun getCountFlow(): Flow<Int>

    @Query("DELETE FROM loudness")
    suspend fun deleteAll()
}
