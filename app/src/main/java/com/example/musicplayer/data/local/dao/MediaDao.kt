package com.example.musicplayer.data.local.dao

// Context: Room queries and writes for indexed local media.

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.musicplayer.data.local.entity.MediaItemEntity
import kotlinx.coroutines.flow.Flow

/** Database access for the scanned local media library. */
@Dao
interface MediaDao {
    @Query("SELECT * FROM media_items")
    suspend fun getAll(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items ORDER BY title COLLATE NOCASE")
    fun observeAll(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE folder_path = :folderPath ORDER BY title COLLATE NOCASE")
    fun observeByFolder(folderPath: String): Flow<List<MediaItemEntity>>

    @Query("SELECT DISTINCT folder_path FROM media_items ORDER BY folder_path COLLATE NOCASE")
    fun observeFolders(): Flow<List<String>>

    @Query(
        "SELECT * FROM media_items WHERE title LIKE '%' || :query || '%' " +
            "OR artist LIKE '%' || :query || '%' OR album LIKE '%' || :query || '%' " +
            "ORDER BY title COLLATE NOCASE",
    )
    fun search(query: String): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE file_path = :filePath LIMIT 1")
    suspend fun findByPath(filePath: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE media_id = :mediaId LIMIT 1")
    suspend fun findById(mediaId: Long): MediaItemEntity?

    @Query("SELECT file_path FROM media_items")
    suspend fun getAllPaths(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(item: MediaItemEntity): Long

    /**
     * Updates an existing path in place instead of using SQLite REPLACE, which deletes the old
     * row and can trigger ON DELETE SET NULL on dynamic-playlist references.
     */
    @Transaction
    suspend fun upsert(item: MediaItemEntity): Long {
        if (item.id != 0L && findById(item.id) != null) {
            update(item)
            return item.id
        }
        val existing = findByPath(item.filePath)
        if (existing != null) {
            update(item.copy(id = existing.id))
            return existing.id
        }
        val insertedId = insertIfAbsent(item)
        if (insertedId != -1L) return insertedId
        val raced = findByPath(item.filePath) ?: error("Media path insert conflicted without an existing row")
        update(item.copy(id = raced.id))
        return raced.id
    }

    @Transaction
    suspend fun upsertAll(items: List<MediaItemEntity>) {
        items.forEach { upsert(it) }
    }

    @Update
    suspend fun update(item: MediaItemEntity)

    @Delete
    suspend fun delete(item: MediaItemEntity)

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE media_id = :mediaId")
    suspend fun countOrdinaryPlaylistReferences(mediaId: Long): Int

    @Query("DELETE FROM media_items WHERE media_id = :mediaId")
    suspend fun deleteById(mediaId: Long): Int

    @Query("DELETE FROM media_items WHERE file_path IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>)
}
