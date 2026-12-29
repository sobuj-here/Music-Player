package com.musicplayer.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.musicplayer.app.data.local.entity.ListeningStatsEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StatsDao {

    @Query("SELECT * FROM listening_stats ORDER BY playCount DESC, totalListeningTimeMs DESC")
    fun getAllStats(): Flow<List<ListeningStatsEntity>>

    @Query("SELECT SUM(totalListeningTimeMs) FROM listening_stats")
    fun getTotalListeningTimeMs(): Flow<Long?>

    @Query("SELECT SUM(playCount) FROM listening_stats")
    fun getTotalPlayCount(): Flow<Int?>

    @Query("SELECT * FROM listening_stats WHERE songId = :songId LIMIT 1")
    suspend fun getStatForSong(songId: Long): ListeningStatsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStat(entity: ListeningStatsEntity)

    @Transaction
    suspend fun incrementPlayCount(songId: Long, playedAt: Long = System.currentTimeMillis()) {
        val existing = getStatForSong(songId)
        if (existing != null) {
            upsertStat(
                existing.copy(
                    playCount = existing.playCount + 1,
                    lastPlayedAt = playedAt
                )
            )
        } else {
            upsertStat(
                ListeningStatsEntity(
                    songId = songId,
                    playCount = 1,
                    totalListeningTimeMs = 0L,
                    lastPlayedAt = playedAt
                )
            )
        }
    }

    @Transaction
    suspend fun addListeningTime(songId: Long, deltaMs: Long) {
        if (deltaMs <= 0L) return
        val existing = getStatForSong(songId)
        if (existing != null) {
            upsertStat(
                existing.copy(
                    totalListeningTimeMs = existing.totalListeningTimeMs + deltaMs,
                    lastPlayedAt = System.currentTimeMillis()
                )
            )
        } else {
            upsertStat(
                ListeningStatsEntity(
                    songId = songId,
                    playCount = 1,
                    totalListeningTimeMs = deltaMs,
                    lastPlayedAt = System.currentTimeMillis()
                )
            )
        }
    }

    @Query("DELETE FROM listening_stats")
    suspend fun clearStats()
}
