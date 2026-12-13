package com.mbox.stream.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "loudness")
data class LoudnessEntity(
    @PrimaryKey val videoId: String,
    val lufs: Double,
    val truePeakDb: Double,
    val measuredMs: Long,
    val source: String, // 'measured' | 'youtube'
    val updatedAt: Long
)
