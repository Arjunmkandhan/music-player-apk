package com.example.musicplayer.data.local.dao

// Context: Transactional playlist membership and ordering operations.

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.PlaylistEntity
import com.example.musicplayer.data.local.entity.PlaylistModel
import com.example.musicplayer.data.local.entity.PlaylistTrackCrossRef
import kotlinx.coroutines.flow.Flow

/** CRUD and ordering operations for user-created playlists. */
@Dao
interface PlaylistDao {
    @Query(
        "SELECT playlists.playlist_id AS playlistId, playlists.name AS name, " +
            "COUNT(playlist_tracks.media_id) AS trackCount, playlists.created_at AS createdAt " +
            "FROM playlists LEFT JOIN playlist_tracks " +
            "ON playlists.playlist_id = playlist_tracks.playlist_id " +
            "GROUP BY playlists.playlist_id ORDER BY playlists.created_at DESC",
    )
    fun observePlaylists(): Flow<List<PlaylistModel>>

    @Query("SELECT * FROM playlists WHERE playlist_id = :playlistId LIMIT 1")
    suspend fun getPlaylist(playlistId: Long): PlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun create(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE playlist_id = :playlistId")
    suspend fun rename(playlistId: Long, name: String)

    @Query("DELETE FROM playlists WHERE playlist_id = :playlistId")
    suspend fun delete(playlistId: Long)

    @Query(
        "SELECT media_items.* FROM media_items INNER JOIN playlist_tracks " +
            "ON media_items.media_id = playlist_tracks.media_id " +
            "WHERE playlist_tracks.playlist_id = :playlistId " +
            "ORDER BY playlist_tracks.position ASC",
    )
    fun observeTracks(playlistId: Long): Flow<List<MediaItemEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTrack(crossRef: PlaylistTrackCrossRef): Long

    @Query("DELETE FROM playlist_tracks WHERE playlist_id = :playlistId AND media_id = :mediaId")
    suspend fun removeTrack(playlistId: Long, mediaId: Long)

    @Query("DELETE FROM playlist_tracks WHERE playlist_id = :playlistId AND media_id IN (:mediaIds)")
    suspend fun removeTracks(playlistId: Long, mediaIds: List<Long>): Int

    @Query("SELECT media_id FROM playlist_tracks WHERE playlist_id = :playlistId ORDER BY position ASC")
    suspend fun getTrackIds(playlistId: Long): List<Long>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlist_id = :playlistId")
    suspend fun nextTrackPosition(playlistId: Long): Int

    @Query(
        "UPDATE playlist_tracks SET position = :position " +
            "WHERE playlist_id = :playlistId AND media_id = :mediaId",
    )
    suspend fun updateTrackPosition(playlistId: Long, mediaId: Long, position: Int)

    @Transaction
    suspend fun addTrackAtEnd(playlistId: Long, mediaId: Long): Boolean =
        addTrack(
            PlaylistTrackCrossRef(
                playlistId = playlistId,
                mediaId = mediaId,
                position = nextTrackPosition(playlistId),
            ),
        ) != -1L

    /** Atomically appends a de-duplicated bulk selection without changing existing positions. */
    @Transaction
    suspend fun addTracksAtEnd(playlistId: Long, mediaIds: List<Long>): Int {
        var position = nextTrackPosition(playlistId)
        var inserted = 0
        mediaIds.distinct().forEach { mediaId ->
            if (addTrack(PlaylistTrackCrossRef(playlistId, mediaId, position)) != -1L) {
                inserted++
                position++
            }
        }
        return inserted
    }

    @Transaction
    suspend fun createWithTracks(playlist: PlaylistEntity, mediaIds: List<Long>): Int {
        require(mediaIds.isNotEmpty())
        return addTracksAtEnd(create(playlist), mediaIds)
    }

    /** Persists the displayed order atomically after a drag-and-drop operation. */
    @Transaction
    suspend fun reorderTracks(playlistId: Long, orderedMediaIds: List<Long>): Boolean {
        val currentIds = getTrackIds(playlistId)
        if (!isValidPlaylistOrder(currentIds, orderedMediaIds)) return false
        orderedMediaIds.forEachIndexed { index, mediaId ->
            updateTrackPosition(playlistId, mediaId, index)
        }
        return true
    }
}
