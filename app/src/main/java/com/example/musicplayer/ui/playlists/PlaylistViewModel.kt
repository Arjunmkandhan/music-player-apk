package com.example.musicplayer.ui.playlists

// Context: Owns ordinary playlist state and membership operations.

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.musicplayer.data.local.dao.PlaylistDao
import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.PlaylistEntity
import com.example.musicplayer.data.local.entity.PlaylistModel
import com.example.musicplayer.data.local.entity.toModel
import com.example.musicplayer.player.PlayerController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * State holder for playlist management (create, rename, delete, track add/remove,
 * transactional drag-and-drop reordering, and queue sync with [PlayerController]).
 */
class PlaylistViewModel(
    private val playlistDao: PlaylistDao,
    private val playerController: PlayerController,
) : ViewModel() {

    val playlists: StateFlow<List<PlaylistModel>> = playlistDao.observePlaylists()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun observeTracks(playlistId: Long): Flow<List<MediaItemModel>> =
        playlistDao.observeTracks(playlistId).map { entities ->
            entities.map(MediaItemEntity::toModel)
        }

    fun observePlaylistSummary(playlistId: Long): Flow<PlaylistModel?> =
        playlists.map { list -> list.firstOrNull { it.playlistId == playlistId } }

    fun clearMessage() {
        _message.value = null
    }

    /** Re-reads the Room playlist projection; the observed Flow remains the live source of truth. */
    fun refreshPlaylists() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                playlistDao.observePlaylists().first()
            } catch (error: Exception) {
                _message.value = error.message ?: "Could not refresh playlists"
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    /** Re-reads a playlist and its tracks without changing their saved order. */
    fun refreshPlaylist(playlistId: Long) {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                playlistDao.observeTracks(playlistId).first()
                playlistDao.getPlaylist(playlistId)
            } catch (error: Exception) {
                _message.value = error.message ?: "Could not refresh playlist"
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun createPlaylist(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                playlistDao.create(
                    PlaylistEntity(
                        name = trimmed,
                        createdAt = System.currentTimeMillis() / 1_000L,
                    ),
                )
            }.onSuccess {
                _message.value = "Created \"$trimmed\""
            }.onFailure {
                _message.value = "A playlist named \"$trimmed\" already exists"
            }
        }
    }

    internal suspend fun saveVideoToPlaylist(mediaId: Long, playlistId: Long?, name: String?): Int {
        if (playlistId != null) return playlistDao.addTracksAtEnd(playlistId, listOf(mediaId))
        val trimmed = name?.trim().orEmpty()
        require(trimmed.isNotEmpty())
        return playlistDao.createWithTracks(
            PlaylistEntity(name = trimmed, createdAt = System.currentTimeMillis() / 1_000L),
            listOf(mediaId),
        )
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching { playlistDao.rename(playlistId, trimmed) }
                .onFailure { _message.value = "Could not rename playlist" }
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            playlistDao.delete(playlistId)
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, mediaId: Long) {
        removeTracksFromPlaylist(playlistId, listOf(mediaId))
    }

    /** Remove only playlist membership rows; never delete the underlying media or file. */
    fun removeTracksFromPlaylist(playlistId: Long, mediaIds: Collection<Long>) {
        val ids = mediaIds.distinct()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            playlistDao.removeTracks(playlistId, ids)
            val remaining = playlistDao.observeTracks(playlistId).first().map(MediaItemEntity::toModel)
            playerController.reconcilePlaylistQueue(playlistId, remaining)
            _message.value = "Removed " + ids.size + " track(s) from playlist"
        }
    }

    /**
     * Persists [orderedMediaIds] atomically to Room and, if the active Media3 queue matches
     * this playlist's tracks, moves the corresponding queue item live without interrupting playback.
     */
    fun reorderTracks(playlistId: Long, fromIndex: Int, toIndex: Int, orderedMediaIds: List<Long>) {
        viewModelScope.launch {
            val saved = playlistDao.reorderTracks(playlistId, orderedMediaIds)
            if (!saved) {
                _message.value = "Playlist changed before the new order could be saved. Please try again."
                return@launch
            }
            val updated = playlistDao.observeTracks(playlistId).first().map(MediaItemEntity::toModel)
            playerController.reconcilePlaylistQueue(playlistId, updated)
        }
    }

    fun playPlaylist(playlistId: Long, tracks: List<MediaItemModel>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        playerController.playPlaylistQueue(playlistId, tracks, startIndex, shuffle)
    }

    companion object {
        fun factory(
            playlistDao: PlaylistDao,
            playerController: PlayerController,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                PlaylistViewModel(playlistDao, playerController) as T
        }
    }
}
