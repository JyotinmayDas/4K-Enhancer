package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface EnhancedHistoryDao {

    @Query("SELECT * FROM enhanced_video_history ORDER BY createdAtEpochMs DESC LIMIT :limit")
    fun observeRecentHistory(limit: Int = 25): Flow<List<EnhancedHistoryEntity>>

    @Query("SELECT * FROM enhanced_video_history ORDER BY createdAtEpochMs DESC")
    suspend fun getAllOnce(): List<EnhancedHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: EnhancedHistoryEntity): Long

    @Query("UPDATE enhanced_video_history SET gallerySavedPath = :savedPath WHERE id = :id")
    suspend fun updateGallerySavedPath(id: Long, savedPath: String)

    @Query("DELETE FROM enhanced_video_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM enhanced_video_history")
    suspend fun deleteAll()
}
