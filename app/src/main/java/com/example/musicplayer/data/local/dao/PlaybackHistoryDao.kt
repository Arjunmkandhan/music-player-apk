package com.example.musicplayer.data.local.dao

// Context: Persists and retrieves playback history.

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.musicplayer.data.local.entity.PlaybackHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaybackHistoryDao {

    @Query("UPDATE playback_history SET file_path = :path WHERE media_id = :mediaId")
    suspend fun relocateMedia(mediaId: Long, path: String)

    @Query("SELECT * FROM playback_history ORDER BY played_at DESC, history_id DESC")
    fun observeHistory(): Flow<List<PlaybackHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun recordPlayback(entry: PlaybackHistoryEntity)

    @Query("DELETE FROM playback_history")
    suspend fun clearHistory()

    @Query("DELETE FROM playback_history WHERE played_at < :cutoffMillis")
    suspend fun deleteBefore(cutoffMillis: Long)
}
