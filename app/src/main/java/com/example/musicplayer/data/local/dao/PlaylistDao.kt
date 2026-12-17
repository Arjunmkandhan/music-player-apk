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
import com.example.musicplayer.data.local.entity.PlaylistArtworkItem
import com.example.musicplayer.data.local.entity.PlaylistTrackCrossRef
import kotlinx.coroutines.flow.Flow

/** CRUD and ordering operations for user-created playlists. */
@Dao
interface PlaylistDao {
    @Query(
        "SELECT playlists.playlist_id AS playlistId, playlists.name AS name, " +
            "COUNT(playlist_tracks.media_id) AS trackCount, playlists.created_at AS createdAt, " +
            "playlists.updated_at AS updatedAt, playlists.local_sync_folder AS localSyncFolder " +
            "FROM playlists LEFT JOIN playlist_tracks " +
            "ON playlists.playlist_id = playlist_tracks.playlist_id " +
            "GROUP BY playlists.playlist_id ORDER BY playlists.created_at DESC",
    )
    fun observePlaylists(): Flow<List<PlaylistModel>>

    @Query("SELECT * FROM playlists WHERE playlist_id = :playlistId LIMIT 1")
    suspend fun getPlaylist(playlistId: Long): PlaylistEntity?

    @Query("SELECT * FROM playlists WHERE local_sync_folder IS NOT NULL")
    suspend fun getLocalSyncedPlaylists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE local_sync_folder = :folder LIMIT 1")
    suspend fun findLocalSyncedPlaylist(folder: String): PlaylistEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM playlists WHERE name = :name)")
    suspend fun nameExists(name: String): Boolean

    @Transaction
    suspend fun createLocalSyncedPlaylist(folder: String, name: String): Long {
        findLocalSyncedPlaylist(folder)?.let { return it.playlistId }
        var candidate = name
        var suffix = 2
        while (nameExists(candidate)) candidate = "$name (${suffix++})"
        return create(PlaylistEntity(name = candidate, createdAt = System.currentTimeMillis() / 1_000L, localSyncFolder = folder))
    }

    @Query("DELETE FROM playlist_tracks WHERE playlist_id = :playlistId")
    suspend fun clearTrackRows(playlistId: Long)

    @Transaction
    suspend fun replaceLocalSyncedTracks(playlistId: Long, folder: String, mediaIds: List<Long>) {
        if (getPlaylist(playlistId)?.localSyncFolder != folder) return
        val ids = mediaIds.distinct()
        if (getTrackIds(playlistId) == ids) return
        clearTrackRows(playlistId)
        ids.forEachIndexed { index, id -> addTrack(PlaylistTrackCrossRef(playlistId, id, index)) }
        touchPlaylist(playlistId, System.currentTimeMillis() / 1_000L)
    }

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun create(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name, updated_at = :updatedAt WHERE playlist_id = :playlistId")
    suspend fun rename(playlistId: Long, name: String, updatedAt: Long = System.currentTimeMillis() / 1_000L)

    @Query("DELETE FROM playlists WHERE playlist_id = :playlistId")
    suspend fun delete(playlistId: Long)

    @Query("DELETE FROM playlists WHERE playlist_id IN (:playlistIds)")
    suspend fun deletePlaylistRows(playlistIds: List<Long>): Int

    @Transaction
    suspend fun deletePlaylists(playlistIds: List<Long>): Int =
        if (playlistIds.isEmpty()) 0 else deletePlaylistRows(playlistIds)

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
    suspend fun deleteTrackRow(playlistId: Long, mediaId: Long): Int

    @Transaction
    suspend fun removeTrack(playlistId: Long, mediaId: Long) {
        if (getPlaylist(playlistId)?.localSyncFolder != null) return
        if (deleteTrackRow(playlistId, mediaId) > 0) {
            touchPlaylist(playlistId, System.currentTimeMillis() / 1_000L)
        }
    }

    @Query("DELETE FROM playlist_tracks WHERE playlist_id = :playlistId AND media_id IN (:mediaIds)")
    suspend fun deleteTrackRows(playlistId: Long, mediaIds: List<Long>): Int

    @Transaction
    suspend fun removeTracks(playlistId: Long, mediaIds: List<Long>): Int {
        if (getPlaylist(playlistId)?.localSyncFolder != null) return 0
        val removed = deleteTrackRows(playlistId, mediaIds)
        if (removed > 0) touchPlaylist(playlistId, System.currentTimeMillis() / 1_000L)
        return removed
    }

    @Query("UPDATE playlists SET updated_at = :updatedAt WHERE playlist_id = :playlistId")
    suspend fun touchPlaylist(playlistId: Long, updatedAt: Long)

    @Query("SELECT media_id FROM playlist_tracks WHERE playlist_id = :playlistId ORDER BY position ASC")
    suspend fun getTrackIds(playlistId: Long): List<Long>

    @Query(
        "SELECT playlist_tracks.playlist_id AS playlistId, media_items.file_path AS filePath, " +
            "media_items.media_type AS mediaType FROM playlist_tracks " +
            "INNER JOIN media_items ON media_items.media_id = playlist_tracks.media_id " +
            "WHERE playlist_tracks.position IN (" +
            "SELECT candidate.position FROM playlist_tracks AS candidate " +
            "WHERE candidate.playlist_id = playlist_tracks.playlist_id " +
            "ORDER BY candidate.position ASC, candidate.media_id ASC LIMIT 4) " +
            "ORDER BY playlist_tracks.playlist_id ASC, playlist_tracks.position ASC, media_items.media_id ASC",
    )
    fun observePlaylistArtwork(): Flow<List<PlaylistArtworkItem>>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlist_id = :playlistId")
    suspend fun nextTrackPosition(playlistId: Long): Int

    @Query(
        "UPDATE playlist_tracks SET position = :position " +
            "WHERE playlist_id = :playlistId AND media_id = :mediaId",
    )
    suspend fun updateTrackPosition(playlistId: Long, mediaId: Long, position: Int)

    @Transaction
    suspend fun addTrackAtEnd(playlistId: Long, mediaId: Long): Boolean {
        if (getPlaylist(playlistId)?.localSyncFolder != null) return false
        val inserted = addTrack(
            PlaylistTrackCrossRef(
                playlistId = playlistId,
                mediaId = mediaId,
                position = nextTrackPosition(playlistId),
            ),
        ) != -1L
        if (inserted) touchPlaylist(playlistId, System.currentTimeMillis() / 1_000L)
        return inserted
    }

    /** Atomically appends a de-duplicated bulk selection without changing existing positions. */
    @Transaction
    suspend fun addTracksAtEnd(playlistId: Long, mediaIds: List<Long>): Int {
        if (getPlaylist(playlistId)?.localSyncFolder != null) return 0
        var position = nextTrackPosition(playlistId)
        var inserted = 0
        mediaIds.distinct().forEach { mediaId ->
            if (addTrack(PlaylistTrackCrossRef(playlistId, mediaId, position)) != -1L) {
                inserted++
                position++
            }
        }
        if (inserted > 0) touchPlaylist(playlistId, System.currentTimeMillis() / 1_000L)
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
        if (getPlaylist(playlistId)?.localSyncFolder != null) return false
        val currentIds = getTrackIds(playlistId)
        if (!isValidPlaylistOrder(currentIds, orderedMediaIds)) return false
        orderedMediaIds.forEachIndexed { index, mediaId ->
            updateTrackPosition(playlistId, mediaId, index)
        }
        touchPlaylist(playlistId, System.currentTimeMillis() / 1_000L)
        return true
    }
}
