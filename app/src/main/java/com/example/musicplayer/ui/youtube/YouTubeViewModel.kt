package com.example.musicplayer.ui.youtube

// Context: Owns YouTube browse, playback selection and download state.

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.musicplayer.data.local.MediaLibraryRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.example.musicplayer.data.youtube.LocalDiscoverySnapshot
import com.example.musicplayer.data.youtube.LocalDiscoveryStore
import kotlinx.coroutines.ensureActive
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

internal data class LocalDiscoveryUiState(
    val snapshot: LocalDiscoverySnapshot = LocalDiscoverySnapshot(),
    val busy: Boolean = false,
    val error: String? = null,
)

data class YouTubeUiState(
    val searchQuery: String = "",
    val submittedQuery: String = "",
    val videos: List<YouTubeVideoItem> = emptyList(),
    val isLoadingFeed: Boolean = false,
    val feedError: String? = null,
    val isLoadingStreams: Boolean = false,
    val loadingFormats: Boolean = false,
    val pendingVideo: YouTubeVideoItem? = null,
    val playbackError: String? = null,
    val revision: Int = 0,
    val activeBundle: YouTubeStreamBundle? = null,
    val directBundle: YouTubeStreamBundle? = null,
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

    internal val account = YouTubeAccount(viewModelScope)
    private var discoveryStore: LocalDiscoveryStore? = null
    private val discoveryMutex = Mutex()
    private val _localDiscovery = MutableStateFlow(LocalDiscoveryUiState())
    internal val localDiscovery = _localDiscovery.asStateFlow()

    internal fun loadLocalDiscovery(context: Context) = localOperation(context, initial = true) { it.snapshot() }
    internal fun chooseHomeTopic(context: Context, topic: String) =
        localOperation(context, homeTopicChanged = true) { it.setHomeTopic(topic) }
    internal fun setWatchHistoryEnabled(context: Context, enabled: Boolean) =
        localOperation(context) { it.setHistoryEnabled(enabled) }
    internal fun clearLocalWatchHistory(context: Context) = localOperation(context) { it.clearHistory() }
    internal fun recordLocalWatch(context: Context, video: YouTubeVideoItem) =
        localOperation(context) { it.record(video) }

    private fun localOperation(
        context: Context,
        initial: Boolean = false,
        homeTopicChanged: Boolean = false,
        operation: suspend (LocalDiscoveryStore) -> LocalDiscoverySnapshot,
    ) {
        val app = context.applicationContext
        viewModelScope.launch {
            discoveryMutex.withLock {
                _localDiscovery.update { it.copy(busy = true, error = null) }
                try {
                    val store = discoveryStore ?: LocalDiscoveryStore(
                        File(app.noBackupFilesDir, "youtube-local-discovery.db"),
                    ).also { discoveryStore = it }
                    val snapshot = operation(store)
                    _localDiscovery.value = LocalDiscoveryUiState(snapshot = snapshot)
                    if (initial) loadInitialFeed(snapshot.homeTopic)
                    if (homeTopicChanged) showFeed(snapshot.homeTopic)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    _localDiscovery.update { it.copy(busy = false, error = "Couldn't update local discovery settings.") }
                    if (initial) loadInitialFeed()
                }
            }
        }
    }
    internal var checkpoint: PlaybackCheckpoint? = null
    private var feedJob: Job? = null
    private var watchJob: Job? = null
    private var formatsJob: Job? = null
    private var feedRequested = false

    /** Opening the YouTube screen, not launching the local player, triggers network discovery. */
    fun loadInitialFeed(homeTopic: String = "") {
        if (feedRequested) return
        feedRequested = true
        showFeed(homeTopic)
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

    fun refreshFeed() = showFeed(_uiState.value.submittedQuery, refresh = true)

    fun showFeed(query: String, refresh: Boolean = false) {
        feedJob?.cancel()
        _uiState.update {
            it.copy(
                searchQuery = if (refresh) it.searchQuery else query,
                submittedQuery = query,
                videos = if (query == it.submittedQuery) it.videos else emptyList(),
                isLoadingFeed = true, feedError = null,
            )
        }
        feedJob = viewModelScope.launch {
            val result = if (query.isBlank()) youTubeRepository.getTrendingVideos()
                else youTubeRepository.searchVideos(query)
            ensureActive()
            _uiState.update { state ->
                state.copy(
                    videos = result.getOrNull()?.distinctBy { it.url } ?: state.videos,
                    isLoadingFeed = false,
                    feedError = if (result.isFailure) "Couldn't load videos. Check your connection and try again." else null,
                )
            }
        }
    }

    fun loadTrending() = showFeed("")

    fun openVideoPlayer(video: YouTubeVideoItem) {
        watchJob?.cancel()
        val previous = _uiState.value
        val retry = previous.activeBundle?.video?.url == video.url
        if (!retry) checkpoint = null
        _uiState.update {
            it.copy(
                pendingVideo = video, isLoadingStreams = true, playbackError = null,
                activeBundle = if (retry) it.activeBundle else null,
                directBundle = if (retry) it.directBundle else null,
                selectedPlayStream = if (retry) it.selectedPlayStream else null,
                isPlayerVisible = true,
            )
        }
        watchJob = viewModelScope.launch {
            val watch = youTubeRepository.watchOptions(video.url).getOrNull()
            val bundle = watch?.playback
            ensureActive()
            val options = playbackOptions(bundle?.streams.orEmpty())
            val selected = options.firstOrNull { retry && it.id == previous.selectedPlayStream?.id }
                ?: defaultPlayback(options)
            _uiState.update {
                it.copy(
                    isLoadingStreams = false,
                    activeBundle = if (selected != null) bundle else it.activeBundle,
                    directBundle = if (selected != null) watch?.downloads else it.directBundle,
                    selectedPlayStream = selected ?: it.selectedPlayStream,
                    revision = if (selected != null) it.revision + 1 else it.revision,
                    playbackError = when {
                        bundle == null -> "Couldn't load this video. Check your connection or try again."
                        selected == null -> "No video with audio is available. Check download formats."
                        else -> null
                    },
                )
            }
        }
    }

    // A late manifest must never pause the local queue after the user leaves this screen.
    internal fun onVideoPlaying() = playerController.pause()

    fun selectPlaybackStream(option: YouTubeStreamOption) {
        _uiState.update { it.copy(selectedPlayStream = option, playbackError = null) }
    }

    fun closePlayer() {
        watchJob?.cancel()
        checkpoint = null
        _uiState.update {
            it.copy(
                isPlayerVisible = false,
                isLoadingStreams = false,
                pendingVideo = null,
                playbackError = null,
                activeBundle = null,
                directBundle = null,
                selectedPlayStream = null,
            )
        }
    }

    fun openFormatSheet(video: YouTubeVideoItem) {
        formatsJob?.cancel()
        val existing = _uiState.value.activeBundle
        if (existing != null && existing.video.url == video.url) {
            openFormatSheetFromPlayer()
            return
        }
        formatsJob = viewModelScope.launch {
            _uiState.update { it.copy(loadingFormats = true) }
            val result = youTubeRepository.getStreamOptions(video.url, directFilesOnly = true)
            ensureActive()
            _uiState.update {
                it.copy(
                    loadingFormats = false,
                    formatSheetBundle = result.getOrNull(),
                    statusMessage = if (result.isFailure) "Could not load download formats" else it.statusMessage,
                )
            }
        }
    }

    fun openFormatSheetFromPlayer() {
        val current = _uiState.value.directBundle ?: return
        formatsJob?.cancel()
        _uiState.update { it.copy(loadingFormats = false, formatSheetBundle = current) }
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
            youTubeRepository.getStreamOptions(sourceVideoUrl, directFilesOnly = true)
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
