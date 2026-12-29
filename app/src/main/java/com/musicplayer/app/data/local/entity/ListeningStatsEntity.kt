package com.musicplayer.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "listening_stats")
data class ListeningStatsEntity(
    @PrimaryKey
    val songId: Long,
    val playCount: Int = 0,
    val totalListeningTimeMs: Long = 0L,
    val lastPlayedAt: Long = System.currentTimeMillis()
)
