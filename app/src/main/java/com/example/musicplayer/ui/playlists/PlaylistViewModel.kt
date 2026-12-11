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
import com.example.musicplayer.data.local.entity.PlaylistArtworkItem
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

    val playlistArtwork: StateFlow<Map<Long, List<PlaylistArtworkItem>>> =
        playlistDao.observePlaylistArtwork()
            .map { items -> items.groupBy { it.playlistId } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyMap())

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
            runCatching { playlistDao.rename(playlistId, trimmed, System.currentTimeMillis() / 1_000L) }
                .onSuccess { _message.value = "Playlist renamed." }
                .onFailure { _message.value = it.message ?: "Could not rename playlist." }
        }
    }

    fun deletePlaylist(playlistId: Long) = deletePlaylists(listOf(playlistId))

    fun deletePlaylists(playlistIds: Collection<Long>) {
        val ids = playlistIds.distinct()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            runCatching { playlistDao.deletePlaylists(ids) }
                .onSuccess { deleted ->
                    _message.value = if (deleted == 1) {
                        "Playlist deleted. Media files remain in your library."
                    } else {
                        "Deleted $deleted playlists. Media files remain in your library."
                    }
                }
                .onFailure { _message.value = it.message ?: "Could not delete playlists." }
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

    /** Persists the order atomically and updates playback if this playlist owns the queue. */
    internal suspend fun saveTrackOrder(playlistId: Long, orderedMediaIds: List<Long>): Boolean {
        if (!playlistDao.reorderTracks(playlistId, orderedMediaIds)) return false
        val updated = playlistDao.observeTracks(playlistId).first().map(MediaItemEntity::toModel)
        playerController.reconcilePlaylistQueue(playlistId, updated)
        return true
    }

    fun reorderTracks(playlistId: Long, orderedMediaIds: List<Long>) {
        viewModelScope.launch {
            if (!saveTrackOrder(playlistId, orderedMediaIds)) {
                _message.value = "Playlist changed before the new order could be saved. Please try again."
            }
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

/** Sorts playlist summaries using persisted creation/modification timestamps and a stable name tie-break. */
internal fun sortLocalPlaylists(
    playlists: List<PlaylistModel>,
    sortKey: String,
    descending: Boolean,
): List<PlaylistModel> {
    val comparator = when (sortKey) {
        "TRACK_COUNT" -> compareBy<PlaylistModel> { it.trackCount }.thenBy { it.name.lowercase() }
        "LAST_MODIFIED" -> compareBy<PlaylistModel> { it.updatedAt }.thenBy { it.name.lowercase() }
        "RECENT" -> compareBy<PlaylistModel> { it.createdAt }.thenBy { it.name.lowercase() }
        else -> compareBy<PlaylistModel, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
    }
    val sorted = playlists.sortedWith(comparator)
    return if (descending) sorted.reversed() else sorted
}
