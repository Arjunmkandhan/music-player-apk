package com.example.musicplayer.ui.youtube

// Context: Owns YouTube browse, playback selection and download state.

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.musicplayer.data.local.MediaLibraryRepository
import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeRepository
import com.example.musicplayer.data.youtube.YouTubeStreamBundle
import com.example.musicplayer.data.youtube.YouTubeStreamOption
import com.example.musicplayer.data.youtube.YouTubeVideoItem
import com.example.musicplayer.download.DownloadItemState
import com.example.musicplayer.download.DownloadRepository
import com.example.musicplayer.download.selectRetryOption
import com.example.musicplayer.player.PlayerController
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class YouTubeUiState(
    val searchQuery: String = "",
    val videos: List<YouTubeVideoItem> = emptyList(),
    val isLoadingFeed: Boolean = false,
    val feedError: String? = null,
    val isLoadingStreams: Boolean = false,
    val activeBundle: YouTubeStreamBundle? = null,
    val selectedPlayStream: YouTubeStreamOption? = null,
    val isPlayerVisible: Boolean = false,
    val formatSheetBundle: YouTubeStreamBundle? = null,
    val statusMessage: String? = null,
)

/**
 * Coordinates ad-free YouTube search/trending, in-app stream manifest extraction,
 * quality selection, and WorkManager multi-format downloads.
 */
class YouTubeViewModel(
    private val youTubeRepository: YouTubeRepository,
    private val downloadRepository: DownloadRepository,
    private val mediaLibraryRepository: MediaLibraryRepository,
    private val playerController: PlayerController,
) : ViewModel() {

    private val _uiState = MutableStateFlow(YouTubeUiState())
    val uiState: StateFlow<YouTubeUiState> = _uiState.asStateFlow()

    val downloads: StateFlow<List<DownloadItemState>> = downloadRepository.observeAllDownloads()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )

    private var feedRequested = false

    /** Opening the YouTube screen, not launching the local player, triggers network discovery. */
    fun loadInitialFeed() {
        if (feedRequested) return
        feedRequested = true
        loadTrending()
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun refreshDownloads() {
        viewModelScope.launch {
            try {
                downloadRepository.refreshDownloads()
            } catch (error: Exception) {
                _uiState.update { it.copy(statusMessage = error.message ?: "Could not refresh downloads") }
            }
        }
    }

    fun loadTrending() {
        if (_uiState.value.isLoadingFeed) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingFeed = true, feedError = null) }
            youTubeRepository.getTrendingVideos()
                .onSuccess { list ->
                    _uiState.update { it.copy(videos = list, isLoadingFeed = false) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingFeed = false,
                            feedError = err.message ?: "Could not load YouTube feed",
                        )
                    }
                }
        }
    }

    fun submitSearch() {
        if (_uiState.value.isLoadingFeed) return
        val query = _uiState.value.searchQuery.trim()
        if (query.isEmpty()) {
            loadTrending()
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingFeed = true, feedError = null) }
            youTubeRepository.searchVideos(query)
                .onSuccess { list ->
                    _uiState.update { it.copy(videos = list, isLoadingFeed = false) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingFeed = false,
                            feedError = err.message ?: "YouTube search failed",
                        )
                    }
                }
        }
    }

    fun openVideoPlayer(video: YouTubeVideoItem) {
        // Pause local audio service so video playback never overlaps background music.
        playerController.pause()
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingStreams = true) }
            youTubeRepository.getStreamOptions(video.url)
                .onSuccess { bundle ->
                    val defaultStream = pickDefaultPlaybackStream(bundle.streams)
                    _uiState.update {
                        it.copy(
                            isLoadingStreams = false,
                            activeBundle = bundle,
                            selectedPlayStream = defaultStream,
                            isPlayerVisible = defaultStream != null,
                            statusMessage = if (defaultStream == null) {
                                "No playable stream found for this video"
                            } else {
                                null
                            },
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingStreams = false,
                            statusMessage = err.message ?: "Failed to extract video streams",
                        )
                    }
                }
        }
    }

    fun selectPlaybackStream(option: YouTubeStreamOption) {
        _uiState.update { it.copy(selectedPlayStream = option) }
    }

    fun closePlayer() {
        _uiState.update {
            it.copy(
                isPlayerVisible = false,
                activeBundle = null,
                selectedPlayStream = null,
            )
        }
    }

    fun openFormatSheet(video: YouTubeVideoItem) {
        val existing = _uiState.value.activeBundle
        if (existing != null && existing.video.url == video.url) {
            _uiState.update { it.copy(formatSheetBundle = existing) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingStreams = true) }
            youTubeRepository.getStreamOptions(video.url)
                .onSuccess { bundle ->
                    _uiState.update {
                        it.copy(
                            isLoadingStreams = false,
                            formatSheetBundle = bundle,
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingStreams = false,
                            statusMessage = err.message ?: "Could not load download formats",
                        )
                    }
                }
        }
    }

    fun openFormatSheetFromPlayer() {
        val current = _uiState.value.activeBundle ?: return
        _uiState.update { it.copy(formatSheetBundle = current) }
    }

    fun dismissFormatSheet() {
        _uiState.update { it.copy(formatSheetBundle = null) }
    }

    fun startDownload(
        option: YouTubeStreamOption,
        title: String,
        sourceVideoUrl: String? = null,
    ) {
        downloadRepository.enqueueDownload(option, title, sourceVideoUrl)
        _uiState.update {
            it.copy(
                formatSheetBundle = null,
                statusMessage = "Queued: $title (${option.label})",
            )
        }
    }

    fun cancelDownload(workId: UUID) {
        downloadRepository.cancelDownload(workId)
    }

    fun retryDownload(workId: UUID) {
        viewModelScope.launch {
            val retryRequest = downloadRepository.getRetryRequest(workId)
            if (retryRequest == null) {
                _uiState.update { it.copy(statusMessage = "Retry details unavailable for this item") }
                return@launch
            }

            val sourceVideoUrl = retryRequest.sourceVideoUrl
            if (sourceVideoUrl.isNullOrBlank()) {
                val retriedId = downloadRepository.retryDownload(workId)
                _uiState.update {
                    it.copy(
                        statusMessage = if (retriedId != null) {
                            "Retrying download..."
                        } else {
                            "Retry details unavailable for this item"
                        },
                    )
                }
                return@launch
            }

            _uiState.update { it.copy(statusMessage = "Refreshing ${retryRequest.label}...") }
            youTubeRepository.getStreamOptions(sourceVideoUrl)
                .onSuccess { bundle ->
                    val option = selectRetryOption(retryRequest, bundle.streams)
                    if (option == null) {
                        _uiState.update {
                            it.copy(statusMessage = "${retryRequest.label} is no longer available")
                        }
                    } else {
                        val retriedId = downloadRepository.retryDownload(workId, option)
                        _uiState.update {
                            it.copy(
                                statusMessage = if (retriedId != null) {
                                    "Retrying ${option.label}..."
                                } else {
                                    "Could not retry this download"
                                },
                            )
                        }
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            statusMessage = error.message ?: "Could not refresh download formats",
                        )
                    }
                }
        }
    }

    fun deleteDownload(workId: UUID) {
        downloadRepository.deleteDownload(workId)
        _uiState.update { it.copy(statusMessage = "Removed from downloads") }
    }

    fun clearFinishedDownloads() {
        downloadRepository.clearCompletedHistory()
    }

    fun playDownloadedFile(outputPath: String) {
        viewModelScope.launch {
            val file = File(outputPath)
            val model = mediaLibraryRepository.insertDownloadedMedia(file)
            if (model != null) {
                playerController.playQueue(listOf(model), 0)
            } else {
                _uiState.update { it.copy(statusMessage = "File not found on storage") }
            }
        }
    }

    private fun pickDefaultPlaybackStream(streams: List<YouTubeStreamOption>): YouTubeStreamOption? {
        // Prefer 720p adaptive paired or 360p muxed for fast startup.
        return streams.firstOrNull { it.kind == StreamKind.VIDEO_ONLY && it.resolution == "720p" && it.pairedAudioUrl != null }
            ?: streams.firstOrNull { it.kind == StreamKind.MUXED_VIDEO }
            ?: streams.firstOrNull { it.kind == StreamKind.VIDEO_ONLY && it.pairedAudioUrl != null }
            ?: streams.firstOrNull()
    }

    companion object {
        fun factory(
            youTubeRepository: YouTubeRepository,
            downloadRepository: DownloadRepository,
            mediaLibraryRepository: MediaLibraryRepository,
            playerController: PlayerController,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                YouTubeViewModel(
                    youTubeRepository = youTubeRepository,
                    downloadRepository = downloadRepository,
                    mediaLibraryRepository = mediaLibraryRepository,
                    playerController = playerController,
                ) as T
        }
    }
}
