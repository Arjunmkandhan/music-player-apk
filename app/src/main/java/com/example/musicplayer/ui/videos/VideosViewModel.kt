package com.example.musicplayer.ui.videos

// Context: Owns local video projection, filtering, sorting and library actions.

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.musicplayer.data.local.LibraryScanMode
import com.example.musicplayer.data.local.MediaLibraryRepository
import com.example.musicplayer.data.local.dao.PlaylistDao
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.entity.PlaylistModel
import com.example.musicplayer.player.PlayerController
import java.util.concurrent.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class VideoSortOrder(val label: String) { RECENT("Recent"), SIZE("Size"), RESOLUTION("Resolution"), TITLE("Title"), ARTIST("Artist"), DURATION("Duration"), CUSTOM("Custom") }
enum class VideoSortDirection(val label: String) {
    ASCENDING("Ascending"), DESCENDING("Descending");
    fun toggled() = if (this == ASCENDING) DESCENDING else ASCENDING
}
data class VideosUiState(
    val videos: List<MediaItemModel> = emptyList(),
    val playlists: List<PlaylistModel> = emptyList(),
    val searchQuery: String = "",
    val sortOrder: VideoSortOrder = VideoSortOrder.RECENT,
    val sortDirection: VideoSortDirection = VideoSortDirection.DESCENDING,
    val isScanning: Boolean = false,
    val statusMessage: String? = null,
)

class VideosViewModel(
    private val mediaRepository: MediaLibraryRepository,
    private val playlistDao: PlaylistDao,
    private val playerController: PlayerController,
    context: Context,
) : ViewModel() {
    private val customOrderPreferences = context.applicationContext.getSharedPreferences("video_library_order", Context.MODE_PRIVATE)
    private val customOrderIds = MutableStateFlow(customOrderPreferences.getString("ids", null)?.split(",")?.mapNotNull { it.toLongOrNull() }.orEmpty())
    private val searchQuery = MutableStateFlow("")
    private val sortOrder = MutableStateFlow(VideoSortOrder.RECENT)
    private val sortDirection = MutableStateFlow(VideoSortDirection.DESCENDING)
    private val isScanning = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)
    val scrollToTopRequests = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    fun requestScrollToTop() { scrollToTopRequests.tryEmit(Unit) }

    @OptIn(FlowPreview::class)
    private val debouncedQuery = searchQuery.debounce(200L)
    private data class FilterParams(val raw: String, val query: String, val order: VideoSortOrder, val direction: VideoSortDirection, val customIds: List<Long>)
    private val filters = combine(searchQuery, debouncedQuery, sortOrder, sortDirection, customOrderIds) { raw, query, order, direction, customIds ->
        FilterParams(raw, query, order, direction, customIds)
    }

    val uiState: StateFlow<VideosUiState> = combine(mediaRepository.mediaItems, playlistDao.observePlaylists(), filters, isScanning, statusMessage) { allMedia, playlists, params, scanning, message ->
        val videos = allMedia.asSequence().filter { it.mediaType == MediaType.VIDEO }
            .filter { params.query.isBlank() || it.title.contains(params.query.trim(), ignoreCase = true) }.toList()
        VideosUiState(sortVideos(videos, params.order, params.direction, params.customIds), playlists, params.raw, params.order, params.direction, scanning, message)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), VideosUiState())

    fun onSearchQueryChange(query: String) { searchQuery.value = query }
    fun onSortOrderChange(order: VideoSortOrder) {
        if (order == VideoSortOrder.CUSTOM && customOrderIds.value.isEmpty()) {
            val ids = uiState.value.videos.map { it.id }
            customOrderIds.value = ids
            customOrderPreferences.edit().putString("ids", ids.joinToString(",")).apply()
        }
        sortOrder.value = order
    }

    fun moveVideo(mediaId: Long, offset: Int) {
        if (searchQuery.value.isNotBlank()) return
        val ids = uiState.value.videos.map { it.id }.toMutableList()
        val from = ids.indexOf(mediaId)
        val to = from + offset
        if (from !in ids.indices || to !in ids.indices) return
        val moved = ids.removeAt(from)
        ids.add(to, moved)
        customOrderIds.value = ids
        customOrderPreferences.edit().putString("ids", ids.joinToString(",")).apply()
    }

    fun toggleSortDirection() { sortDirection.value = sortDirection.value.toggled() }
    fun clearStatusMessage() { statusMessage.value = null }
    fun quickScanLibrary() = scanLibrary(LibraryScanMode.QUICK)
    fun fullScanLibrary() = scanLibrary(LibraryScanMode.FULL)

    private fun scanLibrary(mode: LibraryScanMode) {
        if (isScanning.value) return
        isScanning.value = true
        viewModelScope.launch {
            try {
                val summary = mediaRepository.refreshLibrary(mode)
                statusMessage.value = when {
                    summary.alreadyRunning -> "A library scan is already in progress."
                    !summary.accessGranted -> "Storage permission is required to scan."
                    mode == LibraryScanMode.QUICK -> "Quick scan checked " + summary.discoveredCount + " media files"
                    else -> "Full scan checked " + summary.discoveredCount + " media files"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                statusMessage.value = error.message?.let { "Library scan failed: " + it } ?: "Library scan failed."
            } finally { isScanning.value = false }
        }
    }

    fun playVideo(video: MediaItemModel, queue: List<MediaItemModel>) {
        playerController.playQueue(queue, queue.indexOfFirst { it.id == video.id }.coerceAtLeast(0))
    }
    fun playNext(video: MediaItemModel) { playerController.playNext(video); statusMessage.value = "Playing \"" + video.title + "\" next" }
    fun addToQueue(video: MediaItemModel) { playerController.addToQueue(video); statusMessage.value = "Added \"" + video.title + "\" to queue" }
    fun addTracksToPlaylist(playlistId: Long, playlistName: String, mediaIds: List<Long>) {
        viewModelScope.launch {
            val added = playlistDao.addTracksAtEnd(playlistId, mediaIds)
            statusMessage.value = if (added == 0) "All selected items were already in " + playlistName
                else "Added " + added + " item(s) to " + playlistName
        }
    }

    fun addToPlaylist(playlistId: Long, playlistName: String, mediaId: Long) {
        viewModelScope.launch {
            val inserted = playlistDao.addTrackAtEnd(playlistId, mediaId)
            statusMessage.value = if (inserted) "Added to " + playlistName else "Already in " + playlistName
        }
    }

    companion object {
        fun factory(context: Context, mediaRepository: MediaLibraryRepository, playlistDao: PlaylistDao, playerController: PlayerController): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = VideosViewModel(mediaRepository, playlistDao, playerController, context) as T
            }
    }
}

internal fun sortVideos(videos: List<MediaItemModel>, order: VideoSortOrder, direction: VideoSortDirection, customOrderIds: List<Long> = emptyList()): List<MediaItemModel> {
    val customPositions = customOrderIds.withIndex().associate { it.value to it.index }
    if (order == VideoSortOrder.RESOLUTION) {
        fun pixels(item: MediaItemModel): Long? {
            val width = item.videoWidthPx?.takeIf { it > 0 }?.toLong() ?: return null
            val height = item.videoHeightPx?.takeIf { it > 0 }?.toLong() ?: return null
            return width * height
        }
        return videos.sortedWith(Comparator { first, second ->
            val firstPixels = pixels(first)
            val secondPixels = pixels(second)
            when {
                firstPixels == null && secondPixels == null -> first.title.compareTo(second.title, ignoreCase = true)
                firstPixels == null -> 1
                secondPixels == null -> -1
                else -> {
                    val byPixels = if (direction == VideoSortDirection.ASCENDING) {
                        firstPixels.compareTo(secondPixels)
                    } else {
                        secondPixels.compareTo(firstPixels)
                    }
                    if (byPixels != 0) byPixels else first.title.compareTo(second.title, ignoreCase = true)
                }
            }
        })
    }
    val comparator = when (order) {
        VideoSortOrder.RECENT -> compareBy<MediaItemModel> { it.dateAddedSec }
        VideoSortOrder.SIZE -> compareBy<MediaItemModel> { it.sizeBytes }
        VideoSortOrder.TITLE -> compareBy<MediaItemModel, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
        VideoSortOrder.ARTIST -> compareBy<MediaItemModel, String>(String.CASE_INSENSITIVE_ORDER) { it.artist }
        VideoSortOrder.DURATION -> compareBy<MediaItemModel> { it.durationMs }
        VideoSortOrder.RESOLUTION -> compareBy<MediaItemModel> { it.videoWidthPx?.toLong()?.times(it.videoHeightPx?.toLong() ?: 0L) ?: -1L }
        VideoSortOrder.CUSTOM -> compareBy<MediaItemModel> { customPositions[it.id] ?: Int.MAX_VALUE }
    }
    return if (order == VideoSortOrder.CUSTOM) videos.sortedWith(comparator.thenBy { it.title.lowercase() }) else if (direction == VideoSortDirection.ASCENDING) videos.sortedWith(comparator) else videos.sortedWith(comparator.reversed())
}
