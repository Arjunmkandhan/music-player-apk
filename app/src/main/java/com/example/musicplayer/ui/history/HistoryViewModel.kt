package com.example.musicplayer.ui.history

// Context: Owns playback history state and clear-history operations.

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.musicplayer.data.local.dao.PlaybackHistoryDao
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.PlaybackHistoryEntity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HistoryViewModel(
    private val historyDao: PlaybackHistoryDao,
) : ViewModel() {
    val history: StateFlow<List<PlaybackHistoryEntity>> = historyDao.observeHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    fun recordPlayback(item: MediaItemModel, playedAt: Long = System.currentTimeMillis()) {
        viewModelScope.launch {
            historyDao.recordPlayback(
                PlaybackHistoryEntity(
                    mediaId = item.id,
                    filePath = item.filePath,
                    title = item.title,
                    artist = item.artist,
                    album = item.album,
                    mediaType = item.mediaType,
                    playedAt = playedAt,
                ),
            )
        }
    }

    fun clearHistory() {
        viewModelScope.launch { historyDao.clearHistory() }
    }

    companion object {
        fun factory(historyDao: PlaybackHistoryDao): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    HistoryViewModel(historyDao) as T
            }
    }
}
